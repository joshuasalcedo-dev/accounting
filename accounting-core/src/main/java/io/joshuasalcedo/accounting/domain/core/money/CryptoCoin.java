package io.joshuasalcedo.accounting.domain.core.money;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * A cryptocurrency or token. A ticker alone is not an identity: USDT on Ethereum and USDT on Tron
 * are different tokens. So a coin is its code plus its network and, for a token, its contract
 * address (the same parts as a CAIP-19 asset id). An ISO 24165 Digital Token Identifier can be
 * kept too, when known.
 *
 * <p>Not the books' base currency: under IFRS crypto is an asset, not cash. An account may be
 * kept in a coin once the chart enables it.
 *
 * @param code            the ticker, e.g. "USDT"; upper case
 * @param displayName     e.g. "Tether USD"
 * @param symbol          e.g. "₮"
 * @param decimalPlaces   the decimals of its smallest unit, e.g. 8 for BTC, 18 for ETH
 * @param network         the chain it lives on, e.g. "bitcoin", "ethereum", "tron"; lower case
 * @param contractAddress the token's contract on that network; null for the network's own coin
 * @param dti             the ISO 24165 Digital Token Identifier; null if not known
 */
public record CryptoCoin(String code, String displayName, String symbol, int decimalPlaces,
                         String network, String contractAddress, String dti) implements Currency {

    public static final CryptoCoin BTC = native_("BTC", "Bitcoin", "₿", 8, "bitcoin");
    public static final CryptoCoin ETH = native_("ETH", "Ether", "Ξ", 18, "ethereum");
    public static final CryptoCoin SOL = native_("SOL", "Solana", "SOL", 9, "solana");
    public static final CryptoCoin USDT_ETHEREUM = new CryptoCoin("USDT", "Tether USD", "₮", 6, "ethereum",
            "0xdAC17F958D2ee523a2206206994597C13D831ec7", null);
    public static final CryptoCoin USDT_TRON = new CryptoCoin("USDT", "Tether USD", "₮", 6, "tron",
            "TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t", null);
    public static final CryptoCoin USDC_ETHEREUM = new CryptoCoin("USDC", "USD Coin", "USDC", 6, "ethereum",
            "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48", null);

    /** The coins defined here. Others can be created as needed. */
    public static final List<CryptoCoin> KNOWN = List.of(BTC, ETH, SOL, USDT_ETHEREUM, USDT_TRON, USDC_ETHEREUM);

    private static final int MAX_DECIMALS = 36;

    public CryptoCoin {
        code = requireText(code, "code").toUpperCase(Locale.ROOT);
        displayName = requireText(displayName, "displayName");
        symbol = requireText(symbol, "symbol");
        network = requireText(network, "network").toLowerCase(Locale.ROOT);
        contractAddress = blankToNull(contractAddress);
        dti = blankToNull(dti);
        if (!code.matches("[A-Z0-9.]{1,12}")) {
            throw new IllegalArgumentException("Coin code must be 1 to 12 letters or digits: " + code);
        }
        if (decimalPlaces < 0 || decimalPlaces > MAX_DECIMALS) {
            throw new IllegalArgumentException("Coin decimals must be 0 to " + MAX_DECIMALS + ": " + decimalPlaces);
        }
        if (dti != null && !dti.matches("[0-9A-Z]{9}")) {
            throw new IllegalArgumentException("A Digital Token Identifier is 9 letters or digits: " + dti);
        }
    }

    /** A network's own coin, which has no contract address. */
    public static CryptoCoin native_(String code, String displayName, String symbol, int decimalPlaces, String network) {
        return new CryptoCoin(code, displayName, symbol, decimalPlaces, network, null, null);
    }

    /** Whether this is the network's own coin rather than a token on it. */
    public boolean isNative() {
        return contractAddress == null;
    }

    public Optional<String> contract() {
        return Optional.ofNullable(contractAddress);
    }

    public Optional<String> digitalTokenIdentifier() {
        return Optional.ofNullable(dti);
    }

    /** A known coin with this code on this network, ignoring case. */
    public static Optional<CryptoCoin> find(String code, String network) {
        if (code == null || network == null) return Optional.empty();
        String c = code.strip().toUpperCase(Locale.ROOT);
        String n = network.strip().toLowerCase(Locale.ROOT);
        return KNOWN.stream().filter(k -> k.code.equals(c) && k.network.equals(n)).findFirst();
    }

    /** Every known coin with this code, on any network, ignoring case. */
    public static List<CryptoCoin> findByCode(String code) {
        if (code == null) return List.of();
        String c = code.strip().toUpperCase(Locale.ROOT);
        return KNOWN.stream().filter(k -> k.code.equals(c)).toList();
    }

    @Override
    public String toString() {
        return code + " on " + network;
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Coin " + field + " must not be blank");
        }
        return trimmed;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
