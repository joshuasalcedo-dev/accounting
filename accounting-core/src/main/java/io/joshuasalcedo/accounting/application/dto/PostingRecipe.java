package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * How a kind of transaction is always booked: which accounts, which side, and which named amount
 * goes on each line. The application keeps its recipes (in code or configuration) and, for each
 * transaction, gives only the amounts. E.g.
 *
 * <pre>
 * PostingRecipe earned = PostingRecipe.parse("commission-earned",
 *         "DEBIT 11100 commission; CREDIT 40300 commission");
 * accounting.record(books, earned.apply("commission-2026-01-acme", date, "January commission",
 *         Map.of("commission", new BigDecimal("1500.00")), Tag.of("principal", "acme")));
 * </pre>
 *
 * Several lines may use the same amount, and a recipe may use several amounts (e.g. "gross",
 * "fee", "net"); every amount it names must be given. Whether the result balances is checked when
 * it is recorded.
 *
 * @param name a name to recognise it by, e.g. "commission-earned"
 */
public record PostingRecipe(String name, List<Step> steps) {

    private static final Pattern AMOUNT_NAME = Pattern.compile("[a-z][a-z0-9_-]{0,39}");

    /** One line of the recipe: this account, this side, the amount called {@code amount}. */
    public record Step(AccountId accountId, Side side, String amount) {
        public Step {
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(amount, "amount");
            if (!AMOUNT_NAME.matcher(amount).matches()) {
                throw new IllegalArgumentException("An amount name is lower case letters, digits, - and _: " + amount);
            }
        }
    }

    public PostingRecipe {
        Objects.requireNonNull(name, "name");
        steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
        if (steps.size() < 2) {
            throw new IllegalArgumentException("Recipe " + name + " needs at least 2 lines");
        }
        if (steps.stream().noneMatch(s -> s.side() == Side.DEBIT) || steps.stream().noneMatch(s -> s.side() == Side.CREDIT)) {
            throw new IllegalArgumentException("Recipe " + name + " needs a debit and a credit");
        }
    }

    /**
     * A recipe from text: lines separated by ";" or new lines, each {@code DEBIT|CREDIT <account> <amount>}
     * (or {@code DR}/{@code CR}), e.g. {@code "DEBIT 11100 commission; CREDIT 40300 commission"}.
     */
    public static PostingRecipe parse(String name, String text) {
        List<Step> steps = new ArrayList<>();
        for (String raw : Objects.requireNonNull(text, "text").split("[;\\n]")) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length != 3) {
                throw new IllegalArgumentException("Recipe " + name + ": expected 'DEBIT|CREDIT account amount', got '" + line + "'");
            }
            Side side = switch (parts[0].toUpperCase(Locale.ROOT)) {
                case "DEBIT", "DR" -> Side.DEBIT;
                case "CREDIT", "CR" -> Side.CREDIT;
                default -> throw new IllegalArgumentException("Recipe " + name + ": " + parts[0] + " is not DEBIT or CREDIT");
            };
            steps.add(new Step(new AccountId(parts[1]), side, parts[2].toLowerCase(Locale.ROOT)));
        }
        return new PostingRecipe(name, steps);
    }

    /**
     * The transaction this recipe makes from {@code amounts}. A line whose amount is zero is left
     * out, so an optional part (e.g. no fee this time) needs no recipe of its own.
     *
     * @throws IllegalArgumentException if an amount the recipe uses is missing or negative
     */
    public TransactionRecord apply(String key, LocalDate date, String description, Map<String, BigDecimal> amounts,
                                   Tag... tags) {
        Objects.requireNonNull(amounts, "amounts");
        List<TransactionRecord.Line> lines = new ArrayList<>();
        for (Step step : steps) {
            BigDecimal amount = amounts.get(step.amount());
            if (amount == null) {
                throw new IllegalArgumentException("Recipe " + name + " needs the amount '" + step.amount() + "'");
            }
            if (amount.signum() < 0) {
                throw new IllegalArgumentException("Recipe " + name + ": amount '" + step.amount() + "' is negative");
            }
            if (amount.signum() > 0) {
                lines.add(new TransactionRecord.Line(step.accountId(), step.side(), amount, List.of()));
            }
        }
        return new TransactionRecord(key, date, description, null, lines, List.of(tags));
    }

    /** As text, the way {@link #parse} reads it. */
    @Override
    public String toString() {
        return name + ": " + String.join("; ", steps.stream()
                .map(s -> s.side() + " " + s.accountId().value() + " " + s.amount()).toList());
    }
}
