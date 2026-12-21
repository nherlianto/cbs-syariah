-- A Platform Operator onboarding a tenant (issue #12) is audited in that tenant's log, but belongs
-- to no branch. branch_code is NULL for those records only; every staff member's action carries
-- the staff member's branch.
alter table audit_record alter column branch_code drop not null;
