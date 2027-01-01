-- Maker-checker approval, owned by the approval module (ADR 0011, issue #5): the Approval Requests of
-- every kind, and each tenant's setting for how long one may wait. Both tables carry tenant_id in
-- their keys, with row-level security forced (ADR 0008).
--
-- The approval module enforces the rules; this table refuses the worst breaches again, whoever
-- writes: a request starts Pending, what was asked never changes, a decision is final, and nobody
-- approves or rejects a request they made or that is about them.

create table approval_request (
    tenant_id          varchar(32)  not null default current_tenant_id()
                       check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    id                 bigint generated always as identity,
    kind               varchar(40)  not null check (kind ~ '^[A-Z][A-Z0-9_]{0,39}$'),
    -- The record the request is about, in the owning module's terms (e.g. STAFF_MEMBER and a username).
    subject_type       varchar(64)  not null check (length(btrim(subject_type)) > 0),
    subject_id         varchar(100) not null check (length(btrim(subject_id)) > 0),
    -- The staff member the request is about, who may not check it; NULL when it is about no one.
    about_username     varchar(255),
    maker              varchar(255) not null,
    maker_branch_code  varchar(10)  not null,
    before             jsonb,
    after              jsonb        not null,
    made_at            timestamptz  not null,
    business_date      date         not null,
    -- The last business date on which it can be decided, fixed when it is made.
    last_decision_date date         not null,
    status             varchar(16)  not null
                       check (status in ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN', 'EXPIRED')),
    -- NULL while Pending, and for an expired request, which nobody decided.
    decided_by         varchar(255),
    decided_at         timestamptz,
    reason             varchar(500) check (length(btrim(reason)) > 0),
    -- The last approval attempt that another system's failure stopped: a fixed code, never its message.
    last_error         varchar(64),
    last_error_at      timestamptz,
    constraint approval_request_pkey primary key (tenant_id, id),
    constraint approval_request_dates_check check (last_decision_date >= business_date),
    constraint approval_request_decided_at_check check ((status = 'PENDING') = (decided_at is null)),
    constraint approval_request_decided_by_check check ((status in ('PENDING', 'EXPIRED')) = (decided_by is null)),
    constraint approval_request_reason_given_check check ((status = 'REJECTED') = (reason is not null)),
    constraint approval_request_checker_check check (
        status not in ('APPROVED', 'REJECTED')
        or (decided_by <> maker and decided_by is distinct from about_username)),
    constraint approval_request_withdrawn_check check (status <> 'WITHDRAWN' or decided_by = maker),
    constraint approval_request_error_check check ((last_error is null) = (last_error_at is null))
);

-- At most one Pending request per subject.
create unique index approval_request_pending_key on approval_request (tenant_id, subject_type, subject_id)
    where status = 'PENDING';
-- Overdue requests, and GET /api/approvals by status.
create index approval_request_status_idx on approval_request (tenant_id, status, last_decision_date);
create index approval_request_maker_idx on approval_request (tenant_id, maker, id);

-- How many business days a tenant's requests may wait. A tenant without a row gets the default, 5.
create table approval_setting (
    tenant_id            varchar(32) not null default current_tenant_id()
                         check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    expiry_business_days integer     not null check (expiry_business_days between 1 and 60),
    constraint approval_setting_pkey primary key (tenant_id)
);

alter table approval_request enable row level security;
alter table approval_request force row level security;
create policy tenant_isolation on approval_request
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table approval_setting enable row level security;
alter table approval_setting force row level security;
create policy tenant_isolation on approval_setting
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- V4's default privileges granted select, insert, update and delete on every new table; narrow them.
-- The setting is a parameter: the application only reads it.
revoke insert, update, delete, truncate, references, trigger on approval_setting from cbs_app;
revoke update, delete, truncate, references, trigger on approval_request from cbs_app;
grant update (status, decided_by, decided_at, reason, last_error, last_error_at) on approval_request to cbs_app;

-- Messages name only the request's id, never its values.
create function approval_request_guard() returns trigger
    language plpgsql
as $$
begin
    if tg_op = 'INSERT' then
        if new.status <> 'PENDING' then
            raise exception 'an approval request must start as PENDING' using errcode = 'check_violation';
        end if;
        return new;
    end if;
    if old.status <> 'PENDING' then
        raise exception 'approval request % is already decided', old.id using errcode = 'check_violation';
    end if;
    if (new.tenant_id, new.id, new.kind, new.subject_type, new.subject_id, new.about_username, new.maker,
            new.maker_branch_code, new.before, new.after, new.made_at, new.business_date, new.last_decision_date)
        is distinct from
       (old.tenant_id, old.id, old.kind, old.subject_type, old.subject_id, old.about_username, old.maker,
            old.maker_branch_code, old.before, old.after, old.made_at, old.business_date, old.last_decision_date) then
        raise exception 'what approval request % asks for cannot be changed', old.id using errcode = 'check_violation';
    end if;
    return new;
end
$$;

create trigger approval_request_guard
    before insert or update on approval_request
    for each row execute function approval_request_guard();
