alter table claim_accounts add column email_verified_at timestamp with time zone;
alter table claim_accounts add column verification_hash varchar(64);
alter table claim_accounts add column verification_expires_at timestamp with time zone;
alter table claim_accounts add column verification_sent_at timestamp with time zone;
alter table claim_accounts add column mfa_secret varchar(180);
alter table claim_accounts add column mfa_last_step bigint;
