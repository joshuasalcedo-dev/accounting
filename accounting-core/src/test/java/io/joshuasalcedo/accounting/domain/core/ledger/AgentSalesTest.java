package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.report.IncomeStatement;
import io.joshuasalcedo.accounting.domain.core.service.ChartOfAccountsService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sales made as an agent: the gross sale shows, the platform's fee and the principal's share come off it,
 * and only the agent's commission is left as income.
 */
class AgentSalesTest {

    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);

    private final ChartOfAccounts chart = new ChartOfAccountsService().create(FiatCurrency.USD, List.of(
            Account.create(new AccountId("11000"), DetailType.AccountsReceivable.ACCOUNTS_RECEIVABLE_A_R,
                    "Accounts receivable", FiatCurrency.USD),
            Account.create(new AccountId("40010"), DetailType.Income.GROSS_SALES_AS_AGENT,
                    "Sales for creators", FiatCurrency.USD),
            Account.create(new AccountId("40020"), DetailType.Income.PLATFORM_FEES_ON_AGENT_SALES,
                    "Platform fees", FiatCurrency.USD),
            Account.create(new AccountId("40030"), DetailType.Income.PRINCIPALS_SHARE,
                    "Creator's share", FiatCurrency.USD)));

    @Test
    void onlyTheCommissionIsIncome() {
        // a $100 sale: the platform keeps $20, the creator is paid $80
        JournalEntry sale = JournalEntry.create(chart, DAY, "Sales for the creator")
                .credit(account("40010"), new BigDecimal("100"))
                .debit(account("40020"), new BigDecimal("20"))
                .debit(account("40030"), new BigDecimal("80"));
        sale.post(chart);
        // the agent invoices 10% of the $80: that much of the creator's share is the agent's
        JournalEntry invoice = JournalEntry.create(chart, DAY, "Invoice: 10% of net sales")
                .debit(account("11000"), new BigDecimal("8"))
                .credit(account("40030"), new BigDecimal("8"));
        invoice.post(chart);

        IncomeStatement statement = new Ledger(chart, List.of(sale, invoice)).incomeStatement(DAY, DAY);

        assertThat(statement.income().total()).isEqualByComparingTo("8");
        assertThat(statement.netIncome()).isEqualByComparingTo("8");
        assertThat(statement.balances()).extracting(b -> b.account().id().value() + " " + b.amountForCategory())
                .containsExactlyInAnyOrder("40010 100", "40020 -20", "40030 -72");
    }

    private Account account(String code) {
        return chart.find(new AccountId(code)).orElseThrow();
    }
}
