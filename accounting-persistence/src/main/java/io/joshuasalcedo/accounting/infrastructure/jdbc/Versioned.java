package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.infrastructure.AccountingStorageException;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Saves an aggregate's main row with optimistic locking. A new aggregate (version 0) is inserted
 * at version 1. A loaded one is updated only if the row still has the version it was loaded with,
 * and moves to the next version; if someone else saved it first, nothing is written and the save
 * fails as a conflict.
 */
final class Versioned {

    private Versioned() {
    }

    /**
     * @param insert       the INSERT; its last parameter is the version
     * @param insertParams its parameters, without the version
     * @param update       the UPDATE, ending in {@code version = ? WHERE id = ? AND version = ?}
     * @param updateParams its parameters, without those last three
     */
    static void save(Connection connection, String what, String id, long version,
                     String insert, Object[] insertParams, String update, Object[] updateParams) throws SQLException {
        if (version == 0) {
            Jdbc.update(connection, insert, append(insertParams, 1L));
            return;
        }
        int changed = Jdbc.update(connection, update, append(updateParams, version + 1, id, version));
        if (changed == 0) {
            throw AccountingStorageException.conflict(what + " " + id);
        }
    }

    private static Object[] append(Object[] params, Object... more) {
        Object[] all = new Object[params.length + more.length];
        System.arraycopy(params, 0, all, 0, params.length);
        System.arraycopy(more, 0, all, params.length, more.length);
        return all;
    }
}
