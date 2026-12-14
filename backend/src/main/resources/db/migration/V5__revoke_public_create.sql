-- On PostgreSQL 14 and older, or databases upgraded from them, PUBLIC may still create objects in
-- the public schema. Revoke it so the application role can never create (and so own) a table there.
revoke create on schema public from public;
