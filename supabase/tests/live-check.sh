#!/usr/bin/env bash
# Tries the real thing on the live project with two throwaway accounts, then removes them.
set -uE -o pipefail
trap 'echo "::error title=Trust check failed::line $LINENO: ${BASH_COMMAND:0:140}"; exit 1' ERR
ADMIN=(-H "apikey: $SUPABASE_SECRET_KEY" -H "Content-Type: application/json"); PUB=(-H "apikey: $SUPABASE_PUBLISHABLE_KEY")
N="cit$RANDOM$RANDOM"; PW="Ci-$RANDOM-$RANDOM-pw"; A="${N}a"; B="${N}b"
mk() { curl -fsS -X POST "$SUPABASE_URL/auth/v1/admin/users" "${ADMIN[@]}" -d "{\"email\":\"$1@example.com\",\"password\":\"$PW\",\"email_confirm\":true,\"user_metadata\":{\"username\":\"$1\"}}" | jq -er .id; }
login() { curl -fsS -X POST "$SUPABASE_URL/auth/v1/token?grant_type=password" "${PUB[@]}" -H "Content-Type: application/json" -d "{\"email\":\"$1@example.com\",\"password\":\"$PW\"}" | jq -er .access_token; }
IA=$(mk "$A"); IB=$(mk "$B"); IC= OTHER_IDS=
cleanup() {
  for b in private_videos videos; do for f in ci open gone held; do curl -s -o /dev/null -X DELETE "$SUPABASE_URL/storage/v1/object/$b/uploads/$IA/$f.mp4" "${ADMIN[@]}" || true; done; done
  for u in "$IA" "$IB" $IC $OTHER_IDS; do curl -s -o /dev/null -X POST "$SUPABASE_URL/rest/v1/rpc/purge_account" "${ADMIN[@]}" -d "{\"p_user\":\"$u\"}" || true; done
  for u in "$IA" "$IB" $IC $OTHER_IDS; do curl -s -o /dev/null -X DELETE "$SUPABASE_URL/auth/v1/admin/users/$u" "${ADMIN[@]}" || true; done
}
trap cleanup EXIT
TA=$(login "$A"); TB=$(login "$B")
# Says what the server answered when it refuses, instead of only that it did.
as() {
  local t=$1 out code; shift
  out=$(curl -sS -w '\n%{http_code}' "${PUB[@]}" -H "Authorization: Bearer $t" -H "Content-Type: application/json" "$@"); code=${out##*$'\n'}; out=${out%$'\n'*}
  if [ "$code" -ge 400 ]; then echo "::error title=Refused ($code)::${out:0:300}" >&2; return 1; fi
  printf '%s\n' "$out"
}
rpc() { as "$1" -X POST "$SUPABASE_URL/rest/v1/rpc/$2" -d "$3"; }
status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }
is() { if [ "$1" = "$2" ]; then echo "ok  $3"; else echo "::error title=Trust check failed::$3 (got $1, wanted $2)"; exit 1; fi; }

c=$(status -X POST "$SUPABASE_URL/rest/v1/rpc/push_notification" "${PUB[@]}" -H "Content-Type: application/json" -d '{"p_recipient":null,"p_actor":null,"p_kind":"like","p_body":""}')
is "$([ "$c" -ge 400 ] && echo no)" no "a stranger cannot write notifications"
n=$(curl -s -X POST "$SUPABASE_URL/storage/v1/object/list/videos" "${PUB[@]}" -H "Content-Type: application/json" -d '{"prefix":"uploads","limit":5}' | jq 'if type=="array" then length else 0 end')
is "$n" 0 "a stranger cannot list video files"
is "$(status "$SUPABASE_URL/rest/v1/live_streams?select=id&limit=1" "${PUB[@]}")" 200 "Live can still be read"

# Ages. Both are grown-ups, or nothing below would be allowed once everyone has been asked.
for t in "$TA" "$TB"; do is "$(rpc "$t" set_birth_date '{"p_born":"1990-05-03","p_rules":1}' | jq -r .)" adult "a date of birth is taken"; done
c=$(status "$SUPABASE_URL/rest/v1/birth_dates?select=born" "${PUB[@]}" -H "Authorization: Bearer $TB")
is "$([ "$c" -ge 400 ] && echo no)" no "nobody can read a date of birth"

# Live, all the way through on the real project. Nobody is in the streaming room, which it is happy to say.
rest() { as "$1" "${@:3}" "$SUPABASE_URL/rest/v1/$2"; }
clock() { curl -fsS "$SUPABASE_URL/rest/v1/live_clock?stream_id=eq.$1&select=seq,sent_seq,closing" "${ADMIN[@]}" | jq -r '.[0] | "\(.seq) \(.sent_seq) \(.closing)"'; }
room=$(rest "$TA" live_streams -X POST -H "Prefer: return=representation" -d "{\"host_id\":\"$IA\",\"host_handle\":\"x\",\"room_name\":\"ci-$N\",\"title\":\"Automatic check\",\"visibility\":\"followers\"}" | jq -er '.[0].id')
is "$(rpc "$TA" live_sync "{\"p_stream\":\"$room\",\"p_on_air\":true,\"p_present\":0}" | jq -r .room.stream.host_handle)" "$A" "a host sees their live in one call"
c=$(status -X POST "$SUPABASE_URL/rest/v1/rpc/live_sync" "${PUB[@]}" -H "Authorization: Bearer $TB" -H "Content-Type: application/json" -d "{\"p_stream\":\"$room\"}")
is "$([ "$c" -ge 400 ] && echo no)" no "a live for followers is shut to a stranger"
rpc "$TA" live_say "{\"p_stream\":\"$room\",\"p_id\":\"$(cat /proc/sys/kernel/random/uuid)\",\"p_body\":\"automatic check\"}" >/dev/null
for _ in $(seq 30); do [ "$(clock "$room")" = "1 1 false" ] && break; sleep 1; done
health=$(curl -fsS -X POST "$SUPABASE_URL/rest/v1/rpc/live_health" "${ADMIN[@]}" -d '{}'); echo "::notice title=Live::$health, delivered: $(clock "$room")"
is "$(clock "$room")" "1 1 false" "a comment is handed to the streaming service by itself"
is "$(jq -r .key <<<"$health")" true "and signed"
rpc "$TA" live_word '{"p_word":"rotten","p_on":true}' >/dev/null; held=$(cat /proc/sys/kernel/random/uuid)
is "$(rpc "$TA" my_live_rules '{}' | jq -c .words)" '["rotten"]' "a host can block a word"
# Following is what lets the second account in. The live never becomes one that real people could see.
rpc "$TB" set_follow "{\"p_followed\":\"$A\",\"p_on\":true}" >/dev/null
is "$(rpc "$TB" live_say "{\"p_stream\":\"$room\",\"p_id\":\"$held\",\"p_body\":\"r0tten egg\"}" | jq -r .state)" held "a comment with it waits"
is "$(rpc "$TA" live_sync "{\"p_stream\":\"$room\"}" | jq -r '.desk.held[0].word')" rotten "the host sees it, and why"
is "$(rpc "$TB" live_sync "{\"p_stream\":\"$room\"}" | jq -c '[.desk, .chat[-1].state]')" '[null,"held"]' "whoever wrote it only sees that it waits"
# Questions: into the line, then on every screen.
rest "$TA" "live_streams?id=eq.$room" -X PATCH -d '{"asks_open":true}'; q1=$(cat /proc/sys/kernel/random/uuid)
is "$(rpc "$TB" live_ask "{\"p_stream\":\"$room\",\"p_id\":\"$q1\",\"p_body\":\"Is this a check?\"}" | jq -r .state)" waiting "a question joins the line"
is "$(rpc "$TA" live_sync "{\"p_stream\":\"$room\"}" | jq -r '.room.asks.top[0].body')" "Is this a check?" "and the host sees it"
rpc "$TA" live_ask_set "{\"p_ask\":\"$q1\",\"p_act\":\"show\"}" >/dev/null
is "$(rpc "$TB" live_sync "{\"p_stream\":\"$room\"}" | jq -r .room.asks.on.id)" "$q1" "one tap puts it on every screen"
# The stage: an invitation, a yes, and off again. Following back makes the second account a friend, who may be invited.
rest "$TA" "live_streams?id=eq.$room" -X PATCH -d '{"layout":"side"}'; rpc "$TA" set_follow "{\"p_followed\":\"$B\",\"p_on\":true}" >/dev/null
is "$(rpc "$TA" live_could_invite "{\"p_stream\":\"$room\",\"p_present\":[\"$IB\"]}" | jq -r '.[0].name')" "$B" "a host sees which friend could come up"
is "$(rpc "$TA" live_invite "{\"p_stream\":\"$room\",\"p_user\":\"$IB\"}" | jq -r .)" invited "and invites them"
is "$(rpc "$TB" live_sync "{\"p_stream\":\"$room\"}" | jq -r '.me.seat + " " + .room.stream.layout + " " + (.room.guests | length | tostring)')" "invited side 0" "they are told, and nobody is on stage yet"
is "$(rpc "$TB" live_go_on "{\"p_stream\":\"$room\"}" | jq -r .)" approved "their yes puts them there"
rest "$TB" "live_guests?stream_id=eq.$room&user_id=eq.$IB" -X PATCH -d '{"status":"left"}'
is "$(rpc "$TA" live_sync "{\"p_stream\":\"$room\"}" | jq -r '.room.guests | length')" 0 "and they can step off again"
rpc "$TA" set_follow "{\"p_followed\":\"$B\",\"p_on\":false}" >/dev/null
# Quiet feedback: the host learns that somebody asked, and not who or how few.
rpc "$TB" live_nudge "{\"p_stream\":\"$room\",\"p_what\":\"slower\"}" >/dev/null
is "$(rpc "$TA" live_sync "{\"p_stream\":\"$room\"}" | jq -c .nudges)" '{"slower":0}' "somebody asked the host to go slower"
rpc "$TA" live_heard "{\"p_stream\":\"$room\",\"p_what\":\"slower\"}" >/dev/null
is "$(rpc "$TB" live_sync "{\"p_stream\":\"$room\"}" | jq -r .room.stream.heard)" slower "and is told that the host heard"

rpc "$TA" live_date_set "{\"p_title\":\"A check\",\"p_topic\":\"General\",\"p_visibility\":\"followers\",\"p_at\":\"$(date -u -d '+2 days' +%Y-%m-%dT%H:%M:%SZ)\"}" >/dev/null
is "$(rpc "$TA" live_dates_near '{}' | jq -r 'map(select(.mine)) | .[0] | .title + " " + (.asked | tostring)')" "A check 0" "a host plans a live"
rpc "$TA" live_date_drop '{}' >/dev/null
is "$(rpc "$TA" live_dates_near '{}' | jq -r 'map(select(.mine)) | length')" 0 "and calls it off"

rpc "$TB" live_watch_together "{\"p_stream\":\"$room\"}" >/dev/null
is "$(rpc "$TB" live_sync "{\"p_stream\":\"$room\"}" | jq -c .friends)" '{"here":[],"notes":[]}' "somebody turns on watching with friends"
is "$(rpc "$TA" live_sync "{\"p_stream\":\"$room\"}" | jq -c .friends)" null "and the host is told nothing of it"
is "$(rpc "$TB" live_card '{"p_handle":"nobody.by.this.name"}' | jq -c .)" null "the page behind a shared link knows nobody by that name"
rpc "$TA" live_mute "{\"p_stream\":\"$room\",\"p_user\":\"$IB\",\"p_minutes\":5}" >/dev/null
is "$(curl -s -X POST "$SUPABASE_URL/rest/v1/rpc/live_say" "${PUB[@]}" -H "Authorization: Bearer $TB" -H "Content-Type: application/json" -d "{\"p_stream\":\"$room\",\"p_id\":\"$(cat /proc/sys/kernel/random/uuid)\",\"p_body\":\"hello\"}" | jq -r .message)" "You can't comment for 5 minutes." "someone muted can't comment"
is "$(rpc "$TA" live_sync "{\"p_stream\":\"$room\"}" | jq -r '.desk.log[0].what')" mute "and it is written down"
rpc "$TB" set_follow "{\"p_followed\":\"$A\",\"p_on\":false}" >/dev/null
if [ "$(jq -r .timer <<<"$health")" = true ]; then
  # Not even the server's key may write to this table, so pretend the host has gone the way the schema itself is applied.
  jq -n --arg id "$room" '{query: "update public.live_streams set host_seen_at = now() - interval \u00273 minutes\u0027 where id = \u0027\($id)\u0027"}' \
    | curl -fsS -o /dev/null -X POST "https://api.supabase.com/v1/projects/$SUPABASE_REF/database/query" -H "Authorization: Bearer $SUPABASE_ACCESS_TOKEN" -H "Content-Type: application/json" -d @-
  for _ in $(seq 75); do end=$(rest "$TA" "live_streams?id=eq.$room&select=end_reason" | jq -r '.[0].end_reason'); [ "$end" = quiet ] && break; sleep 1; done
  is "$end" quiet "a live whose host has gone is closed within a minute of being due"
else echo "::warning title=No timer::Dead lives close when someone looks at them, not by themselves."; fi

ffmpeg -v error -y -f lavfi -i testsrc=size=720x1280:rate=24:duration=1 -pix_fmt yuv420p /tmp/v.mp4
# First the way every app version already posts: a public video, with no word about folders.
curl -fsS -o /dev/null -X POST "$SUPABASE_URL/storage/v1/object/videos/uploads/$IA/open.mp4" "${PUB[@]}" -H "Authorization: Bearer $TA" -H "Content-Type: video/mp4" --data-binary @/tmp/v.mp4
open=$(as "$TA" -X POST "$SUPABASE_URL/functions/v1/publish-video" -d "{\"path\":\"uploads/$IA/open.mp4\",\"mime\":\"video/mp4\",\"watermark_clear\":true,\"quality_ok\":true,\"width\":720,\"height\":1280,\"duration_ms\":1000}")
is "$(status "$(jq -er .post.video_url <<<"$open")")" 200 "posting a public video works, and anyone can play it"
# A launch only waits for a reviewer here, so nobody is ever shown it, and it is taken back at once.
oid=$(jq -er .post.id <<<"$open"); rpc "$TB" launches_next '{}' >/dev/null
is "$(rpc "$TA" launch_options "{\"p_post\":\"$oid\"}" | jq -r '[.blocked, (.people | length)] | map(tostring) | join(" ")')" "null 7" "a public video can be promoted, and Orbit says how many could see it"
echo "::notice title=Launches::the server sees requests from $(rpc "$TA" my_country '{}' | jq -r '. // "no known country, so only Everywhere can be chosen"')"
lid=$(rpc "$TA" launch_start "{\"p_post\":\"$oid\",\"p_days\":1}" | jq -er .id)
is "$(rpc "$TA" my_launches '{}' | jq -r '.[0].launch.state')" check "it waits for a reviewer"
is "$(rpc "$TB" launches_next '{}' | jq --arg id "$oid" '[.[] | select(.post.id == $id)] | length')" 0 "and nobody is shown it"
c=$(status -X POST "$SUPABASE_URL/rest/v1/rpc/launch_decide" "${PUB[@]}" -H "Authorization: Bearer $TA" -H "Content-Type: application/json" -d "{\"p_launch\":\"$lid\",\"p_ok\":true}")
is "$([ "$c" -ge 400 ] && echo no)" no "nobody can let their own through"
rpc "$TA" launch_stop "{\"p_launch\":\"$lid\"}" >/dev/null; is "$(rpc "$TA" my_launches '{}' | jq length)" 0 "and it can be taken back"
path="uploads/$IA/ci.mp4"
curl -fsS -o /dev/null -X POST "$SUPABASE_URL/storage/v1/object/private_videos/$path" "${PUB[@]}" -H "Authorization: Bearer $TA" -H "Content-Type: video/mp4" -H "Cache-Control: private, no-store" --data-binary @/tmp/v.mp4
post=$(as "$TA" -X POST "$SUPABASE_URL/functions/v1/publish-video" -d "{\"path\":\"$path\",\"bucket\":\"private_videos\",\"mime\":\"video/mp4\",\"watermark_clear\":true,\"quality_ok\":true,\"width\":720,\"height\":1280,\"duration_ms\":1000,\"visibility\":\"friends\",\"cover_ms\":400,\"captions\":[{\"s\":0,\"e\":700,\"t\":\"Hello\"}]}")
url=$(jq -er .post.video_url <<<"$post"); id=$(jq -er .post.id <<<"$post")
is "$(jq -r .post.cover_ms <<<"$post") $(jq -r .post.cover_ms <<<"$open")" "400 null" "a chosen cover is kept, and an older app posts without one"
is "$(jq -c '.post.captions|map([.s,.e,.t])' <<<"$post") $(jq -c .post.captions <<<"$open")" '[[0,700,"Hello"]] null' "captions are kept, and an older app posts without them"
is "$(rpc "$TA" set_captions "{\"p_post\":\"$id\",\"p_captions\":[{\"s\":0,\"e\":500,\"t\":\"Fixed\"}]}" | jq -r '.captions[0].t')" Fixed "the maker can fix captions after posting"
c=$(status -X POST "$SUPABASE_URL/rest/v1/rpc/set_captions" "${PUB[@]}" -H "Authorization: Bearer $TB" -H "Content-Type: application/json" -d "{\"p_post\":\"$id\",\"p_captions\":[]}")
is "$([ "$c" -ge 400 ] && echo no)" no "nobody else can"
is "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TA")" 200 "the author can play a friends video"
is "$([ "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TB")" = 200 ] && echo open || echo shut)" shut "a stranger cannot"
is "$([ "$(status "$url")" = 200 ] && echo open || echo shut)" shut "the bare address does not open"
rpc "$TA" set_follow "{\"p_followed\":\"$B\",\"p_on\":true}"; rpc "$TB" set_follow "{\"p_followed\":\"$A\",\"p_on\":true}"
is "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TB" -H "Range: bytes=0-99")" 206 "a friend can play it, in pieces"
curl -s -o /dev/null -D - "$url" "${PUB[@]}" -H "Authorization: Bearer $TB" | grep -i "^cache-control\|^cf-cache" || true
# An alert, all the way: a message queues it, the database nudges send-alerts, Google is asked, and because this phone is made
# up Google says so and Orbit forgets it. Only the whole chain working makes the phone disappear.
have() { curl -fsS "$SUPABASE_URL/rest/v1/$1&limit=5" "${ADMIN[@]}" | jq length; }
rpc "$TA" register_phone '{"p_token":"ci-this-is-not-a-real-phone-0123456789"}' >/dev/null
is "$(have "phone_devices?select=token&user_id=eq.$IA")" 1 "a phone can ask for alerts"
c=$(status "$SUPABASE_URL/rest/v1/phone_devices?select=token" "${PUB[@]}" -H "Authorization: Bearer $TA")
is "$([ "$c" -ge 400 ] && echo no)" no "nobody can read phone addresses"
chat=$(rpc "$TB" open_conversation "{\"p_other\":\"$IA\"}" | jq -r .)
rpc "$TB" send_message "{\"p_conversation\":\"$chat\",\"p_body\":\"automatic check\"}" | jq -e .id >/dev/null
# Nobody pokes the sender by hand here. The database has to do it by itself.
if [ "${HAS_ALERT_KEY:-false}" = true ]; then
  for _ in $(seq 20); do [ "$(have "phone_devices?select=token&user_id=eq.$IA")" = 0 ] && break; sleep 2; done
  is "$(have "phone_devices?select=token&user_id=eq.$IA") $(have "alerts_due?select=id&recipient_id=eq.$IA")" "0 0" "an alert travels all the way to Google"
else
  is "$(have "alerts_due?select=id&recipient_id=eq.$IA")" 1 "an alert waits for the key"
  echo "::warning title=Phone alerts are not on yet::Everything is ready except the secret FIREBASE_SERVICE_ACCOUNT."
fi
is "$(status -X POST "$SUPABASE_URL/functions/v1/send-alerts" -d '{}')" 202 "calling the sender without an account does no harm"
# A third account says it is 12. It disappears for everyone else, and is not deleted on its first day.
C="${N}c"; IC=$(mk "$C"); TC=$(login "$C")
sees() { as "$TB" "$SUPABASE_URL/rest/v1/orbit_profiles?username=eq.$C&select=id" | jq length; }
is "$(sees)" 1 "a new account can be found"
is "$(rpc "$TC" set_birth_date "{\"p_born\":\"$(date -u -d '12 years ago' +%F)\"}" | jq -r .)" child "an account can say it is 12"
is "$(sees)" 0 "and nobody sees it after that"
is "$(status -X POST "$SUPABASE_URL/functions/v1/close-accounts" -d '{}')" 202 "closing accounts can be nudged"
sleep 4; is "$(rpc "$TC" my_age '{}' | jq -r '.[0].age_group')" child "an account that isn't due is left alone"
is "$(as "$TC" -X POST "$SUPABASE_URL/functions/v1/orbit-delete-account" -d "{\"username\":\"$C\"}" | jq -r .deleted)" true "and its owner can delete it at once"
IC=
# A forgotten password: a code signs its owner in once, the new password works, the old one doesn't, and whoever was signed
# in elsewhere is out. The code comes from the server here, so no email is sent.
forgot="${N}f"; forgotten=$(mk "$forgot"); OTHER_IDS="$forgotten"
elsewhere=$(curl -fsS -X POST "$SUPABASE_URL/auth/v1/token?grant_type=password" "${PUB[@]}" -H "Content-Type: application/json" -d "{\"email\":\"$forgot@example.com\",\"password\":\"$PW\"}" | jq -er .refresh_token)
mailcode=$(curl -fsS -X POST "$SUPABASE_URL/auth/v1/admin/generate_link" "${ADMIN[@]}" -d "{\"type\":\"recovery\",\"email\":\"$forgot@example.com\"}" | jq -er .email_otp)
is "${#mailcode}" 6 "a code has six digits"
usecode() { curl -s -w '\n%{http_code}' -X POST "$SUPABASE_URL/auth/v1/verify" "${PUB[@]}" -H "Content-Type: application/json" -d "{\"type\":\"recovery\",\"email\":\"$forgot@example.com\",\"token\":\"$1\"}"; }
opened=$(usecode "$mailcode"); is "${opened##*$'\n'}" 200 "the code signs its owner in"
fresh=$(jq -er .access_token <<<"${opened%$'\n'*}"); again=$(usecode "$mailcode"); is "$([ "${again##*$'\n'}" -ge 400 ] && echo no)" no "a second time it doesn't"
is "$(status -X PUT "$SUPABASE_URL/auth/v1/user" "${PUB[@]}" -H "Authorization: Bearer $fresh" -H "Content-Type: application/json" -d "{\"password\":\"$PW-new\"}")" 200 "a new password is saved"
is "$(status -X POST "$SUPABASE_URL/auth/v1/logout?scope=others" "${PUB[@]}" -H "Authorization: Bearer $fresh")" 204 "everyone else is signed out"
trypw() { status -X POST "$SUPABASE_URL/auth/v1/token?grant_type=$1" "${PUB[@]}" -H "Content-Type: application/json" -d "$2"; }
is "$(trypw password "{\"email\":\"$forgot@example.com\",\"password\":\"$PW-new\"}") $(trypw password "{\"email\":\"$forgot@example.com\",\"password\":\"$PW\"}")" "200 400" "the new password works and the old one doesn't"
is "$(trypw refresh_token "{\"refresh_token\":\"$elsewhere\"}")" 400 "a phone that was signed in before is out"

# Liking over and over is told once.
liked=$(jq -er .post.video_url <<<"$open")
for on in true false true false true; do rpc "$TB" set_like "{\"p_video_url\":\"$liked\",\"p_on\":$on}" >/dev/null; done
is "$(as "$TA" "$SUPABASE_URL/rest/v1/notifications?kind=eq.like&select=id" | jq length)" 1 "liking three times is told once"

# Deleting a video: the row at once, the file soon after, all by itself. A reported one only leaves the public folder.
put() { curl -fsS -o /dev/null -X POST "$SUPABASE_URL/storage/v1/object/videos/uploads/$IA/$1.mp4" "${PUB[@]}" -H "Authorization: Bearer $TA" -H "Content-Type: video/mp4" --data-binary @/tmp/v.mp4
  as "$TA" -X POST "$SUPABASE_URL/functions/v1/publish-video" -d "{\"path\":\"uploads/$IA/$1.mp4\",\"mime\":\"video/mp4\",\"watermark_clear\":true,\"quality_ok\":true,\"width\":720,\"height\":1280,\"duration_ms\":1000}" | jq -er .post.id; }
file() { curl -s -o /dev/null -w '%{http_code}' "$SUPABASE_URL/storage/v1/object/authenticated/$1/uploads/$IA/$2.mp4?now=$RANDOM" "${ADMIN[@]}"; }
gone=$(put gone); held=$(put held)
is "$(file videos gone) $(file videos held)" "200 200" "two more videos are up"
rpc "$TB" submit_report "{\"p_kind\":\"video\",\"p_target\":\"$held\",\"p_reason\":\"other\",\"p_details\":\"automatic check\"}" >/dev/null
for v in "$gone" "$held"; do rpc "$TA" delete_post "{\"p_post\":\"$v\"}" >/dev/null; done
is "$(as "$TA" "$SUPABASE_URL/rest/v1/posts?id=in.($gone,$held)&select=id" | jq length)" 0 "deleted videos are gone at once"
for _ in $(seq 30); do [ "$(file videos gone)" != 200 ] && [ "$(file videos held)" != 200 ] && break; sleep 2; done
is "$([ "$(file videos gone)" = 200 ] || [ "$(file private_videos gone)" = 200 ] && echo there || echo gone)" gone "and the file follows by itself"
is "$([ "$(file videos held)" = 200 ] && echo public || echo no) $(file private_videos held)" "no 200" "a reported one waits where only reviewers can open it"
rpc "$TB" submit_report "{\"p_kind\":\"video\",\"p_target\":\"$id\",\"p_reason\":\"other\",\"p_details\":\"automatic check\"}"
rpc "$TA" block_user "{\"p_handle\":\"$B\",\"p_on\":true}"
# The delivery network may replay a file to someone who has already watched it, on that same sign-in, whatever the file
# says about being kept. A sign-in lasts an hour. So this asks with a fresh one, which is what decides everything after.
sleep 2; TB=$(login "$B")
is "$([ "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TB")" = 200 ] && echo open || echo shut)" shut "blocking shuts it again"
rpc "$TA" block_user "{\"p_handle\":\"$B\",\"p_on\":false}"
as "$TA" -X PATCH "$SUPABASE_URL/rest/v1/user_privacy_settings?user_id=eq.$IA" -d '{"private_account":true}'
rpc "$TB" set_follow "{\"p_followed\":\"$A\",\"p_on\":true}"
is "$(rpc "$TB" follow_state "{\"p_other\":\"$IA\"}" | jq -r .)" requested "a private account has to say yes"

for _ in 1 2 3 4 5 6 7 8 9 10; do
  r=$(as "$TB" -X POST "$SUPABASE_URL/functions/v1/secure-media" -d '{}'); echo "moved into place: $r"
  [ "$(jq -r .more <<<"$r")" = true ] || break
done
gone=$(jq -er .post.video_url <<<"$open"); here=$(as "$TA" "$SUPABASE_URL/rest/v1/posts?caption=eq.&author_id=eq.$IA&visibility=eq.public&select=video_url" | jq -er '.[0].video_url')
is "$([[ "$here" == *"/authenticated/private_videos/"* ]] && echo locked || echo "$here")" locked "going private locks videos already posted"
is "$(status "$here" "${PUB[@]}" -H "Authorization: Bearer $TA")" 200 "and their author can still play them"
is "$([ "$(status "$gone?now=$RANDOM")" = 200 ] && echo open || echo shut)" shut "while the old public address is dead"
is "$(status -X POST "$SUPABASE_URL/functions/v1/orbit-delete-account" "${PUB[@]}" -H "Authorization: Bearer $TA" -H "Content-Type: application/json" -d '{"username":"wrong"}')" 400 "deleting an account needs its username"
for pair in "$TA $A" "$TB $B"; do set -- $pair; is "$(as "$1" -X POST "$SUPABASE_URL/functions/v1/orbit-delete-account" -d "{\"username\":\"$2\"}" | jq -r .deleted)" true "an account deletes itself"; done
is "$([ "$(status -X POST "$SUPABASE_URL/auth/v1/token?grant_type=password" "${PUB[@]}" -H "Content-Type: application/json" -d "{\"email\":\"$A@example.com\",\"password\":\"$PW\"}")" = 200 ] && echo in || echo gone)" gone "and its login is gone"
is "$(curl -fsS "$SUPABASE_URL/rest/v1/orbit_profiles?id=in.($IA,$IB)&select=id" "${PUB[@]}" | jq length)" 0 "their profiles are gone"
is "$(curl -fsS "$SUPABASE_URL/rest/v1/posts?id=eq.$id&select=id" "${ADMIN[@]}" | jq length)" 0 "and so is the video"
echo "LIVE CHECK PASSED"
