-- Journal reversals (ADR 0013, issue #20): a reversal is a journal that offsets every line of an earlier one
-- and links to it. The ledger module copies the original's rows; the constraints and triggers below
-- refuse, whoever writes, a second reversal, the reversal of a reversal, and lines that do not offset the
-- original's. Grants and row-level security stay as V9 set them: journals are read and inserted only.

alter table journal
    -- The journal this one reverses; NULL for every other journal.
    add column reverses bigint,
    add constraint journal_reverses_fkey foreign key (tenant_id, reverses) references journal (tenant_id, number),
    add constraint journal_reverses_key unique (tenant_id, reverses),
    add constraint journal_reverses_earlier_check check (reverses < number),
    -- No posting can take the key of a reversal, nor a reversal that of a posting.
    add constraint journal_reversal_idempotency_key_check
        check ((reverses is not null) = starts_with(idempotency_key, 'REVERSAL:'));

-- Messages name only journal numbers, as in V9.
create function journal_reversal_check() returns trigger
    language plpgsql
    -- Temporary tables are searched last, so none can stand in for the real ones.
    set search_path = pg_catalog, public, pg_temp
as $$
declare
    original journal%rowtype;
begin
    select * into original from journal where tenant_id = new.tenant_id and number = new.reverses;
    if not found then
        -- The foreign key would say the same, but only after the comparisons below.
        raise exception 'journal % does not exist, so it cannot be reversed', new.reverses using errcode = 'foreign_key_violation';
    end if;
    if original.reverses is not null then
        raise exception 'journal % is a reversal, so it cannot be reversed', new.reverses using errcode = 'check_violation';
    end if;
    if (new.transaction_type, new.product, new.template_version, new.reference, new.line_count)
        is distinct from
       (original.transaction_type, original.product, original.template_version, original.reference, original.line_count) then
        raise exception 'journal % does not match journal %, which it reverses', new.number, new.reverses
            using errcode = 'check_violation';
    end if;
    return new;
end
$$;

create trigger journal_reversal_matches
    before insert on journal
    for each row when (new.reverses is not null) execute function journal_reversal_check();

-- The ledger inserts all of a journal's lines in one statement, so this runs once per journal.
create function journal_line_check_offsets() returns trigger
    language plpgsql
    set search_path = pg_catalog, public, pg_temp
as $$
declare
    bad record;
begin
    for bad in
        select j.number, j.reverses
        from journal j
        where j.reverses is not null
          and (j.tenant_id, j.number) in (select distinct n.tenant_id, n.journal_number from new_lines n)
          and exists (
            select 1
            from (select * from journal_line where tenant_id = j.tenant_id and journal_number = j.number) l
            full join (select * from journal_line where tenant_id = j.tenant_id and journal_number = j.reverses) o
                on o.line_number = l.line_number
            where (l.role, l.gl_account_code, l.branch_code, l.amount, l.added_by_ledger)
                  is distinct from (o.role, o.gl_account_code, o.branch_code, o.amount, o.added_by_ledger)
               or l.side is not distinct from o.side)
    loop
        raise exception 'journal % does not offset journal %, which it reverses', bad.number, bad.reverses
            using errcode = 'check_violation';
    end loop;
    return null;
end
$$;

create trigger journal_line_offsets
    after insert on journal_line
    referencing new table as new_lines
    for each statement execute function journal_line_check_offsets();
