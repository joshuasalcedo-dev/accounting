-- Accounting library schema. Standard SQL: written for PostgreSQL, also runs on H2.
-- Every statement is safe to run again (IF NOT EXISTS), so it can run at every start-up.
-- Ids are UUIDs stored as text; account ids are the 5-digit codes. Amounts are exact
-- DECIMAL(38,18), wide enough for crypto's 18 decimals. Never store money as FLOAT or REAL.
-- "version" is for optimistic locking: a save only succeeds if the row still has the version
-- it was loaded with.

-- ==== chart of accounts (one per business)

CREATE TABLE IF NOT EXISTS chart_of_accounts (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    base_currency   VARCHAR(10)  NOT NULL,
    closed_through  DATE,
    version         BIGINT       NOT NULL
);

CREATE TABLE IF NOT EXISTS chart_currency (
    chart_id  VARCHAR(36)  NOT NULL REFERENCES chart_of_accounts (id),
    line_no   INTEGER      NOT NULL,
    currency  VARCHAR(400) NOT NULL,
    PRIMARY KEY (chart_id, line_no)
);

CREATE TABLE IF NOT EXISTS account (
    id           VARCHAR(36)  NOT NULL UNIQUE,  -- the account's own UUID: other data links to the account by it
    chart_id     VARCHAR(36)  NOT NULL REFERENCES chart_of_accounts (id),
    account_id   VARCHAR(5)   NOT NULL,         -- the account code
    line_no      INTEGER      NOT NULL,
    name         VARCHAR(200) NOT NULL,
    detail_type  VARCHAR(100) NOT NULL,
    currency     VARCHAR(400) NOT NULL,
    active       BOOLEAN      NOT NULL,
    parent_id    VARCHAR(5),
    PRIMARY KEY (chart_id, account_id)
);

-- ==== journal entries

CREATE TABLE IF NOT EXISTS journal_entry (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    chart_id        VARCHAR(36)  NOT NULL REFERENCES chart_of_accounts (id),
    entry_date      DATE         NOT NULL,
    description     VARCHAR(500) NOT NULL,
    currency        VARCHAR(10)  NOT NULL,
    transaction_id  VARCHAR(36),
    reference_id    VARCHAR(100),
    status          VARCHAR(10)  NOT NULL CHECK (status IN ('DRAFT', 'POSTED', 'VOIDED')),
    kind            VARCHAR(10)  NOT NULL CHECK (kind IN ('STANDARD', 'CLOSING')),
    reversal_of     VARCHAR(36),
    reversed_by     VARCHAR(36),
    version         BIGINT       NOT NULL
);
CREATE INDEX IF NOT EXISTS journal_entry_by_date ON journal_entry (chart_id, entry_date);
CREATE INDEX IF NOT EXISTS journal_entry_by_reference ON journal_entry (chart_id, reference_id);
CREATE INDEX IF NOT EXISTS journal_entry_by_transaction ON journal_entry (transaction_id);

CREATE TABLE IF NOT EXISTS journal_line (
    entry_id          VARCHAR(36)    NOT NULL REFERENCES journal_entry (id),
    line_no           INTEGER        NOT NULL,
    account_id        VARCHAR(5)     NOT NULL,
    amount            DECIMAL(38, 18) NOT NULL CHECK (amount > 0),
    side              VARCHAR(6)     NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
    foreign_currency  VARCHAR(400),
    foreign_amount    DECIMAL(38, 18),
    rate_from         VARCHAR(400),
    rate_to           VARCHAR(400),
    rate              DECIMAL(38, 18),
    rate_date         DATE,
    PRIMARY KEY (entry_id, line_no)
);

CREATE INDEX IF NOT EXISTS journal_line_by_account ON journal_line (account_id, entry_id);

CREATE TABLE IF NOT EXISTS journal_line_tag (
    entry_id   VARCHAR(36)  NOT NULL REFERENCES journal_entry (id),
    line_no    INTEGER      NOT NULL,
    tag_key    VARCHAR(40)  NOT NULL,
    tag_value  VARCHAR(100) NOT NULL,
    PRIMARY KEY (entry_id, line_no, tag_key)
);
CREATE INDEX IF NOT EXISTS journal_line_tag_by_value ON journal_line_tag (tag_key, tag_value);

-- ==== bank accounts and their transactions

CREATE TABLE IF NOT EXISTS bank_account (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    chart_id        VARCHAR(36)  NOT NULL REFERENCES chart_of_accounts (id),
    account_id      VARCHAR(5)   NOT NULL,
    bank_name       VARCHAR(200) NOT NULL,
    branch          VARCHAR(200),
    account_holder  VARCHAR(200) NOT NULL,
    last_four       CHAR(4)      NOT NULL,
    version         BIGINT       NOT NULL,
    UNIQUE (chart_id, account_id)
);

CREATE TABLE IF NOT EXISTS bank_transaction (
    id               VARCHAR(36)     NOT NULL PRIMARY KEY,
    chart_id         VARCHAR(36)     NOT NULL REFERENCES chart_of_accounts (id),
    bank_account_id  VARCHAR(36)     NOT NULL REFERENCES bank_account (id),
    transaction_date DATE            NOT NULL,
    amount           DECIMAL(38, 18) NOT NULL,
    currency         VARCHAR(400)    NOT NULL,
    description      VARCHAR(1000)   NOT NULL,
    bank_reference   VARCHAR(1000),
    import_key       VARCHAR(1100)   NOT NULL,
    status           VARCHAR(12)     NOT NULL CHECK (status IN ('FOR_REVIEW', 'ADDED', 'MATCHED', 'EXCLUDED')),
    entry_id         VARCHAR(36),
    excluded_reason  VARCHAR(500),
    version          BIGINT          NOT NULL,
    UNIQUE (bank_account_id, import_key)
);
CREATE INDEX IF NOT EXISTS bank_transaction_by_status ON bank_transaction (bank_account_id, status);
CREATE INDEX IF NOT EXISTS bank_transaction_by_date ON bank_transaction (bank_account_id, transaction_date);
CREATE INDEX IF NOT EXISTS bank_transaction_by_entry ON bank_transaction (entry_id);

-- ==== import rules

CREATE TABLE IF NOT EXISTS import_rule (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    chart_id        VARCHAR(36)  NOT NULL REFERENCES chart_of_accounts (id),
    name            VARCHAR(200) NOT NULL,
    direction       VARCHAR(6)   NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT', 'BOTH')),
    match_mode      VARCHAR(3)   NOT NULL CHECK (match_mode IN ('ALL', 'ANY')),
    rule_action     VARCHAR(10)  NOT NULL CHECK (rule_action IN ('CATEGORIZE', 'EXCLUDE')),
    memo            VARCHAR(500),
    exclude_reason  VARCHAR(500),
    auto_add        BOOLEAN      NOT NULL,
    priority        INTEGER      NOT NULL,
    enabled         BOOLEAN      NOT NULL,
    version         BIGINT       NOT NULL
);
CREATE INDEX IF NOT EXISTS import_rule_by_chart ON import_rule (chart_id);

CREATE TABLE IF NOT EXISTS import_rule_bank_account (
    rule_id          VARCHAR(36) NOT NULL REFERENCES import_rule (id),
    bank_account_id  VARCHAR(36) NOT NULL,
    PRIMARY KEY (rule_id, bank_account_id)
);

CREATE TABLE IF NOT EXISTS import_rule_condition (
    rule_id      VARCHAR(36)     NOT NULL REFERENCES import_rule (id),
    line_no      INTEGER         NOT NULL,
    kind         VARCHAR(30)     NOT NULL,
    text_value   VARCHAR(500),
    amount_from  DECIMAL(38, 18),
    amount_to    DECIMAL(38, 18),
    PRIMARY KEY (rule_id, line_no)
);

CREATE TABLE IF NOT EXISTS import_rule_share (
    rule_id     VARCHAR(36)     NOT NULL REFERENCES import_rule (id),
    line_no     INTEGER         NOT NULL,
    account_id  VARCHAR(5)      NOT NULL,
    percentage  DECIMAL(38, 18) NOT NULL,
    PRIMARY KEY (rule_id, line_no)
);

-- ==== reconciliations

CREATE TABLE IF NOT EXISTS reconciliation (
    id                       VARCHAR(36)     NOT NULL PRIMARY KEY,
    chart_id                 VARCHAR(36)     NOT NULL REFERENCES chart_of_accounts (id),
    bank_account_id          VARCHAR(36)     NOT NULL REFERENCES bank_account (id),
    previous_statement_date  DATE,
    beginning_balance        DECIMAL(38, 18) NOT NULL,
    statement_date           DATE            NOT NULL,
    ending_balance           DECIMAL(38, 18) NOT NULL,
    status                   VARCHAR(12)     NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    completed_at             TIMESTAMP,
    version                  BIGINT          NOT NULL
);
CREATE INDEX IF NOT EXISTS reconciliation_by_bank_account ON reconciliation (bank_account_id, status, statement_date);

CREATE TABLE IF NOT EXISTS reconciliation_item (
    reconciliation_id  VARCHAR(36)     NOT NULL REFERENCES reconciliation (id),
    entry_id           VARCHAR(36)     NOT NULL,
    line_no            INTEGER         NOT NULL,
    item_date          DATE            NOT NULL,
    description        VARCHAR(500)    NOT NULL,
    amount             DECIMAL(38, 18) NOT NULL,
    PRIMARY KEY (reconciliation_id, entry_id)
);
CREATE INDEX IF NOT EXISTS reconciliation_item_by_entry ON reconciliation_item (entry_id);

-- ==== balance store: what was posted to each account on each day
-- Derived from the posted journal entries and kept in the same transaction as each posting.
-- Reports read it instead of every entry: its size depends on days and accounts, not entries.

CREATE TABLE IF NOT EXISTS account_daily_total (
    chart_id            VARCHAR(36)     NOT NULL REFERENCES chart_of_accounts (id),
    total_date          DATE            NOT NULL,
    account_id          VARCHAR(5)      NOT NULL,
    debit               DECIMAL(38, 18) NOT NULL,
    credit              DECIMAL(38, 18) NOT NULL,
    foreign_debit       DECIMAL(38, 18) NOT NULL,
    foreign_credit      DECIMAL(38, 18) NOT NULL,
    closing_debit       DECIMAL(38, 18) NOT NULL,
    closing_credit      DECIMAL(38, 18) NOT NULL,
    revaluation_debit   DECIMAL(38, 18) NOT NULL,
    revaluation_credit  DECIMAL(38, 18) NOT NULL,
    PRIMARY KEY (chart_id, total_date, account_id)
);

-- The same totals, per tag: what was posted to each account on each day for one tag value,
-- e.g. principal=acme. A line with two tags counts once under each.
CREATE TABLE IF NOT EXISTS account_daily_tag_total (
    chart_id            VARCHAR(36)     NOT NULL REFERENCES chart_of_accounts (id),
    tag_key             VARCHAR(40)     NOT NULL,
    tag_value           VARCHAR(100)    NOT NULL,
    total_date          DATE            NOT NULL,
    account_id          VARCHAR(5)      NOT NULL,
    debit               DECIMAL(38, 18) NOT NULL,
    credit              DECIMAL(38, 18) NOT NULL,
    foreign_debit       DECIMAL(38, 18) NOT NULL,
    foreign_credit      DECIMAL(38, 18) NOT NULL,
    closing_debit       DECIMAL(38, 18) NOT NULL,
    closing_credit      DECIMAL(38, 18) NOT NULL,
    revaluation_debit   DECIMAL(38, 18) NOT NULL,
    revaluation_credit  DECIMAL(38, 18) NOT NULL,
    PRIMARY KEY (chart_id, tag_key, tag_value, total_date, account_id)
);
