package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;

/** What a new business starts its books from. More currencies can be enabled on the chart later. */
public record BusinessProperty(
        FiatCurrency mainCurrency,
        Industry industry
) {
}
