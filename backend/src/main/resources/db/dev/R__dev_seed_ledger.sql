-- SYNTHETIC, NOT FOR PRODUCTION.
--
-- A synthetic chart of accounts and journal templates for the dev tenants (issue #19). The codes and
-- names only resemble a BPRS chart of accounts; they are not a reference COA, have not been reviewed
-- by an accountant or the DPS, and must never be loaded for a real tenant. Flyway applies this file
-- under the dev profile only (application-dev.yml), for the tenants listed in the
-- synthetic_ledger_tenants placeholder; tests load the same file for their own tenants
-- (LedgerTestData). Rows are written under each tenant's app.tenant_id, so the seed works whether or
-- not the migrating role bypasses row-level security, and it can run again without duplicating rows.
--
-- Templates: TABUNGAN_CASH_DEPOSIT and TABUNGAN_CASH_WITHDRAWAL for TABUNGAN_WADIAH and
-- TABUNGAN_MUDHARABAH, version 1, in force from 2000-01-01, with roles CASH (the till, Kas Teller)
-- and CUSTOMER_ACCOUNT (the product's control account).
--
-- Control accounts: one for each MVP product, which EOD compares with the product's subledger.

do $$
declare
    tenant text;
begin
    foreach tenant in array string_to_array('${synthetic_ledger_tenants}', ',') loop
        tenant := btrim(tenant);
        if tenant !~ '^[a-z][a-z0-9]{1,31}$' then
            raise exception 'synthetic_ledger_tenants must list tenant codes, not %', quote_literal(tenant);
        end if;
        perform set_config('app.tenant_id', tenant, true);

        insert into gl_account (code, name, purpose) values
            ('101.01', 'Kas', null),
            ('101.02', 'Kas Teller', null),
            ('140.01', 'Piutang Murabahah', null),
            ('190.01', 'Rekening Antar Kantor (RAK)', 'RAK'),
            ('210.01', 'Tabungan Wadiah', null),
            ('220.01', 'Tabungan Mudharabah', null),
            ('220.02', 'Deposito Mudharabah', null),
            ('290.01', 'Dana Kebajikan', null),
            ('410.01', 'Pendapatan Margin Murabahah', null),
            ('590.01', 'Selisih Pembulatan', null)
        on conflict do nothing;

        insert into control_account (product, gl_account_code) values
            ('MURABAHAH', '140.01'),
            ('TABUNGAN_WADIAH', '210.01'),
            ('TABUNGAN_MUDHARABAH', '220.01'),
            ('DEPOSITO_MUDHARABAH', '220.02')
        on conflict do nothing;

        insert into journal_template (transaction_type, product, version, effective_from) values
            ('TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, date '2000-01-01'),
            ('TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_MUDHARABAH', 1, date '2000-01-01'),
            ('TABUNGAN_CASH_WITHDRAWAL', 'TABUNGAN_WADIAH', 1, date '2000-01-01'),
            ('TABUNGAN_CASH_WITHDRAWAL', 'TABUNGAN_MUDHARABAH', 1, date '2000-01-01')
        on conflict do nothing;

        insert into journal_template_line (transaction_type, product, version, role, side, gl_account_code) values
            ('TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'CASH', 'DEBIT', '101.02'),
            ('TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'CUSTOMER_ACCOUNT', 'CREDIT', '210.01'),
            ('TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_MUDHARABAH', 1, 'CASH', 'DEBIT', '101.02'),
            ('TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_MUDHARABAH', 1, 'CUSTOMER_ACCOUNT', 'CREDIT', '220.01'),
            ('TABUNGAN_CASH_WITHDRAWAL', 'TABUNGAN_WADIAH', 1, 'CUSTOMER_ACCOUNT', 'DEBIT', '210.01'),
            ('TABUNGAN_CASH_WITHDRAWAL', 'TABUNGAN_WADIAH', 1, 'CASH', 'CREDIT', '101.02'),
            ('TABUNGAN_CASH_WITHDRAWAL', 'TABUNGAN_MUDHARABAH', 1, 'CUSTOMER_ACCOUNT', 'DEBIT', '220.01'),
            ('TABUNGAN_CASH_WITHDRAWAL', 'TABUNGAN_MUDHARABAH', 1, 'CASH', 'CREDIT', '101.02')
        on conflict do nothing;
    end loop;

    perform set_config('app.tenant_id', '', true);
end
$$;
