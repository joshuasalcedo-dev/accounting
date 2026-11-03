package io.joshuasalcedo.accounting.domain.core.money;

import java.util.Objects;

/**
 * A wallet address for a coin. Addresses are public, so unlike a bank account number it is
 * kept in full.
 *
 * @param address the address text, trimmed
 * @param coin    the coin the address holds
 */
public record CryptoCurrencyAddress(String address, CryptoCoin coin) {

    public CryptoCurrencyAddress {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(coin, "coin");
        address = address.strip();
        if (address.isEmpty()) {
            throw new IllegalArgumentException("Wallet address must not be blank");
        }
        if (address.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Wallet address must not contain spaces: " + address);
        }
    }
}
