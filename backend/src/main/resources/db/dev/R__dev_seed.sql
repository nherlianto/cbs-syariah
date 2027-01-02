-- Dev-only seed, applied by Flyway under the dev profile (application-dev.yml). Never on in
-- production. Two tenants whose directory records match the users in infra/keycloak/cbs-realm.json;
-- DevSeedTests keeps the two in step. Rows are written under each tenant's app.tenant_id, so the
-- seed works whether or not the migrating role bypasses row-level security.

select set_config('app.tenant_id', 'bprsa', true);

insert into business_date (business_date) values (current_date) on conflict do nothing;
insert into branch (code, name) values
    ('001', 'Kantor Pusat BPRS A'),
    ('002', 'Cabang Satu BPRS A')
on conflict do nothing;
insert into staff_member (username, full_name, email, branch_code, status, created_at, updated_at) values
    ('bprsa.hq1',     'Dev HQ Satu A',    'bprsa.hq1@example.invalid',     '001', 'ACTIVE', now(), now()),
    ('bprsa.hq2',     'Dev HQ Dua A',     'bprsa.hq2@example.invalid',     '001', 'ACTIVE', now(), now()),
    ('bprsa.teller1', 'Dev Teller A',     'bprsa.teller1@example.invalid', '002', 'ACTIVE', now(), now()),
    ('bprsa.spv1',    'Dev Supervisor A', 'bprsa.spv1@example.invalid',    '002', 'ACTIVE', now(), now()),
    ('bprsa.dps1',    'Dev DPS A',        'bprsa.dps1@example.invalid',    '001', 'ACTIVE', now(), now())
on conflict do nothing;

select set_config('app.tenant_id', 'bprsb', true);

insert into business_date (business_date) values (current_date) on conflict do nothing;
insert into branch (code, name) values
    ('001', 'Kantor Pusat BPRS B'),
    ('002', 'Cabang Satu BPRS B')
on conflict do nothing;
insert into staff_member (username, full_name, email, branch_code, status, created_at, updated_at) values
    ('bprsb.hq1',     'Dev HQ Satu B',    'bprsb.hq1@example.invalid',     '001', 'ACTIVE', now(), now()),
    ('bprsb.hq2',     'Dev HQ Dua B',     'bprsb.hq2@example.invalid',     '001', 'ACTIVE', now(), now()),
    ('bprsb.teller1', 'Dev Teller B',     'bprsb.teller1@example.invalid', '002', 'ACTIVE', now(), now()),
    ('bprsb.spv1',    'Dev Supervisor B', 'bprsb.spv1@example.invalid',    '002', 'ACTIVE', now(), now()),
    ('bprsb.dps1',    'Dev DPS B',        'bprsb.dps1@example.invalid',    '001', 'ACTIVE', now(), now())
on conflict do nothing;

select set_config('app.tenant_id', '', true);
