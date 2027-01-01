-- The general ledger, owned by the ledger module (ADR 0003, ADR 0013, issue #19): each tenant's chart
-- of accounts, its versioned journal templates, and its journals. Every table carries tenant_id in
-- its primary, unique and foreign keys, with row-level security forced (ADR 0008).
--
-- Journals are append-only: the application role may only read and insert them, and a trigger
-- rejects UPDATE and DELETE from every role, the owner included. A journal must balance overall and
-- within each branch; the ledger module checks that before it writes, and the triggers below check
-- it again here. Journal numbers come from journal_counter, one row per tenant, taken in the posting
-- transaction so that a rolled-back posting gives its number back.
--
-- Accounts and templates are configuration: the application only reads them. Each tenant's start
-- from a reference set at onboarding and template maintenance come later (issue #19 boundaries).

-- The tenant's chart of accounts. Codes are unique per tenant. One account may carry the RAK purpose:
-- the ledger posts the RAK lines it adds to balance each branch to that account.
create table gl_account (
    tenant_id varchar(32)  not null default current_tenant_id()
              check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    code      varchar(20)  not null check (code ~ '^[0-9A-Za-z][0-9A-Za-z.-]{0,19}$'),
    name      varchar(200) not null check (length(btrim(name)) > 0),
    purpose   varchar(16)  check (purpose in ('RAK')),
    constraint gl_account_pkey primary key (tenant_id, code),
    constraint gl_account_purpose_key unique (tenant_id, purpose)
);

-- A journal template: for one transaction type and product, the version in force from
-- effective_from until the next version's effective_from. Old versions are kept.
create table journal_template (
    tenant_id        varchar(32) not null default current_tenant_id()
                     check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    transaction_type varchar(40) not null check (transaction_type ~ '^[A-Z][A-Z0-9_]{0,39}$'),
    product          varchar(40) not null check (product ~ '^[A-Z][A-Z0-9_]{0,39}$'),
    version          integer     not null check (version >= 1),
    effective_from   date        not null,
    constraint journal_template_pkey primary key (tenant_id, transaction_type, product, version),
    constraint journal_template_effective_key unique (tenant_id, transaction_type, product, effective_from)
);

-- Each role of a template version: which side it posts to, on which GL account.
create table journal_template_line (
    tenant_id        varchar(32) not null default current_tenant_id()
                     check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    transaction_type varchar(40) not null,
    product          varchar(40) not null,
    version          integer     not null,
    role             varchar(40) not null check (role ~ '^[A-Z][A-Z0-9_]{0,39}$'),
    side             varchar(6)  not null check (side in ('DEBIT', 'CREDIT')),
    gl_account_code  varchar(20) not null,
    constraint journal_template_line_pkey primary key (tenant_id, transaction_type, product, version, role),
    constraint journal_template_line_template_fkey foreign key (tenant_id, transaction_type, product, version)
        references journal_template (tenant_id, transaction_type, product, version),
    constraint journal_template_line_gl_account_fkey foreign key (tenant_id, gl_account_code)
        references gl_account (tenant_id, code)
);

-- The last journal number each tenant used. Posting locks the tenant's row until it commits.
create table journal_counter (
    tenant_id   varchar(32) not null default current_tenant_id()
                check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    last_number bigint      not null check (last_number >= 0),
    constraint journal_counter_pkey primary key (tenant_id)
);

-- A posted journal. line_count fixes how many lines it has, so none can be added later.
create table journal (
    tenant_id        varchar(32)  not null default current_tenant_id()
                     check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    number           bigint       not null check (number >= 1),
    business_date    date         not null,
    posted_at        timestamptz  not null,
    transaction_type varchar(40)  not null,
    product          varchar(40)  not null,
    template_version integer      not null,
    idempotency_key  varchar(100) not null check (length(btrim(idempotency_key)) > 0),
    reference        varchar(100) not null check (length(btrim(reference)) > 0),
    posted_by        varchar(255) not null,
    line_count       integer      not null check (line_count >= 2),
    constraint journal_pkey primary key (tenant_id, number),
    constraint journal_idempotency_key unique (tenant_id, idempotency_key),
    constraint journal_template_fkey foreign key (tenant_id, transaction_type, product, template_version)
        references journal_template (tenant_id, transaction_type, product, version)
);

-- GET /api/journals: newest first, by business date range or reference.
create index journal_business_date_idx on journal (tenant_id, business_date, number);
create index journal_reference_idx on journal (tenant_id, reference);

-- One debit or credit line of a journal, in one branch's books.
create table journal_line (
    tenant_id       varchar(32)   not null default current_tenant_id()
                    check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    journal_number  bigint        not null,
    line_number     integer       not null check (line_number >= 1),
    role            varchar(40)   not null,
    gl_account_code varchar(20)   not null,
    branch_code     varchar(10)   not null,
    side            varchar(6)    not null check (side in ('DEBIT', 'CREDIT')),
    amount          numeric(19,2) not null check (amount > 0),
    -- True for the RAK lines the ledger adds to balance each branch; false for the caller's own lines.
    added_by_ledger boolean       not null default false,
    constraint journal_line_pkey primary key (tenant_id, journal_number, line_number),
    constraint journal_line_journal_fkey foreign key (tenant_id, journal_number)
        references journal (tenant_id, number),
    constraint journal_line_gl_account_fkey foreign key (tenant_id, gl_account_code)
        references gl_account (tenant_id, code)
);

-- Inquiry by GL account, and branch staff's view of their own branch's lines.
create index journal_line_gl_account_idx on journal_line (tenant_id, gl_account_code, branch_code, journal_number);
create index journal_line_branch_idx on journal_line (tenant_id, branch_code, journal_number);

alter table gl_account enable row level security;
alter table gl_account force row level security;
create policy tenant_isolation on gl_account
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table journal_template enable row level security;
alter table journal_template force row level security;
create policy tenant_isolation on journal_template
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table journal_template_line enable row level security;
alter table journal_template_line force row level security;
create policy tenant_isolation on journal_template_line
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table journal_counter enable row level security;
alter table journal_counter force row level security;
create policy tenant_isolation on journal_counter
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table journal enable row level security;
alter table journal force row level security;
create policy tenant_isolation on journal
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table journal_line enable row level security;
alter table journal_line force row level security;
create policy tenant_isolation on journal_line
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- V4's default privileges granted select, insert, update and delete on every new table; narrow them.
-- Configuration is read only. Journals are read and inserted only. The counter is read, created and
-- advanced (SELECT ... FOR UPDATE needs UPDATE), never deleted.
revoke insert, update, delete, truncate, references, trigger on gl_account, journal_template, journal_template_line from cbs_app;
revoke update, delete, truncate, references, trigger on journal, journal_line from cbs_app;
revoke delete, truncate, references, trigger on journal_counter from cbs_app;

create function ledger_append_only() returns trigger
    language plpgsql
as $$
begin
    raise exception '% is append-only: % is not allowed', tg_table_name, tg_op using errcode = 'insufficient_privilege';
end
$$;

create trigger journal_append_only
    before update or delete on journal
    for each row execute function ledger_append_only();

create trigger journal_line_append_only
    before update or delete on journal_line
    for each row execute function ledger_append_only();

-- Every journal that received lines in a statement must now have exactly line_count lines, and they
-- must balance overall and within each branch. The ledger inserts all of a journal's lines in one
-- statement, so this runs once per posting; lines added to a journal later break its line count.
-- Messages name only the journal number and branch code, never amounts.
create function journal_line_check_balanced() returns trigger
    language plpgsql
    -- Temporary tables are searched last, so none can stand in for the real ones.
    set search_path = pg_catalog, public, pg_temp
as $$
declare
    bad record;
begin
    for bad in
        select j.number, j.line_count, count(l.line_number) as lines,
               sum(case l.side when 'DEBIT' then l.amount else -l.amount end) as net
        from journal j
        join journal_line l on l.tenant_id = j.tenant_id and l.journal_number = j.number
        where (j.tenant_id, j.number) in (select distinct n.tenant_id, n.journal_number from new_lines n)
        group by j.tenant_id, j.number, j.line_count
        having count(l.line_number) <> j.line_count
            or sum(case l.side when 'DEBIT' then l.amount else -l.amount end) <> 0
    loop
        if bad.lines <> bad.line_count then
            raise exception 'journal % must have exactly its % lines, not %', bad.number, bad.line_count, bad.lines
                using errcode = 'check_violation';
        end if;
        raise exception 'journal % does not balance', bad.number using errcode = 'check_violation';
    end loop;

    for bad in
        select l.journal_number, l.branch_code
        from journal_line l
        where (l.tenant_id, l.journal_number) in (select distinct n.tenant_id, n.journal_number from new_lines n)
        group by l.tenant_id, l.journal_number, l.branch_code
        having sum(case l.side when 'DEBIT' then l.amount else -l.amount end) <> 0
    loop
        raise exception 'journal % does not balance in branch %', bad.journal_number, bad.branch_code
            using errcode = 'check_violation';
    end loop;
    return null;
end
$$;

create trigger journal_line_balanced
    after insert on journal_line
    referencing new table as new_lines
    for each statement execute function journal_line_check_balanced();

-- A journal must have its lines by the time its transaction commits.
create function journal_check_has_lines() returns trigger
    language plpgsql
    -- Temporary tables are searched last, so none can stand in for the real ones.
    set search_path = pg_catalog, public, pg_temp
as $$
declare
    lines bigint;
begin
    select count(*) into lines from journal_line where tenant_id = new.tenant_id and journal_number = new.number;
    if lines <> new.line_count then
        raise exception 'journal % must have exactly its % lines, not %', new.number, new.line_count, lines
            using errcode = 'check_violation';
    end if;
    return null;
end
$$;

create constraint trigger journal_has_lines
    after insert on journal
    deferrable initially deferred
    for each row execute function journal_check_has_lines();
