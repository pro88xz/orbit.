select json_build_object(
  'extensions', (select json_agg(extname) from pg_extension),
  'schemas', (select json_agg(nspname) from pg_namespace where nspname not like 'pg_%'),
  'buckets', (select json_agg(json_build_object('id', id, 'public', public, 'created', created_at)) from storage.buckets),
  'event_triggers', (select json_agg(json_build_object('n', evtname, 'f', evtfoid::regproc::text)) from pg_event_trigger),
  'auth_triggers', (select json_agg(pg_get_triggerdef(t.oid)) from pg_trigger t join pg_class c on c.oid = t.tgrelid join pg_namespace n on n.oid = c.relnamespace where n.nspname in ('auth', 'storage') and not t.tgisinternal),
  'publications', (select json_agg(json_build_object('p', pubname, 't', schemaname || '.' || tablename)) from pg_publication_tables),
  'cron_installed', (select to_regclass('cron.job') is not null),
  'migrations', (select to_regclass('supabase_migrations.schema_migrations') is not null)
) as x;
