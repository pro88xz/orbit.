-- Removes OneDevs, an earlier prototype by the same owner that shared this database. Asked for by the owner on
-- 27 December 2026. Nobody had ever bought anything in it. All of it goes or none of it does, and nothing is
-- dropped by cascade, so if any part of Orbit leaned on it this stops and changes nothing.
-- Logins stay: Orbit uses the same ones.
do $remove$
declare
  things text[] := array[
    'view public.coin_balance',
    'view public.board_listings',
    'function public.handle_new_user()',
    'function public.balance_of(p_account uuid)',
    'function public.grant_coins(p_account uuid, p_amount integer)',
    'function public.create_mission(p_listing uuid, p_slots integer, p_required_days integer, p_reward_per_day integer, p_completion_bonus integer)',
    'function public.join_mission(p_mission uuid, p_device text)',
    'function public.record_day(p_enrollment uuid, p_seconds integer)',
    'function public.lapse_enrollment(p_enrollment uuid)',
    'function public.sweep_lapsed()',
    'function public.close_mission(p_mission uuid)',
    'function public.platform_stats()',
    'function public.claim_test(p_listing uuid, p_seconds integer, p_device text)',
    'function public.listing_stats(p_listing uuid)',
    'function public.board(p_channel text, p_device text, p_limit integer)',
    'function public.recruiting_group()',
    'function public.mission_view(p_mission uuid)',
    'function public.current_mission()',
    'function public.my_missions()',
    'function public.take_seat(p_mission uuid, p_listing uuid, p_device text)',
    'function public.held_by(p_account uuid)',
    'function public.available_of(p_account uuid)',
    'function public.session_json(s test_sessions)',
    'function public.test_status(p_listing uuid, p_device text)',
    'function public.begin_test(p_listing uuid, p_device text)',
    'function public.finish_test(p_session uuid, p_seconds integer)',
    'function public.wallet(p_limit integer)',
    'function public.touch_presence()',
    'function public.refresh_platform_stats()',
    'function public.home_board(p_device text, p_limit integer)',
    'function public.apply_coin_entry()',
    'function public.balance_drift()',
    'function public.mission_post(p_mission uuid, p_body text)',
    'function public.mission_feed(p_mission uuid, p_after bigint, p_limit integer)',
    'function public.mission_seat_posted()',
    'function public.mission_start_posted()',
    'function public.pro_until(p_account uuid)',
    'function public.my_plan()',
    'function public.lab_claim_app(p_package text)',
    'function public.ghostline_reward()',
    'function public.ghostline_testers_needed()',
    'function public.ghostline_place(p_run uuid, p_kind text)',
    'function public.ghostline_testers(p_run uuid)',
    'function public.ghostline_start(p_account uuid, p_listing uuid, p_token text)',
    'function public.ghostline_cancel(p_token text)',
    'function public.subscription_update(p_account uuid, p_token text, p_product text, p_state text, p_expires timestamp with time zone, p_order text, p_raw jsonb)',
    'function public.purchase_record(p_account uuid, p_token text, p_product text, p_listing uuid, p_order text, p_raw jsonb)',
    'function public.ghostline_tick()',
    'function public.ghostline_dashboard()',
    'function public.mission_checkin(p_mission uuid, p_listing uuid, p_seconds integer, p_device text, p_model text, p_sdk integer)',
    'function public.plan_of(p_account uuid)',
    'function public.lab_limit(p_account uuid)',
    'function public.lab_kept(p_account uuid)',
    'function public.cycle_days()',
    'function public.cycle_testers(p_plan text)',
    'function public.cycle_apps(p_plan text)',
    'function public.plan_bonus(p_plan text)',
    'function public.spotlight_reward()',
    'function public.cycle_spotlit(p_run ghostline_runs, p_at timestamp with time zone)',
    'function public.spotlit(p_listing uuid)',
    'function public.run_uses(p_run uuid)',
    'function public.run_needed(p_run ghostline_runs)',
    'function public.run_reach(p_run uuid)',
    'function public.cycle_activate(p_run uuid)',
    'function public.cycle_start(p_listing uuid)',
    'function public.cycle_allowance()',
    'function public.run_insight(p_run uuid, p_k integer)',
    'function public.draw_mission_name()',
    'function public.mission_days_needed(p_window integer)',
    'function public.mission_complete(p_mission uuid)',
    'function public.mission_tick()',
    'function public.leave_mission(p_mission uuid)',
    'function public.mission_task(p_mission uuid, p_listing uuid, OUT reason text, OUT ghost boolean)',
    'function public.mission_checkin_begin(p_mission uuid, p_listing uuid)',
    'function public.record_verdict(p_account uuid, p_session uuid, p_passed boolean, p_verdict jsonb)',
    'function public.session_verified()',
    'function public.check_request()',
    'function public.has_tested(p_account uuid, p_listing uuid)',
    'function public.feedback_submit(p_listing uuid, p_kind text, p_body text)',
    'function public.feedback_for_listing(p_listing uuid)',
    'function public.feedback_review(p_report bigint, p_status text)',
    'function public.best_mission_streak(p_account uuid)',
    'function public.my_badges()',
    'function public.add_profile()',
    'table public.profiles',
    'table public.listings',
    'table public.missions',
    'table public.enrollments',
    'table public.mission_days',
    'table public.coin_entries',
    'table public.pulse',
    'table public.tests',
    'table public.mission_groups',
    'table public.mission_seats',
    'table public.test_sessions',
    'table public.platform_cache',
    'table public.account_balances',
    'table public.mission_checkins',
    'table public.mission_messages',
    'table public.play_purchases',
    'table public.entitlements',
    'table public.lab_apps',
    'table public.ghostline_runs',
    'table public.ghostline_seats',
    'table public.plan_bonuses',
    'table public.mission_names',
    'table public.mission_results',
    'table public.mission_checkin_starts',
    'table public.integrity_settings',
    'table public.verified_sessions',
    'table public.integrity_allowlist',
    'table public.integrity_misses',
    'table public.feedback_reports'
  ];
  tables text[] := array['profiles', 'listings', 'missions', 'enrollments', 'mission_days', 'coin_entries', 'pulse', 'tests', 'mission_groups', 'mission_seats', 'test_sessions', 'platform_cache', 'account_balances', 'mission_checkins', 'mission_messages', 'play_purchases', 'entitlements', 'lab_apps', 'ghostline_runs', 'ghostline_seats', 'plan_bonuses', 'mission_names', 'mission_results', 'mission_checkin_starts', 'integrity_settings', 'verified_sessions', 'integrity_allowlist', 'integrity_misses', 'feedback_reports'];
  thing text; r record; left_over text[]; before int;
begin
  if exists (select 1 from pg_db_role_setting s, unnest(s.setconfig) c where c like 'pgrst.db_pre_request=%') then
    raise exception 'check_request is still switched on';
  end if;
  if to_regclass('cron.job') is not null then
    perform cron.unschedule(jobid) from cron.job where jobname like 'onedevs-%';
  end if;
  for r in select policyname, tablename from pg_policies where schemaname = 'public' and tablename = any(tables) loop
    execute format('drop policy %I on public.%I', r.policyname, r.tablename);
  end loop;
  for r in select policyname from pg_policies where schemaname = 'storage' and tablename = 'objects'
      and policyname in ('icons are readable by anyone', 'own icons are removable', 'own icons are replaceable', 'own icons are writable') loop
    execute format('drop policy %I on storage.objects', r.policyname);
  end loop;
  -- Links between the tables themselves go first. A link from anywhere else is not touched, and then stops the drop.
  for r in select k.conname, c.relname from pg_constraint k join pg_class c on c.oid = k.conrelid join pg_class o on o.oid = k.confrelid
      where k.contype = 'f' and c.relnamespace = 'public'::regnamespace and o.relnamespace = 'public'::regnamespace and c.relname = any(tables) and o.relname = any(tables) loop
    execute format('alter table public.%I drop constraint %I', r.relname, r.conname);
  end loop;
  -- They use each other in both directions, so go round until nothing more will come away.
  loop
    before := coalesce(array_length(things, 1), 0);
    exit when before = 0;
    left_over := array[]::text[];
    foreach thing in array things loop
      begin
        execute 'drop ' || regexp_replace(thing, '^(view|function|table) ', '\1 if exists ');
      exception when dependent_objects_still_exist then left_over := left_over || thing;
      end;
    end loop;
    things := left_over;
    if coalesce(array_length(things, 1), 0) = before then raise exception 'Something else still uses: %', things; end if;
  end loop;
end $remove$;
