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
create function t.settle(p uuid) returns void language sql security definer as $$ update public.live_clock set sent_seq = seq, sent_rev = rev, pull = '{}', kick = '{}', demote = '{}', closing = false, count_due = false, waiting_since = null, awake_until = null, pump = null where stream_id = p $$;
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
select t.be('dee'); update public.live_guests set status = 'approved' where stream_id = :'l3';
select t.be('server'); update public.live_clock set pump = null, awake_until = null where stream_id = :'l3'; select t.ok(public.live_take(:'l3', gen_random_uuid())->'demote' = '[]', 'unless they were let back in');
select t.ok(public.live_counted(:'l3', array[t.id('dee'), t.id('cal'), t.id('zed'), t.id('zed')]) = 1, 'the host and the stage aren''t counted as watching');
select t.be('dee'); select public.block_user('zed', true); select t.ok(t.id('zed') = any((t.clock(:'l3')).kick), 'blocking someone puts them out of your live'); select public.block_user('zed', false);
select t.be('server'); delete from public.live_streams where id in (:'l1', :'l2', :'l3'); select t.ok(not exists (select 1 from public.live_clock where stream_id in (:'l1', :'l2', :'l3')), 'a deleted live leaves nothing ticking');
select t.ok(not has_table_privilege(r, 'public.' || x, 'select'), r || ' can''t read ' || x) from unnest(array['anon', 'authenticated']) r, unnest(array['live_clock', 'server_keys', 'server_settings']) x;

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
