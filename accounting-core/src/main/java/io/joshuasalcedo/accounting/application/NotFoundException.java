package io.joshuasalcedo.accounting.application;

/** Something asked for by its id is not in the books: no such vendor, bill, product, ... */
public final class NotFoundException extends IllegalArgumentException {

    private final String what;

    public NotFoundException(String what, Object id) {
        super("No " + what + " " + id);
        this.what = what;
    }

    /** What was looked for, e.g. {@code "bill"}. */
    public String what() {
        return what;
    }
}
