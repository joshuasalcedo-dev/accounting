package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.repository.ReconciliationRepository;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationId;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationItem;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Reconciliations in {@code reconciliation}, with their cleared items in {@code reconciliation_item}. */
public final class JdbcReconciliationRepository implements ReconciliationRepository {

    private final Jdbc jdbc;

    public JdbcReconciliationRepository(Jdbc jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(Reconciliation reconciliation) {
        Reconciliation.Snapshot s = reconciliation.snapshot();
        String id = s.id().value().toString();
        Object[] fields = {s.chartId().value(), s.bankAccountId().value(), Jdbc.date(s.previousStatementDate()),
                s.beginningBalance(), s.statementDate(), s.endingBalance(), s.status(), Jdbc.timestamp(s.completedAt())};
        jdbc.write(connection -> {
            Object[] insert = new Object[fields.length + 1];
            insert[0] = id;
            System.arraycopy(fields, 0, insert, 1, fields.length);
            Versioned.save(connection, "Reconciliation", id, s.version(),
                    "INSERT INTO reconciliation (id, chart_id, bank_account_id, previous_statement_date, beginning_balance, "
                            + "statement_date, ending_balance, status, completed_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    insert,
                    "UPDATE reconciliation SET chart_id = ?, bank_account_id = ?, previous_statement_date = ?, "
                            + "beginning_balance = ?, statement_date = ?, ending_balance = ?, status = ?, completed_at = ?, "
                            + "version = ? WHERE id = ? AND version = ?",
                    fields);
            Jdbc.update(connection, "DELETE FROM reconciliation_item WHERE reconciliation_id = ?", id);
            int line = 0;
            for (ReconciliationItem item : s.cleared()) {
                Jdbc.update(connection, "INSERT INTO reconciliation_item (reconciliation_id, entry_id, line_no, item_date, "
                                + "description, amount) VALUES (?, ?, ?, ?, ?, ?)",
                        id, item.entryId().value(), line++, item.date(), item.description(), item.amount());
            }
            return null;
        });
    }

    @Override
    public Optional<Reconciliation> findById(ReconciliationId id) {
        return find("id = ?", id.value()).stream().findFirst();
    }

    @Override
    public Optional<Reconciliation> findLatest(BankAccountId bankAccountId) {
        return findByBankAccount(bankAccountId).stream().max(Comparator.comparing(Reconciliation::statementDate));
    }

    @Override
    public List<Reconciliation> findByBankAccount(BankAccountId bankAccountId) {
        return find("bank_account_id = ? ORDER BY statement_date", bankAccountId.value());
    }

    @Override
    public List<Reconciliation> findCompletedByEntry(JournalEntryId entryId) {
        return find("status = 'COMPLETED' AND id IN (SELECT reconciliation_id FROM reconciliation_item WHERE entry_id = ?) "
                + "ORDER BY statement_date", entryId.value());
    }

    @Override
    public Set<JournalEntryId> findReconciledEntries(BankAccountId bankAccountId) {
        return jdbc.read(connection -> new HashSet<>(Jdbc.query(connection,
                "SELECT DISTINCT i.entry_id FROM reconciliation_item i JOIN reconciliation r ON r.id = i.reconciliation_id "
                        + "WHERE r.bank_account_id = ? AND r.status = 'COMPLETED'",
                row -> new JournalEntryId(Jdbc.getUuid(row, "entry_id")), bankAccountId.value())));
    }

    private List<Reconciliation> find(String where, Object... params) {
        return jdbc.read(connection -> {
            List<Object[]> roots = Jdbc.query(connection, "SELECT * FROM reconciliation WHERE " + where,
                    row -> new Object[]{row.getString("id"), row.getString("chart_id"), row.getString("bank_account_id"),
                            Jdbc.getDate(row, "previous_statement_date"), Jdbc.getAmount(row, "beginning_balance"),
                            Jdbc.getDate(row, "statement_date"), Jdbc.getAmount(row, "ending_balance"),
                            row.getString("status"), Jdbc.getInstant(row, "completed_at"), row.getLong("version")},
                    params);
            List<Reconciliation> found = new ArrayList<>();
            for (Object[] r : roots) {
                found.add(restore(connection, r));
            }
            return found;
        });
    }

    private static Reconciliation restore(Connection connection, Object[] r) throws SQLException {
        List<ReconciliationItem> items = Jdbc.query(connection,
                "SELECT entry_id, item_date, description, amount FROM reconciliation_item WHERE reconciliation_id = ? "
                        + "ORDER BY line_no",
                row -> new ReconciliationItem(new JournalEntryId(Jdbc.getUuid(row, "entry_id")), Jdbc.getDate(row, "item_date"),
                        row.getString("description"), Jdbc.getAmount(row, "amount")),
                r[0]);
        return Reconciliation.restore(new Reconciliation.Snapshot(new ReconciliationId(UUID.fromString((String) r[0])),
                new ChartOfAccountsId(UUID.fromString((String) r[1])), new BankAccountId(UUID.fromString((String) r[2])),
                (java.time.LocalDate) r[3], (java.math.BigDecimal) r[4], (java.time.LocalDate) r[5],
                (java.math.BigDecimal) r[6], Reconciliation.Status.valueOf((String) r[7]), items,
                (java.time.Instant) r[8], (Long) r[9]));
    }
}
