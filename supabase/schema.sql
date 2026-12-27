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
alter table public.posts add column if not exists duration_ms int;
alter table public.posts add column if not exists width int;
alter table public.posts add column if not exists height int;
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
  like_count >= 0 and comment_count >= 0 and view_count >= 0 and save_count >= 0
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
  if priv.who_can_message = 'everyone' then return true; end if;
  -- friends, plus leftover orbit / inner_circle values from older clients
  return public.is_mutual_friend(p_recipient, auth.uid());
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
create index if not exists video_views_user_idx on public.video_views (post_id, viewer_id, viewed_at desc);
create index if not exists video_views_session_idx on public.video_views (post_id, session_key, viewed_at desc);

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
  check (kind in ('like', 'comment', 'comment_like', 'orbit', 'follow', 'message', 'save'));
create index if not exists notifications_recipient_idx on public.notifications (recipient_id, created_at desc);
create index if not exists notifications_unread_idx on public.notifications (recipient_id) where read_at is null;

create or replace function public.push_notification(
  p_recipient uuid, p_actor uuid, p_kind text, p_body text,
  p_post uuid default null, p_comment uuid default null, p_conversation uuid default null
) returns void language plpgsql security definer set search_path = public as $$
begin
  if p_recipient is null or p_actor is null or p_recipient = p_actor then return; end if;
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
    insert into public.follows (follower_handle, followed_handle, follower_id, followed_id)
    values (my_handle, p_followed, me, other)
    on conflict (follower_handle, followed_handle) do update
      set follower_id = excluded.follower_id, followed_id = excluded.followed_id;
  else
    delete from public.follows
     where follower_id = me and (followed_id = other or lower(followed_handle) = lower(p_followed));
    delete from public.orbit_rings
     where owner_id = me and lower(member_handle) = lower(p_followed);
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
    if n > 0 then update public.posts set save_count = save_count + 1 where id = pid; end if;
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
  return n;
end $$;

create or replace function public.post_comment(p_video_url text, p_body text, p_parent uuid default null, p_moment_ms int default null)
returns public.comments language plpgsql security definer set search_path = public as $$
declare me uuid := auth.uid(); pid uuid; parent public.comments; row public.comments;
begin
  if me is null then raise exception 'Sign in to comment'; end if;
  select id into pid from public.posts where video_url = p_video_url;
  if pid is null or not public.can_comment_on(pid) then raise exception 'You cannot comment on this video'; end if;
  if p_parent is not null then
    select * into parent from public.comments where id = p_parent;
    if parent.id is null or parent.post_id <> pid then raise exception 'That reply is not on this video'; end if;
    if parent.parent_id is not null then p_parent := parent.parent_id; end if;
  end if;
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
    if n > 0 then update public.comments set like_count = like_count + 1 where id = p_comment; end if;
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
  if not (public.privacy_of(me)).nearby_opt_in then raise exception 'Turn on Nearby in Settings first'; end if;
  if prefix is null or prefix !~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,5}$' then
    raise exception 'Nearby needs a coarse location';
  end if;
  return query
    select p.* from public.posts p
     where p.status = 'published'
       and p.moderation_status = 'published'
       and p.geohash is not null
       and p.geohash like prefix || '%'
       and coalesce(p.visibility, 'public') = 'public'
       and public.can_view_author(p.author_id)
     order by p.created_at desc
     limit greatest(1, least(coalesce(p_limit, 40), 50));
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
     set status = p_status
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
  -- Reuse an existing 1:1 thread even if privacy later tightens.
  select c.id into cid
    from public.conversations c
    join public.conversation_participants a on a.conversation_id = c.id and a.user_id = me
    join public.conversation_participants b on b.conversation_id = c.id and b.user_id = p_other
   where (select count(*) from public.conversation_participants p where p.conversation_id = c.id) = 2
   limit 1;
  if cid is not null then return cid; end if;
  if not public.can_message_user(p_other) then raise exception 'This person is not accepting messages from you'; end if;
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
  if other is not null and not public.can_message_user(other)
     and not exists (select 1 from public.messages where conversation_id = p_conversation) then
    raise exception 'This person is not accepting messages from you';
  end if;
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
  if pid is null then return; end if;
  priv := public.privacy_of(pid);
  return query
    select p.id, p.username, p.display_name, p.bio, p.link, p.avatar_url, p.pinned,
           priv.private_account,
           public.can_view_author(pid),
           (select count(*)::int from public.follows where follower_id = pid)
      from public.orbit_profiles p
     where p.id = pid;
end $$;

-- Called only by the publish-video Edge Function (service role). Clients cannot insert posts.
drop function if exists public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text);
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
  p_visibility text default 'public'
) returns public.posts language plpgsql security definer set search_path = public as $$
declare handle text; row public.posts; geo text; priv public.user_privacy_settings; vis text;
begin
  if p_author is null then raise exception 'Missing author'; end if;
  select username into handle from public.orbit_profiles where id = p_author;
  if handle is null then raise exception 'Account is not ready'; end if;
  if p_video_url is null or position('/storage/v1/object/public/videos/uploads/' || p_author::text || '/' in p_video_url) = 0 then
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
  if priv.nearby_opt_in and p_geohash is not null and lower(p_geohash) ~ '^[0-9bcdefghjkmnpqrstuvwxyz]{3,8}$' then
    geo := left(lower(p_geohash), 5);
  end if;
  insert into public.posts (
    author_id, author_handle, caption, video_url, mime_type, size_bytes, width, height, duration_ms,
    geohash, region, moderation_status, status, visibility, watermark_attested, quality_attested, published_via
  ) values (
    p_author, handle, p_caption, p_video_url, p_mime, p_size, p_width, p_height, p_duration_ms,
    geo, case when geo is null then null else left(p_region, 80) end,
    'published', 'published', vis, true, true, 'edge'
  ) returning * into row;
  return row;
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
alter table public.conversations enable row level security;
alter table public.conversation_participants enable row level security;
alter table public.messages enable row level security;
alter table public.notifications enable row level security;

-- Profiles: public read of non-private accounts (and of people you follow). No direct writes.
drop policy if exists "profiles are public" on public.orbit_profiles;
drop policy if exists "profiles visible" on public.orbit_profiles;
create policy "profiles visible" on public.orbit_profiles for select
  using (public.can_view_author(id) or auth.uid() = id);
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
    or not (public.privacy_of(user_id)).hide_liked
  );

drop policy if exists "own saves" on public.post_saves;
create policy "own saves" on public.post_saves for select using (auth.uid() = user_id);

drop policy if exists "comments visible" on public.comments;
create policy "comments visible" on public.comments for select
  using (public.can_view_post(post_id));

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
revoke all on public.posts from anon, authenticated, public;
revoke all on public.videos from anon, authenticated, public;
revoke all on public.follows from anon, authenticated, public;
revoke all on public.orbit_rings from anon, authenticated, public;
revoke all on public.post_likes from anon, authenticated, public;
revoke all on public.post_saves from anon, authenticated, public;
revoke all on public.comments from anon, authenticated, public;
revoke all on public.comment_likes from anon, authenticated, public;
revoke all on public.video_views from anon, authenticated, public;
revoke all on public.conversations from anon, authenticated, public;
revoke all on public.conversation_participants from anon, authenticated, public;
revoke all on public.messages from anon, authenticated, public;
revoke all on public.notifications from anon, authenticated, public;

grant select (id, username, display_name, bio, link, avatar_url, cover_url, pinned, username_claimed, created_at)
  on public.orbit_profiles to anon, authenticated;
grant update (display_name, bio, link, avatar_url, cover_url, pinned)
  on public.orbit_profiles to authenticated;

grant select, insert, update on public.user_privacy_settings to authenticated;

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
revoke all on function public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text, text) from public;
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
grant execute on function public.publish_video(uuid, text, text, text, bigint, int, int, int, boolean, boolean, text, text, text) to service_role;

-- ───────────── Storage ─────────────

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('videos', 'videos', true, 52428800, array['video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp', 'video/x-matroska'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

update storage.buckets
   set file_size_limit = 52428800,
       allowed_mime_types = array['video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp', 'video/x-matroska']
 where id = 'videos';

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('profiles', 'profiles', true, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "anyone can upload videos" on storage.objects;
drop policy if exists "own video insert" on storage.objects;
create policy "own video insert" on storage.objects for insert to authenticated
  with check (
    bucket_id = 'videos'
    and (storage.foldername(name))[1] = 'uploads'
    and (storage.foldername(name))[2] = auth.uid()::text
  );
drop policy if exists "own video select" on storage.objects;
create policy "own video select" on storage.objects for select to authenticated
  using (
    bucket_id = 'videos'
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

-- Public buckets are readable by URL; keep an explicit select for the videos bucket.
drop policy if exists "public videos read" on storage.objects;
create policy "public videos read" on storage.objects for select
  using (bucket_id = 'videos');
drop policy if exists "public profiles read" on storage.objects;
create policy "public profiles read" on storage.objects for select
  using (bucket_id = 'profiles');
