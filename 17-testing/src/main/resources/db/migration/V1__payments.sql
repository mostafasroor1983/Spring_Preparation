create table payments (
    id               varchar(36) primary key,
    idempotency_key  varchar(64) not null unique,
    debtor           varchar(34) not null,
    amount           numeric(19,4) not null check (amount > 0),
    fee              numeric(19,4) not null,
    currency         varchar(3) not null,
    status           varchar(16) not null,
    created_at       timestamp with time zone not null,
    version          bigint not null default 0
);
create index ix_payments_debtor on payments (debtor, created_at);
