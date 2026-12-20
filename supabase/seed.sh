#!/usr/bin/env bash
# Creates the public "videos" bucket, uploads test clips, and upserts feed rows.
set -euo pipefail
: "${SUPABASE_URL:?}" "${SUPABASE_SECRET_KEY:?}"
KEY=(-H "apikey: $SUPABASE_SECRET_KEY")
SRC="https://commondatastorage.googleapis.com/gtv-videos-bucket/sample"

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
case "$code" in 200|201|400|409) ;; *) exit 1 ;; esac

# name | handle | caption | likes | comments
CLIPS='ForBiggerBlazes|orbit.community|Blazing through the weekend 🔥 #community|2400|186
ForBiggerEscapes|the.daily.frame|Every escape starts with a first step #discover|986|74
ForBiggerFun|create.with.us|Make room for more fun 🎉 #creators|1800|123
ForBiggerJoyrides|stem.lab|Joyride physics, explained in motion #STEM|3100|240
ForBiggerMeltdowns|orbit.community|Calm after the meltdown 🌤️ #community|752|58'

rows='[]'
while IFS='|' read -r name handle caption likes comments; do
  call "download $name" -L "$SRC/$name.mp4" -o "/tmp/$name.mp4"
  call "upload $name" -X POST "$SUPABASE_URL/storage/v1/object/videos/$name.mp4" "${KEY[@]}" \
    -H "Content-Type: video/mp4" -H "x-upsert: true" --data-binary "@/tmp/$name.mp4"
  echo "uploaded $name.mp4"
  rows=$(jq -c --arg h "$handle" --arg c "$caption" --arg u "$SUPABASE_URL/storage/v1/object/public/videos/$name.mp4" \
    --argjson l "$likes" --argjson m "$comments" \
    '. + [{author_handle:$h, caption:$c, video_url:$u, like_count:$l, comment_count:$m}]' <<<"$rows")
done <<<"$CLIPS"

call "seed posts" -X POST "$SUPABASE_URL/rest/v1/posts?on_conflict=video_url" "${KEY[@]}" \
  -H "Content-Type: application/json" -H "Prefer: resolution=merge-duplicates,return=minimal" -d "$rows"
echo "seeded $(jq length <<<"$rows") posts"
