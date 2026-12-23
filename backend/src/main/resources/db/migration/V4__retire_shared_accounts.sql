alter table claim_accounts add column enabled boolean not null default true;
alter table claim_accounts add column activation_expires_at timestamp with time zone;

update claim_accounts
set enabled = false, recovery_hash = null, credential_version = credential_version + 1
where username in ('claimant', 'claimant2', 'officer', 'officer2')
  and email = concat(username, '@example.test');
