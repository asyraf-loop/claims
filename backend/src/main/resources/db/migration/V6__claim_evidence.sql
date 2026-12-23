create table claim_evidence (
    claim_id uuid not null references claims(id),
    id uuid not null,
    file_name varchar(128) not null,
    size_bytes integer not null check (size_bytes between 1 and 5242880),
    file_content blob not null,
    primary key (claim_id, id)
);

alter table claim_history add column evidence_id uuid;
alter table claim_history add constraint claim_history_evidence_fk
    foreign key (claim_id, evidence_id) references claim_evidence(claim_id, id);
