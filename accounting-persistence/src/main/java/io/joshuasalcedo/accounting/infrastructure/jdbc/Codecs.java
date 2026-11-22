package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.money.CryptoCoin;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** How values without a table of their own are written to a column, and read back. */
final class Codecs {

    private static final String CRYPTO = "CRYPTO";
    private static final String SEPARATOR = "|";
    private static final Map<String, DetailType> DETAIL_TYPES = new HashMap<>();

    static {
        for (AccountType type : AccountType.values()) {
            for (DetailType detail : type.details()) {
                DETAIL_TYPES.put(encode(detail), detail);
            }
        }
    }

    private Codecs() {
    }

    /**
     * A fiat currency is its ISO code, e.g. "PHP". A crypto coin keeps every field, so a coin the
     * library does not know still comes back the same: "CRYPTO|USDT|Tether USD|₮|6|ethereum|0x...|".
     */
    static String encode(Currency currency) {
        return switch (currency) {
            case FiatCurrency fiat -> fiat.code();
            case CryptoCoin coin -> String.join(SEPARATOR, CRYPTO, field(coin.code()), field(coin.displayName()),
                    field(coin.symbol()), String.valueOf(coin.decimalPlaces()), field(coin.network()),
                    field(coin.contractAddress()), field(coin.dti()));
            default -> throw new IllegalArgumentException("Cannot store currency " + currency.getClass().getName());
        };
    }

    static Currency currency(String stored) {
        if (!stored.startsWith(CRYPTO + SEPARATOR)) {
            return FiatCurrency.fromCode(stored);
        }
        String[] f = stored.split(Pattern.quote(SEPARATOR), -1);
        if (f.length != 8) {
            throw new IllegalStateException("Stored crypto currency is malformed: " + stored);
        }
        return new CryptoCoin(f[1], f[2], f[3], Integer.parseInt(f[4]), blankToNull(f[5]), blankToNull(f[6]),
                blankToNull(f[7]));
    }

    static FiatCurrency fiat(String code) {
        return FiatCurrency.fromCode(code);
    }

    /** A detail type is its group and constant, e.g. "Expenses.TRAVEL". */
    static String encode(DetailType detail) {
        return ((Enum<?>) detail).getDeclaringClass().getSimpleName() + "." + ((Enum<?>) detail).name();
    }

    static DetailType detailType(String stored) {
        DetailType detail = DETAIL_TYPES.get(stored);
        if (detail == null) {
            throw new IllegalStateException("Unknown stored detail type " + stored);
        }
        return detail;
    }

    private static String field(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(SEPARATOR)) {
            throw new IllegalArgumentException("A currency field cannot contain " + SEPARATOR + ": " + value);
        }
        return value;
    }

    private static String blankToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
