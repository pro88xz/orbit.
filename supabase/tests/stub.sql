-- Just enough of Supabase to run schema.sql in a plain Postgres: roles, auth and storage.
do $$ begin
  if not exists (select 1 from pg_roles where rolname = 'anon') then create role anon nologin; end if;
  if not exists (select 1 from pg_roles where rolname = 'authenticated') then create role authenticated nologin; end if;
  if not exists (select 1 from pg_roles where rolname = 'service_role') then create role service_role nologin bypassrls; end if;
end $$;
grant usage on schema public to anon, authenticated, service_role;
create schema auth; grant usage on schema auth to anon, authenticated, service_role;
create table auth.users (id uuid primary key default gen_random_uuid(), email text, raw_user_meta_data jsonb not null default '{}');
create function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
create schema storage; grant usage on schema storage to anon, authenticated, service_role;
create table storage.buckets (id text primary key, name text, public boolean, file_size_limit bigint, allowed_mime_types text[]);
create table storage.objects (id uuid primary key default gen_random_uuid(), bucket_id text, name text);
alter table storage.objects enable row level security;
grant select, insert, update, delete on storage.objects to anon, authenticated;
create function storage.foldername(name text) returns text[] language sql immutable as $$ select (string_to_array(name, '/'))[1:array_length(string_to_array(name, '/'), 1) - 1] $$;

-- The live tables as the app uses them. The real ones are not in this repository yet.
create table public.live_streams (id uuid primary key default gen_random_uuid(), host_id uuid, status text default 'live');
create table public.live_messages (id uuid primary key default gen_random_uuid(), stream_id uuid references public.live_streams, user_id uuid, body text);
create table public.live_polls (id uuid primary key default gen_random_uuid(), stream_id uuid references public.live_streams, host_id uuid);
create table public.live_poll_votes (poll_id uuid references public.live_polls, user_id uuid, option_index int);
create table public.live_guests (id uuid primary key default gen_random_uuid(), stream_id uuid references public.live_streams, user_id uuid);
create table public.live_bans (stream_id uuid references public.live_streams, user_id uuid, banned_by uuid);
grant select on public.live_streams, public.live_messages to anon, authenticated;

-- The live project has this too, made elsewhere and closed to the server's own account.
create function public.check_request() returns void language sql as $$ select $$;
revoke all on function public.check_request() from public; grant execute on function public.check_request() to anon, authenticated;
