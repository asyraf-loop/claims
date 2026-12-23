alter table claim_accounts add column email varchar(254);
alter table claim_accounts add constraint claim_accounts_email_unique unique (email);

update claim_accounts
set email = concat(username, '@example.test')
where username in ('claimant', 'claimant2', 'officer', 'officer2');
