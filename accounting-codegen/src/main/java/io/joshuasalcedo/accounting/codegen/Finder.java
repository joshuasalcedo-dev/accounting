package io.joshuasalcedo.accounting.codegen;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * How one of a port's look-up methods finds things: its parameters, in order, are equal to {@link #columns} ({@code id}
 * and {@code chart_id} included). It returns a {@code List} of them in {@link #orderBy}, or an {@code Optional} of the
 * first.
 */
@Target({})
@Retention(RetentionPolicy.SOURCE)
public @interface Finder {
    /** The port's method. */
    String method();

    /** The columns its parameters match, in their order. */
    String[] columns();

    /** SQL order, e.g. {@code bill_date, id}; empty for the id's. */
    String orderBy() default "";

    /** Compares text without regard to case. */
    boolean ignoreCase() default false;
}
