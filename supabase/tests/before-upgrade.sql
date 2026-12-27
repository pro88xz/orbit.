-- People, videos and friendships from before the trust work.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000000a', 'ama', '{"username":"ama"}'), ('00000000-0000-0000-0000-00000000000b', 'ben', '{"username":"ben"}');
insert into public.posts (author_id, author_handle, caption, video_url, visibility, geohash, region) values
  ('00000000-0000-0000-0000-00000000000a', 'ama', 'pub', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/00000000-0000-0000-0000-00000000000a/pub.mp4', 'public', 'ebz9kq', 'Freetown'),
  ('00000000-0000-0000-0000-00000000000a', 'ama', 'own', 'https://x.supabase.co/storage/v1/object/public/videos/uploads/00000000-0000-0000-0000-00000000000a/own.mp4', 'orbit', null, null),
  (null, 'seeded', 'seed', 'https://x.supabase.co/storage/v1/object/public/videos/seed/1.mp4', 'public', null, null);
insert into public.follows (follower_handle, followed_handle, follower_id, followed_id) values
  ('ben', 'ama', '00000000-0000-0000-0000-00000000000b', '00000000-0000-0000-0000-00000000000a');
