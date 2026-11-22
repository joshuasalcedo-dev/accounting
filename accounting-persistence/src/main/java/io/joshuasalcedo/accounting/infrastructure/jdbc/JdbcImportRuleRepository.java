package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.repository.ImportRuleRepository;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRuleId;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleAction;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Import rules in {@code import_rule}, with their bank accounts, conditions and shares in their
 * own tables. A condition is stored as its kind plus a text or amount range.
 */
public final class JdbcImportRuleRepository implements ImportRuleRepository {

    private final Jdbc jdbc;

    public JdbcImportRuleRepository(Jdbc jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(ImportRule rule) {
        ImportRule.Snapshot s = rule.snapshot();
        ImportRule.Definition d = s.definition();
        String id = s.id().value().toString();
        boolean categorize = d.action() instanceof RuleAction.Categorize;
        String memo = d.action() instanceof RuleAction.Categorize c ? c.template().memo() : null;
        String excludeReason = d.action() instanceof RuleAction.Exclude e ? e.reason() : null;
        Object[] fields = {s.chartId().value(), d.name(), d.direction(), d.matchMode(), categorize ? "CATEGORIZE" : "EXCLUDE",
                Jdbc.text(memo), Jdbc.text(excludeReason), d.autoAdd(), s.priority(), s.enabled()};
        jdbc.write(connection -> {
            Object[] insert = new Object[fields.length + 1];
            insert[0] = id;
            System.arraycopy(fields, 0, insert, 1, fields.length);
            Versioned.save(connection, "Import rule", id, s.version(),
                    "INSERT INTO import_rule (id, chart_id, name, direction, match_mode, rule_action, memo, exclude_reason, "
                            + "auto_add, priority, enabled, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    insert,
                    "UPDATE import_rule SET chart_id = ?, name = ?, direction = ?, match_mode = ?, rule_action = ?, memo = ?, "
                            + "exclude_reason = ?, auto_add = ?, priority = ?, enabled = ?, version = ? WHERE id = ? AND version = ?",
                    fields);
            deleteChildren(connection, id);
            for (BankAccountId bankAccount : d.bankAccounts()) {
                Jdbc.update(connection, "INSERT INTO import_rule_bank_account (rule_id, bank_account_id) VALUES (?, ?)",
                        id, bankAccount.value());
            }
            int line = 0;
            for (RuleCondition condition : d.conditions()) {
                Object[] c = condition(condition);
                Jdbc.update(connection, "INSERT INTO import_rule_condition (rule_id, line_no, kind, text_value, amount_from, "
                        + "amount_to) VALUES (?, ?, ?, ?, ?, ?)", id, line++, c[0], c[1], c[2], c[3]);
            }
            if (d.action() instanceof RuleAction.Categorize c) {
                line = 0;
                for (EntryTemplate.Share share : c.template().shares()) {
                    Jdbc.update(connection, "INSERT INTO import_rule_share (rule_id, line_no, account_id, percentage) "
                            + "VALUES (?, ?, ?, ?)", id, line++, share.accountId().value(), share.percentage());
                }
            }
            return null;
        });
    }

    @Override
    public void delete(ImportRuleId ruleId) {
        String id = ruleId.value().toString();
        jdbc.write(connection -> {
            deleteChildren(connection, id);
            Jdbc.update(connection, "DELETE FROM import_rule WHERE id = ?", id);
            return null;
        });
    }

    @Override
    public Optional<ImportRule> findById(ImportRuleId id) {
        return find("id = ?", id.value()).stream().findFirst();
    }

    @Override
    public List<ImportRule> findByChart(ChartOfAccountsId chartId) {
        return find("chart_id = ? ORDER BY priority, name", chartId.value());
    }

    private List<ImportRule> find(String where, Object... params) {
        return jdbc.read(connection -> {
            List<Object[]> roots = Jdbc.query(connection, "SELECT * FROM import_rule WHERE " + where,
                    row -> new Object[]{row.getString("id"), row.getString("chart_id"), row.getString("name"),
                            row.getString("direction"), row.getString("match_mode"), row.getString("rule_action"),
                            row.getString("memo"), row.getString("exclude_reason"), row.getBoolean("auto_add"),
                            row.getInt("priority"), row.getBoolean("enabled"), row.getLong("version")},
                    params);
            List<ImportRule> rules = new java.util.ArrayList<>();
            for (Object[] r : roots) {
                rules.add(restore(connection, r));
            }
            return rules;
        });
    }

    private static ImportRule restore(Connection connection, Object[] r) throws SQLException {
        String id = (String) r[0];
        LinkedHashSet<BankAccountId> bankAccounts = new LinkedHashSet<>(Jdbc.query(connection,
                "SELECT bank_account_id FROM import_rule_bank_account WHERE rule_id = ? ORDER BY bank_account_id",
                row -> new BankAccountId(Jdbc.getUuid(row, "bank_account_id")), id));
        List<RuleCondition> conditions = Jdbc.query(connection,
                "SELECT kind, text_value, amount_from, amount_to FROM import_rule_condition WHERE rule_id = ? ORDER BY line_no",
                JdbcImportRuleRepository::condition, id);
        RuleAction action;
        if ("CATEGORIZE".equals(r[5])) {
            List<EntryTemplate.Share> shares = Jdbc.query(connection,
                    "SELECT account_id, percentage FROM import_rule_share WHERE rule_id = ? ORDER BY line_no",
                    row -> new EntryTemplate.Share(new AccountId(row.getString("account_id")), Jdbc.getAmount(row, "percentage")),
                    id);
            action = new RuleAction.Categorize(new EntryTemplate(shares, (String) r[6]));
        } else {
            action = new RuleAction.Exclude((String) r[7]);
        }
        ImportRule.Definition definition = new ImportRule.Definition((String) r[2], bankAccounts,
                ImportRule.Direction.valueOf((String) r[3]), ImportRule.MatchMode.valueOf((String) r[4]), conditions,
                action, (Boolean) r[8]);
        return ImportRule.restore(new ImportRule.Snapshot(new ImportRuleId(UUID.fromString(id)),
                new ChartOfAccountsId(UUID.fromString((String) r[1])), definition, (Integer) r[9], (Boolean) r[10],
                (Long) r[11]));
    }

    /** kind, text, amount from, amount to. */
    private static Object[] condition(RuleCondition condition) {
        return switch (condition) {
            case RuleCondition.DescriptionContains c -> new Object[]{"DESCRIPTION_CONTAINS", c.text(), Jdbc.decimal(null), Jdbc.decimal(null)};
            case RuleCondition.DescriptionStartsWith c -> new Object[]{"DESCRIPTION_STARTS_WITH", c.text(), Jdbc.decimal(null), Jdbc.decimal(null)};
            case RuleCondition.DescriptionEquals c -> new Object[]{"DESCRIPTION_EQUALS", c.text(), Jdbc.decimal(null), Jdbc.decimal(null)};
            case RuleCondition.DescriptionMatches c -> new Object[]{"DESCRIPTION_MATCHES", c.pattern(), Jdbc.decimal(null), Jdbc.decimal(null)};
            case RuleCondition.AmountEquals c -> new Object[]{"AMOUNT_EQUALS", Jdbc.text(null), c.amount(), Jdbc.decimal(null)};
            case RuleCondition.AmountBetween c -> new Object[]{"AMOUNT_BETWEEN", Jdbc.text(null), c.min(), c.max()};
        };
    }

    private static RuleCondition condition(ResultSet row) throws SQLException {
        String text = row.getString("text_value");
        BigDecimal from = Jdbc.getAmount(row, "amount_from");
        BigDecimal to = Jdbc.getAmount(row, "amount_to");
        return switch (row.getString("kind")) {
            case "DESCRIPTION_CONTAINS" -> new RuleCondition.DescriptionContains(text);
            case "DESCRIPTION_STARTS_WITH" -> new RuleCondition.DescriptionStartsWith(text);
            case "DESCRIPTION_EQUALS" -> new RuleCondition.DescriptionEquals(text);
            case "DESCRIPTION_MATCHES" -> new RuleCondition.DescriptionMatches(text);
            case "AMOUNT_EQUALS" -> new RuleCondition.AmountEquals(from);
            case "AMOUNT_BETWEEN" -> new RuleCondition.AmountBetween(from, to);
            default -> throw new IllegalStateException("Unknown stored rule condition " + row.getString("kind"));
        };
    }

    private static void deleteChildren(Connection connection, String id) throws SQLException {
        Jdbc.update(connection, "DELETE FROM import_rule_bank_account WHERE rule_id = ?", id);
        Jdbc.update(connection, "DELETE FROM import_rule_condition WHERE rule_id = ?", id);
        Jdbc.update(connection, "DELETE FROM import_rule_share WHERE rule_id = ?", id);
    }
}
