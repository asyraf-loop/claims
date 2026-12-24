create table claim_notifications (
    id uuid primary key,
    claim_id uuid not null references claims(id),
    event_type varchar(32) not null check (event_type in ('INFORMATION_REQUESTED', 'SETTLED', 'REJECTED')),
    created_at timestamp with time zone not null,
    read_at timestamp with time zone
);
create index claim_notifications_by_claim on claim_notifications (claim_id, created_at);
