-- Names only for everything except the API's own switches, because other settings can hold secrets.
select coalesce(r.rolname, '(all)') as role, split_part(s, '=', 1) as setting, case when s like 'pgrst.%' and split_part(s, '=', 1) not like '%secret%' then substr(s, strpos(s, '=') + 1) end as value
  from pg_db_role_setting x left join pg_roles r on r.oid = x.setrole, unnest(x.setconfig) s order by 1, 2;
