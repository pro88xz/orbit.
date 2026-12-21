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
