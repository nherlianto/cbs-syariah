-- The audit log, owned by the audit module (issue #6). One row per action, including views and
-- listings, written in the same transaction as the action. Append-only: the application role may
-- only read and insert, and a trigger rejects UPDATE and DELETE from every role, the owner included.
-- Only the owner can TRUNCATE (tests use it to start clean); the application has no such grant.
create table audit_record (
    tenant_id           varchar(32)  not null default current_tenant_id()
                        check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    id                  bigint generated always as identity,
    username            varchar(255) not null,
    branch_code         varchar(10)  not null,
    business_date       date         not null,
    occurred_at         timestamptz  not null,
    action              varchar(64)  not null,
    subject_type        varchar(64)  not null,
    subject_id          varchar(64),
    before              jsonb,
    after               jsonb,
    approval_request_id bigint,
    constraint audit_record_pkey primary key (tenant_id, id)
);

-- GET /api/audit: newest first, optionally for one subject and a business date range.
create index audit_record_occurred_idx on audit_record (tenant_id, occurred_at desc, id desc);
create index audit_record_subject_idx on audit_record (tenant_id, subject_type, subject_id, occurred_at desc, id desc);

alter table audit_record enable row level security;
alter table audit_record force row level security;
create policy tenant_isolation on audit_record
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- V4's default privileges granted update and delete; take them back.
revoke update, delete, truncate, references, trigger on audit_record from cbs_app;

create function audit_record_append_only() returns trigger
    language plpgsql
as $$
begin
    raise exception 'audit_record is append-only: % is not allowed', tg_op;
end
$$;

create trigger audit_record_append_only
    before update or delete on audit_record
    for each row execute function audit_record_append_only();
