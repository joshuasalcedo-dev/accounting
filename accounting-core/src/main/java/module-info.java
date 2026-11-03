module io.joshuasalcedo.accounting.core {
    requires transitive java.sql;
    exports io.joshuasalcedo.accounting.domain.core;
    exports io.joshuasalcedo.accounting.domain.core.account;
    exports io.joshuasalcedo.accounting.domain.core.journal;
    exports io.joshuasalcedo.accounting.domain.core.ledger;
    exports io.joshuasalcedo.accounting.domain.core.money;
    exports io.joshuasalcedo.accounting.domain.core.report;
    exports io.joshuasalcedo.accounting.domain;
    exports io.joshuasalcedo.accounting.domain.bank;
    exports io.joshuasalcedo.accounting.domain.bank.entity;
    exports io.joshuasalcedo.accounting.domain.bank.rule;
    exports io.joshuasalcedo.accounting.domain.bank.reconciliation;
    exports io.joshuasalcedo.accounting.domain.bank.statement;
    exports io.joshuasalcedo.accounting.domain.bank.review;
    exports io.joshuasalcedo.accounting.application;
    exports io.joshuasalcedo.accounting.application.dto;
    exports io.joshuasalcedo.accounting.application.repository;
    exports io.joshuasalcedo.accounting.application.template;
    exports io.joshuasalcedo.accounting.infrastructure;
}
