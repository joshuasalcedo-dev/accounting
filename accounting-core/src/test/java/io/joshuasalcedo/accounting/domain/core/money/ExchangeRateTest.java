package io.joshuasalcedo.accounting.domain.core.money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExchangeRateTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);

    @Test
    void convertsAndRoundsToTheTargetCurrency() {
        ExchangeRate usdToPhp = ExchangeRate.of(FiatCurrency.USD, FiatCurrency.PHP, "56.2035", DAY);
        ExchangeRate phpToJpy = ExchangeRate.of(FiatCurrency.PHP, FiatCurrency.JPY, "2.6", DAY);

        assertThat(usdToPhp.convert(new BigDecimal("100.00"))).isEqualByComparingTo("5620.35");
        assertThat(usdToPhp.convert(new BigDecimal("0.10"))).isEqualByComparingTo("5.62");
        assertThat(phpToJpy.convert(new BigDecimal("100.25"))).isEqualByComparingTo("261");
        assertThat(usdToPhp).hasToString("1 USD = 56.2035 PHP on 2026-11-03");
    }

    @Test
    void refusesBadRates() {
        assertThatThrownBy(() -> ExchangeRate.of(FiatCurrency.PHP, FiatCurrency.PHP, "1", DAY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExchangeRate.of(FiatCurrency.USD, FiatCurrency.PHP, "0", DAY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExchangeRate.of(FiatCurrency.UNKNOWN, FiatCurrency.PHP, "1", DAY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ratesPortRequiresARate() {
        ExchangeRates none = (from, to, date) -> java.util.Optional.empty();

        assertThatThrownBy(() -> none.require(FiatCurrency.USD, FiatCurrency.PHP, DAY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("USD to PHP");
    }
}
