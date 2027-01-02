#!/usr/bin/env bash
# A busy live, all at once: 30 connections asking, voting, answering, removing, commenting, inviting and joining for 20 seconds.
# Run it after changing anything that locks. Actions taking the same locks in a different order only fail here.
# Needs psql, pgbench and PG* variables for a throwaway server.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; db="orbit_storm_$$"; bench="$(command -v pgbench || ls /usr/lib/postgresql/*/bin/pgbench | tail -1)"
export PGOPTIONS='--client-min-messages=warning'
createdb "$db"; trap 'dropdb --if-exists --force "$db"; rm -f "$act"' EXIT; act="$(mktemp)"; chmod 644 "$act"
for f in "$here/stub.sql" "$here/live-stack/net.sql" "$here/../schema.sql"; do psql -d "$db" -Xq1 -v ON_ERROR_STOP=1 -f "$f" >/dev/null; done
psql -d "$db" -XqAt -v ON_ERROR_STOP=1 >/dev/null <<'E'
create or replace function public.assert_pace(p_user uuid, p_kind text) returns void language sql as 'select';
insert into auth.users (email, raw_user_meta_data) select 'u' || n, jsonb_build_object('username', 'user' || n) from generate_series(1, 40) n;
insert into public.live_streams (host_id, host_handle, room_name, asks_open) select id, 'x', 'storm', true from auth.users where email = 'u1';
insert into public.live_words (host_id, word, fold) select id, 'rotten', 'rotten' from auth.users where email = 'u1';
insert into public.follows (follower_id, follower_handle, followed_id, followed_handle) select a.id, a.email, b.id, b.email from auth.users a, auth.users b where a.id <> b.id and a.email <> 'u1' and b.email <> 'u1' and length(a.email) = length(b.email);
create table tally (k int, ok boolean, why text);
-- close is the half of the time in which everyone only does what meets at the same few rows. Spread over everything, a
-- wrong order there showed once in 20,000 actions.
create function public.storm(p int, close boolean default false) returns void language plpgsql security definer as $$
declare s public.live_streams; me uuid := (select id from auth.users where email = 'u' || p); k int := case when close then (array[10, 11, 14, 15, 20, 20, 21, 22, 24, 25, 26])[1 + floor(random() * 11)] else floor(random() * 27) end; q uuid;
begin
  select * into s from public.live_streams limit 1; perform set_config('request.jwt.claim.sub', case when k in (4, 5, 6, 7, 8, 9, 10, 11, 15, 16, 17, 22) then s.host_id::text else me::text end, true);
  select id into q from public.live_asks where state = (array['waiting', 'waiting', 'held', 'on'])[1 + floor(random() * 4)] order by random() limit 1;
  if k < 2 then perform public.live_ask(s.id, gen_random_uuid(), (array['Rice', 'Salt', 'Which pot', 'r0tten'])[1 + floor(random() * 4)] || floor(random() * 30));
  elsif k < 4 then perform public.live_ask_vote(q);
  elsif k = 4 then perform public.live_ask_set(q, 'show');
  elsif k = 5 then perform public.live_ask_set(q, 'done');
  elsif k = 6 then perform public.live_ask_set(q, 'let');
  elsif k = 7 then perform public.live_ask_set(q, 'drop');
  elsif k = 8 then perform public.live_sync(s.id, 0, 0, true, p);
  elsif k = 9 then update public.live_streams set title = 't' || p where id = s.id;
  elsif k = 10 then perform public.live_remove(s.id, me);
  elsif k = 11 then perform public.live_remove(s.id, me, false);
  elsif k = 12 then perform public.live_say(s.id, gen_random_uuid(), (array['x', 'r0tten'])[1 + floor(random() * 2)]);
  elsif k = 13 then perform public.live_take(s.id, s.id, null);
  elsif k = 14 then insert into public.live_guests (stream_id, user_id, user_handle) values (s.id, me, 'x') on conflict (stream_id, user_id) do update set status = 'requested';
  elsif k = 15 then perform public.live_invite(s.id, me);
  elsif k = 16 then update public.live_guests set status = (array['approved', 'declined', 'removed'])[1 + floor(random() * 3)] where stream_id = s.id and user_id = me;
  elsif k = 17 then if random() < 0.2 then update public.live_streams set allow_guests = false where id = s.id; end if; update public.live_streams set allow_guests = true, layout = (array['grid', 'side'])[1 + floor(random() * 2)] where id = s.id;
  elsif k = 18 then perform public.live_go_on(s.id);
  elsif k = 19 then update public.live_guests set status = 'left' where stream_id = s.id and user_id = me;
  elsif k in (20, 21) then perform public.live_nudge(s.id, (array['again', 'slower', 'closer', 'loving'])[1 + floor(random() * 4)], random() < 0.8);
  elsif k = 22 then perform public.live_heard(s.id, (array['again', 'slower'])[1 + floor(random() * 2)]);
  elsif k = 24 then perform public.live_watch_together(s.id, random() < 0.8);
  elsif k in (25, 26) then perform public.live_friend_say(s.id, gen_random_uuid(), 'hi');
  else perform public.live_sync(s.id); end if;
  -- Looked at after every change, because it only has to be wrong for a moment.
  if (select count(*) from public.live_guests where stream_id = s.id and status in ('approved', 'invited')) > 4 then insert into tally values (k, false, '00000 more than four on stage'); end if;
  insert into tally values (k, true);
exception when deadlock_detected then raise; when raise_exception then insert into tally values (k, false, sqlerrm); when others then insert into tally values (k, false, sqlstate || ' ' || sqlerrm); end $$;
E
printf '\\set p random(2, 40)\n\\set c random(0, 1)\nselect public.storm(:p, :c = 1);\n' > "$act"
"$bench" -n -c 30 -j 4 -T "${1:-20}" -f "$act" "$db" 2>/dev/null | grep -E "tps|failed" || true
bad="$(psql -d "$db" -XAtF ': ' <<'E'
select 'deadlocks', deadlocks from pg_stat_database where datname = current_database() and deadlocks > 0;
select 'on screen at once', n from (select count(*) n from public.live_asks where state = 'on') x where n > 1;
select 'votes that don''t add up', n from (select count(*) n from public.live_asks a where votes <> (select count(*) from public.live_ask_votes v where v.ask_id = a.id)) x where n > 0;
select 'the same question twice in line', n from (select count(*) n from (select 1 from public.live_asks where state in ('waiting', 'on') group by stream_id, fold having count(*) > 1) d) x where n > 0;
select 'unexpected: ' || why, count(*) from tally where not ok and why ~ '^[0-9A-Z]{5} ' group by why;
select 'nothing worked', 0 where (select count(*) from tally where ok) < 500;
E
)"
[ -z "$bad" ] || { echo "$bad"; echo "THE STORM BROKE SOMETHING"; exit 1; }
echo "THE STORM CHANGED NOTHING IT SHOULDN'T"
