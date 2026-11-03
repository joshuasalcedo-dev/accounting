package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.application.template.ChartTemplate;

import java.util.List;
import java.util.Optional;

/**
 * Port for the starter chart templates, one per industry. The templates are metadata: the built-in
 * implementation reads them from {@code templates/accounts} in resources, one folder per industry,
 * so a template is added by adding a folder.
 */
public interface ChartTemplateRepository {

    /** Every industry that has a template, in the file's order. */
    List<Industry> industries();

    Optional<ChartTemplate> findByIndustry(String industryCode);

    List<ChartTemplate> findAll();
}
