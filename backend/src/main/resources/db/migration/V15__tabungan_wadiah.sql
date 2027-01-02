-- Tabungan wadiah (issue #53): DPS approvals, owned by the shariagovernance module, and the products,
-- accounts and movements of the deposit module. Every table carries tenant_id in its keys, with row-level
-- security forced (ADR 0008). CIF numbers, branches and journal numbers belong to other modules, so
-- they have no foreign key. The one exception is the DPS approval of a product version: no version may exist without it.
--
-- The modules enforce the rules; these tables refuse the worst breaches again, whoever writes. Messages
-- name columns and sequences, never an account number or an amount.

-- One decision of the tenant's Dewan Pengawas Syariah, on one version of a product or parameter.
create table dps_approval (
    tenant_id           varchar(32)  not null default current_tenant_id()
                        check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    id                  bigint       generated always as identity,
    subject_type        varchar(40)  not null check (subject_type ~ '^[A-Z][A-Z0-9_]{0,39}$'),
    subject_id          varchar(100) not null check (length(btrim(subject_id)) > 0),
    fatwa               varchar(100) not null check (length(btrim(fatwa)) > 0),
    -- The signed opinion that the approval rests on.
    opinion_number      varchar(100) not null check (length(btrim(opinion_number)) > 0),
    opinion_date        date         not null,
    -- The DPS member who approved it here.
    approved_by         varchar(255) not null check (length(btrim(approved_by)) > 0),
    business_date       date         not null,
    approval_request_id bigint       not null,
    recorded_at         timestamptz  not null,
    constraint dps_approval_pkey primary key (tenant_id, id),
    constraint dps_approval_opinion_date_check check (opinion_date <= business_date)
);

-- The terms of a product from one DPS approval until the next; the highest version is the one in force.
-- An account keeps the version it was opened under.
create table tabungan_product_version (
    tenant_id             varchar(32)   not null default current_tenant_id()
                          check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    product_code          varchar(20)   not null check (product_code ~ '^[A-Z][A-Z0-9_]{0,19}$'),
    version               integer       not null check (version >= 1),
    name                  varchar(100)  not null check (length(btrim(name)) > 0),
    akad                  varchar(16)   not null check (akad in ('WADIAH')),
    minimum_first_deposit numeric(19,2) not null check (minimum_first_deposit >= 0),
    minimum_balance       numeric(19,2) not null check (minimum_balance >= 0),
    dps_approval_id       bigint        not null,
    constraint tabungan_product_version_pkey primary key (tenant_id, product_code, version),
    constraint tabungan_product_version_dps_approval_key unique (tenant_id, dps_approval_id),
    constraint tabungan_product_version_dps_approval_fkey foreign key (tenant_id, dps_approval_id)
        references dps_approval (tenant_id, id)
);

-- One account of one customer. Only its balance ever changes, and only together with a movement.
create table tabungan_account (
    tenant_id           varchar(32)   not null default current_tenant_id()
                        check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    account_number      varchar(12)   not null check (account_number ~ '^[0-9]{12}$'),
    cif_number          varchar(10)   not null check (cif_number ~ '^[0-9]{10}$'),
    product_code        varchar(20)   not null,
    product_version     integer       not null,
    -- The customer's home branch.
    branch_code         varchar(10)   not null check (length(btrim(branch_code)) > 0),
    opened_on           date          not null,
    balance             numeric(19,2) not null,
    -- The customer signed the akad, and was told that a bonus is voluntary and not promised.
    akad_confirmed      boolean       not null check (akad_confirmed),
    maker               varchar(255)  not null,
    checker             varchar(255)  not null,
    approval_request_id bigint        not null,
    created_at          timestamptz   not null,
    constraint tabungan_account_pkey primary key (tenant_id, account_number),
    constraint tabungan_account_product_fkey foreign key (tenant_id, product_code, product_version)
        references tabungan_product_version (tenant_id, product_code, version),
    constraint tabungan_account_balance_check check (balance >= 0),
    constraint tabungan_account_checker_check check (checker <> maker)
);

create index tabungan_account_cif_idx on tabungan_account (tenant_id, cif_number);

-- One change of an account's balance. amount is signed: positive adds to the balance.
create table tabungan_movement (
    tenant_id       varchar(32)   not null default current_tenant_id()
                    check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    account_number  varchar(12)   not null,
    sequence        integer       not null check (sequence >= 1),
    type            varchar(16)   not null,
    amount          numeric(19,2) not null,
    balance_after   numeric(19,2) not null,
    -- Where the cash moved, which may be another branch than the account's.
    cash_branch_code varchar(10)  not null check (length(btrim(cash_branch_code)) > 0),
    business_date   date          not null,
    occurred_at     timestamptz   not null,
    made_by         varchar(255)  not null,
    -- The journal posted with it. NULL for a reversal, whose journal the ledger numbers afterwards and
    -- links to the original's.
    journal_number  bigint,
    idempotency_key varchar(100),
    -- The sequence of the movement that this one undoes.
    reverses        integer,
    constraint tabungan_movement_pkey primary key (tenant_id, account_number, sequence),
    constraint tabungan_movement_account_fkey foreign key (tenant_id, account_number)
        references tabungan_account (tenant_id, account_number),
    constraint tabungan_movement_reverses_fkey foreign key (tenant_id, account_number, reverses)
        references tabungan_movement (tenant_id, account_number, sequence),
    constraint tabungan_movement_reverses_key unique (tenant_id, account_number, reverses),
    constraint tabungan_movement_journal_key unique (tenant_id, journal_number),
    constraint tabungan_movement_idempotency_key unique (tenant_id, idempotency_key),
    constraint tabungan_movement_balance_check check (balance_after >= 0),
    constraint tabungan_movement_type_check check (
        (type = 'CASH_DEPOSIT' and amount > 0) or (type = 'CASH_WITHDRAWAL' and amount < 0) or (type = 'REVERSAL' and amount <> 0)),
    constraint tabungan_movement_reversal_check check (
        (type = 'REVERSAL') = (reverses is not null)
        and (type = 'REVERSAL') = (journal_number is null)
        and (type = 'REVERSAL') = (idempotency_key is null))
);

create index tabungan_movement_business_date_idx on tabungan_movement (tenant_id, account_number, business_date);

-- The last account number each tenant gave, without its check digit.
create table tabungan_counter (
    tenant_id   varchar(32) not null default current_tenant_id()
                check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    last_number bigint      not null check (last_number between 0 and 99999999999),
    constraint tabungan_counter_pkey primary key (tenant_id)
);

-- Each movement follows from the one before it, and a reversal offsets its original exactly.
create function tabungan_movement_check() returns trigger
    language plpgsql
    -- Temporary tables are searched last, so none can stand in for the real ones.
    set search_path = pg_catalog, public, pg_temp
as $$
declare
    previous tabungan_movement%rowtype;
    original tabungan_movement%rowtype;
begin
    select * into previous from tabungan_movement
    where tenant_id = new.tenant_id and account_number = new.account_number
    order by sequence desc limit 1;
    if new.sequence <> coalesce(previous.sequence, 0) + 1 then
        raise exception 'movement % is out of sequence', new.sequence using errcode = 'check_violation';
    end if;
    if new.balance_after <> coalesce(previous.balance_after, 0) + new.amount then
        raise exception 'movement % does not follow from the balance before it', new.sequence using errcode = 'check_violation';
    end if;
    if new.business_date < previous.business_date then
        raise exception 'movement % is dated before the one before it', new.sequence using errcode = 'check_violation';
    end if;
    if new.reverses is not null then
        select * into original from tabungan_movement
        where tenant_id = new.tenant_id and account_number = new.account_number and sequence = new.reverses;
        if original.type = 'REVERSAL' or new.amount is distinct from -original.amount then
            raise exception 'movement % does not offset movement %', new.sequence, new.reverses using errcode = 'check_violation';
        end if;
    end if;
    return new;
end
$$;

create trigger tabungan_movement_follows
    before insert on tabungan_movement
    for each row execute function tabungan_movement_check();

-- By the time a transaction commits, an account's balance is that after its last movement.
create function tabungan_balance_check() returns trigger
    language plpgsql
    set search_path = pg_catalog, public, pg_temp
as $$
declare
    held numeric(19,2);
    moved numeric(19,2);
begin
    select balance into held from tabungan_account
    where tenant_id = new.tenant_id and account_number = new.account_number;
    select balance_after into moved from tabungan_movement
    where tenant_id = new.tenant_id and account_number = new.account_number
    order by sequence desc limit 1;
    if held <> coalesce(moved, 0) then
        raise exception 'an account balance differs from its movements' using errcode = 'check_violation';
    end if;
    return null;
end
$$;

create constraint trigger tabungan_account_balance_moved
    after insert or update on tabungan_account
    deferrable initially deferred
    for each row execute function tabungan_balance_check();

create constraint trigger tabungan_movement_balance_moved
    after insert on tabungan_movement
    deferrable initially deferred
    for each row execute function tabungan_balance_check();

alter table dps_approval enable row level security;
alter table dps_approval force row level security;
create policy tenant_isolation on dps_approval
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table tabungan_product_version enable row level security;
alter table tabungan_product_version force row level security;
create policy tenant_isolation on tabungan_product_version
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table tabungan_account enable row level security;
alter table tabungan_account force row level security;
create policy tenant_isolation on tabungan_account
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table tabungan_movement enable row level security;
alter table tabungan_movement force row level security;
create policy tenant_isolation on tabungan_movement
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table tabungan_counter enable row level security;
alter table tabungan_counter force row level security;
create policy tenant_isolation on tabungan_counter
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- V4's default privileges granted select, insert, update and delete on every new table; narrow them.
revoke update, delete, truncate, references, trigger on dps_approval, tabungan_product_version, tabungan_movement from cbs_app;
revoke update, delete, truncate, references, trigger on tabungan_account from cbs_app;
grant update (balance) on tabungan_account to cbs_app;
revoke delete, truncate, references, trigger on tabungan_counter from cbs_app;
