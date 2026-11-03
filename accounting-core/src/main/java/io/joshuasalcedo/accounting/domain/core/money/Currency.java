package io.joshuasalcedo.accounting.domain.core.money;

/**
 * A currency, fiat or crypto, with the code and symbol people know it by.
 *
 * <p>The ledger only accepts {@link FiatCurrency}; crypto is tracked as units in its own
 * subdomain with {@link CryptoCoin}.
 */
public interface Currency {

    /** The code, such as USD or BTC. */
    String code();

    /** The name to show people. */
    String displayName();

    /** The symbol, such as $. */
    String symbol();

    /** How many decimal places the smallest unit has. */
    int decimalPlaces();

    /** Whether this is a placeholder, such as {@link FiatCurrency#UNKNOWN}, not a real currency. */
    default boolean isUnknown() {
        return false;
    }

    /** Compares currencies by their code alphabetically. */
    default int compareByCode(Currency other) {
        return this.code().compareTo(other.code());
    }

    /** Compares currencies by their display name alphabetically. */
    default int compareByName(Currency other) {
        return this.displayName().compareToIgnoreCase(other.displayName());
    }
}
