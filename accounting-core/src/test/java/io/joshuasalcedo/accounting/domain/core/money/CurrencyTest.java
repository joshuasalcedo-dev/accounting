package io.joshuasalcedo.accounting.domain.core.money;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrencyTest {

    @Test
    void fiatCurrenciesFollowIso4217() {
        assertThat(FiatCurrency.PHP.code()).isEqualTo("PHP");
        assertThat(FiatCurrency.PHP.symbol()).isEqualTo("₱");
        assertThat(FiatCurrency.PHP.decimalPlaces()).isEqualTo(2);
        assertThat(FiatCurrency.JPY.isZeroDecimal()).isTrue();
        assertThat(FiatCurrency.fromNumericCode(608)).isEqualTo(FiatCurrency.PHP);
    }

    @Test
    void looksUpFiatCurrenciesByCode() {
        assertThat(FiatCurrency.fromCode(" php ")).isEqualTo(FiatCurrency.PHP);
        assertThat(FiatCurrency.findByCode("usd")).contains(FiatCurrency.USD);
        assertThat(FiatCurrency.findByCode("BTC")).isEmpty();
        assertThat(FiatCurrency.fromCode("nope")).isEqualTo(FiatCurrency.UNKNOWN);
        assertThat(FiatCurrency.isValidCode("EUR")).isTrue();
        assertThat(FiatCurrency.isValidCode(null)).isFalse();
    }

    @Test
    void accountsRefuseTheUnknownCurrency() {
        assertThatThrownBy(() -> Account.create(new AccountId("10100"),
                DetailType.CashAndCashEquivalents.CASH_ON_HAND, FiatCurrency.UNKNOWN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("real currency");
    }

    @Test
    void cryptoCoinsHaveTheirOwnDecimals() {
        assertThat(CryptoCoin.BTC.decimalPlaces()).isEqualTo(8);
        assertThat(CryptoCoin.ETH.decimalPlaces()).isEqualTo(18);
        assertThat(CryptoCoin.USDC_ETHEREUM.decimalPlaces()).isEqualTo(6);
    }

    @Test
    void theSameTickerOnTwoNetworksIsTwoCoins() {
        assertThat(CryptoCoin.USDT_ETHEREUM).isNotEqualTo(CryptoCoin.USDT_TRON);
        assertThat(CryptoCoin.findByCode("usdt")).containsExactly(CryptoCoin.USDT_ETHEREUM, CryptoCoin.USDT_TRON);
        assertThat(CryptoCoin.find("usdt", "TRON")).contains(CryptoCoin.USDT_TRON);
        assertThat(CryptoCoin.findByCode("PHP")).isEmpty();
        assertThat(CryptoCoin.BTC.isNative()).isTrue();
        assertThat(CryptoCoin.USDT_TRON.isNative()).isFalse();
        assertThat(CryptoCoin.USDT_TRON).hasToString("USDT on tron");
    }

    @Test
    void anyCoinCanBeDescribedNotJustTheKnownOnes() {
        CryptoCoin pepe = new CryptoCoin(" pepe ", "Pepe", "PEPE", 18, "Ethereum",
                "0x6982508145454Ce325dDbE47a25d4ec3d2311933", null);

        assertThat(pepe.code()).isEqualTo("PEPE");
        assertThat(pepe.network()).isEqualTo("ethereum");
        assertThat(pepe).isEqualTo(new CryptoCoin("PEPE", "Pepe", "PEPE", 18, "ethereum",
                "0x6982508145454Ce325dDbE47a25d4ec3d2311933", null));
        assertThatThrownBy(() -> CryptoCoin.native_("BTC", "Bitcoin", "B", 40, "bitcoin"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CryptoCoin("BTC", "Bitcoin", "B", 8, "bitcoin", null, "bad"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void walletAddressesAreTrimmedAndCannotHaveSpaces() {
        var address = new CryptoCurrencyAddress("  bc1qexampleaddress ", CryptoCoin.BTC);
        assertThat(address.address()).isEqualTo("bc1qexampleaddress");

        assertThatThrownBy(() -> new CryptoCurrencyAddress(" ", CryptoCoin.BTC))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CryptoCurrencyAddress("bc1q example", CryptoCoin.BTC))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
