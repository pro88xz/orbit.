-- What people must and must not be able to do. Run after stub.sql and schema.sql. Any failure stops the run.
\set ON_ERROR_STOP on
create schema t; grant usage on schema t to public;

-- Act as someone. Null is signed out.
create function t.be(p text) returns void language plpgsql as $$
begin
  perform set_config('role', 'none', false);
  perform set_config('request.jwt.claim.sub', coalesce((select id::text from auth.users where email = p), ''), false);
  if p is distinct from 'server' then perform set_config('role', case when p is null then 'anon' else 'authenticated' end, false); end if;
end $$;
create function t.ok(p boolean, p_what text) returns void language plpgsql as $$
begin if p is distinct from true then raise exception 'FAILED: %', p_what; end if; raise notice 'ok  %', p_what; end $$;
create function t.refused(p_sql text, p_what text) returns void language plpgsql as $$
begin
  begin execute p_sql; exception when others then raise notice 'ok  % (%)', p_what, left(sqlerrm, 60); return; end;
  raise exception 'FAILED: % was allowed', p_what;
end $$;
-- Refused, in words that fit the pattern.
create function t.says(p_sql text, p_like text, p_what text) returns void language plpgsql as $$
begin
  begin execute p_sql; exception when others then
    if sqlerrm not like p_like then raise exception 'FAILED: % said "%"', p_what, sqlerrm; end if;
    raise notice 'ok  % (%)', p_what, sqlerrm; return;
  end;
  raise exception 'FAILED: % was allowed', p_what;
end $$;
create function t.id(p text) returns uuid language sql security definer as $$ select id from auth.users where email = p $$;
create function t.post(p_who text, p_name text, p_vis text default 'public', p_geo text default null) returns uuid language plpgsql security definer as $$
declare r public.posts; pub boolean := p_vis = 'public';
begin
  r := public.publish_video(t.id(p_who), p_name, 'https://x.supabase.co/storage/v1/object/' || case when pub then 'public/videos' else 'authenticated/private_videos' end
       || '/uploads/' || t.id(p_who) || '/' || p_name || '.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, p_geo, 'Freetown', p_vis);
  insert into storage.objects (bucket_id, name) values (case when pub then 'videos' else 'private_videos' end, 'uploads/' || t.id(p_who) || '/' || p_name || '.mp4');
  return r.id;
end $$;
create function t.count(p_sql text) returns bigint language plpgsql as $$ declare n bigint; begin execute 'select count(*) from (' || p_sql || ') q' into n; return n; end $$;
create function t.raw(p_sql text) returns bigint language plpgsql security definer as $$ declare n bigint; begin execute 'select count(*) from (' || p_sql || ') q' into n; return n; end $$;
grant execute on all functions in schema t to public;

insert into auth.users (email, raw_user_meta_data)
  select u, jsonb_build_object('username', u) from unnest(array['ama', 'ben', 'cal', 'dee', 'rev', 'zed']) u;
insert into auth.users (email) values ('plain');
insert into public.staff values (t.id('rev'));
-- Most of these tests are about grown-ups who were here before anyone asked. The ages section has its own people.
create or replace function public.ages_needed_from() returns date language sql immutable as $$ select date 'infinity' $$;

select t.ok(has_table_privilege('service_role', 'public.posts', 'select') and has_table_privilege('service_role', 'public.orbit_profiles', 'select'), 'the server functions can read what they check');
\echo '— phone alerts'
create temp table seen (token text, recipient uuid, kind text, actor text, notification uuid, conversation uuid, post uuid, stream uuid);
grant all on seen to public;
create function t.phone(p text) returns text language sql immutable as $$ select 'phone-of-' || p || '-0123456789abcdef' $$;
create function t.take() returns bigint language plpgsql security definer as $$ declare n bigint; begin delete from seen; insert into seen select * from public.take_alerts(); get diagnostics n = row_count; return n; end $$;
grant execute on all functions in schema t to public;
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['kai', 'lea', 'moe']) u;
delete from public.alerts_due;

select t.be(null);
select t.refused(format('select public.register_phone(%L)', t.phone('kai')), 'adding a phone while signed out');
select t.be('kai');
select t.refused('select public.register_phone(''short'')', 'a phone address that is none');
select t.refused('select public.register_phone(''phone with spaces in its address'')', 'one with spaces');
select t.refused('select * from public.phone_devices', 'reading phone addresses, even your own');
select t.refused('select * from public.alerts_due', 'reading what is waiting');
select t.refused('select * from public.take_alerts()', 'taking alerts meant for others');
select t.refused('select public.drop_phone(''x'')', 'removing phones by address');
select t.refused('select public.wants_alert(auth.uid(), ''message'')', 'asking who wants alerts');
select t.refused('insert into public.alerts_due (recipient_id, kind) values (auth.uid(), ''message'')', 'writing an alert to anyone');

-- Nothing waits for someone without a phone, and the message arrives all the same.
select t.be('lea');
select public.send_message(public.open_conversation(t.id('kai')), 'before any phone');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'no phone, no alert');
select t.be('kai');
select public.register_phone(t.phone('kai'));
select t.be('lea');
select public.send_message(public.open_conversation(t.id('kai')), 'see you at seven');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 1 and (select kind = 'message' and actor = 'lea' and token = t.phone('kai') and recipient = t.id('kai') and conversation is not null and notification is not null from seen), 'a message reaches the phone');
select t.ok(not exists (select 1 from seen where seen::text like '%seven%'), 'and carries none of its words');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'an alert goes out once');

-- Comments and replies.
select t.post('kai', 'alerted') as alerted \gset
select t.be('lea');
select public.post_comment((select video_url from public.posts where id = :'alerted'), 'nice one');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 1 and (select kind = 'comment' and post = :'alerted' from seen), 'a comment reaches the maker');
select t.be('kai');
select public.post_comment((select video_url from public.posts where id = :'alerted'), 'thanks', (select id from public.comments where body = 'nice one'));
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'lea has no phone here, and kai is not told about kai');
select t.be('lea');
select public.set_like((select video_url from public.posts where id = :'alerted'), true);
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'a like stays in the inbox and rings no phone');

-- The switches.
select t.be('kai');
update public.user_privacy_settings set alert_messages = false where user_id = auth.uid();
select t.be('lea');
select public.send_message(public.open_conversation(t.id('kai')), 'quiet now');
select public.post_comment((select video_url from public.posts where id = :'alerted'), 'still here');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 1 and (select kind = 'comment' from seen), 'messages can be off while comments are on');
select t.ok(exists (select 1 from public.notifications where recipient_id = t.id('kai') and body = 'quiet now'), 'and the message still waits in the inbox');

-- Lives.
select t.be('kai'); select public.set_follow('lea', true);
select t.be('moe'); select public.register_phone(t.phone('moe'));
select t.be('lea'); insert into public.live_streams (host_id, host_handle, room_name) values (auth.uid(), 'x', 'room-alert-1');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 1 and (select kind = 'live' and actor = 'lea' and token = t.phone('kai') and stream is not null from seen), 'followers hear about a live, and nobody else');
select t.be('lea');
update public.live_streams set status = 'ended' where room_name = 'room-alert-1';
insert into public.live_streams (host_id, host_handle, room_name) values (auth.uid(), 'x', 'room-alert-2');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'coming back minutes later does not ring again');
update public.live_streams set started_at = now() - interval '2 hours' where room_name like 'room-alert-%';
select t.be('kai'); update public.user_privacy_settings set alert_lives = false where user_id = auth.uid();
select t.be('lea'); insert into public.live_streams (host_id, host_handle, room_name) values (auth.uid(), 'x', 'room-alert-3');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'lives can be switched off');

-- A phone changes hands.
select t.be('moe'); select public.forget_phone(t.phone('kai'));
select t.be('server');
select t.ok(t.raw(format('select 1 from public.phone_devices where token = %L', t.phone('kai'))) = 1, 'nobody can sign another person''s phone out');
select t.be('moe'); select public.register_phone(t.phone('kai'));
select t.be('server');
select t.ok((select user_id = t.id('moe') from public.phone_devices where token = t.phone('kai')), 'a phone belongs to whoever signed in on it last');
select t.be('lea'); select public.post_comment((select video_url from public.posts where id = :'alerted'), 'hello?');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'and the person before gets nothing on it');
select t.be('moe');
select public.register_phone(t.phone('moe') || n) from generate_series(1, 14) n;
select t.be('server');
select t.ok(t.raw(format('select 1 from public.phone_devices where user_id = %L', t.id('moe'))) = 10, 'ten phones each at most');

-- Old news is dropped, blocks count, and an account that goes takes its phones along.
select t.be('lea'); select public.send_message(public.open_conversation(t.id('moe')), 'late');
select t.be('server');
update public.alerts_due set created_at = now() - interval '2 hours';
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'an alert from two hours ago stays home');
select t.be('moe'); select public.block_user('lea', true);
select t.be('lea');
select t.refused(format('select public.send_message(public.open_conversation(%L), ''let me in'')', t.id('moe')), 'a blocked person writing');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 0, 'and so no alert either');
select public.purge_account(t.id('moe'));
select t.ok(t.raw('select 1 from public.phone_devices') = 0, 'a deleted account leaves no phone behind');
select t.ok(not has_function_privilege('authenticated', 'public.take_alerts(int)', 'execute') and has_function_privilege('service_role', 'public.take_alerts(int)', 'execute')
        and has_function_privilege('service_role', 'public.drop_phone(text)', 'execute'), 'only the server function hands alerts out');
-- A real pg_net that breaks must not take the message down with it.
create schema net;
create function net.http_post(url text, body jsonb default '{}') returns bigint language plpgsql as $$ begin raise exception 'the network is down'; end $$;
select t.be('kai'); select public.register_phone(t.phone('kai')); update public.user_privacy_settings set alert_messages = true where user_id = auth.uid();
select t.be('lea');
select t.ok((public.send_message(public.open_conversation(t.id('kai')), 'through the storm')).id is not null, 'a message is sent even when alerts are broken');
select t.be('server');
select t.take() \gset x_
select t.ok((select count(*) from seen) = 1, 'and its alert waits for the next nudge');
drop schema net cascade;
create schema net; create table net.asked (url text);
create function net.http_post(url text, body jsonb default '{}') returns bigint language sql as $$ insert into net.asked values (url) returning 1::bigint $$;
select t.be('lea'); select public.send_message(public.open_conversation(t.id('kai')), 'and again');
select t.be('server');
select t.ok((select count(*) = 1 and bool_and(url like '%/functions/v1/send-alerts') from net.asked), 'one message nudges the server once');
drop schema net cascade;
select t.take() \gset x_
delete from public.live_streams where room_name like 'room-alert-%';
select public.purge_account(t.id('kai')), public.purge_account(t.id('lea'));
delete from auth.users where email in ('kai', 'lea', 'moe');

\echo '— ages'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['old', 'teen', 'pal', 'kid', 'late']) u;
create function t.years(p int, p_days int default 0) returns date language sql stable as $$ select (current_date - make_interval(years => p) + make_interval(days => p_days))::date $$;
create function t.born(p text) returns date language sql security definer as $$ select born from public.birth_dates where user_id = t.id(p) $$;
create function t.live(p text) returns uuid language plpgsql as $$ declare r uuid; begin
  insert into public.live_streams (host_id, host_handle, room_name, title) values (t.id(p), 'x', 'age-' || p || random(), 'Hi') returning id into r; return r; end $$;
create function t.nearby(p text) returns boolean language sql security definer as $$ select nearby_opt_in from public.user_privacy_settings where user_id = t.id(p) $$;
grant execute on all functions in schema t to public;

select t.ok(public.age_group_on(date '2008-02-29', date '2026-02-28') = 'teen' and public.age_group_on(date '2008-02-29', date '2026-03-01') = 'adult', 'a birthday on 29 February');
select t.ok(public.age_group_on(date '2013-06-10', date '2026-06-09') = 'child' and public.age_group_on(date '2013-06-10', date '2026-06-10') = 'teen', 'thirteen on the day itself');
select t.ok(public.age_group_on(date '2008-06-10', date '2026-06-09') = 'teen' and public.age_group_on(date '2008-06-10', date '2026-06-10') = 'adult', 'eighteen on the day itself');

select t.be(null);
select t.refused(format('select public.set_birth_date(%L)', t.years(30)), 'a date of birth while signed out');
select t.be('old');
select t.ok(t.count('select * from public.my_age()') = 0, 'not asked yet');
select t.says(format('select public.set_birth_date(%L)', current_date + 1), 'That date doesn''t look right%', 'born tomorrow');
select t.says(format('select public.set_birth_date(%L)', t.years(130)), 'That date doesn''t look right%', 'born 130 years ago');
select t.refused('select public.set_birth_date(null)', 'no date at all');
select t.ok(public.set_birth_date(t.years(30)) = 'adult' and public.set_birth_date(t.years(30)) = 'adult', 'telling it twice is fine');
select t.says(format('select public.set_birth_date(%L)', t.years(40)), 'Your date of birth is already saved%', 'a different one the second time');
select t.refused('select * from public.birth_dates', 'reading the dates');
select t.refused(format('select public.age_group(%L)', t.id('teen')), 'asking how old someone is');
select t.refused(format('select public.limited_by_age(%L)', t.id('teen')), 'asking whether someone is limited');
select t.refused('select * from public.accounts_to_close()', 'seeing whose account is closing');
select t.refused(format('select public.settle_birth_date(%L, true)', t.id('old')), 'answering your own correction');

-- Set up the way it was before the question: everything open, Nearby on, a video with a place, a live running.
select t.be('teen');
update public.user_privacy_settings set nearby_opt_in = true where user_id = t.id('teen');
select public.set_nearby_location('ebz9k', 'Freetown');
select t.live('teen') as teen_live \gset
select t.be('server');
select t.post('teen', 'dance', 'public', 'ebz9kq') as teen_post \gset
select t.be('old');
update public.user_privacy_settings set nearby_opt_in = true where user_id = t.id('old');
select t.ok(t.count('select * from public.nearby_posts(''ebz'') where caption = ''dance''') = 1, 'their video was nearby');
select public.open_conversation(t.id('teen')) as chat \gset
select id is not null as said from public.send_message(:'chat', 'hello') \gset
select t.live('old') as old_live \gset

select t.be('teen');
select t.ok(public.set_birth_date(t.years(16)) = 'teen', 'a person of 16');
select t.ok((select who_can_message = 'friends' and not nearby_opt_in from public.user_privacy_settings where user_id = t.id('teen')), 'their settings follow');
select t.ok((select status = 'ended' from public.live_streams where id = :'teen_live'), 'and the live they were in is over');
update public.user_privacy_settings set nearby_opt_in = true, who_can_message = 'everyone', hide_liked = true where user_id = t.id('teen');
select t.ok((select who_can_message = 'friends' and not nearby_opt_in and hide_liked from public.user_privacy_settings where user_id = t.id('teen')), 'turning them back does nothing, and the rest still saves');
select t.says('select t.live(''teen'')', 'Being on camera in a live is for people 18%', 'going live at 16');
select t.says(format('insert into public.live_guests (stream_id, user_id, user_handle, status) values (%L, %L, ''x'', ''requested'')', :'old_live', t.id('teen')), 'Being on camera in a live is for people 18%', 'asking to join a stage at 16');
select t.says('select public.set_nearby_location(''ebz9k'')', 'Nearby is for people 18%', 'sharing a place at 16');
select t.says('select * from public.nearby_posts(''ebz'')', 'Nearby is for people 18%', 'browsing Nearby at 16');
select t.says(format('select public.send_message(%L, ''hi'')', :'chat'), 'This person is not accepting messages%', 'answering a stranger at 16');
select t.be('old');
select t.ok(t.count('select * from public.nearby_posts(''ebz'') where caption = ''dance''') = 0, 'their video is nowhere near anymore');
select t.ok(t.count('select * from public.posts where caption = ''dance''') = 1, 'and still on Orbit');
select t.says(format('select public.send_message(%L, ''hello?'')', :'chat'), 'This person is not accepting messages%', 'a grown-up stranger writing on in an old chat');
select t.ok(not public.can_message_user(t.id('teen')), 'and the app is told so');
select t.be('pal');
select public.set_birth_date(t.years(17)); select public.set_follow('teen', true);
select t.refused(format('select public.open_conversation(%L)', t.id('teen')), 'following is not being friends');
select t.be('teen'); select public.set_follow('pal', true);
select t.ok((select id is not null from public.send_message(public.open_conversation(t.id('pal')), 'hey')), 'friends can write to each other');
select t.be('server');
select public.publish_video(t.id('teen'), 'later', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('teen') || '/later.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, 'ebz9kq', 'Freetown', 'public') is not null as posted \gset
select t.ok(t.raw('select 1 from public.post_places pl join public.posts p on p.id = pl.post_id where p.author_id = t.id(''teen'')') = 0, 'a new video of theirs has no place either');

-- Under 13
select t.be('server');
select t.post('kid', 'toys') as kid_post \gset
select t.be('kid');
select public.set_follow('old', true);
select t.ok((select id is not null from public.post_comment('https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('teen') || '/dance.mp4', 'nice', null, 0)), 'a comment from before');
select t.ok(public.set_birth_date(t.years(12)) = 'child', 'a person of 12');
select t.ok((select age_group = 'child' and closes_at::date = current_date + 14 from public.my_age()), 'they see when their account goes');
select t.says(format('select public.set_follow(%L, true)', 'pal'), 'Orbit accounts are for people aged 13%', 'following at 12');
select t.refused('select t.live(''kid'')', 'going live at 12');
select t.ok(t.count('select * from public.posts where caption = ''toys''') = 1, 'they still see their own video');
select t.be('old');
select t.ok(t.count('select * from public.posts where caption = ''toys''') = 0, 'nobody else does');
select t.ok(t.count('select username from public.orbit_profiles where username = ''kid''') = 0 and t.count('select * from public.public_profile(''kid'')') = 0, 'nor their profile');
select t.ok(t.count('select id from public.comments where body = ''nice''') = 0, 'nor what they wrote');
select t.be(null);
select t.ok(t.count('select * from public.posts where caption = ''toys''') = 0, 'signed out neither');
select t.be('server');
select t.ok(t.count(format('select * from public.media_to_move(%L) where make_private', t.id('kid'))) = 1, 'the file leaves the public folder');
select t.ok(t.count('select * from public.accounts_to_close()') = 0, 'nothing is deleted on the first day');
update public.birth_dates set told_at = now() - interval '13 days' where user_id = t.id('kid');
select t.ok(t.count('select * from public.accounts_to_close()') = 0, 'nor on the thirteenth');
update public.birth_dates set told_at = now() - interval '15 days' where user_id = t.id('kid');
select t.ok((select array_agg(id) = array[t.id('kid')] from public.accounts_to_close()), 'after fourteen it is that account and no other');
select t.be('kid');
select t.ok(public.fix_birth_date(t.years(12, 5)) = 'child', 'being a few days younger is taken at their word');
select t.be('server');
select t.ok(t.count('select * from public.accounts_to_close()') = 1, 'and buys no time');

-- Corrections
select t.be('kid');
select t.says(format('select public.fix_birth_date(%L, ''oops'')', t.years(20)), 'Say in a few words%', 'a correction without a reason');
select t.ok(public.fix_birth_date(t.years(20), 'I typed the wrong year, sorry') = 'asked', 'asking a person');
select t.refused(format('select public.fix_birth_date(%L, ''and again, please'')', t.years(21)), 'asking twice at once');
select t.ok((select age_group = 'child' and wanted = t.years(20) and closes_at is null from public.my_age()), 'nothing changes yet, and nothing is deleted while they wait');
select t.ok(t.count('select * from public.my_standing()') = 0, 'it is not a penalty');
select t.be('server');
select t.ok(t.count('select * from public.accounts_to_close()') = 0, 'the deleting waits too');
select t.be('rev');
select id as ask, snapshot from public.review_appeals() where action = 'age' \gset
select t.ok(:'snapshot' = 'First said 11 years old. Now says 20.', 'a reviewer sees ages, not dates');
select t.ok(t.count('select * from public.posts where caption = ''toys''') = 1, 'and can look at the account');
select public.review_answer_appeal(:'ask', false, '');
select t.be('kid');
select t.ok((select age_group = 'child' and wanted is null and closes_at > now() + interval '2 days' from public.my_age()), 'turned down: three days left, not none');
select t.says(format('select public.fix_birth_date(%L, ''please look again'')', t.years(20)), 'A person looked at this in the last week%', 'asking again straight away');
select t.be('server'); update public.birth_dates set asked_at = now() - interval '8 days' where user_id = t.id('kid');
select t.be('kid'); select t.ok(public.fix_birth_date(t.years(20), 'please look again') = 'asked', 'a week later is fine');
select t.be('rev');
select id as ask from public.review_appeals() where action = 'age' \gset
select public.review_answer_appeal(:'ask', true, '');
select t.be('old');
select t.ok(t.count('select * from public.posts where caption = ''toys''') = 1 and t.count('select * from public.public_profile(''kid'')') = 1, 'accepted: they are back');
select t.be('kid');
select t.ok((select age_group = 'adult' from public.my_age()) and t.count('select * from public.notifications where kind = ''age''') = 2, 'and were told both times');
select t.be('teen');
select t.ok(public.fix_birth_date(t.years(19), 'I am nineteen really') = 'asked' and (select age_group = 'teen' from public.my_age()), 'lifting a limit always needs a person');
select t.be('old');
select t.ok(public.fix_birth_date(t.years(17)) = 'teen' and not t.nearby('old'), 'a stricter one counts at once');

-- Accounts that never answered
select t.be('late');
select t.ok(t.live('late') is not null and public.can_message_user(t.id('ben')), 'before the day, nothing changes for them');
select t.be('server');
create or replace function public.ages_needed_from() returns date language sql immutable as $$ select current_date $$;
insert into public.birth_dates (user_id, born) values (t.id('ben'), '1990-01-01');
select t.be('late');
select t.says('select t.live(''late'')', 'Add your date of birth%', 'from that day, going live without an answer');
select t.ok(not public.can_message_user(t.id('ben')), 'and strangers have to wait');
select t.ok(public.set_birth_date(t.years(25)) = 'adult', 'then they answer');
select t.ok(public.can_message_user(t.id('ben')) and t.live('late') is not null, 'answering opens it all');
select t.be('server');
create or replace function public.ages_needed_from() returns date language sql immutable as $$ select date 'infinity' $$;
delete from public.birth_dates where user_id = t.id('ben');
select public.purge_account(t.id(u)) from unnest(array['old', 'teen', 'pal', 'kid', 'late']) u;
select t.ok(t.raw('select 1 from public.birth_dates') = 0, 'a deleted account leaves no date behind');
delete from storage.objects where name like any (select 'uploads/' || t.id(u) || '/%' from unnest(array['old', 'teen', 'pal', 'kid', 'late']) u);
delete from auth.users where email = any (array['old', 'teen', 'pal', 'kid', 'late']);

\echo '— deleting a video'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['mak', 'fan']) u;
create function t.left(p_name text) returns bigint language sql security definer as $$ select count(*) from public.deleted_videos where video_url like '%/' || p_name || '.mp4' $$;
grant execute on all functions in schema t to public;
select t.post('mak', 'one') as one \gset
select t.post('mak', 'two') as two \gset
select t.post('mak', 'bad') as bad \gset
select video_url as one_url from public.posts where id = :'one' \gset
update public.orbit_profiles set pinned = array[:'one_url', 'other'] where id = t.id('mak');
select t.be('fan');
select public.set_like(:'one_url', true); select public.set_save(:'one_url', true); select public.record_video_view(:'one_url'); select public.post_comment(:'one_url', 'lovely', null, 0) is not null as said \gset
select t.says(format('select public.delete_post(%L)', :'one'), 'You can only delete your own videos', 'deleting somebody else''s video');
select t.refused('select * from public.deleted_videos', 'reading what was deleted');
select t.refused('select * from public.videos_to_erase()', 'asking which files go');
select t.refused(format('select public.video_erased(%L)', :'one'), 'ticking a file off');
select t.be(null);
select t.refused(format('select public.delete_post(%L)', :'one'), 'deleting while signed out');
select t.be('mak');
select t.ok((select count(*) from public.notifications where post_id = :'one') > 0, 'they had heard about it');
select public.delete_post(:'one'); select public.delete_post(:'one');
select t.ok(t.count(format('select 1 from public.posts where id = %L', :'one')) = 0, 'gone, and asking twice is fine');
select t.ok(t.count(format('select 1 from public.your_orbit_posts() where id = %L', :'one')) = 0, 'from Your Orbit too');
select t.ok((select pinned = array['other'] from public.orbit_profiles where id = t.id('mak')), 'and no longer pinned');
select t.ok(t.raw(format('select 1 from public.comments where post_id = %1$L union all select 1 from public.post_likes where post_id = %1$L union all select 1 from public.post_saves where post_id = %1$L union all select 1 from public.video_views where post_id = %1$L union all select 1 from public.notifications where post_id = %1$L', :'one')) = 0, 'with its comments, likes, saves, views and notices');
select t.ok(t.count(format('select 1 from public.posts where id = %L', :'two')) = 1, 'the next video is still there');
select t.be('server');
select t.ok((select count(*) = 1 and bool_and(id = :'one' and not held and media_key like 'videos/uploads/%/one.mp4') from public.videos_to_erase()), 'its file is next to go, and only that one');
select public.video_erased(:'one');
select t.ok(t.count('select * from public.videos_to_erase()') = 0 and t.left('one') = 1, 'removed once, not asked again straight away');
update public.deleted_videos set erased_at = now() - interval '11 minutes' where id = :'one';
select t.ok(t.count('select * from public.videos_to_erase()') = 1, 'and once more ten minutes later');
select public.video_erased(:'one');
select t.ok(t.left('one') = 0, 'then nothing is left of it');

-- A reported one
select t.be('fan'); select public.submit_report('video', :'bad', 'violence', 'look at this');
select t.be('mak'); select public.delete_post(:'bad');
select t.ok(t.count(format('select 1 from public.posts where id = %L', :'bad')) = 0, 'a reported video goes from Orbit as well');
select t.be('server');
select t.ok((select held from public.videos_to_erase() where id = :'bad'), 'its file only leaves the public folder');
select 'https://x.supabase.co/storage/v1/object/authenticated/private_videos/uploads/' || t.id('mak') || '/bad.mp4' as bad_url, 'uploads/' || t.id('mak') || '/bad.mp4' as bad_file \gset
select public.held_video_moved(:'bad', :'bad_url');
select t.ok(t.count('select * from public.videos_to_erase()') = 0, 'and waits there');
select t.be('fan'); select t.ok(not public.can_open_media(:'bad_file'), 'nobody else can open it');
select t.be('rev');
select t.ok(public.can_open_media(:'bad_file') and (select video_url = :'bad_url' from public.review_queue() where target_id = :'bad'), 'the reviewer still sees what was reported');
select public.review_decide('video', :'bad', 'warn', 'violence', '');
select t.be('server');
select t.ok((select not held from public.videos_to_erase() where id = :'bad'), 'once decided, it goes');
select t.be('fan'); select public.submit_report('video', :'two', 'scam', ''); select t.be('mak'); select public.delete_post(:'two');
select t.be('server'); update public.deleted_videos set deleted_at = now() - interval '31 days' where id = :'two';
select t.ok((select not held from public.videos_to_erase() where id = :'two'), 'and after thirty days in any case');
select public.purge_account(t.id(u)) from unnest(array['mak', 'fan']) u;
select t.ok(t.raw('select 1 from public.deleted_videos') = 0, 'a deleted account takes its list along');
delete from storage.objects where name like any (select 'uploads/' || t.id(u) || '/%' from unnest(array['mak', 'fan']) u);
delete from public.reports where status = 'open'; delete from auth.users where email = any (array['mak', 'fan']);

\echo '— likes, over and over'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['star', 'keen']) u;
select t.post('star', 'song') as vid \gset
select video_url as v from public.posts where id = :'vid' \gset
create function t.told(p_kind text) returns bigint language sql security definer as $$ select count(*) from public.notifications where recipient_id = t.id('star') and actor_id = t.id('keen') and kind = p_kind $$;
create function t.likes(p uuid) returns int language sql security definer as $$ select like_count from public.posts where id = p $$;
grant execute on all functions in schema t to public;
select t.be('star'); select id as cid from public.post_comment(:'v', 'first', null, 0) \gset
select t.be('keen');
do $$ declare v text := (select video_url from public.posts where caption = 'song'); c uuid := (select id from public.comments where body = 'first'); begin
  for i in 1..30 loop perform public.set_like(v, true); perform public.set_like(v, false); perform public.set_save(v, true); perform public.set_save(v, false); perform public.set_comment_like(c, true); perform public.set_comment_like(c, false); end loop;
end $$;
select public.set_like(:'v', true); select public.set_like(:'v', true); select public.set_comment_like(:'cid', true);
select t.ok(t.told('like') = 1, 'thirty times over is told once');
select t.ok(t.likes(:'vid') = 1, 'and the count is right');
do $$ declare v text := (select video_url from public.posts where caption = 'song'); begin for i in 1..58 loop perform public.set_like(v, false); perform public.set_like(v, true); end loop; end $$;
select public.set_like(:'v', false);
select t.says(format('select public.set_like(%L, true)', :'v'), 'You are liking too fast. Try again in 5 minutes.', 'a 121st like in five minutes');
select t.ok(t.likes(:'vid') = 0, 'a refused like isn''t counted');
select public.set_like(:'v', false); select public.set_comment_like(:'cid', false);
select t.ok(true, 'taking a like back is never refused');
select t.be('ben'); select public.set_like(:'v', true);
select t.ok(t.likes(:'vid') = 1, 'and nobody else is held up');
select t.be('star'); update public.user_privacy_settings set private_account = true where user_id = t.id('star');
select t.be('keen'); select public.set_follow('star', true); select public.set_follow('star', false); select public.set_follow('star', true);
select t.ok(t.told('follow_request') = 1, 'asking to follow again is told once');
select t.be('star'); select public.answer_follow_request(t.id('keen'), false);
select t.be('keen'); select public.set_follow('star', true);
select t.ok(t.told('follow_request') = 1, 'after an answer, a new question is a new one');
select t.be('server');
select public.purge_account(t.id(u)) from unnest(array['star', 'keen']) u;
delete from public.action_pace where user_id = t.id('ben') and kind = 'like';
delete from storage.objects where name like 'uploads/' || t.id('star') || '/%'; delete from public.deleted_videos; delete from auth.users where email = any (array['star', 'keen']);

\echo '— captions'
select t.ok(public.clean_captions('[{"s":0,"e":900,"t":" We  open\nat seven "},{"s":900,"e":9000,"t":"Come hungry"}]', 5000)
  = '[{"s":0,"e":900,"t":"We open at seven"},{"s":900,"e":5000,"t":"Come hungry"}]', 'captions are tidied and end with the video');
select t.ok(public.clean_captions('[]', 5000) is null and public.clean_captions(null, 5000) is null and public.clean_captions('null', 5000) is null, 'no lines means no captions');
select t.refused(format('select public.clean_captions(%L, 5000)', c), 'captions with ' || w) from (values
  ('{"s":0}', 'no list'), ('[1]', 'a number for a line'), ('[{"s":0,"e":900}]', 'no words'), ('[{"s":0,"e":900,"t":"  "}]', 'blank words'),
  ('[{"s":"0","e":900,"t":"a"}]', 'a time in quotes'), ('[{"s":900,"e":900,"t":"a"}]', 'no length'), ('[{"s":-5,"e":900,"t":"a"}]', 'a time before the start'),
  ('[{"s":5000,"e":6000,"t":"a"}]', 'a time after the end'), ('[{"s":0,"e":900,"t":"a"},{"s":500,"e":1500,"t":"b"}]', 'two lines at once'),
  ('[{"s":0,"e":1e30,"t":"a"},{"s":1e29,"e":2e30,"t":"b"}]', 'silly numbers'), ('[{"s":0.5,"e":900,"t":"a"}]', 'half a millisecond'),
  ('[{"s":0,"e":900,"t":"' || repeat('a', 121) || '"}]', 'a line too long to read')) x(c, w);
select t.refused('select public.clean_captions((select jsonb_agg(jsonb_build_object(''s'', n, ''e'', n + 1, ''t'', ''a'')) from generate_series(0, 400) n), 5000)', 'captions with 401 lines');
do $$
declare u uuid := t.id('ama'); base text := 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('ama') || '/cap-'; r public.posts;
begin
  r := public.publish_video(u, 'cc', base || '1.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, null, null, 'public', null, '[{"s":0,"e":900,"t":"Hello"}]');
  perform t.ok(r.captions->0->>'t' = 'Hello', 'a video can be posted with captions');
  insert into public.posts (author_id, author_handle, caption, video_url) values (null, 'seeded', 'cc', 'https://x/seed-cc.mp4');
end $$;
select t.be('ben');
select t.refused($q$select public.set_captions((select id from public.posts where caption = 'cc' and author_handle = 'ama'), '[{"s":0,"e":900,"t":"Lies"}]')$q$, 'captioning someone else''s video');
select t.refused('select public.clean_captions(null, 1)', 'calling the inner check');
select t.refused($q$update public.posts set captions = '[]' where caption = 'cc'$q$, 'writing captions around the check');
select t.be(null);
select t.refused($q$select public.set_captions((select id from public.posts where caption = 'cc' limit 1), null)$q$, 'captioning while signed out');
select t.be('ama');
select t.ok((public.set_captions((select id from public.posts where caption = 'cc' and author_handle = 'ama'), '[{"s":10,"e":4000,"t":"Fixed"}]')).captions = '[{"s":10,"e":4000,"t":"Fixed"}]', 'the maker can fix them later');
select t.ok((public.set_captions((select id from public.posts where caption = 'cc' and author_handle = 'ama'), '[]')).captions is null, 'and take them away');
select t.refused($q$select public.set_captions((select id from public.posts where caption = 'cc' and author_handle = 'seeded'), null)$q$, 'captioning a video with no maker');
select t.be('server');
delete from public.posts where caption = 'cc';

\echo '— covers'
do $$
declare u uuid := t.id('ama'); base text := 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('ama') || '/cover-'; c int;
begin
  for c in select unnest(array[0, 3200, 5000]) loop
    perform t.ok((public.publish_video(u, 'c', base || c || '.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, null, null, 'public', c)).cover_ms = c, 'a cover at ' || c || ' ms is kept');
  end loop;
  perform t.ok((public.publish_video(u, 'c', base || 'late.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, null, null, 'public', 5001)).cover_ms is null, 'a cover past the end falls back to the opening');
  perform t.ok((public.publish_video(u, 'c', base || 'minus.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, null, null, 'public', -1)).cover_ms is null, 'so does one before the start');
  perform t.ok((public.publish_video(u, 'c', base || 'old.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, null, null, 'public')).cover_ms is null, 'an older app can still post without one');
  delete from public.posts where author_id = u and caption = 'c';
end $$;
select t.ok((select count(*) from pg_proc where proname = 'publish_video') = 1, 'there is only one way to publish');
select t.ok(not has_function_privilege('authenticated', (select oid from pg_proc where proname = 'publish_video'), 'execute')
        and not has_function_privilege('anon', (select oid from pg_proc where proname = 'publish_video'), 'execute'), 'people cannot publish around the checks');

select t.ok((select username from public.orbit_profiles where id = t.id('plain')) ~ '^[a-z]{6,}', 'a new account gets a name people can say');

\echo '— internal functions'
select t.be(null);
select t.refused($$select public.push_notification('00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002', 'like', 'fake')$$, 'signed out: writing a fake notification');
select t.be('ben');
select t.refused($$select public.push_notification(t.id('ama'), t.id('cal'), 'like', 'fake')$$, 'signed in: writing a fake notification');
select t.refused($$select public.privacy_of(t.id('ama'))$$, 'reading someone else''s privacy settings');
select t.refused($$select public.purge_account(t.id('ama'))$$, 'deleting someone else''s account');
select t.refused($$select public.set_media_url(gen_random_uuid(), 'a', 'b')$$, 'repointing a video file');
select t.refused($$select * from public.review_queue()$$, 'reading reports without being a reviewer');
select t.refused($$insert into public.staff values (t.id('ben'))$$, 'making yourself a reviewer');
select t.refused($$select * from public.reports$$, 'reading the reports table');
select t.refused($$select * from public.blocks$$, 'reading who blocked whom');

\echo '— private videos'
select t.be('server');
select t.post('ama', 'pub', 'public', 'ebz9k') as pub, t.post('ama', 'fri', 'friends') as fri, t.post('ama', 'own', 'orbit') as own \gset
select t.be(null);
select t.ok(t.count('select 1 from storage.objects') = 0, 'signed out: no video files can be listed');
select t.be('ben');
select t.ok(t.count('select 1 from storage.objects') = 0, 'a stranger cannot list or open private files');
select t.ok(t.count('select 1 from public.posts') = 1, 'a stranger sees only the public video');
select public.set_follow('ama', true);
select t.be('ama'); select public.set_follow('ben', true);
select t.ok(t.count('select 1 from storage.objects') = 3, 'the author can open all their files');
select t.be('ben');
select t.ok(t.count($$select 1 from storage.objects where name like '%fri.mp4'$$) = 1, 'a friend can open a friends video');
select t.ok(t.count($$select 1 from storage.objects where name like '%own.mp4'$$) = 0, 'a friend cannot open an only-you video');
select t.refused($$insert into storage.objects (bucket_id, name) values ('private_videos', 'uploads/' || t.id('ama') || '/x.mp4')$$, 'uploading into someone else''s folder');

\echo '— location'
select t.ok(t.count('select 1 from public.posts where geohash is not null or region is not null') = 0, 'no location on public posts');
select t.refused('select * from public.post_places', 'reading where videos were posted');
select t.be('server'); update public.user_privacy_settings set nearby_opt_in = true where user_id in (t.id('ama'), t.id('ben'));
select t.post('ama', 'near', 'public', 'ebz9kq') as near \gset
select t.be('ben');
select t.ok(t.count($$select 1 from public.nearby_posts('ebz9')$$) = 1, 'Nearby still finds it');

\echo '— private accounts'
select t.be('dee'); update public.user_privacy_settings set private_account = true where user_id = t.id('dee');
select t.be('server'); select t.post('dee', 'deepub') as deepub \gset
select t.ok((select make_private from public.media_to_move(t.id('dee')) where id = :'deepub'), 'a private account''s file is due to leave the public folder');
select t.be('cal');
select public.set_follow('dee', true); select public.set_follow('dee', true);
select t.ok(public.follow_state(t.id('dee')) = 'requested', 'following a private account only asks');
select t.ok(t.count($$select 1 from public.posts where author_handle = 'dee'$$) = 0, 'asking gives no access');
select t.ok(t.count($$select 1 from public.orbit_profiles where username = 'dee'$$) = 1, 'a private account can still be found by name');
select t.refused($$select public.answer_follow_request(t.id('cal'), true); select 1/(case when public.follow_state(t.id('dee')) = 'following' then 1 else 0 end)$$, 'accepting your own request');
select t.be('dee');
select t.ok(t.count('select 1 from public.follow_requests_inbox()') = 1, 'the owner sees one request');
select t.ok(t.count($$select 1 from public.notifications where kind = 'follow_request'$$) = 1, 'and is told once');
select public.answer_follow_request(t.id('cal'), true);
select t.be('cal');
select t.ok(public.follow_state(t.id('dee')) = 'following', 'accepting lets them in');
select t.ok(t.count($$select 1 from public.posts where author_handle = 'dee'$$) = 1, 'a follower sees the videos');
select t.be('ben'); select public.set_follow('dee', true);
select t.be('dee'); select public.answer_follow_request(t.id('ben'), false); select public.remove_follower(t.id('cal'));
select t.be('ben'); select t.ok(public.follow_state(t.id('dee')) = 'none', 'refusing leaves them out');
select t.be('cal'); select t.ok(t.count($$select 1 from public.posts where author_handle = 'dee'$$) = 0, 'a removed follower is shut out');
select public.set_follow('dee', true);
select t.be('dee'); update public.user_privacy_settings set private_account = false where user_id = t.id('dee');
select t.be('cal'); select t.ok(public.follow_state(t.id('dee')) = 'following', 'going public lets waiting people in');

\echo '— blocking'
select t.be('zed'); select public.set_follow('ama', true);
select (public.post_comment((select video_url from public.posts where caption = 'pub'), 'first')).id as zc \gset
select public.open_conversation(t.id('ama')) as conv \gset
select public.send_message(:'conv', 'hello');
select t.be('ama'); select public.block_user('ZED', true);
select t.ok(t.count('select 1 from public.my_blocks()') = 1, 'the block is on the server');
select t.ok(t.raw($$select 1 from public.follows where follower_id = t.id('zed')$$) = 0, 'the follow is gone');
select t.ok(t.count(format('select 1 from public.comments where id = %L', :'zc')) = 0, 'their comment disappears for the blocker');
select t.be('zed');
select t.ok(t.count($$select 1 from public.posts where author_handle = 'ama'$$) = 0, 'blocked: cannot see the videos');
select t.ok(t.count($$select 1 from public.orbit_profiles where username = 'ama'$$) = 0, 'blocked: cannot find the profile');
select t.ok(t.count($$select 1 from public.public_profile('ama')$$) = 0, 'blocked: cannot open the profile page either');
select t.refused(format('select public.send_message(%L, %L)', :'conv', 'again'), 'blocked: messaging in an old chat');
select t.refused($$select public.open_conversation(t.id('ama'))$$, 'blocked: opening a chat');
select t.refused(format('select public.post_comment(%L, %L)', (select 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('ama') || '/pub.mp4'), 'again'), 'blocked: commenting');
select public.set_follow('ama', true); select public.set_orbit('ama', 1, true);
select t.ok(t.raw($$select 1 from public.follows where follower_id = t.id('zed') union all select 1 from public.orbit_rings where owner_id = t.id('zed')$$) = 0, 'blocked: cannot follow or add to orbit');
select t.be('ben');
select t.ok(t.count(format('select 1 from public.comments where id = %L', :'zc')) = 1, 'everyone else still sees the comment');
select t.be('ama'); select public.block_user('zed', false);
select t.be('zed'); select t.ok(t.count($$select 1 from public.posts where author_handle = 'ama'$$) > 0, 'unblocking opens it again');

\echo '— reports, decisions and appeals'
select t.be(null); select t.refused(format('select public.submit_report(%L, %L, %L)', 'video', :'pub', 'scam'), 'reporting while signed out');
select t.be('ben');
select public.submit_report('video', :'pub', 'scam', 'It asks for money'); select public.submit_report('video', :'pub', 'violence');
select t.refused(format('select public.submit_report(%L, %L, %L)', 'video', :'own', 'scam'), 'reporting a video you cannot see');
select t.refused($$select public.submit_report('person', 'ben', 'scam')$$, 'reporting yourself');
select t.refused(format('select public.review_decide(%L, %L, %L)', 'video', :'pub', 'remove'), 'deciding without being a reviewer');
select t.be('cal'); select public.submit_report('video', :'pub', 'minor_safety'); select public.submit_report('person', 'zed', 'harassment');
select public.submit_report('comment', :'zc', 'harassment');
select t.be('rev');
select t.ok((select staff and waiting = 3 from public.am_i_staff()), 'a reviewer sees three things waiting');
select t.ok((select target_id = :'pub' and reports = 2 from public.review_queue() limit 1), 'the same video is one row, and child safety comes first');
select t.ok(t.count($$select 1 from storage.objects where bucket_id = 'private_videos'$$) = 0, 'a reviewer cannot open private videos nobody reported');
select public.review_decide('video', :'pub', 'remove', 'scam', 'Asks viewers for money');
select t.refused(format('select public.review_decide(%L, %L, %L)', 'video', :'pub', 'dismiss'), 'deciding the same thing twice');
select public.review_decide('comment', :'zc', 'remove', 'harassment'); select public.review_decide('person', t.id('zed'), 'suspend', 'harassment', '', 7);
select t.be('ben');
select t.ok(t.count($$select 1 from public.posts where caption = 'pub'$$) = 0, 'a removed video is gone for others');
select t.ok(t.count($$select 1 from public.notifications where kind = 'report'$$) = 1, 'the person who reported hears back');
select t.be('ama');
select t.ok((select rule = 'scam' and note <> '' from public.my_standing() limit 1), 'the author is told the rule and why');
select public.set_post_status(:'pub', 'published');
select t.be('ben'); select t.ok(t.count($$select 1 from public.posts where caption = 'pub'$$) = 0, 'the author cannot put a removed video back themselves');
select t.be('ama'); select public.appeal_decision((select id from public.my_standing() limit 1), 'That was a charity');
select t.refused($$select public.appeal_decision((select id from public.my_standing() limit 1), 'again')$$, 'appealing twice');
select t.be('zed');
select t.refused(format('select public.appeal_decision((select id from public.moderation_actions limit 1), %L)', 'x'), 'reading decisions directly');
select t.refused($$select public.post_comment((select video_url from public.posts where caption = 'near'), 'hi')$$, 'suspended: commenting');
select t.refused($$select public.set_follow('cal', true)$$, 'suspended: following');
select t.refused($$select public.open_conversation(t.id('cal'))$$, 'suspended: messaging');
select t.be('rev'); select public.review_answer_appeal((select id from public.review_appeals() limit 1), true, 'You were right');
select t.be('ben'); select t.ok(t.count($$select 1 from public.posts where caption = 'pub'$$) = 1, 'a won appeal brings the video back');
select t.be('zed'); select public.appeal_decision((select id from public.my_standing() where action = 'suspend'), 'Sorry');
select t.be('rev'); select public.review_answer_appeal((select id from public.review_appeals() limit 1), true);
select t.be('zed'); select public.set_follow('cal', true); select t.ok(public.follow_state(t.id('cal')) = 'following', 'a won appeal ends a suspension');

\echo '— speed limits'
-- Moves someone's counters back in time, or sets how many they have used.
select t.be('server');
create function t.pace(p_who text, p_kind text, p_ago interval default '0', p_burst int default null, p_day int default null) returns void language sql security definer as $$
  update public.action_pace set burst_from = burst_from - p_ago, day_from = day_from - p_ago,
         burst_count = coalesce(p_burst, burst_count), day_count = coalesce(p_day, day_count) where user_id = t.id(p_who) and kind = p_kind $$;
grant execute on function t.pace(text, text, interval, int, int) to public;
select video_url as near_url from public.posts where id = :'near' \gset
select format('select public.post_comment(%L, %L)', :'near_url', 'hi') as say \gset
select t.be('plain');
do $$ declare u text := (select video_url from public.posts where caption = 'near'); begin for n in 1..20 loop perform public.post_comment(u, 'hi ' || n); end loop; end $$;
select t.says(:'say', 'You are commenting too fast. Try again in 5 minutes.', 'a 21st comment in five minutes');
select public.delete_comment(id) from public.comments where author_id = t.id('plain');
select t.ok(t.count($$select 1 from public.comments where author_id = t.id('plain')$$) = 0, 'comments can still be deleted');
select t.says(:'say', 'You are commenting too fast.%', 'deleting them all to post more');
select t.pace('plain', 'comment', '3 minutes 30 seconds'); select t.says(:'say', '%Try again in 2 minutes.', 'trying early doesn''t make the wait longer, and it');
select t.be('ben'); select public.post_comment(:'near_url', 'me too'); select t.ok(true, 'one person''s limit never touches another');
select t.be('plain'); select t.pace('plain', 'comment', '2 minutes');
select public.post_comment(:'near_url', 'back'); select t.ok(true, 'after the wait it works again');
select t.pace('plain', 'comment', '10 minutes', null, 300); select t.says(:'say', 'You have posted a lot of comments today. Try again in 24 hours.', 'the 301st comment in a day');
select t.pace('plain', 'comment', '22 hours 45 minutes'); select t.says(:'say', '%Try again in an hour.', 'a day limit with an hour left');
select t.pace('plain', 'comment', '2 hours'); select public.post_comment(:'near_url', 'new day'); select t.ok(true, 'the next day starts fresh');
select t.ok(t.raw($$select 1 from public.action_pace where user_id = t.id('plain') and kind = 'comment' and day_count = 1 and burst_count = 1$$) = 1, 'and counts from one');

select public.open_conversation(t.id('ben')) as chat \gset
select t.pace('plain', 'new_chat', '0', 20);
select t.ok(public.open_conversation(t.id('ben')) = :'chat', 'opening a chat you already have is never limited');
select t.says($$select public.open_conversation(t.id('dee'))$$, 'You are starting new chats too fast. Try again in an hour.', 'a 21st new chat in an hour');
select t.pace('plain', 'new_chat', '2 hours', null, 50);
select t.says($$select public.open_conversation(t.id('dee'))$$, 'You have started a lot of new chats today. Try again in 22 hours.', 'a 51st new chat in a day');
do $$ declare c uuid := public.open_conversation(t.id('ben')); begin for n in 1..30 loop perform public.send_message(c, 'hi ' || n); end loop; end $$;
select t.says(format('select public.send_message(%L, %L)', :'chat', 'x'), 'You are sending messages too fast. Try again in a minute.', 'a 31st message in a minute');
select t.be('ben'); select public.send_message(:'chat', 'slow down'); select t.ok(true, 'the other person can still answer');
select t.be('plain'); select t.pace('plain', 'message', '2 minutes', null, 1000);
select t.says(format('select public.send_message(%L, %L)', :'chat', 'x'), 'You have sent a lot of messages today.%', 'the 1001st message in a day');

do $$ begin for n in 1..15 loop perform public.set_follow('ben', true); perform public.set_follow('ben', false); perform public.set_orbit('ben', 1, true); perform public.set_orbit('ben', 1, false); end loop; end $$;
select t.says($$select public.set_follow('ben', true)$$, 'You are following people too fast. Try again in 10 minutes.', 'following and unfollowing over and over');
select t.says($$select public.set_orbit('ben', 1, true)$$, 'You are following people too fast.%', 'getting around it through Your Orbit');
select t.ok(t.count('select 1 from public.orbit_rings') = 0, 'and nothing is left half done');
select t.pace('plain', 'follow', '0', 29); select public.set_follow('ben', true);
select public.set_follow('ben', true); select public.set_orbit('ben', 1, true); select public.set_orbit('ben', 0, true);
select t.ok(public.follow_state(t.id('ben')) = 'following', 'sending a follow again, or moving a ring, is never limited');
select public.set_follow('ben', false); select t.ok(public.follow_state(t.id('ben')) = 'none', 'nor is unfollowing');
select t.be('dee'); update public.user_privacy_settings set private_account = true where user_id = t.id('dee');
select t.be('plain');
select t.says($$select public.set_follow('dee', true)$$, 'You are following people too fast.%', 'asking a private account counts too');
select t.ok(public.follow_state(t.id('dee')) = 'none', 'and a refused request isn''t left waiting');
select t.pace('plain', 'follow', '11 minutes', null, 200); select t.says($$select public.set_follow('dee', true)$$, 'You have followed a lot of people today.%', 'the 201st follow in a day');
select t.pace('plain', 'follow', '1 day', null, null); select public.set_follow('dee', true); select public.set_follow('dee', true);
select t.ok(t.raw($$select 1 from public.action_pace where user_id = t.id('plain') and kind = 'follow' and burst_count = 1$$) = 1, 'asking twice counts once');
select public.set_follow('dee', false);
select t.be('dee'); update public.user_privacy_settings set private_account = false where user_id = t.id('dee');

select t.be('server');
insert into public.reports (reporter_id, subject_id, target_kind, target_id, reason) select t.id('plain'), t.id('dee'), 'comment', gen_random_uuid(), 'scam' from generate_series(1, 30);
select t.be('plain'); select t.says($$select public.submit_report('person', 'dee', 'scam')$$, 'You have sent a lot of reports today.%', 'a 31st report in a day');
select t.refused('select * from public.action_pace', 'reading the counters');
select t.refused('delete from public.action_pace', 'clearing your own counters');
select t.refused($$select public.assert_pace(t.id('ben'), 'comment')$$, 'using up someone else''s turns');
select t.be('server'); select t.refused($$select public.assert_pace(t.id('ben'), 'coment')$$, 'a limit nobody set');
delete from public.reports where reporter_id = t.id('plain'); delete from public.comments where author_id = t.id('plain'); delete from public.conversations where id = :'chat';

\echo '— live'
select t.be('dee'); insert into public.live_streams (host_id, host_handle, room_name, viewer_count, total_reactions) values (t.id('dee'), 'ama', 'r-dee', 900, 900) returning id as dl \gset
select t.ok((select host_handle = 'dee' and viewer_count = 0 and total_reactions = 0 from public.live_streams where id = :'dl'), 'a live carries its host''s real name and starts from zero');
update public.live_streams set viewer_count = 900, host_handle = 'ama', title = 'New title' where id = :'dl';
select t.ok((select viewer_count = 0 and host_handle = 'dee' and title = 'New title' from public.live_streams where id = :'dl'), 'a host can change the title but not the numbers or the name');
select public.increment_live_reactions(:'dl', 5); select public.update_live_viewer_count(:'dl', 2);
select t.ok((select total_reactions = 0 and viewer_count = 2 from public.live_streams where id = :'dl'), 'a host cannot spark their own live');
select t.be('ben');
insert into public.live_messages (stream_id, user_id, author_handle, author_role, body) values (:'dl', t.id('ben'), 'dee', 'host', 'send me money');
select t.ok((select author_handle = 'ben' and author_role = 'viewer' from public.live_messages where stream_id = :'dl'), 'nobody can speak as the host');
select t.refused(format('insert into public.live_messages (stream_id, user_id, author_handle, body) values (%L, t.id(%L), %L, %L)', :'dl', 'dee', 'dee', 'x'), 'writing from someone else''s account');
select t.refused(format('insert into public.live_streams (host_id, host_handle, room_name) values (t.id(%L), %L, %L)', 'dee', 'dee', 'fake'), 'starting a live as someone else');
select t.refused(format('insert into public.live_guests (stream_id, user_id, user_handle, status) values (%L, t.id(%L), %L, %L)', :'dl', 'ben', 'dee', 'approved'), 'walking on stage without being let in');
select t.be('dee'); update public.live_streams set slow_mode_seconds = 30 where id = :'dl';
select t.be('ben'); select t.refused(format('insert into public.live_messages (stream_id, user_id, author_handle, body) values (%L, t.id(%L), %L, %L)', :'dl', 'ben', 'ben', 'again'), 'talking through slow mode');
select t.be('dee'); insert into public.live_bans (stream_id, user_id, banned_by) values (:'dl', t.id('ben'), t.id('dee')); update public.live_streams set slow_mode_seconds = 0 where id = :'dl';
select t.be('ben'); select t.refused(format('insert into public.live_messages (stream_id, user_id, author_handle, body) values (%L, t.id(%L), %L, %L)', :'dl', 'ben', 'ben', 'hi'), 'talking after being removed');
select t.be('dee'); select public.block_user('zed', true);
select t.be('zed'); select t.ok(t.count(format('select 1 from public.live_streams where id = %L union all select 1 from public.live_messages where stream_id = %L', :'dl', :'dl')) = 0, 'someone blocked cannot see the live or its chat');
select t.be('dee'); select public.block_user('zed', false); update public.live_streams set visibility = 'followers' where id = :'dl';
select t.be('ben'); select t.ok(t.count(format('select 1 from public.live_streams where id = %L', :'dl')) = 0, 'a live for followers is hidden from others');
select t.be('cal'); select t.ok(t.count(format('select 1 from public.live_streams where id = %L', :'dl')) = 1, 'and open to a follower');
select t.be('dee'); update public.live_streams set status = 'ended' where id = :'dl';
select t.be('cal'); select t.ok((select status = 'ended' from public.live_streams where id = :'dl'), 'viewers are told when a live ends');
select t.refused(format('insert into public.live_messages (stream_id, user_id, author_handle, body) values (%L, t.id(%L), %L, %L)', :'dl', 'cal', 'cal', 'hi'), 'talking after it ended');
select t.be('dee'); update public.live_streams set status = 'live' where id = :'dl'; select t.ok((select status = 'ended' from public.live_streams where id = :'dl'), 'an ended live stays ended');

\echo '— live, in step'
-- As the server, whatever the row rules and stamps say.
select t.be('server');
create function t.host_seen(p uuid, p_ago interval) returns void language sql security definer as $$ update public.live_streams set host_seen_at = now() - p_ago where id = p $$;
create function t.clock(p uuid) returns public.live_clock language sql security definer as $$ select * from public.live_clock where stream_id = p $$;
create function t.settle(p uuid) returns void language sql security definer as $$ update public.live_clock set sent_seq = seq, sent_rev = rev, pull = '{}', kick = '{}', demote = '{}', pulling = '{}', kicking = '{}', demoting = '{}', closing = false, count_due = false, waiting_since = null, awake_until = null, pump = null where stream_id = p $$;
create function t.breathe() returns void language sql security definer as $$ delete from public.action_pace where kind = 'live_say' $$;
grant execute on all functions in schema t to public;
select t.be('dee'); insert into public.live_streams (host_id, host_handle, room_name) values (t.id('dee'), 'x', 'r-dee-2') returning id as l1 \gset
insert into public.live_streams (host_id, host_handle, room_name) values (t.id('dee'), 'x', 'r-dee-3') returning id as l2 \gset
select t.ok((select status = 'ended' and end_reason = 'replaced' from public.live_streams where id = :'l1'), 'one live each: a new one closes the last');
select t.ok((select count(*) = 1 from public.live_streams where host_id = t.id('dee') and status = 'live'), 'and stays the only one');
select t.be(null); select t.refused(format('select public.live_sync(%L)', :'l2'), 'following a live while signed out');
select t.refused('select * from public.live_messages', 'reading live chat while signed out');
select t.be('cal');
select t.ok((public.live_sync(:'l2')->>'every')::int = 25000 and public.live_sync(:'l2')->'chat' = '[]' and public.live_sync(:'l2')->'room'->'stream'->>'host_handle' = 'dee', 'arriving gives the whole room in one call');
select t.ok(public.live_sync(:'l2')->'asking' is null and public.live_sync(:'l2')->'room'->'stream'->'host_seen_at' is null, 'without what is only for the host');
select gen_random_uuid() as m1, gen_random_uuid() as m2 \gset
select t.ok(public.live_say(:'l2', :'m1', '  hi  ')->>'body' = 'hi' and public.live_say(:'l2', :'m1', 'hi')->>'seq' = '1', 'the same comment sent twice is one comment');
select t.refused(format('select public.live_say(%L, gen_random_uuid(), %L)', :'l2', '   '), 'saying nothing');
select t.ok(jsonb_array_length(public.live_sync(:'l2', 0, 0)->'chat') = 1 and public.live_sync(:'l2', 1, (t.clock(:'l2')).rev)->'chat' = '[]' and public.live_sync(:'l2', 1, (t.clock(:'l2')).rev)->'room' is null, 'a phone gets what it missed and nothing else');
select t.refused(format('update public.live_messages set body = %L', 'x'), 'rewriting a comment');
select t.refused('delete from public.live_messages', 'deleting one behind everyone''s back');
do $$ begin for n in 1..14 loop perform public.live_say((select id from public.live_streams where room_name = 'r-dee-3'), gen_random_uuid(), 'x' || n); end loop; end $$;
select t.says(format('select public.live_say(%L, gen_random_uuid(), %L)', :'l2', 'x'), 'You are commenting too fast. Try again in 15 seconds.', 'a 16th live comment in 15 seconds');
select t.be('server'); select t.settle(:'l2');
select t.ok(public.live_take(:'l2', gen_random_uuid()) = '{"idle": true}', 'nothing new means nothing to deliver');
select t.settle(:'l2'); select t.be('ben'); select public.live_say(:'l2', :'m2', 'news');
select t.be('server'); select t.ok((t.clock(:'l2')).waiting_since is not null and (t.clock(:'l2')).awake_until > clock_timestamp(), 'a comment wakes the room');
select gen_random_uuid() as p1, gen_random_uuid() as p2 \gset
select t.ok(b->'chat'->0->>'body' = 'news' and (b->>'from')::int = (b->>'seq')::int - 1, 'one run of live-push takes it') from (select public.live_take(:'l2', :'p1') b) x;
select t.ok(public.live_take(:'l2', :'p2') = '{"busy": true}', 'a second one leaves it alone');
select t.ok(public.live_take(:'l2', :'p1')->'chat'->0->>'body' = 'news', 'until it is ticked off it is offered again');
select t.ok(public.live_take(:'l2', :'p1', jsonb_build_object('seq', (t.clock(:'l2')).seq, 'rev', (t.clock(:'l2')).rev, 'pull', (t.clock(:'l2')).pull)) = '{"idle": true}' and (t.clock(:'l2')).waiting_since is null, 'and then it is done');
select t.ok(public.live_take(:'l2', :'p1', null, true) = '{"rest": true}' and (t.clock(:'l2')).awake_until is null, 'a quiet room is given back');
update public.live_clock set seq = seq + 1, waiting_since = clock_timestamp() - interval '10 seconds', awake_until = null where stream_id = :'l2';
select t.be('ben'); select t.ok((public.live_sync(:'l2')->>'every')::int = 3000, 'when news is stuck, phones are told to ask more often');
select t.be('server'); select t.settle(:'l2');
select t.be('dee'); insert into public.live_bans (stream_id, user_id, banned_by) values (:'l2', t.id('ben'), t.id('dee'));
select t.ok(t.id('ben') = any((t.clock(:'l2')).kick) and t.count(format('select 1 from public.live_messages where id = %L', :'m2')) = 0, 'removing someone also takes down what they said');
select t.be('cal'); select t.ok(public.live_sync(:'l2', (t.clock(:'l2')).sent_seq, 0)->'chat' @> jsonb_build_array(jsonb_build_object('id', :'m2', 'state', 'removed', 'body', '')), 'phones that have it are told to drop it, without the words');
select t.be('ben'); select t.ok(public.live_sync(:'l2') = '{"me": {"banned": true}}', 'someone removed learns that and nothing more');
select t.refused(format('select public.live_say(%L, gen_random_uuid(), %L)', :'l2', 'x'), 'and can''t speak');
select t.be('server'); select t.host_seen(:'l2', '110 seconds'); select t.ok(public.live_sweep() = 0, 'a host may be quiet for a while');
select t.be('dee'); select public.update_live_viewer_count(:'l2', 2); select t.ok((select host_seen_at > now() - interval '5 seconds' from public.live_streams where id = :'l2'), 'an older host app keeps its live open by counting');
select t.be('server'); select t.host_seen(:'l2', '110 seconds'); select t.be('dee'); select public.live_sync(:'l2', null, null, false); select t.ok((select host_seen_at < now() - interval '100 seconds' from public.live_streams where id = :'l2'), 'looking at your live isn''t being on air');
select public.live_sync(:'l2', null, null, true, 0); select t.ok((select host_seen_at > now() - interval '5 seconds' from public.live_streams where id = :'l2'), 'being on air is');
update public.live_streams set host_seen_at = now() + interval '1 year' where id = :'l2'; select t.ok((select host_seen_at < now() + interval '1 minute' from public.live_streams where id = :'l2'), 'a host can''t set that themselves');
select t.be('server'); update public.live_streams set started_at = now() - interval '1 hour' where id = :'l2'; select t.host_seen(:'l2', '181 seconds');
select t.be('cal'); select t.ok(t.count(format('select 1 from public.live_streams where id = %L', :'l2')) = 0, 'a dead live leaves the list even if nothing closes it');
select t.ok(public.live_sync(:'l2')->'room'->'stream'->>'status' = 'ended', 'and whoever asks about it closes it');
select t.ok((select end_reason = 'quiet' and ended_at < now() - interval '170 seconds' from public.live_streams where id = :'l2'), 'at the time its host was last heard');
select t.be('server'); select t.ok((t.clock(:'l2')).closing, 'and its room is due to be shut');
select t.be('dee'); insert into public.live_streams (host_id, host_handle, room_name) values (t.id('dee'), 'x', 'r-dee-4') returning id as l3 \gset
select t.be('cal'); insert into public.live_guests (stream_id, user_id, user_handle) values (:'l3', t.id('cal'), 'x');
select t.be('dee'); select t.ok(public.live_sync(:'l3')->'asking'->0->>'user_handle' = 'cal', 'the host is told who asks to come on stage');
update public.live_guests set status = 'approved' where stream_id = :'l3'; update public.live_guests set status = 'removed' where stream_id = :'l3';
select t.be('server'); select t.ok(public.live_take(:'l3', gen_random_uuid())->'demote' = jsonb_build_array(t.id('cal')), 'someone taken off stage may no longer broadcast');
select t.be('dee'); select t.says(format('update public.live_guests set status = ''approved'' where stream_id = %L', :'l3'), 'They have to say yes first', 'putting someone back on stage who hasn''t asked');
select t.be('cal'); update public.live_guests set status = 'requested' where stream_id = :'l3' and user_id = t.id('cal'); select t.be('dee'); update public.live_guests set status = 'approved' where stream_id = :'l3';
select t.be('server'); update public.live_clock set pump = null, awake_until = null where stream_id = :'l3'; select t.ok(public.live_take(:'l3', gen_random_uuid())->'demote' = '[]', 'unless they were let back in');
select t.ok(public.live_counted(:'l3', array[t.id('dee'), t.id('cal'), t.id('zed'), t.id('zed')]) = 1, 'the host and the stage aren''t counted as watching');
select t.be('dee'); select public.block_user('zed', true); select t.ok(t.id('zed') = any((t.clock(:'l3')).kick), 'blocking someone puts them out of your live'); select public.block_user('zed', false);
select t.be('server'); delete from public.live_streams where id in (:'l1', :'l2', :'l3'); select t.ok(not exists (select 1 from public.live_clock where stream_id in (:'l1', :'l2', :'l3')), 'a deleted live leaves nothing ticking');
select t.ok(not has_table_privilege(r, 'public.' || x, 'select'), r || ' can''t read ' || x) from unnest(array['anon', 'authenticated']) r, unnest(array['live_clock', 'server_keys', 'server_settings']) x;

\echo '— live, kept safe'
-- What the word matching catches and what it leaves alone. Each line is a word, a comment, and whether it is held.
select t.be('server');
create function t.holds(p_word text, p_body text) returns boolean language plpgsql security definer as $$
declare r boolean;
begin
  insert into public.live_words (host_id, word, fold) values (t.id('dee'), p_word, public.live_fold(p_word));
  r := public.live_caught(t.id('dee'), p_body) = p_word; delete from public.live_words where host_id = t.id('dee'); return coalesce(r, false);
end $$;
select t.ok(t.holds(w, b) = h, case when h then 'holds "' else 'leaves "' end || b || '" for "' || w || '"') from (values
  ('idiot', 'you idiot', true), ('idiot', 'IDIOT!!', true), ('Idiot', 'you ïdíot', true), ('idiot', '1d10t', true), ('idiot', 'i d i o t', true), ('idiot', 'you are an i.d.i.o.t ok', true),
  ('idiot', 'id-iot', true), ('idiot', 'idiooooot', true), ('idiot', '𝐢𝐝𝐢𝐨𝐭', true), ('idiot', 'ｉｄｉｏｔ', true), ('idiot', E'id\u200Biot', true), ('ass', 'you asssss', true), ('shit', '$h!t', true), ('scam', 'what a sc@m', true),
  ('send money', 'please SEND   money, now', true), ('send money', 'send me money', false), ('ass', 'a classic pass', false), ('ass', 'as if', false), ('god', 'good morning', false), ('god', 'heyyy good morning', false),
  ('idiot', 'idiotic', false), ('420', 'room 420', true), ('420', '4200', false), ('fool', 'full of food', false), ('🖕', 'take this🖕🏾ok', true), ('🖕', 'well done 👍🏾', false), ('❤️', 'love ❤', true),
  ('笨蛋', '你是笨蛋吗', true), ('ควาย', 'ไอ้ควายเอ๊ย', true), ('바보', '너는바보야', true), ('ɛ no bɛtɛ', 'Ɛ NO BƐTƐ!', true), ('дурак', 'ты ДУРАК', true), ('حمار', 'يا حمار', true)
) v(w, b, h);

select t.be('dee');
select t.refused($$select public.live_word('  !!! ', true)$$, 'blocking nothing'); select t.refused($$select public.live_word(repeat('a', 41), true)$$, 'blocking an essay');
select t.ok(public.live_word(' Rotten  Egg ', true)->'words' = '["Rotten Egg"]' and public.live_word('rotten egg', true)->'words' = '["Rotten Egg"]', 'a word is kept once, as it was written');
select t.ok(public.live_word('ROTTEN EGG', false)->'words' = '[]' and public.live_word('rotten', true)->'words' = '["rotten"]', 'and can be taken off again');
insert into public.live_streams (host_id, host_handle, room_name) values (t.id('dee'), 'x', 'r-safe') returning id as sl \gset
select t.be('cal'); select t.ok(public.my_live_rules() = '{"mods": [], "words": []}', 'nobody else is told a host''s words');
select t.refused(format('select * from public.%I', x), 'reading ' || x) from unnest(array['live_words', 'live_mods', 'live_mutes', 'live_held', 'live_actions']) x;
select t.refused(format('select public.live_desk(%L)', :'sl'), 'reading the desk'); select t.refused(format('select public.live_caught(t.id(%L), %L)', 'dee', 'rotten'), 'trying words out');
select t.breathe(); select gen_random_uuid() as h1, gen_random_uuid() as h2, gen_random_uuid() as h3 \gset
select t.be('server'); select (t.clock(:'sl')).seq as s0 \gset
select t.be('ben'); select t.ok(m->>'state' = 'held' and m->>'body' = 'r0tten show', 'whoever wrote a held comment is told that it waits') from (select public.live_say(:'sl', :'h1', 'r0tten show') m) x;
select t.ok(public.live_sync(:'sl')->'chat'->0->>'state' = 'held' and public.live_sync(:'sl')->'desk' is null, 'and still sees it when they come back, without the reason');
select t.be('cal'); select t.ok(public.live_sync(:'sl')->'chat' = '[]' and t.count(format('select 1 from public.live_messages where stream_id = %L', :'sl')) = 0, 'nobody else can read it, in the new app or an older one');
select t.be('server'); select t.ok((t.clock(:'sl')).seq = :s0, 'or tell that something was held');
select b->'chat' is null or b->'chat' = '[]' as quiet, b->'guards' = jsonb_build_array(t.id('dee')) as forhost, b->'desk'->'held'->0->>'word' = 'rotten' as why from (select public.live_take(:'sl', gen_random_uuid()) b) x \gset
select t.ok(:'quiet' and :'forhost' and :'why', 'what is sent out goes to the host alone, with the word it was held for');
select t.be('dee'); select t.ok(public.live_sync(:'sl')->'desk'->'held'->0->>'body' = 'r0tten show' and (public.live_sync(:'sl')->'desk'->>'held_count')::int = 1, 'the host reads it');
select t.ok(public.live_say(:'sl', gen_random_uuid(), 'rotten')->>'state' = 'shown', 'a host may say anything');
select t.be('ben'); select t.refused(format('select public.live_judge(%L, true)', :'h1'), 'letting your own comment through');
select t.be('cal'); select t.refused(format('select public.live_judge(%L, true)', :'h1'), 'a viewer letting one through');
select t.refused(format('select public.%s', f), 'a viewer trying ' || split_part(f, '(', 1)) from unnest(array[format('live_mute(%L, t.id(%L), 5)', :'sl', 'ben'), format('live_remove(%L, t.id(%L))', :'sl', 'ben'), format('live_room_set(%L, 10, %L)', :'sl', 'none')]) f;

select t.be('dee'); select t.refused($$select public.live_mod('dee', true)$$, 'being your own moderator'); select t.refused($$select public.live_mod('nobody.here', true)$$, 'a moderator who doesn''t exist');
select t.ok(public.live_mod('@Cal', true)->'mods'->0->>'handle' = 'cal' and jsonb_array_length(public.live_mod('cal', true)->'mods') = 1, 'a host chooses a moderator by name');
select t.be('server'); select t.ok(t.id('cal') = any((t.clock(:'sl')).pull), 'who is told at once');
select t.be('cal'); select t.ok((public.live_sync(:'sl')->'me'->>'mod')::boolean and public.live_sync(:'sl')->'desk'->'held'->0->>'body' = 'r0tten show' and public.live_sync(:'sl')->'asking' is null, 'and sees what waits, but not who asks to come on stage');
select public.live_judge(:'h1', true); select public.live_judge(:'h1', true);
select t.be('ben'); select t.ok(public.live_sync(:'sl', :s0, 0)->'chat' @> jsonb_build_array(jsonb_build_object('id', :'h1', 'state', 'shown', 'body', 'r0tten show')), 'let through, it arrives like a new comment');
select t.ok(t.count(format('select 1 from public.live_messages where id = %L and to_jsonb(live_messages)::text like %L', :'h1', '%word%')) = 0, 'without saying which word it was');
select public.live_say(:'sl', :'h2', 'rotten again');
select t.be('cal'); select public.live_judge(:'h2', false); select t.ok(public.live_say(:'sl', :'h3', 'ROTTEN')->>'state' = 'shown' and public.live_sync(:'sl')->'chat'->-1->>'author_role' = 'mod', 'a moderator may say anything, and is marked as one');
select t.be('ben'); select t.ok(not public.live_sync(:'sl', :s0, 0)->'chat' @> jsonb_build_array(jsonb_build_object('id', :'h2', 'body', 'rotten again')), 'turned down, it goes');
select t.be('server'); select t.ok((select array_agg(what || ':' || by_role || ':' || words order by id) = array['mod_on:host:', 'let_through:mod:r0tten show', 'turned_down:mod:rotten again'] from public.live_actions where stream_id = :'sl'), 'who did what is written down once each');

select t.be('cal'); select t.refused(format('select public.live_%s', f), 'a moderator: ' || f) from unnest(array[format('mute(%L, t.id(%L), 5)', :'sl', 'dee'), format('remove(%L, t.id(%L))', :'sl', 'dee'), format('mute(%L, t.id(%L), 5)', :'sl', 'cal'), format('mute(%L, t.id(%L), 0)', :'sl', 'cal'), format('mute(%L, t.id(%L), 2000)', :'sl', 'ben')]) f;
update public.live_streams set status = 'ended', title = 'mine now' where id = :'sl'; select t.ok((select status = 'live' and title = '' from public.live_streams where id = :'sl'), 'a moderator can''t end the live or rename it');
select t.refused(format('insert into public.live_bans (stream_id, user_id, banned_by) values (%L, t.id(%L), t.id(%L))', :'sl', 'ben', 'dee'), 'removing someone in the host''s name');
select t.breathe(); select public.live_mute(:'sl', t.id('ben'), 5);
select t.be('ben'); select t.says(format('select public.live_say(%L, gen_random_uuid(), %L)', :'sl', 'hi'), 'You can''t comment for 5 minutes.', 'commenting while muted');
select t.refused(format('insert into public.live_messages (stream_id, user_id, author_handle, body) values (%L, t.id(%L), %L, %L)', :'sl', 'ben', 'ben', 'hi'), 'or with an older app');
select t.ok((public.live_sync(:'sl')->'me'->>'muted')::int between 290000 and 300000, 'their phone knows for how long');
select t.be('server'); update public.live_mutes set until_at = now() - interval '1 second' where stream_id = :'sl';
select t.be('ben'); select t.ok(public.live_sync(:'sl')->'me'->'muted' is null and public.live_say(:'sl', gen_random_uuid(), 'back')->>'state' = 'shown', 'and it ends by itself');
select t.be('cal'); select public.live_mute(:'sl', t.id('ben')); select t.ok(public.live_sync(:'sl')->'desk'->'muted'->0->>'handle' = 'ben' and public.live_sync(:'sl')->'desk'->'muted'->0->>'ms' is null, 'a mute can last the whole live');
select t.be('ben'); select t.ok((public.live_sync(:'sl')->'me'->>'muted')::int = -1, 'and says so'); select t.says(format('select public.live_say(%L, gen_random_uuid(), %L)', :'sl', 'hi'), 'You can''t comment in this live.', 'commenting then');
select t.be('cal'); select public.live_mute(:'sl', t.id('ben'), 0); select public.live_mute(:'sl', t.id('ben'), 0);
select public.live_room_set(:'sl', p_comments => 'none');
select t.be('ben'); select t.says(format('select public.live_say(%L, gen_random_uuid(), %L)', :'sl', 'hi'), 'Comments are off right now.', 'commenting while comments are off');
select t.be('cal'); select t.ok(public.live_say(:'sl', gen_random_uuid(), 'one moment')->>'state' = 'shown' and public.live_sync(:'sl')->'room'->'stream'->>'who_can_comment' = 'none', 'moderators still can, and everyone is told');
select t.refused(format('select public.live_room_set(%L, 61)', :'sl'), 'slower than a minute'); select public.live_room_set(:'sl', p_comments => 'everyone');
select gen_random_uuid() as m3 \gset
select t.be('ben'); select public.live_say(:'sl', :'m3', 'taken back'); select t.be('cal'); select public.live_room_set(:'sl', 10, 'everyone'); select public.live_room_set(:'sl', 10);
select t.be('ben'); select t.refused(format('select public.live_say(%L, gen_random_uuid(), %L)', :'sl', 'hi'), 'slow mode set by a moderator'); select public.live_judge(:'m3', false);
select t.ok(t.count(format('select 1 from public.live_messages where id = %L and state = %L', :'m3', 'shown')) = 0, 'anyone may take back their own comment');
select t.be('cal'); select public.live_judge(:'h1', false); select public.live_remove(:'sl', t.id('ben')); select public.live_remove(:'sl', t.id('ben'));
select t.be('ben'); select t.ok(public.live_sync(:'sl') = '{"me": {"banned": true}}', 'a moderator can remove someone');
select t.be('cal'); select t.ok(public.live_sync(:'sl')->'desk'->'removed'->0->>'handle' = 'ben', 'sees who was removed'); select public.live_remove(:'sl', t.id('ben'), false);
select t.be('ben'); select t.ok(public.live_sync(:'sl')->'room' is not null, 'and can let them back in');
select t.be('server'); select t.ok(not t.id('ben') = any((t.clock(:'sl')).kick || (t.clock(:'sl')).kicking), 'without them being cut off afterwards');
select t.settle(:'sl'); select gen_random_uuid() as p9 \gset
select public.live_note(:'sl', p_pull => t.id('ben')); select t.ok(public.live_take(:'sl', :'p9')->'pull' = jsonb_build_array(t.id('ben')), 'someone whose place changed is told');
select public.live_note(:'sl', p_pull => t.id('ben'));
select t.ok(public.live_take(:'sl', :'p9', jsonb_build_object('pull', jsonb_build_array(t.id('ben'))))->'pull' = jsonb_build_array(t.id('ben')), 'and told again when it changes while the first news is on its way');
select t.ok(public.live_take(:'sl', :'p9', jsonb_build_object('pull', jsonb_build_array(t.id('ben')))) = '{"idle": true}', 'and then it is done');
select t.ok((select array_agg(what || coalesce(':' || amount, '') order by id) from public.live_actions where stream_id = :'sl' and id > (select max(id) from public.live_actions where what = 'turned_down'))
  = array['mute:5', 'mute', 'unmute:0', 'comments_off', 'comments_on', 'slow:10', 'took_down', 'remove', 'let_back'], 'every step is on the record, and none twice');
select t.be('dee'); select public.live_mute(:'sl', t.id('cal'), 1); select t.be('cal'); select t.says(format('select public.live_say(%L, gen_random_uuid(), %L)', :'sl', 'hi'), 'You can''t comment for a minute.', 'a host can quiet a moderator too');
select public.live_stop_helping(:'sl'); select t.ok(public.live_sync(:'sl')->'desk' is null, 'a moderator can stop'); select t.refused(format('select public.live_mute(%L, t.id(%L), 5)', :'sl', 'ben'), 'and then has no say');
select t.be('dee'); select public.live_mod('cal', true); select public.live_mod('ben', true); select public.block_user('ben', true); select t.ok(public.my_live_rules()->'mods' @> '[{"handle": "cal"}]' and jsonb_array_length(public.my_live_rules()->'mods') = 1, 'blocking a moderator takes the job away'); select t.refused($$select public.live_mod('ben', true)$$, 'choosing someone you blocked'); select public.block_user('ben', false);
select t.be('server'); insert into public.moderation_actions (subject_id, target_kind, target_id, action, rule, until_at) values (t.id('cal'), 'person', t.id('cal'), 'suspend', 'scam', now() + interval '1 day');
select t.be('cal'); select t.ok(public.live_sync(:'sl')->'desk' is null, 'an account that is paused can''t moderate'); select t.be('server'); delete from public.moderation_actions where subject_id = t.id('cal');
insert into public.birth_dates (user_id, born) values (t.id('cal'), current_date - interval '12 years');
select t.be('cal'); select t.refused(format('select public.live_mute(%L, t.id(%L), 5)', :'sl', 'ben'), 'moderating from an account that is closed for its age');
select t.be('dee'); select t.refused($$select public.live_mod('cal', true)$$, 'choosing one as a moderator');
select t.be('server'); update public.birth_dates set born = current_date - interval '15 years' where user_id = t.id('cal'); delete from public.live_mutes where user_id = t.id('cal'); select t.breathe();
select t.be('cal'); select public.live_mute(:'sl', t.id('ben'), 5); select public.live_mute(:'sl', t.id('ben'), 0); select t.ok(public.live_say(:'sl', gen_random_uuid(), 'still here')->>'state' = 'shown', 'someone of 15 may watch, comment and moderate');
select t.refused(format('insert into public.live_guests (stream_id, user_id, user_handle) values (%L, t.id(%L), %L)', :'sl', 'cal', 'x'), 'but not be on camera');
select t.be('server'); delete from public.birth_dates where user_id = t.id('cal'); select t.breathe();
do $$ begin for n in 1..30 loop insert into auth.users (email, raw_user_meta_data) values ('mod' || n, jsonb_build_object('username', 'mod' || n)); end loop; end $$;
select t.be('dee'); do $$ begin for n in 1..29 loop perform public.live_mod('mod' || n, true); end loop; end $$; select t.says($$select public.live_mod('mod30', true)$$, 'You can have up to 30%', 'a 31st moderator'); select t.ok(jsonb_array_length(public.live_mod('mod29', true)->'mods') = 30, 'thirty is fine');
do $$ begin for n in 1..199 loop perform public.live_word('w' || n || 'x', true); end loop; end $$; select t.says($$select public.live_word('one more', true)$$, 'You can block up to 200%', 'a 201st word');

\echo '— live, questions'
select t.be('server'); delete from public.live_mods; select t.breathe(); create function t.askable() returns void language sql security definer as $$ delete from public.action_pace where kind = 'live_ask' $$; grant execute on function t.askable() to public;
create function t.ask(p uuid) returns public.live_asks language sql security definer as $$ select * from public.live_asks where id = p $$; grant execute on function t.ask(uuid) to public;
select t.be('dee'); insert into public.live_streams (host_id, host_handle, room_name) values (t.id('dee'), 'x', 'r-ask') returning id as aq \gset
select gen_random_uuid() as q1, gen_random_uuid() as q2, gen_random_uuid() as q3, gen_random_uuid() as q4, gen_random_uuid() as q5, gen_random_uuid() as q6 \gset
select t.be('ben'); select t.ok(public.live_sync(:'aq')->'room'->'asks' is null, 'a live from an older app keeps its questions on the host''s phone');
select t.refused(format('select public.live_ask(%L, gen_random_uuid(), %L)', :'aq', 'x?'), 'asking before the host takes questions');
select t.refused('select * from public.live_asks', 'reading the questions directly'); select t.refused('select * from public.live_ask_votes', 'reading who voted');
select t.be('dee'); update public.live_streams set asks_open = true where id = :'aq';
update public.live_streams set cover = t.id('dee') || '/live-11111111-2222-3333-4444-555555555555.jpg' where id = :'aq'; select t.ok((select cover is not null from public.live_streams where id = :'aq'), 'a host chooses a cover');
select t.refused(format('update public.live_streams set cover = %L where id = %L', c, :'aq'), 'a cover from ' || w) from (values ('https://elsewhere.example/x.jpg', 'another site'), (t.id('ben') || '/live-11111111-2222-3333-4444-555555555555.jpg', 'someone else''s folder'), (t.id('dee') || '/../x/live-1.jpg', 'a strange address')) v(c, w);
select t.be('ben'); select t.ok(public.live_ask(:'aq', :'q1', '  How long   does the rice take? ')->>'state' = 'waiting' and public.live_ask(:'aq', :'q1', 'x')->>'id' = :'q1', 'a question joins the line, once however often it is sent');
select t.ok(public.live_sync(:'aq')->'me'->'asks' = jsonb_build_array(jsonb_build_object('id', :'q1', 'body', 'How long does the rice take?', 'state', 'waiting')), 'whoever asked finds it again after a restart');
select t.be('cal'); select t.ok((public.live_ask(:'aq', :'q2', 'HOW LONG DOES THE RICE TAKE')->>'joined')::boolean and (t.ask(:'q1')).votes = 1 and (t.ask(:'q2')).id is null, 'the same question again is a vote for the first');
select public.live_ask(:'aq', :'q2', 'how long does the rice take??'); select public.live_ask_vote(:'q1'); select t.ok((t.ask(:'q1')).votes = 1 and public.live_sync(:'aq')->'me'->'asked' = jsonb_build_array(:'q1'), 'one vote each');
select t.ok(d->'top'->0->>'handle' = 'ben' and d->'line' = jsonb_build_array(left(:'q1', 8)), 'everyone sees the line') from (select public.live_sync(:'aq')->'room'->'asks' d) x;
select t.be('ben'); select t.refused(format('select public.live_ask_vote(%L)', :'q1'), 'voting for your own question');
select t.askable(); select t.be('cal'); select public.live_ask(:'aq', :'q3', 'Which pot?'); select public.live_ask(:'aq', :'q4', 'Can I use brown rice?'); select public.live_ask(:'aq', :'q5', 'Salt first?');
select t.says(format('select public.live_ask(%L, gen_random_uuid(), %L)', :'aq', 'And oil?'), 'You already have 3 questions in line.%', 'a fourth in line');
select t.be('ben'); select public.live_ask_vote(:'q4'); select public.live_ask_vote(:'q5'); select t.be('dee'); select public.live_ask_vote(:'q5'); select public.live_ask_vote(:'q5');
select t.ok(public.live_sync(:'aq')->'room'->'asks'->'line' = (select jsonb_agg(left(x::text, 8) order by n) from unnest(array[:'q5', :'q1', :'q4', :'q3']::uuid[]) with ordinality v(x, n)), 'most votes first, then the oldest');
select t.askable(); select t.be('cal'); select t.refused(format('select public.live_ask_set(%L, %L)', :'q1', 'show'), 'a viewer choosing what is on the screen'); select t.refused(format('select public.live_ask_set(%L, %L)', :'q1', 'drop'), 'a viewer dropping someone else''s');
select public.live_ask_set(:'q3', 'drop'); select t.ok((t.ask(:'q3')).state = 'removed', 'anyone may take back their own');
select t.be('dee'); select public.live_ask_set(:'q5', 'show'); select public.live_ask_set(:'q5', 'show');
select t.ok(d->'on'->>'body' = 'Salt first?' and jsonb_array_length(d->'top') = 2, 'the host puts one on the screen') from (select public.live_sync(:'aq')->'room'->'asks' d) x;
select t.ok(t.id('cal') = any((t.clock(:'aq')).pull), 'and whoever asked is told');
select public.live_ask_set(:'q1', 'show'); select t.ok((t.ask(:'q5')).state = 'done' and (t.ask(:'q5')).done_at is not null and (t.ask(:'q1')).shown_at is not null, 'the next one finishes the last, and the times are kept');
select public.live_ask_set(:'q1', 'done'); select t.ok(public.live_sync(:'aq')->'room'->'asks'->'on' is null, 'and a question can be finished');
select t.be('ben'); select t.ok(public.live_ask(:'aq', gen_random_uuid(), 'How long does the rice take?')->>'state' = 'waiting', 'an answered question can be asked again later');
-- Safety holds here as well.
select t.be('dee'); select public.live_mod('cal', true); select t.be('ben'); select public.live_ask(:'aq', :'q6', 'why is it so r0tten?');
select t.ok((t.ask(:'q6')).state = 'held' and not public.live_sync(:'aq')::text like '%rotten%' and public.live_sync(:'aq')->'me'->'asks' @> jsonb_build_array(jsonb_build_object('id', :'q6', 'state', 'held')), 'a blocked word holds a question, and its asker is told');
select t.be('zed'); select t.ok(not public.live_sync(:'aq')::text like '%r0tten%' and not public.live_sync(:'aq')::text like '%' || left(:'q6', 8) || '%', 'and nobody else');
select t.be('cal'); select t.ok(public.live_sync(:'aq')->'desk'->'asks'->0->>'word' = 'rotten', 'a moderator sees it, and why'); select t.refused(format('select public.live_ask_set(%L, %L)', :'q4', 'show'), 'a moderator choosing what is on the screen');
select public.live_ask_set(:'q6', 'let'); select t.ok((t.ask(:'q6')).state = 'waiting' and public.live_sync(:'aq')->'desk'->'log'->0->>'what' = 'ask_let', 'lets it through, and it is written down');
select public.live_ask_set(:'q6', 'drop'); select t.ok(public.live_sync(:'aq')->'desk'->'log'->0->>'what' = 'ask_down', 'or takes one down');
select public.live_mute(:'aq', t.id('ben'), 5); select t.be('ben'); select t.says(format('select public.live_ask(%L, gen_random_uuid(), %L)', :'aq', 'hey?'), 'You can''t ask for 5 minutes.', 'asking while muted'); select t.be('cal'); select public.live_mute(:'aq', t.id('ben'), 0); select t.askable();
-- Blocked people never receive each other's words, one by one or all together.
select t.be('zed'); select gen_random_uuid() as z1 \gset
select public.live_ask(:'aq', :'z1', 'zed wants to know'); select t.be('ben'); select public.block_user('zed', true);
select t.ok(not d::text like '%zed wants%' and d->'line' @> jsonb_build_array(left(:'z1', 8)), 'someone you blocked is left out, and your place still counts') from (select public.live_sync(:'aq')->'room'->'asks' d) x; select t.refused(format('select public.live_ask_vote(%L)', :'z1'), 'voting for theirs');
select t.be('server'); update public.live_clock set present = array[t.id('ben'), t.id('cal')] where stream_id = :'aq'; select t.settle(:'aq'); update public.live_clock set rev = rev + 1 where stream_id = :'aq';
select t.ok(not d::text like '%zed wants%' and d->'top' @> jsonb_build_array(jsonb_build_object('id', :'z1', 'hush', true)), 'what goes to everyone at once goes without those words') from (select public.live_take(:'aq', gen_random_uuid())->'room'->'asks' d) x;
update public.live_clock set present = array[t.id('cal')], rev = rev + 1, pump = null where stream_id = :'aq'; select t.ok(public.live_take(:'aq', gen_random_uuid())->'room'->'asks'->'top' @> jsonb_build_array(jsonb_build_object('id', :'z1', 'body', 'zed wants to know')), 'and with them when nobody there minds');
select t.be('ben'); select public.block_user('zed', false);
-- Older apps.
select t.be('dee'); select public.live_ask_relay(:'aq', gen_random_uuid(), 'from an older app'); select t.ok(exists (select 1 from jsonb_array_elements(public.live_sync(:'aq')->'room'->'asks'->'top') x where x->>'body' = 'from an older app' and x->'handle' is null), 'a question from an older app joins without a name');
select t.be('cal'); select public.live_ask_relay(:'aq', gen_random_uuid(), 'forged'); select t.ok(t.raw($$select 1 from public.live_asks where body = 'forged'$$) = 0, 'only through the host''s phone');
select t.be('ben'); select t.ok(jsonb_array_length(d->'answered') = 2 and d->'answered'->0->>'body' = 'Salt first?' and (d->'answered'->1->>'mine')::boolean and d->'left' is null, 'what was answered can be read back') from (select public.live_story(:'aq') d) x;
select t.be('dee'); select t.ok((d->>'left')::int > 0 and d ? 'followers', 'and the host sees what is left and what it brought') from (select public.live_story(:'aq') d) x;
update public.live_streams set rules = 'Be kind' where id = :'aq'; select t.refused(format('update public.live_streams set rules = repeat(%L, 121) where id = %L', 'x', :'aq'), 'rules nobody would read');
-- Who can watch.
update public.live_streams set visibility = 'friends' where id = :'aq'; select t.be('cal'); select t.ok(t.count(format('select 1 from public.live_streams where id = %L', :'aq')) = 0, 'a live for friends is hidden from a follower'); select t.refused(format('select public.live_story(%L)', :'aq'), 'reading what was answered in it');
select t.be('dee'); select public.set_follow('cal', true); select t.be('cal'); select t.ok(t.count(format('select 1 from public.live_streams where id = %L', :'aq')) = 1, 'and open to a friend'); select t.be('dee'); select public.set_follow('cal', false);
update public.live_streams set visibility = 'adults' where id = :'aq'; select t.be('ben'); select t.ok(t.count(format('select 1 from public.live_streams where id = %L', :'aq')) = 0, 'adults only is closed to someone who never said how old they are');
select t.be('server'); insert into public.birth_dates (user_id, born) values (t.id('ben'), current_date - interval '17 years'); select t.be('ben'); select t.refused(format('select public.live_sync(%L)', :'aq'), 'and at 17');
select t.be('server'); update public.birth_dates set born = current_date - interval '18 years' where user_id = t.id('ben'); select t.be('ben'); select t.ok(public.live_sync(:'aq')->'room' is not null, 'and opens on the 18th birthday'); select t.be(null); select t.ok(t.count(format('select 1 from public.live_streams where id = %L', :'aq')) = 0, 'nobody signed out sees it');
select t.be('server'); delete from public.birth_dates where user_id = t.id('ben'); select t.be('dee'); select t.refused(format('update public.live_streams set visibility = %L where id = %L', 'nobody', :'aq'), 'a group that doesn''t exist'); update public.live_streams set visibility = 'public' where id = :'aq';
-- Who hears about it. Everything it does is undone again.
select t.be('server'); create function t.told(p_who text, p_vis text, p_tell boolean default true) returns boolean language plpgsql security definer as $$ declare st uuid; told boolean; begin
  begin
    update public.live_streams set started_at = now() - interval '1 hour' where host_id = t.id('dee'); insert into public.phone_devices (token, user_id) values (t.phone('told'), t.id(p_who));
    insert into public.live_streams (host_id, host_handle, room_name, visibility, tell_followers) values (t.id('dee'), 'x', 'r-told', p_vis, p_tell) returning id into st;
    told := exists (select 1 from public.alerts_due where stream_id = st and recipient_id = t.id(p_who)); raise exception 'undo';
  exception when others then if sqlerrm <> 'undo' then raise; end if; end;
  return told; end $$; grant execute on function t.told(text, text, boolean) to authenticated;
select t.be('dee'); select t.ok(t.told('cal', 'public') and t.told('cal', 'followers'), 'a follower hears about a live'); select t.ok(not t.told('cal', 'public', false), 'unless the host turned that off');
select t.ok(not t.told('cal', 'friends'), 'and not about one for friends they can''t open'); select public.set_follow('cal', true); select t.ok(t.told('cal', 'friends'), 'a friend does'); select public.set_follow('cal', false);
select t.ok(not t.told('cal', 'adults'), 'nor about an adults-only one without an age'); select t.be('server'); insert into public.birth_dates (user_id, born) values (t.id('cal'), current_date - interval '17 years'); select t.be('dee'); select t.ok(not t.told('cal', 'adults'), 'or at 17');
select t.be('server'); update public.birth_dates set born = current_date - interval '18 years' where user_id = t.id('cal'); select t.be('dee'); select t.ok(t.told('cal', 'adults'), 'but at 18'); select t.be('server'); delete from public.birth_dates where user_id = t.id('cal');
select t.be('dee'); update public.live_streams set asks_open = false where id = :'aq'; select t.be('zed'); select t.says(format('select public.live_ask(%L, gen_random_uuid(), %L)', :'aq', 'too late?'), 'The host isn''t taking questions right now', 'asking when the host stopped');
select t.be('dee'); select t.ok(public.live_ask(:'aq', gen_random_uuid(), 'What is everyone cooking?')->>'state' = 'waiting', 'the host can still put up their own');
select t.be('zed'); select public.submit_report('live_ask', :'q4', 'scam'); select t.be('dee'); select public.live_remove(:'aq', t.id('cal')); select t.ok((t.ask(:'q4')).state = 'removed', 'removing someone takes their questions too');
select t.be('server'); insert into public.staff values (t.id('plain')) on conflict do nothing; select t.be('plain'); select t.ok(exists (select 1 from public.review_queue() where target_kind = 'live_ask' and snapshot = 'Can I use brown rice?'), 'a question can be reported'); select public.review_decide('live_ask', :'q4', 'remove', 'scam', 'No');
select t.be('server'); delete from public.staff where user_id = t.id('plain'); delete from public.reports where true; delete from public.moderation_actions; delete from public.notifications where kind in ('penalty', 'report'); delete from public.live_bans where stream_id = :'aq';
do $$ declare st uuid := (select id from public.live_streams where room_name = 'r-ask'); begin
  delete from public.live_asks where stream_id = st; update public.live_streams set asks_open = true where id = st;
  insert into public.live_asks (id, stream_id, body, fold, state) select gen_random_uuid(), st, repeat('ɛ', 130) || n, 'f' || n, 'waiting' from generate_series(1, 50) n; end $$;
select t.ok(jsonb_array_length(d->'top') = 20 and jsonb_array_length(d->'line') = 50, 'a long line is told in short') from (select public.live_asks_doc(:'aq') d) x;
select t.be('zed'); select t.says(format('select public.live_ask(%L, gen_random_uuid(), %L)', :'aq', 'one more?'), 'The line is full.%', 'a 51st question'); select t.askable();
select t.be('server'); delete from public.live_streams where id = :'aq' or room_name = 'r-safe'; delete from public.live_mods; select t.ok(not exists (select 1 from public.live_asks), 'a deleted live takes its questions with it');
select t.be('dee'); select public.live_mod('cal', true); insert into public.live_streams (host_id, host_handle, room_name) values (t.id('dee'), 'x', 'r-safe-1b') returning id as sl \gset

\echo '— reporting a live'
select t.be('zed'); select public.live_say(:'sl', gen_random_uuid(), 'pay me') ->> 'id' as zm \gset
select t.be('cal'); select public.submit_report('live', :'sl', 'scam', 'look now'); select public.submit_report('live_comment', :'zm', 'scam');
select t.be('ben'); select public.submit_report('person', 'zed', 'minor_safety'); select t.refused($$select public.submit_report('live', gen_random_uuid()::text, 'scam')$$, 'reporting a live that isn''t there');
select t.be('dee'); select t.refused(format('select public.submit_report(%L, %L, %L)', 'live', :'sl', 'scam'), 'reporting your own live'); update public.live_streams set visibility = 'followers' where id = :'sl';
select t.be('server'); insert into public.staff values (t.id('plain')) on conflict do nothing;
select t.be('plain'); select t.ok(target_kind = 'live' and snapshot like 'Live · General · % watching' and subject = 'dee', 'a live that is still on is first in line') from public.review_queue() limit 1;
select t.ok(public.live_sync(:'sl')->'room' is not null, 'whoever reviews it can look, even when it is for followers');
select t.ok(exists (select 1 from public.review_queue() where target_kind = 'live_comment' and snapshot = 'pay me' and subject = 'zed'), 'a comment in a live reaches them too');
select public.review_decide('live_comment', :'zm', 'remove', 'scam', 'No begging'); select public.review_decide('live', :'sl', 'remove', 'scam', 'Not allowed');
select t.ok((select status = 'ended' and end_reason = 'orbit' from public.live_streams where id = :'sl') or t.raw(format('select 1 from public.live_streams where id = %L and status = %L and end_reason = %L', :'sl', 'ended', 'orbit')) = 1, 'ending it ends it for everyone');
select t.refused(format('select public.live_sync(%L)', :'sl'), 'and the reviewer can''t look any longer');
select t.be('dee'); select t.ok((select target_kind = 'live' and note = 'Not allowed' from public.my_standing() limit 1), 'the host is told why, and can appeal');
select t.refused(format('select public.live_mute(%L, t.id(%L), 5)', :'sl', 'ben'), 'acting in a live that is over');
select t.be('zed'); select public.appeal_decision((select id from public.my_standing() limit 1), 'It was a joke');
select t.be('cal'); select t.ok(t.raw(format('select 1 from public.live_messages where id = %L and state = %L', :'zm', 'removed')) = 1, 'the comment is gone');
select t.be('plain'); select public.review_answer_appeal((select id from public.review_appeals() limit 1), true, 'Fair'); select t.ok(t.raw(format('select 1 from public.live_messages where id = %L and state = %L', :'zm', 'shown')) = 1, 'and comes back when an appeal is accepted');
select t.be('dee'); insert into public.live_streams (host_id, host_handle, room_name) values (t.id('dee'), 'x', 'r-safe-2') returning id as sl2 \gset
select t.be('cal'); select public.submit_report('person', 'dee', 'scam'); select t.be('plain'); select public.review_decide('person', t.id('dee'), 'suspend', 'scam', 'Enough', 1);
select t.ok(t.raw(format('select 1 from public.live_streams where id = %L and status = %L and end_reason = %L', :'sl2', 'ended', 'orbit')) = 1, 'pausing an account also ends the live it is doing');
select t.be('server'); delete from public.moderation_actions; delete from public.staff where user_id = t.id('plain'); delete from public.live_streams where id in (:'sl', :'sl2'); delete from public.reports where true; delete from auth.users where email like 'mod%';
select t.ok(not exists (select 1 from public.live_actions where stream_id in (:'sl', :'sl2')) and not exists (select 1 from public.live_mutes) and not exists (select 1 from public.live_held), 'a deleted live takes its records with it');
delete from public.live_words; delete from public.live_mods; delete from public.notifications where kind in ('penalty', 'report');

\echo '— Discover does what people ask'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['fan', 'old', 'fresh', 'nosy']) u;
create temp table was as select id, status from public.posts; update public.posts set status = 'draft';
create function t.about(p_who text, p_name text, p_topic text, p_days int, p_ai boolean default false, p_views int default 1000) returns uuid language plpgsql security definer as $$
declare v uuid := t.post(p_who, p_name); begin
  update public.posts set topic = p_topic, ai_made = p_ai, view_count = p_views, created_at = now() - make_interval(days => p_days) where id = v; return v; end $$;
-- What comes back, as "name:reason name:reason".
create function t.feed(p_limit int default 30, p_seen uuid[] default '{}', p_choices jsonb default null) returns text language sql as $$
  select string_agg((f.post).caption || ':' || f.reason, ' ' order by f.o) from (select x.*, row_number() over () o from public.discover_feed(p_limit, p_seen, p_choices, 'session-fan-1') x) f $$;
grant execute on all functions in schema t to public;
select t.about('old', 'm' || i, 'music', 100 + i) from generate_series(1, 9) i;
select t.about('old', 'f' || i, 'football', 100 + i) from generate_series(1, 9) i;
select t.about('dee', 'c' || i, 'cooking', 100 + i) from generate_series(1, 9) i;

select t.be('fan');
select t.ok(public.my_discover() = '{"ai": true, "new": true, "pull": [], "ready": 0, "topics": {}, "videos": [], "gravity": true, "creators": []}', 'everything starts at Normal, with nothing hidden');
select t.ok(t.feed() !~ '\m([a-z])\d:\S+ \1\d', 'the same topic never comes twice in a row while another is waiting');
select t.ok((select count(*) = 27 and count(distinct (post).id) = 27 from public.discover_feed(30)), 'and nothing is lost or shown twice');
select t.ok((select array_agg(x order by x) from (select (post).id x from public.discover_feed(12) ) a) && (select array_agg((post).id) from public.discover_feed(12)), 'the same question gets the same answer');
with a as (select array_agg((post).id) ids from public.discover_feed(12)), b as (select array_agg((post).id) ids from a, public.discover_feed(12, a.ids)) select t.ok(not a.ids && b.ids and cardinality(b.ids) = 12, 'loading more never repeats a video') from a, b;
with a as (select array_agg((post).id) ids from public.discover_feed(1)), b as (select (post).topic from a, public.discover_feed(1, a.ids)) select t.ok(b.topic <> (select topic from public.posts where id = a.ids[1]), 'and the next page doesn''t open with the topic the last one closed with') from a, b;
select public.discover_choose('[{"k":"topic","id":"football","v":0}]');
select t.ok(t.feed() !~ '\mf\d' and t.feed() ~ '\mm\d', 'a topic on Never doesn''t appear');
select public.discover_choose('[{"k":"topic","id":"football","v":1},{"k":"topic","id":"music","v":3}]');
select t.ok(t.feed(11) ~ '\mm1:more' and (select count(*) filter (where (post).topic = 'music') > 2 * count(*) filter (where (post).topic = 'football') and count(*) filter (where (post).topic = 'football') >= 1 from public.discover_feed(11)), 'More comes more often than Less, and Less still comes');
-- Two at a time, or a topic on Less waits for a turn that never arrives.
do $$ declare got uuid[] := '{}'; more uuid[]; begin
  for i in 1 .. 6 loop select array_agg((post).id) into more from public.discover_feed(2, got); got := got || more; end loop;
  perform t.ok((select count(*) between 1 and 3 from public.posts where id = any (got) and topic = 'football'), 'Less gets its turn on short pages too');
end $$;
select public.discover_choose('[{"k":"topic","id":"football","v":2},{"k":"topic","id":"music","v":2},{"k":"creator","id":"DEE","v":1}]');
select t.ok(t.feed() !~ '\mc\d' and public.my_discover()->'creators' = '["dee"]', 'a creator turned off doesn''t appear');
select public.discover_choose('[{"k":"creator","id":"dee","v":0}]');
select t.ok(t.feed() ~ '\mc\d', 'and comes back when that is undone');
select id as m1 from public.posts where caption = 'm1' \gset
select public.discover_choose(format('[{"k":"video","id":%s,"v":1}]', to_json(:'m1'::text))::jsonb);
select t.ok(t.feed() !~ '\mm1:' and t.feed() ~ '\mm2:', 'one video can be hidden for good');

select t.be('nosy');
select t.refused('select * from public.discover_hidden_videos', 'reading what anyone hid');
select t.refused('select * from public.discover_topics', 'reading what anyone chose');
select t.refused('select * from public.discover_hidden_creators', 'finding out who turned you off');
select t.refused('insert into public.discover_topics values (t.id(''fan''), ''news'', 0)', 'choosing for somebody else');
select t.ok(t.feed() ~ '\mm1:' and public.my_discover()->'videos' = '[]', 'one person''s choices never touch another''s Discover');
select t.be(null);
select t.refused('select public.my_discover()', 'reading choices while signed out');
select t.refused('select public.discover_choose(''[]'')', 'saving choices while signed out');
select t.ok(t.feed(30, '{}', format('{"topics":{"music":0},"creators":["Dee"],"videos":[%s]}', (select to_json(id::text) from public.posts where caption = 'f1'))::jsonb) !~ '\m(m\d|c\d|f1):', 'signed out, the choices on the phone are obeyed');
select t.ok(t.feed(30, '{}', '{"topics":7,"creators":{"a":1},"videos":["no"],"ai":[1]}') ~ '\mm1:', 'and nonsense is ignored instead of failing');

select t.be('fan');
select public.discover_choose('[{"k":"video","id":"gone","v":1},{"k":"creator","id":"nobody","v":1},{"k":"topic","id":"chess","v":0},{"k":"later","v":1},{"k":"ai","v":0}]');
select t.ok(public.my_discover()->>'ai' = 'false' and public.my_discover()->'topics' = '{}', 'choices that mean nothing are passed over, and the ones behind them still count');
select t.refused('select public.discover_choose(''{"k":"ai"}'')', 'something that isn''t a list');
select t.be('server'); select t.about('old', 'robot', 'music', 1, true);
select t.be('fan'); select t.ok(t.feed() !~ 'robot', 'no AI-made video when they are off');
select public.discover_choose('[{"k":"ai","v":1}]'); select t.ok(t.feed() ~ 'robot', 'and they are back when switched on');
select public.discover_choose('[{"k":"topic","id":"music","v":0},{"k":"creator","id":"old","v":1},{"k":"new","v":0},{"k":"reset"}]');
select t.ok(public.my_discover() = '{"ai": true, "new": true, "pull": [], "ready": 0, "topics": {}, "videos": [], "gravity": true, "creators": []}', 'reset starts Discover again');

select t.be('server'); select t.about('fresh', 'debut', 'nature', 20, false, 3); update public.posts set created_at = now() - interval '1 day' where caption ~ '^[mfc]\d$';
select t.be('fan');
select t.ok(split_part(t.feed(), ' ', 4) = 'debut:new', 'the fourth place goes to a new creator, and says so');
select public.discover_choose('[{"k":"new","v":0}]'); select t.ok(t.feed() !~ ':new', 'unless that is off');
select public.discover_choose('[{"k":"new","v":1}]');
select public.set_like((select video_url from public.posts where caption = 'c1'), true); select t.ok(t.feed() !~ ':(watch|keep|talk|creator)', 'one like changes nothing anybody would notice');
select public.set_follow('dee', true); select t.ok(t.feed() ~ '\mc\d:follow', 'following is given as the reason');
select public.record_video_view((select video_url from public.posts where caption = 'm1')); select t.ok(t.feed() ~ ' m1:again$', 'a video already watched comes after everything new');
select t.be('server'); create temp table far as select t.about('dee', 'z' || i, 'news', case when i = 700 then 400 else 200 end) as id, i from generate_series(1, 700) i;
insert into public.video_views (post_id, viewer_id) select id, t.id('fan') from far where i < 700;
select t.be('fan'); select t.ok(t.feed() ~ '\mz700:', 'watching hundreds of videos doesn''t hide an older one not seen yet');
select t.be('server'); delete from public.posts where id in (select id from far);
select t.be('dee'); select t.ok(t.feed() ~ '\mc\d:yours', 'your own video says so');
select t.be('old'); select public.block_user('fan', true);
select t.be('fan'); select t.ok(t.feed() !~ '\mm\d', 'a block still counts in Discover');
select t.be('old'); select public.block_user('fan', false); insert into public.user_privacy_settings (user_id, private_account) values (t.id('old'), true) on conflict (user_id) do update set private_account = true;
select t.be('fan'); select t.ok(t.feed() !~ '\mm\d', 'and a private account stays out of it');
select t.be('server'); update public.posts set visibility = 'friends' where caption = 'c3'; update public.posts set status = 'removed' where caption = 'c4';
select t.be('fan'); select t.ok(t.feed() !~ '\mc[34]:', 'as do videos for friends and ones taken down');

\echo '— Gravity'
select t.be('server'); insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['gia', 'hal', 'ivy']) u;
update public.posts set status = 'draft'; create temp table g as
  select tp as topic, i, t.about(case i % 2 when 0 then 'dee' else 'ben' end, tp || i, tp, 100) as id from unnest(array['tech', 'art', 'film', 'cars', 'diy']) tp, generate_series(1, 12) i;
grant select on g to public;
create function t.saw(p_topic text, p_from int, p_to int, p_ms int, p_share boolean default false) returns void language sql as $$
  select public.gravity_learn((select jsonb_agg(jsonb_build_object('id', id, 'ms', p_ms, 'share', p_share)) from g where topic = p_topic and i between p_from and p_to)) $$;
create function t.pull(p_who text, p_key text) returns numeric language sql security definer as $$ select pull from public.gravity_of(t.id(p_who)) where key = p_key or (p_key = '' and kind = 'proof') $$;
-- How many of the next thirty are about something.
create function t.many(p_topic text) returns bigint language sql as $$ select count(*) from public.discover_feed(20) where (post).topic = p_topic $$;
grant execute on all functions in schema t to public;

select t.be(null); select t.refused('select public.gravity_learn(''[]'')', 'learning about somebody signed out');
select t.be('gia');
select t.refused('select * from public.gravity_watches', 'reading what anyone watched, even yourself, outside Discover');
select t.refused('select * from public.gravity_of(auth.uid())', 'asking what pulls somebody');
select t.refused('select public.gravity_learn(''{}'')', 'nonsense instead of a list');
select t.saw('tech', 1, 3, 5000);
select t.ok(t.pull('gia', '') = 0 and t.pull('gia', 'tech') = 0, 'three videos prove nothing yet');
select t.saw('art', 1, 8, 5000); select t.saw('film', 1, 8, 500); select t.saw('cars', 1, 5, 4000);
select t.ok(t.pull('gia', '') = 1, 'twenty do');
select t.ok(t.pull('gia', 'film') < -0.3 and t.pull('gia', 'art') > 0, 'skipping pushes a topic away, watching to the end pulls it closer');
select t.ok(t.many('film') < t.many('art') and t.many('film') > 0, 'and Discover follows, without ever dropping a topic');
select t.pull('gia', 'cars') as before \gset
select public.set_like((select video_url from public.posts p join g using (id) where g.topic = 'cars' and i = i0), true) from generate_series(1, 5) i0;
select t.pull('gia', 'cars') - :before as likes \gset
select t.pull('gia', 'diy') as diy0 \gset
select t.saw('diy', 1, 5, 4000); select t.pull('gia', 'diy') as diy1 \gset
select public.post_comment((select video_url from public.posts p join g using (id) where g.topic = 'diy' and i = 1), 'How did you make this?');
select t.ok(t.pull('gia', 'diy') - :diy1 > :likes, 'one comment counts for more than five likes');
select t.pull('gia', 'diy') as diy2 \gset
select public.post_comment((select video_url from public.posts p join g using (id) where g.topic = 'diy' and i = 1), 'And again ' || i) from generate_series(1, 5) i;
select t.ok(abs(t.pull('gia', 'diy') - :diy2) < 0.05, 'six comments on one video count as one');
select public.post_comment((select video_url from public.posts p join g using (id) where g.topic = 'diy' and i = i0), 'Nice') from generate_series(2, 4) i0;
select t.ok(public.my_discover()->'pull'->>0 = 'diy' and t.feed() ~ ':talk' and t.many('diy') >= t.many('tech'), 'what they talk about comes first, and says so');
select t.saw('tech', 4, 7, 5000, true);
select t.ok(t.pull('gia', 'tech') > t.pull('gia', 'art'), 'sharing counts for more than only watching');
select public.discover_choose('[{"k":"topic","id":"diy","v":0},{"k":"topic","id":"film","v":3}]');
select t.ok(t.many('diy') = 0 and t.many('film') > t.many('art'), 'what somebody chooses beats what Gravity learned');
select public.discover_choose('[{"k":"reset"}]');
select t.ok(public.my_discover()->'topics' = '{}' and (public.my_discover()->>'ready')::int = 100, 'clearing choices keeps what was learned');
select t.be('hal'); select t.ok(t.feed() !~ ':(watch|keep|talk|creator)' and (public.my_discover()->>'ready')::int = 0, 'and none of it reaches anybody else');
select t.be('gia');
select public.gravity_learn(jsonb_build_array(jsonb_build_object('id', (select id from g where topic = 'cars' and i = 9), 'ms', 90000000), jsonb_build_object('id', 'no', 'ms', -4)));
select t.ok(t.raw(format('select 1 from public.gravity_watches where watched_ms > 15000')) = 0, 'a video left running counts three times at most');
select public.discover_choose('[{"k":"forget"}]');
select t.ok(t.pull('gia', '') = 0 and t.raw('select 1 from public.gravity_watches') = 0 and public.my_discover()->'pull' = '[]', 'forgetting forgets everything, comments and saves too');
select t.saw('art', 1, 8, 5000); select public.discover_choose('[{"k":"gravity","v":0}]'); select t.saw('film', 1, 8, 5000);
select t.ok(t.raw('select 1 from public.gravity_watches') = 0 and not public.my_discover() ? 'pull', 'switched off, it keeps nothing and learns nothing');
select t.be('server'); select set_config('t.u', t.id('ivy')::text, false);
insert into public.birth_dates (user_id, born) values (t.id('ivy'), current_date - interval '15 years');
select t.be('ivy'); select t.ok(not (public.my_discover()->>'gravity')::boolean, 'under 18 it is off until they switch it on');
select t.saw('art', 1, 3, 5000); select t.ok(t.raw('select 1 from public.gravity_watches') = 0, 'and learns nothing before that');
select public.discover_choose('[{"k":"gravity","v":1}]'); select t.ok((public.my_discover()->>'gravity')::boolean, 'they can choose it');
select t.be('server'); delete from auth.users where email in ('gia', 'hal', 'ivy'); delete from public.posts where id in (select id from g); delete from public.notifications where body like '%omment%' and actor_id is null;
select t.ok(not exists (select 1 from public.gravity_watches), 'what it learned goes with the account');

\echo '— how far a video travels'
select t.be('server'); insert into auth.users (email, raw_user_meta_data) select 'r' || i, jsonb_build_object('username', 'r' || i) from generate_series(1, 130) i;
insert into auth.users (email, raw_user_meta_data) values ('maker', '{"username": "maker"}');
create temp table kept as select id, status from public.posts; update public.posts set status = 'draft';
select t.about('maker', 'hit', 'art', 101) as hit \gset
select t.about('maker', 'flat', 'art', 100) as flat \gset
create function t.watch(p_post uuid, p_from int, p_to int) returns void language sql security definer as $$ insert into public.video_views (post_id, viewer_id) select p_post, t.id('r' || i) from generate_series(p_from, p_to) i $$;
create function t.say(p_post uuid, p_from int, p_to int) returns void language sql security definer as $$ insert into public.comments (post_id, author_id, body) select p_post, t.id('r' || i), 'Lovely' from generate_series(p_from, p_to) i $$;
create function t.reach(p_post uuid) returns text language plpgsql security definer as $$ begin perform public.reach_count(p_post); return (select step || ':' || state || ':' || why from public.post_reach where post_id = p_post); end $$;
select t.ok(t.reach(:'hit') = '1:start:early', 'every video starts with a small group');
select t.watch(:'hit', 1, 19); select t.say(:'hit', 1, 19); select t.ok(t.reach(:'hit') = '1:start:early', 'and nothing is decided before the whole group has watched');
select t.watch(:'hit', 20, 25); select t.watch(:'flat', 1, 25);
select t.ok(t.reach(:'hit') = '2:growing:talk' and t.reach(:'flat') = '1:slowed:quiet', 'a video people talk about goes further, and one they don''t slows down');
select quality as q0 from public.post_reach where post_id = :'flat' \gset
select t.say(:'flat', 1, 1) from generate_series(1, 9); select t.reach(:'flat'); select quality as q1 from public.post_reach where post_id = :'flat' \gset
select t.ok(:q1 - :q0 < 0.11, 'ten comments by one person count as one');
select t.say(:'flat', 60, 90); select t.reach(:'flat'); select t.ok((select quality = :q1 from public.post_reach where post_id = :'flat'), 'comments by people who never watched it count nothing');
insert into public.video_views (post_id, session_key) select :'flat', 'phone-number-' || i from generate_series(1, 200) i; insert into public.video_views (post_id, viewer_id) values (:'flat', t.id('maker'));
select t.reach(:'flat'); select t.ok((select viewers = 25 from public.post_reach where post_id = :'flat'), 'signed-out phones and the maker don''t count, so nobody can sink or lift a video with them');
insert into public.gravity_watches (user_id, post_id, watched_ms, counts) select t.id('r' || i), :'hit', 100, false from generate_series(1, 25) i;
select t.ok((select watchers = 0 from public.reach_facts(:'hit')), 'watching by people who weren''t told is left out');
update public.gravity_watches set counts = true where post_id = :'hit' and user_id in (select t.id('r' || i) from generate_series(1, 4) i);
select t.ok((select held is null and part is null from public.reach_facts(:'hit')), 'below five people watching says nothing');
update public.gravity_watches set counts = true where post_id = :'hit'; delete from public.comments where post_id = :'hit';
select t.ok(t.reach(:'hit') = '1:slowed:left', 'a video everybody leaves at once slows down, and says why');
update public.gravity_watches set watched_ms = 10000 where post_id = :'hit'; select t.ok(t.reach(:'hit') = '2:growing:watch', 'one they watch to the end and again goes further without a word');
select t.watch(:'hit', 26, 120); select t.say(:'hit', 1, 60); select t.ok(t.reach(:'hit') like '3:growing:%', 'the next group decides about the next step');
insert into public.discover_hidden_videos (user_id, post_id) select t.id('r' || i), :'hit' from generate_series(1, 110) i;
select t.ok(t.reach(:'hit') = '1:slowed:unwanted', 'many who are not interested stop it, however long others watch'); delete from public.discover_hidden_videos where post_id = :'hit'; select t.reach(:'hit');
insert into public.launches (post_id, owner_id, days, state) values (:'flat', t.id('maker'), 3, 'done') returning id as bought \gset
insert into public.launch_views (launch_id, viewer_id) values (:'bought', t.id('r25')); select t.reach(:'flat');
select t.ok((select viewers = 24 from public.post_reach where post_id = :'flat'), 'people a launch brought don''t count'); delete from public.launches where id = :'bought'; select t.reach(:'flat');
select t.be('r130');
select t.ok(t.feed() ~ 'hit:\S+ flat:', 'the older video that earned its reach comes before the newer one that slowed down, and both are there');
select t.refused('select * from public.post_reach', 'reading how a video does');
select t.refused(format('select public.reach_count(%L)', :'hit'), 'counting it yourself');
select t.refused(format('select public.video_report(%L)', :'hit'), 'asking how somebody else''s video did');
select t.be('maker');
select t.ok((select r->>'state' = 'growing' and (r->>'viewers')::int = 120 and (r->>'talked')::int = 60 and (r->>'watched')::int = 100 and (r->>'next')::int = 500 from public.video_report(:'hit') r), 'a maker sees how their own did, in totals');
select t.ok((select r->>'why' = 'quiet' and r->'watched' = 'null' from public.video_report(:'flat') r), 'and why one slowed down');
select t.be('server'); update public.posts set visibility = 'friends' where id = :'flat'; select t.be('maker'); select t.ok(public.video_report(:'flat') = '{"state": "closed"}', 'a video that isn''t public has no reach');
select t.be('server'); update public.posts set visibility = 'public' where id = :'flat';
update public.post_reach set counted_at = now() - interval '9 minutes', viewers = 7 where post_id = :'flat'; select public.reach_touch(:'flat'); select t.ok((select viewers = 7 from public.post_reach where post_id = :'flat'), 'it isn''t counted again at every view');
update public.post_reach set counted_at = now() - interval '11 minutes' where post_id = :'flat'; select t.be('r100'); select public.record_video_view((select video_url from public.posts where caption = 'flat'));
select t.be('server'); select t.ok((select viewers = 26 from public.post_reach where post_id = :'flat'), 'but the next view after ten minutes does');
delete from auth.users where email ~ '^r[0-9]+$' or email = 'maker'; delete from public.posts where id in (:'hit', :'flat'); update public.posts p set status = k.status from kept k where k.id = p.id;
delete from public.notifications where actor_id is null and recipient_id not in (select id from public.orbit_profiles); select t.ok(not exists (select 1 from public.post_reach r where not exists (select 1 from public.posts p where p.id = r.post_id)), 'and it goes with the video');

\echo '— counting shares'
select t.be('server'); insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['shay', 'shot']) u;
select t.post('dee', 'sent') as sent \gset
select t.post('dee', 'close', 'friends') as close \gset
select t.be('shay');
select t.ok(public.record_share(:'sent') = 1 and public.record_share(:'sent') = 1, 'one person counts once, however often they share');
select t.refused('select * from public.post_shares', 'reading who shared what');
select t.refused(format('update public.posts set share_count = 99 where id = %L', :'sent'), 'writing the number yourself');
select t.ok(public.record_share(:'close') = 0 and public.record_share(gen_random_uuid()) = 0, 'a video they can''t see, or that isn''t there, counts nothing');
select t.be('shot'); select t.ok(public.record_share(:'sent') = 2, 'somebody else counts too');
select t.be(null); select t.ok(public.record_share(:'sent', 'a-phone-1') = 3 and public.record_share(:'sent', 'a-phone-1') = 3 and public.record_share(:'sent', 'x') = 3 and public.record_share(:'sent') = 3, 'signed out, a phone counts once, and nothing without one');
select t.be('dee'); select t.ok(public.record_share(:'sent') = 3 and public.record_share(:'close') = 0, 'a maker sharing their own video counts nothing');
select t.refused('select * from public.post_shares', 'a maker asking who shared their video');
select t.be('server'); select public.purge_account(t.id('shot')); delete from auth.users where email = 'shot';
select t.ok((select share_count = 2 from public.posts where id = :'sent'), 'somebody who deletes their account takes their share with them');
delete from public.posts where id in (:'sent', :'close'); delete from auth.users where email = 'shay';
select t.ok(not exists (select 1 from public.post_shares), 'and a deleted video takes its shares');

\echo '— topics from hashtags'
select t.ok(public.topic_from_tags('Live guitar solo. #MUSIC #creators') = 'music' and public.topic_from_tags('#sports #football') = 'football' and public.topic_from_tags('#sports #community') = 'sports'
  and public.topic_from_tags('#dance #music') = 'dance' and public.topic_from_tags('#stem #tech') = 'tech' and public.topic_from_tags('football, no tag') is null and public.topic_from_tags(null) is null, 'the closest hashtag decides');

\echo '— saying what a video is about'
select id as c5 from public.posts where caption = 'c5' \gset
select t.refused(format('select public.set_post_about(%L, ''news'', false)', :'c5'), 'changing the topic of somebody else''s video');
select t.be('dee');
select t.ok((select topic = 'faith' and ai_made from public.set_post_about(:'c5', 'Faith', true)), 'a maker can change the topic and the AI mark later');
select t.ok((select topic is null and ai_made from public.set_post_about(:'c5', null, null)), 'and take the topic away');
select t.refused(format('select public.set_post_about(%L, ''chess'', false)', :'c5'), 'a topic Orbit doesn''t have');
select t.be('server');
select t.ok((select topic is null and not ai_made from public.publish_video(t.id('dee'), 'x', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('dee') || '/x.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, p_topic => 'chess')), 'a video with an unknown topic is still posted');
select t.ok((select topic = 'news' and ai_made from public.publish_video(t.id('dee'), 'y', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('dee') || '/y.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, p_topic => 'news', p_ai_made => true)), 'and one with a topic keeps it');
select t.ok((select topic = 'music' and topic_from = 'tags' from public.publish_video(t.id('dee'), 'x1 #music', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('dee') || '/x1.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true)), 'without a topic, its hashtags say it');
select t.ok((select topic is null and topic_from = 'maker' from public.publish_video(t.id('dee'), 'x2 #music', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('dee') || '/x2.mp4', 'video/mp4', 1000, 720, 1280, 5000, true, true, p_topic => 'none')), 'unless its maker says it has none');
delete from public.posts where caption ~ '^x[12] #music$';
select t.be('fan'); select public.discover_choose('[{"k":"creator","id":"old","v":1}]'); select t.be('server');
delete from auth.users where email in ('fan', 'old', 'fresh', 'nosy'); delete from public.posts where author_id is null or caption ~ '^[mfcxy]\d?$'; delete from public.follows where followed_handle = 'dee' and follower_handle = 'fan'; delete from public.notifications where actor_id is null and kind in ('like', 'follow');
select t.ok(not exists (select 1 from public.discover_settings) and not exists (select 1 from public.discover_hidden_creators), 'choices go with the account');
update public.posts p set status = w.status from was w where w.id = p.id;

\echo '— launches'
-- lia makes videos. The others watch, from two countries.
create function t.from(p text) returns void language sql as $$ select set_config('request.headers', case when p is null then '' else jsonb_build_object('cf-ipcountry', p)::text end, false) $$;
create function t.next() returns text language sql as $$ select coalesce(string_agg((n.post).caption, ',' order by (n.post).caption), '') from public.launches_next() n $$;
create function t.why(p_name text) returns text language sql as $$ select f.reason from public.discover_feed(30) f where (f.post).caption = p_name $$;
create function t.mine(p_name text, p_key text) returns jsonb language sql as $$ select l.launch->p_key from public.my_launches() l where (l.post).caption = p_name order by l.launch->>'created_at' desc limit 1 $$;
create function t.launch(p_name text, p_days int default 3, p_reach text default 'all', p_goal text default 'views') returns uuid language sql as $$
  select id from public.launch_start((select id from public.posts where caption = p_name), p_days, p_reach, p_goal) $$;
create function t.yes(p_id uuid) returns void language plpgsql security definer as $$
begin update public.launches set state = 'run', starts_at = now(), ends_at = now() + make_interval(days => days) where id = p_id; end $$;
-- Watches this many ordinary videos, so the next place for a launched one comes round.
create function t.watch(p_who text, p_n int) returns void language plpgsql security definer as $$
begin insert into public.video_views (post_id, viewer_id) select (select id from public.posts where caption = 'plain'), t.id(p_who) from generate_series(1, p_n); end $$;
grant execute on all functions in schema t to public;
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['lia', 'max', 'nia', 'oba', 'pia', 'kid', 'mum']) u;
insert into public.birth_dates (user_id, born) select t.id(u), date '1990-01-01' from unnest(array['lia', 'max', 'nia', 'oba', 'pia']) u;
insert into public.birth_dates (user_id, born) values (t.id('kid'), current_date - interval '15 years');
select t.post('lia', n) from unnest(array['one', 'two', 'three', 'four', 'five', 'six']) n; select t.post('lia', 'close', 'friends'); select t.post('mum', 'mums'); select t.post('kid', 'kids'); select t.post('dee', 'plain');
update public.posts set topic = 'music' where caption = 'one';

select t.be(null);
select t.refused('select public.launch_start(gen_random_uuid(), 3)', 'promoting while signed out');
select t.refused('select * from public.launches_next()', 'asking for launches while signed out');
select t.be('max');
select t.refused('select * from public.launches', 'reading launches directly');
select t.refused('select * from public.launch_views', 'reading who a launch reached');
select t.refused('select * from public.discover_people', 'reading who opened Discover');
select t.refused('select * from public.launch_places', 'reading countries');
select t.refused('select * from public.launch_people', 'reading who a video could be shown to');
select t.refused('select * from public.launch_doors', 'reading why a video can''t be promoted');
select t.refused('select public.launches_sweep()', 'ending launches by hand');
select t.says('select t.launch(''one'')', 'You can only promote your own videos', 'promoting somebody else''s video');
select t.refused('select * from public.launch_queue()', 'seeing what waits for a reviewer');
select t.be('mum'); select t.says('select t.launch(''mums'')', 'Promote is for people 18 and over.', 'promoting without having said how old you are');
select t.be('kid'); select t.says('select t.launch(''kids'')', 'Promote is for people 18 and over.', 'promoting under 18');
select t.be('lia');
select t.says('select t.launch(''close'')', '%Make it public first.', 'promoting a video for friends');
select t.says('select t.launch(''one'', 8)', 'Choose 1 to 7 days.', 'eight days');
select t.says('select t.launch(''one'', 3, ''moon'')', 'That can''t be chosen.', 'a place that isn''t one');
select t.from(null); select t.says('select t.launch(''one'', 3, ''country'')', '%Choose Everywhere.', 'a country nobody knows');
select public.launch_options((select id from public.posts where caption = 'one')) as o \gset
select t.ok(:'o'::jsonb->'people' = '[0,0,0,0,0,0,0]' and :'o'::jsonb->'here' = 'null' and :'o'::jsonb->'blocked' = 'null', 'with nobody there yet it promises nobody');

-- Who comes to Discover, and where from. A person counts once a day however often they come.
select t.from('SL'); select t.be('max'); select t.next(); select t.next(); select t.be('nia'); select t.next(); select t.be('kid'); select t.next(); select t.be('mum'); select t.next();
select t.from('NG'); select t.be('oba'); select t.next(); select t.from('GH'); select t.be('pia'); select t.next();
select t.ok(t.raw('select 1 from public.discover_people') = 4 and t.raw('select 1 from public.discover_days where country = ''SL'' and people = 2') = 1, 'grown-ups are counted once a day, the others not at all');
select t.ok(t.raw('select 1 from information_schema.columns where table_schema = ''public'' and table_name in (''launch_views'', ''discover_people'', ''launches'') and column_name ~ ''country''') = 1, 'no person''s country is kept');
select t.be('server'); update public.discover_people set last_day = current_date - 4 where user_id = t.id('pia');
select t.be('lia'); select t.from('SL');
select public.launch_options((select id from public.posts where caption = 'one')) as o \gset
select t.ok(:'o'::jsonb->'people' = '[3,3,3,3,4,4,4]' and :'o'::jsonb->'here' = '[2,2,2,2,2,2,2]' and :'o'::jsonb->>'country' = 'SL', 'it says how many came, by day and by country');
select t.be('max'); select public.discover_choose('[{"k":"topic","id":"music","v":0}]'); select t.be('nia'); select public.block_user('lia', true); select t.be('lia');
select t.ok(public.launch_options((select id from public.posts where caption = 'one'))->'people'->>0 = '1', 'and leaves out whoever wouldn''t be shown it');
select t.be('max'); select public.discover_choose('[{"k":"reset"}]'); select t.be('nia'); select public.block_user('lia', false);
select t.be('server');
create function t.came() returns text language sql as $$ select public.launch_options((select id from public.posts where caption = 'one'))->'people'->>0 $$; grant execute on function t.came() to public;
select t.be('lia'); select t.ok(t.came() = '3', 'back to three');
select public.block_user('nia', true); select t.ok(t.came() = '2', 'somebody the maker blocked is left out'); select public.block_user('nia', false);
select t.be('nia'); select public.discover_choose(jsonb_build_array(jsonb_build_object('k', 'video', 'id', (select id from public.posts where caption = 'one'), 'v', 1)));
select t.be('lia'); select t.ok(t.came() = '2', 'so is whoever hid the video'); select t.be('nia'); select public.discover_choose('[{"k":"reset"},{"k":"ai","v":0}]');
select t.be('lia'); select t.ok(t.came() = '3', 'AI off changes nothing for a video that isn''t'); select t.be('server'); update public.posts set ai_made = true where caption = 'one';
select t.be('lia'); select t.ok(t.came() = '2', 'and leaves them out for one that is'); select t.be('server'); update public.posts set ai_made = false where caption = 'one'; select t.be('nia'); select public.discover_choose('[{"k":"reset"}]');
select t.be('server'); update public.user_privacy_settings set private_account = true where user_id = t.id('lia');
select t.be('lia'); select t.says('select t.launch(''one'')', 'Your account is private%', 'promoting from a private account'); select t.ok(public.launch_options((select id from public.posts where caption = 'one'))->>'blocked' = 'private', 'and the app is told why');
select t.be('server'); update public.user_privacy_settings set private_account = false where user_id = t.id('lia');

-- Asked for, looked at, and only then shown.
select t.be('lia'); select t.launch('one', 3, 'all', 'follows') as l1 \gset
select t.ok(t.launch('one', 5) = :'l1' and (select count(*) = 1 from public.my_launches()), 'asking twice is asking once');
select t.ok(t.mine('one', 'state') = '"check"' and t.mine('one', 'by_day') = '[]', 'it waits for a reviewer');
select t.launch('two', 1, 'country') as l2 \gset
select t.says('select t.launch(''three'')', 'Two of your videos are already out%', 'a third at the same time');
select t.be('max'); select t.ok(t.next() = '', 'nobody is shown one that waits'); select t.ok(t.why('one') <> 'launch', 'and nothing says it is promoted yet');
select public.launch_did(:'l1'); select t.ok(t.raw('select 1 from public.launch_views') = 0, 'nor can it be counted');
select t.refused(format('select public.launch_decide(%L, true)', :'l1'), 'letting a launch through without being a reviewer');
select public.launch_stop(:'l1'); select t.ok(t.raw('select 1 from public.launches where state = ''stopped''') = 0, 'nobody can stop somebody else''s');
select t.be('rev');
select t.ok((select array_agg((q.post).caption order by q.launch->>'created_at') = array['one', 'two'] and bool_and(q.launch->>'reports' = '0') from public.launch_queue() q), 'a reviewer sees them, oldest first');
select public.launch_decide(:'l1', true); select public.launch_decide(:'l2', true);
select t.says(format('select public.launch_decide(%L, false)', :'l1'), 'Someone already decided this', 'deciding twice');
select t.be('lia'); select t.ok(t.mine('one', 'state') = '"run"' and (select count(*) = 2 from public.notifications where kind = 'launch' and body like '%is on its way%'), 'the maker is told it is out');
select t.ok(t.next() = '', 'nobody is shown their own');

-- Who gets it, how often, and what is counted.
select t.from('SL'); select t.be('max');
select t.ok((select count(*) = 1 from public.launches_next()), 'one place in the first ten, not two');
select t.ok(t.next() ~ '^(one|two)$', 'and it says which launch it is');
select public.launch_did(:'l1'); select public.launch_did(:'l1');
select t.ok(t.raw(format('select 1 from public.launch_views where launch_id = %L', :'l1')) = 1, 'a person is counted once');
select t.ok(t.next() = '', 'no second one before ten more videos');
select t.watch('max', 9); select t.ok(t.next() = '', 'nine is not ten');
select t.watch('max', 1); select t.ok(t.next() = 'two', 'then the other one, not the same again');
select t.ok((select count(*) = 0 from public.launches_next(array[(select id from public.posts where caption = 'two')])), 'nor one the phone already has');
select public.record_video_view((select video_url from public.posts where caption = 'two')); select t.ok(t.next() = '', 'nor one they have watched by themselves');
select t.from('NG'); select t.be('oba'); select t.watch('oba', 40); select t.ok(t.next() = 'one', 'one for Sierra Leone stays there');
select public.launch_did(:'l2'); select t.ok(t.raw(format('select 1 from public.launch_views where launch_id = %L', :'l2')) = 0, 'and isn''t counted elsewhere');
select t.be('kid'); select t.ok(t.next() = '', 'nobody under 18 is shown one'); select public.launch_did(:'l1');
select t.be('mum'); select t.ok(t.next() = '', 'nor anyone who hasn''t said'); select public.launch_did(:'l1');
select t.be('lia'); select public.launch_did(:'l1'); select t.ok(t.raw('select 1 from public.launch_views') = 1, 'none of them can be counted, nor the maker');
-- Discover comes to it by itself too. Then it is marked, never counted, and still not shown to its maker or anyone under 18.
select t.from('SL'); select t.be('nia'); select t.ok(t.why('one') = 'launch' and t.why('two') = 'launch' and t.why('three') <> 'launch', 'by itself it says so as well, and only the ones that are out');
select t.be('max'); select t.ok(t.why('two') = 'launch', 'also to somebody who has seen it');
select t.be(null); select t.ok(t.why('one') = 'launch', 'and to somebody signed out');
select t.from('NG'); select t.be('oba'); select t.ok(t.why('one') = 'launch' and t.why('two') <> 'launch', 'one for Sierra Leone is an ordinary video elsewhere');
select t.from('SL'); select t.be('lia'); select t.ok(t.why('one') is null and t.why('two') is null and t.why('three') = 'yours', 'its maker isn''t shown it while it is out');
select t.be('kid'); select t.ok(t.why('one') is null and t.why('two') is null and t.why('three') is not null, 'nor is anyone under 18');
select t.be('mum'); select t.ok(t.why('one') is null and t.why('three') is not null, 'nor anyone who hasn''t said');
select t.from('NG'); select t.be('kid'); select t.ok(t.why('two') is not null and t.why('one') is null, 'where it isn''t promoted they see it like any other');
select t.ok(t.raw('select 1 from public.launch_views') = 1, 'and none of that was counted');
select t.be('server'); update public.launches set ends_at = now() - interval '1 minute' where id = :'l1'; select t.from('SL'); select t.be('lia'); select t.ok(t.why('one') = 'yours', 'once it is over it is an ordinary video again');
select t.be('nia'); select t.ok(t.why('one') is distinct from 'launch', 'for everybody'); select t.be('server'); update public.launches set ends_at = starts_at + make_interval(days => days) where id = :'l1';
select t.from('SL'); select t.be('nia');
select public.discover_choose('[{"k":"creator","id":"lia","v":1}]'); select t.ok(t.next() = '', 'a creator somebody hid stays hidden'); select public.discover_choose('[{"k":"reset"}]');
select t.from('NG'); select t.ok(t.next() = 'one', 'one that asks to be followed is shown'); select public.set_follow('lia', true); select t.ok(t.next() = '', 'but nobody is asked to follow somebody they follow'); select public.set_follow('lia', false); select t.from('SL');
select t.be('server'); insert into public.reports (reporter_id, subject_id, target_kind, target_id, reason) select t.id('dee'), t.id('lia'), 'video', id, 'minor_safety' from public.posts where caption in ('one', 'two');
select t.be('nia'); select t.ok(t.next() = '', 'held back while something serious is looked at');
select t.be('server'); delete from public.reports where reporter_id = t.id('dee') and reason = 'minor_safety';

-- What came of it.
select t.be('max'); select public.launch_did(:'l1', 'visit'); select public.set_follow('lia', true); select public.set_like((select video_url from public.posts where caption = 'one'), true);
select t.from('NG'); select t.be('oba'); select public.launch_did(:'l1'); select t.from('GH'); select t.be('pia'); select public.launch_did(:'l1');
select public.record_video_view((select video_url from public.posts where caption = 'one'));
select t.be('dee'); select public.record_video_view((select video_url from public.posts where caption = 'one'));
select t.be('lia');
select t.ok(t.mine('one', 'people') = '3' and t.mine('one', 'visits') = '1' and t.mine('one', 'follows') = '1' and t.mine('one', 'likes') = '1', 'people, visits, follows and likes add up');
select t.ok(t.mine('one', 'by_day') = '[3]' and t.mine('one', 'own_by_day') = '[1]', 'and what it did by itself is kept apart');
select t.ok(t.mine('one', 'places') = '[{"c": null, "n": 3}]', 'one person in a country doesn''t name the country');
select t.be('server'); update public.launch_places set people = 3 where launch_id = :'l1' and country = 'SL'; select t.be('lia');
select t.ok(t.mine('one', 'places') = '[{"c": "SL", "n": 3}, {"c": null, "n": 2}]', 'three do');
select t.be('max'); select public.set_follow('lia', false); select t.be('lia'); select t.ok(t.mine('one', 'follows') = '0', 'whoever unfollows no longer counts');
select t.be('max'); select t.ok((select count(*) = 0 from public.my_launches()), 'nobody sees somebody else''s results');

-- How it ends.
select t.be('server'); update public.launches set starts_at = now() - interval '26 hours', ends_at = now() - interval '2 hours' where id = :'l2';
select t.be('lia');
select t.ok(t.mine('two', 'state') = '"done"' and t.mine('two', 'day') = '1', 'it ends by itself');
select t.ok((select count(*) = 1 from public.notifications where kind = 'launch' and body = '"two" has finished. It reached nobody new this time.'), 'and says what came of it');
select public.my_launches(); select t.ok((select count(*) = 1 from public.notifications where kind = 'launch' and body like '%finished%'), 'and says so once');
select t.be('nia'); select t.ok(t.next() = 'one', 'the one that is left is still shown');
select t.be('server'); update public.posts set visibility = 'friends' where caption = 'one'; select t.be('nia'); select t.ok(t.next() = '', 'a video that is no longer public is no longer shown');
select t.be('lia'); select t.ok(t.mine('one', 'state') = '"stopped"' and t.mine('one', 'why') = '"video"', 'and its launch has ended');
select t.launch('three') as l3 \gset
select t.be('rev'); select public.launch_decide(:'l3', false, 'not_original', 'It carries another app''s mark.');
select t.be('lia'); select t.ok(t.mine('three', 'state') = '"refused"' and t.mine('three', 'why') = '"not_original"' and t.mine('three', 'note')::text like '%mark."' and (select count(*) = 0 from public.my_standing()), 'a no comes with its reason, and is no penalty');
select t.launch('three') as l4 \gset
select public.launch_stop(:'l4'); select t.ok(t.mine('three', 'state') = '"refused"', 'one taken back before it started is as if it never was');
select t.launch('four') as l5 \gset
select t.says('select t.launch(''five'')', 'You have promoted five videos this week%', 'a sixth in a week');
select t.be('server'); select t.yes(:'l5'); insert into public.moderation_actions (subject_id, target_kind, target_id, action, rule, until_at) values (t.id('lia'), 'person', t.id('lia'), 'suspend', 'scam', now() + interval '3 days');
select t.be('nia'); select t.ok(t.next() = '', 'nothing of a paused account is promoted');
select t.be('server'); select t.ok((select state = 'stopped' from public.launches where id = :'l5'), 'and its launch has ended too');
delete from public.moderation_actions where subject_id = t.id('lia'); update public.launches set state = 'run' where id = :'l5';
select t.be('pia'); select t.watch('pia', 10); select t.ok(t.next() = 'four', 'a launch that is out is shown again'); select public.launch_did(:'l5'); select public.launch_did(:'l1');
select t.be('server'); select public.purge_account(t.id('pia'));
select t.ok(not exists (select 1 from public.launch_views where viewer_id = t.id('pia')) and not exists (select 1 from public.discover_people where user_id = t.id('pia')), 'an account that goes takes what it saw with it');
select t.be('lia'); select public.delete_post((select id from public.posts where caption = 'four'));
select t.be('server'); select t.ok(not exists (select 1 from public.launches where id = :'l5') and not exists (select 1 from public.launch_views where launch_id = :'l5'), 'deleting the video deletes its launch');
-- Two that have been out as long: the one fewer people saw goes first.
update public.posts set visibility = 'public' where caption = 'one'; delete from public.launches;
insert into public.launches (post_id, owner_id, days, state, starts_at, ends_at, shown) select id, author_id, 3, 'run', now() - interval '5 hours', now() + interval '2 days', case caption when 'five' then 50 else 2 end from public.posts where caption in ('five', 'six');
delete from public.video_views where viewer_id = t.id('nia'); select t.be('nia'); select t.ok(t.next() = 'six', 'whoever was shown least goes first');
select t.be('server'); select t.from(null);
delete from public.posts where caption in ('one', 'two', 'three', 'four', 'five', 'six', 'close', 'mums', 'kids', 'plain'); delete from public.notifications where kind = 'launch'; delete from public.discover_days;
delete from auth.users where email in ('lia', 'max', 'nia', 'oba', 'pia', 'kid', 'mum');
select t.ok(not exists (select 1 from public.launches) and not exists (select 1 from public.discover_people) and not exists (select 1 from public.launch_places), 'launches go with the account');
\echo '— live, the stage'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['sol', 'tia', 'uma', 'vic', 'wes', 'xan', 'yas', 'kid']) u;
insert into public.birth_dates (user_id, born) values (t.id('kid'), current_date - interval '16 years');
-- tia and kid are friends of sol, who hosts. The others only watch.
insert into public.follows (follower_id, follower_handle, followed_id, followed_handle)
  select t.id(a), a, t.id(b), b from (values ('sol', 'tia'), ('tia', 'sol'), ('sol', 'kid'), ('kid', 'sol')) x(a, b);
create function t.seat(p_who text) returns text language sql security definer as $$ select status from public.live_guests where user_id = t.id(p_who) $$;
create function t.here() returns uuid[] language sql security definer as $$ select array_agg(id) from auth.users where email in ('sol', 'tia', 'uma', 'vic', 'wes', 'xan', 'yas', 'kid') $$;
create function t.names(p jsonb) returns text language sql as $$ select coalesce(string_agg(x->>'name', ' ' order by n), '') from jsonb_array_elements(p) with ordinality y(x, n) $$;
grant execute on all functions in schema t to public;
select t.be('sol'); insert into public.live_streams (host_id, room_name) values (t.id('sol'), 'r-sol') returning id as st \gset
select t.ok((select layout = 'spotlight' from public.live_streams where id = :'st'), 'a live starts with the host large');
select rev as rev from t.clock(:'st') \gset
update public.live_streams set layout = 'side' where id = :'st';
select t.ok(public.live_sync(:'st')->'room'->'stream'->>'layout' = 'side' and (t.clock(:'st')).rev > :rev, 'the host picks a layout and everyone is told');
select t.refused(format('update public.live_streams set layout = ''round'' where id = %L', :'st'), 'a layout Orbit doesn''t have');
select t.be('tia'); update public.live_streams set layout = 'full' where id = :'st'; select t.be('sol');
select t.ok((select layout = 'side' from public.live_streams where id = :'st'), 'nobody else can change it');

-- Who can be invited.
select t.ok(t.names(public.live_could_invite(:'st', t.here())) = 'tia', 'a host sees which friends are watching, and nobody who only watches');
select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('uma')), 'You can invite friends%', 'inviting somebody who hasn''t said anything');
select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('kid')), 'They can''t come on stage right now', 'inviting a friend under 18, without saying why');
select t.be('uma'); select public.live_say(:'st', gen_random_uuid(), 'hello'); select t.be('vic'); select public.live_say(:'st', gen_random_uuid(), 'hi'); select t.be('kid'); select public.live_say(:'st', gen_random_uuid(), 'hey');
select t.be('sol'); select t.ok(t.names(public.live_could_invite(:'st', t.here())) = 'tia vic uma', 'people who have commented can be invited too, friends first');
select t.ok(t.names(public.live_could_invite(:'st', array[t.id('uma')])) = 'uma', 'only of the people who are there');
select t.be('tia'); select t.ok(public.live_could_invite(:'st', t.here()) = '[]', 'nobody but the host is told');
select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('uma')), 'Only the host%', 'a viewer inviting people');
select t.refused(format('insert into public.live_guests (stream_id, user_id, user_handle, status) values (%L, t.id(''tia''), ''x'', ''invited'')', :'st'), 'inviting yourself');
select t.refused(format('select public.live_can_stand(s, t.id(''kid'')) from public.live_streams s where id = %L', :'st'), 'asking why somebody can''t be invited');

-- An invitation, a no and a yes.
select t.be('sol'); select t.ok(public.live_invite(:'st', t.id('tia')) = 'invited' and public.live_invite(:'st', t.id('tia')) = 'invited', 'a host invites a friend, and twice is once');
select t.ok(public.live_sync(:'st')->'asking'->0->>'status' = 'invited' and public.live_sync(:'st')->'room'->'guests' = '[]', 'the host sees it waiting, and nobody is on stage yet');
select t.says(format('update public.live_guests set status = ''approved'' where stream_id = %L', :'st'), 'They have to say yes first', 'saying yes for somebody else');
select t.be('uma'); select t.ok(public.live_sync(:'st')::text not like '%invited%', 'the room isn''t told who was invited');
select t.says(format('select public.live_go_on(%L)', :'st'), 'That invitation has ended', 'going on without an invitation');
select t.be('tia'); select t.ok(public.live_sync(:'st')->'me'->>'seat' = 'invited', 'the person is told');
update public.live_guests set status = 'left' where stream_id = :'st' and user_id = t.id('tia');
select t.be('sol'); select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('tia')), 'They said not now%', 'one no is enough');
select t.ok(public.live_could_invite(:'st', array[t.id('tia')])->0->>'no' = 'true', 'and the host can see it');
select t.be('tia'); insert into public.live_guests (stream_id, user_id, user_handle, about) values (:'st', t.id('tia'), 'x', '  my   aunt''s recipe ')
  on conflict (stream_id, user_id) do update set status = 'requested', about = excluded.about;
update public.live_guests set requested_at = now() - interval '1 day' where stream_id = :'st' and user_id = t.id('tia');
select t.ok((select requested_at > now() - interval '1 minute' from public.live_guests where stream_id = :'st' and user_id = t.id('tia')), 'nobody can pretend to have asked earlier');
select t.be('sol'); select t.ok(public.live_sync(:'st')->'asking'->0->>'about' = 'my aunt''s recipe', 'they can still ask, and say what they want to talk about');
select t.ok(public.live_invite(:'st', t.id('tia')) = 'approved', 'inviting somebody who is asking lets them in');
select t.ok(public.live_sync(:'st')->'room'->'guests'->0->>'user_handle' = 'tia' and public.live_sync(:'st')::text not like '%recipe%', 'and what they wrote to the host stays with the host');
select t.be('uma'); select t.ok(not exists (select 1 from public.live_guests where about <> '' or said_no), 'also in the table behind it');
select t.be('sol'); select public.live_invite(:'st', t.id('uma')); select t.be('uma'); select t.ok(public.live_go_on(:'st') = 'approved' and public.live_go_on(:'st') = 'approved', 'a yes puts them on stage');

-- Four places. An invitation holds one.
select t.be('server'); insert into public.live_messages (stream_id, user_id, author_handle, body) select :'st', t.id(u), 'x', 'hi' from unnest(array['wes', 'xan', 'yas']) u;
select t.be('sol'); select public.live_invite(:'st', t.id('vic')); select public.live_invite(:'st', t.id('wes'));
select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('xan')), 'The stage is full', 'a fifth guest');
select t.be('xan'); insert into public.live_guests (stream_id, user_id, user_handle) values (:'st', t.id('xan'), 'x');
select t.be('sol'); select t.says(format('update public.live_guests set status = ''approved'' where stream_id = %L and user_id = %L', :'st', t.id('xan')), 'The stage is full', 'letting a fifth in from an older app');
update public.live_guests set status = 'declined' where stream_id = :'st' and user_id = t.id('wes');
select t.be('wes'); select t.says(format('select public.live_go_on(%L)', :'st'), 'That invitation has ended', 'an invitation the host took back');
select t.be('sol'); update public.live_guests set status = 'approved' where stream_id = :'st' and user_id = t.id('xan'); select t.ok(t.seat('xan') = 'approved', 'taking one back makes room');
select t.ok(public.live_could_invite(:'st', t.here())::text not like '%"no": true%' and t.names(public.live_could_invite(:'st', t.here())) = 'yas wes', 'being taken back isn''t a no');

-- Everything that changes between the invitation and the yes.
select t.be('server'); insert into public.birth_dates (user_id, born) values (t.id('vic'), current_date - interval '15 years');
select t.ok(t.seat('vic') = 'removed', 'saying you are 15 ends the invitation');
select t.be('sol'); update public.live_guests set status = 'removed' where stream_id = :'st' and user_id = t.id('uma'); select public.live_invite(:'st', t.id('uma'));
select public.live_remove(:'st', t.id('uma')); select t.ok(t.seat('uma') = 'removed', 'so does being removed from the live');
select t.be('uma'); select t.says(format('select public.live_go_on(%L)', :'st'), 'That invitation has ended', 'and there is no way round it');
select t.be('sol'); select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('uma')), 'They can''t come on stage right now', 'inviting somebody you removed');
select public.live_word('rotten', true);
select t.be('yas'); select t.says(format('insert into public.live_guests (stream_id, user_id, user_handle, about) values (%L, t.id(''yas''), ''x'', ''R0tten eggs'')', :'st'), 'The host blocks some%', 'a reason with a blocked word');
insert into public.live_guests (stream_id, user_id, user_handle, about) values (:'st', t.id('yas'), 'x', 'fresh eggs');
select t.be('sol'); select public.live_invite(:'st', t.id('wes'));
update public.live_streams set allow_guests = false where id = :'st';
select t.ok(t.seat('wes') = 'declined' and t.seat('yas') = 'declined' and t.seat('tia') = 'approved' and t.seat('xan') = 'approved', 'closing the stage answers everyone waiting, and nobody is thrown off it');
select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('wes')), 'Turn on guests first', 'inviting while guests are off');
update public.live_streams set allow_guests = true where id = :'st'; select t.be('yas');
update public.live_guests set status = 'requested' where stream_id = :'st' and user_id = t.id('yas');
do $$ begin for i in 1..12 loop
  update public.live_guests set status = 'left' where user_id = t.id('yas'); update public.live_guests set status = 'requested' where user_id = t.id('yas');
end loop; raise exception 'FAILED: asking again and again was allowed'; exception when others then if sqlerrm not like 'You are asking too fast%' then raise; end if; end $$;
select t.ok(true, 'asking again and again is slowed down');
select t.be('sol'); update public.live_streams set status = 'ended' where id = :'st';
select t.says(format('select public.live_invite(%L, %L)', :'st', t.id('wes')), 'Only the host%', 'inviting people to a live that ended');
select t.be('server'); delete from public.live_streams where id = :'st'; delete from auth.users where email in ('sol', 'tia', 'uma', 'vic', 'wes', 'xan', 'yas', 'kid');

\echo '— live, quiet feedback'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['hal', 'v1', 'v2', 'v3', 'v4']) u;
create function t.nudges() returns jsonb language sql as $$ select public.live_sync((select id from public.live_streams where room_name = 'r-hal'))->'nudges' $$;
grant execute on all functions in schema t to public;
select t.be('hal'); insert into public.live_streams (host_id, room_name) values (t.id('hal'), 'r-hal') returning id as qf \gset
select t.ok(t.nudges() = '{}', 'nobody asked for anything yet');
select t.be('v1'); select public.live_nudge(:'qf', 'slower');
select t.ok(public.live_sync(:'qf')->'me'->'nudged' = '["slower"]' and not public.live_sync(:'qf') ? 'nudges', 'a phone knows its own, and only the host gets the totals');
select t.refused('select * from public.live_nudges', 'reading who asked');
select t.be('hal'); select t.refused('select * from public.live_nudges', 'reading who asked as the host');
select t.ok(t.nudges() = '{"slower": 0}', 'with one or two the host is told that somebody did, not how few');
select t.ok(public.live_sync(:'qf')::text not like '%' || t.id('v1') || '%', 'and nothing the host gets names them');
select t.be('v2'); select public.live_nudge(:'qf', 'slower'); select public.live_nudge(:'qf', 'loving'); select t.be('v3'); select public.live_nudge(:'qf', 'slower'); select public.live_nudge(:'qf', 'slower');
select t.be('hal'); select t.ok(t.nudges() = '{"slower": 3, "loving": 0}', 'three people are three, and pressing twice is once');
select t.be('v3'); select public.live_nudge(:'qf', 'slower', false); select t.be('hal'); select t.ok(t.nudges() = '{"slower": 0, "loving": 0}', 'taking it back takes it back');
select t.be('v3'); select public.live_nudge(:'qf', 'slower'); select t.be('server'); select t.ok(t.id('hal') = any((t.clock(:'qf')).pull) and not t.id('v1') = any((t.clock(:'qf')).pull), 'only the host''s phone is told to look');
select rev as rev from t.clock(:'qf') \gset
select t.be('v4'); select public.live_nudge(:'qf', 'closer'); select t.ok((t.clock(:'qf')).rev = :rev, 'the room hears nothing of it');
select t.refused(format('select public.live_heard(%L, ''slower'')', :'qf'), 'a viewer answering for the host');
select t.refused(format('select public.live_nudge(%L, ''faster'')', :'qf'), 'a button Orbit doesn''t have');
select t.be('hal'); select t.says(format('select public.live_nudge(%L, ''slower'')', :'qf'), 'This is for people watching', 'a host pressing their own');
select public.live_heard(:'qf', 'slower'); select t.ok(t.nudges() = '{"loving": 0, "closer": 0}', 'heard, and the count starts again');
select t.be('v1'); select t.ok(public.live_sync(:'qf')->'room'->'stream'->>'heard' = 'slower' and not public.live_sync(:'qf')->'me' ? 'nudged', 'whoever asked is told, and can ask again');
select t.be('server'); update public.live_nudges set at = now() - interval '3 minutes' where what = 'closer'; select t.be('hal'); select t.ok(t.nudges() = '{"loving": 0}', 'after two minutes it no longer counts');
select public.live_remove(:'qf', t.id('v2')); select t.ok(t.nudges() = '{}', 'someone removed no longer counts');
select t.be('v2'); select t.says(format('select public.live_nudge(%L, ''slower'')', :'qf'), 'You cannot join%', 'and can''t press either');
select t.be('v1'); select public.live_nudge(:'qf', 'again'); select t.be('hal'); update public.live_streams set status = 'ended' where id = :'qf';
select t.be('server'); select t.ok(not exists (select 1 from public.live_nudges), 'when the live ends, nothing is kept of who pressed what');
select t.be('v1'); select t.says(format('select public.live_nudge(%L, ''again'')', :'qf'), 'This live has ended', 'pressing afterwards');
select t.be('server'); delete from public.live_streams where id = :'qf'; delete from auth.users where email in ('hal', 'v1', 'v2', 'v3', 'v4');

\echo '— live, planned'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['pia', 'w1', 'w2', 'w3', 'w4']) u;
insert into public.phone_devices (token, user_id) select 'phone-of-' || u || '-0123456789', t.id(u) from unnest(array['pia', 'w1', 'w2', 'w3', 'w4']) u;
insert into public.follows (follower_id, follower_handle, followed_id, followed_handle) select t.id(u), u, t.id('pia'), 'pia' from unnest(array['w1', 'w2']) u; delete from public.alerts_due;
create function t.near() returns jsonb language sql as $$ select coalesce((select x from jsonb_array_elements(public.live_dates_near()) x where x->>'host_handle' = 'pia'), 'null') $$;
create function t.told() returns text language sql security definer as $$ select coalesce(string_agg(d.kind || ' ' || u.email, ', ' order by d.kind, u.email), 'nobody') from public.alerts_due d join auth.users u on u.id = d.recipient_id where u.email in ('pia', 'w1', 'w2', 'w3', 'w4') $$;
grant execute on all functions in schema t to public;
select t.be('pia');
select t.says($$select public.live_date_set('  ', 'Music', 'public', now() + interval '1 hour')$$, 'Add a title%', 'a plan without a title');
select t.says($$select public.live_date_set('Songs', 'Music', 'public', now() + interval '1 minute')$$, 'That is too soon%', 'a plan for right now');
select t.says($$select public.live_date_set('Songs', 'Music', 'public', now() + interval '31 days')$$, 'You can plan up to%', 'a plan for next year');
select t.says($$select public.live_date_set('Songs', 'Music', 'secret', now() + interval '1 hour')$$, 'Update Orbit%', 'a kind of audience there isn''t');
select public.live_date_set('Songs by request', 'Music', 'public', now() + interval '2 days');
select t.ok((t.near()->>'mine')::boolean and t.near()->>'asked' = '0', 'a host sees their plan');
select t.refused('select * from public.live_dates', 'reading plans past the rules'); select t.refused('select * from public.live_reminders', 'reading who asked to be told');
select t.near()->>'id' as plan \gset
select t.says(format('select public.live_remind(%L)', :'plan'), 'This is your own live%', 'a host asking for a reminder');
select t.be('w3'); select t.ok(t.near()->>'title' = 'Songs by request' and not (t.near()->>'reminded')::boolean and t.near()->>'asked' is null, 'a stranger sees it, but not how many asked');
select public.live_remind(:'plan'); select public.live_remind(:'plan'); select t.ok((t.near()->>'reminded')::boolean, 'and asks to be told'); select t.be('w1'); select public.live_remind(:'plan');
select t.be('pia'); select t.ok(t.near()->>'asked' = '2', 'the host sees how many, and asking twice is once');
select public.live_date_set('Songs by request, part 2', 'Music', 'public', now() + interval '3 days'); select t.ok(t.near()->>'asked' = '2' and t.near()->>'id' = :'plan', 'moving it keeps whoever asked');
select t.be('server'); select set_config('request.jwt.claim.sub', '', false); set role anon; select t.ok(t.near()->>'title' like 'Songs%', 'it can be seen without an account'); select t.refused(format('select public.live_remind(%L)', :'plan'), 'but not asked for'); reset role;
select t.be('pia'); insert into public.live_streams (host_id, room_name) values (t.id('pia'), 'r-pia-0'); select t.be('server');
select t.ok(t.told() = 'live w1, live w2' and exists (select 1 from public.live_dates where id = :'plan'), 'going live days before tells followers, and the plan stays');
delete from public.live_streams where room_name = 'r-pia-0'; delete from public.alerts_due;
select public.live_sweep(); select t.ok(t.told() = 'nobody', 'nobody is told days before');
update public.live_dates set starts_at = now() + interval '14 minutes' where id = :'plan'; select public.live_sweep(); select public.live_sweep(); select t.ok(t.told() = 'plan pia', 'a quarter of an hour before, the host is told once');
select t.be('pia'); select public.live_date_set('Songs by request', 'Music', 'public', now() + interval '10 minutes'); select t.be('server'); delete from public.alerts_due; select public.live_sweep(); select t.ok(t.told() = 'plan pia', 'and again when it was moved');
delete from public.alerts_due; insert into public.user_privacy_settings (user_id, alert_lives) select t.id(u), false from unnest(array['w2', 'w3']) u on conflict (user_id) do update set alert_lives = false;
select t.be('w4'); select public.live_remind(:'plan'); select t.be('server'); insert into public.blocks (blocker_id, blocked_id) values (t.id('pia'), t.id('w4'));
select t.be('w4'); select t.ok(t.near() = 'null', 'someone who was blocked no longer sees it');
select t.be('pia'); insert into public.live_streams (host_id, room_name) values (t.id('pia'), 'r-pia-1') returning id as pl \gset
select t.be('server'); select t.ok(t.told() = 'live w1, live w3', 'when it starts, whoever asked is told once, also with alerts about lives off, and nobody who can''t watch');
select t.ok(not exists (select 1 from public.live_dates where id = :'plan') and not exists (select 1 from public.live_reminders), 'and the plan is gone, with the list of who asked');
delete from public.live_streams where id = :'pl'; delete from public.alerts_due;
select t.be('pia'); select public.live_date_set('For followers', 'Talk', 'followers', now() + interval '20 minutes'); select t.near()->>'id' as plan \gset
select t.be('w3'); select t.ok(t.near() = 'null', 'a plan for followers isn''t shown to a stranger'); select t.says(format('select public.live_remind(%L)', :'plan'), 'This live is no longer planned', 'or given to one who guesses');
select t.be('w1'); select public.live_remind(:'plan'); select t.be('server'); delete from public.follows where follower_id = t.id('w1') and followed_id = t.id('pia');
select t.be('pia'); insert into public.live_streams (host_id, room_name, visibility, tell_followers) values (t.id('pia'), 'r-pia-2', 'followers', false);
select t.be('server'); select t.ok(t.told() = 'nobody', 'somebody who stopped following isn''t told about a live they can''t watch'); delete from public.live_streams where room_name = 'r-pia-2';
select t.be('pia'); select public.live_date_set('A no-show', 'Talk', 'public', now() + interval '20 minutes'); select public.live_date_drop(); select t.ok(t.near() = 'null', 'a plan can be called off');
select public.live_date_set('A no-show', 'Talk', 'public', now() + interval '20 minutes'); select t.be('server'); update public.live_dates set starts_at = now() - interval '61 minutes'; delete from public.alerts_due; select public.live_sweep();
select t.ok(not exists (select 1 from public.live_dates) and t.told() = 'nobody', 'an hour after a no-show it is gone, and nobody was told anything');
delete from auth.users where email in ('pia', 'w1', 'w2', 'w3', 'w4');

\echo '— live, watching with friends'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['hugo', 'pal1', 'pal2', 'pal3', 'oddly']) u;
-- pal1 is friends with pal2 and pal3, who aren't friends with each other. odd only follows pal1.
insert into public.follows (follower_id, follower_handle, followed_id, followed_handle) select t.id(a), a, t.id(b), b from (values ('pal1', 'pal2'), ('pal2', 'pal1'), ('pal1', 'pal3'), ('pal3', 'pal1'), ('oddly', 'pal1')) x(a, b);
create function t.fr() returns jsonb language sql as $$ select coalesce(public.live_sync((select id from public.live_streams where room_name = 'r-hugo'))->'friends', 'null') $$;
create function t.pals() returns text language sql as $$ select coalesce(string_agg(x->>'handle', ',' order by x->>'handle'), '') from jsonb_array_elements(t.fr()->'here') x $$;
create function t.said_to_pals() returns text language sql as $$ select coalesce(string_agg((x->>'handle') || ':' || (x->>'body'), ' | '), '') from jsonb_array_elements(t.fr()->'notes') x $$;
grant execute on all functions in schema t to public;
select t.be('hugo'); insert into public.live_streams (host_id, room_name) values (t.id('hugo'), 'r-hugo') returning id as fl \gset
select t.be('pal1'); select t.ok(t.fr() = 'null', 'nobody is watching with friends before they open it'); select public.live_watch_together(:'fl'); select t.ok(t.pals() = '' and t.said_to_pals() = '', 'and nobody is shown just because they are in the live');
select t.says(format('select public.live_friend_say(%L, gen_random_uuid(), ''Hi'')', :'fl'), 'None of your friends are here%', 'writing to nobody');
select t.be('pal2'); select public.live_watch_together(:'fl'); select t.ok(t.pals() = 'pal1', 'pal2 sees pal1'); select t.be('pal3'); select public.live_watch_together(:'fl'); select t.ok(t.pals() = 'pal1', 'pal3 sees pal1 and not pal2');
select t.be('oddly'); select public.live_watch_together(:'fl'); select t.ok(t.pals() = '', 'following somebody isn''t being friends'); select t.be('pal1'); select t.ok(t.pals() = 'pal2,pal3', 'pal1 sees both friends');
select t.refused('select * from public.live_together', 'reading who watches with whom'); select t.refused('select * from public.live_friend_notes', 'reading what friends write');
select seq as s0, rev as r0 from t.clock(:'fl') \gset
select public.live_friend_say(:'fl', '11111111-aaaa-4111-8111-111111111111', ' Shall we try this tonight? '); select public.live_friend_say(:'fl', '11111111-aaaa-4111-8111-111111111111', 'Shall we try this tonight?');
select t.ok(t.said_to_pals() = 'pal1:Shall we try this tonight?', 'sending twice is once'); select t.be('server');
select t.ok((t.clock(:'fl')).seq = :s0 and (t.clock(:'fl')).rev = :r0, 'the room hears nothing'); select t.ok(array[t.id('pal2'), t.id('pal3')] <@ (t.clock(:'fl')).pull and not t.id('oddly') = any((t.clock(:'fl')).pull) and not t.id('hugo') = any((t.clock(:'fl')).pull), 'only friends'' phones are told to look');
select t.be('pal2'); select t.ok(t.said_to_pals() like 'pal1:%', 'a friend reads it'); select public.live_friend_say(:'fl', '22222222-aaaa-4222-8222-222222222222', 'Yes, at mine');
select t.be('pal1'); select t.ok(t.said_to_pals() like '% | pal2:Yes, at mine', 'and answers'); select t.be('pal3'); select t.ok(t.said_to_pals() = 'pal1:Shall we try this tonight?', 'pal3 doesn''t see what pal2 wrote, because they aren''t friends'); select t.be('oddly'); select t.ok(t.said_to_pals() = '', 'nor does somebody who only follows');
select t.be('hugo'); select t.ok(t.fr() = 'null' and public.live_sync(:'fl')::text not like '%tonight%', 'the host can''t read any of it'); select t.says(format('select public.live_watch_together(%L)', :'fl'), 'This is for people watching', 'a host joining');
select t.be('pal3'); select t.says(format('select public.live_friend_say(%L, ''22222222-aaaa-4222-8222-222222222222'', ''x'')', :'fl'), 'Couldn''t send that', 'writing under somebody else''s message');
select t.says($$select public.submit_report('message', '22222222-aaaa-4222-8222-222222222222', 'scam')$$, 'That can no longer be reported', 'reporting what one can''t read');
select public.submit_report('message', '11111111-aaaa-4111-8111-111111111111', 'scam'); select t.be('server'); select t.ok(exists (select 1 from public.reports where target_id = '11111111-aaaa-4111-8111-111111111111' and subject_id = t.id('pal1') and snapshot like 'Shall we%'), 'a friend can report it, and the report keeps a copy');
select t.be('pal2'); select public.live_watch_together(:'fl', false); select t.ok(t.fr() = 'null', 'closing it ends it'); select t.be('pal1'); select t.ok(t.pals() = 'pal3', 'and friends no longer see them here');
select t.be('pal2'); select public.live_watch_together(:'fl'); select t.ok(t.said_to_pals() = '', 'coming back shows nothing from before');
select t.be('server'); update public.live_together set seen_at = now() - interval '2 minutes' where user_id = t.id('pal2'); select t.be('pal1'); select t.ok(t.pals() = 'pal3', 'somebody whose phone went quiet isn''t shown');
select t.be('pal2'); select t.ok(t.pals() = 'pal1', 'asking again is being here'); select t.be('pal1'); select t.ok(t.pals() = 'pal2,pal3', 'and shows them again');
select t.be('server'); insert into public.blocks (blocker_id, blocked_id) values (t.id('pal3'), t.id('pal1')); select t.be('pal3'); select t.ok(t.pals() = '' and t.said_to_pals() = '', 'a block takes away the person and their words'); select t.be('pal1'); select t.ok(t.pals() = 'pal2', 'for both');
select t.be('hugo'); select public.live_remove(:'fl', t.id('pal2')); select t.be('server'); select t.ok(not exists (select 1 from public.live_together where user_id = t.id('pal2')) and not exists (select 1 from public.live_friend_notes where user_id = t.id('pal2')), 'being removed from the live takes them out of this too');
select t.be('pal2'); select t.says(format('select public.live_watch_together(%L)', :'fl'), 'You cannot join this live', 'and they can''t open it again');
select t.be('hugo'); update public.live_streams set status = 'ended' where id = :'fl'; select t.be('server'); select t.ok(not exists (select 1 from public.live_together) and not exists (select 1 from public.live_friend_notes), 'when the live ends, nothing is kept');
insert into public.live_friend_notes (id, stream_id, user_id, body) values (gen_random_uuid(), :'fl', t.id('pal1'), 'late'); select public.live_sweep(); select t.ok(not exists (select 1 from public.live_friend_notes), 'not even what was written at that very moment');
select t.be('pal1'); select t.says(format('select public.live_watch_together(%L)', :'fl'), 'This live has ended', 'opening it afterwards');
select t.be('server'); delete from public.live_streams where id = :'fl'; delete from auth.users where email in ('hugo', 'pal1', 'pal2', 'pal3', 'oddly');
\echo '— live, the page behind a shared link'
select t.be('server');
insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['hana.live', 'quiet1', 'teen1', 'shut1']) u;
insert into public.birth_dates (user_id, born) values (t.id('teen1'), current_date - interval '15 years');
create function t.card(p text) returns jsonb language sql as $$ select coalesce(public.live_card(p), 'null') $$; grant execute on all functions in schema t to public;
select set_config('request.jwt.claim.sub', '', false); set role anon;
select t.ok(t.card('hana.live') = 'null' and t.card('quiet1') = 'null' and t.card('nobody.here') = 'null' and t.card(null) = 'null', 'somebody who never hosted looks like nobody at all'); reset role;
insert into public.live_streams (host_id, room_name, title) values (t.id('hana.live'), 'r-hana', 'Songs by request') returning id as hl \gset
set role anon; select t.ok(t.card('HANA.live')->'live'->>'title' = 'Songs by request' and t.card('hana.live')->>'handle' = 'hana.live' and t.card('hana.live')->'next' = 'null', 'a host who is live has a page, however the name is typed');
select t.ok((select count(*) from jsonb_object_keys(t.card('hana.live'))) = 5 and (select count(*) from jsonb_object_keys(t.card('hana.live')->'live')) = 4 and t.card('hana.live')::text not like '%' || t.id('hana.live') || '%', 'with nothing else in it, and no ids'); reset role;
update public.live_streams set visibility = 'followers' where id = :'hl'; set role anon; select t.ok(t.card('hana.live') = 'null', 'a live for followers isn''t on the page'); reset role;
update public.live_streams set visibility = 'adults' where id = :'hl'; set role anon; select t.ok(t.card('hana.live') = 'null', 'nor one for adults'); reset role;
update public.live_streams set visibility = 'public' where id = :'hl'; update public.live_streams set status = 'ended' where id = :'hl';
insert into public.live_dates (host_id, title, visibility, starts_at) values (t.id('hana.live'), 'Part two', 'friends', now() + interval '1 day');
set role anon; select t.ok(t.card('hana.live')->'live' = 'null' and t.card('hana.live')->'next' = 'null', 'after it there is only the host, and a plan for friends stays between friends'); reset role;
update public.live_dates set visibility = 'public' where host_id = t.id('hana.live'); set role anon; select t.ok(t.card('hana.live')->'next'->>'title' = 'Part two', 'an open plan is there'); reset role;
insert into public.live_dates (host_id, title, starts_at) select t.id(u), 'x', now() + interval '1 day' from unnest(array['teen1', 'shut1']) u; insert into public.user_privacy_settings (user_id, private_account) values (t.id('shut1'), true) on conflict (user_id) do update set private_account = true;
set role anon; select t.ok(t.card('teen1') = 'null', 'never a page for somebody under 18'); select t.ok(t.card('shut1') = 'null', 'or for a private account'); reset role;
select t.be('server'); delete from public.live_streams where id = :'hl'; delete from auth.users where email in ('hana.live', 'quiet1', 'teen1', 'shut1');
\echo '— is it somebody else''s'
select t.be('server'); insert into auth.users (email, raw_user_meta_data) select u, jsonb_build_object('username', u) from unnest(array['ola', 'pia']) u;
create function t.mode(p text) returns void language sql security definer as $$ update public.server_settings set value = p where name = 'originals_mode' $$;
create function t.checked(p_who text, p_name text, p_check uuid, p_mine boolean default false, p_vis text default 'public') returns public.posts language sql security definer as $$
  select public.publish_checked(p_check, p_mine, jsonb_build_object('p_author', t.id(p_who), 'p_caption', p_name, 'p_video_url', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id(p_who) || '/' || p_name || '.mp4',
    'p_mime', 'video/mp4', 'p_size', 1000, 'p_width', 720, 'p_height', 1280, 'p_duration_ms', 5000, 'p_watermark_attested', true, 'p_quality_attested', true, 'p_captions', null, 'p_visibility', p_vis)) $$;
create function t.ask(p_who text, p_vis text default 'public', p_n int default 3) returns jsonb language sql security definer as $$ select public.originals_ask(t.id(p_who), (select jsonb_agg('pic' || i) from generate_series(1, p_n) i), p_vis) $$;
create function t.used() returns int language sql security definer as $$ select coalesce(sum(used), 0)::int from public.original_spend $$;
select t.ok(public.originals_mode() = 'off' and t.ask('ola')->>'id' is null and not exists (select 1 from public.original_checks), 'switched off, nothing is kept');
select t.ok((t.checked('ola', 'o0', null)).moderation_status = 'published', 'and posting works as it always did');
select t.mode('watch'); select t.ask('ola') as a \gset
select (:'a'::jsonb)->>'id' as c \gset
select t.ok((:'a'::jsonb)->>'ask' = 'true' and t.used() = 3, 'three pictures come out of this month');
select t.ok(not public.originals_answer(:'c', 'stock', 'pexels.com'), 'while watching, stock is only written down');
select t.ok((t.checked('ola', 'o1', :'c')).moderation_status = 'published', 'the post goes up');
select t.ok((select stills is null and site = 'pexels.com' and post_id is not null from public.original_checks where id = :'c'), 'and the pictures are gone');
select t.mode('block'); select t.ask('ola')->>'id' as c \gset
select t.ok(public.originals_answer(:'c', 'stock', 'pexels.com'), 'when blocking, stock is refused');
select t.says(format('select t.checked(''ola'', ''o2'', %L)', :'c'), 'This is on a stock site%', 'posting it anyway');
select t.ok((t.checked('ola', 'o2', :'c', true)).status = 'processing', 'saying it is mine sends it to a person');
select id as op from public.posts where caption = 'o2' \gset
select t.be('pia'); select t.ok(not public.can_view_post(:'op') and t.count(format('select 1 from public.posts where id = %L', :'op')) = 0, 'nobody else can see it until then');
select t.be('ola'); select t.ok(t.count(format('select 1 from public.posts where id = %L', :'op')) = 1, 'its maker can');
select public.set_post_status(:'op', 'removed'); select t.ok((public.set_post_status(:'op', 'published')).status = 'processing', 'putting it back up still means waiting'); select t.be('pia'); select t.ok(not public.can_view_post(:'op'), 'and can''t put it up by themselves');
select t.be('rev'); select t.ok(exists (select 1 from public.review_queue() where target_id = :'op' and details[1] like '%pexels.com%theirs%'), 'a reviewer sees where it was found');
select public.review_decide('video', :'op', 'dismiss'); select t.be('pia'); select t.ok(public.can_view_post(:'op'), 'when it is theirs it goes up');
select t.be('ola'); select t.ok(exists (select 1 from public.notifications where recipient_id = t.id('ola') and body like '%it is up now%'), 'and they are told');
select t.be('server'); select t.ask('ola')->>'id' as c \gset
select t.ok((select (public.publish_checked(:'c', true, jsonb_build_object('p_author', t.id('pia'), 'p_caption', 'p0', 'p_video_url', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || t.id('pia') || '/p0.mp4', 'p_mime', 'video/mp4', 'p_size', 1, 'p_width', 720, 'p_height', 1280, 'p_duration_ms', 5000, 'p_watermark_attested', true, 'p_quality_attested', true))).id is not null), 'with somebody else''s check it is an ordinary post');
select t.ok((select post_id is null from public.original_checks where id = :'c'), 'and the check is left alone');
-- No answer: the post goes up, and it is asked again.
select t.ok(not public.originals_answer(:'c', null) and (t.checked('ola', 'o3', :'c')).status = 'published', 'when the web is silent, the post goes up');
select t.ok(not exists (select 1 from public.originals_due()), 'it is not asked again at once');
update public.original_checks set next_at = now() where id = :'c'; select t.ok((select count(*) = 1 and max(jsonb_array_length(stills)) = 3 from public.originals_due()), 'ten minutes later it is');
select t.ok(not exists (select 1 from public.originals_due()), 'and handed out only once');
select t.ok(public.originals_answer(:'c', 'stock', 'unsplash.com'), 'found later');
select t.ok((select moderation_status = 'pending' from public.posts where caption = 'o3'), 'it waits for a person');
select id as op from public.posts where caption = 'o3' \gset
select t.be('rev'); select public.review_decide('video', :'op', 'remove', 'not_original'); select t.be('ola'); select id as act from public.my_standing() limit 1 \gset
select public.appeal_decision(:'act', 'I took it'); select t.be('rev'); select public.review_answer_appeal(:'act', true); select t.be('pia'); select t.ok(public.can_view_post(:'op'), 'taken down, appealed and won: it is back');
-- Only its maker can see it.
select t.be('server'); select t.used() as u \gset
select t.ask('ola', 'orbit') as a \gset
select (:'a'::jsonb)->>'id' as c \gset
select t.checked('ola', 'o4', :'c', false, 'orbit') is not null as x \gset
select t.ok((:'a'::jsonb)->>'ask' = 'false' and t.used() = :u and not exists (select 1 from public.originals_due()), 'a video only its maker sees is sent nowhere');
update public.posts set visibility = 'public' where caption = 'o4'; select t.ok(exists (select 1 from public.originals_due()), 'until it is shown to others');
select t.ok(not public.originals_answer(:'c', 'clear'), 'clear');
select t.ok((select status = 'published' from public.posts where caption = 'o4'), 'clear stays up');
update public.server_settings set value = (t.used() + 2)::text where name = 'originals_monthly'; select t.ask('ola') as a \gset
select t.ok((:'a'::jsonb)->>'ask' = 'false' and (select state = 'skipped' and stills is null from public.original_checks where id = ((:'a'::jsonb)->>'id')::uuid), 'past the month''s limit nothing is sent');
select t.ok((t.checked('ola', 'o5', ((:'a'::jsonb)->>'id')::uuid)).status = 'published', 'and posting goes on');
select t.refused('select t.ask(''ola'', ''public'', 11)', 'eleven pictures');
insert into public.original_checks (user_id) select t.id('ola') from generate_series(1, 40); select t.says('select t.ask(''ola'')', 'You have posted a lot%', 'asking all day long');
select t.be('ola'); select t.ok(public.originals_on(), 'the app can see that it is on');
select t.refused('select * from public.original_checks', 'reading the checks'); select t.refused('select public.originals_answer(gen_random_uuid(), ''clear'')', 'answering for the web');
select t.refused('select public.publish_checked(null, true, ''{}'')', 'publishing around the server');
select t.be('server'); select t.mode('off'); update public.server_settings set value = '1000' where name = 'originals_monthly'; delete from auth.users where email in ('ola', 'pia');
select t.ok(not exists (select 1 from public.original_checks), 'and it all goes with the account');

\echo '— moving files and deleting an account'
select t.be('server');
update public.orbit_profiles set pinned = array[(select video_url from public.posts where id = :'pub')] where id = t.id('ama');
update public.posts set status = 'removed' where id = :'pub';
select t.ok((select make_private from public.media_to_move(t.id('ama')) where id = :'pub'), 'taking a video down makes its file due to move');
select public.set_media_url(:'pub', (select media_key from public.posts where id = :'pub'), 'https://x.supabase.co/storage/v1/object/authenticated/private_videos/uploads/a/pub.mp4');
select t.ok((select media_key = 'private_videos/uploads/a/pub.mp4' from public.posts where id = :'pub'), 'the new place is recorded');
select t.ok((select pinned[1] like '%private_videos%' from public.orbit_profiles where id = t.id('ama')), 'a pinned video stays pinned');
select t.be('ama'); insert into public.live_streams (host_id, room_name, viewer_count) values (t.id('ama'), 'r-ama', 1) returning id as ls \gset
insert into public.live_polls (stream_id, host_id, question, options) values (:'ls', t.id('ama'), 'Q', '["a","b"]') returning id as lp \gset
select t.be('ben'); insert into public.live_messages (stream_id, user_id, body) values (:'ls', t.id('ben'), 'hi'); insert into public.live_poll_votes values (:'lp', t.id('ben'), 0);
select t.be('server');
select public.purge_account(t.id('ama')); delete from auth.users where email = 'ama';
select t.ok(not exists (select 1 from public.posts where author_handle = 'ama') and not exists (select 1 from public.follows where 'ama' in (follower_handle, followed_handle))
        and not exists (select 1 from public.conversations where id = :'conv') and not exists (select 1 from public.live_streams where host_handle = 'ama')
        and not exists (select 1 from public.action_pace a where not exists (select 1 from auth.users u where u.id = a.user_id))
        and not exists (select 1 from public.orbit_profiles where username = 'ama'), 'deleting an account leaves nothing behind');
select t.ok((select count(*) = 6 from public.orbit_profiles), 'and touches nobody else');
select t.be('cal'); select public.record_video_view((select video_url from public.posts where author_handle = 'dee' limit 1));
select t.be('server'); delete from auth.users where email = 'cal';
select t.ok(not exists (select 1 from public.orbit_profiles where username = 'cal'), 'someone who has watched videos can still be deleted');
\echo 'ALL TRUST TESTS PASSED'
