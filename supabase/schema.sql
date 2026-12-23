create extension if not exists pgcrypto;

create table if not exists public.posts (
  id            uuid primary key default gen_random_uuid(),
  author_handle text not null,
  caption       text not null default '',
  video_url     text not null unique,
  like_count    int  not null default 0,
  comment_count int  not null default 0,
  created_at    timestamptz not null default now()
);

alter table public.posts enable row level security;

drop policy if exists "posts are public" on public.posts;
create policy "posts are public" on public.posts for select using (true);

grant select on public.posts to anon, authenticated;

-- ───────────── User uploads ─────────────
-- The app has no accounts yet, so uploads go through the public (anon) key. Rules keep it narrow:
-- only INSERT (never update/delete), only into uploads/, only video files, and bounded sizes.

-- Guard rails on what a post may contain.
alter table public.posts drop constraint if exists posts_caption_len;
alter table public.posts add constraint posts_caption_len check (char_length(caption) <= 2200);
alter table public.posts drop constraint if exists posts_handle_len;
alter table public.posts add constraint posts_handle_len check (char_length(author_handle) between 1 and 40);

grant insert on public.posts to anon, authenticated;

drop policy if exists "anyone can publish a post" on public.posts;
create policy "anyone can publish a post" on public.posts for insert to anon, authenticated
  with check (
    like_count = 0 and comment_count = 0
    and video_url like '%/storage/v1/object/public/videos/uploads/%'
  );

-- The bucket accepts only video files up to 50 MB (the seed script creates it; this tightens it).
update storage.buckets
   set file_size_limit = 52428800,
       allowed_mime_types = array['video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp', 'video/x-matroska']
 where id = 'videos';

drop policy if exists "anyone can upload videos" on storage.objects;
create policy "anyone can upload videos" on storage.objects for insert to anon, authenticated
  with check (bucket_id = 'videos' and name like 'uploads/%');

-- ───────────── Follows and likes ─────────────
-- There are no accounts yet, so a "person" is the handle their phone made up. Both tables are read-only
-- to the app; every change goes through the functions below. They are idempotent (the same follow or
-- like twice changes nothing), and nobody can follow themselves.

create table if not exists public.follows (
  follower_handle text not null check (char_length(follower_handle) between 1 and 40),
  followed_handle text not null check (char_length(followed_handle) between 1 and 40),
  created_at      timestamptz not null default now(),
  primary key (follower_handle, followed_handle),
  check (follower_handle <> followed_handle)
);
create index if not exists follows_followed_idx on public.follows (followed_handle);
alter table public.follows enable row level security;
drop policy if exists "follows are public" on public.follows;
create policy "follows are public" on public.follows for select using (true);
grant select on public.follows to anon, authenticated;

create table if not exists public.post_likes (
  post_id      uuid not null references public.posts(id) on delete cascade,
  liker_handle text not null check (char_length(liker_handle) between 1 and 40),
  created_at   timestamptz not null default now(),
  primary key (post_id, liker_handle)
);
create index if not exists post_likes_liker_idx on public.post_likes (liker_handle);
alter table public.post_likes enable row level security;
drop policy if exists "likes are public" on public.post_likes;
create policy "likes are public" on public.post_likes for select using (true);
grant select on public.post_likes to anon, authenticated;

create or replace function public.set_follow(p_follower text, p_followed text, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
begin
  if p_follower is null or p_followed is null or p_follower = p_followed
     or char_length(p_follower) not between 1 and 40
     or char_length(p_followed) not between 1 and 40 then
    return;
  end if;
  if p_on then
    insert into public.follows (follower_handle, followed_handle) values (p_follower, p_followed)
      on conflict do nothing;
  else
    delete from public.follows where follower_handle = p_follower and followed_handle = p_followed;
  end if;
end $$;

-- Adds or removes one person's like and moves posts.like_count by exactly one, only when a row really
-- changed. Seeded posts keep their starting count, so this adds to it rather than recounting.
create or replace function public.set_like(p_video_url text, p_liker text, p_on boolean)
returns void language plpgsql security definer set search_path = public as $$
declare pid uuid; n int;
begin
  if p_liker is null or char_length(p_liker) not between 1 and 40 then return; end if;
  select id into pid from public.posts where video_url = p_video_url;
  if pid is null then return; end if;
  if p_on then
    insert into public.post_likes (post_id, liker_handle) values (pid, p_liker) on conflict do nothing;
    get diagnostics n = row_count;
    if n > 0 then update public.posts set like_count = like_count + 1 where id = pid; end if;
  else
    delete from public.post_likes where post_id = pid and liker_handle = p_liker;
    get diagnostics n = row_count;
    if n > 0 then update public.posts set like_count = greatest(like_count - 1, 0) where id = pid; end if;
  end if;
end $$;

-- What the profile shows: people who follow this handle, and likes across all of their videos.
create or replace function public.profile_counts(p_handle text)
returns table (followers int, likes int) language sql stable security definer set search_path = public as $$
  select (select count(*)::int from public.follows where followed_handle = p_handle),
         (select coalesce(sum(like_count), 0)::int from public.posts where author_handle = p_handle);
$$;

revoke all on function public.set_follow(text, text, boolean) from public;
revoke all on function public.set_like(text, text, boolean) from public;
revoke all on function public.profile_counts(text) from public;
grant execute on function public.set_follow(text, text, boolean) to anon, authenticated;
grant execute on function public.set_like(text, text, boolean) to anon, authenticated;
grant execute on function public.profile_counts(text) to anon, authenticated;

-- Accounts: one username per person. Run this in the Supabase SQL editor.
create table if not exists public.orbit_profiles (
  id uuid primary key references auth.users on delete cascade,
  username text not null unique
);
alter table public.orbit_profiles enable row level security;
drop policy if exists "profiles are public" on public.orbit_profiles;
create policy "profiles are public" on public.orbit_profiles for select using (true);
create or replace function public.add_orbit_profile() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into public.orbit_profiles (id, username) values (new.id, coalesce(new.raw_user_meta_data->>'username', new.id::text));
  return new;
end $$;
-- The live project already had a differently shaped "profiles" table, so sign-ups failed against it.
-- Orbit keeps its own table and leaves that one alone.
drop trigger if exists on_auth_user_created on auth.users;
drop trigger if exists on_orbit_user_created on auth.users;
create trigger on_orbit_user_created after insert on auth.users for each row execute function public.add_orbit_profile();

-- Lets people choose or change their own username. Run after the accounts block.
drop policy if exists "own profile update" on public.orbit_profiles;
create policy "own profile update" on public.orbit_profiles for update using (auth.uid() = id);

-- A profile problem must never block a Google sign-up, which arrives without a username.
create or replace function public.add_orbit_profile() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  begin
    insert into public.orbit_profiles (id, username)
    values (new.id, coalesce(new.raw_user_meta_data->>'username', new.id::text))
    on conflict (id) do nothing;
  exception when others then
    if new.raw_user_meta_data->>'username' is not null then raise; end if;
  end;
  return new;
end $$;


-- Profile details: name, bio, link, photo, cover and up to three pinned videos.
alter table public.orbit_profiles add column if not exists display_name text;
alter table public.orbit_profiles add column if not exists bio text;
alter table public.orbit_profiles add column if not exists link text;
alter table public.orbit_profiles add column if not exists avatar_url text;
alter table public.orbit_profiles add column if not exists cover_url text;
alter table public.orbit_profiles add column if not exists pinned text[] not null default '{}';
alter table public.orbit_profiles drop constraint if exists profiles_details_ck;
alter table public.orbit_profiles add constraint profiles_details_ck check (
  char_length(display_name) <= 30
  and char_length(bio) <= 150
  and char_length(link) <= 100 and (link is null or link ~* '^https?://[^ ]+\.[^ ]+$')
  and cardinality(pinned) <= 3
  -- A photo or cover can only point at a file in the owner's own folder of the profiles bucket.
  and (avatar_url is null or position('/storage/v1/object/public/profiles/' || id::text || '/' in avatar_url) > 0)
  and (cover_url is null or position('/storage/v1/object/public/profiles/' || id::text || '/' in cover_url) > 0)
);
drop policy if exists "own profile update" on public.orbit_profiles;
create policy "own profile update" on public.orbit_profiles for update using (auth.uid() = id) with check (auth.uid() = id);

-- Photos and covers: public to read, but only the signed-in owner can write inside their own folder (<user id>/...).
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('profiles', 'profiles', true, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;
-- Replacing or deleting a file also needs permission to see it.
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

-- Accounts made before this table existed.
insert into public.orbit_profiles (id, username)
  select id, coalesce(raw_user_meta_data->>'username', id::text) from auth.users
  on conflict do nothing;

-- Table permissions, stated outright: without them a signed-in save is refused with 403.
-- Row level security above still limits each account to its own row; id can never be changed.
grant select on public.orbit_profiles to anon, authenticated;
grant update (username, display_name, bio, link, avatar_url, cover_url, pinned) on public.orbit_profiles to authenticated;
