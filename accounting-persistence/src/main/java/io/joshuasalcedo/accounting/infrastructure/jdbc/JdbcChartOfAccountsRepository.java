package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.repository.ChartOfAccountsRepository;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountDetails;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

/** Charts in {@code chart_of_accounts}, with their currencies and accounts. */
public final class JdbcChartOfAccountsRepository implements ChartOfAccountsRepository {

    private final Jdbc jdbc;

    public JdbcChartOfAccountsRepository(Jdbc jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(ChartOfAccounts chart) {
        ChartOfAccounts.Snapshot s = chart.snapshot();
        String id = s.id().value().toString();
        jdbc.write(connection -> {
            Versioned.save(connection, "Chart of accounts", id, s.version(),
                    "INSERT INTO chart_of_accounts (id, base_currency, closed_through, version) VALUES (?, ?, ?, ?)",
                    new Object[]{id, s.baseCurrency().code(), Jdbc.date(s.closedThrough())},
                    "UPDATE chart_of_accounts SET base_currency = ?, closed_through = ?, version = ? WHERE id = ? AND version = ?",
                    new Object[]{s.baseCurrency().code(), Jdbc.date(s.closedThrough())});
            Jdbc.update(connection, "DELETE FROM chart_currency WHERE chart_id = ?", id);
            int line = 0;
            for (Currency currency : s.currencies()) {
                Jdbc.update(connection, "INSERT INTO chart_currency (chart_id, line_no, currency) VALUES (?, ?, ?)",
                        id, line++, Codecs.encode(currency));
            }
            // accounts are changed in place, never deleted and added again, so links to an account's id hold
            java.util.Set<String> stored = new java.util.HashSet<>(Jdbc.query(connection,
                    "SELECT account_id FROM account WHERE chart_id = ?", row -> row.getString("account_id"), id));
            java.util.Set<String> kept = new java.util.HashSet<>();
            line = 0;
            for (Account a : s.accounts()) {
                String code = a.id().value();
                kept.add(code);
                Object parent = Jdbc.text(a.parentId().map(AccountId::value).orElse(null));
                if (stored.contains(code)) {
                    Jdbc.update(connection, "UPDATE account SET line_no = ?, name = ?, detail_type = ?, currency = ?, "
                                    + "active = ?, parent_id = ? WHERE chart_id = ? AND account_id = ?",
                            line++, a.name(), Codecs.encode(a.detailType()), Codecs.encode(a.currency()),
                            a.isActive(), parent, id, code);
                } else {
                    Jdbc.update(connection, "INSERT INTO account (id, chart_id, account_id, line_no, name, detail_type, "
                                    + "currency, active, parent_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                            a.id().id().toString(), id, code, line++, a.name(), Codecs.encode(a.detailType()),
                            Codecs.encode(a.currency()), a.isActive(), parent);
                }
            }
            for (String removed : stored) {
                if (!kept.contains(removed)) {
                    Jdbc.update(connection, "DELETE FROM account WHERE chart_id = ? AND account_id = ?", id, removed);
                }
            }
            return null;
        });
    }

    @Override
    public Optional<ChartOfAccounts> findById(ChartOfAccountsId chartId) {
        String id = chartId.value().toString();
        return jdbc.read(connection -> Jdbc.query(connection,
                "SELECT base_currency, closed_through, version FROM chart_of_accounts WHERE id = ?",
                row -> new Object[]{row.getString("base_currency"), Jdbc.getDate(row, "closed_through"), row.getLong("version")},
                id).stream().findFirst().map(root -> load(connection, chartId, root)));
    }

    private ChartOfAccounts load(Connection connection, ChartOfAccountsId chartId, Object[] root) {
        String id = chartId.value().toString();
        try {
            LinkedHashSet<Currency> currencies = new LinkedHashSet<>(Jdbc.query(connection,
                    "SELECT currency FROM chart_currency WHERE chart_id = ? ORDER BY line_no",
                    row -> Codecs.currency(row.getString("currency")), id));
            List<Account> accounts = Jdbc.query(connection,
                    "SELECT id, account_id, name, detail_type, currency, active, parent_id FROM account "
                            + "WHERE chart_id = ? ORDER BY line_no",
                    row -> Account.restore(new AccountId(row.getString("account_id"), Jdbc.getUuid(row, "id")),
                            AccountDetails.of(Codecs.detailType(row.getString("detail_type"))),
                            row.getString("name"), Codecs.currency(row.getString("currency")),
                            row.getBoolean("active"),
                            row.getString("parent_id") == null ? null : new AccountId(row.getString("parent_id"))),
                    id);
            return ChartOfAccounts.restore(new ChartOfAccounts.Snapshot(chartId, Codecs.fiat((String) root[0]),
                    currencies, accounts, (java.time.LocalDate) root[1], (Long) root[2]));
        } catch (SQLException e) {
            throw new io.joshuasalcedo.accounting.infrastructure.AccountingStorageException(
                    "Reading chart of accounts " + id + " failed", e);
        }
    }
}
