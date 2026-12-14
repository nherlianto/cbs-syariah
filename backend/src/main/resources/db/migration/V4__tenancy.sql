-- Tenancy foundation (ADR 0008). Every business table carries tenant_id in its primary and unique
-- keys, with row-level security enabled and forced. Flyway runs as the table owner; the application
-- connects as cbs_app, which owns nothing, so the policies always apply to it.
--
-- The tables from V1-V3 are recreated rather than altered: they held only single-bank dev data,
-- which is reset (issue #11). Tenants, their branches and business dates are created at onboarding;
-- the dev profile seeds two tenants from db/dev.

-- Recreating the tables deletes their rows, so stop unless they hold only what V1 and V2 inserted
-- (one business date and branch 001). The whole migration then rolls back and nothing is lost.
do $$
declare
    staff_rows  bigint := (select count(*) from staff_member);
    branch_rows bigint := (select count(*) from branch where (code, name) <> ('001', 'Kantor Pusat'));
begin
    if staff_rows > 0 or branch_rows > 0 then
        raise exception 'V4 (tenancy) would delete % staff_member row(s) and % branch row(s) added since V3. '
            'These tables have no tenant, so their rows cannot be kept. Back up anything needed, then reset this '
            'database (locally: docker compose -f infra/docker-compose.yml down -v) and migrate again.',
            staff_rows, branch_rows;
    end if;
end
$$;

-- The role that holds the application's table grants. Each environment logs in either as cbs_app
-- itself (created with LOGIN and a password before the first migration, as infra/postgres/init does
-- locally) or as its own login that is granted membership: grant cbs_app to <login>. The backend
-- refuses to start otherwise (DatabaseRoleCheck). Creating the role here, without login, only makes
-- sure the grants below have a target.
do $$
begin
    if not exists (select from pg_roles where rolname = 'cbs_app') then
        create role cbs_app nologin;
    end if;
end
$$;

-- The tenant of the current transaction, set with SET LOCAL app.tenant_id from the caller's token.
-- NULL when no tenant is set, so a comparison with it matches no row.
create function current_tenant_id() returns varchar
    language sql
    stable
    parallel safe
as $$
    select nullif(current_setting('app.tenant_id', true), '')
$$;

drop table staff_member;
drop table branch;
drop table business_date;

-- The tenant's business date (ADR 0006, amended by ADR 0008): one row per tenant, advanced only by
-- that tenant's EOD.
create table business_date (
    tenant_id     varchar(32) not null default current_tenant_id()
                  check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    business_date date        not null,
    eod_running   boolean     not null default false,
    constraint business_date_pkey primary key (tenant_id)
);

-- A tenant's branches, owned by the branch module. Codes are unique per tenant.
create table branch (
    tenant_id varchar(32) not null default current_tenant_id()
              check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    code      varchar(10) not null,
    name      text        not null,
    constraint branch_pkey primary key (tenant_id, code)
);

-- The staff directory, owned by the staff module. Login identities stay in Keycloak; username
-- matches the Keycloak username. branch_code is checked through the branch module's API, not a
-- foreign key, because each module owns its own tables (ADR 0002). Usernames and emails are unique
-- per tenant.
create table staff_member (
    tenant_id   varchar(32)  not null default current_tenant_id()
                check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    id          bigint generated always as identity,
    username    varchar(64)  not null,
    full_name   varchar(200) not null,
    email       varchar(254) not null,
    branch_code varchar(10)  not null,
    status      varchar(16)  not null check (status in ('ACTIVE', 'INACTIVE')),
    created_at  timestamptz  not null,
    updated_at  timestamptz  not null,
    constraint staff_member_pkey primary key (tenant_id, id),
    constraint staff_member_username_key unique (tenant_id, username)
);

create unique index staff_member_email_key on staff_member (tenant_id, lower(email));
create index staff_member_status_idx on staff_member (tenant_id, status, id);

-- Row-level security: a row is visible and writable only in a transaction of its own tenant.
alter table business_date enable row level security;
alter table business_date force row level security;
create policy tenant_isolation on business_date
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table branch enable row level security;
alter table branch force row level security;
create policy tenant_isolation on branch
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table staff_member enable row level security;
alter table staff_member force row level security;
create policy tenant_isolation on staff_member
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- The application reads and writes data; it never changes the schema.
revoke all on schema public from cbs_app;
grant usage on schema public to cbs_app;
grant select, insert, update, delete on business_date, branch, staff_member to cbs_app;
grant usage, select on all sequences in schema public to cbs_app;

-- Tables and sequences created by later migrations (run as this same owner) get the same grants.
alter default privileges in schema public grant select, insert, update, delete on tables to cbs_app;
alter default privileges in schema public grant usage, select on sequences to cbs_app;
