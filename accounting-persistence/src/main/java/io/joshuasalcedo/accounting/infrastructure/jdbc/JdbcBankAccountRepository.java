package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.repository.BankAccountRepository;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** Bank accounts in {@code bank_account}. */
public final class JdbcBankAccountRepository implements BankAccountRepository {

    private static final String SELECT = "SELECT id, chart_id, account_id, bank_name, branch, account_holder, last_four, "
            + "version FROM bank_account WHERE ";

    private final Jdbc jdbc;

    public JdbcBankAccountRepository(Jdbc jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(BankAccount bankAccount) {
        BankAccount.Snapshot s = bankAccount.snapshot();
        String id = s.id().value().toString();
        Object[] fields = {s.chartId().value(), s.accountId().value(), s.bankName(), Jdbc.text(s.branch()),
                s.accountHolder(), s.lastFourDigits()};
        jdbc.write(connection -> {
            Versioned.save(connection, "Bank account", id, s.version(),
                    "INSERT INTO bank_account (id, chart_id, account_id, bank_name, branch, account_holder, last_four, version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[]{id, fields[0], fields[1], fields[2], fields[3], fields[4], fields[5]},
                    "UPDATE bank_account SET chart_id = ?, account_id = ?, bank_name = ?, branch = ?, account_holder = ?, "
                            + "last_four = ?, version = ? WHERE id = ? AND version = ?",
                    fields);
            return null;
        });
    }

    @Override
    public Optional<BankAccount> findById(BankAccountId id) {
        return find("id = ?", id.value()).stream().findFirst();
    }

    @Override
    public Optional<BankAccount> findByAccount(ChartOfAccountsId chartId, AccountId accountId) {
        return find("chart_id = ? AND account_id = ?", chartId.value(), accountId.value()).stream().findFirst();
    }

    @Override
    public List<BankAccount> findByChart(ChartOfAccountsId chartId) {
        return find("chart_id = ? ORDER BY account_id", chartId.value());
    }

    private List<BankAccount> find(String where, Object... params) {
        return jdbc.read(connection -> Jdbc.query(connection, SELECT + where, JdbcBankAccountRepository::restore, params));
    }

    private static BankAccount restore(ResultSet row) throws SQLException {
        return BankAccount.restore(new BankAccount.Snapshot(new BankAccountId(Jdbc.getUuid(row, "id")),
                new ChartOfAccountsId(Jdbc.getUuid(row, "chart_id")), new AccountId(row.getString("account_id")),
                row.getString("bank_name"), row.getString("branch"), row.getString("account_holder"),
                row.getString("last_four"), row.getLong("version")));
    }
}
