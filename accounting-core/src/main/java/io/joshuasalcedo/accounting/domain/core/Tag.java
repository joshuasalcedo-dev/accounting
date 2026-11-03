package io.joshuasalcedo.accounting.domain.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A label on a journal line, {@code key=value}, for slicing the books without more accounts:
 * {@code principal=acme}, {@code campaign=valentines}, {@code salesperson=jo}. Reports can then give
 * an account's balance per value, or an income statement for one value. The key says what kind
 * of label it is; a line has at most one value per key.
 *
 * @param key   lower case letters, digits, {@code -} and {@code _}, starting with a letter; at most 40
 * @param value any text, trimmed; at most 100 characters
 */
public record Tag(String key, String value) {

    public static final int MAX_VALUE_LENGTH = 100;
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_-]{0,39}");

    public Tag {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        key = key.strip();
        value = value.strip();
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("A tag key is lower case letters, digits, - and _, starting with a letter: " + key);
        }
        if (value.isEmpty() || value.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("Tag " + key + " needs a value of 1 to " + MAX_VALUE_LENGTH + " characters");
        }
    }

    public static Tag of(String key, String value) {
        return new Tag(key, value);
    }

    /** {@code "principal=acme"} as a tag. */
    public static Tag parse(String text) {
        int at = Objects.requireNonNull(text, "text").indexOf('=');
        if (at <= 0) {
            throw new IllegalArgumentException("A tag is key=value: " + text);
        }
        return new Tag(text.substring(0, at), text.substring(at + 1));
    }

    /**
     * {@code base} with {@code added} on top: one tag per key, an added tag replacing a base tag
     * with the same key, sorted by key so the same tags always come out the same.
     */
    public static List<Tag> merge(Collection<Tag> base, Collection<Tag> added) {
        Map<String, Tag> byKey = new LinkedHashMap<>();
        Objects.requireNonNull(base, "base").forEach(t -> byKey.put(t.key(), t));
        Objects.requireNonNull(added, "added").forEach(t -> byKey.put(t.key(), t));
        List<Tag> merged = new ArrayList<>(byKey.values());
        merged.sort(Comparator.comparing(Tag::key));
        return List.copyOf(merged);
    }

    @Override
    public String toString() {
        return key + "=" + value;
    }
}
