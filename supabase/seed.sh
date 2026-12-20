#!/usr/bin/env bash
# Creates the public "videos" bucket, uploads test clips, and upserts feed rows.
# A clip that cannot be downloaded is skipped with a warning; at least one must succeed.
set -euo pipefail
: "${SUPABASE_URL:?}" "${SUPABASE_SECRET_KEY:?}"
KEY=(-H "apikey: $SUPABASE_SECRET_KEY")

fail() { echo "::error title=$1::$2"; exit 1; }
# call LABEL curl-args... : fails with a readable annotation on HTTP >= 400
call() {
  local label=$1; shift
  local code
  code=$(curl -sS -o /tmp/resp.out -w '%{http_code}' "$@") || fail "$label" "curl error"
  if [ "$code" -ge 400 ]; then fail "$label" "HTTP $code $(head -c 300 /tmp/resp.out | tr '\n' ' ')"; fi
}

code=$(curl -s -o /tmp/bucket.out -w '%{http_code}' -X POST "$SUPABASE_URL/storage/v1/bucket" \
  "${KEY[@]}" -H "Content-Type: application/json" \
  -d '{"id":"videos","name":"videos","public":true}')
echo "bucket: HTTP $code $(cat /tmp/bucket.out)"
case "$code" in 200|201|400|409) ;; *) fail "create bucket" "HTTP $code $(head -c 300 /tmp/bucket.out)" ;; esac

# name | handle | caption | likes | comments | source url
CLIPS='flower|orbit.community|Spring is moving 🌸 #community|2400|186|https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4
bunny|the.daily.frame|Meet the big buck 🐰 #discover|986|74|https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4
jellyfish|stem.lab|How jellyfish move, in motion #STEM|3100|240|https://test-videos.co.uk/vids/jellyfish/mp4/h264/360/Jellyfish_360_10s_1MB.mp4
sintel|create.with.us|Make room for more stories 🎬 #creators|1800|123|https://test-videos.co.uk/vids/sintel/mp4/h264/360/Sintel_360_10s_1MB.mp4
bbb|orbit.community|Another angle on the same scene #community|752|58|https://www.w3schools.com/html/mov_bbb.mp4
bear|stem.lab|Wildlife in the wild 🐻 #STEM|1200|91|https://www.w3schools.com/html/movie.mp4'

rows='[]'
while IFS='|' read -r name handle caption likes comments src; do
  dl=$(curl -sSL -A "Mozilla/5.0" -o "/tmp/$name.mp4" -w '%{http_code}' "$src" || echo 000)
  if [ "$dl" != "200" ] || [ ! -s "/tmp/$name.mp4" ]; then
    echo "::warning title=skipped $name::download HTTP $dl from $src"; continue
  fi
  call "upload $name" -X POST "$SUPABASE_URL/storage/v1/object/videos/$name.mp4" "${KEY[@]}" \
    -H "Content-Type: video/mp4" -H "x-upsert: true" --data-binary "@/tmp/$name.mp4"
  echo "uploaded $name.mp4"
  rows=$(jq -c --arg h "$handle" --arg c "$caption" --arg u "$SUPABASE_URL/storage/v1/object/public/videos/$name.mp4" \
    --argjson l "$likes" --argjson m "$comments" \
    '. + [{author_handle:$h, caption:$c, video_url:$u, like_count:$l, comment_count:$m}]' <<<"$rows")
done <<<"$CLIPS"

[ "$(jq length <<<"$rows")" -gt 0 ] || fail "no clips" "every download failed"
echo "$rows" > /tmp/rows.json
: "${SUPABASE_ACCESS_TOKEN:?}" "${SUPABASE_REF:?}"
jq -n --slurpfile r /tmp/rows.json '{query: ("insert into public.posts (author_handle, caption, video_url, like_count, comment_count) select author_handle, caption, video_url, like_count, comment_count from jsonb_to_recordset($j$" + ($r[0]|tojson) + "$j$::jsonb) as x(author_handle text, caption text, video_url text, like_count int, comment_count int) on conflict (video_url) do update set author_handle=excluded.author_handle, caption=excluded.caption, like_count=excluded.like_count, comment_count=excluded.comment_count")}' > /tmp/seed.json
call "seed posts" -X POST "https://api.supabase.com/v1/projects/$SUPABASE_REF/database/query" \
  -H "Authorization: Bearer $SUPABASE_ACCESS_TOKEN" -H "Content-Type: application/json" -d @/tmp/seed.json
echo "seeded $(jq length <<<"$rows") posts"
