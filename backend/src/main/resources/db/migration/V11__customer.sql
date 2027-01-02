-- Customer records (CIF), owned by the customer module (issue #35), and Approval Requests that are
-- limited to one branch, which those records need. Every table carries tenant_id in its keys, with
-- row-level security forced (ADR 0008).
--
-- The customer module enforces the rules; these tables refuse the worst breaches again, whoever
-- writes. Check constraints are named or simple enough that no message repeats a customer's data.

-- The branch a request is about, when its record belongs to one. Only that branch's staff and HQ may
-- see or act on it. Null for requests that are not limited to a branch, such as staff changes.
alter table approval_request
    add column branch_code varchar(10) check (length(btrim(branch_code)) > 0);

create or replace function approval_request_guard() returns trigger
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
    if (new.tenant_id, new.id, new.kind, new.subject_type, new.subject_id, new.about_username, new.branch_code, new.maker,
            new.maker_branch_code, new.before, new.after, new.made_at, new.business_date, new.last_decision_date)
        is distinct from
       (old.tenant_id, old.id, old.kind, old.subject_type, old.subject_id, old.about_username, old.branch_code, old.maker,
            old.maker_branch_code, old.before, old.after, old.made_at, old.business_date, old.last_decision_date) then
        raise exception 'what approval request % asks for cannot be changed', old.id using errcode = 'check_violation';
    end if;
    return new;
end
$$;

-- One customer of the tenant. Only individuals for now: adult Indonesian citizens who act for
-- themselves. The home branch is a branch of the branch module, so it has no foreign key.
create table customer (
    tenant_id             varchar(32)   not null default current_tenant_id()
                          check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    cif_number            varchar(10)   not null check (cif_number ~ '^[0-9]{10}$'),
    customer_type         varchar(16)   not null default 'INDIVIDUAL' check (customer_type in ('INDIVIDUAL')),
    home_branch_code      varchar(10)   not null check (length(btrim(home_branch_code)) > 0),
    nik                   varchar(16)   not null check (nik ~ '^[0-9]{16}$'),
    full_name             varchar(200)  not null check (length(btrim(full_name)) > 0),
    alias                 varchar(200)  check (length(btrim(alias)) > 0),
    birth_date            date          not null,
    birth_place           varchar(100)  not null check (length(btrim(birth_place)) > 0),
    gender                varchar(8)    not null check (gender in ('MALE', 'FEMALE')),
    marital_status        varchar(16)   not null check (marital_status in ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED')),
    nationality           varchar(2)    not null check (nationality = 'ID'),
    mother_maiden_name    varchar(200)  not null check (length(btrim(mother_maiden_name)) > 0),
    -- As on the KTP.
    address_street        varchar(200) not null check (length(btrim(address_street)) > 0),
    address_kelurahan     varchar(100) not null check (length(btrim(address_kelurahan)) > 0),
    address_kecamatan     varchar(100) not null check (length(btrim(address_kecamatan)) > 0),
    address_city          varchar(100) not null check (length(btrim(address_city)) > 0),
    address_province      varchar(100) not null check (length(btrim(address_province)) > 0),
    address_postal_code   varchar(5) not null check (address_postal_code ~ '^[0-9]{5}$'),
    -- Where the customer lives, when that is somewhere else.
    current_street        varchar(200) check (length(btrim(current_street)) > 0),
    current_kelurahan     varchar(100) check (length(btrim(current_kelurahan)) > 0),
    current_kecamatan     varchar(100) check (length(btrim(current_kecamatan)) > 0),
    current_city          varchar(100) check (length(btrim(current_city)) > 0),
    current_province      varchar(100) check (length(btrim(current_province)) > 0),
    current_postal_code   varchar(5) check (current_postal_code ~ '^[0-9]{5}$'),
    mobile_number         varchar(16)   not null check (mobile_number ~ '^[+]?[0-9]{8,15}$'),
    email                 varchar(254)  check (length(btrim(email)) > 0),
    occupation            varchar(100)  not null check (length(btrim(occupation)) > 0),
    employer_name         varchar(200)  check (length(btrim(employer_name)) > 0),
    employer_address      varchar(300)  check (length(btrim(employer_address)) > 0),
    employer_phone        varchar(16)   check (employer_phone ~ '^[+]?[0-9]{5,15}$'),
    source_of_funds       varchar(16)   not null
                          check (source_of_funds in ('SALARY', 'BUSINESS', 'INVESTMENT', 'INHERITANCE', 'GIFT', 'OTHER')),
    source_of_funds_other varchar(100)  check (length(btrim(source_of_funds_other)) > 0),
    yearly_income         numeric(19,2) not null check (yearly_income >= 0),
    net_worth             numeric(19,2),
    purpose               varchar(16)   not null check (purpose in ('SAVING', 'INVESTMENT', 'TRANSACTION', 'FINANCING', 'OTHER')),
    purpose_other         varchar(100)  check (length(btrim(purpose_other)) > 0),
    acts_for_self         boolean       not null check (acts_for_self),
    pep_status            varchar(20)   not null check (pep_status in ('NONE', 'PEP', 'FAMILY_OR_ASSOCIATE')),
    created_at            timestamptz   not null,
    updated_at            timestamptz   not null,
    constraint customer_pkey primary key (tenant_id, cif_number),
    constraint customer_nik_key unique (tenant_id, nik),
    constraint customer_current_address_check check (
        num_nulls(current_street, current_kelurahan, current_kecamatan, current_city, current_province, current_postal_code)
            in (0, 6)),
    constraint customer_employer_check check (employer_name is not null or num_nonnulls(employer_address, employer_phone) = 0),
    constraint customer_source_of_funds_described_check check ((source_of_funds = 'OTHER') = (source_of_funds_other is not null)),
    constraint customer_purpose_described_check check ((purpose = 'OTHER') = (purpose_other is not null))
);

-- Search by the first letters of the name, and possible duplicates, which share a date of birth.
create index customer_name_idx on customer (tenant_id, lower(full_name) text_pattern_ops);
create index customer_birth_date_idx on customer (tenant_id, birth_date);

-- Every risk level a customer has had; the highest sequence is the one in force. The PEP status is the
-- one the level was given for: a politically exposed person, or their family or associate, is HIGH.
create table customer_risk_level (
    tenant_id           varchar(32)  not null default current_tenant_id()
                        check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    cif_number          varchar(10)  not null,
    sequence            integer      not null check (sequence >= 1),
    level               varchar(8)   not null check (level in ('LOW', 'MEDIUM', 'HIGH')),
    reason              varchar(500) not null check (length(btrim(reason)) > 0),
    pep_status          varchar(20)  not null check (pep_status in ('NONE', 'PEP', 'FAMILY_OR_ASSOCIATE')),
    business_date       date         not null,
    maker               varchar(255) not null,
    checker             varchar(255) not null,
    approval_request_id bigint       not null,
    recorded_at         timestamptz  not null,
    constraint customer_risk_level_pkey primary key (tenant_id, cif_number, sequence),
    constraint customer_risk_level_customer_fkey foreign key (tenant_id, cif_number)
        references customer (tenant_id, cif_number),
    constraint customer_risk_level_pep_check check (pep_status = 'NONE' or level = 'HIGH'),
    constraint customer_risk_level_checker_check check (checker <> maker)
);

-- The last CIF number each tenant gave. Applying any customer change locks the tenant's row until it
-- commits, so two changes cannot both miss each other in the check for duplicates.
create table customer_counter (
    tenant_id   varchar(32) not null default current_tenant_id()
                check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    last_number bigint      not null check (last_number between 0 and 9999999999),
    constraint customer_counter_pkey primary key (tenant_id)
);

alter table customer enable row level security;
alter table customer force row level security;
create policy tenant_isolation on customer
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table customer_risk_level enable row level security;
alter table customer_risk_level force row level security;
create policy tenant_isolation on customer_risk_level
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table customer_counter enable row level security;
alter table customer_counter force row level security;
create policy tenant_isolation on customer_counter
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- V4's default privileges granted select, insert, update and delete on every new table; narrow them.
-- A CIF is never deleted and keeps its number, type and home branch. Risk levels are only added.
revoke update, delete, truncate, references, trigger on customer from cbs_app;
grant update (
    nik, full_name, alias, birth_date, birth_place, gender, marital_status, nationality, mother_maiden_name,
    address_street, address_kelurahan, address_kecamatan, address_city, address_province, address_postal_code,
    current_street, current_kelurahan, current_kecamatan, current_city, current_province, current_postal_code,
    mobile_number, email, occupation, employer_name, employer_address, employer_phone, source_of_funds,
    source_of_funds_other, yearly_income, net_worth, purpose, purpose_other, acts_for_self, pep_status,
    updated_at
) on customer to cbs_app;
revoke update, delete, truncate, references, trigger on customer_risk_level from cbs_app;
revoke delete, truncate, references, trigger on customer_counter from cbs_app;
