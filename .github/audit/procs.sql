select n.nspname as schema, p.proname as name, pg_get_function_identity_arguments(p.oid) as args, p.prosecdef as definer, p.proacl::text as acl,
       r.rolname as owner, p.oid::int as oid, pg_get_functiondef(p.oid) as def
  from pg_proc p join pg_namespace n on n.oid = p.pronamespace join pg_roles r on r.oid = p.proowner
 where p.prokind in ('f', 'p') and n.nspname not in ('pg_catalog', 'information_schema', 'auth', 'storage', 'extensions', 'graphql', 'graphql_public', 'realtime', 'vault', 'pgbouncer', 'cron', 'net', 'supabase_functions', 'supabase_migrations', 'pgsodium', 'pgtle')
 order by p.oid;
