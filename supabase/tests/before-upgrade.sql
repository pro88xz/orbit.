-- People, videos and friendships from before the trust work.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000000a', 'ama', '{"username":"ama"}'), ('00000000-0000-0000-0000-00000000000b', 'ben', '{"username":"ben"}');
insert into public.posts (author_id, author_handle, caption, video_url, visibility, geohash, region) values
  ('00000000-0000-0000-0000-00000000000a', 'ama', 'pub', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/00000000-0000-0000-0000-00000000000a/pub.mp4', 'public', 'ebz9kq', 'Freetown'),
  ('00000000-0000-0000-0000-00000000000a', 'ama', 'own', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/00000000-0000-0000-0000-00000000000a/own.mp4', 'orbit', null, null),
  (null, 'seeded', 'seed', 'https://x.supabase.co/storage/v1/object/public/videos/seed/1.mp4', 'public', null, null);
insert into public.follows (follower_handle, followed_handle, follower_id, followed_id) values
  ('ben', 'ama', '00000000-0000-0000-0000-00000000000b', '00000000-0000-0000-0000-00000000000a');

-- Schemas from before Live was in this repository need its tables made first, as they were on the live project.
select to_regclass('public.live_streams') is null as no_live \gset
\if :no_live
create table public.live_streams (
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
create index live_streams_live_started_idx ON public.live_streams (status, started_at DESC) WHERE (status = 'live'::text);
create index live_streams_host_id_idx ON public.live_streams (host_id);
alter table public.live_streams enable row level security;
grant select, insert, update, delete on public.live_streams to authenticated;
create table public.live_messages (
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
create index live_messages_stream_created_idx ON public.live_messages (stream_id, created_at DESC);
create index live_messages_user_id_idx ON public.live_messages (user_id);
alter table public.live_messages enable row level security;
grant select, insert, update, delete on public.live_messages to authenticated;
create table public.live_polls (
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
create index live_polls_stream_created_idx ON public.live_polls (stream_id, created_at DESC);
create index live_polls_host_id_idx ON public.live_polls (host_id);
alter table public.live_polls enable row level security;
grant select, insert, update, delete on public.live_polls to authenticated;
create table public.live_poll_votes (
  poll_id uuid not null,
  user_id uuid not null,
  option_index smallint not null,
  created_at timestamp with time zone not null default now(),
  constraint live_poll_votes_option_index_check CHECK (((option_index >= 0) AND (option_index <= 3))),
  constraint live_poll_votes_pkey PRIMARY KEY (poll_id, user_id),
  constraint live_poll_votes_poll_id_fkey FOREIGN KEY (poll_id) REFERENCES public.live_polls(id) ON DELETE CASCADE,
  constraint live_poll_votes_user_id_fkey FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE
);
create index live_poll_votes_user_id_idx ON public.live_poll_votes (user_id);
alter table public.live_poll_votes enable row level security;
grant select, insert, update, delete on public.live_poll_votes to authenticated;
create table public.live_guests (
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
create index live_guests_stream_status_idx ON public.live_guests (stream_id, status);
create index live_guests_user_id_idx ON public.live_guests (user_id);
alter table public.live_guests enable row level security;
grant select, insert, update, delete on public.live_guests to authenticated;
create table public.live_bans (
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
create index live_bans_user_id_idx ON public.live_bans (user_id);
create index live_bans_banned_by_idx ON public.live_bans (banned_by);
alter table public.live_bans enable row level security;
grant select, insert, update, delete on public.live_bans to authenticated;
grant select on public.live_streams, public.live_messages, public.live_polls, public.live_poll_votes to anon;
create policy live_bans_delete on public.live_bans for delete to authenticated using ((EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_bans.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid))))));
create policy live_bans_insert on public.live_bans for insert to authenticated with check (((( SELECT auth.uid() AS uid) = banned_by) AND (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_bans.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid)))))));
create policy live_bans_select on public.live_bans for select to authenticated using (((( SELECT auth.uid() AS uid) = user_id) OR (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_bans.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid)))))));
create policy live_guests_insert on public.live_guests for insert to authenticated with check (((( SELECT auth.uid() AS uid) = user_id) AND (status = 'requested'::text)));
create policy live_guests_select on public.live_guests for select to authenticated using (((status = 'approved'::text) OR (( SELECT auth.uid() AS uid) = user_id) OR (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_guests.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid)))))));
create policy live_guests_update on public.live_guests for update to authenticated using (((( SELECT auth.uid() AS uid) = user_id) OR (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_guests.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid))))))) with check ((((( SELECT auth.uid() AS uid) = user_id) AND (status = ANY (ARRAY['left'::text, 'requested'::text]))) OR ((EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_guests.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid))))) AND (status = ANY (ARRAY['approved'::text, 'declined'::text, 'removed'::text])))));
create policy live_messages_delete on public.live_messages for delete to authenticated using (((( SELECT auth.uid() AS uid) = user_id) OR (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_messages.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid)))))));
create policy live_messages_insert on public.live_messages for insert to authenticated with check (((( SELECT auth.uid() AS uid) = user_id) AND (NOT (EXISTS ( SELECT 1
   FROM live_bans b
  WHERE ((b.stream_id = live_messages.stream_id) AND (b.user_id = ( SELECT auth.uid() AS uid))))))));
create policy live_messages_select on public.live_messages for select to anon,authenticated using (true);
create policy live_poll_votes_insert on public.live_poll_votes for insert to authenticated with check ((( SELECT auth.uid() AS uid) = user_id));
create policy live_poll_votes_select on public.live_poll_votes for select to anon,authenticated using (true);
create policy live_poll_votes_update on public.live_poll_votes for update to authenticated using ((( SELECT auth.uid() AS uid) = user_id)) with check ((( SELECT auth.uid() AS uid) = user_id));
create policy live_polls_delete on public.live_polls for delete to authenticated using (((( SELECT auth.uid() AS uid) = host_id) AND (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_polls.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid)))))));
create policy live_polls_insert on public.live_polls for insert to authenticated with check (((( SELECT auth.uid() AS uid) = host_id) AND (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_polls.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid)))))));
create policy live_polls_select on public.live_polls for select to anon,authenticated using (true);
create policy live_polls_update on public.live_polls for update to authenticated using (((( SELECT auth.uid() AS uid) = host_id) AND (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_polls.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid))))))) with check (((( SELECT auth.uid() AS uid) = host_id) AND (EXISTS ( SELECT 1
   FROM live_streams s
  WHERE ((s.id = live_polls.stream_id) AND (s.host_id = ( SELECT auth.uid() AS uid)))))));
create policy live_streams_delete on public.live_streams for delete to authenticated using ((( SELECT auth.uid() AS uid) = host_id));
create policy live_streams_insert on public.live_streams for insert to authenticated with check ((( SELECT auth.uid() AS uid) = host_id));
create policy live_streams_select on public.live_streams for select to anon,authenticated using (((status = 'live'::text) OR (( SELECT auth.uid() AS uid) = host_id)));
create policy live_streams_update on public.live_streams for update to authenticated using ((( SELECT auth.uid() AS uid) = host_id)) with check ((( SELECT auth.uid() AS uid) = host_id));
\endif
insert into public.live_streams (host_id, host_handle, room_name, viewer_count) values ('00000000-0000-0000-0000-00000000000a', 'ama', 'r1', 3);
insert into public.live_messages (stream_id, user_id, author_handle, body) select id, '00000000-0000-0000-0000-00000000000b', 'ben', 'hi' from public.live_streams;
update public.live_streams set viewer_count = 3;
