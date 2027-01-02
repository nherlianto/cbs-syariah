-- SYNTHETIC, NOT FOR PRODUCTION.
--
-- One tabungan wadiah product for each dev tenant (issue #53), so that an account can be opened without
-- first setting a product up. The product, its minimums and the DPS approval behind it are invented: no
-- DPS gave it, and no Approval Request made it, which its request number 0 shows. Flyway applies this
-- file under the dev profile only (application-dev.yml), for the tenants in the synthetic_ledger_tenants
-- placeholder. It can run again without adding anything.

do $$
declare
    tenant text;
    approval bigint;
begin
    foreach tenant in array string_to_array('${synthetic_ledger_tenants}', ',') loop
        tenant := btrim(tenant);
        perform set_config('app.tenant_id', tenant, true);
        -- Names the tenant, because the migrating role may bypass row-level security.
        if not exists (select from tabungan_product_version where tenant_id = tenant and product_code = 'WADIAH') then
            insert into dps_approval (subject_type, subject_id, fatwa, opinion_number, opinion_date, approved_by, business_date,
                approval_request_id, recorded_at)
            select 'TABUNGAN_PRODUCT', 'WADIAH v1', '02/DSN-MUI/IV/2000', 'CONTOH, BUKAN OPINI DPS', date '2020-01-01', 'seed', business_date,
                0, now()
            from business_date where tenant_id = tenant
            returning id into strict approval;

            insert into tabungan_product_version (product_code, version, name, akad, minimum_first_deposit, minimum_balance, dps_approval_id)
            values ('WADIAH', 1, 'Tabungan Wadiah Contoh', 'WADIAH', 50000, 10000, approval);
        end if;
    end loop;

    perform set_config('app.tenant_id', '', true);
end
$$;
