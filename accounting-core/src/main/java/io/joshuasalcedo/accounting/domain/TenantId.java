package io.joshuasalcedo.accounting.domain;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Whose books these are, when one application keeps the books of many businesses (tenants). Each tenant's books are
 * kept apart from every other's, in a place of their own (a database schema named after the tenant), so nothing in
 * the books themselves says whose they are: the domain never needs it.
 * <p>
 * A tenant id is the tenant's code, e.g. {@code acme} or {@code north_branch}: lower-case letters, digits and
 * underscores, starting with a letter, at most 40 characters, so it can name where the books are kept.
 *
 * @param value the tenant's code
 */
public record TenantId(String value) {

    private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9_]{0,39}");

    public TenantId {
        Objects.requireNonNull(value, "value");
        value = value.strip().toLowerCase(Locale.ROOT);
        if (!CODE.matcher(value).matches()) {
            throw new IllegalArgumentException("A tenant id is lower-case letters, digits and _, starting with a letter, "
                                               + "at most 40 characters: " + value);
        }
    }

    public static TenantId of(String value) {
        return new TenantId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
