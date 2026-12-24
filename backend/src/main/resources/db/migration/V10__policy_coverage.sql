create table policies (
    id uuid primary key,
    policy_number varchar(32) not null unique,
    claimant varchar(64) not null references claim_accounts(account_id),
    type varchar(16) not null check (type in ('MOTOR', 'PROPERTY')),
    starts_on date not null,
    ends_on date not null,
    currency varchar(3) not null,
    limit_amount decimal(14, 2) not null check (limit_amount > 0),
    deductible decimal(14, 2) not null check (deductible >= 0 and deductible <= limit_amount),
    check (starts_on <= ends_on)
);
create index policies_by_claimant on policies(claimant, policy_number);

alter table claims add column policy_id uuid references policies(id);
alter table claims add column coverage_finding varchar(96);
alter table claims add column maximum_payable decimal(14, 2);
