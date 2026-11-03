package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One test a bank transaction must pass for an import rule to apply. Text tests ignore case and
 * repeated spaces. Amount tests use the size of the amount, whether money came in or went out;
 * the rule's direction decides which way.
 */
public sealed interface RuleCondition {

    boolean matches(BankTransaction transaction);

    /** The description contains {@code text}, e.g. "GRAB". */
    record DescriptionContains(String text) implements RuleCondition {
        public DescriptionContains {
            text = requireText(text);
        }

        @Override
        public boolean matches(BankTransaction t) {
            return normalise(t.description()).contains(text);
        }
    }

    /** The description starts with {@code text}, e.g. "SEND MONEY". */
    record DescriptionStartsWith(String text) implements RuleCondition {
        public DescriptionStartsWith {
            text = requireText(text);
        }

        @Override
        public boolean matches(BankTransaction t) {
            return normalise(t.description()).startsWith(text);
        }
    }

    /** The whole description is {@code text}. */
    record DescriptionEquals(String text) implements RuleCondition {
        public DescriptionEquals {
            text = requireText(text);
        }

        @Override
        public boolean matches(BankTransaction t) {
            return normalise(t.description()).equals(text);
        }
    }

    /**
     * The description matches the regular expression {@code pattern}, ignoring case, e.g.
     * {@code "transfer (to|from) 0917\\d+"}.
     */
    record DescriptionMatches(String pattern) implements RuleCondition {
        public DescriptionMatches {
            Objects.requireNonNull(pattern, "pattern");
            if (pattern.isBlank()) {
                throw new IllegalArgumentException("A rule pattern must not be blank");
            }
            try {
                Pattern.compile(pattern, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("Not a valid pattern: " + pattern + " (" + e.getDescription() + ")");
            }
        }

        @Override
        public boolean matches(BankTransaction t) {
            return Pattern.compile(pattern, Pattern.CASE_INSENSITIVE).matcher(t.description()).find();
        }
    }

    /** The amount, in or out, is exactly {@code amount}, e.g. a fixed monthly subscription. */
    record AmountEquals(BigDecimal amount) implements RuleCondition {
        public AmountEquals {
            Objects.requireNonNull(amount, "amount");
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("A rule amount must be positive: " + amount);
            }
        }

        @Override
        public boolean matches(BankTransaction t) {
            return t.amount().abs().compareTo(amount) == 0;
        }
    }

    /** The amount, in or out, is from {@code min} to {@code max}, both included. */
    record AmountBetween(BigDecimal min, BigDecimal max) implements RuleCondition {
        public AmountBetween {
            Objects.requireNonNull(min, "min");
            Objects.requireNonNull(max, "max");
            if (min.signum() < 0 || min.compareTo(max) > 0) {
                throw new IllegalArgumentException("A rule amount range must be 0 or more, low to high: "
                        + min + " to " + max);
            }
        }

        @Override
        public boolean matches(BankTransaction t) {
            BigDecimal size = t.amount().abs();
            return size.compareTo(min) >= 0 && size.compareTo(max) <= 0;
        }
    }

    private static String requireText(String text) {
        Objects.requireNonNull(text, "text");
        String normalised = normalise(text);
        if (normalised.isEmpty()) {
            throw new IllegalArgumentException("A rule's text must not be blank");
        }
        return normalised;
    }

    /** Lower case, trimmed, every run of spaces or line breaks as one space. */
    static String normalise(String text) {
        return text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
