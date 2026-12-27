#!/usr/bin/env bash
# Tries the real thing on the live project with two throwaway accounts, then deletes them through the app's own route.
set -uE -o pipefail
trap 'echo "::error title=Trust check failed::line $LINENO: ${BASH_COMMAND:0:140}"; exit 1' ERR
ADMIN=(-H "apikey: $SUPABASE_SECRET_KEY" -H "Content-Type: application/json"); PUB=(-H "apikey: $SUPABASE_PUBLISHABLE_KEY")
N="cit$RANDOM$RANDOM"; PW="Ci-$RANDOM-$RANDOM-pw"; A="${N}a"; B="${N}b"
mk() { curl -fsS -X POST "$SUPABASE_URL/auth/v1/admin/users" "${ADMIN[@]}" -d "{\"email\":\"$1@example.com\",\"password\":\"$PW\",\"email_confirm\":true,\"user_metadata\":{\"username\":\"$1\"}}" | jq -er .id; }
login() { curl -fsS -X POST "$SUPABASE_URL/auth/v1/token?grant_type=password" "${PUB[@]}" -H "Content-Type: application/json" -d "{\"email\":\"$1@example.com\",\"password\":\"$PW\"}" | jq -er .access_token; }
IA=$(mk "$A"); IB=$(mk "$B")
cleanup() { for u in "$IA" "$IB"; do curl -s -o /dev/null -X DELETE "$SUPABASE_URL/auth/v1/admin/users/$u" "${ADMIN[@]}" || true; done; }
trap cleanup EXIT
TA=$(login "$A"); TB=$(login "$B")
as() { local t=$1; shift; curl -fsS "${PUB[@]}" -H "Authorization: Bearer $t" -H "Content-Type: application/json" "$@"; }
rpc() { as "$1" -X POST "$SUPABASE_URL/rest/v1/rpc/$2" -d "$3"; }
status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }
is() { if [ "$1" = "$2" ]; then echo "ok  $3"; else echo "::error title=Trust check failed::$3 (got $1, wanted $2)"; exit 1; fi; }

c=$(status -X POST "$SUPABASE_URL/rest/v1/rpc/push_notification" "${PUB[@]}" -H "Content-Type: application/json" -d '{"p_recipient":null,"p_actor":null,"p_kind":"like","p_body":""}')
is "$([ "$c" -ge 400 ] && echo no)" no "a stranger cannot write notifications"
n=$(curl -s -X POST "$SUPABASE_URL/storage/v1/object/list/videos" "${PUB[@]}" -H "Content-Type: application/json" -d '{"prefix":"uploads","limit":5}' | jq 'if type=="array" then length else 0 end')
is "$n" 0 "a stranger cannot list video files"
is "$(status "$SUPABASE_URL/rest/v1/live_streams?select=id&limit=1" "${PUB[@]}")" 200 "Live can still be read"

ffmpeg -v error -y -f lavfi -i testsrc=size=720x1280:rate=24:duration=1 -pix_fmt yuv420p /tmp/v.mp4
path="uploads/$IA/ci.mp4"
curl -fsS -o /dev/null -X POST "$SUPABASE_URL/storage/v1/object/private_videos/$path" "${PUB[@]}" -H "Authorization: Bearer $TA" -H "Content-Type: video/mp4" --data-binary @/tmp/v.mp4
post=$(as "$TA" -X POST "$SUPABASE_URL/functions/v1/publish-video" -d "{\"path\":\"$path\",\"bucket\":\"private_videos\",\"mime\":\"video/mp4\",\"watermark_clear\":true,\"quality_ok\":true,\"width\":720,\"height\":1280,\"duration_ms\":1000,\"visibility\":\"friends\"}")
url=$(jq -er .post.video_url <<<"$post"); id=$(jq -er .post.id <<<"$post")
is "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TA")" 200 "the author can play a friends video"
is "$([ "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TB")" = 200 ] && echo open || echo shut)" shut "a stranger cannot"
is "$([ "$(status "$url")" = 200 ] && echo open || echo shut)" shut "the bare address does not open"
rpc "$TA" set_follow "{\"p_followed\":\"$B\",\"p_on\":true}"; rpc "$TB" set_follow "{\"p_followed\":\"$A\",\"p_on\":true}"
is "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TB" -H "Range: bytes=0-99")" 206 "a friend can play it, in pieces"
rpc "$TB" submit_report "{\"p_kind\":\"video\",\"p_target\":\"$id\",\"p_reason\":\"other\",\"p_details\":\"automatic check\"}"
rpc "$TA" block_user "{\"p_handle\":\"$B\",\"p_on\":true}"
is "$([ "$(status "$url" "${PUB[@]}" -H "Authorization: Bearer $TB")" = 200 ] && echo open || echo shut)" shut "blocking shuts it again"
rpc "$TA" block_user "{\"p_handle\":\"$B\",\"p_on\":false}"
as "$TA" -X PATCH "$SUPABASE_URL/rest/v1/user_privacy_settings?user_id=eq.$IA" -d '{"private_account":true}'
rpc "$TB" set_follow "{\"p_followed\":\"$A\",\"p_on\":true}"
is "$(rpc "$TB" follow_state "{\"p_other\":\"$IA\"}" | jq -r .)" requested "a private account has to say yes"

for _ in 1 2 3 4 5 6 7 8 9 10; do
  r=$(as "$TB" -X POST "$SUPABASE_URL/functions/v1/secure-media" -d '{}'); echo "moved into place: $r"
  [ "$(jq -r .more <<<"$r")" = true ] || break
done
is "$(status -X POST "$SUPABASE_URL/functions/v1/delete-account" "${PUB[@]}" -H "Authorization: Bearer $TA" -H "Content-Type: application/json" -d '{"username":"wrong"}')" 400 "deletion needs the right username"
for p in "$TA $A" "$TB $B"; do set -- $p; is "$(as "$1" -X POST "$SUPABASE_URL/functions/v1/delete-account" -d "{\"username\":\"$2\"}" | jq -r .deleted)" true "$2 deleted their account"; done
is "$(curl -fsS "$SUPABASE_URL/rest/v1/orbit_profiles?id=in.($IA,$IB)&select=id" "${PUB[@]}" | jq length)" 0 "their profiles are gone"
is "$([ "$(status "$SUPABASE_URL/storage/v1/object/private_videos/$path" "${ADMIN[@]}" -H "Authorization: Bearer $SUPABASE_SECRET_KEY")" = 200 ] && echo there || echo gone)" gone "and so is the file"
echo "LIVE CHECK PASSED"
