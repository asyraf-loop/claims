create table claims (
    id uuid primary key,
    version bigint not null,
    claimant varchar(64) not null,
    officer varchar(64),
    type varchar(16) not null,
    incident_date date not null,
    description varchar(2000) not null,
    currency varchar(3) not null,
    estimated_loss decimal(14, 2) not null check (estimated_loss > 0),
    approved_amount decimal(14, 2) check (approved_amount > 0),
    status varchar(32) not null check (status in (
        'SUBMITTED', 'IN_REVIEW', 'AWAITING_INFORMATION', 'SETTLED', 'REJECTED')),
    updated_at timestamp with time zone not null
);

create table claim_history (
    claim_id uuid not null references claims(id),
    entry_index integer not null,
    occurred_at timestamp with time zone not null,
    event_type varchar(32) not null,
    actor varchar(64) not null,
    note varchar(2000),
    primary key (claim_id, entry_index)
);

create index claims_claimant_updated on claims (claimant, updated_at);
create index claims_status_currency on claims (status, currency);
