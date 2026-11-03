package io.joshuasalcedo.accounting.application.dto;

import java.util.Objects;

/**
 * A kind of business with its own starter chart, such as retail or a freelancer. Industries are
 * not code: each is a folder under {@code templates/accounts} in resources, so adding one is a
 * matter of adding a folder.
 *
 * @param code        the folder name, e.g. "retail"
 * @param name        the name to show, e.g. "Retail / e-commerce"
 * @param description what kind of business it fits
 */
public record Industry(String code, String name, String description) {

    /** The code of the general business industry, used when no other fits. */
    public static final String GENERAL = "general";

    public Industry {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(name, "name");
        code = code.strip();
        if (code.isEmpty() || name.isBlank()) {
            throw new IllegalArgumentException("An industry needs a code and a name");
        }
        description = description == null ? "" : description.strip();
    }
}
