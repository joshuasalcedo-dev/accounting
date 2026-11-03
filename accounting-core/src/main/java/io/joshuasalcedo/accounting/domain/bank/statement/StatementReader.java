package io.joshuasalcedo.accounting.domain.bank.statement;

import io.joshuasalcedo.accounting.domain.bank.service.StatementCheck;
import java.util.Objects;

/**
 * Port: reads a statement file into a {@link BankStatement}. The domain does not care how: a CSV
 * mapping, an Excel reader, OFX, a bank API, or an AI reading a PDF. Each is an implementation
 * outside the domain. Whatever it produces is checked by {@code StatementCheck} before import.
 */
@FunctionalInterface
public interface StatementReader {

    BankStatement read(StatementFile file);

    /**
     * A statement file as received, before reading.
     *
     * @param name    the file name, e.g. "BDO March.csv"; a hint only
     * @param content the file's bytes
     */
    record StatementFile(String name, byte[] content) {
        public StatementFile {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(content, "content");
            content = content.clone();
        }

        @Override
        public byte[] content() {
            return content.clone();
        }
    }
}
