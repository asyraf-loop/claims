alter table claim_accounts rename column username to account_id;

update claim_accounts
set enabled = false, credential_version = credential_version + 1
where email is null and enabled = true;

alter table claim_accounts add constraint enabled_accounts_require_email
check (enabled = false or email is not null);
