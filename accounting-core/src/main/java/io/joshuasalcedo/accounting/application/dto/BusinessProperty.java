package io.joshuasalcedo.accounting.application.dto;


import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;

public record BusinessProperty(
        FiatCurrency mainCurrency,
        Industry industry,
        boolean supportsMultiCurrency
) {
}
