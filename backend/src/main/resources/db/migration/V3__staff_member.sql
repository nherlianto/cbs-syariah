-- The staff directory, owned by the staff module. Login identities stay in Keycloak; username
-- matches the Keycloak username. branch_code is checked through the branch module's API, not a
-- foreign key, because each module owns its own tables (ADR 0002).
create table staff_member (
    id          bigint generated always as identity primary key,
    username    varchar(64)  not null,
    full_name   varchar(200) not null,
    email       varchar(254) not null,
    branch_code varchar(10)  not null,
    status      varchar(16)  not null check (status in ('ACTIVE', 'INACTIVE')),
    created_at  timestamptz  not null,
    updated_at  timestamptz  not null,
    constraint staff_member_username_key unique (username)
);

create unique index staff_member_email_key on staff_member (lower(email));
create index staff_member_status_idx on staff_member (status, id);
