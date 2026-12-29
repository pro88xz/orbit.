#!/usr/bin/env bash
# Tries Live for real: the streaming server, the database API, the Edge Functions and real clients, all on this machine.
# With a script name it runs that instead: device.mjs, host.mjs, stage.mjs and watch.mjs are behind LiveOnDeviceTest, ages.mjs, delete.mjs and code.mjs are behind the device tests with those names.
# Needs psql, node and PG* variables for a throwaway server. Downloads the rest once into $LIVE_STACK.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; root="$(cd "$here/../../.." && pwd)"
bin="${LIVE_STACK:-$HOME/.cache/orbit-live-stack}"; mkdir -p "$bin"
get() { [ -x "$bin/$1" ] || curl -fsSL "$2" | tar x"$3" -C "$bin" "$1"; }
get livekit-server https://github.com/livekit/livekit/releases/download/v1.9.0/livekit_1.9.0_linux_amd64.tar.gz z
get postgrest https://github.com/PostgREST/postgrest/releases/download/v12.2.3/postgrest-v12.2.3-linux-static-x64.tar.xz J
cp "$here"/*.mjs "$here/package.json" "$bin/"; (cd "$bin" && [ -d node_modules/pg ] || npm install --silent --no-audit --no-fund)

db="orbit_live_$$"; log="$bin/logs"; rm -rf "$log"; mkdir -p "$log"; pids=()
export JWT_SECRET=orbit-test-secret-that-is-long-enough-000 LIVEKIT_API_KEY=orbitkey LIVEKIT_API_SECRET=orbit-streaming-secret-long-enough-000
host="${LIVE_HOST:-127.0.0.1}"; gate=http://$host:8900; listen=127.0.0.1; [ "$host" = "$listen" ] || listen="$listen, $host"; declare -A port=([live-push]=8911 [live-hook]=8912 [live-token]=8913)
cleanup() { code=$?; kill "${pids[@]}" 2>/dev/null || true; wait 2>/dev/null || true; dropdb --if-exists --force "$db"; [ $code = 0 ] || tail -n 12 "$log"/*.log | grep -v Download; }
trap cleanup EXIT
start() { local name=$1; shift; "$@" >"$log/$name.log" 2>&1 & pids+=($!); }
up() { for _ in $(seq 150); do curl -s -o /dev/null "$1" && return; sleep 0.2; done; echo "$1 did not start"; exit 1; }

createdb "$db"
sql() { PGOPTIONS='--client-min-messages=warning' psql -d "$db" -Xq -v ON_ERROR_STOP=1 "$@" >/dev/null; }
sql -f "$here/../stub.sql"; sql -f "$here/net.sql"; sql -1 -f "$root/supabase/schema.sql"
sql -c "update public.server_settings set value = '$gate/functions/v1/live-push' where name = 'live_push_url'; alter role service_role login;"
url="postgres://${PGUSER:-postgres}:${PGPASSWORD:-}@${PGHOST:-localhost}:${PGPORT:-5432}/$db"

# An emulator reaches this machine as 10.0.2.2, and what it sends arrives on 127.0.0.1. Without this it never gets a picture or a sound.
loop=false; [ "$host" = 127.0.0.1 ] || loop=true
cat >"$log/livekit.yaml" <<Y
port: 7880
bind_addresses: [$listen]
rtc: { tcp_port: 7881, port_range_start: 52000, port_range_end: 52200, use_external_ip: false, node_ip: $host, enable_loopback_candidate: $loop }
keys: { $LIVEKIT_API_KEY: $LIVEKIT_API_SECRET }
webhook: { api_key: $LIVEKIT_API_KEY, urls: ["$gate/functions/v1/live-hook"] }
logging: { level: warn }
Y
start livekit "$bin/livekit-server" --config "$log/livekit.yaml"
start rest env PGRST_DB_URI="$url" PGRST_DB_SCHEMAS=public PGRST_DB_ANON_ROLE=anon PGRST_JWT_SECRET="$JWT_SECRET" PGRST_SERVER_PORT=8901 "$bin/postgrest"
start gateway env PORT=8900 REST=http://127.0.0.1:8901 DB="$url" FUNCTIONS='{"live-push":"http://127.0.0.1:8911","live-hook":"http://127.0.0.1:8912","live-token":"http://127.0.0.1:8913"}' node "$bin/gateway.mjs"
service=$(cd "$bin" && node keys.mjs service)
for f in "${!port[@]}"; do
  start "$f" env SUPABASE_URL=$gate SUPABASE_ANON_KEY=anon SUPABASE_SERVICE_ROLE_KEY="$service" LIVEKIT_URL=ws://$host:7880 DENO_SERVE_ADDRESS="tcp:127.0.0.1:${port[$f]}" \
    "$bin/node_modules/.bin/deno" run --no-lock --allow-net --allow-env "$root/supabase/functions/$f/index.ts"
done
up http://$host:7880; up http://127.0.0.1:8901; up $gate/stats; for f in "${!port[@]}"; do up "http://127.0.0.1:${port[$f]}"; done
cd "$bin" && GATE=$gate DB="$url" PUSH_PID_FILE="$log/push.pid" node "${1:-live.test.mjs}" | { grep --line-buffered -v '"name":"lk-rtc"' || true; }
