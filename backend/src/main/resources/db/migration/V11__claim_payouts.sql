create table claim_payouts (
    claim_id uuid not null references claims(id),
    method varchar(16) not null check (method in ('EXTERNAL', 'SANDBOX')),
    amount decimal(14,2) not null check (amount > 0),
    currency varchar(3) not null,
    recorded_by varchar(64) not null references claim_accounts(account_id),
    created_at timestamp with time zone not null default current_timestamp,
    paid_on date,
    destination varchar(64),
    reference varchar(120),
    primary key (claim_id, method),
    unique (method, reference)
);
