package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.application.repository.JournalEntryRepository;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.ForeignAmount;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Journal entries in {@code journal_entry}, with their lines in {@code journal_line}. */
public final class JdbcJournalEntryRepository implements JournalEntryRepository {

    private static final String COLUMNS = "e.id, e.chart_id, e.entry_date, e.description, e.currency, e.transaction_id, "
            + "e.reference_id, e.status, e.kind, e.reversal_of, e.reversed_by, e.version";
    private static final String ON_THE_BOOKS = "e.status IN ('POSTED', 'VOIDED')";

    private final Jdbc jdbc;

    public JdbcJournalEntryRepository(Jdbc jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(JournalEntry entry) {
        JournalEntry.Snapshot s = entry.snapshot();
        String id = s.id().value().toString();
        Object[] fields = {s.chartId().value(), s.date(), s.description(), s.currency().code(),
                Jdbc.text(s.transactionId() == null ? null : s.transactionId().value().toString()),
                Jdbc.text(s.referenceId()), s.status(), s.kind(), Jdbc.text(idOf(s.reversalOf())), Jdbc.text(idOf(s.reversedBy()))};
        jdbc.write(connection -> {
            if (s.version() == 0 && s.status() == JournalEntry.Status.POSTED) {
                guardNewPosting(connection, s);
            }
            Versioned.save(connection, "Journal entry", id, s.version(),
                    "INSERT INTO journal_entry (id, chart_id, entry_date, description, currency, transaction_id, reference_id, "
                            + "status, kind, reversal_of, reversed_by, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    prepend(id, fields),
                    "UPDATE journal_entry SET chart_id = ?, entry_date = ?, description = ?, currency = ?, transaction_id = ?, "
                            + "reference_id = ?, status = ?, kind = ?, reversal_of = ?, reversed_by = ?, version = ? "
                            + "WHERE id = ? AND version = ?",
                    fields);
            Jdbc.update(connection, "DELETE FROM journal_line_tag WHERE entry_id = ?", id);
            Jdbc.update(connection, "DELETE FROM journal_line WHERE entry_id = ?", id);
            int line = 0;
            for (JournalLine l : s.lines()) {
                ForeignAmount f = l.foreign();
                ExchangeRate rate = f == null ? null : f.rate();
                Jdbc.update(connection, "INSERT INTO journal_line (entry_id, line_no, account_id, amount, side, foreign_currency, "
                                + "foreign_amount, rate_from, rate_to, rate, rate_date) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        id, line, l.accountId().value(), l.amount(), l.side(),
                        Jdbc.text(f == null ? null : Codecs.encode(f.currency())),
                        Jdbc.decimal(f == null ? null : f.amount()),
                        Jdbc.text(rate == null ? null : Codecs.encode(rate.from())),
                        Jdbc.text(rate == null ? null : Codecs.encode(rate.to())),
                        Jdbc.decimal(rate == null ? null : rate.rate()),
                        Jdbc.date(rate == null ? null : rate.date()));
                for (Tag tag : l.tags()) {
                    Jdbc.update(connection, "INSERT INTO journal_line_tag (entry_id, line_no, tag_key, tag_value) "
                            + "VALUES (?, ?, ?, ?)", id, line, tag.key(), tag.value());
                }
                line++;
            }
            return null;
        });
    }

    /**
     * Before a new posted entry is saved: locks its books' row until the transaction ends, so
     * postings to the same books take turns with each other and with closing the books; then
     * refuses an entry in a period closed meanwhile, or with a reference another live entry took
     * meanwhile. The domain checks both earlier; this closes the gap between check and save.
     */
    private static void guardNewPosting(Connection connection, JournalEntry.Snapshot s) throws SQLException {
        int open = Jdbc.update(connection, "UPDATE chart_of_accounts SET version = version "
                + "WHERE id = ? AND (closed_through IS NULL OR closed_through < ?)", s.chartId().value(), s.date());
        if (open == 0) {
            throw new IllegalStateException("The books are closed on " + s.date() + "; the entry cannot be posted");
        }
        if (s.referenceId() != null && s.reversalOf() == null) {
            boolean taken = !Jdbc.query(connection, "SELECT 1 FROM journal_entry WHERE chart_id = ? AND reference_id = ? "
                            + "AND status = 'POSTED' AND reversal_of IS NULL AND id <> ?",
                    row -> 1, s.chartId().value(), s.referenceId(), s.id().value()).isEmpty();
            if (taken) {
                throw new IllegalStateException("Reference " + s.referenceId() + " is already used by another entry");
            }
        }
    }

    @Override
    public Optional<JournalEntry> findById(JournalEntryId id) {
        return find("e.id = ?", id.value()).stream().findFirst();
    }

    @Override
    public List<JournalEntry> findByTransactionId(TransactionId transactionId) {
        return find("e.transaction_id = ?", transactionId.value());
    }

    @Override
    public List<JournalEntry> findByReferenceId(ChartOfAccountsId chartId, String referenceId) {
        return find("e.chart_id = ? AND e.reference_id = ?", chartId.value(), referenceId);
    }

    @Override
    public List<JournalEntry> findPosted(ChartOfAccountsId chartId, LocalDate from, LocalDate to) {
        // LocalDate.MIN and MAX mean "no limit"; databases cannot store dates that far out.
        StringBuilder where = new StringBuilder("e.chart_id = ? AND " + ON_THE_BOOKS);
        List<Object> params = new ArrayList<>(List.of(chartId.value()));
        if (from != null && !from.equals(LocalDate.MIN)) {
            where.append(" AND e.entry_date >= ?");
            params.add(from);
        }
        if (to != null && !to.equals(LocalDate.MAX)) {
            where.append(" AND e.entry_date <= ?");
            params.add(to);
        }
        return find(where.toString(), params.toArray());
    }

    @Override
    public List<JournalEntry> findPostedForAccount(ChartOfAccountsId chartId, AccountId accountId, LocalDate upTo) {
        StringBuilder where = new StringBuilder("e.chart_id = ? AND " + ON_THE_BOOKS
                + " AND e.id IN (SELECT a.entry_id FROM journal_line a WHERE a.account_id = ?)");
        List<Object> params = new ArrayList<>(List.of(chartId.value(), accountId.value()));
        if (upTo != null && !upTo.equals(LocalDate.MAX)) {
            where.append(" AND e.entry_date <= ?");
            params.add(upTo);
        }
        return find(where.toString(), params.toArray());
    }

    /** The entries matching {@code where} (on alias e), each with its lines, in date order. */
    private List<JournalEntry> find(String where, Object... params) {
        return jdbc.read(connection -> {
            Map<String, List<JournalLine>> lines = lines(connection, where, params);
            return Jdbc.query(connection, "SELECT " + COLUMNS + " FROM journal_entry e WHERE " + where
                            + " ORDER BY e.entry_date, e.id",
                    row -> restore(row, lines.getOrDefault(row.getString("id"), List.of())), params);
        });
    }

    private static Map<String, List<JournalLine>> lines(Connection connection, String where, Object[] params)
            throws SQLException {
        Map<String, List<Tag>> tags = new HashMap<>();
        Jdbc.query(connection, "SELECT t.* FROM journal_line_tag t JOIN journal_entry e ON e.id = t.entry_id WHERE " + where,
                row -> tags.computeIfAbsent(row.getString("entry_id") + "|" + row.getInt("line_no"), k -> new ArrayList<>())
                        .add(new Tag(row.getString("tag_key"), row.getString("tag_value"))),
                params);
        // no ORDER BY: sorting there makes the database read every line ever posted (by the lines' own index) instead of
        // starting from the entries asked for; each entry's few lines are put in order here
        // the lines through the entries' own index only (a join to account here made the database read every line);
        // each line's account id is completed from its chart's accounts, read once per chart
        Map<String, Map<String, UUID>> accountsByChart = new HashMap<>();
        Map<String, java.util.TreeMap<Integer, JournalLine>> byEntry = new HashMap<>();
        Jdbc.query(connection, "SELECT l.*, e.chart_id AS entry_chart FROM journal_line l JOIN journal_entry e"
                        + " ON e.id = l.entry_id WHERE " + where,
                row -> {
                    String chart = row.getString("entry_chart");
                    Map<String, UUID> accounts = accountsByChart.computeIfAbsent(chart, c -> accountIds(connection, c));
                    byEntry.computeIfAbsent(row.getString("entry_id"), k -> new java.util.TreeMap<>())
                            .put(row.getInt("line_no"), line(row, accounts.get(row.getString("account_id"))).withTags(
                                    tags.getOrDefault(row.getString("entry_id") + "|" + row.getInt("line_no"), List.of())));
                    return null;
                },
                params);
        Map<String, List<JournalLine>> inOrder = new HashMap<>();
        byEntry.forEach((entry, lines) -> inOrder.put(entry, new ArrayList<>(lines.values())));
        return inOrder;
    }

    /** A chart's accounts: code to the account's own id. */
    private static Map<String, UUID> accountIds(Connection connection, String chart) {
        Map<String, UUID> ids = new HashMap<>();
        try {
            Jdbc.query(connection, "SELECT account_id, id FROM account WHERE chart_id = ?",
                    row -> ids.put(row.getString("account_id"), Jdbc.getUuid(row, "id")), chart);
        } catch (SQLException e) {
            throw new io.joshuasalcedo.accounting.infrastructure.AccountingStorageException("Reading the accounts failed", e);
        }
        return ids;
    }

    private static JournalLine line(ResultSet row, UUID accountUuid) throws SQLException {
        String foreignCurrency = row.getString("foreign_currency");
        ForeignAmount foreign = null;
        if (foreignCurrency != null) {
            String rateFrom = row.getString("rate_from");
            ExchangeRate rate = rateFrom == null ? null : new ExchangeRate(Codecs.currency(rateFrom),
                    Codecs.currency(row.getString("rate_to")), Jdbc.getAmount(row, "rate"), Jdbc.getDate(row, "rate_date"));
            foreign = new ForeignAmount(Codecs.currency(foreignCurrency), Jdbc.getAmount(row, "foreign_amount"), rate);
        }
        AccountId accountId = accountUuid == null ? new AccountId(row.getString("account_id"))
                : new AccountId(row.getString("account_id"), accountUuid);
        return new JournalLine(accountId, Jdbc.getAmount(row, "amount"),
                Side.valueOf(row.getString("side")), foreign);
    }

    private static JournalEntry restore(ResultSet row, List<JournalLine> lines) throws SQLException {
        UUID transactionId = Jdbc.getUuid(row, "transaction_id");
        UUID reversalOf = Jdbc.getUuid(row, "reversal_of");
        UUID reversedBy = Jdbc.getUuid(row, "reversed_by");
        return JournalEntry.restore(new JournalEntry.Snapshot(new JournalEntryId(Jdbc.getUuid(row, "id")),
                new ChartOfAccountsId(Jdbc.getUuid(row, "chart_id")), Jdbc.getDate(row, "entry_date"),
                row.getString("description"), Codecs.fiat(row.getString("currency")),
                transactionId == null ? null : new TransactionId(transactionId), row.getString("reference_id"), lines,
                JournalEntry.Status.valueOf(row.getString("status")),
                reversalOf == null ? null : new JournalEntryId(reversalOf),
                reversedBy == null ? null : new JournalEntryId(reversedBy),
                JournalEntry.Kind.valueOf(row.getString("kind")), row.getLong("version")));
    }

    private static String idOf(JournalEntryId id) {
        return id == null ? null : id.value().toString();
    }

    private static Object[] prepend(Object first, Object[] rest) {
        Object[] all = new Object[rest.length + 1];
        all[0] = first;
        System.arraycopy(rest, 0, all, 1, rest.length);
        return all;
    }
}
