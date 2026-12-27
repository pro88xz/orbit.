-- Totals only.
select * from (
select 'profiles' as name, (select count(*) from public.profiles) as rows union all
select 'listings' as name, (select count(*) from public.listings) as rows union all
select 'missions' as name, (select count(*) from public.missions) as rows union all
select 'enrollments' as name, (select count(*) from public.enrollments) as rows union all
select 'mission_days' as name, (select count(*) from public.mission_days) as rows union all
select 'coin_entries' as name, (select count(*) from public.coin_entries) as rows union all
select 'pulse' as name, (select count(*) from public.pulse) as rows union all
select 'tests' as name, (select count(*) from public.tests) as rows union all
select 'mission_groups' as name, (select count(*) from public.mission_groups) as rows union all
select 'mission_seats' as name, (select count(*) from public.mission_seats) as rows union all
select 'test_sessions' as name, (select count(*) from public.test_sessions) as rows union all
select 'platform_cache' as name, (select count(*) from public.platform_cache) as rows union all
select 'account_balances' as name, (select count(*) from public.account_balances) as rows union all
select 'mission_checkins' as name, (select count(*) from public.mission_checkins) as rows union all
select 'mission_messages' as name, (select count(*) from public.mission_messages) as rows union all
select 'play_purchases' as name, (select count(*) from public.play_purchases) as rows union all
select 'entitlements' as name, (select count(*) from public.entitlements) as rows union all
select 'lab_apps' as name, (select count(*) from public.lab_apps) as rows union all
select 'ghostline_runs' as name, (select count(*) from public.ghostline_runs) as rows union all
select 'ghostline_seats' as name, (select count(*) from public.ghostline_seats) as rows union all
select 'plan_bonuses' as name, (select count(*) from public.plan_bonuses) as rows union all
select 'mission_names' as name, (select count(*) from public.mission_names) as rows union all
select 'mission_results' as name, (select count(*) from public.mission_results) as rows union all
select 'mission_checkin_starts' as name, (select count(*) from public.mission_checkin_starts) as rows union all
select 'integrity_settings' as name, (select count(*) from public.integrity_settings) as rows union all
select 'verified_sessions' as name, (select count(*) from public.verified_sessions) as rows union all
select 'integrity_allowlist' as name, (select count(*) from public.integrity_allowlist) as rows union all
select 'integrity_misses' as name, (select count(*) from public.integrity_misses) as rows union all
select 'feedback_reports' as name, (select count(*) from public.feedback_reports) as rows
 union all select 'purchases still active', (select count(*) from public.play_purchases where expires_at > now())
 union all select 'purchases ever', (select count(*) from public.play_purchases)
 union all select 'plans active now', (select count(*) from public.entitlements where expires_at is null or expires_at > now())
 union all select 'plans bought on Google Play', (select count(*) from public.entitlements where purchase_token is not null)
 union all select 'accounts seen in the last 30 days', (select count(*) from public.profiles where last_seen > now() - interval '30 days')
 union all select 'icon files', (select count(*) from storage.objects where bucket_id = 'icons')
 union all select 'logins older than Orbit', (select count(*) from auth.users where created_at < '2026-12-20')
) q order by 1;
