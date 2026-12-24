alter table claim_accounts add column staff_admin boolean not null default false;
alter table claim_accounts add column team varchar(64);
alter table claim_accounts add constraint staff_admin_is_officer check (staff_admin = false or role = 'OFFICER');
