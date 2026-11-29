package io.joshuasalcedo.accounting.codegen;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A column of a generated table, taken from the snapshot: {@code @Column(name = "vendor_id", path = "vendorId")}. The
 * path names the snapshot's components, separated by dots; a record of one component (an id) is its one value. Each
 * column is indexed.
 */
@Target({})
@Retention(RetentionPolicy.SOURCE)
public @interface Column {
    String name();

    String path();
}
