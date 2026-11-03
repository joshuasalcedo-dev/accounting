package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.application.repository.BalanceStore;
import io.joshuasalcedo.accounting.application.repository.BankAccountRepository;
import io.joshuasalcedo.accounting.application.repository.BankTransactionRepository;
import io.joshuasalcedo.accounting.application.repository.ChartOfAccountsRepository;
import io.joshuasalcedo.accounting.application.repository.ChartTemplateRepository;
import io.joshuasalcedo.accounting.application.repository.AuditSink;
import io.joshuasalcedo.accounting.application.repository.ImportRuleRepository;
import io.joshuasalcedo.accounting.application.repository.JournalEntryRepository;
import io.joshuasalcedo.accounting.application.repository.ReconciliationRepository;
import io.joshuasalcedo.accounting.application.repository.UnitOfWork;
import io.joshuasalcedo.accounting.domain.EventPublisher;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;

import java.util.Objects;

/**
 * Everything {@code AccountingService} needs from outside, in one place. The application builds
 * it once with its own implementations.
 *
 * @param templates the starter charts, e.g. {@code new ResourceChartTemplates()}
 * @param publisher receives every event after its change is committed
 * @param rates     exchange rates, for foreign-currency bank accounts and transfers
 * @param unitOfWork runs each change as one transaction; {@link UnitOfWork#none()} for in-memory use
 * @param balances   the daily totals behind every balance and report
 * @param audit      receives every committed change for an audit trail, without being waited for;
 *                   {@link AuditSink#none()} for none
 */
public record AccountingPorts(ChartOfAccountsRepository charts, ChartTemplateRepository templates,
                              JournalEntryRepository entries, BankAccountRepository bankAccounts,
                              BankTransactionRepository bankTransactions, ImportRuleRepository rules,
                              ReconciliationRepository reconciliations, EventPublisher publisher,
                              ExchangeRates rates, UnitOfWork unitOfWork, BalanceStore balances, AuditSink audit) {

    public AccountingPorts {
        Objects.requireNonNull(charts, "charts");
        Objects.requireNonNull(templates, "templates");
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(bankAccounts, "bankAccounts");
        Objects.requireNonNull(bankTransactions, "bankTransactions");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(reconciliations, "reconciliations");
        Objects.requireNonNull(publisher, "publisher");
        Objects.requireNonNull(rates, "rates");
        Objects.requireNonNull(unitOfWork, "unitOfWork");
        Objects.requireNonNull(balances, "balances");
        Objects.requireNonNull(audit, "audit");
    }
}
