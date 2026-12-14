-- Local development only; runs once, when the Postgres volume is first created. The application
-- connects as cbs_app, which owns no tables, so row-level security always applies to it (ADR 0008).
-- Flyway migrates as cbs, the owner. The password is a throwaway dev value.
create role cbs_app login password 'cbs_app';
