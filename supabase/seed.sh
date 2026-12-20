#!/usr/bin/env bash
# Creates the public "videos" bucket, uploads full-bleed 9:16 test clips (with audio),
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

# Full-bleed 9:16 test feed: 720x1280 cuts from Blender open movies.
# All three films are CC-BY (c) Blender Foundation, so every caption carries a credit.
# Each source lists fallbacks; the first URL that answers HTTP 200 is used.
declare -A SOURCES=(
  [bbb]="https://mirrors.mit.edu/kodi/demo-files/BBB/bbb_sunflower_1080p_30fps_normal.mp4 https://download.blender.org/demo/movies/BBB/bbb_sunflower_1080p_30fps_normal.mp4 https://download.blender.org/peach/bigbuckbunny_movies/big_buck_bunny_1080p_h264.mov https://download.blender.org/peach/bigbuckbunny_movies/big_buck_bunny_720p_h264.mov"
  [sintel]="https://download.blender.org/durian/trailer/sintel_trailer-1080p.mp4 https://download.blender.org/durian/trailer/sintel_trailer-720p.mp4 https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4"
  [tos]="https://download.blender.org/demo/movies/ToS/tears_of_steel_1080p.mov https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov"
)
declare -A SRC_URL=()
PICKED=""
pick_source() { # sets PICKED to the first reachable URL for a source key (cached)
  local key=$1 u code
  if [ -z "${SRC_URL[$key]+x}" ]; then
    SRC_URL[$key]=""
    for u in ${SOURCES[$key]}; do
      code=$(curl -sIL -m 30 -A "Mozilla/5.0" -o /dev/null -w '%{http_code}' "$u" || echo 000)
      if [ "$code" = "200" ]; then SRC_URL[$key]=$u; break; fi
      echo "::warning title=source $key::$u -> HTTP $code"
    done
  fi
  PICKED=${SRC_URL[$key]}
}
make_vertical() { # src start-seconds duration-seconds out.mp4
  local fade; fade=$(awk -v d="$3" 'BEGIN{printf "%.2f", d-0.4}')
  timeout 420 ffmpeg -nostdin -v error -y -ss "$2" -i "$1" -t "$3" \
    -vf "crop=w='min(iw,ih*9/16)':h=ih,scale=720:1280:flags=lanczos,setsar=1,fps=30,format=yuv420p" \
    -af "afade=t=in:d=0.15,afade=t=out:st=${fade}:d=0.4" \
    -c:v libx264 -preset veryfast -crf 23 -profile:v high \
    -c:a aac -b:a 128k -ac 2 -ar 44100 \
    -movflags +faststart "$4"
}

# name | handle | caption | likes | comments | source | start(s) | duration(s)
CLIPS='bbb_01|the.daily.frame|Big Buck Bunny wakes up 🐰 #discover  (cc) Blender Foundation|2400|186|bbb|62|14
sintel_01|create.with.us|Sintel, first look 🎬 #creators  (cc) Blender Foundation|1800|123|sintel|4|13
bbb_02|orbit.community|Morning in the meadow 🌿 #community  (cc) Blender Foundation|986|74|bbb|118|14
tos_01|stem.lab|Tears of Steel, a sci-fi test shot 🤖 #STEM  (cc) Blender Foundation|3100|240|tos|120|15
bbb_03|the.daily.frame|Three troublemakers 😈 #discover  (cc) Blender Foundation|1200|91|bbb|175|14
sintel_02|create.with.us|A dragon appears 🐉 #creators  (cc) Blender Foundation|2200|158|sintel|20|13
bbb_04|orbit.community|Revenge plan, step one #community  (cc) Blender Foundation|752|58|bbb|232|14
tos_02|stem.lab|Building the future 🔧 #STEM  (cc) Blender Foundation|1500|102|tos|300|15
bbb_05|the.daily.frame|Chaos in the forest 🍃 #discover  (cc) Blender Foundation|640|44|bbb|290|14
sintel_03|create.with.us|Into the snow ❄️ #creators  (cc) Blender Foundation|2600|201|sintel|36|13
bbb_06|orbit.community|Butterflies and a big surprise 🦋 #community  (cc) Blender Foundation|1900|133|bbb|355|14
tos_03|stem.lab|Robots vs. humans #STEM  (cc) Blender Foundation|870|61|tos|500|15
bbb_07|the.daily.frame|The big finish 🎉 #discover  (cc) Blender Foundation|3300|265|bbb|420|14'

HAVE_FFPROBE=0; command -v ffprobe >/dev/null && HAVE_FFPROBE=1
rows='[]'
while IFS='|' read -r name handle caption likes comments key start dur; do
  pick_source "$key"
  if [ -z "$PICKED" ]; then echo "::warning title=skipped $name::no reachable source for $key"; continue; fi
  if ! make_vertical "$PICKED" "$start" "$dur" "/tmp/$name.mp4" || [ ! -s "/tmp/$name.mp4" ]; then
    echo "::warning title=skipped $name::ffmpeg could not cut $key at ${start}s"; continue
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
