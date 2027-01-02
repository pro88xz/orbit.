-- Orbit production schema. Safe to run more than once on the live project.
-- Apply this whole file in the Supabase SQL editor (or via the supabase-setup workflow).
-- posts is the videos table: the live app, seed script and feed already use that name.

create extension if not exists pgcrypto;

-- ───────────── Helpers (SECURITY DEFINER, no RLS recursion) ─────────────

create or replace function public.orbit_uid()
returns uuid language sql stable as $$
  select auth.uid();
$$;

create or replace function public.orbit_username_ok(p_username text)
returns boolean language sql immutable as $$
  select p_username is not null
     and char_length(p_username) between 3 and 24
     and p_username ~ '^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$'
     and p_username !~ '\.\.'
     and p_username not in ('orbit', 'admin', 'support', 'you', 'null', 'undefined');
$$;

-- ───────────── Profiles ─────────────
-- The live project already had a differently shaped "profiles" table, so Orbit keeps orbit_profiles.

create table if not exists public.orbit_profiles (
  id uuid primary key references auth.users on delete cascade,
  username text not null
);

alter table public.orbit_profiles add column if not exists display_name text;
alter table public.orbit_profiles add column if not exists bio text;
alter table public.orbit_profiles add column if not exists link text;
alter table public.orbit_profiles add column if not exists avatar_url text;
alter table public.orbit_profiles add column if not exists cover_url text;
alter table public.orbit_profiles add column if not exists pinned text[] not null default '{}';
alter table public.orbit_profiles add column if not exists username_claimed boolean not null default false;
alter table public.orbit_profiles add column if not exists nearby_geohash text;
alter table public.orbit_profiles add column if not exists nearby_region text;
alter table public.orbit_profiles add column if not exists created_at timestamptz not null default now();
alter table public.orbit_profiles add column if not exists updated_at timestamptz not null default now();

-- Case-insensitive uniqueness. Existing duplicates (if any) get a suffix before the index is built.
do $$
declare r record; n int;
begin
  for r in
    select lower(username) as u from public.orbit_profiles group by lower(username) having count(*) > 1
  loop
    n := 0;
    for r in
      select id from public.orbit_profiles where lower(username) = r.u order by created_at, id offset 1
    loop
      n := n + 1;
      update public.orbit_profiles
         set username = left(regexp_replace(lower(username), '[^a-z0-9._]', '', 'g'), 16) || n::text
       where id = r.id;
    end loop;
  end loop;
end $$;

alter table public.orbit_profiles drop constraint if exists orbit_profiles_username_key;
create unique index if not exists orbit_profiles_username_ci on public.orbit_profiles (lower(username));
create index if not exists orbit_profiles_username_idx on public.orbit_profiles (username);

alter table public.orbit_profiles drop constraint if exists profiles_details_ck;
alter table public.orbit_profiles add constraint profiles_details_ck check (
  char_length(username) between 3 and 40
  and (display_name is null or char_length(display_name) <= 30)
  and (bio is null or char_length(bio) <= 150)
  and (link is null or (char_length(link) <= 100 and link ~* '^https?://[^ ]+\.[^ ]+$'))
  and cardinality(pinned) <= 3
  and (avatar_url is null or position('/storage/v1/object/public/profiles/' || id::text || '/' in avatar_url) > 0)
  and (cover_url is null or position('/storage/v1/object/public/profiles/' || id::text || '/' in cover_url) > 0)
  and (nearby_geohash is null or nearby_geohash ~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,8}$')
);

-- ───────────── Privacy ─────────────

create table if not exists public.user_privacy_settings (
  user_id          uuid primary key references public.orbit_profiles(id) on delete cascade,
  private_account  boolean not null default false,
  who_can_message  text not null default 'everyone',
  who_can_comment  text not null default 'everyone',
  hide_liked       boolean not null default false,
  nearby_opt_in    boolean not null default false,
  updated_at       timestamptz not null default now()
);
-- Which alerts reach this person's phones. They only matter once a phone has asked for alerts.
alter table public.user_privacy_settings add column if not exists alert_messages boolean not null default true;
alter table public.user_privacy_settings add column if not exists alert_comments boolean not null default true;
alter table public.user_privacy_settings add column if not exists alert_lives    boolean not null default true;
-- Audience is Everyone / Friends / No one. Older orbit and inner_circle rows migrate to friends.
alter table public.user_privacy_settings drop constraint if exists privacy_message_ck;
alter table public.user_privacy_settings drop constraint if exists privacy_comment_ck;
update public.user_privacy_settings
   set who_can_message = 'friends'
 where who_can_message in ('orbit', 'inner_circle');
update public.user_privacy_settings
   set who_can_comment = 'friends'
 where who_can_comment in ('orbit', 'inner_circle');
alter table public.user_privacy_settings add constraint privacy_message_ck
  check (who_can_message in ('everyone', 'friends', 'none'));
alter table public.user_privacy_settings add constraint privacy_comment_ck
  check (who_can_comment in ('everyone', 'friends', 'none'));

-- ───────────── Trust: blocks, follow requests, reports, decisions ─────────────

-- One list for every device. Neither side can see, follow, message or comment on the other.
create table if not exists public.blocks (
  blocker_id uuid not null references public.orbit_profiles(id) on delete cascade,
  blocked_id uuid not null references public.orbit_profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (blocker_id, blocked_id),
  check (blocker_id <> blocked_id)
);
create index if not exists blocks_blocked_idx on public.blocks (blocked_id);

-- Someone asking to follow a private account. A row here gives no access to anything.
create table if not exists public.follow_requests (
  requester_id uuid not null references public.orbit_profiles(id) on delete cascade,
  target_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  created_at   timestamptz not null default now(),
  primary key (requester_id, target_id),
  check (requester_id <> target_id)
);
create index if not exists follow_requests_target_idx on public.follow_requests (target_id, created_at desc);

-- People who review reports. Added by the owner with the "Orbit reviewers" workflow, never from the app.
create table if not exists public.staff (
  user_id  uuid primary key references public.orbit_profiles(id) on delete cascade,
  added_at timestamptz not null default now()
);

-- Reports keep a copy of the words, so deleting the original doesn't hide what happened.
create table if not exists public.reports (
  id           uuid primary key default gen_random_uuid(),
  reporter_id  uuid references public.orbit_profiles(id) on delete set null,
  subject_id   uuid references public.orbit_profiles(id) on delete cascade,
  target_kind  text not null check (target_kind in ('person', 'video', 'comment', 'message')),
  target_id    uuid not null,
  reason       text not null check (reason in ('sexual', 'minor_safety', 'harassment', 'violence', 'self_harm', 'scam', 'not_original', 'unlabelled_ai', 'other')),
  details      text not null default '' check (char_length(details) <= 500),
  snapshot     text not null default '',
  status       text not null default 'open' check (status in ('open', 'actioned', 'dismissed')),
  created_at   timestamptz not null default now(),
  decided_at   timestamptz
);
alter table public.reports drop constraint if exists reports_target_kind_check;
alter table public.reports add constraint reports_target_kind_check check (target_kind in ('person', 'video', 'comment', 'message', 'live', 'live_comment', 'live_ask'));
create index if not exists reports_open_idx on public.reports (created_at) where status = 'open';
create index if not exists reports_target_idx on public.reports (target_kind, target_id);
create unique index if not exists reports_once_idx on public.reports (reporter_id, target_kind, target_id) where status = 'open';

-- Every decision: what it was about, which rule, who made it, and the appeal.
create table if not exists public.moderation_actions (
  id             uuid primary key default gen_random_uuid(),
  subject_id     uuid references public.orbit_profiles(id) on delete cascade,
  target_kind    text not null,
  target_id      uuid not null,
  action         text not null check (action in ('remove', 'warn', 'suspend')),
  rule           text not null,
  note           text not null default '' check (char_length(note) <= 500),
  snapshot       text not null default '',
  until_at       timestamptz,
  staff_id       uuid references public.orbit_profiles(id) on delete set null,
  created_at     timestamptz not null default now(),
  appeal         text check (appeal is null or char_length(appeal) between 1 and 1000),
  appealed_at    timestamptz,
  appeal_status  text check (appeal_status in ('open', 'upheld', 'overturned')),
  appeal_note    text not null default '',
  appeal_by      uuid references public.orbit_profiles(id) on delete set null,
  appeal_done_at timestamptz
);
-- 'age' is a corrected date of birth waiting for a reviewer. It is not a penalty and never shown as one.
alter table public.moderation_actions drop constraint if exists moderation_actions_action_check;
alter table public.moderation_actions add constraint moderation_actions_action_check check (action in ('remove', 'warn', 'suspend', 'age'));
create index if not exists moderation_subject_idx on public.moderation_actions (subject_id, created_at desc);
create index if not exists moderation_appeals_idx on public.moderation_actions (appealed_at) where appeal_status = 'open';

create or replace function public.blocked_between(p_a uuid, p_b uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select p_a is not null and p_b is not null and exists (
    select 1 from public.blocks
     where (blocker_id = p_a and blocked_id = p_b) or (blocker_id = p_b and blocked_id = p_a)
  );
$$;

-- Asked by the row rules below, so it only ever answers about the person asking.
create or replace function public.blocked_with_me(p_user uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select public.blocked_between(auth.uid(), p_user);
$$;

create or replace function public.is_staff()
returns boolean language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.staff where user_id = auth.uid());
$$;

create or replace function public.suspended_until(p_user uuid)
returns timestamptz language sql stable security definer set search_path = public as $$
  select max(until_at) from public.moderation_actions
   where subject_id = p_user and action = 'suspend' and until_at > now()
     and appeal_status is distinct from 'overturned';
$$;

create or replace function public.assert_not_suspended(p_user uuid)
returns void language plpgsql stable security definer set search_path = public as $$
declare t timestamptz := public.suspended_until(p_user);
begin
  if public.age_group(p_user) = 'child' then raise exception 'Orbit accounts are for people aged 13 and over. Open Orbit to see what you can do.'; end if;
  if t is not null then
    raise exception 'Your account is paused until %. See Account standing in Settings.', to_char(t at time zone 'UTC', 'DD Mon YYYY');
  end if;
end $$;

-- Speed limits. One row per person and kind of action, so nothing piles up, and deleting what was posted doesn't
-- give the turn back. The limits sit well above what a busy person does. They are here to stop scripts.
create table if not exists public.action_pace (
  user_id     uuid not null references public.orbit_profiles(id) on delete cascade,
  kind        text not null,
  burst_from  timestamptz not null default now(),
  burst_count int not null default 1,
  day_from    timestamptz not null default now(),
  day_count   int not null default 1,
  primary key (user_id, kind)
);

-- Counts one action, or refuses it and says when to try again. Called last, once everything else allows the action.
-- A refusal undoes its own count, so trying again too early never makes the wait longer. The row is locked while it
-- is counted, so sending many at the same moment doesn't get around it.
create or replace function public.assert_pace(p_user uuid, p_kind text)
returns void language plpgsql security definer set search_path = public as $$
declare lim record; r public.action_pace; back timestamptz; said text; secs int; mins int;
begin
  select * into lim from (values
    -- kind       at once  within                 a day
    ('comment',   20,      interval '5 minutes',  300,  'You are commenting too fast.',         'You have posted a lot of comments today.'),
    ('message',   30,      interval '1 minute',   1000, 'You are sending messages too fast.',   'You have sent a lot of messages today.'),
    ('live_say',  15,      interval '15 seconds', 3000, 'You are commenting too fast.',         'You have sent a lot of live comments today.'),
    ('live_ask',  5,       interval '1 minute',   100,  'You are asking too fast.',             'You have asked a lot of questions today.'),
    ('live_seat', 5,       interval '5 minutes',  60,   'You are asking too fast.',             'You have asked to join a lot of stages today.'),
    ('live_invite', 10,    interval '1 minute',   200,  'You are inviting too fast.',           'You have invited a lot of people today.'),
    ('live_nudge', 20,     interval '1 minute',   1000, 'That is a lot at once.',               'You have sent the host a lot today.'),
    ('live_friend', 30,    interval '1 minute',   1000, 'You are writing too fast.',            'You have written a lot today.'),
    ('live_date', 10,      interval '10 minutes', 40,   'You are changing your plan too fast.', 'You have changed your plan a lot today.'),
    ('live_remind', 30,    interval '1 minute',   300,  'You are asking too fast.',             'You have asked for a lot of reminders today.'),
    ('new_chat',  20,      interval '1 hour',     50,   'You are starting new chats too fast.', 'You have started a lot of new chats today.'),
    ('follow',    30,      interval '10 minutes', 200,  'You are following people too fast.',   'You have followed a lot of people today.'),
    ('like',      120,     interval '5 minutes',  2000, 'You are liking too fast.',             'You have liked a lot today.'),
    ('save',      60,      interval '5 minutes',  1000, 'You are saving videos too fast.',      'You have saved a lot of videos today.')
  ) v(kind, burst, every, day, too_fast, too_many) where v.kind = p_kind;
  if not found then raise exception 'There is no limit called %', p_kind; end if;
  insert into public.action_pace as a (user_id, kind) values (p_user, p_kind)
  on conflict (user_id, kind) do update set
    burst_count = case when a.burst_from <= now() - lim.every then 1 else a.burst_count + 1 end,
    burst_from  = case when a.burst_from <= now() - lim.every then now() else a.burst_from end,
    day_count   = case when a.day_from <= now() - interval '1 day' then 1 else a.day_count + 1 end,
    day_from    = case when a.day_from <= now() - interval '1 day' then now() else a.day_from end
  returning * into r;
  if r.day_count > lim.day then back := r.day_from + interval '1 day'; said := lim.too_many;
  elsif r.burst_count > lim.burst then back := r.burst_from + lim.every; said := lim.too_fast;
  else return;
  end if;
  -- Rounded up, so it always works when it says it will.
  secs := greatest(1, ceil(extract(epoch from back - now()) / 5))::int * 5;
  mins := ceil(secs / 60.0)::int;
  raise exception '% Try again in %.', said,
    case when secs < 60 then secs || ' seconds' when mins = 1 then 'a minute' when mins < 60 then mins || ' minutes' when mins = 60 then 'an hour'
         else ceil(mins / 60.0) || ' hours' end;
end $$;

-- ───────────── Ages ─────────────

-- Private: only its owner can ask for it back. Everyone else only meets what follows from it, in words that fit other
-- reasons too, so nobody can find out who is young by trying.
create table if not exists public.birth_dates (
  user_id   uuid primary key references public.orbit_profiles(id) on delete cascade,
  born      date not null,
  told_at   timestamptz not null default now(),
  rules     int not null default 1,   -- which version of the terms and community rules they agreed to
  agreed_at timestamptz not null default now(),
  wanted    date,                     -- a correction waiting for a reviewer
  asked_at  timestamptz
);
alter table public.birth_dates enable row level security;
revoke all on public.birth_dates from anon, authenticated, public;

-- Accounts from before the question, and old versions of the app that never ask it, go on as they were until this day.
-- After it, someone who has not answered is treated as under 18 until they do.
create or replace function public.ages_needed_from() returns date language sql immutable as $$ select date '2027-01-18' $$;

-- 'child' is under 13, 'teen' is 13 to 17, 'adult' is 18 and over. Null is not answered yet.
-- Counted from the date every time, so birthdays need nobody's help.
create or replace function public.age_group_on(p_born date, p_day date)
returns text language sql immutable as $$
  select case when p_born is null then null
              when extract(year from age(p_day, p_born)) < 13 then 'child'
              when extract(year from age(p_day, p_born)) < 18 then 'teen' else 'adult' end;
$$;
create or replace function public.age_group(p_user uuid)
returns text language sql stable security definer set search_path = public as $$
  select public.age_group_on((select born from public.birth_dates where user_id = p_user), current_date);
$$;
create or replace function public.limited_by_age(p_user uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select p_user is not null and coalesce(public.age_group(p_user) <> 'adult', current_date >= public.ages_needed_from());
$$;

-- An account that says it is under 13 is closed: nobody else sees it. Reviewers can, to decide about a correction.
create or replace function public.closed_by_age(p_user uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select coalesce(public.age_group(p_user) = 'child', false) and auth.uid() is distinct from p_user and not public.is_staff();
$$;

-- What a younger person's account must not keep, whatever it was set to before.
create or replace function public.keep_to_age()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if public.age_group(new.user_id) = 'adult' then return new; end if;
  update public.user_privacy_settings set nearby_opt_in = false, who_can_message = case when who_can_message = 'everyone' then 'friends' else who_can_message end, updated_at = now()
   where user_id = new.user_id;
  update public.orbit_profiles set nearby_geohash = null, nearby_region = null where id = new.user_id;
  delete from public.post_places where post_id in (select id from public.posts where author_id = new.user_id);
  if to_regclass('public.live_streams') is not null then
    update public.live_streams set status = 'ended', ended_at = now(), end_reason = 'host' where host_id = new.user_id and status = 'live';
    update public.live_guests set status = 'removed' where user_id = new.user_id and status in ('requested', 'invited', 'approved');
  end if;
  return new;
end $$;
drop trigger if exists birth_dates_apply on public.birth_dates;
create trigger birth_dates_apply after insert or update of born on public.birth_dates for each row execute function public.keep_to_age();

-- The same two settings stay where they belong when the settings are changed later.
create or replace function public.keep_settings_to_age()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if public.age_group(new.user_id) in ('teen', 'child') then
    new.nearby_opt_in := false;
    if new.who_can_message = 'everyone' then new.who_can_message := 'friends'; end if;
  end if;
  return new;
end $$;
drop trigger if exists privacy_keeps_to_age on public.user_privacy_settings;
create trigger privacy_keeps_to_age before insert or update on public.user_privacy_settings for each row execute function public.keep_settings_to_age();

create or replace function public.check_birth_date(p_born date)
returns void language plpgsql stable set search_path = public as $$
begin
  if p_born is null or p_born > current_date or p_born < current_date - interval '120 years' then
    raise exception 'That date doesn''t look right. Check the day, month and year.';
  end if;
end $$;

-- Said once. Telling the same date again is fine, because a phone that lost the answer asks again.
create or replace function public.set_birth_date(p_born date, p_rules int default 1)
returns text language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); had date;
begin
  if me is null then raise exception 'Sign in first'; end if;
  perform public.check_birth_date(p_born);
  insert into public.birth_dates (user_id, born, rules) values (me, p_born, greatest(coalesce(p_rules, 1), 1)) on conflict (user_id) do nothing;
  select born into had from public.birth_dates where user_id = me;
  if had <> p_born then raise exception 'Your date of birth is already saved. You can ask to correct it in Settings, under Account.'; end if;
  return public.age_group(me);
end $$;

create or replace function public.closes_at(b public.birth_dates)
returns timestamptz language sql stable set search_path = public as $$
  select case when public.age_group_on(b.born, current_date) = 'child' and b.wanted is null then b.told_at + interval '14 days' end;
$$;

-- No row means the question is still open.
create or replace function public.my_age()
returns table (born date, age_group text, wanted date, closes_at timestamptz, ask_again_at timestamptz)
language sql stable security definer set search_path = public as $$
  select b.born, public.age_group_on(b.born, current_date), b.wanted, public.closes_at(b), b.asked_at + interval '7 days'
    from public.birth_dates b where b.user_id = auth.uid();
$$;

-- A correction that can only make things stricter counts at once. One that lifts a limit, now or sooner, needs a person.
create or replace function public.fix_birth_date(p_born date, p_why text default '')
returns text language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); b public.birth_dates; was int; says int;
begin
  if me is null then raise exception 'Sign in first'; end if;
  perform public.check_birth_date(p_born);
  select * into b from public.birth_dates where user_id = me for update;
  if not found then raise exception 'Tell Orbit your date of birth first'; end if;
  if b.wanted is not null then raise exception 'A person is already looking at this'; end if;
  if p_born = b.born then raise exception 'That is the date Orbit already has'; end if;
  if p_born > b.born or public.age_group_on(b.born, current_date) = 'adult' then
    -- Saying it again doesn't buy an account that is closing more time.
    update public.birth_dates set born = p_born, told_at = case when public.age_group_on(b.born, current_date) = 'child' then b.told_at else now() end where user_id = me;
    return public.age_group(me);
  end if;
  if b.asked_at > now() - interval '7 days' then
    raise exception 'A person looked at this in the last week. You can ask again on %.', to_char(b.asked_at + interval '7 days', 'FMDD FMMonth');
  end if;
  if char_length(trim(coalesce(p_why, ''))) < 10 then raise exception 'Say in a few words what went wrong'; end if;
  update public.birth_dates set wanted = p_born, asked_at = now() where user_id = me;
  was := extract(year from age(current_date, b.born)); says := extract(year from age(current_date, p_born));
  -- The reviewer gets ages, not the dates.
  insert into public.moderation_actions (subject_id, target_kind, target_id, action, rule, snapshot, appeal, appealed_at, appeal_status)
  values (me, 'age', me, 'age', 'other', format('First said %s years old. Now says %s.', was, says), left(trim(p_why), 1000), now(), 'open');
  return 'asked';
end $$;

-- A reviewer's answer to a correction. Someone turned down gets at least three more days before their account goes.
create or replace function public.settle_birth_date(p_user uuid, p_accept boolean)
returns void language sql security definer set search_path = public as $$
  update public.birth_dates
     set born = case when p_accept then coalesce(wanted, born) else born end, wanted = null,
         told_at = case when p_accept then now() else greatest(told_at, now() - interval '11 days') end
   where user_id = p_user;
$$;

-- Accounts whose time is up. The close-accounts function deletes them, files first.
create or replace function public.accounts_to_close(p_limit int default 20)
returns table (id uuid) language sql stable security definer set search_path = public as $$
  select b.user_id from public.birth_dates b where public.closes_at(b) < now() order by b.told_at limit greatest(1, least(coalesce(p_limit, 20), 50));
$$;
create or replace function public.nudge_closing()
returns void language plpgsql security definer set search_path = public as $$
begin
  if exists (select 1 from public.accounts_to_close()) and to_regnamespace('net') is not null then
    execute $q$ select net.http_post(url := 'https://yfdofrwksaimftitgzkb.supabase.co/functions/v1/close-accounts', body := '{}'::jsonb) $q$;
  end if;
end $$;

-- A name people can say out loud: "sunnyotter", then "sunnyotter42" once the plain ones are going.
-- Same words as OrbitNames.kt in the app.
create or replace function public.generate_unique_username()
returns text language plpgsql volatile security definer set search_path = public as $$
declare
  first_words constant text[] := array[
    'amber', 'aqua', 'bold', 'breezy', 'bright', 'calm', 'cobalt', 'coral', 'cosmic', 'crisp', 'dusky',
    'early', 'easy', 'ember', 'gentle', 'golden', 'happy', 'hazel', 'indigo', 'ivory', 'jolly', 'kind',
    'lemon', 'lucky', 'lunar', 'mellow', 'merry', 'mint', 'misty', 'neon', 'noble', 'ocean', 'olive',
    'opal', 'polar', 'quick', 'quiet', 'rapid', 'royal', 'ruby', 'sandy', 'silver', 'solar', 'sunny',
    'swift', 'velvet', 'vivid', 'warm', 'wild', 'windy'
  ];
  last_words constant text[] := array[
    'badger', 'bay', 'breeze', 'brook', 'canyon', 'cedar', 'cloud', 'comet', 'cove', 'crane', 'delta',
    'dune', 'echo', 'falcon', 'fern', 'finch', 'forest', 'fox', 'gale', 'harbor', 'hawk', 'heron',
    'island', 'koala', 'lagoon', 'lark', 'lotus', 'lynx', 'maple', 'meadow', 'meteor', 'moon', 'nova',
    'otter', 'panda', 'pebble', 'pine', 'planet', 'puffin', 'raven', 'reef', 'river', 'robin', 'sky',
    'sparrow', 'star', 'stone', 'summit', 'tiger', 'wave', 'willow', 'wren'
  ];
  candidate text; n int := 0;
begin
  loop
    n := n + 1;
    candidate := first_words[1 + floor(random() * array_length(first_words, 1))::int]
              || last_words[1 + floor(random() * array_length(last_words, 1))::int];
    if n > 24 then candidate := candidate || (1000 + floor(random() * 9000)::int)::text;
    elsif n > 6 then candidate := candidate || (10 + floor(random() * 90)::int)::text;
    end if;
    exit when n > 60 or not exists (select 1 from public.orbit_profiles where lower(username) = candidate);
  end loop;
  return candidate;
end $$;

create or replace function public.privacy_of(p_user uuid)
returns public.user_privacy_settings language plpgsql stable security definer set search_path = public as $$
declare r public.user_privacy_settings;
begin
  select * into r from public.user_privacy_settings where user_id = p_user;
  if not found then
    r.user_id := p_user;
    r.private_account := false;
    r.who_can_message := 'everyone';
    r.who_can_comment := 'everyone';
    r.hide_liked := false;
    r.nearby_opt_in := false;
    r.alert_messages := true;
    r.alert_comments := true;
    r.alert_lives := true;
    r.updated_at := now();
  end if;
  return r;
end $$;

create or replace function public.ensure_privacy_row()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  insert into public.user_privacy_settings (user_id) values (new.id) on conflict do nothing;
  return new;
end $$;

-- ───────────── Videos (posts) ─────────────

create table if not exists public.posts (
  id            uuid primary key default gen_random_uuid(),
  author_handle text not null,
  caption       text not null default '',
  video_url     text not null unique,
  like_count    int  not null default 0,
  comment_count int  not null default 0,
  created_at    timestamptz not null default now()
);

alter table public.posts add column if not exists author_id uuid references public.orbit_profiles(id) on delete set null;
alter table public.posts add column if not exists view_count int not null default 0;
alter table public.posts add column if not exists save_count int not null default 0;
-- People, not times. See record_share.
alter table public.posts add column if not exists share_count int not null default 0;
alter table public.posts add column if not exists duration_ms int;
alter table public.posts add column if not exists width int;
alter table public.posts add column if not exists height int;
-- The moment of the video people see before it plays. Null means its opening, as every video had before.
alter table public.posts add column if not exists cover_ms int;
alter table public.posts drop constraint if exists posts_cover_ck;
alter table public.posts add constraint posts_cover_ck check (cover_ms between 0 and 600000);
-- What is said in the video, with its times, for people to read or switch off: [{"s": from ms, "e": to ms, "t": "words"}, ...].
-- Only publish_video and set_captions write it, and both go through clean_captions.
alter table public.posts add column if not exists captions jsonb;
-- What the video is about, chosen by its maker, and whether they marked it as made with AI. Null means nobody said.
alter table public.posts add column if not exists topic text;
alter table public.posts add column if not exists ai_made boolean not null default false;
-- The topic as Orbit knows it, or null. The app keeps the same list, in Discover.kt. Only add to it: videos and
-- people's choices use these names.
create or replace function public.known_topic(p_topic text)
returns text language sql immutable set search_path = public as $$
  select t from unnest(array['music', 'football', 'cooking', 'comedy', 'tech', 'nature', 'fashion', 'faith', 'learning', 'news',
    'sports', 'dance', 'fitness', 'gaming', 'beauty', 'film', 'art', 'travel', 'animals', 'family', 'health', 'business', 'cars', 'science', 'diy',
    'daily', 'motivation', 'culture']) t
   where t = lower(trim(p_topic));
$$;
-- The topic somebody's own hashtags point to, or null. The first one that says something wins, and a broad one, such as
-- sports, only when nothing closer is there. The app shows the same guess while posting, from the same words in Discover.kt.
create or replace function public.topic_from_tags(p_caption text)
returns text language sql immutable set search_path = public as $$
  select w.topic from regexp_matches(lower(coalesce(p_caption, '')), '#([[:alnum:]_]+)', 'g') with ordinality m(tag, n)
    join (values
      ('music', 'music,musica,song,songs,singer,singing,rap,hiphop,afrobeats,afrobeat,amapiano,gospelmusic,guitar,piano,drums,dj,cover,newmusic'),
      ('football', 'football,soccer,futbol,footballer,goal,worldcup,afcon,premierleague,championsleague,freestylefootball,futsal'),
      ('cooking', 'cooking,food,foodie,recipe,recipes,cook,chef,baking,kitchen,jollof,streetfood,foodtok'),
      ('comedy', 'comedy,funny,joke,jokes,skit,skits,prank,standup,laugh,memes,meme'),
      ('tech', 'tech,technology,coding,programming,developer,software,gadgets,android,ai,computer,phones'),
      ('nature', 'nature,ocean,beach,mountains,sunset,sunrise,rain,forest,garden,gardening,farming'),
      ('fashion', 'fashion,style,outfit,ootd,ankara,streetwear,model,sneakers,tailor,tailoring'),
      ('faith', 'faith,god,jesus,church,christian,gospel,bible,islam,muslim,quran,ramadan,prayer,worship'),
      ('learning', 'learning,learn,education,study,studytips,school,student,teacher,tutorial,howto,math,maths,physics,english,language'),
      ('news', 'news,breaking,breakingnews,politics,currentaffairs'),
      ('sports', 'sports,sport,basketball,boxing,athletics,running,tennis,cricket,rugby,volleyball,wrestling,swimming'),
      ('dance', 'dance,dancer,dancing,choreography,breakdance,dancechallenge,ballet'),
      ('fitness', 'fitness,gym,workout,training,calisthenics,bodybuilding,yoga,abs'),
      ('gaming', 'gaming,gamer,games,game,gameplay,fifa,pubg,freefire,cod,codm,fortnite,minecraft,roblox,esports'),
      ('beauty', 'beauty,makeup,skincare,hair,hairstyle,braids,nails,barber,wig'),
      ('film', 'film,movie,movies,cinema,series,anime,nollywood,acting,actor,tv'),
      ('art', 'art,artist,drawing,painting,sketch,design,photography,digitalart,animation,sculpture'),
      ('travel', 'travel,traveling,travelling,trip,tourism,explore,adventure,vacation,holiday'),
      ('animals', 'animals,animal,pets,pet,dog,dogs,puppy,cat,cats,kitten,wildlife,birds'),
      ('family', 'family,mom,mum,dad,baby,kids,parenting,marriage,wedding,couple,love,relationship,relationships'),
      ('health', 'health,wellness,mentalhealth,nutrition,doctor,nurse,healthy'),
      ('business', 'business,entrepreneur,smallbusiness,money,finance,hustle,marketing,sidehustle,investing,market'),
      ('cars', 'cars,car,bike,bikes,motorcycle,motorbike,okada,driving,racing,mechanic'),
      ('science', 'science,stem,space,astronomy,chemistry,biology,engineering,experiment'),
      ('diy', 'diy,craft,crafts,handmade,woodwork,repair,lifehack,lifehacks,build'),
      ('daily', 'dailylife,vlog,dayinmylife,lifestyle,minivlog,routine,life'),
      ('motivation', 'motivation,inspiration,mindset,success,selfimprovement,discipline,quotes,girlpower'),
      ('culture', 'culture,tradition,traditional,heritage,history,africa,african,sierraleone,salone,festival,masquerade')
    ) w(topic, tags) on m.tag[1] = any (string_to_array(w.tags, ','))
   order by m.tag[1] in ('sports', 'sport', 'stem', 'life', 'love', 'africa', 'african', 'cover', 'explore'), m.n
   limit 1;
$$;
-- Who said it: 'maker', also when they said it has none, or 'tags'. Null means nobody has.
alter table public.posts add column if not exists topic_from text;
alter table public.posts drop constraint if exists posts_topic_from_ck;
alter table public.posts add constraint posts_topic_from_ck check (topic_from in ('maker', 'tags'));
update public.posts set topic_from = 'maker' where topic is not null and topic_from is null;
-- Videos from before there were topics. Runs again when the words above grow, and never touches what a maker chose.
update public.posts p set topic = public.topic_from_tags(p.caption), topic_from = 'tags'
 where p.topic_from is distinct from 'maker' and public.topic_from_tags(p.caption) is not null and p.topic is distinct from public.topic_from_tags(p.caption);
alter table public.posts add column if not exists mime_type text;
alter table public.posts add column if not exists size_bytes bigint;
alter table public.posts add column if not exists geohash text;
alter table public.posts add column if not exists region text;
alter table public.posts add column if not exists moderation_status text not null default 'published';
alter table public.posts add column if not exists watermark_attested boolean not null default false;
alter table public.posts add column if not exists quality_attested boolean not null default false;
alter table public.posts add column if not exists published_via text not null default 'legacy';
-- Lifecycle for Your Orbit vs public feeds. One row per video; Discover/Nearby only show published.
alter table public.posts add column if not exists status text not null default 'published';
-- public: anyone; friends: mutual friends; orbit: only the author.
alter table public.posts add column if not exists visibility text not null default 'public';
alter table public.posts drop constraint if exists posts_visibility_ck;
alter table public.posts add constraint posts_visibility_ck
  check (visibility in ('public', 'friends', 'orbit'));

alter table public.posts drop constraint if exists posts_caption_len;
alter table public.posts add constraint posts_caption_len check (char_length(caption) <= 2200);
alter table public.posts drop constraint if exists posts_handle_len;
alter table public.posts add constraint posts_handle_len check (char_length(author_handle) between 1 and 40);
alter table public.posts drop constraint if exists posts_counts_ck;
alter table public.posts add constraint posts_counts_ck check (
  like_count >= 0 and comment_count >= 0 and view_count >= 0 and save_count >= 0 and share_count >= 0
);
alter table public.posts drop constraint if exists posts_moderation_ck;
alter table public.posts add constraint posts_moderation_ck
  check (moderation_status in ('pending', 'published', 'rejected'));
alter table public.posts drop constraint if exists posts_status_ck;
alter table public.posts add constraint posts_status_ck
  check (status in ('draft', 'processing', 'published', 'removed'));
alter table public.posts drop constraint if exists posts_geohash_ck;
alter table public.posts add constraint posts_geohash_ck
  check (geohash is null or geohash ~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,8}$');

-- Map older moderation values onto the lifecycle without rewriting live rows twice.
update public.posts set status = 'processing'
 where moderation_status = 'pending' and status = 'published';
update public.posts set status = 'removed'
 where moderation_status = 'rejected' and status = 'published';

create index if not exists posts_created_idx on public.posts (created_at desc);
create index if not exists posts_author_id_idx on public.posts (author_id, created_at desc);
create index if not exists posts_author_handle_idx on public.posts (author_handle);
create index if not exists posts_geohash_idx on public.posts (geohash text_pattern_ops);
create index if not exists posts_moderation_idx on public.posts (moderation_status, created_at desc);
create index if not exists posts_status_idx on public.posts (status, created_at desc);
create index if not exists posts_public_feed_idx on public.posts (created_at desc)
  where status = 'published' and moderation_status = 'published';

-- Where the file is kept, worked out from its address: "videos/uploads/…" or "private_videos/uploads/…".
alter table public.posts add column if not exists media_key text
  generated always as (substring(video_url from '/storage/v1/object/(?:public|authenticated)/(.+)$')) stored;
create index if not exists posts_media_key_idx on public.posts (media_key);

-- Where a video was posted from. Kept apart from posts because everyone can read posts. Only Nearby uses it.
create table if not exists public.post_places (
  post_id uuid primary key references public.posts(id) on delete cascade,
  geohash text not null check (geohash ~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,5}$'),
  region  text
);
create index if not exists post_places_geohash_idx on public.post_places (geohash text_pattern_ops);
insert into public.post_places (post_id, geohash, region)
  select id, left(geohash, 5), region from public.posts where geohash is not null
  on conflict (post_id) do nothing;
update public.posts set geohash = null, region = null where geohash is not null or region is not null;

-- Public alias so "videos" is a real readable name for the same rows.
create or replace view public.videos with (security_invoker = true) as
  select * from public.posts;

-- ───────────── Follows, orbit rings, likes, saves ─────────────

create table if not exists public.follows (
  follower_handle text not null check (char_length(follower_handle) between 1 and 40),
  followed_handle text not null check (char_length(followed_handle) between 1 and 40),
  created_at      timestamptz not null default now(),
  primary key (follower_handle, followed_handle),
  check (follower_handle <> followed_handle)
);
alter table public.follows add column if not exists follower_id uuid references public.orbit_profiles(id) on delete cascade;
alter table public.follows add column if not exists followed_id uuid references public.orbit_profiles(id) on delete cascade;
create index if not exists follows_followed_idx on public.follows (followed_handle);
create index if not exists follows_follower_id_idx on public.follows (follower_id);
create index if not exists follows_followed_id_idx on public.follows (followed_id);
create unique index if not exists follows_ids_uidx on public.follows (follower_id, followed_id)
  where follower_id is not null and followed_id is not null;

create table if not exists public.orbit_rings (
  owner_id      uuid not null references public.orbit_profiles(id) on delete cascade,
  member_handle text not null check (char_length(member_handle) between 1 and 40),
  member_id     uuid references public.orbit_profiles(id) on delete set null,
  ring          smallint not null check (ring in (0, 1)),
  created_at    timestamptz not null default now(),
  primary key (owner_id, member_handle)
);
create index if not exists orbit_rings_member_idx on public.orbit_rings (member_id);
create index if not exists orbit_rings_owner_ring_idx on public.orbit_rings (owner_id, ring);

create table if not exists public.post_likes (
  post_id      uuid not null references public.posts(id) on delete cascade,
  liker_handle text not null check (char_length(liker_handle) between 1 and 40),
  created_at   timestamptz not null default now(),
  primary key (post_id, liker_handle)
);
alter table public.post_likes add column if not exists user_id uuid references public.orbit_profiles(id) on delete cascade;
create index if not exists post_likes_liker_idx on public.post_likes (liker_handle);
create index if not exists post_likes_user_idx on public.post_likes (user_id);
create unique index if not exists post_likes_user_uidx on public.post_likes (post_id, user_id) where user_id is not null;

create table if not exists public.post_saves (
  post_id    uuid not null references public.posts(id) on delete cascade,
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (post_id, user_id)
);
create index if not exists post_saves_user_idx on public.post_saves (user_id, created_at desc);

-- Backfill ids from handles where the account exists.
update public.follows f set follower_id = p.id
  from public.orbit_profiles p where f.follower_id is null and lower(p.username) = lower(f.follower_handle);
update public.follows f set followed_id = p.id
  from public.orbit_profiles p where f.followed_id is null and lower(p.username) = lower(f.followed_handle);
update public.post_likes l set user_id = p.id
  from public.orbit_profiles p where l.user_id is null and lower(p.username) = lower(l.liker_handle);
update public.posts po set author_id = p.id
  from public.orbit_profiles p where po.author_id is null and lower(p.username) = lower(po.author_handle);

-- ───────────── Relationship helpers (after tables exist) ─────────────

create or replace function public.handle_of(p_user uuid)
returns text language sql stable security definer set search_path = public as $$
  select username from public.orbit_profiles where id = p_user;
$$;

create or replace function public.id_of_handle(p_handle text)
returns uuid language sql stable security definer set search_path = public as $$
  select id from public.orbit_profiles where lower(username) = lower(p_handle) limit 1;
$$;

create or replace function public.is_following(p_follower uuid, p_followed uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select p_follower is not null and p_followed is not null and exists (
    select 1 from public.follows
     where follower_id = p_follower and followed_id = p_followed
  );
$$;

create or replace function public.orbit_ring_of(p_owner uuid, p_member uuid)
returns smallint language sql stable security definer set search_path = public as $$
  select ring from public.orbit_rings
   where owner_id = p_owner and member_id = p_member
   limit 1;
$$;

create or replace function public.can_view_author(p_author uuid)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare priv public.user_privacy_settings;
begin
  if p_author is null then return true; end if;
  if auth.uid() is not null and auth.uid() = p_author then return true; end if;
  if public.blocked_with_me(p_author) then return false; end if;
  if public.closed_by_age(p_author) then return false; end if;
  priv := public.privacy_of(p_author);
  if not priv.private_account then return true; end if;
  return public.is_following(auth.uid(), p_author);
end $$;

create or replace function public.can_view_post(p_post uuid)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare a uuid; life text; moderated text;
begin
  select author_id, status, moderation_status into a, life, moderated from public.posts where id = p_post;
  if not found then return false; end if;
  if (coalesce(life, 'published') <> 'published' or coalesce(moderated, 'published') <> 'published')
     and (auth.uid() is null or auth.uid() <> a) then
    return false;
  end if;
  if auth.uid() is not null and auth.uid() = a then return true; end if;
  if not public.can_view_author(a) then return false; end if;
  return public.can_view_visibility(p_post);
end $$;

create or replace function public.can_view_visibility(p_post uuid)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare a uuid; vis text;
begin
  select author_id, coalesce(visibility, 'public') into a, vis from public.posts where id = p_post;
  if not found then return false; end if;
  if auth.uid() is not null and auth.uid() = a then return true; end if;
  if vis = 'public' then return true; end if;
  if vis = 'friends' then return public.is_mutual_friend(auth.uid(), a); end if;
  return false;
end $$;

create or replace function public.is_mutual_friend(p_a uuid, p_b uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select p_a is not null and p_b is not null and p_a <> p_b
     and public.is_following(p_a, p_b)
     and public.is_following(p_b, p_a);
$$;

create or replace function public.can_comment_on(p_post uuid)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare a uuid; priv public.user_privacy_settings;
begin
  if auth.uid() is null then return false; end if;
  if not public.can_view_post(p_post) then return false; end if;
  select author_id into a from public.posts where id = p_post;
  if a is null or a = auth.uid() then return true; end if;
  priv := public.privacy_of(a);
  if priv.who_can_comment = 'none' then return false; end if;
  if priv.who_can_comment = 'everyone' then return true; end if;
  -- friends, plus leftover orbit / inner_circle values from older clients
  return public.is_mutual_friend(a, auth.uid());
end $$;

create or replace function public.can_message_user(p_recipient uuid)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare priv public.user_privacy_settings;
begin
  if auth.uid() is null or p_recipient is null or p_recipient = auth.uid() then return false; end if;
  if not public.can_view_author(p_recipient) then return false; end if;
  priv := public.privacy_of(p_recipient);
  if priv.who_can_message = 'none' then return false; end if;
  -- Under 18 it is friends only, both ways. The answer is the same as for anyone who only takes messages from friends.
  if public.limited_by_age(p_recipient) or public.limited_by_age(auth.uid()) then return public.is_mutual_friend(p_recipient, auth.uid()); end if;
  if priv.who_can_message = 'everyone' then return true; end if;
  -- friends, plus leftover orbit / inner_circle values from older clients
  return public.is_mutual_friend(p_recipient, auth.uid());
end $$;

-- True when a file must not sit in the public folder: anything not published to everyone.
create or replace function public.media_is_private(p public.posts)
returns boolean language sql stable security definer set search_path = public as $$
  select coalesce(p.visibility, 'public') <> 'public' or p.status <> 'published' or p.moderation_status <> 'published'
      or coalesce(public.age_group(p.author_id) = 'child', false)
      or coalesce((public.privacy_of(p.author_id)).private_account, false);
$$;

-- Who may open a file in the private folder. Asked by the storage rules for every request.
create or replace function public.can_open_media(p_name text)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare pid uuid;
begin
  if auth.uid() is null then return false; end if;
  if split_part(p_name, '/', 1) = 'uploads' and split_part(p_name, '/', 2) = auth.uid()::text then return true; end if;
  select id into pid from public.posts where media_key = 'private_videos/' || p_name limit 1;
  if pid is null then
    -- Deleted by its maker while a report was open. Only a reviewer still gets to it.
    select id into pid from public.deleted_videos where media_key = 'private_videos/' || p_name limit 1;
    if pid is null then return false; end if;
  elsif public.can_view_post(pid) then return true; end if;
  -- A reviewer may open a video someone has reported, or whose removal is being appealed, and no other.
  return public.is_staff() and (
    exists (select 1 from public.reports where target_kind = 'video' and target_id = pid)
    or exists (select 1 from public.moderation_actions where target_kind = 'video' and target_id = pid)
  );
end $$;

-- ───────────── Comments ─────────────

create table if not exists public.comments (
  id          uuid primary key default gen_random_uuid(),
  post_id     uuid not null references public.posts(id) on delete cascade,
  author_id   uuid not null references public.orbit_profiles(id) on delete cascade,
  parent_id   uuid references public.comments(id) on delete cascade,
  body        text not null,
  moment_ms   int,
  like_count  int not null default 0,
  created_at  timestamptz not null default now()
);
-- Hidden by a reviewer. Kept, so an appeal can bring it back.
alter table public.comments add column if not exists hidden boolean not null default false;
alter table public.comments drop constraint if exists comments_body_ck;
alter table public.comments add constraint comments_body_ck check (char_length(body) between 1 and 300);
alter table public.comments drop constraint if exists comments_moment_ck;
alter table public.comments add constraint comments_moment_ck check (moment_ms is null or moment_ms >= 0);
create index if not exists comments_post_idx on public.comments (post_id, created_at);
create index if not exists comments_parent_idx on public.comments (parent_id, created_at);
create index if not exists comments_author_idx on public.comments (author_id);

create table if not exists public.comment_likes (
  comment_id uuid not null references public.comments(id) on delete cascade,
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (comment_id, user_id)
);

create or replace function public.bump_comment_count()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if tg_op = 'INSERT' then
    update public.posts set comment_count = comment_count + 1 where id = new.post_id;
    return new;
  elsif tg_op = 'DELETE' then
    update public.posts set comment_count = greatest(comment_count - 1, 0) where id = old.post_id;
    return old;
  end if;
  return null;
end $$;
drop trigger if exists comments_count_ai on public.comments;
create trigger comments_count_ai after insert on public.comments for each row execute function public.bump_comment_count();
drop trigger if exists comments_count_ad on public.comments;
create trigger comments_count_ad after delete on public.comments for each row execute function public.bump_comment_count();

-- ───────────── Views ─────────────

create table if not exists public.video_views (
  id          uuid primary key default gen_random_uuid(),
  post_id     uuid not null references public.posts(id) on delete cascade,
  viewer_id   uuid references public.orbit_profiles(id) on delete set null,
  session_key text,
  viewed_at   timestamptz not null default now(),
  check (viewer_id is not null or (session_key is not null and char_length(session_key) between 8 and 80))
);
-- A view must belong to an account or a session. Blanking the account broke that rule, so nobody who had watched
-- a video could be deleted. Their views go with them instead.
alter table public.video_views drop constraint if exists video_views_viewer_id_fkey;
alter table public.video_views add constraint video_views_viewer_id_fkey
  foreign key (viewer_id) references public.orbit_profiles(id) on delete cascade;
create index if not exists video_views_user_idx on public.video_views (post_id, viewer_id, viewed_at desc);
create index if not exists video_views_session_idx on public.video_views (post_id, session_key, viewed_at desc);

create table if not exists public.post_shares (
  post_id     uuid not null references public.posts(id) on delete cascade,
  user_id     uuid references public.orbit_profiles(id) on delete cascade,
  session_key text,
  created_at  timestamptz not null default now(),
  check ((user_id is null) <> (session_key is null))
);
create unique index if not exists post_shares_user_uidx on public.post_shares (post_id, user_id) where user_id is not null;
create unique index if not exists post_shares_session_uidx on public.post_shares (post_id, session_key) where session_key is not null;
create index if not exists post_shares_who_idx on public.post_shares (user_id);

-- ───────────── Messaging ─────────────

create table if not exists public.conversations (
  id              uuid primary key default gen_random_uuid(),
  created_at      timestamptz not null default now(),
  last_message_at timestamptz not null default now(),
  last_preview    text not null default ''
);
create index if not exists conversations_last_idx on public.conversations (last_message_at desc);

create table if not exists public.conversation_participants (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id         uuid not null references public.orbit_profiles(id) on delete cascade,
  last_read_at    timestamptz not null default 'epoch',
  joined_at       timestamptz not null default now(),
  primary key (conversation_id, user_id)
);
create index if not exists conversation_participants_user_idx on public.conversation_participants (user_id);

create table if not exists public.messages (
  id              uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  sender_id       uuid not null references public.orbit_profiles(id) on delete cascade,
  body            text not null,
  created_at      timestamptz not null default now()
);
alter table public.messages drop constraint if exists messages_body_ck;
alter table public.messages add constraint messages_body_ck check (char_length(body) between 1 and 2000);
create index if not exists messages_thread_idx on public.messages (conversation_id, created_at);

create or replace function public.is_participant(p_conversation uuid, p_user uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select exists (
    select 1 from public.conversation_participants
     where conversation_id = p_conversation and user_id = p_user
  );
$$;

-- ───────────── Notifications ─────────────

create table if not exists public.notifications (
  id           uuid primary key default gen_random_uuid(),
  recipient_id uuid not null references public.orbit_profiles(id) on delete cascade,
  actor_id     uuid references public.orbit_profiles(id) on delete set null,
  kind         text not null,
  post_id      uuid references public.posts(id) on delete cascade,
  comment_id   uuid references public.comments(id) on delete cascade,
  conversation_id uuid references public.conversations(id) on delete cascade,
  body         text not null default '',
  read_at      timestamptz,
  created_at   timestamptz not null default now()
);
alter table public.notifications drop constraint if exists notifications_kind_ck;
alter table public.notifications add constraint notifications_kind_ck
  check (kind in ('like', 'comment', 'comment_like', 'orbit', 'follow', 'message', 'save',
                  'follow_request', 'follow_accepted', 'penalty', 'report', 'age', 'launch'));
create index if not exists notifications_recipient_idx on public.notifications (recipient_id, created_at desc);
-- For asking whether someone was already told.
create index if not exists notifications_once_idx on public.notifications (actor_id, kind, recipient_id)
  where kind in ('like', 'follow_request');
create index if not exists notifications_unread_idx on public.notifications (recipient_id) where read_at is null;

create or replace function public.push_notification(
  p_recipient uuid, p_actor uuid, p_kind text, p_body text,
  p_post uuid default null, p_comment uuid default null, p_conversation uuid default null
) returns void language plpgsql security definer set search_path = public as $$
begin
  if p_recipient is null or p_actor is null or p_recipient = p_actor then return; end if;
  if public.blocked_between(p_recipient, p_actor) then return; end if;
  -- Said once. Liking, unliking and liking again is still one like, and so is asking to follow again.
  if p_kind in ('like', 'follow_request') and exists (
    select 1 from public.notifications where recipient_id = p_recipient and actor_id = p_actor and kind = p_kind
       and post_id is not distinct from p_post) then return; end if;
  insert into public.notifications (recipient_id, actor_id, kind, body, post_id, comment_id, conversation_id)
  values (p_recipient, p_actor, p_kind, left(coalesce(p_body, ''), 180), p_post, p_comment, p_conversation);
end $$;

create or replace function public.notify_like()
returns trigger language plpgsql security definer set search_path = public as $$
declare author uuid;
begin
  if new.user_id is null then return new; end if;
  select author_id into author from public.posts where id = new.post_id;
  perform public.push_notification(author, new.user_id, 'like', 'liked your video', new.post_id);
  return new;
end $$;
drop trigger if exists post_likes_notify on public.post_likes;
create trigger post_likes_notify after insert on public.post_likes for each row execute function public.notify_like();

create or replace function public.notify_comment()
returns trigger language plpgsql security definer set search_path = public as $$
declare author uuid; parent_author uuid;
begin
  select author_id into author from public.posts where id = new.post_id;
  perform public.push_notification(author, new.author_id, 'comment', new.body, new.post_id, new.id);
  if new.parent_id is not null then
    select author_id into parent_author from public.comments where id = new.parent_id;
    if parent_author is distinct from author then
      perform public.push_notification(parent_author, new.author_id, 'comment', new.body, new.post_id, new.id);
    end if;
  end if;
  return new;
end $$;
drop trigger if exists comments_notify on public.comments;
create trigger comments_notify after insert on public.comments for each row execute function public.notify_comment();

create or replace function public.notify_orbit()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if new.member_id is not null then
    perform public.push_notification(
      new.member_id, new.owner_id, 'orbit',
      case when new.ring = 0 then 'added you to their inner circle' else 'added you to their orbit' end
    );
  end if;
  return new;
end $$;
drop trigger if exists orbit_rings_notify on public.orbit_rings;
create trigger orbit_rings_notify after insert on public.orbit_rings for each row execute function public.notify_orbit();

create or replace function public.notify_message()
returns trigger language plpgsql security definer set search_path = public as $$
declare r record;
begin
  update public.conversations
     set last_message_at = new.created_at, last_preview = left(new.body, 140)
   where id = new.conversation_id;
  for r in
    select user_id from public.conversation_participants
     where conversation_id = new.conversation_id and user_id <> new.sender_id
  loop
    perform public.push_notification(r.user_id, new.sender_id, 'message', new.body, null, null, new.conversation_id);
  end loop;
  return new;
end $$;
drop trigger if exists messages_notify on public.messages;
create trigger messages_notify after insert on public.messages for each row execute function public.notify_message();

-- ───────────── Phone alerts ─────────────
-- An alert says that something happened and who did it, never what they wrote. The words stay here, and the phone
-- fetches them itself with its owner's own sign-in.

-- Phones that asked for alerts, by the address Google gave each one. Nobody can read this, not even the phone's owner.
create table if not exists public.phone_devices (
  token   text primary key check (char_length(token) between 20 and 4096),
  user_id uuid not null references public.orbit_profiles(id) on delete cascade,
  seen_at timestamptz not null default now()
);
create index if not exists phone_devices_user_idx on public.phone_devices (user_id, seen_at desc);

-- Alerts on their way out. A row lives for a moment: send-alerts takes it, and taking it removes it.
create table if not exists public.alerts_due (
  id              bigint generated always as identity primary key,
  recipient_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  actor_id        uuid references public.orbit_profiles(id) on delete cascade,
  kind            text not null check (kind in ('message', 'comment', 'live')),
  notification_id uuid references public.notifications(id) on delete cascade,
  conversation_id uuid,
  post_id         uuid,
  stream_id       uuid,
  created_at      timestamptz not null default now()
);

-- A phone belongs to whoever signed in on it last. Ten phones each is plenty, and the oldest makes room.
create or replace function public.register_phone(p_token text)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  if me is null then raise exception 'Sign in to get alerts'; end if;
  if p_token is null or char_length(p_token) not between 20 and 4096 or p_token ~ '\s' then raise exception 'This phone could not be added'; end if;
  insert into public.phone_devices (token, user_id) values (p_token, me)
    on conflict (token) do update set user_id = excluded.user_id, seen_at = now();
  delete from public.phone_devices where user_id = me and token not in (
    select token from public.phone_devices where user_id = me order by seen_at desc limit 10);
end $$;

create or replace function public.forget_phone(p_token text)
returns void language sql security definer set search_path = public as $$
  delete from public.phone_devices where token = p_token and user_id = auth.uid();
$$;

-- Whether someone wants to hear about this on a phone they have.
create or replace function public.wants_alert(p_user uuid, p_kind text)
returns boolean language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.phone_devices where user_id = p_user)
     and coalesce((select case p_kind when 'message' then alert_messages when 'comment' then alert_comments when 'live' then alert_lives end
                     from public.user_privacy_settings where user_id = p_user), true);
$$;

-- Follows the notification that was already decided on, so blocks and private accounts count here too.
create or replace function public.queue_alert()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if new.kind in ('message', 'comment') and public.wants_alert(new.recipient_id, new.kind) then
    insert into public.alerts_due (recipient_id, actor_id, kind, notification_id, conversation_id, post_id)
    values (new.recipient_id, new.actor_id, new.kind, new.id, new.conversation_id, new.post_id);
  end if;
  return new;
end $$;
drop trigger if exists notifications_alert on public.notifications;
create trigger notifications_alert after insert on public.notifications for each row execute function public.queue_alert();

-- Tells send-alerts that something is waiting. The call carries nothing and needs no key: all it can do is make the
-- waiting alerts leave now. Nothing here may ever stop the message or comment that caused it.
create or replace function public.nudge_alerts()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if exists (select 1 from fresh) and to_regnamespace('net') is not null then
    execute $q$ select net.http_post(url := 'https://yfdofrwksaimftitgzkb.supabase.co/functions/v1/send-alerts', body := '{}'::jsonb) $q$;
  end if;
  return null;
exception when others then
  raise warning 'alerts were not nudged: %', sqlerrm;
  return null;
end $$;
drop trigger if exists alerts_due_nudge on public.alerts_due;
create trigger alerts_due_nudge after insert on public.alerts_due
  referencing new table as fresh for each statement execute function public.nudge_alerts();

-- Hands out what is waiting, once for each phone. One that is an hour old is no longer news.
create or replace function public.take_alerts(p_limit int default 200)
returns table (token text, recipient uuid, kind text, actor text, notification uuid, conversation uuid, post uuid, stream uuid)
language plpgsql security definer set search_path = public as $$
begin
  delete from public.alerts_due where created_at < now() - interval '1 hour';
  return query
    with taken as (
      delete from public.alerts_due d where d.id in (
        select a.id from public.alerts_due a order by a.id limit greatest(1, least(coalesce(p_limit, 200), 500)) for update skip locked)
      returning d.*
    )
    select p.token, t.recipient_id, t.kind, public.handle_of(t.actor_id), t.notification_id, t.conversation_id, t.post_id, t.stream_id
      from taken t join public.phone_devices p on p.user_id = t.recipient_id
     order by t.id;
end $$;

-- Google says this phone is gone: Orbit was removed, or its address changed.
create or replace function public.drop_phone(p_token text)
returns void language sql security definer set search_path = public as $$
  delete from public.phone_devices where token = p_token;
$$;

-- ───────────── Auth trigger: unique temporary username ─────────────

create or replace function public.add_orbit_profile()
returns trigger language plpgsql security definer set search_path = public as $$
declare chosen text; claimed boolean := false;
begin
  chosen := lower(trim(coalesce(new.raw_user_meta_data->>'username', '')));
  if public.orbit_username_ok(chosen)
     and not exists (select 1 from public.orbit_profiles where lower(username) = chosen) then
    claimed := true;
  else
    chosen := public.generate_unique_username();
    claimed := false;
  end if;
  begin
    insert into public.orbit_profiles (id, username, display_name, username_claimed)
    values (
      new.id,
      chosen,
      nullif(trim(coalesce(new.raw_user_meta_data->>'full_name', new.raw_user_meta_data->>'name', '')), ''),
      claimed
    )
    on conflict (id) do nothing;
  exception when unique_violation then
    insert into public.orbit_profiles (id, username, username_claimed)
    values (new.id, public.generate_unique_username(), false)
    on conflict (id) do nothing;
  when others then
    -- A profile problem must never block Google sign-up.
    insert into public.orbit_profiles (id, username, username_claimed)
    values (new.id, public.generate_unique_username(), false)
    on conflict (id) do nothing;
  end;
  insert into public.user_privacy_settings (user_id) values (new.id) on conflict do nothing;
  return new;
end $$;

drop trigger if exists on_auth_user_created on auth.users;
drop trigger if exists on_orbit_user_created on auth.users;
create trigger on_orbit_user_created after insert on auth.users
  for each row execute function public.add_orbit_profile();

drop trigger if exists orbit_profiles_privacy on public.orbit_profiles;
create trigger orbit_profiles_privacy after insert on public.orbit_profiles
  for each row execute function public.ensure_privacy_row();

-- Accounts made before this table existed.
insert into public.orbit_profiles (id, username, username_claimed)
  select u.id,
         case
           when public.orbit_username_ok(lower(coalesce(u.raw_user_meta_data->>'username', '')))
            and not exists (
              select 1 from public.orbit_profiles p
               where lower(p.username) = lower(u.raw_user_meta_data->>'username')
            )
           then lower(u.raw_user_meta_data->>'username')
           else 'orbit_' || substr(replace(u.id::text, '-', ''), 1, 10)
         end,
         public.orbit_username_ok(lower(coalesce(u.raw_user_meta_data->>'username', '')))
    from auth.users u
   where not exists (select 1 from public.orbit_profiles p where p.id = u.id)
  on conflict do nothing;

insert into public.user_privacy_settings (user_id)
  select id from public.orbit_profiles
  on conflict do nothing;

-- Temporary UUID-style names from the old trigger become proper unique handles.
update public.orbit_profiles
   set username = public.generate_unique_username(), username_claimed = false
 where username ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$';

-- ───────────── Write RPCs (every path checks auth.uid()) ─────────────

drop function if exists public.set_follow(text, text, boolean);
create or replace function public.set_follow(p_followed text, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); my_handle text; other uuid;
begin
  if me is null then raise exception 'Sign in to follow people'; end if;
  my_handle := public.handle_of(me);
  if my_handle is null or p_followed is null or lower(p_followed) = lower(my_handle) then return; end if;
  if char_length(p_followed) not between 1 and 40 then return; end if;
  other := public.id_of_handle(p_followed);
  if p_on then
    perform public.assert_not_suspended(me);
    if public.blocked_between(me, other) then return; end if;
    -- A private account decides who follows it. Until then this is only a question.
    if other is not null and (public.privacy_of(other)).private_account and not public.is_following(me, other) then
      insert into public.follow_requests (requester_id, target_id) values (me, other) on conflict do nothing;
      if found then
        perform public.assert_pace(me, 'follow');
        perform public.push_notification(other, me, 'follow_request', 'asked to follow you');
      end if;
      return;
    end if;
    -- The app sends follows again when it isn't sure they arrived. Only new ones count.
    if not exists (select 1 from public.follows
                    where follower_id = me and (followed_id = other or lower(followed_handle) = lower(p_followed))) then
      perform public.assert_pace(me, 'follow');
    end if;
    insert into public.follows (follower_handle, followed_handle, follower_id, followed_id)
    values (my_handle, p_followed, me, other)
    on conflict (follower_handle, followed_handle) do update
      set follower_id = excluded.follower_id, followed_id = excluded.followed_id;
  else
    delete from public.follows
     where follower_id = me and (followed_id = other or lower(followed_handle) = lower(p_followed));
    delete from public.orbit_rings
     where owner_id = me and lower(member_handle) = lower(p_followed);
    delete from public.follow_requests where requester_id = me and target_id = other;
    delete from public.notifications where recipient_id = other and actor_id = me and kind = 'follow_request';
  end if;
end $$;

drop function if exists public.set_like(text, text, boolean);
-- Seeded posts keep a starting like_count, so this adds or subtracts one instead of recounting.
create or replace function public.set_like(p_video_url text, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); my_handle text; pid uuid; n int; seeded boolean;
begin
  if me is null then raise exception 'Sign in to like videos'; end if;
  my_handle := public.handle_of(me);
  select id, (author_id is null) into pid, seeded from public.posts where video_url = p_video_url;
  if pid is null or not public.can_view_post(pid) then return; end if;
  if p_on then
    insert into public.post_likes (post_id, liker_handle, user_id)
    values (pid, my_handle, me) on conflict do nothing;
    get diagnostics n = row_count;
    if n > 0 then
      update public.posts set like_count = like_count + 1 where id = pid;
      perform public.assert_pace(me, 'like');
    else
      update public.post_likes set user_id = me where post_id = pid and liker_handle = my_handle and user_id is null;
    end if;
  else
    delete from public.post_likes where post_id = pid and (user_id = me or liker_handle = my_handle);
    get diagnostics n = row_count;
    if n > 0 then update public.posts set like_count = greatest(like_count - 1, 0) where id = pid; end if;
  end if;
end $$;

create or replace function public.set_save(p_video_url text, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); pid uuid; n int;
begin
  if me is null then raise exception 'Sign in to save videos'; end if;
  select id into pid from public.posts where video_url = p_video_url;
  if pid is null or not public.can_view_post(pid) then return; end if;
  if p_on then
    insert into public.post_saves (post_id, user_id) values (pid, me) on conflict do nothing;
    get diagnostics n = row_count;
    if n > 0 then
      update public.posts set save_count = save_count + 1 where id = pid;
      perform public.assert_pace(me, 'save');
    end if;
  else
    delete from public.post_saves where post_id = pid and user_id = me;
    get diagnostics n = row_count;
    if n > 0 then update public.posts set save_count = greatest(save_count - 1, 0) where id = pid; end if;
  end if;
end $$;

create or replace function public.set_orbit(p_member text, p_ring int, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); other uuid;
begin
  if me is null then raise exception 'Sign in to edit your orbit'; end if;
  if p_member is null or char_length(p_member) not between 1 and 40 then return; end if;
  if public.handle_of(me) is not null and lower(p_member) = lower(public.handle_of(me)) then return; end if;
  other := public.id_of_handle(p_member);
  if p_on and public.blocked_between(me, other) then return; end if;
  if p_on then
    if p_ring is null or p_ring not in (0, 1) then p_ring := 1; end if;
    insert into public.orbit_rings (owner_id, member_handle, member_id, ring)
    values (me, p_member, other, p_ring)
    on conflict (owner_id, member_handle) do update set ring = excluded.ring, member_id = excluded.member_id;
    perform public.set_follow(p_member, true);
  else
    delete from public.orbit_rings where owner_id = me and lower(member_handle) = lower(p_member);
    perform public.set_follow(p_member, false);
  end if;
end $$;

create or replace function public.username_available(p_username text)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid(); u text := lower(trim(p_username));
begin
  if not public.orbit_username_ok(u) then return false; end if;
  return not exists (
    select 1 from public.orbit_profiles where lower(username) = u and (me is null or id <> me)
  );
end $$;

create or replace function public.set_username(p_username text)
returns text language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); u text := lower(trim(p_username)); old text;
begin
  if me is null then raise exception 'Sign in to change your username'; end if;
  if not public.orbit_username_ok(u) then raise exception 'Usernames are 3–24 characters: letters, numbers, dots and underscores'; end if;
  if not public.username_available(u) then raise exception 'That username is taken'; end if;
  select username into old from public.orbit_profiles where id = me;
  update public.orbit_profiles
     set username = u, username_claimed = true, updated_at = now()
   where id = me;
  if old is not null and old <> u then
    update public.posts set author_handle = u where author_id = me;
    update public.follows set follower_handle = u where follower_id = me;
    update public.follows set followed_handle = u where followed_id = me;
    update public.post_likes set liker_handle = u where user_id = me;
    update public.orbit_rings set member_handle = u where member_id = me;
  end if;
  return u;
end $$;

create or replace function public.record_video_view(p_video_url text, p_session text default null)
returns int language plpgsql security definer set search_path = public as $$
declare pid uuid; author uuid; me uuid := auth.uid(); last timestamptz; n int;
begin
  select id, author_id, view_count into pid, author, n from public.posts where video_url = p_video_url;
  if pid is null or not public.can_view_post(pid) then return coalesce(n, 0); end if;
  if me is not null and author is not null and me = author then return n; end if;
  if me is not null then
    select viewed_at into last from public.video_views
     where post_id = pid and viewer_id = me order by viewed_at desc limit 1;
  elsif p_session is not null and char_length(p_session) between 8 and 80 then
    select viewed_at into last from public.video_views
     where post_id = pid and viewer_id is null and session_key = p_session
     order by viewed_at desc limit 1;
  else
    return n;
  end if;
  if last is not null and last > now() - interval '30 minutes' then return n; end if;
  insert into public.video_views (post_id, viewer_id, session_key)
  values (pid, me, case when me is null then p_session else null end);
  update public.posts set view_count = view_count + 1 where id = pid returning view_count into n;
  perform public.reach_touch(pid);
  return n;
end $$;

-- Somebody picked a person or an app to send a video to. Each of them counts once for a video, however often they send
-- it, and its maker not at all, so the number says how many people passed it on. Only the number can be read.
create or replace function public.record_share(p_post uuid, p_session text default null)
returns int language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); v public.posts; n int;
begin
  select * into v from public.posts where id = p_post;
  -- Only a public video has a link that opens for others.
  if v.id is null or not public.can_view_post(v.id) or public.media_is_private(v) then return coalesce(case when public.can_view_post(p_post) then v.share_count end, 0); end if;
  if me = v.author_id or (me is null and coalesce(char_length(p_session), 0) not between 8 and 80) then return v.share_count; end if;
  insert into public.post_shares (post_id, user_id, session_key) values (v.id, me, case when me is null then p_session end) on conflict do nothing;
  get diagnostics n = row_count;
  if n > 0 then update public.posts set share_count = share_count + 1 where id = v.id returning share_count into n; return n; end if;
  return v.share_count;
end $$;

create or replace function public.post_comment(p_video_url text, p_body text, p_parent uuid default null, p_moment_ms int default null)
returns public.comments language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); pid uuid; parent public.comments; row public.comments;
begin
  if me is null then raise exception 'Sign in to comment'; end if;
  select id into pid from public.posts where video_url = p_video_url;
  if pid is null or not public.can_comment_on(pid) then raise exception 'You cannot comment on this video'; end if;
  perform public.assert_not_suspended(me);
  if p_parent is not null then
    select * into parent from public.comments where id = p_parent;
    if parent.id is null or parent.post_id <> pid or parent.hidden or public.blocked_between(me, parent.author_id) then
      raise exception 'That reply is not on this video';
    end if;
    if parent.parent_id is not null then p_parent := parent.parent_id; end if;
  end if;
  perform public.assert_pace(me, 'comment');
  insert into public.comments (post_id, author_id, parent_id, body, moment_ms)
  values (pid, me, p_parent, trim(p_body), p_moment_ms)
  returning * into row;
  return row;
end $$;

create or replace function public.delete_comment(p_comment uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); c public.comments; author uuid;
begin
  if me is null then raise exception 'Sign in to delete a comment'; end if;
  select * into c from public.comments where id = p_comment;
  if c.id is null then return; end if;
  select author_id into author from public.posts where id = c.post_id;
  if c.author_id <> me and author is distinct from me then
    raise exception 'You can only delete your own comments';
  end if;
  delete from public.comments where id = p_comment;
end $$;

create or replace function public.set_comment_like(p_comment uuid, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); n int; pid uuid;
begin
  if me is null then raise exception 'Sign in to like comments'; end if;
  select post_id into pid from public.comments where id = p_comment;
  if pid is null or not public.can_view_post(pid) then return; end if;
  if p_on then
    insert into public.comment_likes (comment_id, user_id) values (p_comment, me) on conflict do nothing;
    get diagnostics n = row_count;
    if n > 0 then
      update public.comments set like_count = like_count + 1 where id = p_comment;
      perform public.assert_pace(me, 'like');
    end if;
  else
    delete from public.comment_likes where comment_id = p_comment and user_id = me;
    get diagnostics n = row_count;
    if n > 0 then update public.comments set like_count = greatest(like_count - 1, 0) where id = p_comment; end if;
  end if;
end $$;

create or replace function public.nearby_posts(p_prefix text, p_limit int default 40)
returns setof public.posts language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid(); prefix text := lower(trim(p_prefix));
begin
  if me is null then raise exception 'Sign in to browse Nearby'; end if;
  if public.limited_by_age(me) then raise exception 'Nearby is for people 18 and over'; end if;
  if not (public.privacy_of(me)).nearby_opt_in then raise exception 'Turn on Nearby in Settings first'; end if;
  if prefix is null or prefix !~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,5}$' then
    raise exception 'Nearby needs a coarse location';
  end if;
  return query
    select p.* from public.posts p
      join public.post_places pl on pl.post_id = p.id
     where p.status = 'published'
       and p.moderation_status = 'published'
       and pl.geohash like prefix || '%'
       and not public.limited_by_age(p.author_id)
       and coalesce(p.visibility, 'public') = 'public'
       and public.can_view_author(p.author_id)
     order by p.created_at desc
     limit greatest(1, least(coalesce(p_limit, 40), 50));
end $$;

-- Says what a video is about after it was posted, and whether it is AI-made. Its maker's only.
create or replace function public.set_post_about(p_post uuid, p_topic text, p_ai_made boolean)
returns public.posts language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); row public.posts;
begin
  if me is null then raise exception 'Sign in to manage your videos'; end if;
  perform public.assert_not_suspended(me);
  if p_topic is not null and public.known_topic(p_topic) is null then raise exception 'That topic isn''t on Orbit'; end if;
  update public.posts set topic = public.known_topic(p_topic), topic_from = 'maker', ai_made = coalesce(p_ai_made, ai_made)
   where id = p_post and author_id = me
   returning * into row;
  if row.id is null then raise exception 'You can only change your own videos'; end if;
  return row;
end $$;

-- Owner-only publishing history. Includes draft, processing, published and removed.
create or replace function public.your_orbit_posts(p_limit int default 50)
returns setof public.posts language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  if me is null then raise exception 'Sign in to view Your Orbit'; end if;
  return query
    select p.* from public.posts p
     where p.author_id = me
     order by p.created_at desc
     limit greatest(1, least(coalesce(p_limit, 50), 80));
end $$;

create or replace function public.set_post_status(p_post uuid, p_status text)
returns public.posts language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); row public.posts;
begin
  if me is null then raise exception 'Sign in to manage your videos'; end if;
  if p_status is null or p_status not in ('draft', 'processing', 'published', 'removed') then
    raise exception 'Unknown video status';
  end if;
  update public.posts
     -- One a person still has to look at can't be put up by its maker.
     set status = case when p_status = 'published' and moderation_status = 'pending' then 'processing' else p_status end
   where id = p_post and author_id = me
   returning * into row;
  if row.id is null then raise exception 'You can only change your own videos'; end if;
  return row;
end $$;

-- Adds, fixes or removes the captions of a video that is already posted. Its maker's only.
create or replace function public.set_captions(p_post uuid, p_captions jsonb)
returns public.posts language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); row public.posts;
begin
  if me is null then raise exception 'Sign in to manage your videos'; end if;
  perform public.assert_not_suspended(me);
  update public.posts
     set captions = public.clean_captions(p_captions, coalesce(duration_ms, 600000))
   where id = p_post and author_id = me
   returning * into row;
  if row.id is null then raise exception 'You can only change your own videos'; end if;
  return row;
end $$;

create or replace function public.get_mutual_friends()
returns table (id uuid, username text, display_name text, avatar_url text)
language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  if me is null then raise exception 'Sign in to see Friends'; end if;
  return query
    select p.id, p.username, p.display_name, p.avatar_url
      from public.follows a
      join public.follows b
        on b.follower_id = a.followed_id
       and b.followed_id = a.follower_id
      join public.orbit_profiles p on p.id = a.followed_id
     where a.follower_id = me
       and a.followed_id is not null
       and public.can_view_author(p.id)
     order by lower(p.username);
end $$;

create or replace function public.mutual_friends_feed(p_limit int default 40)
returns setof public.posts language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  if me is null then raise exception 'Sign in to see Friends'; end if;
  return query
    select po.* from public.posts po
     where po.status = 'published'
       and po.moderation_status = 'published'
       and po.author_id is not null
       and public.is_mutual_friend(me, po.author_id)
       and coalesce(po.visibility, 'public') in ('public', 'friends')
       and public.can_view_author(po.author_id)
     order by po.created_at desc
     limit greatest(1, least(coalesce(p_limit, 40), 50));
end $$;

create or replace function public.following_list()
returns table (id uuid, username text, display_name text, avatar_url text)
language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  if me is null then raise exception 'Sign in to see who you follow'; end if;
  return query
    select p.id, p.username, p.display_name, p.avatar_url
      from public.follows f
      join public.orbit_profiles p on p.id = f.followed_id
     where f.follower_id = me
       and f.followed_id is not null
     order by f.created_at desc;
end $$;

create or replace function public.set_nearby_location(p_geohash text, p_region text default null)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); g text := lower(trim(p_geohash));
begin
  if me is null then raise exception 'Sign in to share a coarse location'; end if;
  if public.limited_by_age(me) then raise exception 'Nearby is for people 18 and over'; end if;
  if not (public.privacy_of(me)).nearby_opt_in then raise exception 'Turn on Nearby in Settings first'; end if;
  if g is null or g !~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,6}$' then
    raise exception 'Location must be a coarse geohash';
  end if;
  -- Keep city-level precision only (5 characters ≈ 5 km).
  g := left(g, 5);
  update public.orbit_profiles
     set nearby_geohash = g, nearby_region = left(nullif(trim(p_region), ''), 80), updated_at = now()
   where id = me;
end $$;

create or replace function public.open_conversation(p_other uuid)
returns uuid language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); cid uuid;
begin
  if me is null then raise exception 'Sign in to send messages'; end if;
  if p_other is null or p_other = me then raise exception 'Pick someone else to message'; end if;
  perform public.assert_not_suspended(me);
  if public.blocked_between(me, p_other) then raise exception 'This person is not accepting messages from you'; end if;
  -- Reuse an existing 1:1 thread even if privacy later tightens.
  select c.id into cid
    from public.conversations c
    join public.conversation_participants a on a.conversation_id = c.id and a.user_id = me
    join public.conversation_participants b on b.conversation_id = c.id and b.user_id = p_other
   where (select count(*) from public.conversation_participants p where p.conversation_id = c.id) = 2
   limit 1;
  if cid is not null then return cid; end if;
  if not public.can_message_user(p_other) then raise exception 'This person is not accepting messages from you'; end if;
  perform public.assert_pace(me, 'new_chat');
  insert into public.conversations default values returning id into cid;
  insert into public.conversation_participants (conversation_id, user_id) values (cid, me), (cid, p_other);
  return cid;
end $$;

create or replace function public.send_message(p_conversation uuid, p_body text)
returns public.messages language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); other uuid; row public.messages;
begin
  if me is null then raise exception 'Sign in to send messages'; end if;
  if not public.is_participant(p_conversation, me) then raise exception 'You are not in this conversation'; end if;
  select user_id into other from public.conversation_participants
   where conversation_id = p_conversation and user_id <> me limit 1;
  perform public.assert_not_suspended(me);
  if public.blocked_between(me, other) then raise exception 'This person is not accepting messages from you'; end if;
  -- A chat that has started goes on when privacy tightens later, but not for someone under 18 and a person they aren't friends with.
  if other is not null and not public.can_message_user(other)
     and (public.limited_by_age(other) or public.limited_by_age(me) or not exists (select 1 from public.messages where conversation_id = p_conversation)) then
    raise exception 'This person is not accepting messages from you';
  end if;
  perform public.assert_pace(me, 'message');
  insert into public.messages (conversation_id, sender_id, body)
  values (p_conversation, me, trim(p_body))
  returning * into row;
  update public.conversation_participants set last_read_at = now()
   where conversation_id = p_conversation and user_id = me;
  return row;
end $$;

create or replace function public.mark_conversation_read(p_conversation uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'Sign in'; end if;
  update public.conversation_participants set last_read_at = now()
   where conversation_id = p_conversation and user_id = auth.uid();
end $$;

create or replace function public.mark_notifications_read(p_ids uuid[] default null)
returns void language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'Sign in'; end if;
  update public.notifications
     set read_at = now()
   where recipient_id = auth.uid()
     and read_at is null
     and (p_ids is null or id = any(p_ids));
end $$;

create or replace function public.unread_counts()
returns table (notifications int, messages int) language sql stable security definer set search_path = public as $$
  select
    (select count(*)::int from public.notifications where recipient_id = auth.uid() and read_at is null),
    (select count(*)::int
       from public.conversation_participants cp
       join public.conversations c on c.id = cp.conversation_id
      where cp.user_id = auth.uid() and c.last_message_at > cp.last_read_at);
$$;

create or replace function public.profile_counts(p_handle text)
returns table (followers int, likes int) language sql stable security definer set search_path = public as $$
  select (select count(*)::int from public.follows where lower(followed_handle) = lower(p_handle)),
         (select coalesce(sum(like_count), 0)::int from public.posts
           where lower(author_handle) = lower(p_handle)
             and status = 'published' and moderation_status = 'published');
$$;

create or replace function public.profile_stats(p_handle text)
returns table (followers int, likes int, views int) language sql stable security definer set search_path = public as $$
  select (select count(*)::int from public.follows where lower(followed_handle) = lower(p_handle)),
         (select coalesce(sum(like_count), 0)::int from public.posts
           where lower(author_handle) = lower(p_handle)
             and status = 'published' and moderation_status = 'published'),
         (select coalesce(sum(view_count), 0)::int from public.posts
           where lower(author_handle) = lower(p_handle)
             and status = 'published' and moderation_status = 'published');
$$;

-- Public identity for another person's profile, including a private-account lock screen.
create or replace function public.public_profile(p_handle text)
returns table (
  id uuid,
  username text,
  display_name text,
  bio text,
  link text,
  avatar_url text,
  pinned text[],
  private_account boolean,
  can_view boolean,
  following int
) language plpgsql stable security definer set search_path = public as $$
declare pid uuid; priv public.user_privacy_settings;
begin
  select p.id into pid from public.orbit_profiles p where lower(p.username) = lower(p_handle) limit 1;
  -- This runs with the server's own rights, so it has to ask about blocks itself.
  if pid is null or public.blocked_with_me(pid) or public.closed_by_age(pid) then return; end if;
  priv := public.privacy_of(pid);
  return query
    select p.id, p.username, p.display_name, p.bio, p.link, p.avatar_url, p.pinned,
           priv.private_account,
           public.can_view_author(pid),
           (select count(*)::int from public.follows where follower_id = pid)
      from public.orbit_profiles p
     where p.id = pid;
end $$;

-- Captions as they are stored: in order, inside the video, never two at once, and plain words. Null when there are none.
create or replace function public.clean_captions(p_lines jsonb, p_duration_ms int)
returns jsonb language plpgsql immutable set search_path = public as $$
declare line jsonb; s numeric; e numeric; words text; before numeric := 0; total int := 0; done jsonb := '[]';
begin
  if p_lines is null or jsonb_typeof(p_lines) = 'null' then return null; end if;
  if jsonb_typeof(p_lines) <> 'array' then raise exception 'Those captions could not be read'; end if;
  if jsonb_array_length(p_lines) > 400 then raise exception 'Those captions are too long'; end if;
  for line in select value from jsonb_array_elements(p_lines) loop
    if jsonb_typeof(line) <> 'object' or jsonb_typeof(line->'s') is distinct from 'number'
       or jsonb_typeof(line->'e') is distinct from 'number' or jsonb_typeof(line->'t') is distinct from 'string' then
      raise exception 'Those captions could not be read';
    end if;
    s := (line->>'s')::numeric; e := least((line->>'e')::numeric, p_duration_ms);
    words := btrim(regexp_replace(line->>'t', '\s+', ' ', 'g'));
    if s < before or e <= s or s <> trunc(s) or e <> trunc(e) or char_length(words) not between 1 and 120 then
      raise exception 'Those captions could not be read';
    end if;
    total := total + char_length(words);
    if total > 10000 then raise exception 'Those captions are too long'; end if;
    done := done || jsonb_build_object('s', s::int, 'e', e::int, 't', words);
    before := e;
  end loop;
  return nullif(done, '[]');
end $$;

-- Called only by the publish-video Edge Function (service role). Clients cannot insert posts.
drop function if exists public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text);
drop function if exists public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text, text);
drop function if exists public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text, text, int);
drop function if exists public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text, text, int, jsonb);
create or replace function public.publish_video(
  p_author uuid,
  p_caption text,
  p_video_url text,
  p_mime text,
  p_size bigint,
  p_width int,
  p_height int,
  p_duration_ms int,
  p_watermark_attested boolean,
  p_quality_attested boolean,
  p_geohash text default null,
  p_region text default null,
  p_visibility text default 'public',
  p_cover_ms int default null,
  p_captions jsonb default null,
  p_topic text default null,
  p_ai_made boolean default false
) returns public.posts language plpgsql security definer set search_path = public as $$
declare handle text; row public.posts; geo text; priv public.user_privacy_settings; vis text;
begin
  if p_author is null then raise exception 'Missing author'; end if;
  select username into handle from public.orbit_profiles where id = p_author;
  if handle is null then raise exception 'Account is not ready'; end if;
  perform public.assert_not_suspended(p_author);
  if p_video_url is null or (
       position('/storage/v1/object/public/videos/uploads/' || p_author::text || '/' in p_video_url) = 0
       and position('/storage/v1/object/authenticated/private_videos/uploads/' || p_author::text || '/' in p_video_url) = 0) then
    raise exception 'Video must be uploaded to your own folder';
  end if;
  if p_caption is null then p_caption := ''; end if;
  if char_length(p_caption) > 2200 then raise exception 'Caption is too long'; end if;
  if p_size is null or p_size <= 0 or p_size > 52428800 then raise exception 'Videos must be 50 MB or smaller'; end if;
  if p_mime is null or p_mime not in ('video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp', 'video/x-matroska') then
    raise exception 'That video format is not supported';
  end if;
  if p_width is null or p_height is null or least(p_width, p_height) < 470 then
    raise exception 'Orbit needs 480p or higher';
  end if;
  if p_duration_ms is null or p_duration_ms < 500 or p_duration_ms > 600000 then
    raise exception 'Video length is outside Orbit limits';
  end if;
  if not coalesce(p_watermark_attested, false) or not coalesce(p_quality_attested, false) then
    raise exception 'Upload checks did not pass';
  end if;
  vis := lower(coalesce(nullif(trim(p_visibility), ''), 'public'));
  if vis not in ('public', 'friends', 'orbit') then vis := 'public'; end if;
  priv := public.privacy_of(p_author);
  geo := null;
  if priv.nearby_opt_in and not public.limited_by_age(p_author) and p_geohash is not null and lower(p_geohash) ~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,8}$' then
    geo := left(lower(p_geohash), 5);
  end if;
  insert into public.posts (
    author_id, author_handle, caption, video_url, mime_type, size_bytes, width, height, duration_ms,
    moderation_status, status, visibility, watermark_attested, quality_attested, published_via, cover_ms, captions, topic, topic_from, ai_made
  ) values (
    p_author, handle, p_caption, p_video_url, p_mime, p_size, p_width, p_height, p_duration_ms,
    'published', 'published', vis, true, true, 'edge',
    -- A moment the video doesn't have falls back to its opening. It is never a reason to refuse the video.
    case when p_cover_ms between 0 and p_duration_ms then p_cover_ms end,
    public.clean_captions(p_captions, p_duration_ms),
    -- The same goes for a topic this server doesn't know, from an app newer than it. 'none' is a maker saying it has none.
    case when lower(trim(p_topic)) = 'none' then null else coalesce(public.known_topic(p_topic), public.topic_from_tags(p_caption)) end,
    case when lower(trim(p_topic)) = 'none' or public.known_topic(p_topic) is not null then 'maker' when public.topic_from_tags(p_caption) is not null then 'tags' end,
    coalesce(p_ai_made, false)
  ) returning * into row;
  if geo is not null then
    insert into public.post_places (post_id, geohash, region) values (row.id, geo, left(p_region, 80));
  end if;
  return row;
end $$;

-- ───────────── Is it somebody else's? ─────────────
-- The phone finds marks and credits. A clean copy from a stock site has neither, so a few small pictures of a post are
-- compared with the web. 'off': nothing is sent anywhere. 'watch': it is only written down. 'block': stock is refused.

create table if not exists public.server_settings (name text primary key, value text not null);
insert into public.server_settings values ('originals_mode', 'off'), ('originals_monthly', '1000') on conflict do nothing;

create table if not exists public.original_checks (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  post_id    uuid references public.posts(id) on delete cascade,
  -- Only until there is an answer.
  stills     jsonb,
  state      text not null default 'waiting' check (state in ('waiting', 'clear', 'stock', 'skipped')),
  site       text,
  near       text,
  mine       boolean not null default false,
  tries      int not null default 0,
  next_at    timestamptz not null default now(),
  created_at timestamptz not null default now()
);
create index if not exists original_checks_due_idx on public.original_checks (next_at) where state = 'waiting';
create index if not exists original_checks_post_idx on public.original_checks (post_id);
create index if not exists original_checks_user_idx on public.original_checks (user_id, created_at desc);
create table if not exists public.original_spend (month date primary key, used int not null default 0);
alter table public.original_checks enable row level security;
alter table public.original_spend enable row level security;

create or replace function public.originals_mode()
returns text language sql stable security definer set search_path = public as $$
  select coalesce((select value from public.server_settings where name = 'originals_mode' and value in ('watch', 'block')), 'off');
$$;
create or replace function public.originals_on()
returns boolean language sql stable security definer set search_path = public as $$ select public.originals_mode() <> 'off'; $$;

-- Takes [p_n] pictures out of this month's allowance, or nothing at all when they don't fit.
create or replace function public.originals_spend(p_n int)
returns boolean language plpgsql security definer set search_path = public as $$
declare most int := coalesce((select case when value ~ '^\d{1,8}$' then value::int end from public.server_settings where name = 'originals_monthly'), 0);
begin
  insert into public.original_spend (month) values (date_trunc('month', now())::date) on conflict do nothing;
  update public.original_spend set used = used + p_n where month = date_trunc('month', now())::date and used + p_n <= most;
  return found;
end $$;

-- A post that is about to be made. Says whether to compare it now. One only its maker can see waits until it is shown to somebody.
create or replace function public.originals_ask(p_user uuid, p_stills jsonb, p_visibility text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare n int; c public.original_checks; go boolean;
begin
  if public.originals_mode() = 'off' then return jsonb_build_object('id', null, 'ask', false); end if;
  perform public.assert_not_suspended(p_user);
  if jsonb_typeof(p_stills) is distinct from 'array' then raise exception 'Nothing to compare'; end if;
  n := jsonb_array_length(p_stills);
  if n not between 1 and 10 then raise exception 'Nothing to compare'; end if;
  -- Left behind by somebody who closed Orbit before posting.
  delete from public.original_checks where user_id = p_user and post_id is null and created_at < now() - interval '1 day';
  if (select count(*) from public.original_checks where user_id = p_user and created_at > now() - interval '1 day') >= 40 then
    raise exception 'You have posted a lot today. Try again tomorrow.';
  end if;
  insert into public.original_checks (user_id, stills) values (p_user, p_stills) returning * into c;
  if lower(coalesce(p_visibility, 'public')) = 'orbit' then return jsonb_build_object('id', c.id, 'ask', false); end if;
  go := public.originals_spend(n);
  -- Nothing left this month. The post goes ahead with what the phone found.
  if go then update public.original_checks set tries = 1, next_at = now() + interval '10 minutes' where id = c.id;
  else update public.original_checks set state = 'skipped', stills = null where id = c.id; end if;
  return jsonb_build_object('id', c.id, 'ask', go);
end $$;

-- Off the public pages, and in front of a reviewer.
create or replace function public.originals_hold(p_check uuid)
returns void language plpgsql security definer set search_path = public as $$
declare c public.original_checks; p public.posts;
begin
  select * into c from public.original_checks where id = p_check;
  update public.posts set moderation_status = 'pending', status = 'processing'
   where id = c.post_id and moderation_status = 'published' and status = 'published' returning * into p;
  if p.id is null then return; end if;
  insert into public.reports (subject_id, target_kind, target_id, reason, details, snapshot)
  values (p.author_id, 'video', p.id, 'not_original', 'Found on ' || coalesce(c.site, 'a stock site') || '.' || case when c.mine then ' Its maker says it is theirs.' else '' end, left(coalesce(p.caption, ''), 500));
end $$;

-- What the web said. Null when it didn't answer, which leaves it waiting. True when the post must be refused.
create or replace function public.originals_answer(p_check uuid, p_state text, p_site text default null, p_near text default null)
returns boolean language plpgsql security definer set search_path = public as $$
declare c public.original_checks;
begin
  if p_state is null then
    update public.original_checks set state = 'skipped', stills = null where id = p_check and state = 'waiting' and tries >= 8;
    return false;
  end if;
  update public.original_checks set state = p_state, site = left(p_site, 100), near = left(p_near, 200), stills = null
   where id = p_check and state = 'waiting' and p_state in ('clear', 'stock') returning * into c;
  if c.id is null or c.state <> 'stock' or public.originals_mode() <> 'block' then return false; end if;
  if c.post_id is not null then
    perform public.originals_hold(c.id);
    perform public.notify_system(c.user_id, 'report', 'We want to be sure one of your videos is yours, so a person is looking at it. Nobody else can see it until then.', c.post_id);
  end if;
  return true;
end $$;

-- Publishes a post together with its check, so one that has to wait for a reviewer is never public, not even for a moment.
create or replace function public.publish_checked(p_check uuid, p_mine boolean, p_post jsonb)
returns public.posts language plpgsql security definer set search_path = public as $$
declare c public.original_checks; row public.posts; who uuid := (p_post->>'p_author')::uuid;
begin
  -- Somebody else's check, or one already used, is no check. Then it is an ordinary post, like one from an older app.
  select * into c from public.original_checks where id = p_check and user_id = who and post_id is null for update;
  if c.state = 'stock' and not coalesce(p_mine, false) and public.originals_mode() = 'block' then
    raise exception 'This is on a stock site. Orbit is for photos and videos you made yourself.';
  end if;
  row := public.publish_video(
    who, p_post->>'p_caption', p_post->>'p_video_url', p_post->>'p_mime', (p_post->>'p_size')::bigint, (p_post->>'p_width')::int, (p_post->>'p_height')::int,
    (p_post->>'p_duration_ms')::int, (p_post->>'p_watermark_attested')::boolean, (p_post->>'p_quality_attested')::boolean, p_post->>'p_geohash', p_post->>'p_region',
    coalesce(p_post->>'p_visibility', 'public'), (p_post->>'p_cover_ms')::int, nullif(p_post->'p_captions', 'null'), p_post->>'p_topic', coalesce((p_post->>'p_ai_made')::boolean, false));
  if c.id is null then return row; end if;
  update public.original_checks set post_id = row.id, mine = coalesce(p_mine, false) where id = c.id;
  if c.state = 'stock' and public.originals_mode() = 'block' then
    perform public.originals_hold(c.id);
    select * into row from public.posts where id = row.id;
  end if;
  return row;
end $$;

-- Posts the web didn't answer about, and ones that were private until now. Each is handed out once, and again later if nothing comes back.
create or replace function public.originals_due(p_limit int default 5)
returns table (id uuid, stills jsonb) language plpgsql security definer set search_path = public as $$
declare c record;
begin
  if public.originals_mode() = 'off' then return; end if;
  for c in select o.id, o.stills, o.tries from public.original_checks o join public.posts p on p.id = o.post_id
            where o.state = 'waiting' and o.stills is not null and o.next_at <= now() and p.status = 'published' and p.moderation_status = 'published' and coalesce(p.visibility, 'public') <> 'orbit'
            order by o.next_at limit greatest(1, least(p_limit, 20)) for update of o skip locked loop
    if not public.originals_spend(jsonb_array_length(c.stills)) then
      update public.original_checks o set state = 'skipped', stills = null where o.id = c.id;
      continue;
    end if;
    update public.original_checks o set tries = o.tries + 1, next_at = now() + interval '10 minutes' * power(2, least(o.tries, 8)) where o.id = c.id;
    id := c.id; stills := c.stills; return next;
  end loop;
end $$;

create or replace function public.nudge_originals()
returns void language plpgsql security definer set search_path = public as $$
begin
  delete from public.original_checks where (post_id is null and created_at < now() - interval '1 day') or (state <> 'waiting' and created_at < now() - interval '90 days');
  if public.originals_mode() = 'off' or to_regnamespace('net') is null then return; end if;
  if exists (select 1 from public.original_checks o join public.posts p on p.id = o.post_id where o.state = 'waiting' and o.next_at <= now()
              and p.status = 'published' and p.moderation_status = 'published' and coalesce(p.visibility, 'public') <> 'orbit') then
    execute $q$ select net.http_post(url := 'https://yfdofrwksaimftitgzkb.supabase.co/functions/v1/check-originals', body := '{}'::jsonb) $q$;
  end if;
end $$;

-- ───────────── Discover ─────────────
-- What each person asked Discover for. Nobody else can read it, not even the creators they turned off.

create table if not exists public.discover_settings (
  user_id      uuid primary key references public.orbit_profiles(id) on delete cascade,
  ai_made      boolean not null default true,
  new_creators boolean not null default true
);
-- Gravity: whether Discover learns from what somebody does. Null is the default, which is on for grown-ups and off under
-- 18, where it takes a choice. Nothing from before learns_from counts, so "forget" really forgets.
alter table public.discover_settings add column if not exists gravity boolean;
alter table public.discover_settings add column if not exists learns_from timestamptz;
-- Only what differs from Normal. 0 Never, 1 Less, 3 More.
create table if not exists public.discover_topics (
  user_id uuid not null references public.orbit_profiles(id) on delete cascade,
  topic   text not null,
  level   smallint not null check (level in (0, 1, 3)),
  primary key (user_id, topic)
);
create table if not exists public.discover_hidden_creators (
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  creator_id uuid not null references public.orbit_profiles(id) on delete cascade,
  created_at timestamptz not null default clock_timestamp(),
  primary key (user_id, creator_id)
);
create index if not exists discover_hidden_creators_creator_idx on public.discover_hidden_creators (creator_id);
create table if not exists public.discover_hidden_videos (
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  post_id    uuid not null references public.posts(id) on delete cascade,
  created_at timestamptz not null default clock_timestamp(),
  primary key (user_id, post_id)
);
create index if not exists discover_hidden_videos_post_idx on public.discover_hidden_videos (post_id);

-- How long somebody watched each video. Kept only while Gravity is on, and only its owner's Discover reads it.
create table if not exists public.gravity_watches (
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  post_id    uuid not null references public.posts(id) on delete cascade,
  watched_ms int not null default 0 check (watched_ms >= 0),
  shared     boolean not null default false,
  seen_at    timestamptz not null default now(),
  primary key (user_id, post_id)
);
-- Whether this may be added up with everybody else's, for how far the video travels. True only once the app has told its
-- owner that it does that. Older apps never say so.
alter table public.gravity_watches add column if not exists counts boolean not null default false;
create index if not exists gravity_watches_recent_idx on public.gravity_watches (user_id, seen_at desc);
create index if not exists gravity_watches_post_idx on public.gravity_watches (post_id);
create index if not exists comments_author_recent_idx on public.comments (author_id, created_at desc);

-- An id sent by a phone, or null when it isn't one.
create or replace function public.uuid_or_null(p text)
returns uuid language sql immutable set search_path = public as $$
  select case when p ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then p::uuid end;
$$;

create or replace function public.gravity_on(p_user uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select p_user is not null and coalesce((select gravity from public.discover_settings where user_id = p_user), not public.limited_by_age(p_user));
$$;

-- What a phone noticed: [{"id": video, "ms": how long it played, "share": true when it was really sent to someone}, ...].
create or replace function public.gravity_learn(p_seen jsonb)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); x jsonb; v public.posts; ms int;
begin
  if me is null then raise exception 'Sign in to let Gravity learn'; end if;
  if jsonb_typeof(p_seen) is distinct from 'array' or jsonb_array_length(p_seen) > 100 then raise exception 'That could not be read'; end if;
  if not public.gravity_on(me) then return; end if;
  for x in select value from jsonb_array_elements(p_seen) loop
    select * into v from public.posts where id = public.uuid_or_null(x->>'id');
    if v.id is null or v.author_id is not distinct from me or not public.can_view_post(v.id) then continue; end if;
    ms := case when x->>'ms' ~ '^[0-9]{1,8}$' then (x->>'ms')::int else 0 end;
    -- A video left running overnight is not five hundred times as interesting.
    ms := least(ms, coalesce(v.duration_ms, 60000) * 3);
    insert into public.gravity_watches as g (user_id, post_id, watched_ms, shared, counts)
    values (me, v.id, ms, coalesce(x->>'share', '') = 'true', coalesce(x->>'total', '') = 'true')
    on conflict (user_id, post_id) do update set
      watched_ms = least(g.watched_ms + excluded.watched_ms, coalesce(v.duration_ms, 60000) * 3), shared = g.shared or excluded.shared, counts = g.counts or excluded.counts, seen_at = now();
    perform public.reach_touch(v.id);
  end loop;
  delete from public.gravity_watches where user_id = me and (seen_at < now() - interval '180 days' or post_id in
    (select post_id from public.gravity_watches where user_id = me order by seen_at desc offset 1000));
end $$;

-- How strongly each topic and creator pulls somebody, worked out fresh from what they did in the last 90 days.
--   1. Watching is measured against their own habit for videos of that length. Finishing a short one says little, and
--      someone who skips a lot isn't treated as someone who dislikes everything. Gone within two seconds counts against.
--   2. What they did counts by how much it takes: comment 4, share 3, save 2.5, like 0.5. "Not interested" is minus 4.
--      Once for each video, so ten comments in one argument are not ten times the interest.
--   3. It fades by half every three weeks, and the last few hours count up to double, so today's mood shows.
--   4. A few videos prove little: every pull is held back until there is enough behind it. Nothing changes before about
--      five videos, and it reaches full strength at twenty.
-- pull is around -1 to 4, with 0 for no opinion. why is what did most of it: talk, keep or watch.
create or replace function public.gravity_of(p_user uuid)
returns table (kind text, key text, pull numeric, why text) language sql stable security definer set search_path = public as $$
  with since as (
    select greatest(now() - interval '90 days', (select learns_from from public.discover_settings where user_id = p_user)) as t
  ), watched as (
    select g.post_id, g.seen_at, g.shared, g.watched_ms, g.watched_ms::numeric / greatest(coalesce(p.duration_ms, 60000), 1000) as rate,
           width_bucket(coalesce(p.duration_ms, 60000), array[10000, 20000, 45000, 90000]) as len
      from public.gravity_watches g join public.posts p on p.id = g.post_id, since
     where g.user_id = p_user and g.seen_at > since.t order by g.seen_at desc limit 500
  ), habit as (
    -- Starts from what people usually do with that length, and becomes their own after a handful.
    select l.len, (coalesce(sum(least(w.rate, 1.5)), 0) + l.usual * 8) / (count(w.post_id) + 8) as rate
      from (values (0, 0.9), (1, 0.75), (2, 0.55), (3, 0.4), (4, 0.25)) l(len, usual) left join watched w on w.len = l.len group by l.len, l.usual
  ), did as (
    select w.post_id, w.seen_at as at, case when w.watched_ms < 2000 and w.rate < 0.5 then -1
             else greatest(-1, least(1.5, (least(w.rate, 2) - h.rate) / greatest(h.rate, 0.3))) end as hold, 0 as talk, case when w.shared then 3 else 0 end as keep, 0 as other
      from watched w join habit h on h.len = w.len
    union all select c.post_id, max(c.created_at), 0, 4, 0, 0 from public.comments c, since where c.author_id = p_user and c.created_at > since.t group by c.post_id
    union all select s.post_id, s.created_at, 0, 0, 2.5, 0 from public.post_saves s, since where s.user_id = p_user and s.created_at > since.t
    union all select l.post_id, l.created_at, 0, 0, 0, 0.5 from public.post_likes l, since where l.user_id = p_user and l.created_at > since.t
    union all select x.post_id, x.created_at, 0, 0, 0, -4 from public.discover_hidden_videos x, since where x.user_id = p_user and x.created_at > since.t
  ), video as (
    select p.topic, p.author_id, d.*, power(0.5, extract(epoch from now() - d.at) / 1814400) * (1 + power(0.5, extract(epoch from now() - d.at) / 7200)) as w
      from (select post_id, max(at) as at, sum(hold) as hold, sum(talk) as talk, sum(keep) as keep, sum(other) as other from did group by post_id) d
      join public.posts p on p.id = d.post_id where p.author_id is distinct from p_user
  ), proof as (
    select greatest(0, least(1, (count(*) - 5) / 15.0)) as n from video
  ), pulls as (
    select 'topic' as kind, topic as key, sum(w * (hold + talk + keep + other)) / (sum(w) + 4) as pull, sum(w * talk) as talk, sum(w * keep) as keep, sum(w * greatest(hold, 0)) as watch
      from video where topic is not null group by topic
    union all
    select 'creator', author_id::text, sum(w * (hold + talk + keep + other)) / (sum(w) + 3), sum(w * talk), sum(w * keep), sum(w * greatest(hold, 0))
      from video where author_id is not null group by author_id
  )
  select 'proof', null, n, null from proof
  union all
  select x.kind, x.key, round((x.pull * proof.n)::numeric, 4), case when x.talk > 0 and x.talk >= greatest(x.keep, x.watch) then 'talk' when x.keep > 0 and x.keep >= x.watch then 'keep' else 'watch' end
    from pulls x, proof;
$$;

-- Everything the caller chose, in the shape the app keeps on the phone. A name is only given for people still here.
create or replace function public.discover_choices()
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.discover_settings;
begin
  select * into s from public.discover_settings where user_id = me;
  return jsonb_build_object(
    'ai', coalesce(s.ai_made, true),
    'new', coalesce(s.new_creators, true),
    'gravity', public.gravity_on(me),
    'topics', coalesce((select jsonb_object_agg(topic, level) from public.discover_topics where user_id = me), '{}'),
    'creators', coalesce((select jsonb_agg(p.username order by h.created_at desc) from public.discover_hidden_creators h
                           join public.orbit_profiles p on p.id = h.creator_id where h.user_id = me), '[]'),
    'videos', coalesce((select jsonb_agg(post_id order by created_at desc) from public.discover_hidden_videos where user_id = me), '[]'));
end $$;

-- The same, with what Gravity has learned: how ready it is from 0 to 100, and the topics that pull most.
create or replace function public.my_discover()
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid(); mine jsonb;
begin
  if me is null then raise exception 'Sign in to keep your Discover choices'; end if;
  mine := public.discover_choices();
  if (mine->>'gravity')::boolean then
    select mine || jsonb_build_object('ready', coalesce(round(100 * max(pull) filter (where kind = 'proof')), 0),
        'pull', coalesce((array_agg(key order by pull desc) filter (where kind = 'topic' and pull > 0.2))[1:5], '{}'))
      into mine from public.gravity_of(me);
  end if;
  return mine;
end $$;

-- Applies choices in the order they were made, so a phone that was offline can send all of them at once, and sending
-- them twice changes nothing. One that no longer means anything, such as a deleted video, is passed over: it must
-- never hold up the ones behind it.
--   {"k":"topic","id":"music","v":0..3}  {"k":"creator","id":"name","v":0|1}  {"k":"video","id":"…","v":0|1}
--   {"k":"ai","v":0|1}  {"k":"new","v":0|1}  {"k":"reset"}
--   {"k":"gravity","v":0|1}  {"k":"forget"} drops everything Gravity learned. A reset leaves that alone.
create or replace function public.discover_choose(p_choices jsonb)
returns jsonb language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); c jsonb; kind text; key text; v int; who uuid;
begin
  if me is null then raise exception 'Sign in to keep your Discover choices'; end if;
  if jsonb_typeof(p_choices) is distinct from 'array' or jsonb_array_length(p_choices) > 200 then raise exception 'Those choices could not be read'; end if;
  -- One phone at a time, so two phones never leave half of each.
  insert into public.discover_settings (user_id) values (me) on conflict do nothing;
  perform 1 from public.discover_settings where user_id = me for update;
  for c in select value from jsonb_array_elements(p_choices) loop
    kind := c->>'k'; key := c->>'id';
    v := case when c->>'v' ~ '^[0-3]$' then (c->>'v')::int end;
    if kind = 'reset' then
      delete from public.discover_topics where user_id = me;
      delete from public.discover_hidden_creators where user_id = me;
      delete from public.discover_hidden_videos where user_id = me;
      update public.discover_settings set ai_made = true, new_creators = true, gravity = null where user_id = me;
    elsif kind = 'forget' then
      delete from public.gravity_watches where user_id = me;
      update public.discover_settings set learns_from = clock_timestamp() where user_id = me;
    elsif v is null then continue;
    elsif kind = 'ai' then update public.discover_settings set ai_made = v > 0 where user_id = me;
    elsif kind = 'new' then update public.discover_settings set new_creators = v > 0 where user_id = me;
    elsif kind = 'gravity' then
      -- Switched off, it doesn't keep what it no longer uses.
      update public.discover_settings set gravity = v > 0, learns_from = case when v = 0 then clock_timestamp() else learns_from end where user_id = me;
      if v = 0 then delete from public.gravity_watches where user_id = me; end if;
    elsif kind = 'topic' and public.known_topic(key) is not null then
      if v = 2 then delete from public.discover_topics where user_id = me and topic = key;
      else insert into public.discover_topics values (me, key, v) on conflict (user_id, topic) do update set level = excluded.level;
      end if;
    elsif kind = 'creator' then
      who := public.id_of_handle(key);
      if who is null or who = me then continue; end if;
      if v = 0 then delete from public.discover_hidden_creators where user_id = me and creator_id = who;
      else insert into public.discover_hidden_creators (user_id, creator_id) values (me, who) on conflict do nothing;
      end if;
    elsif kind = 'video' then
      who := public.uuid_or_null(key);
      if v = 0 then delete from public.discover_hidden_videos where user_id = me and post_id = who;
      elsif exists (select 1 from public.posts where id = who) then
        insert into public.discover_hidden_videos (user_id, post_id) values (me, who) on conflict do nothing;
      end if;
    end if;
  end loop;
  -- Far more than anyone chooses by hand. The oldest go first.
  delete from public.discover_hidden_creators h where h.user_id = me and h.creator_id in
    (select creator_id from public.discover_hidden_creators where user_id = me order by created_at desc offset 1000);
  delete from public.discover_hidden_videos h where h.user_id = me and h.post_id in
    (select post_id from public.discover_hidden_videos where user_id = me order by created_at desc offset 2000);
  return public.my_discover();
end $$;

-- The next videos for Discover, each with the reason it was picked. The reason is what the picking really used, never
-- a guess made afterwards.
--   p_seen     what the phone already has, in order. It says what comes next, so nothing is kept between calls.
--   p_choices  the choices of someone signed out, in the shape of my_discover(). An account's own are used instead.
--   p_session  what record_video_view was given by someone signed out.
-- How it picks:
--   1. What was turned off is removed first: topics on Never, creators, single videos, and AI-made when that is off.
--   2. Videos they haven't watched come before ones they have.
--   3. Topics take turns by level: Less 1, Normal 3, More 7. With Gravity on, Normal moves between 1 and 7.5 by how much
--      the topic pulls them. What somebody chose themselves always wins, and no topic ever sinks out of sight.
--      Never the same topic twice in a row while another is waiting. Videos without a topic share one turn.
--   4. Every fifth place goes to a new creator, unless that is off.
--   5. Inside a topic the newest goes first, and someone they follow counts as three days newer.
--      With Gravity on, so do creators who hold them, by up to four days.
--      Each step of reach a video has earned counts as two days newer, and having slowed down as three days older.
--   6. A video that is being promoted here says so whenever it comes up, also by itself, and is then not counted as reached
--      by the launch. While it is out, its maker and people under 18 aren't shown it here.
create or replace function public.discover_feed(p_limit int default 12, p_seen uuid[] default '{}', p_choices jsonb default null, p_session text default null)
returns table (post public.posts, reason text) language plpgsql stable security definer set search_path = public as $$
declare
  me uuid := auth.uid(); ch jsonb; ai boolean; fresh_on boolean; seen uuid[] := coalesce(p_seen, '{}'); n int;
  never text[]; no_creators uuid[]; no_videos uuid[];
  ids uuid[]; authors uuid[]; grps int[]; tiers int[]; fresh boolean[]; follows boolean[]; used boolean[];
  names text[]; weights numeric[]; levels text[]; whys text[]; near boolean[]; grav boolean; pulls jsonb; creators jsonb; credit numeric[]; waiting boolean[];
  last_grp int; last_author uuid; tier int; total numeric; turn boolean; g int; best int; pick int; i int; k int; cnt int;
  here text := public.my_country(); sent uuid[];
begin
  n := greatest(1, least(coalesce(p_limit, 12), 30));
  sent := array(select l.post_id from public.launches l where l.state = 'run' and l.ends_at > now() and (l.reach = 'all' or l.country = here));
  if cardinality(seen) > 1000 then seen := seen[cardinality(seen) - 999:]; end if;
  if me is not null then ch := public.discover_choices();
  elsif jsonb_typeof(p_choices) = 'object' and pg_column_size(p_choices) < 200000 then ch := p_choices;
  else ch := '{}'; end if;
  ai := coalesce(ch->>'ai', 'true') <> 'false';
  fresh_on := coalesce(ch->>'new', 'true') <> 'false';
  never := array(select key from jsonb_each_text(case when jsonb_typeof(ch->'topics') = 'object' then ch->'topics' else '{}' end) where value = '0');
  if me is not null then
    no_creators := array(select creator_id from public.discover_hidden_creators where user_id = me);
    no_videos := array(select post_id from public.discover_hidden_videos where user_id = me);
  else
    no_creators := array(select id from public.orbit_profiles where lower(username) in
      (select lower(x) from jsonb_array_elements_text(case when jsonb_typeof(ch->'creators') = 'array' then ch->'creators' else '[]' end) x));
    no_videos := array(select public.uuid_or_null(x) from jsonb_array_elements_text(case when jsonb_typeof(ch->'videos') = 'array' then ch->'videos' else '[]' end) x
      where public.uuid_or_null(x) is not null);
  end if;

  grav := me is not null and (ch->>'gravity')::boolean;
  if grav then
    select coalesce(jsonb_object_agg(q.key, jsonb_build_array(q.pull, q.why)) filter (where q.kind = 'topic'), '{}'), coalesce(jsonb_object_agg(q.key, q.pull) filter (where q.kind = 'creator'), '{}')
      into pulls, creators from public.gravity_of(me) q;
  end if;

  -- Everything that could come next, best first inside each topic. Watched ones are looked for separately, so
  -- somebody who watches a lot still reaches what they haven't seen further back.
  with allowed as not materialized (
    select p.id, p.author_id, p.topic, p.created_at,
           exists (select 1 from public.video_views v where v.post_id = p.id
             and case when me is not null then v.viewer_id = me else v.viewer_id is null and v.session_key = p_session end) as watched
      from public.posts p
     where p.status = 'published' and p.moderation_status = 'published' and coalesce(p.visibility, 'public') = 'public'
       and (ai or not p.ai_made)
       and (p.topic is null or p.topic <> all (never))
       and (p.author_id is null or p.author_id <> all (no_creators))
       and p.id <> all (no_videos) and p.id <> all (seen)
       and (p.id <> all (sent) or me is null or (p.author_id is distinct from me and public.age_group(me) is not distinct from 'adult'))
  ), open as materialized (
    (select * from allowed where not watched order by created_at desc limit 600)
    union all
    (select * from allowed where watched order by created_at desc limit 200)
  ), who as materialized (
    select a.author_id, public.can_view_author(a.author_id) as ok, public.is_following(me, a.author_id) as followed,
           case when grav then greatest(-4, least(4, 1.5 * coalesce((creators->>a.author_id::text)::numeric, 0))) else 0 end as closer,
           -- New: first posted in the last 60 days, and all their videos together have fewer than 500 views.
           coalesce(me <> a.author_id, true) and a.author_id is not null and (select min(q.created_at) > now() - interval '60 days' and sum(q.view_count) < 500
              from public.posts q where q.author_id = a.author_id and q.status = 'published') as is_new
      from (select distinct author_id from open) a
  ), ranked as (
    select o.id, o.author_id, coalesce(o.topic, '') as topic, w.is_new, w.followed, w.closer,
           case when o.watched then 1 else 0 end as tier,
           o.created_at + case when w.followed then interval '3 days' else interval '0' end
             + make_interval(secs => (86400 * (w.closer + case when c.post_id is null then 0 else 2 * (c.step - 1) - case when c.state = 'slowed' then 3 else 0 end end))::float8) as at
      from open o join who w on w.author_id is not distinct from o.author_id left join public.post_reach c on c.post_id = o.id where w.ok
  ), topics as (
    select topic, row_number() over (order by max(at) desc, topic)::int as g from ranked group by topic
  )
  select array_agg(r.id order by r.at desc, r.id), array_agg(r.author_id order by r.at desc, r.id), array_agg(t.g order by r.at desc, r.id),
         array_agg(r.tier order by r.at desc, r.id), array_agg(coalesce(r.is_new, false) order by r.at desc, r.id),
         array_agg(coalesce(r.followed, false) order by r.at desc, r.id), array_agg(r.closer > 0.75 order by r.at desc, r.id), array_agg(false),
         (select array_agg(topic order by topics.g) from topics)
    into ids, authors, grps, tiers, fresh, follows, near, used, names
    from ranked r join topics t on t.topic = r.topic;
  if ids is null then return; end if;

  levels := array(select coalesce(ch->'topics'->>x.topic, '2') from unnest(names) with ordinality x(topic, g) order by x.g);
  weights := array(select case levels[x.g] when '1' then 1 when '3' then 7
      else 3 * case when grav then greatest(0.35, least(2.5, exp(0.9 * coalesce((pulls->x.topic->>0)::numeric, 0)))) else 1 end end
    from unnest(names) with ordinality x(topic, g) order by x.g);
  -- Only a pull people would notice is given as a reason.
  whys := array(select case when grav and levels[x.g] = '2' and weights[x.g] >= 3.6 then pulls->x.topic->>1 end from unnest(names) with ordinality x(topic, g) order by x.g);
  -- Picks up the turns where the last page left them, or a topic on Less would never reach its turn. Held within one
  -- round, so a topic that has just been turned up doesn't then fill the whole feed.
  select sum(w) into total from unnest(weights) w;
  credit := array(select greatest(-total, least(total, weights[x.g] * cardinality(seen) - total * (select count(*) from public.posts p where p.id = any (seen) and coalesce(p.topic, '') = x.topic)))
    from unnest(names) with ordinality x(topic, g) order by x.g);
  select array_position(names, coalesce(p.topic, '')), p.author_id into last_grp, last_author from public.posts p where p.id = seen[cardinality(seen)];

  for k in 0 .. n - 1 loop
    select min(u.t) into tier from unnest(tiers, used) u(t, done) where not u.done;
    exit when tier is null;
    turn := fresh_on and (cardinality(seen) + k) % 5 = 3 and exists (select 1 from unnest(tiers, used, fresh) u(t, done, f) where not u.done and u.t = tier and u.f);
    waiting := array_fill(false, array[cardinality(names)]);
    for i in 1 .. cardinality(ids) loop
      if not used[i] and tiers[i] = tier and (not turn or fresh[i]) then waiting[grps[i]] := true; end if;
    end loop;
    select count(*) filter (where w), sum(weights[o]) filter (where w) into cnt, total from unnest(waiting) with ordinality u(w, o);
    best := null;
    for g in 1 .. cardinality(names) loop
      if not waiting[g] then continue; end if;
      credit[g] := credit[g] + weights[g];
      if g = last_grp and names[g] <> '' and cnt > 1 then continue; end if;
      if best is null or credit[g] > credit[best] then best := g; end if;
    end loop;
    credit[best] := credit[best] - total;
    -- The best one by somebody else than the last, or simply the best.
    pick := null;
    for i in 1 .. cardinality(ids) loop
      if used[i] or tiers[i] <> tier or grps[i] <> best or (turn and not fresh[i]) then continue; end if;
      if pick is null then pick := i; end if;
      if authors[i] is distinct from last_author then pick := i; exit; end if;
    end loop;
    used[pick] := true; last_grp := best; last_author := authors[pick];
    select p.* into post from public.posts p where p.id = ids[pick];
    reason := case
      when ids[pick] = any (sent) then 'launch'
      when me = authors[pick] then 'yours'
      when tier = 1 then 'again'
      when turn then 'new'
      when levels[best] = '3' then 'more'
      when follows[pick] then 'follow'
      when levels[best] = '1' then 'less'
      when whys[best] is not null then whys[best]
      when near[pick] then 'creator'
      when names[best] <> '' then 'topic'
      else 'latest' end;
    return next;
  end loop;
end $$;

-- ───────────── Launches (Promote) ─────────────

-- A maker sends one of their videos further than it went by itself. It is free, so nothing here knows about money.
-- A reviewer looks at each launch first. Then, for 1 to 7 days, it gets a place in other people's Discover, always marked.
-- The app asks for these with launches_next and never gets them from discover_feed, so an app from before launches, which
-- would show one without its mark, never shows one at all.
create table if not exists public.launches (
  id         uuid primary key default gen_random_uuid(),
  post_id    uuid not null references public.posts(id) on delete cascade,
  owner_id   uuid not null references public.orbit_profiles(id) on delete cascade,
  goal       text not null default 'views' check (goal in ('views', 'visits', 'follows')),   -- the button it carries, and what is counted first
  reach      text not null default 'all' check (reach in ('country', 'all')),
  country    text check (country ~ '^[A-Z]{2}$'),
  days       int  not null check (days between 1 and 7),
  state      text not null default 'check' check (state in ('check', 'run', 'done', 'stopped', 'refused')),
  why        text,                    -- stopped: 'owner' or 'video'. refused: the rule
  note       text not null default '' check (char_length(note) <= 500),
  shown      int  not null default 0, -- only for taking turns. What the maker sees is counted from launch_views
  created_at timestamptz not null default now(),
  starts_at  timestamptz,
  ends_at    timestamptz,
  ended_at   timestamptz,
  decided_by uuid references public.orbit_profiles(id) on delete set null,
  check (reach = 'all' or country is not null)
);
create unique index if not exists launches_once_idx on public.launches (post_id) where state in ('check', 'run');
create index if not exists launches_open_idx on public.launches (state, ends_at) where state in ('check', 'run');
create index if not exists launches_owner_idx on public.launches (owner_id, created_at desc);

-- Who a launch reached. Once per person, and it goes with their account.
create table if not exists public.launch_views (
  launch_id  uuid not null references public.launches(id) on delete cascade,
  viewer_id  uuid not null references public.orbit_profiles(id) on delete cascade,
  seen_at    timestamptz not null default now(),
  visited_at timestamptz,
  primary key (launch_id, viewer_id)
);
create index if not exists launch_views_viewer_idx on public.launch_views (viewer_id, seen_at desc);
create index if not exists video_views_viewer_idx on public.video_views (viewer_id, viewed_at desc);

-- Countries are only ever added up. Which one a person was in is not kept anywhere.
create table if not exists public.launch_places (
  launch_id uuid not null references public.launches(id) on delete cascade,
  country   text not null,            -- empty when it isn't known
  people    int  not null default 0,
  primary key (launch_id, country)
);
create table if not exists public.discover_days (
  day     date not null,
  country text not null,
  people  int  not null default 0,
  primary key (day, country)
);
-- The last day somebody opened Discover in an app that can show a launch. It is how Orbit knows how many it can reach.
create table if not exists public.discover_people (
  user_id  uuid primary key references public.orbit_profiles(id) on delete cascade,
  last_day date not null default current_date
);
create index if not exists discover_people_day_idx on public.discover_people (last_day);
alter table public.launches enable row level security;
alter table public.launch_views enable row level security;
alter table public.launch_places enable row level security;
alter table public.discover_days enable row level security;
alter table public.discover_people enable row level security;
revoke all on public.launches, public.launch_views, public.launch_places, public.discover_days, public.discover_people from anon, authenticated, public;

-- The country this request came from, as the network in front of the server says. Null when it doesn't say.
create or replace function public.my_country()
returns text language plpgsql stable set search_path = public as $$
declare c text;
begin
  c := upper(nullif(current_setting('request.headers', true), '')::jsonb ->> 'cf-ipcountry');
  return case when c ~ '^[A-Z]{2}$' and c <> 'XX' then c end;
exception when others then return null;
end $$;

-- What stands between a video and a launch, or null. The app has words for each. These two are views, so the database can
-- work through thousands of people or launches in one go. Only the functions below read them.
create or replace view public.launch_doors as
  select p.id, case
    when p.author_id is null or coalesce(p.status, 'published') <> 'published' then 'gone'
    when coalesce(p.moderation_status, 'published') <> 'published' then 'removed'
    when public.age_group_on(b.born, current_date) is distinct from 'adult' then 'age'
    when exists (select 1 from public.moderation_actions m where m.subject_id = p.author_id and m.action = 'suspend' and m.until_at > now()
                    and m.appeal_status is distinct from 'overturned') then 'paused'
    when coalesce(s.private_account, false) then 'private'
    when coalesce(p.visibility, 'public') <> 'public' then 'friends' end as shut
    from public.posts p left join public.birth_dates b on b.user_id = p.author_id left join public.user_privacy_settings s on s.user_id = p.author_id;
create or replace function public.launch_blocked(p_post uuid)
returns text language sql stable security definer set search_path = public as $$
  select coalesce((select coalesce(shut, '') from public.launch_doors where id = p_post), 'gone');
$$;

-- Who a video may be put in front of: everything they chose in Discover holds here too, and nobody gets a video they have
-- already watched.
create or replace view public.launch_people as
  select p.id as post_id, d.user_id, d.last_day
    from public.posts p cross join public.discover_people d join public.birth_dates b on b.user_id = d.user_id
   where public.age_group_on(b.born, current_date) = 'adult' and d.user_id <> p.author_id
     and not exists (select 1 from public.blocks k where k.blocker_id = d.user_id and k.blocked_id = p.author_id)
     and not exists (select 1 from public.blocks k where k.blocked_id = d.user_id and k.blocker_id = p.author_id)
     and not exists (select 1 from public.discover_hidden_creators h where h.user_id = d.user_id and h.creator_id = p.author_id)
     and not exists (select 1 from public.discover_hidden_videos h where h.user_id = d.user_id and h.post_id = p.id)
     and not exists (select 1 from public.discover_topics t where t.user_id = d.user_id and t.topic = p.topic and t.level = 0)
     and not exists (select 1 from public.discover_settings s where s.user_id = d.user_id and p.ai_made and not s.ai_made)
     and not exists (select 1 from public.video_views v where v.post_id = p.id and v.viewer_id = d.user_id);
revoke all on public.launch_doors, public.launch_people from anon, authenticated, public;

-- "Track day", or "Your video" when it has no words.
create or replace function public.launch_name(p public.posts)
returns text language sql immutable set search_path = public as $$
  select case when trim(coalesce(p.caption, '')) = '' then 'Your video'
              else '"' || case when char_length(trim(p.caption)) > 40 then rtrim(left(trim(p.caption), 39)) || '…' else trim(p.caption) end || '"' end;
$$;

-- Ends what is over, and what may no longer be shown because the video was hidden or taken down. Called by the functions
-- below, so it needs no timer. A row somebody else is ending is left to them.
create or replace function public.launches_sweep()
returns void language plpgsql security definer set search_path = public as $$
declare l record; n int;
begin
  for l in
    select x.id, x.owner_id, x.post_id, x.ends_at, x.state, public.launch_name(p) as name
      from public.launches x join public.posts p on p.id = x.post_id join public.launch_doors d on d.id = x.post_id
     where x.state in ('check', 'run') and ((x.state = 'run' and x.ends_at <= now()) or d.shut is not null)
       for update of x skip locked
  loop
    if l.state = 'run' and l.ends_at <= now() then
      update public.launches set state = 'done', ended_at = l.ends_at where id = l.id;
      select count(*) into n from public.launch_views where launch_id = l.id;
      perform public.notify_system(l.owner_id, 'launch', l.name || ' has finished. ' ||
        case n when 0 then 'It reached nobody new this time.' when 1 then 'It reached 1 more person.' else 'It reached ' || n || ' more people.' end, l.post_id);
    else
      update public.launches set state = 'stopped', why = 'video', ended_at = now() where id = l.id;
    end if;
  end loop;
end $$;

-- What a launch of this video could do, counted and never guessed: how many people who would be shown it came to Discover
-- in the last 1, 2 … 7 days. `here` is the same for the maker's own country, from the share of visits that came from there.
create or replace function public.launch_options(p_post uuid)
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid(); p public.posts; c text := public.my_country(); anyone int[]; near int[];
begin
  if me is null then raise exception 'Sign in to promote a video'; end if;
  select * into p from public.posts where id = p_post and author_id = me;
  if p.id is null then raise exception 'You can only promote your own videos'; end if;
  with who as materialized (
    select w.last_day from public.launch_people w where w.post_id = p.id and w.last_day > current_date - 7
  ), days as (
    select n, (select count(*) from who where last_day > current_date - n)::int as came,
           (select sum(v.people) filter (where v.country = c)::numeric / nullif(sum(v.people), 0) from public.discover_days v where v.day > current_date - n) as share
      from generate_series(1, 7) n
  )
  select array_agg(d.came order by n), case when c is not null then array_agg(round(d.came * coalesce(d.share, 0))::int order by n) end
    into anyone, near from days d;
  return jsonb_build_object('blocked', nullif(public.launch_blocked(p.id), ''), 'country', c, 'people', anyone, 'here', near,
    'busy', (select count(*) from public.launches where owner_id = me and state in ('check', 'run')),
    'on', (select id from public.launches where post_id = p.id and state in ('check', 'run')));
end $$;

create or replace function public.launch_start(p_post uuid, p_days int, p_reach text default 'all', p_goal text default 'views')
returns public.launches language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); p public.posts; l public.launches; c text := public.my_country(); stop text;
begin
  if me is null then raise exception 'Sign in to promote a video'; end if;
  -- One at a time for each person, or two taps at once could both be counted as the last one allowed.
  perform 1 from public.orbit_profiles where id = me for update;
  perform public.launches_sweep();
  select * into p from public.posts where id = p_post and author_id = me;
  if p.id is null then raise exception 'You can only promote your own videos'; end if;
  -- Asked twice, because the first answer got lost on the way.
  select * into l from public.launches where post_id = p.id and state in ('check', 'run');
  if l.id is not null then return l; end if;
  stop := public.launch_blocked(p.id);
  if stop <> '' then
    raise exception '%', case stop
      when 'age' then 'Promote is for people 18 and over.'
      when 'paused' then 'Your account is paused. See Account standing in Settings.'
      when 'private' then 'Your account is private, so only followers could see it. Make it public to promote a video.'
      when 'friends' then 'Only the people you chose can see this video. Make it public first.'
      else 'This video can''t be promoted.' end;
  end if;
  if coalesce(p_days, 0) not between 1 and 7 then raise exception 'Choose 1 to 7 days.'; end if;
  if p_reach is null or p_reach not in ('country', 'all') or p_goal is null or p_goal not in ('views', 'visits', 'follows') then raise exception 'That can''t be chosen.'; end if;
  if p_reach = 'country' and c is null then raise exception 'Orbit can''t tell which country you are in. Choose Everywhere.'; end if;
  if (select count(*) from public.launches where owner_id = me and state in ('check', 'run')) >= 2 then
    raise exception 'Two of your videos are already out. Wait for one to finish.';
  end if;
  if (select count(*) from public.launches where owner_id = me and created_at > now() - interval '7 days') >= 5 then
    raise exception 'You have promoted five videos this week. Try again in a few days.';
  end if;
  insert into public.launches (post_id, owner_id, goal, reach, country, days)
  values (p.id, me, p_goal, p_reach, case when p_reach = 'country' then c end, p_days) returning * into l;
  return l;
end $$;

create or replace function public.launch_stop(p_launch uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'Sign in'; end if;
  update public.launches set state = 'stopped', why = 'owner', ended_at = now()
   where id = p_launch and owner_id = auth.uid() and state in ('check', 'run');
end $$;

-- Up to two launched videos for this person's Discover, or none. No more than one in ten of what they watch in a day, and
-- each launch once. Whoever has been shown least for the time it has been out goes first, so nobody is left behind.
create or replace function public.launches_next(p_seen uuid[] default '{}')
returns table (post public.posts, launch uuid, goal text) language plpgsql security definer set search_path = public set jit = off as $$
declare me uuid := auth.uid(); c text := public.my_country(); n int; seen uuid[] := coalesce(p_seen, '{}');
begin
  if me is null or public.age_group(me) is distinct from 'adult' then return; end if;
  insert into public.discover_people as d (user_id) values (me)
    on conflict (user_id) do update set last_day = current_date where d.last_day < current_date;
  if found then
    insert into public.discover_days as d values (current_date, coalesce(c, ''), 1) on conflict (day, country) do update set people = d.people + 1;
    delete from public.discover_days where day < current_date - 30;
  end if;
  perform public.launches_sweep();
  n := least(2, ((select count(*) from public.video_views v where v.viewer_id = me and v.viewed_at > now() - interval '1 day') + 10) / 10
              - (select count(*) from public.launch_views v where v.viewer_id = me and v.seen_at > now() - interval '1 day'));
  if n <= 0 then return; end if;
  if cardinality(seen) > 1000 then seen := seen[cardinality(seen) - 999:]; end if;
  return query
    select p, l.id, l.goal from public.launches l join public.posts p on p.id = l.post_id join public.launch_people w on w.post_id = p.id and w.user_id = me
     where l.state = 'run' and l.ends_at > now() and (l.reach = 'all' or l.country = c)
       and p.id <> all (seen)
       and not exists (select 1 from public.launch_views v where v.launch_id = l.id and v.viewer_id = me)
       and not (l.goal = 'follows' and public.is_following(me, p.author_id)) -- nobody is asked to follow somebody they follow
       -- Held back while a reviewer has something serious, or something several people said, still to look at.
       and not exists (select 1 from public.reports r where r.target_kind = 'video' and r.target_id = p.id and r.status = 'open'
                        having bool_or(r.reason = 'minor_safety') or count(*) >= 3)
     order by l.shown / greatest(extract(epoch from now() - l.starts_at) / 3600, 1), random()
     limit n;
end $$;

-- 'seen' once it has been watched for two seconds, and 'visit' when they went on to the maker's profile. Counted once.
create or replace function public.launch_did(p_launch uuid, p_what text default 'seen')
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); l public.launches; c text := public.my_country();
begin
  if me is null then return; end if;
  if p_what = 'visit' then
    update public.launch_views set visited_at = now() where launch_id = p_launch and viewer_id = me and visited_at is null and seen_at > now() - interval '1 day';
    return;
  end if;
  -- One that was on the screen as it ended still counts.
  select * into l from public.launches where id = p_launch and state in ('run', 'done') and ends_at > now() - interval '1 hour';
  if l.id is null or l.owner_id = me or public.age_group(me) is distinct from 'adult' or not public.can_view_post(l.post_id)
     or (l.reach = 'country' and l.country is distinct from c) then return; end if;
  insert into public.launch_views (launch_id, viewer_id) values (l.id, me) on conflict do nothing;
  if not found then return; end if;
  update public.launches set shown = shown + 1 where id = l.id;
  insert into public.launch_places as p values (l.id, coalesce(c, ''), 1) on conflict (launch_id, country) do update set people = p.people + 1;
end $$;

-- A maker's launches with what came of them, newest first. One taken back before it started is as if it never was.
-- Without jit = off Postgres spends 700 ms compiling what then runs in 20.
create or replace function public.my_launches()
returns table (launch jsonb, post public.posts) language plpgsql security definer set search_path = public set jit = off as $$
declare me uuid := auth.uid();
begin
  if me is null then raise exception 'Sign in to see your launches'; end if;
  perform public.launches_sweep();
  return query
    select jsonb_build_object('id', l.id, 'state', l.state, 'why', l.why, 'note', l.note, 'goal', l.goal, 'reach', l.reach, 'country', l.country,
             'days', l.days, 'day', d.day, 'created_at', l.created_at, 'starts_at', l.starts_at, 'ends_at', l.ends_at, 'ended_at', l.ended_at,
             'people', v.people, 'visits', v.visits,
             -- Somebody who followed or liked within a day of being shown it. Whoever unfollows again no longer counts.
             'follows', (select count(*) from public.launch_views x join public.follows f on f.follower_id = x.viewer_id and f.followed_id = me
                          where x.launch_id = l.id and f.created_at between x.seen_at - interval '1 minute' and x.seen_at + interval '1 day'),
             'likes', (select count(*) from public.launch_views x join public.post_likes k on k.user_id = x.viewer_id and k.post_id = l.post_id
                        where x.launch_id = l.id and k.created_at between x.seen_at - interval '1 minute' and x.seen_at + interval '1 day'),
             'by_day', (select coalesce(jsonb_agg((select count(*) from public.launch_views x where x.launch_id = l.id
                          and x.seen_at >= l.starts_at + make_interval(days => i - 1) and (x.seen_at < l.starts_at + make_interval(days => i) or i = d.day)) order by i), '[]') from generate_series(1, d.day) i),
             -- What the video did by itself on those same days.
             'own_by_day', (select coalesce(jsonb_agg((select count(*) from public.video_views w where w.post_id = l.post_id
                              and w.viewed_at >= l.starts_at + make_interval(days => i - 1) and w.viewed_at < least(l.starts_at + make_interval(days => i), coalesce(l.ended_at, now()))
                              and not exists (select 1 from public.launch_views x where x.launch_id = l.id and x.viewer_id = w.viewer_id
                                               and w.viewed_at between x.seen_at - interval '5 minutes' and x.seen_at + interval '5 minutes')) order by i), '[]') from generate_series(1, d.day) i),
             -- A country is only named once three people were reached there.
             'places', (select coalesce(jsonb_agg(jsonb_build_object('c', q.c, 'n', q.n) order by q.c is null, q.n desc, q.c), '[]') from (
                         select case when country <> '' and people >= 3 then country end as c, sum(people) as n from public.launch_places where launch_id = l.id group by 1) q)),
           p
      from public.launches l join public.posts p on p.id = l.post_id
     cross join lateral (select case when l.starts_at is null then 0 else
         least(l.days, greatest(1, ceil(extract(epoch from coalesce(l.ended_at, now()) - l.starts_at) / 86400)::int)) end as day) d
     cross join lateral (select count(*) as people, count(x.visited_at) as visits from public.launch_views x where x.launch_id = l.id) v
     where l.owner_id = me and not (l.state = 'stopped' and l.starts_at is null and l.why = 'owner')
     order by l.created_at desc limit 50;
end $$;

-- Waiting for a reviewer, oldest first.
create or replace function public.launch_queue(p_limit int default 50)
returns table (launch jsonb, post public.posts) language plpgsql security definer set search_path = public as $$
begin
  if not public.is_staff() then raise exception 'Reviewers only'; end if;
  perform public.launches_sweep();
  return query
    select jsonb_build_object('id', l.id, 'goal', l.goal, 'reach', l.reach, 'country', l.country, 'days', l.days, 'created_at', l.created_at,
             'reports', (select count(*) from public.reports r where r.target_kind = 'video' and r.target_id = p.id and r.status = 'open'),
             'past_actions', (select count(*) from public.moderation_actions m where m.subject_id = l.owner_id and m.action <> 'age' and m.appeal_status is distinct from 'overturned')), p
      from public.launches l join public.posts p on p.id = l.post_id
     where l.state = 'check' order by l.created_at limit greatest(1, least(coalesce(p_limit, 50), 100));
end $$;

-- Saying no to a launch is not a penalty: the video stays where it is, and nothing is written against the account.
create or replace function public.launch_decide(p_launch uuid, p_ok boolean, p_rule text default 'other', p_note text default '')
returns void language plpgsql security definer set search_path = public as $$
declare l public.launches; p public.posts;
begin
  if not public.is_staff() then raise exception 'Reviewers only'; end if;
  if p_ok is null then raise exception 'Choose yes or no'; end if;
  select * into l from public.launches where id = p_launch and state = 'check' for update;
  if l.id is null then raise exception 'Someone already decided this'; end if;
  select * into p from public.posts where id = l.post_id;
  if p_ok then
    if public.launch_blocked(p.id) <> '' then raise exception 'This video can no longer be promoted'; end if;
    update public.launches set state = 'run', starts_at = now(), ends_at = now() + make_interval(days => l.days), decided_by = auth.uid() where id = l.id;
    perform public.notify_system(l.owner_id, 'launch', public.launch_name(p) || ' is on its way. It is out for ' || case l.days when 1 then '1 day.' else l.days || ' days.' end, p.id);
  else
    update public.launches set state = 'refused', why = left(coalesce(nullif(trim(p_rule), ''), 'other'), 40), note = left(trim(coalesce(p_note, '')), 500), ended_at = now(), decided_by = auth.uid() where id = l.id;
    perform public.notify_system(l.owner_id, 'launch', public.launch_name(p) || ' was not promoted. See why in Promote.', p.id);
  end if;
end $$;

-- ───────────── Reach ─────────────
-- How far a video travels. Reach decides how many people it goes to, Gravity which ones.
--   1. A video goes to 20 people first. When they answer well it goes to 100, then 500, then 2500, then to anyone. When
--      they don't, it slows down. It is never taken out.
--   2. Only signed-in people who watched it count, each of them once: comment 4, share 3, save 2.5, like 0.5, and minus 4
--      for "Not interested", which stops a video when one in five say it. Watching counts up to 2.75 either way, against what is usual for that length.
--   3. Its maker doesn't count, nor people a launch brought: reach is earned, never bought.
--   4. A few people prove little, so every number starts from what videos on Orbit usually get and moves away from it slowly.
create table if not exists public.post_reach (
  post_id    uuid primary key references public.posts(id) on delete cascade,
  step       smallint not null default 1 check (step between 1 and 5),
  state      text not null default 'start' check (state in ('start', 'growing', 'slowed', 'wide')),
  viewers    int not null default 0,
  quality    numeric not null default 0,
  why        text,
  counted_at timestamptz not null default now()
);
create index if not exists post_reach_known_idx on public.post_reach (counted_at desc) where viewers >= 20;

-- What videos usually get. Until there are ten to learn it from, a careful guess.
create or replace function public.reach_usual()
returns numeric language sql stable security definer set search_path = public as $$
  select case when count(*) >= 10 then greatest(0.1, least(1.5, avg(quality))) else 0.25 end
    from (select quality from public.post_reach where viewers >= 20 and counted_at > now() - interval '60 days' order by counted_at desc limit 500) x;
$$;

-- What the people a video found by itself did. held is how long they watched against what is usual for its length, from
-- -1 to 1, and part how much of it on average. Both are null below five people, so nobody's own watching can be read.
create or replace function public.reach_facts(p_post uuid)
returns table (viewers int, talked int, shared int, saved int, liked int, unwanted int, watchers int, held numeric, part numeric)
language sql stable security definer set search_path = public as $$
  with p as (select * from public.posts where id = p_post),
  who as (
    select distinct v.viewer_id as id from public.video_views v, p
     where v.post_id = p.id and v.viewer_id is not null and v.viewer_id is distinct from p.author_id
       and not exists (select 1 from public.launch_views x join public.launches l on l.id = x.launch_id where l.post_id = p.id and x.viewer_id = v.viewer_id)
  ), watch as (
    select least(g.watched_ms::numeric / greatest(coalesce(p.duration_ms, 60000), 1000), 2) as rate, u.usual
      from public.gravity_watches g join who on who.id = g.user_id, p,
           lateral (select (array[0.9, 0.75, 0.55, 0.4, 0.25])[width_bucket(coalesce(p.duration_ms, 60000), array[10000, 20000, 45000, 90000]) + 1] as usual) u
     where g.post_id = p.id and g.counts
  )
  select (select count(*) from who)::int,
         (select count(distinct c.author_id) from public.comments c join who on who.id = c.author_id where c.post_id = p_post and not c.hidden)::int,
         (select count(*) from public.post_shares s join who on who.id = s.user_id where s.post_id = p_post)::int,
         (select count(*) from public.post_saves s join who on who.id = s.user_id where s.post_id = p_post)::int,
         (select count(*) from public.post_likes l join who on who.id = l.user_id where l.post_id = p_post)::int,
         (select count(*) from public.discover_hidden_videos h join who on who.id = h.user_id where h.post_id = p_post)::int,
         count(*)::int,
         case when count(*) >= 5 then sum(greatest(-1, least(1, (rate - usual) / usual))) / (count(*) + 10) end,
         case when count(*) >= 5 then avg(least(rate, 1)) end
    from watch;
$$;

create or replace function public.reach_count(p_post uuid)
returns void language plpgsql security definer set search_path = public as $$
declare f record; usual numeric := public.reach_usual(); q numeric; at_step int := 1; st text := 'start'; reason text;
  sizes int[] := array[20, 100, 500, 2500]; bars numeric[] := array[1, 1.1, 1.2, 1.3];
begin
  select * into f from public.reach_facts(p_post);
  q := (4 * f.talked + 3 * f.shared + 2.5 * f.saved + 0.5 * f.liked - 4 * f.unwanted + usual * 15) / (f.viewers + 15) + 2.75 * coalesce(f.held, 0);
  for i in 1 .. 4 loop
    exit when f.viewers < sizes[i];
    if q < usual * bars[i] or f.unwanted > f.viewers / 5.0 then st := 'slowed'; exit; end if;
    at_step := i + 1; st := case when i = 4 then 'wide' else 'growing' end;
  end loop;
  -- What did most of it, in the words the app knows.
  reason := case
    when st = 'start' then 'early'
    when st = 'slowed' then case when f.unwanted > f.viewers / 5.0 then 'unwanted' when coalesce(f.held, 0) < -0.05 then 'left' else 'quiet' end
    else (select k from (values ('talk', 4.0 * f.talked / f.viewers), ('share', 3.0 * f.shared / f.viewers), ('watch', 2.75 * coalesce(f.held, 0)), ('save', 2.5 * f.saved / f.viewers), ('like', 0.5 * f.liked / f.viewers)) x(k, n) order by n desc limit 1) end;
  insert into public.post_reach (post_id, step, state, viewers, quality, why, counted_at) values (p_post, at_step, st, f.viewers, round(q, 4), reason, now())
  on conflict (post_id) do update set step = excluded.step, state = excluded.state, viewers = excluded.viewers, quality = excluded.quality, why = excluded.why, counted_at = now();
end $$;

-- Counts again when the last count is old: ten minutes, and longer the more people there are, so a video everybody
-- watches at once is not counted by each of them. Whoever comes first does it.
create or replace function public.reach_touch(p_post uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  insert into public.post_reach as r (post_id) values (p_post)
  on conflict (post_id) do update set counted_at = now() where r.counted_at < now() - interval '10 minutes' * greatest(1, r.viewers / 5000.0);
  if found then perform public.reach_count(p_post); end if;
end $$;

-- How a video did, for its maker. Only totals, and nothing about watching below five people.
create or replace function public.video_report(p_post uuid)
returns jsonb language plpgsql security definer set search_path = public as $$
declare v public.posts; f record; r public.post_reach;
begin
  select * into v from public.posts where id = p_post and author_id = auth.uid();
  if v.id is null then raise exception 'You can only see this for your own videos'; end if;
  if coalesce(v.visibility, 'public') <> 'public' or v.status <> 'published' or v.moderation_status <> 'published'
     or (public.privacy_of(v.author_id)).private_account then return jsonb_build_object('state', 'closed'); end if;
  if not exists (select 1 from public.post_reach where post_id = v.id and counted_at > now() - interval '1 minute') then perform public.reach_count(v.id); end if;
  select * into r from public.post_reach where post_id = v.id; select * into f from public.reach_facts(v.id);
  return jsonb_build_object('state', r.state, 'step', r.step, 'why', r.why, 'viewers', f.viewers, 'next', (array[20, 100, 500, 2500])[r.step],
    'talked', f.talked, 'shared', f.shared, 'saved', f.saved, 'liked', f.liked, 'watched', round(100 * f.part));
end $$;

-- ───────────── Trust RPCs ─────────────

create or replace function public.hides_likes(p_user uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select (public.privacy_of(p_user)).hide_liked;
$$;

-- A notification from Orbit itself, with nobody behind it.
create or replace function public.notify_system(p_recipient uuid, p_kind text, p_body text, p_post uuid default null)
returns void language sql security definer set search_path = public as $$
  insert into public.notifications (recipient_id, actor_id, kind, body, post_id)
  select p_recipient, null, p_kind, left(p_body, 180), p_post where p_recipient is not null;
$$;

create or replace function public.block_user(p_handle text, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); other uuid := public.id_of_handle(p_handle);
begin
  if me is null then raise exception 'Sign in to block someone'; end if;
  if other is null or other = me then return; end if;
  if not p_on then
    delete from public.blocks where blocker_id = me and blocked_id = other;
    return;
  end if;
  insert into public.blocks (blocker_id, blocked_id) values (me, other) on conflict do nothing;
  -- Everything that tied the two together goes, in both directions. Unblocking does not bring it back.
  delete from public.follows where (follower_id = me and followed_id = other) or (follower_id = other and followed_id = me);
  delete from public.orbit_rings where (owner_id = me and member_id = other) or (owner_id = other and member_id = me);
  delete from public.follow_requests where (requester_id = me and target_id = other) or (requester_id = other and target_id = me);
  delete from public.notifications where (recipient_id = me and actor_id = other) or (recipient_id = other and actor_id = me);
end $$;

create or replace function public.my_blocks()
returns table (username text, created_at timestamptz) language sql stable security definer set search_path = public as $$
  select p.username, b.created_at from public.blocks b join public.orbit_profiles p on p.id = b.blocked_id
   where b.blocker_id = auth.uid() order by b.created_at desc;
$$;

-- Follower approval

-- 'following', 'requested' or 'none'.
create or replace function public.follow_state(p_other uuid)
returns text language sql stable security definer set search_path = public as $$
  select case
    when public.is_following(auth.uid(), p_other) then 'following'
    when exists (select 1 from public.follow_requests where requester_id = auth.uid() and target_id = p_other) then 'requested'
    else 'none' end;
$$;

create or replace function public.my_follow_requests()
returns table (username text) language sql stable security definer set search_path = public as $$
  select p.username from public.follow_requests r join public.orbit_profiles p on p.id = r.target_id where r.requester_id = auth.uid();
$$;

create or replace function public.follow_requests_inbox()
returns table (id uuid, username text, display_name text, avatar_url text)
language sql stable security definer set search_path = public as $$
  select p.id, p.username, p.display_name, p.avatar_url
    from public.follow_requests r join public.orbit_profiles p on p.id = r.requester_id
   where r.target_id = auth.uid() order by r.created_at desc limit 200;
$$;

create or replace function public.answer_follow_request(p_requester uuid, p_accept boolean)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  if me is null then raise exception 'Sign in'; end if;
  delete from public.follow_requests where requester_id = p_requester and target_id = me;
  if not found then return; end if;
  delete from public.notifications where recipient_id = me and actor_id = p_requester and kind = 'follow_request';
  -- A refusal is quiet: the other person is not told.
  if not p_accept then return; end if;
  insert into public.follows (follower_handle, followed_handle, follower_id, followed_id)
  values (public.handle_of(p_requester), public.handle_of(me), p_requester, me)
  on conflict (follower_handle, followed_handle) do update set follower_id = excluded.follower_id, followed_id = excluded.followed_id;
  perform public.push_notification(p_requester, me, 'follow_accepted', 'accepted your follow request');
end $$;

create or replace function public.remove_follower(p_follower uuid)
returns void language sql security definer set search_path = public as $$
  delete from public.follows where follower_id = p_follower and followed_id = auth.uid();
$$;

-- Going public answers everyone who was waiting.
create or replace function public.accept_waiting_followers()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if old.private_account and not new.private_account then
    insert into public.follows (follower_handle, followed_handle, follower_id, followed_id)
    select public.handle_of(r.requester_id), public.handle_of(new.user_id), r.requester_id, new.user_id
      from public.follow_requests r where r.target_id = new.user_id
    on conflict (follower_handle, followed_handle) do nothing;
    delete from public.follow_requests where target_id = new.user_id;
    delete from public.notifications where recipient_id = new.user_id and kind = 'follow_request';
  end if;
  return new;
end $$;
drop trigger if exists privacy_opens_account on public.user_privacy_settings;
create trigger privacy_opens_account after update on public.user_privacy_settings
  for each row execute function public.accept_waiting_followers();

-- Reports

-- p_target is a username for a person, otherwise the id of the video, comment or message.
create or replace function public.submit_report(p_kind text, p_target text, p_reason text, p_details text default '')
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); tid uuid; subject uuid; copy text;
begin
  if me is null then raise exception 'Sign in to report'; end if;
  if (select count(*) from public.reports where reporter_id = me and created_at > now() - interval '1 day') >= 30 then
    raise exception 'You have sent a lot of reports today. Try again tomorrow.';
  end if;
  if p_kind = 'person' then
    tid := public.id_of_handle(p_target); subject := tid;
    select '@' || username || coalesce(' · ' || bio, '') into copy from public.orbit_profiles where id = tid;
  elsif p_target !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
    raise exception 'That can no longer be reported';
  elsif p_kind = 'video' then
    select id, author_id, caption into tid, subject, copy from public.posts where id = p_target::uuid and public.can_view_post(id);
  elsif p_kind = 'comment' then
    select id, author_id, body into tid, subject, copy from public.comments where id = p_target::uuid and public.can_view_post(post_id);
  elsif p_kind = 'message' then
    select id, sender_id, body into tid, subject, copy from public.messages
     where id = p_target::uuid and public.is_participant(conversation_id, me);
    -- Or something a friend wrote in a live. The report keeps a copy, because the words go when the live ends.
    if tid is null then
      select n.id, n.user_id, n.body into tid, subject, copy from public.live_friend_notes n join public.live_together g on g.stream_id = n.stream_id and g.user_id = me
       where n.id = p_target::uuid and n.at >= g.joined_at and public.live_friend_of(me, n.user_id);
    end if;
  elsif p_kind = 'live' then
    select id, host_id, coalesce(nullif(title, ''), 'Live') || ' · ' || topic || ' · ' || viewer_count || ' watching' into tid, subject, copy
      from public.live_streams where id = p_target::uuid and public.can_view_live(host_id, visibility);
  elsif p_kind = 'live_comment' then
    -- One that was just taken down can still be reported. One that is held, only by those who can read it.
    select m.id, m.user_id, m.body into tid, subject, copy from public.live_messages m join public.live_streams s on s.id = m.stream_id
     where m.id = p_target::uuid and public.can_view_live(s.host_id, s.visibility) and (m.state <> 'held' or public.live_power(s.id, me) is not null);
  elsif p_kind = 'live_ask' then
    select a.id, a.user_id, a.body into tid, subject, copy from public.live_asks a join public.live_streams s on s.id = a.stream_id
     where a.id = p_target::uuid and a.user_id is not null and public.can_view_live(s.host_id, s.visibility) and (a.state <> 'held' or public.live_power(s.id, me) is not null);
  end if;
  if tid is null then raise exception 'That can no longer be reported'; end if;
  if subject = me then raise exception 'You cannot report yourself'; end if;
  insert into public.reports (reporter_id, subject_id, target_kind, target_id, reason, details, snapshot)
  values (me, subject, p_kind, tid, p_reason, left(trim(coalesce(p_details, '')), 500), left(coalesce(copy, ''), 500))
  on conflict (reporter_id, target_kind, target_id) where status = 'open'
    do update set reason = excluded.reason, details = excluded.details;
end $$;

-- What happened to my account, which rule, and my appeal. Never says who reported or who decided.
create or replace function public.my_standing()
returns table (id uuid, target_kind text, action text, rule text, note text, snapshot text, video_url text,
               until_at timestamptz, created_at timestamptz, appeal text, appeal_status text, appeal_note text)
language sql stable security definer set search_path = public as $$
  select m.id, m.target_kind, m.action, m.rule, m.note, m.snapshot, p.video_url,
         m.until_at, m.created_at, m.appeal, m.appeal_status, m.appeal_note
    from public.moderation_actions m left join public.posts p on m.target_kind = 'video' and p.id = m.target_id
   where m.subject_id = auth.uid() and m.action <> 'age' order by m.created_at desc limit 100;
$$;

create or replace function public.appeal_decision(p_action uuid, p_text text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'Sign in'; end if;
  update public.moderation_actions
     set appeal = left(trim(p_text), 1000), appealed_at = now(), appeal_status = 'open'
   where id = p_action and subject_id = auth.uid() and appeal_status is null and char_length(trim(p_text)) > 0;
  if not found then raise exception 'This decision has already been appealed'; end if;
end $$;

create or replace function public.am_i_staff()
returns table (staff boolean, waiting int) language sql stable security definer set search_path = public as $$
  select public.is_staff(), case when public.is_staff() then
    (select count(distinct (target_kind, target_id))::int from public.reports where status = 'open')
    + (select count(*)::int from public.moderation_actions where appeal_status = 'open') else 0 end;
$$;

-- One row per thing reported, however many people reported it. Danger to children and life comes first.
create or replace function public.review_queue(p_limit int default 50)
returns table (target_kind text, target_id uuid, subject text, snapshot text, video_url text, reasons text[], details text[],
               reports int, first_at timestamptz, past_actions int)
language plpgsql stable security definer set search_path = public as $$
begin
  if not public.is_staff() then raise exception 'Reviewers only'; end if;
  return query
    select r.target_kind, r.target_id, max(u.username), max(r.snapshot), max(coalesce(p.video_url, d.video_url)),
           array_agg(distinct r.reason), array_remove(array_agg(distinct nullif(r.details, '')), null),
           count(*)::int, min(r.created_at),
           (select count(*)::int from public.moderation_actions m where m.subject_id = r.subject_id and m.action <> 'age' and m.appeal_status is distinct from 'overturned')
      from public.reports r
      left join public.orbit_profiles u on u.id = r.subject_id
      left join public.posts p on r.target_kind = 'video' and p.id = r.target_id
      left join public.deleted_videos d on r.target_kind = 'video' and d.id = r.target_id
     where r.status = 'open'
     group by r.target_kind, r.target_id, r.subject_id
     order by exists (select 1 from public.live_streams s where r.target_kind = 'live' and s.id = r.target_id and s.status = 'live') desc, -- it can only be seen while it lasts
              bool_or(r.reason in ('minor_safety', 'self_harm')) desc, count(*) desc, min(r.created_at)
     limit greatest(1, least(coalesce(p_limit, 50), 100));
end $$;

-- p_action: dismiss, remove, warn or suspend. Suspend needs p_days.
create or replace function public.review_decide(p_kind text, p_target uuid, p_action text, p_rule text default 'other', p_note text default '', p_days int default null)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); r public.reports; pid uuid; said text;
begin
  if not public.is_staff() then raise exception 'Reviewers only'; end if;
  select * into r from public.reports where target_kind = p_kind and target_id = p_target and status = 'open' order by created_at limit 1 for update;
  if r.id is null then raise exception 'Someone already decided this'; end if;
  if r.subject_id = me then raise exception 'You cannot decide a report about yourself'; end if;
  if p_action not in ('dismiss', 'remove', 'warn', 'suspend') then raise exception 'Unknown decision'; end if;
  if p_action = 'remove' and p_kind not in ('video', 'comment', 'live', 'live_comment', 'live_ask') then raise exception 'Only a video, a comment or a live can be removed'; end if;
  if p_action = 'suspend' and coalesce(p_days, 0) not between 1 and 365 then raise exception 'Choose how long'; end if;

  if p_action = 'remove' and p_kind = 'video' then
    update public.posts set moderation_status = 'rejected' where id = p_target;
  elsif p_action = 'remove' and p_kind = 'live' then
    update public.live_streams set status = 'ended', ended_at = now(), end_reason = 'orbit' where id = p_target and status = 'live';
  elsif p_action = 'remove' and p_kind = 'live_comment' then
    perform 1 from public.live_clock where stream_id = (select stream_id from public.live_messages where id = p_target) for update;
    update public.live_messages set state = 'removed' where id = p_target;
  elsif p_action = 'remove' and p_kind = 'live_ask' then
    perform public.live_asks_lock((select stream_id from public.live_asks where id = p_target));
    update public.live_asks set state = 'removed' where id = p_target and state in ('waiting', 'held', 'on');
    if found then perform public.live_note((select stream_id from public.live_asks where id = p_target), p_room => true); end if;
  elsif p_action = 'remove' then
    update public.comments set hidden = true where id = p_target and not hidden returning post_id into pid;
    if pid is not null then update public.posts set comment_count = greatest(comment_count - 1, 0) where id = pid; end if;
  end if;
  -- Someone whose account is paused can't stay on air.
  if p_action = 'suspend' then update public.live_streams set status = 'ended', ended_at = now(), end_reason = 'orbit' where host_id = r.subject_id and status = 'live'; end if;
  if p_action <> 'dismiss' then
    insert into public.moderation_actions (subject_id, target_kind, target_id, action, rule, note, snapshot, until_at, staff_id)
    values (r.subject_id, p_kind, p_target, p_action, p_rule, left(coalesce(p_note, ''), 500), r.snapshot,
            case when p_action = 'suspend' then now() + make_interval(days => p_days) end, me);
    said := case p_action when 'remove' then 'Your ' || case p_kind when 'live' then 'live was ended' when 'live_comment' then 'comment was removed' when 'live_ask' then 'question was removed' else p_kind || ' was removed' end || '. See why, and appeal, in Account standing.'
                          when 'warn' then 'You have a warning. See why, and appeal, in Account standing.'
                          else 'Your account is paused. See why, and appeal, in Account standing.' end;
    perform public.notify_system(r.subject_id, 'penalty', said);
  end if;
  -- One that waited for this answer goes up, unless it was taken down.
  if p_kind = 'video' and p_action <> 'remove' then
    update public.posts set moderation_status = 'published', status = case when status = 'processing' then 'published' else status end where id = p_target and moderation_status = 'pending';
    if found then perform public.notify_system(r.subject_id, 'report', 'We looked at your video, and it is up now. Thank you for waiting.', p_target); end if;
  end if;
  insert into public.notifications (recipient_id, kind, body)
  select distinct reporter_id, 'report', case when p_action = 'dismiss' then 'We looked at your report and it does not break Orbit''s rules.'
                                              else 'Thank you. We acted on your report.' end
    from public.reports where target_kind = p_kind and target_id = p_target and status = 'open' and reporter_id is not null;
  update public.reports set status = case when p_action = 'dismiss' then 'dismissed' else 'actioned' end, decided_at = now()
   where target_kind = p_kind and target_id = p_target and status = 'open';
end $$;

create or replace function public.review_appeals(p_limit int default 50)
returns table (id uuid, subject text, target_kind text, action text, rule text, note text, snapshot text, video_url text,
               until_at timestamptz, appeal text, appealed_at timestamptz)
language plpgsql stable security definer set search_path = public as $$
begin
  if not public.is_staff() then raise exception 'Reviewers only'; end if;
  return query
    select m.id, u.username, m.target_kind, m.action, m.rule, m.note, m.snapshot, coalesce(p.video_url, d.video_url), m.until_at, m.appeal, m.appealed_at
      from public.moderation_actions m
      left join public.orbit_profiles u on u.id = m.subject_id
      left join public.posts p on m.target_kind = 'video' and p.id = m.target_id
      left join public.deleted_videos d on m.target_kind = 'video' and d.id = m.target_id
     where m.appeal_status = 'open' order by m.appealed_at limit greatest(1, least(coalesce(p_limit, 50), 100));
end $$;

create or replace function public.undo_action(p_action uuid)
returns void language plpgsql security definer set search_path = public as $$
declare m public.moderation_actions; pid uuid;
begin
  select * into m from public.moderation_actions where id = p_action;
  if m.action <> 'remove' then return; end if;
  if m.target_kind = 'video' then
    -- The setup script files rejected videos under "removed", so both have to be put back.
    update public.posts set moderation_status = 'published', status = case when status in ('removed', 'processing') then 'published' else status end where id = m.target_id;
  elsif m.target_kind in ('live', 'live_ask') then null; -- The line has moved on, and an ended live can't be started again. The decision itself is what gets undone.
  elsif m.target_kind = 'live_comment' then
    perform 1 from public.live_clock where stream_id = (select stream_id from public.live_messages where id = m.target_id) for update;
    update public.live_messages set state = 'shown' where id = m.target_id and state = 'removed';
  else
    update public.comments set hidden = false where id = m.target_id and hidden returning post_id into pid;
    if pid is not null then update public.posts set comment_count = comment_count + 1 where id = pid; end if;
  end if;
end $$;

create or replace function public.review_answer_appeal(p_action uuid, p_overturn boolean, p_note text default '')
returns void language plpgsql security definer set search_path = public as $$
declare who uuid; what text;
begin
  if not public.is_staff() then raise exception 'Reviewers only'; end if;
  update public.moderation_actions
     set appeal_status = case when p_overturn then 'overturned' else 'upheld' end,
         appeal_note = left(coalesce(p_note, ''), 500), appeal_by = auth.uid(), appeal_done_at = now()
   where id = p_action and appeal_status = 'open' and subject_id <> auth.uid()
   returning subject_id, action into who, what;
  if who is null then raise exception 'Someone already answered this'; end if;
  if what = 'age' then
    perform public.settle_birth_date(who, p_overturn);
    perform public.notify_system(who, 'age', case when p_overturn then 'Your date of birth is corrected.' else 'We looked at your date of birth and kept the first one.' end);
    return;
  end if;
  if p_overturn then perform public.undo_action(p_action); end if;
  perform public.notify_system(who, 'penalty', case when p_overturn then 'We got it wrong. Your appeal was accepted and the decision is undone.'
                                                    else 'We looked at your appeal again and kept the decision. See why in Account standing.' end);
end $$;

-- Private files. The secure-media Edge Function moves them; these say what to move and record where it went.

create or replace function public.media_to_move(p_user uuid, p_limit int default 20)
returns table (id uuid, media_key text, make_private boolean) language sql stable security definer set search_path = public as $$
  select p.id, p.media_key, public.media_is_private(p)
    from public.posts p
   where p.media_key ~ '^(videos|private_videos)/uploads/'
     and public.media_is_private(p) <> (p.media_key like 'private_videos/%')
   order by (p.author_id = p_user) desc nulls last, public.media_is_private(p) desc, p.created_at desc
   limit greatest(1, least(coalesce(p_limit, 20), 50));
$$;

create or replace function public.set_media_url(p_post uuid, p_old_key text, p_url text)
returns boolean language plpgsql security definer set search_path = public as $$
declare old_url text; who uuid;
begin
  select video_url, author_id into old_url, who from public.posts where id = p_post and media_key = p_old_key for update;
  if old_url is null then return false; end if;
  update public.posts set video_url = p_url where id = p_post;
  update public.orbit_profiles set pinned = array_replace(pinned, old_url, p_url) where id = who and old_url = any(pinned);
  return true;
end $$;

-- ───────────── Deleting a video ─────────────

-- The video is gone from posts, with everything that hung on it, the moment its maker deletes it. All that is left is this
-- row, which is only here to remove the file. A reported one waits out of everyone's reach until a reviewer has decided.
create table if not exists public.deleted_videos (
  id         uuid primary key,       -- the video's own id, which reports remember
  author_id  uuid not null references public.orbit_profiles(id) on delete cascade,
  video_url  text not null,
  media_key  text generated always as (substring(video_url from '/storage/v1/object/(?:public|authenticated)/(.+)$')) stored,
  deleted_at timestamptz not null default now(),
  erased_at  timestamptz
);
create index if not exists deleted_videos_author_idx on public.deleted_videos (author_id);
alter table public.deleted_videos enable row level security;
revoke all on public.deleted_videos from anon, authenticated, public;

create or replace function public.delete_post(p_post uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); p public.posts;
begin
  if me is null then raise exception 'Sign in to delete a video'; end if;
  select * into p from public.posts where id = p_post and author_id = me for update;
  if p.id is null then
    -- Asked twice, because the first answer got lost on the way.
    if exists (select 1 from public.deleted_videos where id = p_post and author_id = me) then return; end if;
    raise exception 'You can only delete your own videos';
  end if;
  update public.orbit_profiles set pinned = array_remove(pinned, p.video_url) where id = me and p.video_url = any(pinned);
  insert into public.deleted_videos (id, author_id, video_url) values (p.id, me, p.video_url) on conflict (id) do nothing;
  delete from public.posts where id = p.id;
end $$;

-- Deleting must not be a way to hide something from a reviewer. It can't be a way to keep a file for ever either.
create or replace function public.video_is_held(d public.deleted_videos)
returns boolean language sql stable set search_path = public as $$
  select d.deleted_at > now() - interval '30 days' and (
    exists (select 1 from public.reports r where r.target_kind = 'video' and r.target_id = d.id and r.status = 'open')
    or exists (select 1 from public.moderation_actions m where m.target_kind = 'video' and m.target_id = d.id and m.appeal_status = 'open'));
$$;

-- Each file is removed twice, ten minutes apart. It may have been on its way between the two folders the first time.
create or replace function public.videos_to_erase(p_limit int default 20)
returns table (id uuid, media_key text, held boolean) language sql stable security definer set search_path = public as $$
  select d.id, d.media_key, public.video_is_held(d) from public.deleted_videos d
   where d.media_key ~ '^(videos|private_videos)/uploads/'
     and case when public.video_is_held(d) then d.media_key like 'videos/%'
              else d.erased_at is null or d.erased_at < now() - interval '10 minutes' end
     and not exists (select 1 from public.posts p where p.media_key = d.media_key)
   order by d.deleted_at limit greatest(1, least(coalesce(p_limit, 20), 50));
$$;

create or replace function public.video_erased(p_id uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  delete from public.deleted_videos where id = p_id and erased_at is not null;
  if not found then update public.deleted_videos set erased_at = now() where id = p_id; end if;
end $$;

create or replace function public.held_video_moved(p_id uuid, p_url text)
returns void language sql security definer set search_path = public as $$
  update public.deleted_videos set video_url = p_url where id = p_id;
$$;

create or replace function public.nudge_erasing()
returns void language plpgsql security definer set search_path = public as $$
begin
  if exists (select 1 from public.videos_to_erase(1)) and to_regnamespace('net') is not null then
    execute $q$ select net.http_post(url := 'https://yfdofrwksaimftitgzkb.supabase.co/functions/v1/erase-videos', body := '{}'::jsonb) $q$;
  end if;
end $$;
create or replace function public.erase_soon()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  perform public.nudge_erasing();
  return null;
exception when others then
  raise warning 'erasing was not nudged: %', sqlerrm;
  return null;
end $$;
drop trigger if exists deleted_videos_erase on public.deleted_videos;
create trigger deleted_videos_erase after insert on public.deleted_videos for each statement execute function public.erase_soon();

-- Deleting an account. The orbit-delete-account Edge Function removes the files, calls this, then removes the login.

create or replace function public.purge_account(p_user uuid)
returns void language plpgsql security definer set search_path = public as $$
declare h text := public.handle_of(p_user); t record;
begin
  if p_user is null then return; end if;
  -- Counts on other people's videos should not remember someone who is gone.
  update public.posts p set like_count = greatest(like_count - 1, 0) from public.post_likes l where l.post_id = p.id and l.user_id = p_user and p.author_id is distinct from p_user;
  update public.posts p set save_count = greatest(save_count - 1, 0) from public.post_saves v where v.post_id = p.id and v.user_id = p_user and p.author_id is distinct from p_user;
  update public.posts p set share_count = greatest(share_count - 1, 0) from public.post_shares s where s.post_id = p.id and s.user_id = p_user and p.author_id is distinct from p_user;
  update public.comments c set like_count = greatest(like_count - 1, 0) from public.comment_likes l where l.comment_id = c.id and l.user_id = p_user and c.author_id <> p_user;
  delete from public.video_views where viewer_id = p_user;
  delete from public.posts where author_id = p_user;
  delete from public.follows where follower_id = p_user or followed_id = p_user or lower(follower_handle) = lower(h) or lower(followed_handle) = lower(h);
  delete from public.orbit_rings where owner_id = p_user or member_id = p_user or lower(member_handle) = lower(h);
  delete from public.notifications where recipient_id = p_user or actor_id = p_user;
  -- A conversation needs two people.
  delete from public.conversations where id in (select conversation_id from public.conversation_participants where user_id = p_user);
  -- These come later in this file, so on a first run they may not be there yet.
  if to_regclass('public.live_streams') is not null then
    if to_regclass('public.live_poll_votes') is not null and to_regclass('public.live_polls') is not null then
      execute 'delete from public.live_poll_votes where poll_id in (select id from public.live_polls where host_id = $1)' using p_user;
    end if;
    for t in select v.tab from (values ('live_messages'), ('live_guests'), ('live_bans'), ('live_polls')) v(tab) where to_regclass('public.' || v.tab) is not null loop
      execute format('delete from public.%I where stream_id in (select id from public.live_streams where host_id = $1)', t.tab) using p_user;
    end loop;
  end if;
  for t in select * from (values ('live_poll_votes', 'user_id'), ('live_messages', 'user_id'), ('live_guests', 'user_id'),
                                 ('live_bans', 'user_id'), ('live_bans', 'banned_by'), ('live_polls', 'host_id'), ('live_streams', 'host_id')) v(tab, col)
  loop
    if exists (select 1 from information_schema.columns where table_schema = 'public' and table_name = t.tab and column_name = t.col) then
      execute format('delete from public.%I where %I = $1', t.tab, t.col) using p_user;
    end if;
  end loop;
  delete from public.orbit_profiles where id = p_user;
end $$;

-- ───────────── Row Level Security ─────────────

alter table public.orbit_profiles enable row level security;
alter table public.user_privacy_settings enable row level security;
alter table public.posts enable row level security;
alter table public.follows enable row level security;
alter table public.orbit_rings enable row level security;
alter table public.post_likes enable row level security;
alter table public.post_saves enable row level security;
alter table public.comments enable row level security;
alter table public.comment_likes enable row level security;
alter table public.video_views enable row level security;
-- No policy: nobody reads who shared what, not even its maker.
alter table public.post_shares enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_participants enable row level security;
alter table public.messages enable row level security;
alter table public.notifications enable row level security;
-- No rules on purpose: only the functions above touch these two.
alter table public.phone_devices enable row level security;
alter table public.alerts_due enable row level security;
-- No policies on these: the app reaches them only through the functions above.
alter table public.blocks enable row level security;
alter table public.follow_requests enable row level security;
alter table public.staff enable row level security;
alter table public.reports enable row level security;
alter table public.moderation_actions enable row level security;
alter table public.post_places enable row level security;
alter table public.action_pace enable row level security;
-- No policies on these: a person's choices are read and changed only through my_discover and discover_choose.
alter table public.discover_settings enable row level security;
alter table public.discover_topics enable row level security;
alter table public.discover_hidden_creators enable row level security;
alter table public.discover_hidden_videos enable row level security;
alter table public.gravity_watches enable row level security;
alter table public.post_reach enable row level security;

-- Profiles: names, photos and bios are public, as Settings says. A private account hides its videos.
-- People who blocked each other don't see each other at all.
drop policy if exists "profiles are public" on public.orbit_profiles;
drop policy if exists "profiles visible" on public.orbit_profiles;
create policy "profiles visible" on public.orbit_profiles for select
  using (auth.uid() = id or not (public.blocked_with_me(id) or public.closed_by_age(id)));
drop policy if exists "own profile update" on public.orbit_profiles;
-- Username and nearby fields change only through RPCs. Profile details stay owner-only.
create policy "own profile update" on public.orbit_profiles for update
  using (auth.uid() = id) with check (auth.uid() = id);

drop policy if exists "own privacy read" on public.user_privacy_settings;
create policy "own privacy read" on public.user_privacy_settings for select
  using (auth.uid() = user_id);
drop policy if exists "own privacy write" on public.user_privacy_settings;
create policy "own privacy write" on public.user_privacy_settings for update
  using (auth.uid() = user_id) with check (auth.uid() = user_id);
drop policy if exists "own privacy insert" on public.user_privacy_settings;
create policy "own privacy insert" on public.user_privacy_settings for insert
  with check (auth.uid() = user_id);

drop policy if exists "posts are public" on public.posts;
drop policy if exists "posts visible" on public.posts;
create policy "posts visible" on public.posts for select
  using (
    (
      status = 'published'
      and moderation_status = 'published'
      and public.can_view_author(author_id)
      and public.can_view_visibility(id)
    )
    or ((select auth.uid()) is not null and (select auth.uid()) = author_id)
  );
drop policy if exists "anyone can publish a post" on public.posts;
-- No insert/update/delete policies: publishing goes through the Edge Function.

drop policy if exists "follows are public" on public.follows;
create policy "follows are public" on public.follows for select using (true);

drop policy if exists "own orbit read" on public.orbit_rings;
create policy "own orbit read" on public.orbit_rings for select
  using (auth.uid() = owner_id);

drop policy if exists "likes are public" on public.post_likes;
drop policy if exists "likes visible" on public.post_likes;
create policy "likes visible" on public.post_likes for select
  using (
    user_id is null
    or user_id = auth.uid()
    or not public.hides_likes(user_id)
  );

drop policy if exists "own saves" on public.post_saves;
create policy "own saves" on public.post_saves for select using (auth.uid() = user_id);

drop policy if exists "comments visible" on public.comments;
create policy "comments visible" on public.comments for select
  using (public.can_view_post(post_id) and not public.blocked_with_me(author_id) and not public.closed_by_age(author_id) and (not hidden or author_id = auth.uid()));

drop policy if exists "comment likes visible" on public.comment_likes;
create policy "comment likes visible" on public.comment_likes for select
  using (exists (select 1 from public.comments c where c.id = comment_id and public.can_view_post(c.post_id)));

-- Views are write-only through the RPC; owners can see counts on posts, not the raw rows.
drop policy if exists "no raw views" on public.video_views;

drop policy if exists "participant conversations" on public.conversations;
create policy "participant conversations" on public.conversations for select
  using (public.is_participant(id, auth.uid()));

drop policy if exists "own participant rows" on public.conversation_participants;
create policy "own participant rows" on public.conversation_participants for select
  using (user_id = auth.uid() or public.is_participant(conversation_id, auth.uid()));

drop policy if exists "participant messages" on public.messages;
create policy "participant messages" on public.messages for select
  using (public.is_participant(conversation_id, auth.uid()));

drop policy if exists "own notifications" on public.notifications;
create policy "own notifications" on public.notifications for select
  using (recipient_id = auth.uid());
drop policy if exists "own notifications update" on public.notifications;
create policy "own notifications update" on public.notifications for update
  using (recipient_id = auth.uid()) with check (recipient_id = auth.uid());

-- ───────────── Grants: no unauthenticated writes ─────────────

revoke all on public.orbit_profiles from anon, authenticated, public;
revoke all on public.user_privacy_settings from anon, authenticated, public;
revoke all on public.phone_devices, public.alerts_due from anon, authenticated, public;
revoke all on public.posts from anon, authenticated, public;
revoke all on public.videos from anon, authenticated, public;
revoke all on public.follows from anon, authenticated, public;
revoke all on public.orbit_rings from anon, authenticated, public;
revoke all on public.post_likes from anon, authenticated, public;
revoke all on public.post_saves from anon, authenticated, public;
revoke all on public.comments from anon, authenticated, public;
revoke all on public.comment_likes from anon, authenticated, public;
revoke all on public.video_views from anon, authenticated, public;
revoke all on public.post_shares from anon, authenticated, public;
revoke all on public.conversations from anon, authenticated, public;
revoke all on public.conversation_participants from anon, authenticated, public;
revoke all on public.messages from anon, authenticated, public;
revoke all on public.notifications from anon, authenticated, public;
revoke all on public.blocks from anon, authenticated, public;
revoke all on public.follow_requests from anon, authenticated, public;
revoke all on public.staff from anon, authenticated, public;
revoke all on public.reports from anon, authenticated, public;
revoke all on public.moderation_actions from anon, authenticated, public;
revoke all on public.post_places from anon, authenticated, public;
revoke all on public.action_pace from anon, authenticated, public;
revoke all on public.discover_settings, public.discover_topics, public.discover_hidden_creators, public.discover_hidden_videos, public.gravity_watches, public.post_reach from anon, authenticated, public;

grant select (id, username, display_name, bio, link, avatar_url, cover_url, pinned, username_claimed, created_at)
  on public.orbit_profiles to anon, authenticated;
grant update (display_name, bio, link, avatar_url, cover_url, pinned)
  on public.orbit_profiles to authenticated;

grant select, insert, update on public.user_privacy_settings to authenticated;

-- The Edge Functions read these two. New tables on this project start closed to the server's own account as well.
grant select on public.posts, public.birth_dates, public.orbit_profiles, public.phone_devices, public.alerts_due to service_role;
grant select on public.posts to anon, authenticated;
grant select on public.videos to anon, authenticated;
grant select on public.follows to anon, authenticated;
grant select on public.orbit_rings to authenticated;
grant select on public.post_likes to anon, authenticated;
grant select on public.post_saves to authenticated;
grant select on public.comments to anon, authenticated;
grant select on public.comment_likes to anon, authenticated;
grant select on public.conversations to authenticated;
grant select on public.conversation_participants to authenticated;
grant select on public.messages to authenticated;
grant select, update (read_at) on public.notifications to authenticated;

-- Function grants
revoke all on function public.set_follow(text, boolean) from public;
revoke all on function public.set_like(text, boolean) from public;
revoke all on function public.set_save(text, boolean) from public;
revoke all on function public.set_orbit(text, int, boolean) from public;
revoke all on function public.username_available(text) from public;
revoke all on function public.set_username(text) from public;
revoke all on function public.record_video_view(text, text) from public;
revoke all on function public.record_share(uuid, text) from public;
revoke all on function public.post_comment(text, text, uuid, int) from public;
revoke all on function public.delete_comment(uuid) from public;
revoke all on function public.set_comment_like(uuid, boolean) from public;
revoke all on function public.nearby_posts(text, int) from public;
revoke all on function public.your_orbit_posts(int) from public;
revoke all on function public.set_post_status(uuid, text) from public;
revoke all on function public.get_mutual_friends() from public;
revoke all on function public.mutual_friends_feed(int) from public;
revoke all on function public.following_list() from public;
revoke all on function public.is_mutual_friend(uuid, uuid) from public;
revoke all on function public.set_nearby_location(text, text) from public;
revoke all on function public.open_conversation(uuid) from public;
revoke all on function public.send_message(uuid, text) from public;
revoke all on function public.mark_conversation_read(uuid) from public;
revoke all on function public.mark_notifications_read(uuid[]) from public;
revoke all on function public.unread_counts() from public;
revoke all on function public.profile_counts(text) from public;
revoke all on function public.profile_stats(text) from public;
revoke all on function public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text, text, int, jsonb, text, boolean) from public;
revoke all on function public.clean_captions(jsonb, int) from public, anon, authenticated;
revoke all on function public.set_captions(uuid, jsonb) from public, anon;
revoke all on function public.can_view_visibility(uuid) from public;
grant execute on function public.can_view_visibility(uuid) to anon, authenticated;
revoke all on function public.generate_unique_username() from public;

grant execute on function public.set_follow(text, boolean) to authenticated;
grant execute on function public.set_like(text, boolean) to authenticated;
grant execute on function public.set_save(text, boolean) to authenticated;
grant execute on function public.set_orbit(text, int, boolean) to authenticated;
grant execute on function public.username_available(text) to anon, authenticated;
grant execute on function public.set_username(text) to authenticated;
grant execute on function public.record_video_view(text, text) to anon, authenticated;
grant execute on function public.record_share(uuid, text) to anon, authenticated;
grant execute on function public.post_comment(text, text, uuid, int) to authenticated;
grant execute on function public.delete_comment(uuid) to authenticated;
grant execute on function public.set_comment_like(uuid, boolean) to authenticated;
grant execute on function public.nearby_posts(text, int) to authenticated;
grant execute on function public.your_orbit_posts(int) to authenticated;
grant execute on function public.set_post_status(uuid, text) to authenticated;
grant execute on function public.get_mutual_friends() to authenticated;
grant execute on function public.mutual_friends_feed(int) to authenticated;
grant execute on function public.following_list() to authenticated;
grant execute on function public.set_nearby_location(text, text) to authenticated;
grant execute on function public.open_conversation(uuid) to authenticated;
grant execute on function public.send_message(uuid, text) to authenticated;
grant execute on function public.mark_conversation_read(uuid) to authenticated;
grant execute on function public.mark_notifications_read(uuid[]) to authenticated;
grant execute on function public.unread_counts() to authenticated;
grant execute on function public.profile_counts(text) to anon, authenticated;
grant execute on function public.profile_stats(text) to anon, authenticated;
revoke all on function public.public_profile(text) from public;
grant execute on function public.public_profile(text) to anon, authenticated;
grant execute on function public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text, text, int, jsonb, text, boolean) to service_role;
grant execute on function public.set_captions(uuid, jsonb) to authenticated;
-- Discover works signed out too.
revoke all on function public.discover_feed(int, uuid[], jsonb, text) from public;
grant execute on function public.discover_feed(int, uuid[], jsonb, text) to anon, authenticated;

-- Postgres lets everyone call a new function unless told otherwise. These work inside the server only.
-- push_notification used to be open, so anyone could write a notification to anyone.
do $$
declare f text;
begin
  foreach f in array array[
    'push_notification(uuid,uuid,text,text,uuid,uuid,uuid)', 'privacy_of(uuid)', 'orbit_ring_of(uuid,uuid)',
    'blocked_between(uuid,uuid)', 'suspended_until(uuid)', 'assert_not_suspended(uuid)', 'assert_pace(uuid,text)', 'media_is_private(public.posts)',
    'notify_system(uuid,text,text,uuid)', 'undo_action(uuid)', 'media_to_move(uuid,int)', 'set_media_url(uuid,text,text)',
    'purge_account(uuid)', 'generate_unique_username()', 'wants_alert(uuid,text)', 'queue_alert()', 'nudge_alerts()', 'take_alerts(int)', 'drop_phone(text)',
    'age_group(uuid)', 'limited_by_age(uuid)', 'keep_to_age()', 'keep_settings_to_age()', 'closes_at(public.birth_dates)', 'settle_birth_date(uuid,boolean)',
    'accounts_to_close(int)', 'nudge_closing()', 'video_is_held(public.deleted_videos)', 'videos_to_erase(int)', 'video_erased(uuid)', 'held_video_moved(uuid,text)', 'nudge_erasing()', 'erase_soon()', 'uuid_or_null(text)', 'known_topic(text)', 'topic_from_tags(text)',
    'gravity_on(uuid)', 'gravity_of(uuid)', 'discover_choices()', 'reach_usual()', 'reach_facts(uuid)', 'reach_count(uuid)', 'reach_touch(uuid)', 'launch_blocked(uuid)', 'launch_name(public.posts)', 'launches_sweep()',
    'originals_mode()', 'originals_spend(int)', 'originals_ask(uuid,jsonb,text)', 'originals_hold(uuid)', 'originals_answer(uuid,text,text,text)', 'publish_checked(uuid,boolean,jsonb)', 'originals_due(int)', 'nudge_originals()'
  ] loop
    execute format('revoke all on function public.%s from public, anon, authenticated', f);
  end loop;
  foreach f in array array['media_to_move(uuid,int)', 'set_media_url(uuid,text,text)', 'purge_account(uuid)', 'take_alerts(int)', 'drop_phone(text)', 'accounts_to_close(int)', 'videos_to_erase(int)', 'video_erased(uuid)', 'held_video_moved(uuid,text)',
                           'originals_ask(uuid,jsonb,text)', 'originals_answer(uuid,text,text,text)', 'publish_checked(uuid,boolean,jsonb)', 'originals_due(int)'] loop
    execute format('grant execute on function public.%s to service_role', f);
  end loop;
  foreach f in array array[
    'block_user(text,boolean)', 'my_blocks()', 'follow_state(uuid)', 'my_follow_requests()', 'follow_requests_inbox()',
    'answer_follow_request(uuid,boolean)', 'remove_follower(uuid)', 'submit_report(text,text,text,text)',
    'my_standing()', 'appeal_decision(uuid,text)', 'am_i_staff()', 'review_queue(int)', 'review_decide(text,uuid,text,text,text,int)',
    'review_appeals(int)', 'review_answer_appeal(uuid,boolean,text)', 'register_phone(text)', 'forget_phone(text)',
    'set_birth_date(date,int)', 'my_age()', 'fix_birth_date(date,text)', 'delete_post(uuid)',
    'my_discover()', 'discover_choose(jsonb)', 'gravity_learn(jsonb)', 'video_report(uuid)', 'set_post_about(uuid,text,boolean)',
    'my_country()', 'launch_options(uuid)', 'launch_start(uuid,int,text,text)', 'launch_stop(uuid)', 'launches_next(uuid[])', 'launch_did(uuid,text)',
    'my_launches()', 'launch_queue(int)', 'launch_decide(uuid,boolean,text,text)', 'originals_on()'
  ] loop
    execute format('revoke all on function public.%s from public, anon', f);
    execute format('grant execute on function public.%s to authenticated', f);
  end loop;
end $$;

-- ───────────── Storage ─────────────

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('videos', 'videos', true, 52428800, array['video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp', 'video/x-matroska'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

update storage.buckets
   set file_size_limit = 52428800,
       allowed_mime_types = array['video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp', 'video/x-matroska']
 where id = 'videos';

-- Friends and only-you videos, private accounts and removed videos. Nothing here opens without signing in.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('private_videos', 'private_videos', false, 52428800, array['video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp', 'video/x-matroska'])
on conflict (id) do update set public = false, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('profiles', 'profiles', true, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "anyone can upload videos" on storage.objects;
drop policy if exists "own video insert" on storage.objects;
create policy "own video insert" on storage.objects for insert to authenticated
  with check (
    bucket_id in ('videos', 'private_videos')
    and (storage.foldername(name))[1] = 'uploads'
    and (storage.foldername(name))[2] = auth.uid()::text
  );
drop policy if exists "own video select" on storage.objects;
create policy "own video select" on storage.objects for select to authenticated
  using (
    bucket_id in ('videos', 'private_videos')
    and (storage.foldername(name))[1] = 'uploads'
    and (storage.foldername(name))[2] = auth.uid()::text
  );

drop policy if exists "own folder select" on storage.objects;
create policy "own folder select" on storage.objects for select to authenticated
  using (bucket_id = 'profiles' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "own folder insert" on storage.objects;
create policy "own folder insert" on storage.objects for insert to authenticated
  with check (bucket_id = 'profiles' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "own folder update" on storage.objects;
create policy "own folder update" on storage.objects for update to authenticated
  using (bucket_id = 'profiles' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'profiles' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "own folder delete" on storage.objects;
create policy "own folder delete" on storage.objects for delete to authenticated
  using (bucket_id = 'profiles' and (storage.foldername(name))[1] = auth.uid()::text);

drop policy if exists "open private video" on storage.objects;
create policy "open private video" on storage.objects for select to authenticated
  using (bucket_id = 'private_videos' and public.can_open_media(name));

-- A public folder is readable by address without any rule here. The old rules also let anyone list every
-- file in it, which is how a private video could be found.
drop policy if exists "public videos read" on storage.objects;
drop policy if exists "public profiles read" on storage.objects;

-- ───────────── Live ─────────────

create table if not exists public.live_streams (
  id uuid not null default gen_random_uuid(),
  host_id uuid not null,
  host_handle text not null,
  host_avatar_url text,
  room_name text not null,
  title text not null default ''::text,
  topic text not null default 'General'::text,
  visibility text not null default 'public'::text,
  status text not null default 'live'::text,
  allow_guests boolean not null default true,
  slow_mode_seconds integer not null default 0,
  pinned_message_id uuid,
  pinned_message_text text,
  viewer_count integer not null default 0,
  peak_viewers integer not null default 0,
  total_reactions integer not null default 0,
  started_at timestamp with time zone not null default now(),
  ended_at timestamp with time zone,
  constraint live_streams_host_id_fkey FOREIGN KEY (host_id) REFERENCES auth.users(id) ON DELETE CASCADE,
  constraint live_streams_pkey PRIMARY KEY (id),
  constraint live_streams_room_name_key UNIQUE (room_name),
  constraint live_streams_slow_mode_seconds_check CHECK (((slow_mode_seconds >= 0) AND (slow_mode_seconds <= 60))),
  constraint live_streams_status_check CHECK ((status = ANY (ARRAY['live'::text, 'ended'::text]))),
  constraint live_streams_visibility_check CHECK ((visibility = ANY (ARRAY['public'::text, 'followers'::text])))
);
create index if not exists live_streams_live_started_idx ON public.live_streams (status, started_at DESC) WHERE (status = 'live'::text);
create index if not exists live_streams_host_id_idx ON public.live_streams (host_id);

create table if not exists public.live_messages (
  id uuid not null default gen_random_uuid(),
  stream_id uuid not null,
  user_id uuid not null,
  author_handle text not null,
  author_role text not null default 'viewer'::text,
  body text not null,
  created_at timestamp with time zone not null default now(),
  constraint live_messages_author_role_check CHECK ((author_role = ANY (ARRAY['host'::text, 'cohost'::text, 'mod'::text, 'viewer'::text]))),
  constraint live_messages_body_check CHECK (((char_length(body) >= 1) AND (char_length(body) <= 300))),
  constraint live_messages_pkey PRIMARY KEY (id),
  constraint live_messages_stream_id_fkey FOREIGN KEY (stream_id) REFERENCES public.live_streams(id) ON DELETE CASCADE,
  constraint live_messages_user_id_fkey FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE
);
create index if not exists live_messages_stream_created_idx ON public.live_messages (stream_id, created_at DESC);
create index if not exists live_messages_user_id_idx ON public.live_messages (user_id);

create table if not exists public.live_polls (
  id uuid not null default gen_random_uuid(),
  stream_id uuid not null,
  host_id uuid not null,
  question text not null,
  options jsonb not null,
  is_active boolean not null default true,
  created_at timestamp with time zone not null default now(),
  closed_at timestamp with time zone,
  constraint live_polls_host_id_fkey FOREIGN KEY (host_id) REFERENCES auth.users(id) ON DELETE CASCADE,
  constraint live_polls_options_check CHECK (((jsonb_typeof(options) = 'array'::text) AND ((jsonb_array_length(options) >= 2) AND (jsonb_array_length(options) <= 4)))),
  constraint live_polls_pkey PRIMARY KEY (id),
  constraint live_polls_question_check CHECK (((char_length(question) >= 1) AND (char_length(question) <= 140))),
  constraint live_polls_stream_id_fkey FOREIGN KEY (stream_id) REFERENCES public.live_streams(id) ON DELETE CASCADE
);
create index if not exists live_polls_stream_created_idx ON public.live_polls (stream_id, created_at DESC);
create index if not exists live_polls_host_id_idx ON public.live_polls (host_id);

create table if not exists public.live_poll_votes (
  poll_id uuid not null,
  user_id uuid not null,
  option_index smallint not null,
  created_at timestamp with time zone not null default now(),
  constraint live_poll_votes_option_index_check CHECK (((option_index >= 0) AND (option_index <= 3))),
  constraint live_poll_votes_pkey PRIMARY KEY (poll_id, user_id),
  constraint live_poll_votes_poll_id_fkey FOREIGN KEY (poll_id) REFERENCES public.live_polls(id) ON DELETE CASCADE,
  constraint live_poll_votes_user_id_fkey FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE
);
create index if not exists live_poll_votes_user_id_idx ON public.live_poll_votes (user_id);

create table if not exists public.live_guests (
  id uuid not null default gen_random_uuid(),
  stream_id uuid not null,
  user_id uuid not null,
  user_handle text not null,
  user_avatar_url text,
  status text not null default 'requested'::text,
  requested_at timestamp with time zone not null default now(),
  updated_at timestamp with time zone not null default now(),
  constraint live_guests_pkey PRIMARY KEY (id),
  constraint live_guests_status_check CHECK ((status = ANY (ARRAY['requested'::text, 'approved'::text, 'declined'::text, 'left'::text, 'removed'::text]))),
  constraint live_guests_stream_id_fkey FOREIGN KEY (stream_id) REFERENCES public.live_streams(id) ON DELETE CASCADE,
  constraint live_guests_stream_id_user_id_key UNIQUE (stream_id, user_id),
  constraint live_guests_user_id_fkey FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE
);
create index if not exists live_guests_stream_status_idx ON public.live_guests (stream_id, status);
create index if not exists live_guests_user_id_idx ON public.live_guests (user_id);

create table if not exists public.live_bans (
  stream_id uuid not null,
  user_id uuid not null,
  banned_by uuid not null,
  reason text,
  created_at timestamp with time zone not null default now(),
  constraint live_bans_banned_by_fkey FOREIGN KEY (banned_by) REFERENCES auth.users(id) ON DELETE CASCADE,
  constraint live_bans_pkey PRIMARY KEY (stream_id, user_id),
  constraint live_bans_stream_id_fkey FOREIGN KEY (stream_id) REFERENCES public.live_streams(id) ON DELETE CASCADE,
  constraint live_bans_user_id_fkey FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE
);
create index if not exists live_bans_user_id_idx ON public.live_bans (user_id);
create index if not exists live_bans_banned_by_idx ON public.live_bans (banned_by);

-- How Live stays in step (docs/LIVE.md explains it with pictures of the whole path).
--
-- 1. A live is only live while its host is heard from. host_seen_at is that signal.
-- 2. Every change to a room moves its clock: seq for chat, rev for everything else. The change and the tick are one
--    transaction, so a phone that knows its last tick can always ask for exactly what it missed.
-- 3. The first tick after a quiet moment wakes the live-push function, which sends the news to every phone over the
--    connection they already have, and carries out what only the streaming service can do, such as removing someone.
--    If it never runs, nothing is lost: phones notice, and ask more often.
--
-- Locks are always taken in this order: live_streams, then live_clock. Never the other way round.
alter table public.live_streams add column if not exists host_seen_at timestamptz not null default now();
alter table public.live_streams add column if not exists end_reason text;
alter table public.live_streams drop constraint if exists live_streams_end_reason_ck;
alter table public.live_streams add constraint live_streams_end_reason_ck check (end_reason in ('host', 'quiet', 'replaced', 'orbit'));
create index if not exists live_streams_quiet_idx on public.live_streams (host_seen_at) where status = 'live';

-- seq is when the message last changed, not only when it was sent, so taking one down reaches phones like a new one.
alter table public.live_messages add column if not exists seq bigint not null default 0;
alter table public.live_messages add column if not exists state text not null default 'shown';
alter table public.live_messages drop constraint if exists live_messages_state_ck;
alter table public.live_messages add constraint live_messages_state_ck check (state in ('shown', 'held', 'removed'));
create index if not exists live_messages_seq_idx on public.live_messages (stream_id, seq);

create table if not exists public.live_clock (
  stream_id     uuid primary key references public.live_streams(id) on delete cascade,
  seq           bigint not null default 0,
  rev           bigint not null default 0,
  sent_seq      bigint not null default 0,
  sent_rev      bigint not null default 0,
  pull          uuid[] not null default '{}',  -- people whose own place in the room changed
  kick          uuid[] not null default '{}',  -- people to disconnect
  demote        uuid[] not null default '{}',  -- people who left the stage and may no longer broadcast
  closing       boolean not null default false,
  count_due     boolean not null default false,
  counted_at    timestamptz,
  present       uuid[] not null default '{}',  -- who the streaming service last said is connected
  waiting_since timestamptz,                   -- the oldest news not delivered yet
  pump          uuid,                          -- the run of live-push that has this room
  awake_until   timestamptz
);

-- Safety in a live ("Keeping a live safe" in docs/LIVE.md).
--
-- A host chooses moderators and words once, and both hold for every live they do. Mutes, removals and the record of who
-- did what belong to one live. Nobody reads these tables directly: phones get what they may know from the functions below.
alter table public.live_streams add column if not exists who_can_comment text not null default 'everyone';
alter table public.live_streams drop constraint if exists live_streams_who_can_comment_ck;
alter table public.live_streams add constraint live_streams_who_can_comment_ck check (who_can_comment in ('everyone', 'none'));
-- When it was written. created_at moves when a held comment is let through, so it lands where people are reading.
alter table public.live_messages add column if not exists said_at timestamptz not null default now();

create table if not exists public.live_mods (
  host_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (host_id, user_id),
  check (host_id <> user_id)
);
create index if not exists live_mods_user_idx on public.live_mods (user_id);

-- word is what the host typed, fold is what comments are compared with (live_fold).
create table if not exists public.live_words (
  host_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  word       text not null check (char_length(word) between 1 and 40),
  fold       text not null,
  created_at timestamptz not null default now(),
  primary key (host_id, fold)
);

-- until_at is null for the rest of the live.
create table if not exists public.live_mutes (
  stream_id  uuid not null references public.live_streams(id) on delete cascade,
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  muted_by   uuid references public.orbit_profiles(id) on delete set null,
  until_at   timestamptz,
  created_at timestamptz not null default now(),
  primary key (stream_id, user_id)
);
create index if not exists live_mutes_user_idx on public.live_mutes (user_id);

-- Which word a comment is held for. Kept apart from the comment, because everyone can read those once they are let through.
create table if not exists public.live_held (
  message_id uuid primary key references public.live_messages(id) on delete cascade deferrable initially deferred,
  word       text not null
);

-- Who did what. words is a copy of the comment it was about.
create table if not exists public.live_actions (
  id         bigint generated always as identity primary key,
  stream_id  uuid not null references public.live_streams(id) on delete cascade,
  by_id      uuid references public.orbit_profiles(id) on delete set null,
  by_role    text not null check (by_role in ('host', 'mod')),
  what       text not null,
  target_id  uuid references public.orbit_profiles(id) on delete cascade,
  words      text not null default '',
  amount     int,
  created_at timestamptz not null default now()
);
alter table public.live_actions drop constraint if exists live_actions_what_check;
alter table public.live_actions add constraint live_actions_what_check check (what in ('let_through', 'turned_down', 'took_down', 'mute', 'unmute', 'remove', 'let_back', 'slow',
  'comments_on', 'comments_off', 'mod_on', 'mod_off', 'ask_let', 'ask_no', 'ask_down'));
create index if not exists live_actions_stream_idx on public.live_actions (stream_id, id desc);

-- Questions in a live ("Questions" in docs/LIVE.md).
--
-- They wait in one line: most votes first, then the oldest. The same question asked again is a vote for the one that is
-- there. asks_open is null when the host has an older app, which keeps the questions on the host's phone instead.
alter table public.live_streams add column if not exists asks_open boolean;
-- The picture people see before they come in: a file in the host's own folder, never an address from somewhere else.
alter table public.live_streams add column if not exists cover text;
alter table public.live_streams drop constraint if exists live_streams_cover_ck;
alter table public.live_streams add constraint live_streams_cover_ck check (cover ~ '^[0-9a-f-]{36}/live-[0-9a-f-]{36}\.jpg$' and split_part(cover, '/', 1) = host_id::text);

-- A line people read once, when they come in. And whether followers are told that this live started.
alter table public.live_streams add column if not exists rules text not null default '';
alter table public.live_streams drop constraint if exists live_streams_rules_ck;
alter table public.live_streams add constraint live_streams_rules_ck check (char_length(rules) <= 120);
alter table public.live_streams add column if not exists tell_followers boolean not null default true;
-- Quiet feedback ("Quiet feedback" in docs/LIVE.md): say it again, slower, show it closer, loving this. The host is told
-- how many and never who, so nobody but these functions can read the table. Each one counts for two minutes, and all of
-- them go when the live ends. heard is what the host last said they heard.
create table if not exists public.live_nudges (
  stream_id uuid not null references public.live_streams(id) on delete cascade,
  user_id   uuid not null references public.orbit_profiles(id) on delete cascade,
  what      text not null check (what in ('again', 'slower', 'closer', 'loving')),
  at        timestamptz not null default now(),
  primary key (stream_id, user_id, what)
);
create index if not exists live_nudges_user_idx on public.live_nudges (user_id);
-- Watching with friends ("Watching with friends" in docs/LIVE.md). Whoever opens it is shown to their friends in this live,
-- and nobody before that. Both tables are emptied when the live ends.
create table if not exists public.live_together (
  stream_id uuid not null references public.live_streams(id) on delete cascade,
  user_id   uuid not null references public.orbit_profiles(id) on delete cascade,
  joined_at timestamptz not null default clock_timestamp(),
  seen_at   timestamptz not null default now(),
  primary key (stream_id, user_id)
);
create index if not exists live_together_user_idx on public.live_together (user_id);
create table if not exists public.live_friend_notes (
  id        uuid primary key,
  stream_id uuid not null references public.live_streams(id) on delete cascade,
  user_id   uuid not null references public.orbit_profiles(id) on delete cascade,
  body      text not null check (char_length(body) between 1 and 300),
  at        timestamptz not null default clock_timestamp()
);
create index if not exists live_friend_notes_stream_idx on public.live_friend_notes (stream_id, at desc);
create index if not exists live_friend_notes_user_idx on public.live_friend_notes (user_id);
alter table public.live_clock add column if not exists nudged_at timestamptz;
alter table public.live_streams add column if not exists heard text;
alter table public.live_streams add column if not exists heard_at timestamptz;
alter table public.live_streams drop constraint if exists live_streams_heard_ck;
alter table public.live_streams add constraint live_streams_heard_ck check (heard in ('again', 'slower', 'closer', 'loving'));

-- The stage ("The stage" in docs/LIVE.md). How the people on it are laid out is the host's choice, and the same on every phone.
alter table public.live_streams add column if not exists layout text not null default 'spotlight';
alter table public.live_streams drop constraint if exists live_streams_layout_ck;
alter table public.live_streams add constraint live_streams_layout_ck check (layout in ('spotlight', 'grid', 'side', 'full'));
alter table public.live_guests drop constraint if exists live_guests_status_check;
alter table public.live_guests add constraint live_guests_status_check check (status in ('requested', 'invited', 'approved', 'declined', 'left', 'removed'));
-- What someone who asks wants to talk about. Only the host reads it, and it is gone once they are let in: everyone can
-- read who is on stage.
alter table public.live_guests add column if not exists about text not null default '';
-- They said no to an invitation. One no is enough for the whole live. They can still ask to join.
alter table public.live_guests add column if not exists said_no boolean not null default false;
alter table public.live_streams drop constraint if exists live_streams_visibility_check;
alter table public.live_streams add constraint live_streams_visibility_check check (visibility in ('public', 'followers', 'friends', 'adults'));

create table if not exists public.live_asks (
  id         uuid primary key,
  stream_id  uuid not null references public.live_streams(id) on delete cascade,
  user_id    uuid references public.orbit_profiles(id) on delete cascade, -- null when an older app sent it through the host's phone, which can't prove who asked
  body       text not null check (char_length(body) between 1 and 140),
  fold       text not null,
  -- waiting in line, held for a yes, on the screen, done, or taken down
  state      text not null check (state in ('waiting', 'held', 'on', 'done', 'removed')),
  held_for   text,
  votes      int not null default 0,
  created_at timestamptz not null default now(),
  shown_at   timestamptz,
  done_at    timestamptz
);
create unique index if not exists live_asks_once_idx on public.live_asks (stream_id, fold) where state in ('waiting', 'on');
create index if not exists live_asks_stream_idx on public.live_asks (stream_id, state);
create index if not exists live_asks_user_idx on public.live_asks (user_id);
create table if not exists public.live_ask_votes (
  ask_id     uuid not null references public.live_asks(id) on delete cascade,
  user_id    uuid not null references public.orbit_profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (ask_id, user_id)
);
create index if not exists live_ask_votes_user_idx on public.live_ask_votes (user_id);

-- What a run of live-push has in its hands. Kept apart from what is waiting, so that someone whose place changes again
-- while the first news is on its way is told again, and not ticked off with it.
alter table public.live_clock add column if not exists pulling uuid[] not null default '{}';
alter table public.live_clock add column if not exists kicking uuid[] not null default '{}';
alter table public.live_clock add column if not exists demoting uuid[] not null default '{}';

-- Only the server's own functions read these. The first holds the key that signs what live-push sends.
create table if not exists public.server_keys (
  name       text primary key,
  private    jsonb not null,
  public     text not null,
  created_at timestamptz not null default now()
);
create table if not exists public.server_settings (name text primary key, value text not null);
insert into public.server_settings values ('live_push_url', 'https://yfdofrwksaimftitgzkb.supabase.co/functions/v1/live-push') on conflict do nothing;

-- Who may see a live: not blocked, allowed by a private host, and one of the people it is for. Adults only means someone
-- who has said how old they are and is 18 or over.
create or replace function public.can_view_live(p_host uuid, p_visibility text)
returns boolean language sql stable security definer set search_path = public as $$
  select auth.uid() = p_host or (public.can_view_author(p_host) and case p_visibility when 'public' then true when 'followers' then public.is_following(auth.uid(), p_host)
      when 'friends' then public.is_mutual_friend(auth.uid(), p_host) when 'adults' then coalesce(public.age_group(auth.uid()) = 'adult', false) else false end)
    -- Someone has to look at a live that was reported, and it is gone once it ends.
    or (public.is_staff() and exists (select 1 from public.reports r where r.subject_id = p_host and r.target_kind = 'live' and r.status = 'open'));
$$;

-- What someone may do in a live: 'host', 'mod', or nothing.
create or replace function public.live_power(p_stream uuid, p_user uuid)
returns text language sql stable security definer set search_path = public as $$
  select case when s.host_id = p_user then 'host'
    when exists (select 1 from public.live_mods m where m.host_id = s.host_id and m.user_id = p_user)
     and not exists (select 1 from public.live_bans b where b.stream_id = s.id and b.user_id = p_user)
     and not public.blocked_between(s.host_id, p_user) and public.suspended_until(p_user) is null and public.age_group(p_user) is distinct from 'child' then 'mod' end
    from public.live_streams s where s.id = p_stream;
$$;

-- Blocked words. People write round a list with capitals, accents, odd letters, digits, dots, spaces and stretching, so
-- both sides are brought to one plain form first. Written out by code point, so it works the same in every database.
create or replace function public.live_plain(p text)
returns text language sql immutable set search_path = public as $$
  -- Fancy letters become plain ones, then accents, invisible characters and skin tones go.
  select regexp_replace(regexp_replace(regexp_replace(
    regexp_replace(lower(normalize(coalesce(p, ''), NFKD)), '[\u0300-\u036f\u00ad\u200b-\u200f\u2060-\u2064\ufe00-\ufe0f\ufeff\U0001f3fb-\U0001f3ff]', '', 'g'),
    '(?<=[a-z])@(?=[a-z])', 'a', 'g'), '\$(?=[a-z])', 's', 'g'), '(?<=[a-z])[!|](?=[a-z])', 'i', 'g');
$$;
-- One space between words, and digits used as letters turned back: "Y0U  1D10T!!" is "you idiot".
create or replace function public.live_fold(p text)
returns text language sql immutable set search_path = public as $$
  select coalesce(string_agg(case when w ~ '[a-z]' then translate(w, '0134578', 'oieastb') else w end, ' ' order by n), '')
    from regexp_split_to_table(public.live_plain(p), '[\s\u0021-\u002f\u003a-\u0040\u005b-\u0060\u007b-\u00bf\u2000-\u206f\u3000-\u303f]+') with ordinality x(w, n) where w <> '';
$$;
-- The first of this host's words that a comment contains, or null. Whole words only, so a word inside a longer, innocent
-- one doesn't count. Emoji, and writing that puts no spaces between words, count anywhere.
create or replace function public.live_caught(p_host uuid, p_body text)
returns text language plpgsql stable security definer set search_path = public as $$
declare said text; glued text; pieces text[]; stretched text[]; got text;
begin
  if not exists (select 1 from public.live_words where host_id = p_host) then return null; end if;
  said := public.live_fold(p_body);
  -- "i d i o t": letters standing alone are joined up.
  select string_agg(case when char_length(w) = 1 then w else ' ' end, '' order by n) into glued from regexp_split_to_table(said, ' ') with ordinality x(w, n);
  -- "id.iot": what is left of each piece when the marks inside it go.
  select array_agg(replace(public.live_fold(w), ' ', '')) into pieces from regexp_split_to_table(public.live_plain(p_body), '\s+') w;
  -- "idiooot": three or more of a letter in a row.
  select array_agg(regexp_replace(w, '(.)\1+', '\1', 'g')) into stretched from unnest(pieces || string_to_array(said, ' ')) w where w ~ '(.)\1\1';
  select l.word into got from public.live_words l
   where l.host_id = p_host and (
     position(' ' || l.fold || ' ' in ' ' || said || ' ') > 0
     or (l.fold ~ '[\u0e00-\u0eff\u1000-\u11ff\u1780-\u17ff\u2190-\u2bff\u3040-\u30ff\u3400-\u9fff\ua960-\ua97f\uac00-\ud7ff\U0001f000-\U0003ffff]'
         and position(replace(l.fold, ' ', '') in replace(said, ' ', '')) > 0)
     or (char_length(l.fold) >= 3 and position(' ' in l.fold) = 0
         and (l.fold = any(pieces) or position(l.fold in glued) > 0 or position(l.fold in translate(glued, '0134578', 'oieastb')) > 0
              or regexp_replace(l.fold, '(.)\1+', '\1', 'g') = any(stretched))))
   order by l.created_at, l.fold limit 1;
  return got;
end $$;

-- Names, badges and counts are written by the server. The app used to send them, so anyone could speak as anyone.
create or replace function public.stamp_live_stream()
returns trigger language plpgsql set search_path = public as $$
begin
  if tg_op = 'INSERT' then
    perform public.live_may_act(new.host_id);
    new.host_handle := coalesce(public.handle_of(new.host_id), 'orbit');
    select avatar_url into new.host_avatar_url from public.orbit_profiles where id = new.host_id;
    new.status := 'live'; new.started_at := now(); new.ended_at := null;
    new.viewer_count := 0; new.peak_viewers := 0; new.total_reactions := 0;
    new.host_seen_at := now(); new.end_reason := null;
  elsif current_user = 'authenticated' then
    -- A host may change the title, pin a message or end it. The rest only moves through the functions below.
    new.host_id := old.host_id; new.host_handle := old.host_handle; new.host_avatar_url := old.host_avatar_url;
    new.room_name := old.room_name; new.started_at := old.started_at;
    new.viewer_count := old.viewer_count; new.peak_viewers := old.peak_viewers; new.total_reactions := old.total_reactions;
    new.host_seen_at := old.host_seen_at; new.end_reason := old.end_reason;
    if old.status = 'ended' then new.status := 'ended'; end if;
    if new.status = 'ended' then new.ended_at := coalesce(old.ended_at, now()); new.end_reason := coalesce(old.end_reason, 'host'); end if;
  end if;
  return new;
end $$;

create or replace function public.live_may_act(p_user uuid)
returns void language plpgsql stable security definer set search_path = public as $$
begin
  perform public.assert_not_suspended(p_user);
  -- Hosting, and joining somebody's stage, both put a person on camera in front of strangers.
  if public.limited_by_age(p_user) then
    raise exception '%', case when public.age_group(p_user) is null then 'Add your date of birth to be on camera in a live. If Orbit hasn''t asked, update the app.'
                              else 'Being on camera in a live is for people 18 and over' end;
  end if;
end $$;

-- "5 minutes", rounded up so that it is never too short.
create or replace function public.live_wait(p_until timestamptz)
returns text language sql stable set search_path = public as $$
  select case when secs < 60 then secs || ' seconds' when mins = 1 then 'a minute' when mins < 60 then mins || ' minutes' else ceil(mins / 60.0) || ' hours' end
    from (select secs, ceil(secs / 60.0)::int mins from (select greatest(1, ceil(extract(epoch from p_until - now()) / 5))::int * 5 secs) a) b;
$$;

create or replace function public.stamp_live_message()
returns trigger language plpgsql security definer set search_path = public as $$
declare s public.live_streams; last timestamptz; power text; quiet public.live_mutes; caught text;
begin
  select * into s from public.live_streams where id = new.stream_id;
  if s.id is null or s.status <> 'live' then raise exception 'This live has ended'; end if;
  perform public.assert_not_suspended(new.user_id);
  if not public.can_view_live(s.host_id, s.visibility)
     or exists (select 1 from public.live_bans where stream_id = s.id and user_id = new.user_id) then
    raise exception 'You cannot join this live';
  end if;
  new.author_handle := coalesce(public.handle_of(new.user_id), 'orbit');
  power := public.live_power(s.id, new.user_id);
  new.author_role := case when power = 'host' then 'host'
    when exists (select 1 from public.live_guests where stream_id = s.id and user_id = new.user_id and status = 'approved') then 'cohost'
    when power = 'mod' then 'mod' else 'viewer' end;
  new.created_at := now(); new.said_at := now();
  if power is distinct from 'host' then
    select * into quiet from public.live_mutes where stream_id = s.id and user_id = new.user_id and (until_at is null or until_at > now());
    if found then raise exception 'You can''t comment %.', case when quiet.until_at is null then 'in this live' else 'for ' || public.live_wait(quiet.until_at) end; end if;
  end if;
  if power is null and s.who_can_comment = 'none' then raise exception 'Comments are off right now.'; end if;
  if s.slow_mode_seconds > 0 and new.author_role = 'viewer' then
    select max(said_at) into last from public.live_messages where stream_id = s.id and user_id = new.user_id;
    if last > now() - make_interval(secs => s.slow_mode_seconds) then raise exception 'Slow mode is on. Wait a moment.'; end if;
  end if;
  perform public.assert_pace(new.user_id, 'live_say');
  if power is null then caught := public.live_caught(s.host_id, new.body); end if;
  new.state := case when caught is null then 'shown' else 'held' end;
  if caught is not null then insert into public.live_held values (new.id, caught); end if;
  -- Last, because it holds the room's clock until this is saved. That is what keeps messages in one order for everyone.
  -- A held comment gets no place in that order. It gets one when it is let through.
  new.seq := public.live_note(new.stream_id, p_chat => caught is null, p_room => caught is not null);
  return new;
end $$;

-- Whether the host can have this person on stage. Never say why not: it could be their age, or that they blocked the host.
create or replace function public.live_can_stand(s public.live_streams, p_user uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select p_user is distinct from s.host_id and exists (select 1 from public.orbit_profiles where id = p_user)
     and not public.blocked_between(s.host_id, p_user) and public.suspended_until(p_user) is null and not public.limited_by_age(p_user)
     and not exists (select 1 from public.live_bans where stream_id = s.id and user_id = p_user)
     and (not (public.privacy_of(s.host_id)).private_account or public.is_following(p_user, s.host_id))
     and case s.visibility when 'public' then true when 'followers' then public.is_following(p_user, s.host_id) when 'friends' then public.is_mutual_friend(p_user, s.host_id)
         when 'adults' then coalesce(public.age_group(p_user) = 'adult', false) else false end;
$$;

-- Every way onto the stage ends here, from any version of the app: asking and being let in, or being invited and saying
-- yes. Nobody stands on it without having said yes themselves.
create or replace function public.stamp_live_guest()
returns trigger language plpgsql security definer set search_path = public as $$
declare s public.live_streams; was text; others int;
begin
  if tg_op = 'UPDATE' then new.user_id := old.user_id; new.stream_id := old.stream_id; was := old.status; end if;
  new.user_handle := coalesce(public.handle_of(new.user_id), 'orbit');
  select avatar_url into new.user_avatar_url from public.orbit_profiles where id = new.user_id;
  new.updated_at := now();
  -- The host sees people in the order they asked, so nobody picks their own moment.
  new.requested_at := case when tg_op = 'INSERT' or (new.status is distinct from was and new.status in ('requested', 'invited')) then now() else old.requested_at end;
  new.about := case when new.status = 'requested' then left(trim(regexp_replace(coalesce(new.about, ''), '\s+', ' ', 'g')), 80) else '' end;
  new.said_no := case when new.status in ('requested', 'invited', 'approved') then false when was = 'invited' then new.status = 'left'
                      when tg_op = 'UPDATE' then old.said_no else false end;
  if new.status in ('declined', 'left', 'removed') or (new.status is not distinct from was and new.status <> 'requested') then return new; end if;
  select * into s from public.live_streams where id = new.stream_id for key share;
  if new.status = 'requested' then
    if new.about <> '' and public.live_caught(s.host_id, new.about) is not null then raise exception 'The host blocks some of those words. Change them and ask again.'; end if;
    if was is not distinct from 'requested' then return new; end if;
    perform public.live_may_act(new.user_id);
    if s.status <> 'live' or not s.allow_guests or not public.can_view_live(s.host_id, s.visibility)
       or exists (select 1 from public.live_bans where stream_id = s.id and user_id = new.user_id) then
      raise exception 'You cannot join this stage';
    end if;
    perform public.assert_pace(new.user_id, 'live_seat');
    return new;
  end if;
  if new.status = 'approved' and (was is null or was not in ('requested', 'invited') or (was = 'invited' and new.user_id is distinct from auth.uid())) then
    raise exception 'They have to say yes first';
  end if;
  -- An invitation holds a place, so a yes always fits. The clock is what changes to the stage wait in line for anyway.
  perform 1 from public.live_clock where stream_id = new.stream_id for update;
  select count(*) into others from public.live_guests where stream_id = new.stream_id and user_id <> new.user_id and status in ('approved', 'invited');
  if others >= 4 then raise exception 'The stage is full'; end if;
  return new;
end $$;

create or replace function public.check_live_vote()
returns trigger language plpgsql security definer set search_path = public as $$
declare p public.live_polls; s public.live_streams;
begin
  select * into p from public.live_polls where id = new.poll_id;
  select * into s from public.live_streams where id = p.stream_id;
  if not coalesce(p.is_active, false) or new.option_index >= jsonb_array_length(p.options) then raise exception 'This poll is closed'; end if;
  if not public.can_view_live(s.host_id, s.visibility) or exists (select 1 from public.live_bans where stream_id = s.id and user_id = new.user_id) then
    raise exception 'You cannot vote here';
  end if;
  return new;
end $$;

drop trigger if exists live_streams_stamp on public.live_streams;
create trigger live_streams_stamp before insert or update on public.live_streams for each row execute function public.stamp_live_stream();
drop trigger if exists live_messages_stamp on public.live_messages;
create trigger live_messages_stamp before insert on public.live_messages for each row execute function public.stamp_live_message();
drop trigger if exists live_guests_stamp on public.live_guests;
create trigger live_guests_stamp before insert or update on public.live_guests for each row execute function public.stamp_live_guest();
drop trigger if exists live_votes_check on public.live_poll_votes;
create trigger live_votes_check before insert or update on public.live_poll_votes for each row execute function public.check_live_vote();

-- Followers with a phone hear that someone went live. Coming back within half an hour is the same live to them.
-- Planned lives ("Planned lives" in docs/LIVE.md). One each, and gone once it starts, is called off, or an hour has passed
-- without its host.
create table if not exists public.live_dates (
  host_id    uuid primary key references public.orbit_profiles(id) on delete cascade,
  id         uuid not null unique default gen_random_uuid(),
  title      text not null check (char_length(title) between 1 and 80),
  topic      text not null default 'General' check (char_length(topic) <= 40),
  visibility text not null default 'public' check (visibility in ('public', 'followers', 'friends', 'adults')),
  starts_at  timestamptz not null,
  told_host  boolean not null default false,
  created_at timestamptz not null default now()
);
create index if not exists live_dates_starts_idx on public.live_dates (starts_at);
-- Who asked to be told. The host sees how many, never who.
create table if not exists public.live_reminders (
  date_id uuid not null references public.live_dates(id) on delete cascade,
  user_id uuid not null references public.orbit_profiles(id) on delete cascade,
  at      timestamptz not null default now(),
  primary key (date_id, user_id)
);
create index if not exists live_reminders_user_idx on public.live_reminders (user_id);
alter table public.alerts_due drop constraint if exists alerts_due_kind_check;
alter table public.alerts_due add constraint alerts_due_kind_check check (kind in ('message', 'comment', 'live', 'plan'));

-- Whether somebody else could watch. can_view_live answers that for whoever is asking.
create or replace function public.live_open_to(p_user uuid, p_host uuid, p_visibility text)
returns boolean language sql stable security definer set search_path = public as $$
  select not public.blocked_between(p_user, p_host) and case p_visibility
    when 'friends' then public.is_mutual_friend(p_user, p_host)
    when 'followers' then public.is_following(p_user, p_host)
    else (p_visibility = 'public' or coalesce(public.age_group(p_user) = 'adult', false))
     and (not coalesce((public.privacy_of(p_host)).private_account, false) or public.is_following(p_user, p_host)) end;
$$;

-- Tells followers, and whoever asked to be told about the live that was planned for now. Each of them once.
create or replace function public.queue_live_alerts()
returns trigger language plpgsql security definer set search_path = public as $$
declare d public.live_dates; quiet boolean;
begin
  quiet := not new.tell_followers or exists (select 1 from public.live_streams where host_id = new.host_id and id <> new.id and started_at > now() - interval '30 minutes');
  select * into d from public.live_dates where host_id = new.host_id and now() between starts_at - interval '30 minutes' and starts_at + interval '1 hour';
  insert into public.alerts_due (recipient_id, actor_id, kind, stream_id)
  select x.id, new.host_id, 'live', new.id from (
    select f.follower_id as id from public.follows f
     where not quiet and f.followed_id = new.host_id and f.follower_id is not null
       and public.wants_alert(f.follower_id, 'live') and not public.blocked_between(f.follower_id, new.host_id)
       -- Nobody hears about a live they can't watch.
       and (new.visibility <> 'friends' or public.is_mutual_friend(f.follower_id, new.host_id))
       and (new.visibility <> 'adults' or coalesce(public.age_group(f.follower_id) = 'adult', false))
    union
    -- Asking for this one counts, also with alerts about lives switched off.
    select r.user_id from public.live_reminders r
     where r.date_id = d.id and exists (select 1 from public.phone_devices p where p.user_id = r.user_id) and public.live_open_to(r.user_id, new.host_id, new.visibility)
  ) x;
  delete from public.live_dates where id = d.id;
  return new;
exception when others then
  raise warning 'live alerts were not queued: %', sqlerrm;
  return new;
end $$;
drop trigger if exists live_streams_alert on public.live_streams;
create trigger live_streams_alert after insert on public.live_streams for each row execute function public.queue_live_alerts();

create or replace function public.update_live_viewer_count(p_stream_id uuid, p_count integer)
returns integer language plpgsql security definer set search_path = public as $$
declare n int := greatest(coalesce(p_count, 0), 0); got int;
begin
  -- Older apps call this every few seconds while on air, which is also how the server hears from their hosts.
  update public.live_streams set viewer_count = n, peak_viewers = greatest(peak_viewers, n), host_seen_at = now()
   where id = p_stream_id and host_id = auth.uid() and status = 'live' returning viewer_count into got;
  if got is null then raise exception 'Only the host can do this'; end if;
  return got;
end $$;

-- Sparks come from the people watching. A host cannot add to their own.
create or replace function public.increment_live_reactions(p_stream_id uuid, p_delta integer default 1)
returns integer language plpgsql security definer set search_path = public as $$
declare got int;
begin
  if auth.uid() is null then raise exception 'Sign in'; end if;
  update public.live_streams set total_reactions = total_reactions + least(greatest(coalesce(p_delta, 1), 1), 20)
   where id = p_stream_id and status = 'live' and host_id <> auth.uid() and public.can_view_live(host_id, visibility)
  returning total_reactions into got;
  return got;
end $$;

-- The clock

-- Wakes live-push. The request leaves only if the change is saved. News must never get in the way of the change itself,
-- so whatever goes wrong here stays here.
create or replace function public.live_poke(p_stream uuid)
returns void language plpgsql security definer set search_path = public as $$
declare target text := (select value from public.server_settings where name = 'live_push_url');
begin
  if target is null then return; end if;
  perform net.http_post(url => target, body => jsonb_build_object('stream', p_stream), timeout_milliseconds => 5000);
exception when others then null;
end $$;

-- Moves the clock and returns the chat tick. While live-push has the room it looks again by itself, so a busy room
-- wakes it once, not once per comment.
create or replace function public.live_note(
  p_stream uuid, p_chat boolean default false, p_room boolean default false, p_pull uuid default null,
  p_kick uuid default null, p_demote uuid default null, p_close boolean default false, p_count boolean default false
) returns bigint language plpgsql security definer set search_path = public as $$
declare c public.live_clock;
begin
  -- Deleting a live takes its polls and guests with it, and those have nobody left to tell.
  if not exists (select 1 from public.live_streams where id = p_stream) then return 0; end if;
  insert into public.live_clock (stream_id) values (p_stream) on conflict do nothing;
  update public.live_clock set
    seq = seq + p_chat::int, rev = rev + p_room::int,
    pull = case when p_pull is null or p_pull = any(pull) then pull else pull || p_pull end,
    kick = case when p_kick is null or p_kick = any(kick) then kick else kick || p_kick end,
    demote = case when p_demote is null or p_demote = any(demote) then demote else demote || p_demote end,
    closing = closing or p_close, count_due = count_due or p_count,
    waiting_since = coalesce(waiting_since, clock_timestamp())
  where stream_id = p_stream returning * into c;
  if c.awake_until is null or c.awake_until < clock_timestamp() then
    update public.live_clock set awake_until = clock_timestamp() + interval '5 seconds', pump = null where stream_id = p_stream;
    perform public.live_poke(p_stream);
  end if;
  return c.seq;
end $$;

create or replace function public.live_stream_changed()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  -- Quiet feedback before anything that moves the clock, as everywhere.
  if tg_op = 'UPDATE' and new.status = 'ended' and old.status = 'live' then
    delete from public.live_together where stream_id = new.id; delete from public.live_friend_notes where stream_id = new.id;
    delete from public.live_nudges where stream_id = new.id;
  end if;
  -- Closing the stage to guests answers whoever was waiting. The people on it stay until the host takes them off.
  if tg_op = 'UPDATE' and old.allow_guests and not new.allow_guests then
    update public.live_guests set status = 'declined' where stream_id = new.id and status in ('requested', 'invited');
  end if;
  if tg_op = 'INSERT' then
    insert into public.live_clock (stream_id) values (new.id) on conflict do nothing;
    -- One live each. A crash can leave an old one behind.
    update public.live_streams set status = 'ended', ended_at = now(), end_reason = 'replaced' where host_id = new.host_id and id <> new.id and status = 'live';
  elsif (new.status, new.title, new.topic, new.visibility, new.allow_guests, new.slow_mode_seconds, new.who_can_comment, new.asks_open, new.cover, new.rules, new.layout, new.heard_at, new.pinned_message_id, new.pinned_message_text, new.viewer_count, new.host_handle)
     is distinct from (old.status, old.title, old.topic, old.visibility, old.allow_guests, old.slow_mode_seconds, old.who_can_comment, old.asks_open, old.cover, old.rules, old.layout, old.heard_at, old.pinned_message_id, old.pinned_message_text, old.viewer_count, old.host_handle) then
    perform public.live_note(new.id, p_room => true, p_close => new.status = 'ended' and old.status = 'live');
  end if;
  return null;
end $$;
drop trigger if exists live_streams_changed on public.live_streams;
create trigger live_streams_changed after insert or update on public.live_streams for each row execute function public.live_stream_changed();

create or replace function public.live_message_changed()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if new.state is distinct from old.state then new.seq := public.live_note(new.stream_id, p_chat => true); end if;
  return new;
end $$;
drop trigger if exists live_messages_changed on public.live_messages;
create trigger live_messages_changed before update on public.live_messages for each row execute function public.live_message_changed();

create or replace function public.live_poll_changed()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  perform public.live_note(case when tg_op = 'DELETE' then old.stream_id else new.stream_id end, p_room => true);
  return null;
end $$;
drop trigger if exists live_polls_changed on public.live_polls;
create trigger live_polls_changed after insert or update or delete on public.live_polls for each row execute function public.live_poll_changed();

create or replace function public.live_vote_changed()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  perform public.live_note((select stream_id from public.live_polls where id = new.poll_id), p_room => true);
  return null;
end $$;
drop trigger if exists live_votes_changed on public.live_poll_votes;
create trigger live_votes_changed after insert or update on public.live_poll_votes for each row execute function public.live_vote_changed();

create or replace function public.live_guest_changed()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if tg_op = 'UPDATE' and new.status = old.status then return null; end if;
  perform public.live_note(new.stream_id, p_room => true, p_pull => new.user_id,
    p_demote => case when tg_op = 'UPDATE' and old.status = 'approved' then new.user_id end);
  return null;
end $$;
drop trigger if exists live_guests_changed on public.live_guests;
create trigger live_guests_changed after insert or update on public.live_guests for each row execute function public.live_guest_changed();

-- Everything that touches a live's questions takes turns, so the line can't be too long or hold the same one twice.
create or replace function public.live_asks_lock(p_stream uuid)
returns void language sql security definer set search_path = public as $$
  select pg_advisory_xact_lock(hashtextextended('live_asks' || p_stream, 0));
$$;

-- Being removed takes everything with it: the connection, the place on stage and what they said.
-- Several people can act on the same comments at once now, so the clock is taken before any comment.
create or replace function public.live_remove_person(p_stream uuid, p_user uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  -- The line first. Taking someone off the stage already moves the clock, and whoever has the line is waiting for that.
  perform public.live_asks_lock(p_stream);
  delete from public.live_together where stream_id = p_stream and user_id = p_user; delete from public.live_friend_notes where stream_id = p_stream and user_id = p_user;
  -- Before the stage for the same reason. The host saying "I heard" has these rows and waits for the clock.
  delete from public.live_nudges where stream_id = p_stream and user_id = p_user;
  update public.live_guests set status = 'removed' where stream_id = p_stream and user_id = p_user and status in ('requested', 'invited', 'approved');
  update public.live_asks set state = 'removed' where stream_id = p_stream and user_id = p_user and state in ('waiting', 'held', 'on');
  if found then perform public.live_note(p_stream, p_room => true); end if;
  perform 1 from public.live_clock where stream_id = p_stream for update;
  update public.live_messages set state = 'removed' where stream_id = p_stream and user_id = p_user and state <> 'removed';
  perform public.live_note(p_stream, p_kick => p_user);
end $$;

create or replace function public.live_ban_added()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  perform public.live_remove_person(new.stream_id, new.user_id);
  perform public.live_record(new.stream_id, new.banned_by, 'remove', new.user_id);
  return null;
end $$;
drop trigger if exists live_bans_added on public.live_bans;
create trigger live_bans_added after insert on public.live_bans for each row execute function public.live_ban_added();

-- A host who blocks someone, from anywhere in Orbit, removes them from the live they are hosting. A viewer who blocks
-- the host has already lost the right to watch, and is told to look again.
create or replace function public.live_block_added()
returns trigger language plpgsql security definer set search_path = public as $$
declare s uuid;
begin
  delete from public.live_mods where (host_id, user_id) in ((new.blocker_id, new.blocked_id), (new.blocked_id, new.blocker_id));
  for s in select id from public.live_streams where host_id = new.blocker_id and status = 'live' loop
    perform public.live_remove_person(s, new.blocked_id);
  end loop;
  for s in select id from public.live_streams where host_id = new.blocked_id and status = 'live' loop
    perform public.live_note(s, p_pull => new.blocker_id);
  end loop;
  return null;
end $$;
drop trigger if exists blocks_reach_live on public.blocks;
create trigger blocks_reach_live after insert on public.blocks for each row execute function public.live_block_added();

-- Dead lives

-- Ends every live whose host has not been heard from for two minutes. It ended when they were last heard.
create or replace function public.live_sweep()
returns int language plpgsql security definer set search_path = public as $$
declare n int;
begin
  update public.live_streams set status = 'ended', ended_at = greatest(started_at, host_seen_at), end_reason = 'quiet'
   where status = 'live' and host_seen_at < now() - interval '2 minutes';
  get diagnostics n = row_count;
  delete from public.live_dates where starts_at < now() - interval '1 hour';
  -- Written at the very moment a live ended.
  delete from public.live_friend_notes n using public.live_streams s where s.id = n.stream_id and s.status <> 'live';
  delete from public.live_together g using public.live_streams s where s.id = g.stream_id and s.status <> 'live';
  -- A quarter of an hour before, the host's own phone says so.
  with soon as (update public.live_dates set told_host = true where not told_host and starts_at <= now() + interval '15 minutes' returning host_id)
  insert into public.alerts_due (recipient_id, actor_id, kind)
  select s.host_id, s.host_id, 'plan' from soon s where exists (select 1 from public.phone_devices p where p.user_id = s.host_id);
  return n;
end $$;

-- What is coming in the next week and this person could watch: their own first, then people they follow, then the soonest.
-- asked is only there for the host.
create or replace function public.live_dates_near()
returns jsonb language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_agg(to_jsonb(x) order by x.starts_at, x.id), '[]') from (
    select d.id, d.host_id, public.handle_of(d.host_id) as host_handle, d.title, d.topic, d.visibility, d.starts_at,
           d.host_id is not distinct from auth.uid() as mine,
           exists (select 1 from public.live_reminders r where r.date_id = d.id and r.user_id = auth.uid()) as reminded,
           case when d.host_id = auth.uid() then (select count(*) from public.live_reminders r where r.date_id = d.id) end as asked
      from public.live_dates d
     where d.starts_at > now() - interval '1 hour'
       and (d.host_id = auth.uid() or (d.starts_at < now() + interval '7 days' and public.suspended_until(d.host_id) is null and public.can_view_live(d.host_id, d.visibility)))
     order by d.host_id is not distinct from auth.uid() desc, coalesce(public.is_following(auth.uid(), d.host_id), false) desc, d.starts_at limit 30) x;
$$;

-- What a shared link shows to somebody without the app, for the page mebs.app/nalipo/live/<handle>. Only what is open to
-- everyone, and only somebody who hosts: live now, with a plan, or live before. Anyone else gives the same answer as a
-- name that doesn't exist, so it can't be used to look people up or to find out who is young.
create or replace function public.live_card(p_handle text)
returns jsonb language sql stable security definer set search_path = public as $$
  select jsonb_build_object('handle', p.username, 'name', p.display_name, 'avatar', nullif(p.avatar_url, ''), 'live', l.doc, 'next', d.doc)
    from public.orbit_profiles p
    left join lateral (select jsonb_build_object('title', s.title, 'cover', s.cover, 'watching', s.viewer_count, 'started_at', s.started_at) as doc
                         from public.live_streams s where s.host_id = p.id and s.status = 'live' and s.visibility = 'public' order by s.started_at desc limit 1) l on true
    left join lateral (select jsonb_build_object('title', x.title, 'starts_at', x.starts_at) as doc
                         from public.live_dates x where x.host_id = p.id and x.visibility = 'public' and x.starts_at > now() - interval '1 hour') d on true
   where lower(p.username) = lower(p_handle)
     and not public.limited_by_age(p.id) and public.suspended_until(p.id) is null and not coalesce((public.privacy_of(p.id)).private_account, false)
     and (l.doc is not null or d.doc is not null or exists (select 1 from public.live_streams o where o.host_id = p.id and o.visibility = 'public'));
$$;

-- Plans a live, or changes the one that is planned. Whoever asked to be told stays on the list.
create or replace function public.live_date_set(p_title text, p_topic text, p_visibility text, p_at timestamptz)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); words text := left(trim(coalesce(p_title, '')), 80);
begin
  if me is null then raise exception 'Sign in to plan a live'; end if;
  perform public.live_may_act(me);
  if words = '' then raise exception 'Add a title, so people know what it is about'; end if;
  if p_visibility is null or p_visibility not in ('public', 'followers', 'friends', 'adults') then raise exception 'Update Orbit to plan that'; end if;
  if p_at is null or p_at < now() + interval '5 minutes' then raise exception 'That is too soon. Go live now, or pick a later time.'; end if;
  if p_at > now() + interval '30 days' then raise exception 'You can plan up to 30 days ahead'; end if;
  perform public.assert_pace(me, 'live_date');
  insert into public.live_dates as d (host_id, title, topic, visibility, starts_at) values (me, words, left(coalesce(nullif(trim(p_topic), ''), 'General'), 40), p_visibility, p_at)
  on conflict (host_id) do update set title = excluded.title, topic = excluded.topic, visibility = excluded.visibility, starts_at = excluded.starts_at,
    told_host = d.told_host and d.starts_at = excluded.starts_at;
end $$;

create or replace function public.live_date_drop()
returns void language sql security definer set search_path = public as $$
  delete from public.live_dates where host_id = auth.uid();
$$;

create or replace function public.live_remind(p_date uuid, p_on boolean default true)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); d public.live_dates;
begin
  if me is null then raise exception 'Sign in to be reminded'; end if;
  if not coalesce(p_on, true) then delete from public.live_reminders where date_id = p_date and user_id = me; return; end if;
  select * into d from public.live_dates where id = p_date;
  if d.id is null or not public.can_view_live(d.host_id, d.visibility) then raise exception 'This live is no longer planned'; end if;
  if d.host_id = me then raise exception 'This is your own live. Orbit reminds you 15 minutes before.'; end if;
  perform public.assert_pace(me, 'live_remind');
  insert into public.live_reminders (date_id, user_id) values (d.id, me) on conflict do nothing;
end $$;

-- The streaming service says a room has closed. It may be wrong for a moment while a host reconnects.
create or replace function public.live_room_closed(p_room text)
returns boolean language plpgsql security definer set search_path = public as $$
begin
  update public.live_streams set status = 'ended', ended_at = greatest(started_at, host_seen_at), end_reason = 'quiet'
   where room_name = p_room and status = 'live' and host_seen_at < now() - interval '20 seconds';
  return found;
end $$;

-- What phones ask for

-- Everything about a room that everyone in it may know, apart from chat. Names match the tables.
create or replace function public.live_room_doc(p_stream uuid)
returns jsonb language sql stable security definer set search_path = public as $$
  select jsonb_build_object(
    'stream', to_jsonb(s) - 'host_seen_at' - 'tell_followers',
    'poll', (select to_jsonb(p) || jsonb_build_object('counts', (
               select jsonb_agg((select count(*) from public.live_poll_votes v where v.poll_id = p.id and v.option_index = i) order by i)
                 from generate_series(0, jsonb_array_length(p.options) - 1) i))
               from public.live_polls p where p.stream_id = s.id and p.is_active order by p.created_at desc limit 1),
    'guests', coalesce((select jsonb_agg(to_jsonb(g) - 'about' - 'said_no' order by g.requested_at) from public.live_guests g where g.stream_id = s.id and g.status = 'approved'), '[]'))
  from public.live_streams s where s.id = p_stream;
$$;

-- People asking to come on stage, and people the host invited who haven't answered. For whoever runs the live.
create or replace function public.live_asking(p_stream uuid)
returns jsonb language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_agg(to_jsonb(g) - 'said_no' order by g.requested_at), '[]') from public.live_guests g where g.stream_id = p_stream and g.status in ('requested', 'invited');
$$;

create or replace function public.live_message_json(m public.live_messages)
returns jsonb language sql immutable set search_path = public as $$
  select to_jsonb(m) - 'said_at' || case when m.state = 'removed' then '{"body": ""}'::jsonb else '{}'::jsonb end;
$$;

-- The questions everyone in the room may know: the one on the screen, the top of the line with its words, and the whole
-- line as the first letters of each id, so every phone can tell its own place. Two people who blocked each other never
-- receive each other's words. For one person (p_me) such a question is left out. For everyone at once (p_present), it
-- goes without its words, and phones that haven't seen them ask for themselves, once.
create or replace function public.live_asks_doc(p_stream uuid, p_me uuid default null, p_present uuid[] default null)
returns jsonb language sql stable security definer set search_path = public as $$
  with line as (
    select a.*, p.username, row_number() over (order by a.votes desc, a.created_at, a.id) place,
           p_me is not null and public.blocked_between(p_me, a.user_id) mine_not,
           p_present is not null and exists (select 1 from public.blocks b where (b.blocker_id = a.user_id and b.blocked_id = any(p_present)) or (b.blocked_id = a.user_id and b.blocker_id = any(p_present))) hush
      from public.live_asks a left join public.orbit_profiles p on p.id = a.user_id
     where a.stream_id = p_stream and a.state in ('waiting', 'on')
  ), told as (
    select state, place, mine_not, id, jsonb_strip_nulls(case when hush then jsonb_build_object('id', id, 'votes', votes, 'hush', true)
      else jsonb_build_object('id', id, 'user_id', user_id, 'handle', username, 'body', body, 'votes', votes) end) doc from line
  )
  select case when s.asks_open is null then null else jsonb_build_object(
    'on', (select doc from told where state = 'on' and not mine_not limit 1),
    'top', coalesce((select jsonb_agg(doc order by place) from (select * from told where state = 'waiting' and not mine_not order by place limit 20) t), '[]'),
    'line', coalesce((select jsonb_agg(left(id::text, 8) order by place) from told where state = 'waiting'), '[]')) end
  from public.live_streams s where s.id = p_stream;
$$;

-- What only the host and moderators see: comments that wait for a yes, who can't speak or come in, and who did what.
create or replace function public.live_desk(p_stream uuid)
returns jsonb language sql stable security definer set search_path = public as $$
  select jsonb_build_object(
    'held', coalesce((select jsonb_agg(jsonb_build_object('id', m.id, 'user_id', m.user_id, 'handle', m.author_handle, 'body', m.body, 'word', m.word) order by m.said_at)
      from (select m.*, h.word from public.live_messages m left join public.live_held h on h.message_id = m.id where m.stream_id = s.id and m.state = 'held' order by m.said_at limit 20) m), '[]'),
    'held_count', (select count(*) from public.live_messages m where m.stream_id = s.id and m.state = 'held'),
    'asks', coalesce((select jsonb_agg(jsonb_build_object('id', a.id, 'user_id', a.user_id, 'handle', a.username, 'body', a.body, 'word', a.held_for) order by a.created_at)
      from (select a.*, p.username from public.live_asks a left join public.orbit_profiles p on p.id = a.user_id where a.stream_id = s.id and a.state = 'held' order by a.created_at limit 20) a), '[]'),
    'muted', coalesce((select jsonb_agg(jsonb_build_object('user_id', q.user_id, 'handle', q.username, 'ms', ceil(extract(epoch from q.until_at - now()) * 1000)) order by q.created_at desc)
      from (select q.*, p.username from public.live_mutes q join public.orbit_profiles p on p.id = q.user_id where q.stream_id = s.id and (q.until_at is null or q.until_at > now()) order by q.created_at desc limit 50) q), '[]'),
    'removed', coalesce((select jsonb_agg(jsonb_build_object('user_id', b.user_id, 'handle', b.username) order by b.created_at desc)
      from (select b.*, p.username from public.live_bans b join public.orbit_profiles p on p.id = b.user_id where b.stream_id = s.id order by b.created_at desc limit 50) b), '[]'),
    'mods', coalesce((select jsonb_agg(jsonb_build_object('user_id', p.id, 'handle', p.username) order by d.created_at) from public.live_mods d join public.orbit_profiles p on p.id = d.user_id where d.host_id = s.host_id), '[]'),
    'log', coalesce((select jsonb_agg(jsonb_strip_nulls(jsonb_build_object('id', a.id, 'by', b.username, 'what', a.what, 'who', p.username, 'words', nullif(left(a.words, 80), ''), 'amount', a.amount, 'at', a.created_at)) order by a.id desc)
      from (select * from public.live_actions a where a.stream_id = s.id order by a.id desc limit 20) a left join public.orbit_profiles b on b.id = a.by_id left join public.orbit_profiles p on p.id = a.target_id), '[]'))
  from public.live_streams s where s.id = p_stream;
$$;

-- What the people watching quietly asked for in the last two minutes. 0 stands for one or two: in a small room the exact
-- number would say who it was.
create or replace function public.live_nudges_doc(p_stream uuid)
returns jsonb language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_object_agg(x.what, case when x.n < 3 then 0 else x.n end), '{}')
    from (select what, count(*) n from public.live_nudges where stream_id = p_stream and at > now() - interval '2 minutes' group by what) x;
$$;

-- Two people who follow each other and haven't blocked each other.
create or replace function public.live_friend_of(p_a uuid, p_b uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select public.is_mutual_friend(p_a, p_b) and not public.blocked_between(p_a, p_b);
$$;

-- Friends who are watching together with this person, and what they wrote since this person opened it. Null for whoever
-- hasn't. Everybody sees their own friends and nobody else's, so two people can answer the same person without seeing
-- each other.
create or replace function public.live_friends_doc(p_stream uuid)
returns jsonb language sql stable security definer set search_path = public as $$
  select jsonb_build_object(
    'here', coalesce((select jsonb_agg(jsonb_build_object('id', t.user_id, 'handle', public.handle_of(t.user_id)) order by t.joined_at, t.user_id)
                        from public.live_together t where t.stream_id = p_stream and t.seen_at > now() - interval '70 seconds' and public.live_friend_of(auth.uid(), t.user_id)), '[]'),
    'notes', coalesce((select jsonb_agg(jsonb_build_object('id', n.id, 'user_id', n.user_id, 'handle', public.handle_of(n.user_id), 'body', n.body, 'at', n.at) order by n.at, n.id)
                         from (select * from public.live_friend_notes x where x.stream_id = p_stream and x.at >= g.joined_at
                                and (x.user_id = auth.uid() or public.live_friend_of(auth.uid(), x.user_id)) order by x.at desc limit 50) n), '[]'))
    from public.live_together g where g.stream_id = p_stream and g.user_id = auth.uid();
$$;

-- The one call a phone makes: here is the last I know, what did I miss? It replaces six that ran all the time.
-- p_seq and p_rev are the last ticks it has, or null on arrival. A host adds whether they are on air and how many people
-- their phone sees. The answer says when to ask again: rarely while push works, often while it doesn't.
create or replace function public.live_sync(
  p_stream uuid, p_seq bigint default null, p_rev bigint default null, p_on_air boolean default false, p_present int default null
) returns jsonb language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid(); s public.live_streams; c public.live_clock; hosting boolean; late boolean; fresh boolean;
  seat public.live_guests; chat jsonb; power text; quiet public.live_mutes;
begin
  if me is null then raise exception 'Sign in to watch live'; end if;
  select * into s from public.live_streams where id = p_stream;
  if s.id is null or not public.can_view_live(s.host_id, s.visibility) then raise exception 'This live isn''t available'; end if;
  if exists (select 1 from public.live_bans where stream_id = s.id and user_id = me) then
    return jsonb_build_object('me', jsonb_build_object('banned', true));
  end if;
  hosting := s.host_id = me;
  -- Before anything that moves the clock, as everywhere.
  update public.live_together set seen_at = now() where stream_id = s.id and user_id = me and seen_at < now() - interval '15 seconds';
  if s.status = 'live' then
    if hosting and p_on_air then
      update public.live_streams set host_seen_at = now() where id = s.id and host_seen_at < now() - interval '5 seconds';
      -- The streaming service counts the room. The host's phone only says when it is worth counting again, and stands
      -- in when that count is not arriving.
      select * into c from public.live_clock where stream_id = s.id;
      if c.counted_at is null or c.counted_at < now() - interval '30 seconds' or p_present is distinct from s.viewer_count then
        if c.counted_at is null or c.counted_at < now() - interval '75 seconds' then
          update public.live_streams set viewer_count = least(greatest(coalesce(p_present, 0), 0), 100000), peak_viewers = greatest(peak_viewers, least(coalesce(p_present, 0), 100000)) where id = s.id;
        end if;
        perform public.live_note(s.id, p_count => true);
      end if;
    elsif s.host_seen_at < now() - interval '2 minutes' then
      perform public.live_sweep();
    end if;
  end if;
  -- The tick first, then what it covers. Anything saved after this moment comes with the next tick.
  select * into c from public.live_clock where stream_id = s.id;
  late := c.waiting_since < clock_timestamp() - interval '6 seconds';
  -- News is stuck. Try to wake live-push again.
  if late and (c.awake_until is null or c.awake_until < clock_timestamp()) then perform public.live_note(s.id); end if;
  fresh := p_seq is null or p_seq > c.seq or c.seq - p_seq > 200;
  select jsonb_agg(public.live_message_json(q.m) order by (q.m).seq, (q.m).created_at) into chat from (
    select m from public.live_messages m
     where m.stream_id = s.id and m.seq <= c.seq and (fresh or m.seq > p_seq) and not public.blocked_with_me(m.user_id)
       -- A comment that waits for the host is shown to whoever wrote it, marked as waiting.
       and (m.state = 'shown' or (m.state = 'removed' and not fresh) or (m.state = 'held' and m.user_id = me))
     order by m.seq desc limit 100) q;
  select * into seat from public.live_guests where stream_id = s.id and user_id = me;
  power := public.live_power(s.id, me);
  select * into quiet from public.live_mutes where stream_id = s.id and user_id = me and (until_at is null or until_at > now());
  return jsonb_strip_nulls(jsonb_build_object(
    'every', case when s.status <> 'live' then 60000 when hosting then 10000 when late then 3000 else 25000 end,
    'key', (select public from public.server_keys where name = 'live'),
    'seq', c.seq, 'rev', c.rev, 'reset', fresh, 'chat', coalesce(chat, '[]'),
    'room', case when p_rev is distinct from c.rev then public.live_room_doc(s.id) || jsonb_build_object('asks', public.live_asks_doc(s.id, p_me => me)) end,
    'asking', case when hosting then public.live_asking(s.id) end,
    'desk', case when power is not null then public.live_desk(s.id) end,
    'nudges', case when hosting then public.live_nudges_doc(s.id) end,
    'friends', public.live_friends_doc(s.id),
    -- muted is how many milliseconds are left, or -1 for the rest of the live. A phone's clock can be wrong.
    'me', jsonb_build_object('banned', false, 'mod', case when power = 'mod' then true end,
      'muted', case when quiet.user_id is null then null when quiet.until_at is null then -1 else ceil(extract(epoch from quiet.until_at - now()) * 1000) end, 'seat', seat.status, 'seat_id', seat.id,
      'nudged', (select jsonb_agg(n.what order by n.what) from public.live_nudges n where n.stream_id = s.id and n.user_id = me and n.at > now() - interval '2 minutes'),
      'asks', (select jsonb_agg(jsonb_build_object('id', a.id, 'body', a.body, 'state', a.state) order by a.created_at) from public.live_asks a where a.stream_id = s.id and a.user_id = me and a.state in ('waiting', 'held', 'on')),
      'asked', (select jsonb_agg(v.ask_id) from public.live_ask_votes v join public.live_asks a on a.id = v.ask_id where a.stream_id = s.id and a.state in ('waiting', 'on') and v.user_id = me),
      'vote', (select v.option_index from public.live_poll_votes v join public.live_polls p on p.id = v.poll_id
                where p.stream_id = s.id and p.is_active and v.user_id = me order by p.created_at desc limit 1))));
end $$;

-- "Slower", without a word in the chat. Pressing again takes it back.
create or replace function public.live_nudge(p_stream uuid, p_what text, p_on boolean default true)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.live_streams;
begin
  if me is null then raise exception 'Sign in to tell the host'; end if;
  select * into s from public.live_streams where id = p_stream;
  if s.id is null or s.status <> 'live' then raise exception 'This live has ended'; end if;
  if s.host_id = me then raise exception 'This is for people watching'; end if;
  if p_what is null or p_what not in ('again', 'slower', 'closer', 'loving') then raise exception 'Update Orbit to send that'; end if;
  if not coalesce(p_on, true) then
    delete from public.live_nudges where stream_id = s.id and user_id = me and what = p_what;
  else
    perform public.assert_not_suspended(me);
    if not public.can_view_live(s.host_id, s.visibility) or exists (select 1 from public.live_bans where stream_id = s.id and user_id = me) then raise exception 'You cannot join this live'; end if;
    perform public.assert_pace(me, 'live_nudge');
    insert into public.live_nudges (stream_id, user_id, what) values (s.id, me, p_what) on conflict (stream_id, user_id, what) do update set at = now();
  end if;
  -- Only the host's phone is told to ask, and at most every two seconds. Whatever comes in between, it hears when it next
  -- asks by itself. The room hears nothing.
  update public.live_clock set nudged_at = clock_timestamp() where stream_id = s.id and (nudged_at is null or nudged_at < clock_timestamp() - interval '2 seconds');
  if found then perform public.live_note(s.id, p_pull => s.host_id); end if;
end $$;

-- Tells the phones of somebody's friends in this live to ask again. Nobody else's phone hears that anything happened.
create or replace function public.live_friends_wake(p_stream uuid, p_user uuid)
returns int language plpgsql security definer set search_path = public as $$
declare f uuid; n int := 0;
begin
  for f in select t.user_id from public.live_together t where t.stream_id = p_stream and t.seen_at > now() - interval '70 seconds' and public.live_friend_of(p_user, t.user_id) order by t.user_id limit 100 loop
    perform public.live_note(p_stream, p_pull => f); n := n + 1;
  end loop;
  return n;
end $$;

-- Opening it shows a person to their friends here. Closing it hides them again.
create or replace function public.live_watch_together(p_stream uuid, p_on boolean default true)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.live_streams;
begin
  if me is null then raise exception 'Sign in to watch with friends'; end if;
  if not coalesce(p_on, true) then
    delete from public.live_together where stream_id = p_stream and user_id = me;
    if found then perform public.live_friends_wake(p_stream, me); end if;
    return;
  end if;
  select * into s from public.live_streams where id = p_stream;
  if s.id is null or s.status <> 'live' then raise exception 'This live has ended'; end if;
  if s.host_id = me then raise exception 'This is for people watching'; end if;
  if not public.can_view_live(s.host_id, s.visibility) or exists (select 1 from public.live_bans where stream_id = s.id and user_id = me) then raise exception 'You cannot join this live'; end if;
  insert into public.live_together (stream_id, user_id) values (s.id, me) on conflict (stream_id, user_id) do nothing;
  if found then perform public.live_friends_wake(s.id, me); end if;
end $$;

-- A few words to friends in this live. The host and moderators can't read them, and a friend can report them.
create or replace function public.live_friend_say(p_stream uuid, p_id uuid, p_body text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); n public.live_friend_notes; words text := left(trim(coalesce(p_body, '')), 300);
begin
  if me is null then raise exception 'Sign in to watch with friends'; end if;
  select * into n from public.live_friend_notes where id = p_id;
  if n.id is null then
    if words = '' then raise exception 'Write something first'; end if;
    if not exists (select 1 from public.live_together t join public.live_streams s on s.id = t.stream_id where t.stream_id = p_stream and t.user_id = me and s.status = 'live' and public.can_view_live(s.host_id, s.visibility)) then raise exception 'You are no longer watching with friends here'; end if;
    perform public.assert_not_suspended(me);
    if not exists (select 1 from public.live_together t where t.stream_id = p_stream and t.seen_at > now() - interval '70 seconds' and public.live_friend_of(me, t.user_id)) then raise exception 'None of your friends are here right now'; end if;
    perform public.assert_pace(me, 'live_friend');
    insert into public.live_friend_notes (id, stream_id, user_id, body) values (p_id, p_stream, me, words) returning * into n;
    perform public.live_friends_wake(p_stream, me);
  elsif n.user_id <> me or n.stream_id <> p_stream then raise exception 'Couldn''t send that';
  end if;
  return jsonb_build_object('id', n.id, 'user_id', n.user_id, 'handle', public.handle_of(me), 'body', n.body, 'at', n.at);
end $$;

-- The host heard it. Everyone who asked is told, and the count starts again.
create or replace function public.live_heard(p_stream uuid, p_what text)
returns void language plpgsql security definer set search_path = public as $$
declare s public.live_streams;
begin
  -- The live first, as everywhere, or ending it at the same moment could wait for this and this for that.
  select * into s from public.live_streams where id = p_stream and host_id = auth.uid() and status = 'live' for no key update;
  if s.id is null then raise exception 'Only the host can do that'; end if;
  delete from public.live_nudges where stream_id = s.id and what = p_what;
  update public.live_streams set heard = p_what, heard_at = clock_timestamp() where id = s.id;
end $$;

-- Who the host could invite, of the people watching (p_present, which the host's phone knows). Only friends, and people
-- who have said something in this live: nobody who watches quietly is pointed out to the host.
create or replace function public.live_could_invite(p_stream uuid, p_present uuid[])
returns jsonb language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_agg(jsonb_build_object('id', x.id, 'name', x.username, 'friend', x.friend, 'no', x.said_no) order by x.said_no, x.friend desc, x.spoke desc nulls last, x.username), '[]') from (
    select p.id, p.username, public.is_mutual_friend(p.id, s.host_id) friend, coalesce(g.said_no, false) said_no,
           (select max(m.seq) from public.live_messages m where m.stream_id = s.id and m.user_id = p.id and m.state = 'shown') spoke
      from public.live_streams s
      join public.orbit_profiles p on p.id = any(p_present[1:300])
      left join public.live_guests g on g.stream_id = s.id and g.user_id = p.id
     where s.id = p_stream and s.host_id = auth.uid() and s.status = 'live' and s.allow_guests
       and coalesce(g.status, 'left') not in ('requested', 'invited', 'approved') and public.live_can_stand(s, p.id)
     order by 3 desc, 5 desc nulls last limit 40) x
   where x.friend or x.spoke is not null;
$$;

-- The host asks someone up. Says how it stands now: 'invited', or 'approved' when they had already asked to join.
create or replace function public.live_invite(p_stream uuid, p_user uuid)
returns text language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.live_streams; g public.live_guests;
begin
  select * into s from public.live_streams where id = p_stream and host_id = me and status = 'live';
  if s.id is null then raise exception 'Only the host can invite people'; end if;
  if not s.allow_guests then raise exception 'Turn on guests first'; end if;
  select * into g from public.live_guests where stream_id = s.id and user_id = p_user for update;
  if g.status in ('approved', 'invited') then return g.status; end if;
  if not public.live_can_stand(s, p_user) then raise exception 'They can''t come on stage right now'; end if;
  if g.status = 'requested' then
    update public.live_guests set status = 'approved' where id = g.id;
    return 'approved';
  end if;
  if g.said_no then raise exception 'They said not now. They can still ask to join.'; end if;
  if not public.is_mutual_friend(p_user, me) and not exists (select 1 from public.live_messages where stream_id = s.id and user_id = p_user and state = 'shown') then
    raise exception 'You can invite friends, and people who have commented';
  end if;
  perform public.assert_pace(me, 'live_invite');
  insert into public.live_guests (stream_id, user_id, user_handle, status) values (s.id, p_user, '', 'invited')
  on conflict (stream_id, user_id) do update set status = 'invited';
  return 'invited';
end $$;

-- "Go on stage", from the person who was invited. Whether they may be on camera is looked at now, not when they were invited.
create or replace function public.live_go_on(p_stream uuid)
returns text language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.live_streams; g public.live_guests;
begin
  select * into g from public.live_guests where stream_id = p_stream and user_id = me for update;
  if g.status = 'approved' then return 'approved'; end if;
  if g.status is distinct from 'invited' then raise exception 'That invitation has ended'; end if;
  select * into s from public.live_streams where id = p_stream;
  if s.status <> 'live' then raise exception 'This live has ended'; end if;
  perform public.live_may_act(me);
  if not s.allow_guests or not public.can_view_live(s.host_id, s.visibility) then raise exception 'You cannot join this stage'; end if;
  update public.live_guests set status = 'approved' where id = g.id;
  return 'approved';
end $$;

-- Says something in a live. The phone picks the id, so sending again after a lost answer never says it twice.
create or replace function public.live_say(p_stream uuid, p_id uuid, p_body text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); m public.live_messages;
begin
  if me is null then raise exception 'Sign in to comment'; end if;
  select * into m from public.live_messages where id = p_id;
  if m.id is null then
    if coalesce(trim(p_body), '') = '' then raise exception 'Write something first'; end if;
    insert into public.live_messages (id, stream_id, user_id, author_handle, body) values (p_id, p_stream, me, '', left(trim(p_body), 300)) returning * into m;
  elsif m.user_id <> me or m.stream_id <> p_stream then raise exception 'Couldn''t send that';
  end if;
  return public.live_message_json(m);
end $$;

-- Questions

-- Everything that decides whether a question may join the line. p_user is null when an older app sent it through the host.
create or replace function public.live_ask_add(s public.live_streams, p_user uuid, p_id uuid, p_body text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare said text := left(regexp_replace(trim(coalesce(p_body, '')), '\s+', ' ', 'g'), 140); f text := public.live_fold(p_body); a public.live_asks; caught text; power text := public.live_power(s.id, p_user);
begin
  if f = '' then raise exception 'Write a question first'; end if;
  perform public.live_asks_lock(s.id);
  select * into a from public.live_asks where stream_id = s.id and fold = f and state in ('waiting', 'on');
  if a.id is not null then
    -- Asked again, it is a vote for the one that is already there.
    if p_user is not null and a.user_id is distinct from p_user then
      insert into public.live_ask_votes (ask_id, user_id) values (a.id, p_user) on conflict do nothing;
      if found then
        update public.live_asks set votes = votes + 1 where id = a.id;
        perform public.live_note(s.id, p_room => true);
      end if;
    end if;
    return jsonb_build_object('id', a.id, 'state', a.state, 'joined', a.user_id is distinct from p_user);
  end if;
  if (select count(*) from public.live_asks where stream_id = s.id and user_id is not distinct from p_user and state in ('waiting', 'held')) >= (case when p_user is null then 20 else 3 end) then
    raise exception 'You already have 3 questions in line. Wait for an answer, or take one back.';
  end if;
  if (select count(*) from public.live_asks where stream_id = s.id and state in ('waiting', 'held')) >= 50 then raise exception 'The line is full. Vote for a question that is already there.'; end if;
  if power is null then caught := public.live_caught(s.host_id, said); end if;
  insert into public.live_asks (id, stream_id, user_id, body, fold, state, held_for) values (p_id, s.id, p_user, said, f, case when caught is null then 'waiting' else 'held' end, caught);
  perform public.live_note(s.id, p_room => true);
  return jsonb_build_object('id', p_id, 'state', case when caught is null then 'waiting' else 'held' end, 'joined', false);
end $$;

-- The phone picks the id, so asking again after a lost answer asks once.
create or replace function public.live_ask(p_stream uuid, p_id uuid, p_body text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.live_streams; a public.live_asks; quiet public.live_mutes;
begin
  if me is null then raise exception 'Sign in to ask'; end if;
  select * into a from public.live_asks where id = p_id;
  if a.id is not null then
    if a.user_id is distinct from me or a.stream_id <> p_stream then raise exception 'Couldn''t send that'; end if;
    return jsonb_build_object('id', a.id, 'state', a.state, 'joined', false);
  end if;
  select * into s from public.live_streams where id = p_stream;
  if s.id is null or s.status <> 'live' then raise exception 'This live has ended'; end if;
  perform public.assert_not_suspended(me);
  if not public.can_view_live(s.host_id, s.visibility) or exists (select 1 from public.live_bans where stream_id = s.id and user_id = me) then raise exception 'You cannot join this live'; end if;
  if s.host_id <> me then
    if not coalesce(s.asks_open, false) then raise exception 'The host isn''t taking questions right now'; end if;
    select * into quiet from public.live_mutes where stream_id = s.id and user_id = me and (until_at is null or until_at > now());
    if found then raise exception 'You can''t ask %.', case when quiet.until_at is null then 'in this live' else 'for ' || public.live_wait(quiet.until_at) end; end if;
  end if;
  perform public.assert_pace(me, 'live_ask');
  return public.live_ask_add(s, me, p_id, p_body);
end $$;

-- Older apps send a question to the host's phone. The host passes it on, without a name: nobody can speak as anyone else.
create or replace function public.live_ask_relay(p_stream uuid, p_id uuid, p_body text)
returns void language plpgsql security definer set search_path = public as $$
declare s public.live_streams;
begin
  select * into s from public.live_streams where id = p_stream and host_id = auth.uid() and status = 'live' and asks_open;
  if s.id is null or exists (select 1 from public.live_asks where id = p_id) then return; end if;
  perform public.live_ask_add(s, null, p_id, p_body);
end $$;

create or replace function public.live_ask_vote(p_ask uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.live_streams; a public.live_asks;
begin
  if me is null then raise exception 'Sign in to vote'; end if;
  select * into a from public.live_asks where id = p_ask;
  select * into s from public.live_streams where id = a.stream_id and status = 'live';
  if s.id is null or not public.can_view_live(s.host_id, s.visibility) or exists (select 1 from public.live_bans where stream_id = s.id and user_id = me) or public.blocked_between(me, a.user_id) then
    raise exception 'That question is gone';
  end if;
  perform public.assert_not_suspended(me);
  if a.user_id = me then raise exception 'You can''t vote for your own question'; end if;
  perform public.live_asks_lock(s.id);
  if not exists (select 1 from public.live_asks where id = p_ask and state in ('waiting', 'on')) then raise exception 'That question is gone'; end if;
  insert into public.live_ask_votes (ask_id, user_id) values (p_ask, me) on conflict do nothing;
  if not found then return; end if;
  update public.live_asks set votes = votes + 1 where id = p_ask;
  perform public.live_note(s.id, p_room => true);
end $$;

-- show: put it on the screen, which finishes the one that was there. done: it is answered. Both are the host's.
-- let: a held one joins the line. drop: it goes. Those two are the moderators' as well, and anyone may drop their own.
create or replace function public.live_ask_set(p_ask uuid, p_act text)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); a public.live_asks; twin uuid; power text; mine boolean;
begin
  select * into a from public.live_asks where id = p_ask;
  if a.id is null then raise exception 'That question is gone'; end if;
  mine := a.user_id = me and p_act = 'drop';
  if not coalesce(mine, false) then
    power := public.live_guard(a.stream_id, case when a.user_id <> me then a.user_id end);
    if p_act in ('show', 'done') and power <> 'host' then raise exception 'Only the host can do that'; end if;
  end if;
  perform public.live_asks_lock(a.stream_id);
  select * into a from public.live_asks where id = p_ask;
  -- Two people can answer at once, and a phone can ask twice. The first one counts.
  if p_act = 'show' then
    if a.state <> 'waiting' then return; end if;
    update public.live_asks set state = 'done', done_at = now() where stream_id = a.stream_id and state = 'on';
    update public.live_asks set state = 'on', shown_at = now() where id = a.id;
  elsif p_act = 'done' then
    if a.state <> 'on' then return; end if;
    update public.live_asks set state = 'done', done_at = now() where id = a.id;
  elsif p_act = 'let' then
    if a.state <> 'held' then return; end if;
    select id into twin from public.live_asks where stream_id = a.stream_id and fold = a.fold and state in ('waiting', 'on');
    if twin is null then update public.live_asks set state = 'waiting' where id = a.id;
    else
      update public.live_asks set state = 'removed' where id = a.id;
      if a.user_id is not null then
        insert into public.live_ask_votes (ask_id, user_id) values (twin, a.user_id) on conflict do nothing;
        if found then update public.live_asks set votes = votes + 1 where id = twin; end if;
      end if;
    end if;
    perform public.live_record(a.stream_id, me, 'ask_let', a.user_id, a.body);
  elsif p_act = 'drop' then
    if a.state not in ('waiting', 'held', 'on') then return; end if;
    update public.live_asks set state = 'removed' where id = a.id;
    -- A host tidying up their own line isn't news. Anything a moderator does, and every held one, is.
    if not coalesce(mine, false) and (power = 'mod' or a.state = 'held') then perform public.live_record(a.stream_id, me, case when a.state = 'held' then 'ask_no' else 'ask_down' end, a.user_id, a.body); end if;
  else raise exception 'Couldn''t do that';
  end if;
  -- Whoever asked hears where their question went.
  perform public.live_note(a.stream_id, p_room => true, p_pull => a.user_id);
end $$;

-- What was answered and when, for the list of questions and for the end. The host also learns what it brought them.
create or replace function public.live_story(p_stream uuid)
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid(); s public.live_streams;
begin
  select * into s from public.live_streams where id = p_stream;
  if me is null or s.id is null or not public.can_view_live(s.host_id, s.visibility) or exists (select 1 from public.live_bans where stream_id = s.id and user_id = me) then raise exception 'This live isn''t available'; end if;
  return jsonb_build_object(
    'answered', coalesce((select jsonb_agg(jsonb_strip_nulls(jsonb_build_object('id', a.id, 'body', a.body, 'handle', p.username, 'at', greatest(0, extract(epoch from a.shown_at - s.started_at))::int, 'mine', case when a.user_id = me then true end)) order by a.shown_at)
      from public.live_asks a left join public.orbit_profiles p on p.id = a.user_id where a.stream_id = s.id and a.state = 'done' and a.shown_at is not null and not public.blocked_with_me(a.user_id)), '[]'))
    || case when s.host_id = me then jsonb_build_object(
      'left', (select count(*) from public.live_asks where stream_id = s.id and state = 'waiting' and user_id is distinct from me),
      'followers', (select count(*) from public.follows where followed_id = me and created_at >= s.started_at and created_at <= coalesce(s.ended_at, now()))) else '{}'::jsonb end;
end $$;

-- What the host and moderators do. Every one of these checks who is asking, and writes down what was done.

create or replace function public.live_record(p_stream uuid, p_by uuid, p_what text, p_user uuid default null, p_words text default '', p_amount int default null)
returns void language plpgsql security definer set search_path = public as $$
begin
  insert into public.live_actions (stream_id, by_id, by_role, what, target_id, words, amount)
  select s.id, p_by, case when s.host_id = p_by then 'host' else 'mod' end, p_what, p_user, left(coalesce(p_words, ''), 300), p_amount from public.live_streams s where s.id = p_stream;
  -- The record is part of what they see, so it travels like any other change to the room.
  perform public.live_note(p_stream, p_room => true);
end $$;

-- Says what the person asking may do here, or refuses. With p_user, also whether they may do it to that person.
create or replace function public.live_guard(p_stream uuid, p_user uuid default null)
returns text language plpgsql stable security definer set search_path = public as $$
declare power text := public.live_power(p_stream, auth.uid());
begin
  if power is null then raise exception 'Only the host and moderators can do that'; end if;
  if (select status from public.live_streams where id = p_stream) <> 'live' then raise exception 'This live has ended'; end if;
  if p_user = auth.uid() then raise exception 'You can''t do that to yourself'; end if;
  if public.live_power(p_stream, p_user) = 'host' then raise exception 'You can''t do that to the host'; end if;
  if power = 'mod' and public.live_power(p_stream, p_user) = 'mod' then raise exception 'Only the host can do that to a moderator'; end if;
  return power;
end $$;

-- Lets a held comment through, turns it down, or takes one down that everyone can see. Whoever wrote it may take it back.
create or replace function public.live_judge(p_message uuid, p_show boolean)
returns void language plpgsql security definer set search_path = public as $$
declare m public.live_messages; mine boolean;
begin
  select * into m from public.live_messages where id = p_message;
  if m.id is null then raise exception 'That comment is gone'; end if;
  mine := m.user_id = auth.uid() and not p_show;
  if not mine then perform public.live_guard(m.stream_id, m.user_id); end if;
  -- The clock first, then the comment, like everything else that touches both.
  perform 1 from public.live_clock where stream_id = m.stream_id for update;
  select * into m from public.live_messages where id = p_message for update;
  -- Two people can answer at once. The first one counts.
  if m.state = 'removed' or (p_show and m.state <> 'held') then return; end if;
  update public.live_messages set state = case when p_show then 'shown' else 'removed' end, created_at = case when p_show then now() else created_at end where id = m.id;
  if not mine then
    perform public.live_record(m.stream_id, auth.uid(), case when p_show then 'let_through' when m.state = 'held' then 'turned_down' else 'took_down' end, m.user_id, m.body);
  elsif m.state = 'held' then perform public.live_note(m.stream_id, p_room => true);
  end if;
end $$;

-- p_minutes: null for the rest of the live, 0 to let them speak again.
create or replace function public.live_mute(p_stream uuid, p_user uuid, p_minutes int default null)
returns void language plpgsql security definer set search_path = public as $$
begin
  perform public.live_guard(p_stream, p_user);
  if p_minutes = 0 then
    delete from public.live_mutes where stream_id = p_stream and user_id = p_user;
    if not found then return; end if;
  else
    if p_minutes not between 1 and 1440 then raise exception 'Choose how long'; end if;
    if not exists (select 1 from public.orbit_profiles where id = p_user) then raise exception 'That person is gone'; end if;
    insert into public.live_mutes (stream_id, user_id, muted_by, until_at) values (p_stream, p_user, auth.uid(), now() + make_interval(mins => p_minutes))
    on conflict (stream_id, user_id) do update set muted_by = excluded.muted_by, until_at = excluded.until_at, created_at = now();
  end if;
  perform public.live_record(p_stream, auth.uid(), case when p_minutes = 0 then 'unmute' else 'mute' end, p_user, p_amount => p_minutes);
  perform public.live_note(p_stream, p_pull => p_user);
end $$;

-- Removing goes through live_bans, as it always has, so every way of doing it does the same.
create or replace function public.live_remove(p_stream uuid, p_user uuid, p_on boolean default true)
returns void language plpgsql security definer set search_path = public as $$
begin
  perform public.live_guard(p_stream, p_user);
  if p_on then
    if not exists (select 1 from public.orbit_profiles where id = p_user) then raise exception 'That person is gone'; end if;
    insert into public.live_bans (stream_id, user_id, banned_by) values (p_stream, p_user, auth.uid()) on conflict do nothing;
    return;
  end if;
  delete from public.live_bans where stream_id = p_stream and user_id = p_user;
  if not found then return; end if;
  update public.live_clock set kick = array_remove(kick, p_user), kicking = array_remove(kicking, p_user) where stream_id = p_stream;
  perform public.live_record(p_stream, auth.uid(), 'let_back', p_user);
end $$;

-- Slow mode, and comments on or off. Null leaves a setting as it is.
create or replace function public.live_room_set(p_stream uuid, p_slow int default null, p_comments text default null)
returns void language plpgsql security definer set search_path = public as $$
declare s public.live_streams;
begin
  perform public.live_guard(p_stream);
  if p_slow not between 0 and 60 or p_comments not in ('everyone', 'none') then raise exception 'Couldn''t change that'; end if;
  -- Not "for update": writing something down holds on to the live too, and the two would wait for each other.
  select * into s from public.live_streams where id = p_stream for no key update;
  update public.live_streams set slow_mode_seconds = coalesce(p_slow, slow_mode_seconds), who_can_comment = coalesce(p_comments, who_can_comment) where id = p_stream;
  if p_slow is distinct from s.slow_mode_seconds and p_slow is not null then perform public.live_record(p_stream, auth.uid(), 'slow', p_amount => p_slow); end if;
  if p_comments is distinct from s.who_can_comment and p_comments is not null then
    perform public.live_record(p_stream, auth.uid(), case p_comments when 'none' then 'comments_off' else 'comments_on' end);
  end if;
end $$;

-- What a host set up for all their lives. Both functions below answer with it, so a phone always shows what was saved.
create or replace function public.my_live_rules()
returns jsonb language sql stable security definer set search_path = public as $$
  select jsonb_build_object(
    'words', coalesce((select jsonb_agg(word order by created_at, fold) from public.live_words where host_id = auth.uid()), '[]'),
    'mods', coalesce((select jsonb_agg(jsonb_build_object('user_id', p.id, 'handle', p.username) order by m.created_at) from public.live_mods m join public.orbit_profiles p on p.id = m.user_id where m.host_id = auth.uid()), '[]'));
$$;

-- One word at a time, so two phones can't undo each other's list.
create or replace function public.live_word(p_word text, p_on boolean)
returns jsonb language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); w text := regexp_replace(trim(coalesce(p_word, '')), '\s+', ' ', 'g'); f text := public.live_fold(p_word);
begin
  if me is null then raise exception 'Sign in to change this'; end if;
  if not p_on then
    delete from public.live_words where host_id = me and fold = f;
    return public.my_live_rules();
  end if;
  if f = '' then raise exception 'Write a word, a phrase or an emoji'; end if;
  if char_length(w) > 40 then raise exception 'Keep it under 40 letters'; end if;
  perform pg_advisory_xact_lock(hashtextextended('live_words' || me, 0));
  if (select count(*) from public.live_words where host_id = me) >= 200 then raise exception 'You can block up to 200 words. Take one off first.'; end if;
  insert into public.live_words (host_id, word, fold) values (me, w, f) on conflict do nothing;
  return public.my_live_rules();
end $$;

create or replace function public.live_mod(p_handle text, p_on boolean)
returns jsonb language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); who uuid := public.id_of_handle(regexp_replace(trim(coalesce(p_handle, '')), '^@', '')); s uuid;
begin
  if me is null then raise exception 'Sign in to change this'; end if;
  if who is null then raise exception 'Nobody has that username'; end if;
  if p_on then
    if who = me then raise exception 'You already run your own lives'; end if;
    if public.blocked_between(me, who) or public.closed_by_age(who) then raise exception 'Nobody has that username'; end if;
    if public.suspended_until(who) is not null then raise exception 'That account is paused'; end if;
    perform pg_advisory_xact_lock(hashtextextended('live_mods' || me, 0));
    if (select count(*) from public.live_mods where host_id = me and user_id <> who) >= 30 then raise exception 'You can have up to 30 moderators. Take one off first.'; end if;
    insert into public.live_mods (host_id, user_id) values (me, who) on conflict do nothing;
  else delete from public.live_mods where host_id = me and user_id = who;
  end if;
  if found then
    for s in select id from public.live_streams where host_id = me and status = 'live' loop
      perform public.live_record(s, me, case when p_on then 'mod_on' else 'mod_off' end, who);
      perform public.live_note(s, p_pull => who);
    end loop;
  end if;
  return public.my_live_rules();
end $$;

-- A moderator can stop whenever they like.
create or replace function public.live_stop_helping(p_stream uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  delete from public.live_mods where user_id = me and host_id = (select host_id from public.live_streams where id = p_stream);
  if not found then return; end if;
  perform public.live_record(p_stream, me, 'mod_off', me);
  perform public.live_note(p_stream, p_pull => me);
end $$;

-- What live-push asks for

-- Hands over everything not delivered yet and takes note of what was. p_ack is the batch this run has just delivered, so
-- a run that dies leaves its batch for the next one, and phones drop what they already have.
--   busy   another run has this room      idle   nothing new, keep the room a little longer
--   rest   nothing new, room given back   gone   no such room
create or replace function public.live_take(p_stream uuid, p_pump uuid, p_ack jsonb default null, p_rest boolean default false, p_over boolean default false)
returns jsonb language plpgsql security definer set search_path = public as $$
declare c public.live_clock; s public.live_streams; clean boolean; upto bigint; chat jsonb; hidden boolean;
begin
  select * into c from public.live_clock where stream_id = p_stream for update;
  if not found then return '{"gone": true}'; end if;
  if c.pump <> p_pump and c.awake_until > clock_timestamp() then return '{"busy": true}'; end if;
  if p_ack is not null then
    c.sent_seq := greatest(c.sent_seq, coalesce((p_ack->>'seq')::bigint, 0));
    c.sent_rev := greatest(c.sent_rev, coalesce((p_ack->>'rev')::bigint, 0));
    c.pulling  := array(select unnest(c.pulling)  except select jsonb_array_elements_text(coalesce(p_ack->'pull', '[]'))::uuid);
    c.kicking  := array(select unnest(c.kicking)  except select jsonb_array_elements_text(coalesce(p_ack->'kick', '[]'))::uuid);
    c.demoting := array(select unnest(c.demoting) except select jsonb_array_elements_text(coalesce(p_ack->'demote', '[]'))::uuid);
    c.closing := c.closing and not coalesce((p_ack->>'closed')::boolean, false);
    c.count_due := c.count_due and not coalesce((p_ack->>'counted')::boolean, false);
  end if;
  select * into s from public.live_streams where id = p_stream;
  c.pulling  := array(select unnest(c.pulling)  union select unnest(c.pull));   c.pull := '{}';
  c.kicking  := array(select unnest(c.kicking)  union select unnest(c.kick));   c.kick := '{}';
  c.demoting := array(select unnest(c.demoting) union select unnest(c.demote)); c.demote := '{}';
  -- Someone let back on stage in the meantime keeps their camera.
  c.demoting := array(select u from unnest(c.demoting) u where not exists (select 1 from public.live_guests g where g.stream_id = p_stream and g.user_id = u and g.status = 'approved'));
  if s.status <> 'live' then c.count_due := false; end if;
  clean := c.sent_seq >= c.seq and c.sent_rev >= c.rev and c.pulling = '{}' and c.kicking = '{}' and c.demoting = '{}' and not c.closing and not c.count_due;
  c.waiting_since := case when clean then null when p_ack is not null then clock_timestamp() else coalesce(c.waiting_since, clock_timestamp()) end;
  c.pump := case when (clean and p_rest) or p_over then null else p_pump end;
  c.awake_until := case when clean and p_rest then null else clock_timestamp() + interval '5 seconds' end;
  update public.live_clock set (sent_seq, sent_rev, pull, kick, demote, pulling, kicking, demoting, closing, count_due, waiting_since, pump, awake_until)
    = (c.sent_seq, c.sent_rev, c.pull, c.kick, c.demote, c.pulling, c.kicking, c.demoting, c.closing, c.count_due, c.waiting_since, c.pump, c.awake_until) where stream_id = p_stream;
  if clean and p_rest then return '{"rest": true}'; end if;
  -- A run can't last for ever. Hand a room that is still busy to a new one.
  if p_over then perform public.live_poke(p_stream); return '{"rest": true}'; end if;
  if clean then return '{"idle": true}'; end if;

  select max((q.m).seq), jsonb_agg(public.live_message_json(q.m) order by (q.m).seq) into upto, chat
    from (select m from public.live_messages m where m.stream_id = p_stream and m.seq > c.sent_seq and m.seq <= c.seq and m.state <> 'held' order by m.seq limit 60) q;
  if upto is null or jsonb_array_length(chat) < 60 then upto := c.seq; end if;
  -- Two people who blocked each other never see each other here either. When both are in the room, the words stay out of
  -- the packet everyone gets, and each phone asks for itself.
  hidden := exists (
    select 1 from public.live_messages m join public.blocks b on m.user_id in (b.blocker_id, b.blocked_id)
     where m.stream_id = p_stream and m.seq > c.sent_seq and m.seq <= upto and m.state <> 'held'
       and (case when m.user_id = b.blocker_id then b.blocked_id else b.blocker_id end) = any(c.present));
  return jsonb_strip_nulls(jsonb_build_object(
    'room_name', s.room_name, 'from', c.sent_seq, 'seq', upto, 'rev', c.rev,
    'chat', case when hidden then null else chat end, 'ask', case when hidden then true end,
    'room', case when c.rev > c.sent_rev then public.live_room_doc(p_stream) || jsonb_build_object('asks', public.live_asks_doc(p_stream, p_present => c.present)) end,
    'crew', case when c.rev > c.sent_rev then jsonb_build_array(s.host_id) end,
    'asking', case when c.rev > c.sent_rev then public.live_asking(p_stream) end,
    -- For the host and the moderators, and nobody else.
    'guards', case when c.rev > c.sent_rev then (select jsonb_agg(u) from (select s.host_id u union all select m.user_id from public.live_mods m where m.host_id = s.host_id) x where public.live_power(p_stream, u) is not null) end,
    'desk', case when c.rev > c.sent_rev then public.live_desk(p_stream) end,
    'pull', to_jsonb(c.pulling), 'kick', to_jsonb(c.kicking), 'demote', to_jsonb(c.demoting),
    'close', c.closing, 'count', c.count_due));
end $$;

-- Who the streaming service says is connected. The only source for the number of people watching.
create or replace function public.live_counted(p_stream uuid, p_people uuid[])
returns int language plpgsql security definer set search_path = public as $$
declare n int;
begin
  select count(distinct u) into n from unnest(p_people) u
   where u <> (select host_id from public.live_streams where id = p_stream)
     and not exists (select 1 from public.live_guests g where g.stream_id = p_stream and g.user_id = u and g.status = 'approved');
  update public.live_streams set viewer_count = n, peak_viewers = greatest(peak_viewers, n),
         host_seen_at = case when host_id = any(p_people) then now() else host_seen_at end
   where id = p_stream and status = 'live';
  update public.live_clock set present = p_people, counted_at = clock_timestamp(), count_due = false where stream_id = p_stream;
  return n;
end $$;

-- The pair of keys that proves a packet came from Orbit. A changed app can send packets into a room, and a phone cannot
-- always tell those from the server's. live-push makes the pair once and keeps it here. Whoever comes second gets the first.
create or replace function public.live_signing_key(p_private jsonb default null, p_public text default null)
returns jsonb language plpgsql security definer set search_path = public as $$
begin
  if p_private is not null and p_public is not null then
    insert into public.server_keys (name, private, public) values ('live', p_private, p_public) on conflict do nothing;
  end if;
  return (select private from public.server_keys where name = 'live');
end $$;

-- For the check after each deploy: is everything Live leans on really there?
create or replace function public.live_health()
returns jsonb language plpgsql security definer set search_path = public as $$
declare timer boolean := false;
begin
  begin execute 'select exists (select 1 from cron.job where jobname = ''orbit-live-sweep'' and active)' into timer; exception when others then null; end;
  return jsonb_build_object('timer', timer, 'wake', to_regproc('net.http_post') is not null, 'key', exists (select 1 from public.server_keys where name = 'live'));
end $$;

-- Lives from before the clock.
insert into public.live_clock (stream_id) select id from public.live_streams where status = 'live' on conflict do nothing;

do $$
declare f text;
begin
  foreach f in array array[
    'live_poke(uuid)', 'live_note(uuid,boolean,boolean,uuid,uuid,uuid,boolean,boolean)', 'live_remove_person(uuid,uuid)', 'live_sweep()',
    'live_room_closed(text)', 'live_room_doc(uuid)', 'live_asking(uuid)', 'live_message_json(public.live_messages)', 'live_take(uuid,uuid,jsonb,boolean,boolean)',
    'live_counted(uuid,uuid[])', 'live_signing_key(jsonb,text)', 'live_health()', 'live_sync(uuid,bigint,bigint,boolean,int)', 'live_say(uuid,uuid,text)',
    'live_power(uuid,uuid)', 'live_plain(text)', 'live_fold(text)', 'live_caught(uuid,text)', 'live_wait(timestamptz)', 'live_desk(uuid)', 'live_record(uuid,uuid,text,uuid,text,int)',
    'live_guard(uuid,uuid)', 'live_judge(uuid,boolean)', 'live_mute(uuid,uuid,int)', 'live_remove(uuid,uuid,boolean)', 'live_room_set(uuid,int,text)', 'my_live_rules()',
    'live_word(text,boolean)', 'live_mod(text,boolean)', 'live_stop_helping(uuid)',
    'live_asks_lock(uuid)', 'live_asks_doc(uuid,uuid,uuid[])', 'live_ask_add(public.live_streams,uuid,uuid,text)', 'live_ask(uuid,uuid,text)', 'live_ask_relay(uuid,uuid,text)',
    'live_ask_vote(uuid)', 'live_ask_set(uuid,text)', 'live_story(uuid)',
    'live_can_stand(public.live_streams,uuid)', 'live_could_invite(uuid,uuid[])', 'live_invite(uuid,uuid)', 'live_go_on(uuid)',
    'live_nudges_doc(uuid)', 'live_nudge(uuid,text,boolean)', 'live_heard(uuid,text)',
    'live_open_to(uuid,uuid,text)', 'live_dates_near()', 'live_date_set(text,text,text,timestamptz)', 'live_date_drop()', 'live_remind(uuid,boolean)',
    'live_friend_of(uuid,uuid)', 'live_friends_doc(uuid)', 'live_friends_wake(uuid,uuid)', 'live_watch_together(uuid,boolean)', 'live_friend_say(uuid,uuid,text)', 'live_card(text)'
  ] loop
    execute format('revoke all on function public.%s from public, anon, authenticated', f);
  end loop;
  foreach f in array array['live_room_closed(text)', 'live_take(uuid,uuid,jsonb,boolean,boolean)', 'live_counted(uuid,uuid[])', 'live_signing_key(jsonb,text)', 'live_health()'] loop
    execute format('grant execute on function public.%s to service_role', f);
  end loop;
  foreach f in array array['live_sync(uuid,bigint,bigint,boolean,int)', 'live_say(uuid,uuid,text)', 'live_judge(uuid,boolean)', 'live_mute(uuid,uuid,int)', 'live_remove(uuid,uuid,boolean)',
                           'live_room_set(uuid,int,text)', 'my_live_rules()', 'live_word(text,boolean)', 'live_mod(text,boolean)', 'live_stop_helping(uuid)',
                           'live_ask(uuid,uuid,text)', 'live_ask_relay(uuid,uuid,text)', 'live_ask_vote(uuid)', 'live_ask_set(uuid,text)', 'live_story(uuid)',
                           'live_could_invite(uuid,uuid[])', 'live_invite(uuid,uuid)', 'live_go_on(uuid)', 'live_nudge(uuid,text,boolean)', 'live_heard(uuid,text)',
                           'live_dates_near()', 'live_date_set(text,text,text,timestamptz)', 'live_date_drop()', 'live_remind(uuid,boolean)',
                           'live_watch_together(uuid,boolean)', 'live_friend_say(uuid,uuid,text)'] loop
    execute format('grant execute on function public.%s to authenticated', f);
  end loop;
end $$;
-- What is coming can be seen without an account, like the lives that are on.
grant execute on function public.live_dates_near() to anon;
-- The page asks without an account, whoever looks at it.
grant execute on function public.live_card(text) to anon, authenticated;

-- pg_net, switched on further down, carries the wake-up. pg_cron looks for dead lives every minute. Without them Live still works: phones ask more
-- often, and a dead live leaves the list by itself and closes when the next person looks at it.
do $$ begin
  create extension if not exists pg_cron;
  perform cron.schedule('orbit-live-sweep', '* * * * *', 'select public.live_sweep()');
  perform cron.schedule('orbit-close-accounts', '17 3 * * *', 'select public.nudge_closing()');
  perform cron.schedule('orbit-erase-videos', '*/10 * * * *', 'select public.nudge_erasing()');
  perform cron.schedule('orbit-originals', '5-55/10 * * * *', 'select public.nudge_originals()');
exception when others then raise notice 'pg_cron is not available: %', sqlerrm; end $$;

grant select on public.live_clock to service_role;

alter table public.live_mods enable row level security;
alter table public.live_words enable row level security;
alter table public.live_mutes enable row level security;
alter table public.live_held enable row level security;
alter table public.live_actions enable row level security;
alter table public.live_asks enable row level security;
alter table public.live_ask_votes enable row level security;
alter table public.live_nudges enable row level security;
alter table public.live_dates enable row level security;
alter table public.live_reminders enable row level security;
alter table public.live_together enable row level security;
alter table public.live_friend_notes enable row level security;
alter table public.live_clock enable row level security;
alter table public.server_keys enable row level security;
alter table public.server_settings enable row level security;
alter table public.live_streams enable row level security;
alter table public.live_messages enable row level security;
alter table public.live_polls enable row level security;
alter table public.live_poll_votes enable row level security;
alter table public.live_guests enable row level security;
alter table public.live_bans enable row level security;

drop policy if exists live_streams_select on public.live_streams;
-- An ended live stays readable for a day, so the people in it can be told that it ended. One whose host has gone quiet
-- leaves the list even if nothing has closed it yet.
create policy live_streams_select on public.live_streams for select to anon, authenticated
  using (host_id = (select auth.uid()) or (((status = 'live' and host_seen_at > now() - interval '3 minutes') or ended_at > now() - interval '1 day') and public.can_view_live(host_id, visibility)));
drop policy if exists live_streams_insert on public.live_streams;
create policy live_streams_insert on public.live_streams for insert to authenticated with check (host_id = (select auth.uid()));
drop policy if exists live_streams_update on public.live_streams;
create policy live_streams_update on public.live_streams for update to authenticated using (host_id = (select auth.uid())) with check (host_id = (select auth.uid()));
drop policy if exists live_streams_delete on public.live_streams;
create policy live_streams_delete on public.live_streams for delete to authenticated using (host_id = (select auth.uid()));

-- Chat, polls and votes are open to whoever may see the live they belong to.
drop policy if exists live_messages_select on public.live_messages;
create policy live_messages_select on public.live_messages for select to anon, authenticated
  using ((state = 'shown' or user_id = (select auth.uid())) and not public.blocked_with_me(user_id) and exists (select 1 from public.live_streams s where s.id = stream_id)
    and not exists (select 1 from public.live_bans b where b.stream_id = live_messages.stream_id and b.user_id = (select auth.uid())));
drop policy if exists live_messages_insert on public.live_messages;
create policy live_messages_insert on public.live_messages for insert to authenticated
  with check (user_id = (select auth.uid()) and not exists (select 1 from public.live_bans b where b.stream_id = live_messages.stream_id and b.user_id = (select auth.uid())));
-- Nothing in the app ever deleted one. A message that goes is marked instead, so phones hear about it.
drop policy if exists live_messages_delete on public.live_messages;

drop policy if exists live_polls_select on public.live_polls;
create policy live_polls_select on public.live_polls for select to anon, authenticated using (exists (select 1 from public.live_streams s where s.id = stream_id));
drop policy if exists live_polls_insert on public.live_polls;
create policy live_polls_insert on public.live_polls for insert to authenticated
  with check (host_id = (select auth.uid()) and exists (select 1 from public.live_streams s where s.id = stream_id and s.host_id = (select auth.uid())));
drop policy if exists live_polls_update on public.live_polls;
create policy live_polls_update on public.live_polls for update to authenticated
  using (host_id = (select auth.uid())) with check (host_id = (select auth.uid()) and exists (select 1 from public.live_streams s where s.id = stream_id and s.host_id = (select auth.uid())));
drop policy if exists live_polls_delete on public.live_polls;
create policy live_polls_delete on public.live_polls for delete to authenticated using (host_id = (select auth.uid()));

drop policy if exists live_poll_votes_select on public.live_poll_votes;
create policy live_poll_votes_select on public.live_poll_votes for select to anon, authenticated using (exists (select 1 from public.live_polls p where p.id = poll_id));
drop policy if exists live_poll_votes_insert on public.live_poll_votes;
create policy live_poll_votes_insert on public.live_poll_votes for insert to authenticated with check (user_id = (select auth.uid()));
drop policy if exists live_poll_votes_update on public.live_poll_votes;
create policy live_poll_votes_update on public.live_poll_votes for update to authenticated using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));

drop policy if exists live_guests_select on public.live_guests;
create policy live_guests_select on public.live_guests for select to authenticated
  using (user_id = (select auth.uid()) or exists (select 1 from public.live_streams s where s.id = stream_id and (status = 'approved' or s.host_id = (select auth.uid()))));
drop policy if exists live_guests_insert on public.live_guests;
create policy live_guests_insert on public.live_guests for insert to authenticated with check (user_id = (select auth.uid()) and status = 'requested');
drop policy if exists live_guests_update on public.live_guests;
create policy live_guests_update on public.live_guests for update to authenticated
  using (user_id = (select auth.uid()) or exists (select 1 from public.live_streams s where s.id = stream_id and s.host_id = (select auth.uid())))
  with check ((user_id = (select auth.uid()) and status in ('left', 'requested'))
    or (status in ('approved', 'declined', 'removed') and exists (select 1 from public.live_streams s where s.id = stream_id and s.host_id = (select auth.uid()))));

drop policy if exists live_bans_select on public.live_bans;
create policy live_bans_select on public.live_bans for select to authenticated
  using (user_id = (select auth.uid()) or exists (select 1 from public.live_streams s where s.id = stream_id and s.host_id = (select auth.uid())));
drop policy if exists live_bans_insert on public.live_bans;
create policy live_bans_insert on public.live_bans for insert to authenticated
  with check (banned_by = (select auth.uid()) and exists (select 1 from public.live_streams s where s.id = stream_id and s.host_id = (select auth.uid())));
drop policy if exists live_bans_delete on public.live_bans;
create policy live_bans_delete on public.live_bans for delete to authenticated
  using (exists (select 1 from public.live_streams s where s.id = stream_id and s.host_id = (select auth.uid())));

revoke all on public.live_streams, public.live_messages, public.live_polls, public.live_poll_votes, public.live_guests, public.live_bans from anon, authenticated, public;
revoke all on public.original_checks, public.original_spend from anon, authenticated, public;
revoke all on public.live_clock, public.server_keys, public.server_settings from anon, authenticated, public;
revoke all on public.live_mods, public.live_words, public.live_mutes, public.live_held, public.live_actions, public.live_asks, public.live_ask_votes, public.live_nudges, public.live_dates, public.live_reminders, public.live_together, public.live_friend_notes from anon, authenticated, public;
grant select on public.live_streams to anon, authenticated;
-- Watching needs an account, so reading the room does too. Otherwise someone removed could sign out and read on.
grant select on public.live_messages, public.live_polls, public.live_poll_votes to authenticated;
grant insert, update, delete on public.live_streams, public.live_polls to authenticated;
grant insert on public.live_messages to authenticated;
grant insert, update on public.live_poll_votes to authenticated;
grant select, insert, update on public.live_guests to authenticated;
grant select, insert, delete on public.live_bans to authenticated;
revoke all on function public.update_live_viewer_count(uuid, integer) from public, anon;
revoke all on function public.increment_live_reactions(uuid, integer) from public, anon;
grant execute on function public.update_live_viewer_count(uuid, integer), public.increment_live_reactions(uuid, integer) to authenticated;

-- ───────────── Last check ─────────────
-- If anything here would lock people out of Live, stop and undo the whole run.
do $$
declare t text; r text;
begin
  foreach t in array array['live_streams', 'live_messages', 'live_polls', 'live_poll_votes', 'live_guests', 'live_bans'] loop
    if to_regclass('public.' || t) is null then continue; end if;
    foreach r in array array['anon', 'authenticated'] loop
      begin
        perform set_config('role', r, true);
        execute format('select 1 from public.%I limit 1', t);
      exception when insufficient_privilege then
        if sqlerrm like '%function%' then raise exception 'Live would break: % on %', sqlerrm, t; end if;
      end;
      perform set_config('role', 'none', true);
    end loop;
  end loop;
end $$;

-- Lets the database tell send-alerts that something is waiting. Not every Postgres has it, and Orbit works without.
do $$ begin
  create extension if not exists pg_net;
exception when others then raise notice 'pg_net is not available here: %', sqlerrm;
end $$;
revoke all on function public.queue_live_alerts() from public, anon, authenticated;
