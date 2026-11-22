package io.joshuasalcedo.accounting.domain.liability.tax;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A value-added tax rate, e.g. 12%: what a net amount's VAT is. On a bill it is input VAT (claimable from the tax
 * authority); on an invoice, output VAT (owed to it).
 *
 * @param percent the rate in percent, e.g. 12
 */
public record VatRate(BigDecimal percent) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public VatRate {
        Objects.requireNonNull(percent, "percent");
        if (percent.signum() < 0 || percent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("A VAT rate is 0 to 100 percent: " + percent);
        }
    }

    public static VatRate of(String percent) {
        return new VatRate(new BigDecimal(percent));
    }

    /** The VAT on a net amount, rounded half up to the cent. */
    public BigDecimal of(BigDecimal net) {
        return net.multiply(percent).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }
}
