do $$ begin
  if (select count(*) from public.posts) <> 3 then raise exception 'videos were lost'; end if;
  if (select count(*) from public.follows) <> 1 then raise exception 'follows were lost'; end if;
  if exists (select 1 from public.posts where geohash is not null) then raise exception 'a location is still public'; end if;
  if (select geohash from public.post_places) <> 'ebz9k' then raise exception 'the location was lost'; end if;
  if (select array_agg(p.caption) from public.media_to_move(null) m join public.posts p using (id)) <> array['own'] then raise exception 'the wrong files are due to move'; end if;
  if (select count(*) from public.live_messages) <> 1 or (select viewer_count from public.live_streams) <> 3 then raise exception 'a live was changed'; end if;
  if (select count(*) from public.videos) <> 3 then raise exception 'the videos view broke'; end if;
  if exists (select 1 from public.posts where cover_ms is not null) then raise exception 'an old video was given a cover nobody chose'; end if;
  if exists (select 1 from public.posts where (topic is not null and topic_from is distinct from 'tags') or ai_made) then raise exception 'an old video was given a topic nobody chose'; end if;
  if (select count(*) from public.discover_feed(30)) = 0 then raise exception 'Discover is empty after the upgrade'; end if;
end $$;
