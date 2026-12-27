select n.nspname as schema, c.relname as name, c.relkind, c.relrowsecurity as rls, c.oid::int as oid, c.relacl::text as acl, c.reltuples::bigint as about_rows,
       (select json_agg(json_build_object('n', a.attname, 't', format_type(a.atttypid, a.atttypmod), 'nn', a.attnotnull, 'd', pg_get_expr(d.adbin, d.adrelid)) order by a.attnum)
          from pg_attribute a left join pg_attrdef d on d.adrelid = a.attrelid and d.adnum = a.attnum where a.attrelid = c.oid and a.attnum > 0 and not a.attisdropped) as cols,
       (select json_agg(json_build_object('n', k.conname, 'd', pg_get_constraintdef(k.oid)) order by k.conname) from pg_constraint k where k.conrelid = c.oid) as cons,
       (select json_agg(pg_get_indexdef(i.indexrelid)) from pg_index i where i.indrelid = c.oid) as idx,
       (select json_agg(pg_get_triggerdef(t.oid)) from pg_trigger t where t.tgrelid = c.oid and not t.tgisinternal) as trg
  from pg_class c join pg_namespace n on n.oid = c.relnamespace
 where c.relkind in ('r', 'v', 'm', 'p') and n.nspname not in ('pg_catalog', 'information_schema', 'auth', 'storage', 'extensions', 'graphql', 'graphql_public', 'realtime', 'vault', 'pgbouncer', 'cron', 'net', 'supabase_functions', 'pgsodium', 'pgtle', 'pg_toast', 'supabase_migrations')
 order by c.oid;
