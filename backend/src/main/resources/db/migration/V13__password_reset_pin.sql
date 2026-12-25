alter table claim_accounts add column password_reset_pin_hash varchar(255);
alter table claim_accounts add column password_reset_expires_at timestamp with time zone;
alter table claim_accounts add column password_reset_requested_at timestamp with time zone;
alter table claim_accounts add column password_reset_attempts integer not null default 0;
alter table claim_accounts add column password_reset_grant_hash varchar(64);
alter table claim_accounts add column password_reset_grant_expires_at timestamp with time zone;
