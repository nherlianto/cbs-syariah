-- V7 let branch_code be NULL for a Platform Operator's records. actor_kind records who acted, and
-- branch_code is NULL exactly when a Platform Operator did, so a staff member's record without a
-- branch is still refused. Existing records are all staff members' (ADD COLUMN with a constant
-- default rewrites no rows, so the append-only trigger does not fire).
alter table audit_record
    add column actor_kind varchar(20) not null default 'STAFF'
        constraint audit_record_actor_kind_check check (actor_kind in ('STAFF', 'PLATFORM_OPERATOR'));

alter table audit_record
    add constraint audit_record_actor_branch_check
        check ((actor_kind = 'STAFF') = (branch_code is not null));
