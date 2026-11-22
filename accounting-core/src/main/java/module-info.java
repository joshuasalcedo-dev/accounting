/**
 * The books: the domain (accounts, journal, ledger, money, reports, bank feeds and reconciliation) and the
 * services that change and read it, behind ports. It knows nothing of databases: {@code accounting-persistence}
 * keeps the books in one.
 */
module io.joshuasalcedo.accounting.core {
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
    exports io.joshuasalcedo.accounting.domain.catalog;
    exports io.joshuasalcedo.accounting.domain.contact.agent;
    exports io.joshuasalcedo.accounting.domain.contact.customer;
    exports io.joshuasalcedo.accounting.domain.contact.principal;
    exports io.joshuasalcedo.accounting.domain.contact.vendor;
    exports io.joshuasalcedo.accounting.domain.income.commission;
    exports io.joshuasalcedo.accounting.domain.income.invoice;
    exports io.joshuasalcedo.accounting.domain.income.payment;
    exports io.joshuasalcedo.accounting.domain.liability.bill;
    exports io.joshuasalcedo.accounting.domain.liability.payment;
    exports io.joshuasalcedo.accounting.domain.liability.tax;
    exports io.joshuasalcedo.accounting.application;
    exports io.joshuasalcedo.accounting.application.dto;
    exports io.joshuasalcedo.accounting.application.repository;
    exports io.joshuasalcedo.accounting.application.template;
}
