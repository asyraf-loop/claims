create table claim_accounts (
    username varchar(64) primary key,
    password_hash varchar(100) not null,
    role varchar(16) not null check (role in ('CLAIMANT', 'OFFICER')),
    recovery_hash varchar(64),
    credential_version bigint not null default 0
);

create index claims_currency_incident on claims (currency, incident_date, id);
