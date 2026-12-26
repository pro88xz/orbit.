#!/usr/bin/env bash
# Creates the public "videos" bucket, uploads test clips (all with audio) in many aspect ratios,
# upserts them as feed rows, and removes older seeded rows that are not in this list (user uploads under uploads/ are never touched).
if [ "${ALLOW_BLENDER_RESEED:-0}" != "1" ]; then echo "Refusing to wipe/reseed Blender clips without ALLOW_BLENDER_RESEED=1"; exit 0; fi
set -euo pipefail
: "${SUPABASE_URL:?}" "${SUPABASE_SECRET_KEY:?}" "${SUPABASE_ACCESS_TOKEN:?}" "${SUPABASE_REF:?}"
KEY=(-H "apikey: $SUPABASE_SECRET_KEY")

fail() { echo "::error title=$1::$2"; exit 1; }
call() {
  local label=$1; shift
  local code attempt
  for attempt in 1 2 3 4; do
    code=$(curl -sS -o /tmp/resp.out -w '%{http_code}' "$@") || code=000
    if [ "$code" -lt 400 ] && [ "$code" != "000" ]; then return 0; fi
    if [ "$code" != "000" ] && [ "$code" -lt 500 ]; then
      fail "$label" "HTTP $code $(head -c 300 /tmp/resp.out | tr '\n' ' ')"
    fi
    echo "::warning title=$label::HTTP $code, retry $attempt"
    sleep $((attempt * 2))
  done
  fail "$label" "HTTP $code $(head -c 300 /tmp/resp.out | tr '\n' ' ')"
}

code=$(curl -s -o /tmp/bucket.out -w '%{http_code}' -X POST "$SUPABASE_URL/storage/v1/bucket" \
  "${KEY[@]}" -H "Content-Type: application/json" \
  -d '{"id":"videos","name":"videos","public":true,"file_size_limit":52428800}')
case "$code" in 200|201|400|409) ;; *) fail "create bucket" "HTTP $code $(head -c 300 /tmp/bucket.out)" ;; esac

# Test feed covering every common aspect ratio, all with audio.
#  - Real clips: cuts from Blender open movies, all CC-BY (c) Blender Foundation (credit in each caption).
# Each source lists fallbacks; the first URL that answers HTTP 200 is used.
declare -A SOURCES=(
  [bbb]="https://mirrors.mit.edu/kodi/demo-files/BBB/bbb_sunflower_1080p_30fps_normal.mp4 https://download.blender.org/demo/movies/BBB/bbb_sunflower_1080p_30fps_normal.mp4 https://download.blender.org/peach/bigbuckbunny_movies/big_buck_bunny_1080p_h264.mov https://download.blender.org/peach/bigbuckbunny_movies/big_buck_bunny_720p_h264.mov"
  [sintel]="https://download.blender.org/durian/trailer/sintel_trailer-1080p.mp4 https://download.blender.org/durian/trailer/sintel_trailer-720p.mp4 https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4"
  [sintelfull]="https://download.blender.org/demo/movies/Sintel.2010.1080p.mkv https://download.blender.org/demo/movies/Sintel.2010.720p.mkv https://download.blender.org/durian/movies/sintel-1280-surround.mp4 https://download.blender.org/durian/movies/sintel-1024-surround.mp4 https://download.blender.org/durian/movies/Sintel.2010.1080p.mkv https://download.blender.org/durian/movies/Sintel.2010.720p.mkv https://archive.org/download/Sintel/sintel-2048-surround.mp4"
  [tos]="https://download.blender.org/demo/movies/ToS/tears_of_steel_1080p.mov https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4"
  [ed]="https://archive.org/download/ElephantsDream/ed_1024.mp4 https://download.blender.org/ED/elephantsdream-720-h264-st-aac.mov https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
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

# ratio key -> "label width height"
declare -A RATIO=(
  [916]="9:16 720 1280" [45]="4:5 720 900" [34]="3:4 720 960" [11]="1:1 720 720"
  [43]="4:3 960 720" [169]="16:9 1280 720" [219]="21:9 1280 544"
)
ENC=(-c:v libx264 -preset veryfast -crf 21 -profile:v high -c:a aac -b:a 128k -ac 2 -ar 44100 -movflags +faststart)

make_clip() { # src start-seconds duration-seconds width height out.mp4  (centre-crops to the ratio)
  local fade; fade=$(awk -v d="$3" 'BEGIN{printf "%.2f", d-0.4}')
  timeout 420 ffmpeg -nostdin -v error -y -ss "$2" -i "$1" -t "$3" \
    -vf "crop=w='min(iw,ih*$4/$5)':h='min(ih,iw*$5/$4)',scale=$4:$5:flags=lanczos,setsar=1,fps=30,format=yuv420p" \
    -af "afade=t=in:d=0.15,afade=t=out:st=${fade}:d=0.4" "${ENC[@]}" "$6"
}
make_testcard() { # label width height out.mp4
  local font=/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf
  printf '%s\n%sx%s' "$1" "$2" "$3" > /tmp/label.txt
  timeout 300 ffmpeg -nostdin -v error -y \
    -f lavfi -i "testsrc2=size=$2x$3:rate=30:duration=12" \
    -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=12" \
    -f lavfi -i "sine=frequency=660:sample_rate=44100:duration=12" \
    -filter_complex "[0:v]drawtext=fontfile=$font:textfile=/tmp/label.txt:fontcolor=white:fontsize=h/14:box=1:boxcolor=black@0.65:boxborderw=18:x=(w-text_w)/2:y=h*0.12,drawtext=fontfile=$font:text=%{n}:fontcolor=yellow:fontsize=h/22:box=1:boxcolor=black@0.6:x=(w-text_w)/2:y=h*0.85,format=yuv420p[v];[1:a][2:a]amerge=inputs=2,volume=0.3,afade=t=in:d=0.2,afade=t=out:st=11.5:d=0.5[a]" \
    -map "[v]" -map "[a]" "${ENC[@]}" "$4"
}

HAVE_FFPROBE=0; command -v ffprobe >/dev/null && HAVE_FFPROBE=1
rows='[]'
IDX=0; NOW=$(date +%s)
add_row() { # name handle caption likes comments (file is /tmp/$name.mp4)
  local name=$1 handle=$2 caption=$3 likes=$4 comments=$5 acodec size ts
  if [ "$HAVE_FFPROBE" = 1 ]; then
    acodec=$(ffprobe -v error -select_streams a:0 -show_entries stream=codec_name -of csv=p=0 "/tmp/$name.mp4" 2>/dev/null || true)
    if [ -z "$acodec" ]; then echo "::warning title=no audio $name::silent clip, not used"; return 0; fi
  else acodec="unchecked"; fi
  size=$(stat -c %s "/tmp/$name.mp4")
  if [ "$size" -gt 52428800 ]; then echo "::warning title=too big $name::$size bytes"; return 0; fi
  local existing
  existing=$(curl -sS -o /dev/null -w '%{http_code}' -I "$SUPABASE_URL/storage/v1/object/public/videos/$name.mp4" || echo 000)
  if [ "$existing" = "200" ]; then
    echo "::notice title=kept $name::already in storage, skip re-upload"
  else
    call "upload $name" -X POST "$SUPABASE_URL/storage/v1/object/videos/$name.mp4" "${KEY[@]}" \
      -H "Content-Type: video/mp4" -H "Cache-Control: public, max-age=31536000, immutable" \
      -H "x-upsert: true" --data-binary "@/tmp/$name.mp4"
  fi
  ts=$(date -u -d "@$((NOW - IDX * 90))" +%Y-%m-%dT%H:%M:%SZ); IDX=$((IDX + 1))
  echo "::notice title=added $name::$(ffprobe -v error -select_streams v:0 -show_entries stream=width,height -of csv=s=x:p=0 "/tmp/$name.mp4" 2>/dev/null) audio=$acodec size=$size"
  rows=$(jq -c --arg h "$handle" --arg c "$caption" --arg u "$SUPABASE_URL/storage/v1/object/public/videos/$name.mp4" \
    --argjson l "$likes" --argjson m "$comments" --arg t "$ts" \
    '. + [{author_handle:$h, caption:$c, video_url:$u, like_count:$l, comment_count:$m, created_at:$t}]' <<<"$rows")
}

# name | handle | caption | likes | comments | source | start(s) | duration(s) | ratio
CLIPS='bbb_01|the.daily.frame|Big Buck Bunny wakes up 🐰 #discover  (cc) Blender Foundation|2400|186|bbb|62|14|916
bbb_wide|the.daily.frame|Meadow in widescreen 🌄 #discover  (cc) Blender Foundation|2100|140|bbb|118|14|169
sintel_01|create.with.us|Sintel, first look 🎬 #creators  (cc) Blender Foundation|1800|123|sintel|4|13|916
tos_square|stem.lab|Tears of Steel, square cut 🤖 #STEM  (cc) Blender Foundation|3100|240|tos|120|15|11
ed_01|orbit.community|Elephants Dream, opening 🐘 #community  (cc) Blender Foundation|986|74|ed|40|14|916
sintel_45|create.with.us|Into the snow ❄️ #creators  (cc) Blender Foundation|2600|201|sintelfull|520|13|45
bbb_cine|the.daily.frame|Cinematic bunny 🎞️ #discover  (cc) Blender Foundation|1200|91|bbb|175|14|219
tos_wide|stem.lab|Robots vs. humans #STEM  (cc) Blender Foundation|870|61|tos|500|15|169
ed_wide|orbit.community|A strange machine ⚙️ #community  (cc) Blender Foundation|640|44|ed|200|14|169
sintel_34|create.with.us|A dragon appears 🐉 #creators  (cc) Blender Foundation|2200|158|sintelfull|900|13|34
bbb_45|the.daily.frame|Butterflies and a big surprise 🦋 #discover  (cc) Blender Foundation|1900|133|bbb|355|14|45
tos_02|stem.lab|Building the future 🔧 #STEM  (cc) Blender Foundation|1500|102|tos|300|15|916
ed_square|orbit.community|Elephants Dream, square 🟦 #community  (cc) Blender Foundation|752|58|ed|420|14|11
bbb_43|the.daily.frame|The big finish 🎉 #discover  (cc) Blender Foundation|3300|265|bbb|420|14|43'

while IFS='|' read -r name handle caption likes comments key start dur rk; do
  read -r label W H <<<"${RATIO[$rk]}"
  pick_source "$key"
  if [ -z "$PICKED" ]; then echo "::warning title=skipped $name::no reachable source for $key"; continue; fi
  if ! make_clip "$PICKED" "$start" "$dur" "$W" "$H" "/tmp/$name.mp4" || [ ! -s "/tmp/$name.mp4" ]; then
    echo "::warning title=skipped $name::ffmpeg could not cut $key at ${start}s"; continue
  fi
  add_row "$name" "$handle" "$caption" "$likes" "$comments"
done <<<"$CLIPS"

# Test cards were removed from the feed; delete their files from storage too (ignore if already gone).
curl -s -o /dev/null -X DELETE "$SUPABASE_URL/storage/v1/object/videos" "${KEY[@]}" -H "Content-Type: application/json" \
  -d '{"prefixes":["testcard_916.mp4","testcard_45.mp4","testcard_34.mp4","testcard_11.mp4","testcard_43.mp4","testcard_169.mp4","testcard_219.mp4"]}' || true

[ "$(jq length <<<"$rows")" -gt 0 ] || fail "no clips" "no clip with audio could be produced"
echo "$rows" > /tmp/rows.json
jq -n --slurpfile r /tmp/rows.json '($r[0]|tojson) as $j | {query: (
  "insert into public.posts (author_handle, caption, video_url, like_count, comment_count, created_at) select author_handle, caption, video_url, like_count, comment_count, created_at from jsonb_to_recordset($j$" + $j + "$j$::jsonb) as x(author_handle text, caption text, video_url text, like_count int, comment_count int, created_at timestamptz) on conflict (video_url) do update set author_handle=excluded.author_handle, caption=excluded.caption, like_count=excluded.like_count, comment_count=excluded.comment_count, created_at=excluded.created_at; " +
  "delete from public.posts where video_url not like $u$%/videos/uploads/%$u$ and video_url not in (select video_url from jsonb_to_recordset($j$" + $j + "$j$::jsonb) as y(video_url text));")}' > /tmp/seed.json
call "seed posts" -X POST "https://api.supabase.com/v1/projects/$SUPABASE_REF/database/query" \
  -H "Authorization: Bearer $SUPABASE_ACCESS_TOKEN" -H "Content-Type: application/json" -d @/tmp/seed.json
echo "::notice title=feed::$(jq length <<<"$rows") posts with audio seeded"
