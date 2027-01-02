-- End of day (ADR 0006, issue #21): a tenant's EOD runs, the GL balances they leave behind, and which GL
-- account is each product's control account. Every table carries tenant_id first in its keys, with
-- row-level security forced (ADR 0008). Spring Batch's own tables are the exception, in the schema batch.

-- One attempt to close one business date of one tenant, owned by the eod module. Only its outcome changes, once.
create table eod_run (
    tenant_id           varchar(32) not null default current_tenant_id()
                        check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    id                  bigint generated always as identity,
    business_date       date        not null,
    next_business_date  date        not null,
    status              varchar(16) not null check (status in ('RUNNING', 'COMPLETED', 'FAILED', 'INTERRUPTED')),
    started_at          timestamptz not null,
    ended_at            timestamptz,
    approval_request_id bigint      not null,
    failure_code        varchar(64),
    mismatches          jsonb,
    constraint eod_run_pkey primary key (tenant_id, id),
    constraint eod_run_next_date_check check (next_business_date - business_date between 1 and 14),
    constraint eod_run_ended_check check ((status = 'RUNNING') = (ended_at is null)),
    constraint eod_run_failure_check check ((status = 'FAILED') = (failure_code is not null)),
    constraint eod_run_mismatches_check check (mismatches is null or status = 'FAILED')
);

create unique index eod_run_one_running on eod_run (tenant_id) where status = 'RUNNING';
create unique index eod_run_closed_once on eod_run (tenant_id, business_date) where status = 'COMPLETED';

-- The balance (debits minus credits) of a GL account in a branch at the end of a business date, owned by
-- the ledger module. Only the rows of the current business date can be written, so a closed date keeps its own.
create table gl_balance_snapshot (
    tenant_id       varchar(32)   not null default current_tenant_id()
                    check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    business_date   date          not null,
    gl_account_code varchar(20)   not null,
    branch_code     varchar(10)   not null,
    balance         numeric(19,2) not null,
    constraint gl_balance_snapshot_pkey primary key (tenant_id, business_date, gl_account_code, branch_code),
    constraint gl_balance_snapshot_gl_account_fkey foreign key (tenant_id, gl_account_code)
        references gl_account (tenant_id, code)
);

-- The GL account that carries the total of a product's subledger, owned by the ledger module.
create table control_account (
    tenant_id       varchar(32) not null default current_tenant_id()
                    check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    product         varchar(40) not null check (product ~ '^[A-Z][A-Z0-9_]{0,39}$'),
    gl_account_code varchar(20) not null,
    constraint control_account_pkey primary key (tenant_id, product),
    constraint control_account_gl_account_key unique (tenant_id, gl_account_code),
    constraint control_account_gl_account_fkey foreign key (tenant_id, gl_account_code)
        references gl_account (tenant_id, code)
);

alter table eod_run enable row level security;
alter table eod_run force row level security;
create policy tenant_isolation on eod_run
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table gl_balance_snapshot enable row level security;
alter table gl_balance_snapshot force row level security;
create policy tenant_isolation on gl_balance_snapshot
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table control_account enable row level security;
alter table control_account force row level security;
create policy tenant_isolation on control_account
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- V4's default privileges granted select, insert, update and delete on every new table; narrow them.
revoke update, delete, truncate, references, trigger on eod_run from cbs_app;
grant update (status, ended_at, failure_code, mismatches) on eod_run to cbs_app;
revoke update, truncate, references, trigger on gl_balance_snapshot from cbs_app;
revoke insert, update, delete, truncate, references, trigger on control_account from cbs_app;
-- A tenant's date is created at onboarding, never by the application, which only moves it.
revoke insert, delete, truncate, references, trigger on business_date from cbs_app;

create function eod_run_guard() returns trigger
    language plpgsql
as $$
begin
    if old.status <> 'RUNNING' then
        raise exception 'EOD run % has ended and cannot change', old.id using errcode = 'check_violation';
    end if;
    return new;
end
$$;

create trigger eod_run_guard
    before update on eod_run
    for each row execute function eod_run_guard();

-- Moving the date back would reopen the balances of a closed date.
create function business_date_guard() returns trigger
    language plpgsql
as $$
begin
    raise exception 'The business date can only move forward, not from % to %', old.business_date, new.business_date
        using errcode = 'check_violation';
end
$$;

create trigger business_date_guard
    before update on business_date
    for each row when (new.business_date < old.business_date) execute function business_date_guard();

create function gl_balance_snapshot_guard() returns trigger
    language plpgsql
    -- Temporary tables are searched last, so none can stand in for the real ones.
    set search_path = pg_catalog, public, pg_temp
as $$
declare
    written gl_balance_snapshot := case when tg_op = 'DELETE' then old else new end;
begin
    if tg_op = 'UPDATE'
        or not exists (select from business_date d
                       where d.tenant_id = written.tenant_id and d.business_date = written.business_date) then
        raise exception 'GL balances can only be written for the current business date, not %', written.business_date
            using errcode = 'insufficient_privilege';
    end if;
    return written;
end
$$;

create trigger gl_balance_snapshot_guard
    before insert or update or delete on gl_balance_snapshot
    for each row execute function gl_balance_snapshot_guard();

-- EOD acts with no staff member. Its records say so (issue #21, C2); every existing one is a person's.
alter table audit_record drop constraint audit_record_actor_kind_check;
alter table audit_record
    add constraint audit_record_actor_kind_check check (actor_kind in ('STAFF', 'PLATFORM_OPERATOR', 'SYSTEM'));

alter table journal
    add column posted_by_kind varchar(20) not null default 'STAFF'
        constraint journal_posted_by_kind_check check (posted_by_kind in ('STAFF', 'SYSTEM'));

-- Spring Batch 6.0.6's tables, from org/springframework/batch/core/schema-postgresql.sql. They are
-- bookkeeping shared by all tenants, with no tenant_id (ADR 0008, issue #21, C4): they hold run ids, step
-- names, times and statuses, and never a tenant's data. Compare them with Spring's script at each upgrade.
create schema batch;

create table batch.batch_job_instance (
    job_instance_id bigint       not null primary key,
    version         bigint,
    job_name        varchar(100) not null,
    job_key         varchar(32)  not null,
    constraint job_inst_un unique (job_name, job_key)
);

create table batch.batch_job_execution (
    job_execution_id bigint    not null primary key,
    version          bigint,
    job_instance_id  bigint    not null,
    create_time      timestamp not null,
    start_time       timestamp default null,
    end_time         timestamp default null,
    status           varchar(10),
    exit_code        varchar(2500),
    exit_message     varchar(2500),
    last_updated     timestamp,
    constraint job_inst_exec_fk foreign key (job_instance_id) references batch.batch_job_instance (job_instance_id)
);

create table batch.batch_job_execution_params (
    job_execution_id bigint       not null,
    parameter_name   varchar(100) not null,
    parameter_type   varchar(100) not null,
    parameter_value  varchar(2500),
    identifying      char(1)      not null,
    constraint job_exec_params_fk foreign key (job_execution_id) references batch.batch_job_execution (job_execution_id)
);

create table batch.batch_step_execution (
    step_execution_id  bigint       not null primary key,
    version            bigint       not null,
    step_name          varchar(100) not null,
    job_execution_id   bigint       not null,
    create_time        timestamp    not null,
    start_time         timestamp default null,
    end_time           timestamp default null,
    status             varchar(10),
    commit_count       bigint,
    read_count         bigint,
    filter_count       bigint,
    write_count        bigint,
    read_skip_count    bigint,
    write_skip_count   bigint,
    process_skip_count bigint,
    rollback_count     bigint,
    exit_code          varchar(2500),
    exit_message       varchar(2500),
    last_updated       timestamp,
    constraint job_exec_step_fk foreign key (job_execution_id) references batch.batch_job_execution (job_execution_id)
);

create table batch.batch_step_execution_context (
    step_execution_id  bigint        not null primary key,
    short_context      varchar(2500) not null,
    serialized_context text,
    constraint step_exec_ctx_fk foreign key (step_execution_id) references batch.batch_step_execution (step_execution_id)
);

create table batch.batch_job_execution_context (
    job_execution_id   bigint        not null primary key,
    short_context      varchar(2500) not null,
    serialized_context text,
    constraint job_exec_ctx_fk foreign key (job_execution_id) references batch.batch_job_execution (job_execution_id)
);

create sequence batch.batch_step_execution_seq maxvalue 9223372036854775807 no cycle;
create sequence batch.batch_job_execution_seq maxvalue 9223372036854775807 no cycle;
create sequence batch.batch_job_instance_seq maxvalue 9223372036854775807 no cycle;

grant usage on schema batch to cbs_app;
grant select, insert, update, delete on all tables in schema batch to cbs_app;
grant usage, select on all sequences in schema batch to cbs_app;
