#!/usr/bin/env bash
# Creates the public "videos" bucket, uploads test clips that HAVE AN AUDIO TRACK,
# upserts them as feed rows, and removes older test rows that are not in this list.
set -euo pipefail
: "${SUPABASE_URL:?}" "${SUPABASE_SECRET_KEY:?}" "${SUPABASE_ACCESS_TOKEN:?}" "${SUPABASE_REF:?}"
KEY=(-H "apikey: $SUPABASE_SECRET_KEY")

fail() { echo "::error title=$1::$2"; exit 1; }
call() {
  local label=$1; shift
  local code
  code=$(curl -sS -o /tmp/resp.out -w '%{http_code}' "$@") || fail "$label" "curl error"
  if [ "$code" -ge 400 ]; then fail "$label" "HTTP $code $(head -c 300 /tmp/resp.out | tr '\n' ' ')"; fi
}

code=$(curl -s -o /tmp/bucket.out -w '%{http_code}' -X POST "$SUPABASE_URL/storage/v1/bucket" \
  "${KEY[@]}" -H "Content-Type: application/json" \
  -d '{"id":"videos","name":"videos","public":true,"file_size_limit":52428800}')
case "$code" in 200|201|400|409) ;; *) fail "create bucket" "HTTP $code $(head -c 300 /tmp/bucket.out)" ;; esac

# name | handle | caption | likes | comments | source url
CLIPS='sintel_trailer|create.with.us|Sintel, the official trailer 🎬 #creators|1800|123|https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4
bbb_sound|the.daily.frame|Big Buck Bunny, with sound 🐰 #discover|986|74|https://www.w3schools.com/html/mov_bbb.mp4
bear|stem.lab|Wildlife in the wild 🐻 #STEM|3100|240|https://www.w3schools.com/html/movie.mp4
sample5|orbit.community|Five seconds, full sound #community|2400|186|https://samplelib.com/lib/preview/mp4/sample-5s.mp4
sample10|stem.lab|Ten seconds of motion and sound #STEM|1200|91|https://samplelib.com/lib/preview/mp4/sample-10s.mp4
learn|create.with.us|Sample clip with audio #creators|752|58|https://www.learningcontainer.com/wp-content/uploads/2020/05/sample-mp4-file.mp4
filesamples|the.daily.frame|Another clip with audio #discover|640|44|https://filesamples.com/samples/video/mp4/sample_640x360.mp4
flower|orbit.community|Spring is moving 🌸 #community|2400|186|https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4
bunny360|the.daily.frame|Meet the big buck #discover|986|74|https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4
jellyfish|stem.lab|How jellyfish move #STEM|3100|240|https://test-videos.co.uk/vids/jellyfish/mp4/h264/360/Jellyfish_360_10s_1MB.mp4'

HAVE_FFPROBE=0; command -v ffprobe >/dev/null && HAVE_FFPROBE=1
rows='[]'
while IFS='|' read -r name handle caption likes comments src; do
  dl=$(curl -sSL -A "Mozilla/5.0" -o "/tmp/$name.mp4" -w '%{http_code}' "$src" || echo 000)
  if [ "$dl" != "200" ] || [ ! -s "/tmp/$name.mp4" ]; then
    echo "::warning title=skipped $name::download HTTP $dl"; continue
  fi
  if [ "$HAVE_FFPROBE" = 1 ]; then
    acodec=$(ffprobe -v error -select_streams a:0 -show_entries stream=codec_name -of csv=p=0 "/tmp/$name.mp4" 2>/dev/null || true)
    if [ -z "$acodec" ]; then echo "::warning title=no audio $name::silent clip, not used"; continue; fi
  else acodec="unchecked"; fi
  size=$(stat -c %s "/tmp/$name.mp4")
  if [ "$size" -gt 52428800 ]; then echo "::warning title=too big $name::$size bytes"; continue; fi
  call "upload $name" -X POST "$SUPABASE_URL/storage/v1/object/videos/$name.mp4" "${KEY[@]}" \
    -H "Content-Type: video/mp4" -H "x-upsert: true" --data-binary "@/tmp/$name.mp4"
  echo "::notice title=added $name::audio=$acodec size=$size"
  rows=$(jq -c --arg h "$handle" --arg c "$caption" --arg u "$SUPABASE_URL/storage/v1/object/public/videos/$name.mp4" \
    --argjson l "$likes" --argjson m "$comments" \
    '. + [{author_handle:$h, caption:$c, video_url:$u, like_count:$l, comment_count:$m}]' <<<"$rows")
done <<<"$CLIPS"

[ "$(jq length <<<"$rows")" -gt 0 ] || fail "no clips" "no clip with audio could be downloaded"
echo "$rows" > /tmp/rows.json
jq -n --slurpfile r /tmp/rows.json '($r[0]|tojson) as $j | {query: (
  "insert into public.posts (author_handle, caption, video_url, like_count, comment_count) select author_handle, caption, video_url, like_count, comment_count from jsonb_to_recordset($j$" + $j + "$j$::jsonb) as x(author_handle text, caption text, video_url text, like_count int, comment_count int) on conflict (video_url) do update set author_handle=excluded.author_handle, caption=excluded.caption, like_count=excluded.like_count, comment_count=excluded.comment_count; " +
  "delete from public.posts where video_url not in (select video_url from jsonb_to_recordset($j$" + $j + "$j$::jsonb) as y(video_url text));")}' > /tmp/seed.json
call "seed posts" -X POST "https://api.supabase.com/v1/projects/$SUPABASE_REF/database/query" \
  -H "Authorization: Bearer $SUPABASE_ACCESS_TOKEN" -H "Content-Type: application/json" -d @/tmp/seed.json
echo "::notice title=feed::$(jq length <<<"$rows") posts with audio seeded"
