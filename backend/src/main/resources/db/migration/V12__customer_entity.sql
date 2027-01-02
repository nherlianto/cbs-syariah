-- Entities (badan usaha) as customers, owned by the customer module (issue #42). An entity has a CIF in
-- `customer` like an individual, and its own data, licences, owners and people in the tables below. Every
-- table carries tenant_id in its keys, with row-level security forced (ADR 0008).
--
-- The customer module enforces the rules; these tables refuse the worst breaches again, whoever writes.
-- No message repeats a customer's data.

-- `customer` keeps what both types have: name, address, current address (where an entity does business,
-- when that is not its registered address), phone, email, source of funds and purpose. The columns that
-- only an individual has are loosened here, and demanded again by customer_individual_check.
alter table customer
    drop constraint customer_customer_type_check,
    add constraint customer_type_check check (customer_type in ('INDIVIDUAL', 'ENTITY')),
    alter column nik drop not null,
    alter column birth_date drop not null,
    alter column birth_place drop not null,
    alter column gender drop not null,
    alter column marital_status drop not null,
    alter column nationality drop not null,
    alter column mother_maiden_name drop not null,
    alter column occupation drop not null,
    alter column yearly_income drop not null,
    alter column acts_for_self drop not null,
    alter column pep_status drop not null,
    add constraint customer_individual_check check (
        customer_type <> 'INDIVIDUAL'
        or num_nulls(nik, birth_date, birth_place, gender, marital_status, nationality, mother_maiden_name, occupation,
                     yearly_income, acts_for_self, pep_status) = 0),
    add constraint customer_entity_check check (
        customer_type <> 'ENTITY'
        or num_nonnulls(nik, alias, birth_date, birth_place, gender, marital_status, nationality, mother_maiden_name, occupation,
                        employer_name, employer_address, employer_phone, yearly_income, net_worth, acts_for_self, pep_status) = 0),
    drop constraint customer_source_of_funds_check,
    add constraint customer_source_of_funds_check check (case customer_type
        when 'INDIVIDUAL' then source_of_funds in ('SALARY', 'BUSINESS', 'INVESTMENT', 'INHERITANCE', 'GIFT', 'OTHER')
        else source_of_funds in ('REVENUE', 'CAPITAL', 'CONTRIBUTIONS', 'DONATIONS', 'FINANCING', 'OTHER') end),
    -- So that customer_entity can refer to entities only.
    add constraint customer_type_key unique (tenant_id, cif_number, customer_type);

-- Possible duplicates of an entity: the same name, whatever its capitals, spaces and punctuation.
create index customer_entity_name_idx on customer (tenant_id, regexp_replace(lower(full_name), '[^[:alnum:]]', '', 'g'))
    where customer_type = 'ENTITY';

-- What only an entity has. Its name, addresses and contact are in `customer`.
create table customer_entity (
    tenant_id           varchar(32)   not null default current_tenant_id()
                        check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    cif_number          varchar(10)   not null,
    customer_type       varchar(16)   not null default 'ENTITY' check (customer_type = 'ENTITY'),
    legal_form          varchar(16)   not null
                        check (legal_form in ('PT', 'PT_PERORANGAN', 'CV', 'FIRMA', 'KOPERASI', 'YAYASAN', 'PERKUMPULAN')),
    npwp                varchar(16)   not null check (npwp ~ '^[0-9]{16}$'),
    established_in      varchar(100)  not null check (length(btrim(established_in)) > 0),
    established_on      date          not null,
    -- The deed of establishment, or the statement of establishment of a PT Perorangan.
    deed_number         varchar(100)  not null check (length(btrim(deed_number)) > 0),
    deed_date           date          not null,
    amendment_number    varchar(100)  check (length(btrim(amendment_number)) > 0),
    amendment_date      date,
    -- At the Ministry of Law. A CV or firma may have none.
    registration_number varchar(100)  check (length(btrim(registration_number)) > 0),
    line_of_business    varchar(100)  not null check (length(btrim(line_of_business)) > 0),
    activities          varchar(1000) not null check (length(btrim(activities)) > 0),
    -- When the entity stated in writing who its beneficial owners are (POJK 8/2023, Pasal 33).
    owners_stated_on    date          not null,
    constraint customer_entity_pkey primary key (tenant_id, cif_number),
    constraint customer_entity_npwp_key unique (tenant_id, npwp),
    constraint customer_entity_customer_fkey foreign key (tenant_id, cif_number, customer_type)
        references customer (tenant_id, cif_number, customer_type),
    constraint customer_entity_amendment_check check (num_nulls(amendment_number, amendment_date) in (0, 2)),
    constraint customer_entity_registration_check check (registration_number is not null or legal_form in ('CV', 'FIRMA'))
);

create table customer_entity_licence (
    tenant_id   varchar(32)  not null default current_tenant_id()
                check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    cif_number  varchar(10)  not null,
    sequence    integer      not null check (sequence >= 1),
    type        varchar(8)   not null check (type in ('NIB', 'OTHER')),
    type_other  varchar(100) check (length(btrim(type_other)) > 0),
    number      varchar(100) not null check (length(btrim(number)) > 0),
    issued_on   date         not null,
    constraint customer_entity_licence_pkey primary key (tenant_id, cif_number, sequence),
    constraint customer_entity_licence_entity_fkey foreign key (tenant_id, cif_number)
        references customer_entity (tenant_id, cif_number),
    constraint customer_entity_licence_described_check check ((type = 'OTHER') = (type_other is not null))
);

create index customer_entity_licence_number_idx
    on customer_entity_licence (tenant_id, regexp_replace(lower(number), '[^[:alnum:]]', '', 'g'));

-- Who owns a PT, PT Perorangan, CV or firma. Nobody is listed twice, or two small shares could hide a large one.
create table customer_entity_owner (
    tenant_id       varchar(32)  not null default current_tenant_id()
                    check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    cif_number      varchar(10)  not null,
    sequence        integer      not null check (sequence >= 1),
    type            varchar(8)   not null check (type in ('PERSON', 'ENTITY')),
    name            varchar(200) not null check (length(btrim(name)) > 0),
    -- A person's NIK, or an entity's NPWP.
    identity_number varchar(16)  not null check (identity_number ~ '^[0-9]{16}$'),
    percentage      numeric(5,2) not null check (percentage > 0 and percentage <= 100),
    constraint customer_entity_owner_pkey primary key (tenant_id, cif_number, sequence),
    constraint customer_entity_owner_entity_fkey foreign key (tenant_id, cif_number)
        references customer_entity (tenant_id, cif_number),
    constraint customer_entity_owner_once_key unique (tenant_id, cif_number, type, identity_number)
);

-- The people behind an entity. One person can be management, representative and beneficial owner at once;
-- the columns of a role they do not have are empty.
create table customer_entity_person (
    tenant_id                varchar(32)   not null default current_tenant_id()
                             check (tenant_id ~ '^[a-z][a-z0-9]{1,31}$'),
    cif_number               varchar(10)   not null,
    sequence                 integer       not null check (sequence >= 1),
    nik                      varchar(16)   not null check (nik ~ '^[0-9]{16}$'),
    full_name                varchar(200)  not null check (length(btrim(full_name)) > 0),
    birth_date               date          not null,
    pep_status               varchar(20)   not null check (pep_status in ('NONE', 'PEP', 'FAMILY_OR_ASSOCIATE')),
    -- Management
    position                 varchar(100)  check (length(btrim(position)) > 0),
    -- Representative
    authority_basis          varchar(20)   check (authority_basis in ('POSITION', 'POWER_OF_ATTORNEY')),
    power_number             varchar(100)  check (length(btrim(power_number)) > 0),
    power_date               date,
    mobile_number            varchar(16)   check (mobile_number ~ '^[+]?[0-9]{8,15}$'),
    -- Beneficial owner (POJK 8/2023, Pasal 33)
    ownership_basis          varchar(16)   check (ownership_basis in ('OWNERSHIP', 'CONTROL', 'POSITION')),
    ownership_description    varchar(500)  check (length(btrim(ownership_description)) > 0),
    risk_level               varchar(8)    check (risk_level in ('LOW', 'MEDIUM', 'HIGH')),
    alias                    varchar(200)  check (length(btrim(alias)) > 0),
    birth_place              varchar(100)  check (length(btrim(birth_place)) > 0),
    gender                   varchar(8)    check (gender in ('MALE', 'FEMALE')),
    marital_status           varchar(16)   check (marital_status in ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED')),
    address_street           varchar(200)  check (length(btrim(address_street)) > 0),
    address_kelurahan        varchar(100)  check (length(btrim(address_kelurahan)) > 0),
    address_kecamatan        varchar(100)  check (length(btrim(address_kecamatan)) > 0),
    address_city             varchar(100)  check (length(btrim(address_city)) > 0),
    address_province         varchar(100)  check (length(btrim(address_province)) > 0),
    address_postal_code      varchar(5)    check (address_postal_code ~ '^[0-9]{5}$'),
    current_street           varchar(200)  check (length(btrim(current_street)) > 0),
    current_kelurahan        varchar(100)  check (length(btrim(current_kelurahan)) > 0),
    current_kecamatan        varchar(100)  check (length(btrim(current_kecamatan)) > 0),
    current_city             varchar(100)  check (length(btrim(current_city)) > 0),
    current_province         varchar(100)  check (length(btrim(current_province)) > 0),
    current_postal_code      varchar(5)    check (current_postal_code ~ '^[0-9]{5}$'),
    occupation               varchar(100)  check (length(btrim(occupation)) > 0),
    employer_name            varchar(200)  check (length(btrim(employer_name)) > 0),
    employer_address         varchar(300)  check (length(btrim(employer_address)) > 0),
    employer_phone           varchar(16)   check (employer_phone ~ '^[+]?[0-9]{5,15}$'),
    source_of_funds          varchar(16)
                             check (source_of_funds in ('SALARY', 'BUSINESS', 'INVESTMENT', 'INHERITANCE', 'GIFT', 'OTHER')),
    source_of_funds_other    varchar(100)  check (length(btrim(source_of_funds_other)) > 0),
    yearly_income            numeric(19,2) check (yearly_income >= 0),
    constraint customer_entity_person_pkey primary key (tenant_id, cif_number, sequence),
    constraint customer_entity_person_entity_fkey foreign key (tenant_id, cif_number)
        references customer_entity (tenant_id, cif_number),
    constraint customer_entity_person_nik_key unique (tenant_id, cif_number, nik),
    constraint customer_entity_person_role_check check (num_nonnulls(position, authority_basis, ownership_basis) > 0),
    constraint customer_entity_person_representative_check check (
        (authority_basis is null) = (mobile_number is null)
        and num_nonnulls(power_number, power_date) = case when authority_basis = 'POWER_OF_ATTORNEY' then 2 else 0 end
        and (authority_basis is distinct from 'POSITION' or position is not null)),
    constraint customer_entity_person_owner_check check (
        num_nonnulls(risk_level, birth_place, gender, marital_status, address_street, address_kelurahan, address_kecamatan,
                     address_city, address_province, address_postal_code, occupation, source_of_funds, yearly_income)
            = case when ownership_basis is null then 0 else 13 end
        and (ownership_basis is not null
             or num_nonnulls(ownership_description, alias, current_street, employer_name, source_of_funds_other) = 0)
        and (ownership_basis is distinct from 'CONTROL' or ownership_description is not null)
        and (ownership_basis is distinct from 'POSITION' or position is not null)),
    constraint customer_entity_person_pep_check check (pep_status = 'NONE' or risk_level is null or risk_level = 'HIGH'),
    constraint customer_entity_person_current_address_check check (
        num_nulls(current_street, current_kelurahan, current_kecamatan, current_city, current_province, current_postal_code)
            in (0, 6)),
    constraint customer_entity_person_employer_check check (
        employer_name is not null or num_nonnulls(employer_address, employer_phone) = 0),
    constraint customer_entity_person_funds_described_check check (
        (source_of_funds is not distinct from 'OTHER') = (source_of_funds_other is not null))
);

alter table customer_entity enable row level security;
alter table customer_entity force row level security;
create policy tenant_isolation on customer_entity
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table customer_entity_licence enable row level security;
alter table customer_entity_licence force row level security;
create policy tenant_isolation on customer_entity_licence
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table customer_entity_owner enable row level security;
alter table customer_entity_owner force row level security;
create policy tenant_isolation on customer_entity_owner
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

alter table customer_entity_person enable row level security;
alter table customer_entity_person force row level security;
create policy tenant_isolation on customer_entity_person
    using (tenant_id = current_tenant_id())
    with check (tenant_id = current_tenant_id());

-- V4's default privileges granted select, insert, update and delete on every new table; narrow them. An
-- entity is never deleted. An approved change replaces the lists; the audit log keeps what they held.
revoke update, delete, truncate, references, trigger on customer_entity from cbs_app;
grant update (
    legal_form, npwp, established_in, established_on, deed_number, deed_date, amendment_number, amendment_date,
    registration_number, line_of_business, activities, owners_stated_on
) on customer_entity to cbs_app;
revoke update, truncate, references, trigger on customer_entity_licence, customer_entity_owner, customer_entity_person from cbs_app;
