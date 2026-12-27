do $$ begin
  if to_regclass('cron.job') is null then create temp table if not exists audit_cron (jobname text, schedule text, command text);
  else execute 'create temp table audit_cron as select jobname::text, schedule::text, left(command, 400) as command from cron.job'; end if;
end $$;
select * from audit_cron;
