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
