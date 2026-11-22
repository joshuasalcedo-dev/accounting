package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.repository.BankTransactionRepository;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransactionId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Bank transactions in {@code bank_transaction}. The database refuses a second row with the same
 * bank account and import key, so a statement line cannot be imported twice even by two imports
 * running at once.
 */
public final class JdbcBankTransactionRepository implements BankTransactionRepository {

    private static final String SELECT = "SELECT id, chart_id, bank_account_id, transaction_date, amount, currency, "
            + "description, bank_reference, import_key, status, entry_id, excluded_reason, version FROM bank_transaction WHERE ";

    private final Jdbc jdbc;

    public JdbcBankTransactionRepository(Jdbc jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(BankTransaction transaction) {
        BankTransaction.Snapshot s = transaction.snapshot();
        String id = s.id().value().toString();
        Object[] fields = {s.chartId().value(), s.bankAccountId().value(), s.date(), s.amount(), Codecs.encode(s.currency()),
                s.description(), Jdbc.text(s.bankReference()), s.importKey(), s.status(),
                Jdbc.text(s.entryId() == null ? null : s.entryId().value().toString()), Jdbc.text(s.excludedReason())};
        jdbc.write(connection -> {
            Object[] insert = new Object[fields.length + 1];
            insert[0] = id;
            System.arraycopy(fields, 0, insert, 1, fields.length);
            Versioned.save(connection, "Bank transaction", id, s.version(),
                    "INSERT INTO bank_transaction (id, chart_id, bank_account_id, transaction_date, amount, currency, "
                            + "description, bank_reference, import_key, status, entry_id, excluded_reason, version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    insert,
                    "UPDATE bank_transaction SET chart_id = ?, bank_account_id = ?, transaction_date = ?, amount = ?, "
                            + "currency = ?, description = ?, bank_reference = ?, import_key = ?, status = ?, entry_id = ?, "
                            + "excluded_reason = ?, version = ? WHERE id = ? AND version = ?",
                    fields);
            return null;
        });
    }

    @Override
    public Optional<BankTransaction> findById(BankTransactionId id) {
        return find("id = ?", id.value()).stream().findFirst();
    }

    @Override
    public boolean existsByImportKey(BankAccountId bankAccountId, String importKey) {
        return jdbc.read(connection -> !Jdbc.query(connection,
                "SELECT 1 FROM bank_transaction WHERE bank_account_id = ? AND import_key = ?",
                row -> 1, bankAccountId.value(), importKey).isEmpty());
    }

    @Override
    public List<BankTransaction> findForReview(BankAccountId bankAccountId) {
        return find("bank_account_id = ? AND status = 'FOR_REVIEW' ORDER BY transaction_date, id", bankAccountId.value());
    }

    @Override
    public List<BankTransaction> findByBankAccount(BankAccountId bankAccountId, LocalDate from, LocalDate to) {
        StringBuilder where = new StringBuilder("bank_account_id = ?");
        List<Object> params = new ArrayList<>(List.of(bankAccountId.value()));
        if (from != null && !from.equals(LocalDate.MIN)) {
            where.append(" AND transaction_date >= ?");
            params.add(from);
        }
        if (to != null && !to.equals(LocalDate.MAX)) {
            where.append(" AND transaction_date <= ?");
            params.add(to);
        }
        return find(where + " ORDER BY transaction_date, id", params.toArray());
    }

    @Override
    public List<BankTransaction> findByJournalEntry(JournalEntryId entryId) {
        return find("entry_id = ?", entryId.value());
    }

    private List<BankTransaction> find(String where, Object... params) {
        return jdbc.read(connection -> Jdbc.query(connection, SELECT + where, JdbcBankTransactionRepository::restore, params));
    }

    private static BankTransaction restore(ResultSet row) throws SQLException {
        UUID entryId = Jdbc.getUuid(row, "entry_id");
        return BankTransaction.restore(new BankTransaction.Snapshot(new BankTransactionId(Jdbc.getUuid(row, "id")),
                new ChartOfAccountsId(Jdbc.getUuid(row, "chart_id")), new BankAccountId(Jdbc.getUuid(row, "bank_account_id")),
                Jdbc.getDate(row, "transaction_date"), Jdbc.getAmount(row, "amount"), Codecs.currency(row.getString("currency")),
                row.getString("description"), row.getString("bank_reference"), row.getString("import_key"),
                BankTransaction.Status.valueOf(row.getString("status")),
                entryId == null ? null : new JournalEntryId(entryId), row.getString("excluded_reason"), row.getLong("version")));
    }
}
