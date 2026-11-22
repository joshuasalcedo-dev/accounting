package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.domain.core.ledger.TaggedTotal;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.application.repository.BalanceStore;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.ledger.DailyTotal;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Daily totals in {@code account_daily_total}, one row per books, account and day. Adding updates
 * the row if it exists and inserts it otherwise; if two transactions insert the same new row at
 * the same moment, the second one adds to the first one's row instead.
 */
public final class JdbcBalanceStore implements BalanceStore {

    private static final String AMOUNTS = "debit, credit, foreign_debit, foreign_credit, closing_debit, closing_credit, "
            + "revaluation_debit, revaluation_credit";

    private final Jdbc jdbc;

    public JdbcBalanceStore(Jdbc jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(ChartOfAccountsId chartId, List<DailyTotal> totals) {
        if (totals.isEmpty()) {
            return;
        }
        String chart = chartId.value().toString();
        jdbc.write(connection -> {
            for (DailyTotal t : DailyTotal.combine(totals)) {
                int updated = Jdbc.update(connection, "UPDATE account_daily_total SET debit = debit + ?, credit = credit + ?, "
                                + "foreign_debit = foreign_debit + ?, foreign_credit = foreign_credit + ?, "
                                + "closing_debit = closing_debit + ?, closing_credit = closing_credit + ?, "
                                + "revaluation_debit = revaluation_debit + ?, revaluation_credit = revaluation_credit + ? "
                                + "WHERE chart_id = ? AND total_date = ? AND account_id = ?",
                        t.debit(), t.credit(), t.foreignDebit(), t.foreignCredit(), t.closingDebit(), t.closingCredit(),
                        t.revaluationDebit(), t.revaluationCredit(), chart, t.date(), t.accountId().value());
                if (updated == 0) {
                    insertOrAdd(connection, chart, t);
                }
            }
            return null;
        });
    }

    @Override
    public List<DailyTotal> totalsUpTo(ChartOfAccountsId chartId, LocalDate upTo) {
        String chart = chartId.value().toString();
        boolean all = upTo == null || upTo.equals(LocalDate.MAX);
        String sql = "SELECT account_id, total_date, " + AMOUNTS + " FROM account_daily_total WHERE chart_id = ?"
                + (all ? "" : " AND total_date <= ?") + " ORDER BY total_date, account_id";
        Object[] params = all ? new Object[]{chart} : new Object[]{chart, upTo};
        return jdbc.read(connection -> Jdbc.query(connection, sql, row -> new DailyTotal(
                new AccountId(row.getString("account_id")), Jdbc.getDate(row, "total_date"),
                Jdbc.getAmount(row, "debit"), Jdbc.getAmount(row, "credit"),
                Jdbc.getAmount(row, "foreign_debit"), Jdbc.getAmount(row, "foreign_credit"),
                Jdbc.getAmount(row, "closing_debit"), Jdbc.getAmount(row, "closing_credit"),
                Jdbc.getAmount(row, "revaluation_debit"), Jdbc.getAmount(row, "revaluation_credit")), params));
    }

    @Override
    public void replace(ChartOfAccountsId chartId, List<DailyTotal> totals) {
        String chart = chartId.value().toString();
        jdbc.write(connection -> {
            Jdbc.update(connection, "DELETE FROM account_daily_total WHERE chart_id = ?", chart);
            for (DailyTotal t : DailyTotal.combine(new ArrayList<>(totals))) {
                insert(connection, chart, t);
            }
            return null;
        });
    }

    /**
     * Inserts the account-day, or, if another transaction inserted it a moment ago, adds to it.
     * The savepoint keeps the failed insert from spoiling the rest of the transaction.
     */
    private static void insertOrAdd(Connection connection, String chart, DailyTotal t) throws SQLException {
        java.sql.Savepoint beforeInsert = connection.setSavepoint();
        try {
            insert(connection, chart, t);
            connection.releaseSavepoint(beforeInsert);
        } catch (SQLException e) {
            if (e.getSQLState() == null || !e.getSQLState().startsWith("23")) { // 23xxx: a constraint, here the key
                throw e;
            }
            connection.rollback(beforeInsert);
            Jdbc.update(connection, "UPDATE account_daily_total SET debit = debit + ?, credit = credit + ?, "
                            + "foreign_debit = foreign_debit + ?, foreign_credit = foreign_credit + ?, "
                            + "closing_debit = closing_debit + ?, closing_credit = closing_credit + ?, "
                            + "revaluation_debit = revaluation_debit + ?, revaluation_credit = revaluation_credit + ? "
                            + "WHERE chart_id = ? AND total_date = ? AND account_id = ?",
                    t.debit(), t.credit(), t.foreignDebit(), t.foreignCredit(), t.closingDebit(), t.closingCredit(),
                    t.revaluationDebit(), t.revaluationCredit(), chart, t.date(), t.accountId().value());
        }
    }

    // ---- per tag

    @Override
    public void addTagged(ChartOfAccountsId chartId, List<TaggedTotal> totals) {
        if (totals.isEmpty()) {
            return;
        }
        String chart = chartId.value().toString();
        jdbc.write(connection -> {
            for (TaggedTotal tt : TaggedTotal.combine(totals)) {
                DailyTotal t = tt.total();
                int updated = Jdbc.update(connection, "UPDATE account_daily_tag_total SET debit = debit + ?, credit = credit + ?, "
                                + "foreign_debit = foreign_debit + ?, foreign_credit = foreign_credit + ?, "
                                + "closing_debit = closing_debit + ?, closing_credit = closing_credit + ?, "
                                + "revaluation_debit = revaluation_debit + ?, revaluation_credit = revaluation_credit + ? "
                                + "WHERE chart_id = ? AND tag_key = ? AND tag_value = ? AND total_date = ? AND account_id = ?",
                        t.debit(), t.credit(), t.foreignDebit(), t.foreignCredit(), t.closingDebit(), t.closingCredit(),
                        t.revaluationDebit(), t.revaluationCredit(), chart, tt.tag().key(), tt.tag().value(), t.date(),
                        t.accountId().value());
                if (updated == 0) {
                    java.sql.Savepoint beforeInsert = connection.setSavepoint();
                    try {
                        insertTagged(connection, chart, tt);
                        connection.releaseSavepoint(beforeInsert);
                    } catch (SQLException e) {
                        if (e.getSQLState() == null || !e.getSQLState().startsWith("23")) {
                            throw e;
                        }
                        connection.rollback(beforeInsert); // inserted by another transaction just now: add to it
                        addTagged(chartId, List.of(tt));
                    }
                }
            }
            return null;
        });
    }

    @Override
    public List<TaggedTotal> taggedTotalsUpTo(ChartOfAccountsId chartId, String key, String value, LocalDate upTo) {
        StringBuilder sql = new StringBuilder("SELECT tag_key, tag_value, account_id, total_date, " + AMOUNTS
                + " FROM account_daily_tag_total WHERE chart_id = ? AND tag_key = ?");
        List<Object> params = new ArrayList<>(List.of(chartId.value().toString(), key));
        if (value != null) {
            sql.append(" AND tag_value = ?");
            params.add(value);
        }
        if (upTo != null && !upTo.equals(LocalDate.MAX)) {
            sql.append(" AND total_date <= ?");
            params.add(upTo);
        }
        sql.append(" ORDER BY total_date, tag_value, account_id");
        return jdbc.read(connection -> Jdbc.query(connection, sql.toString(), JdbcBalanceStore::tagged, params.toArray()));
    }

    @Override
    public List<TaggedTotal> allTaggedTotals(ChartOfAccountsId chartId) {
        return jdbc.read(connection -> Jdbc.query(connection, "SELECT tag_key, tag_value, account_id, total_date, " + AMOUNTS
                        + " FROM account_daily_tag_total WHERE chart_id = ? ORDER BY total_date, tag_key, tag_value, account_id",
                JdbcBalanceStore::tagged, chartId.value().toString()));
    }

    @Override
    public void replaceTagged(ChartOfAccountsId chartId, List<TaggedTotal> totals) {
        String chart = chartId.value().toString();
        jdbc.write(connection -> {
            Jdbc.update(connection, "DELETE FROM account_daily_tag_total WHERE chart_id = ?", chart);
            for (TaggedTotal t : TaggedTotal.combine(new ArrayList<>(totals))) {
                insertTagged(connection, chart, t);
            }
            return null;
        });
    }

    private static TaggedTotal tagged(java.sql.ResultSet row) throws SQLException {
        return new TaggedTotal(new Tag(row.getString("tag_key"), row.getString("tag_value")), new DailyTotal(
                new AccountId(row.getString("account_id")), Jdbc.getDate(row, "total_date"),
                Jdbc.getAmount(row, "debit"), Jdbc.getAmount(row, "credit"),
                Jdbc.getAmount(row, "foreign_debit"), Jdbc.getAmount(row, "foreign_credit"),
                Jdbc.getAmount(row, "closing_debit"), Jdbc.getAmount(row, "closing_credit"),
                Jdbc.getAmount(row, "revaluation_debit"), Jdbc.getAmount(row, "revaluation_credit")));
    }

    private static void insertTagged(Connection connection, String chart, TaggedTotal tt) throws SQLException {
        DailyTotal t = tt.total();
        Jdbc.update(connection, "INSERT INTO account_daily_tag_total (chart_id, tag_key, tag_value, total_date, account_id, "
                        + AMOUNTS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                chart, tt.tag().key(), tt.tag().value(), t.date(), t.accountId().value(), t.debit(), t.credit(),
                t.foreignDebit(), t.foreignCredit(), t.closingDebit(), t.closingCredit(), t.revaluationDebit(),
                t.revaluationCredit());
    }

    private static void insert(Connection connection, String chart, DailyTotal t) throws SQLException {
        Jdbc.update(connection, "INSERT INTO account_daily_total (chart_id, total_date, account_id, " + AMOUNTS + ") "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                chart, t.date(), t.accountId().value(), t.debit(), t.credit(), t.foreignDebit(), t.foreignCredit(),
                t.closingDebit(), t.closingCredit(), t.revaluationDebit(), t.revaluationCredit());
    }
}
