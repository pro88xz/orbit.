#!/usr/bin/env bash
# Deploys Edge Functions, but never over code we don't have. A live function is only replaced when its source is
# already in this repository's history, so whatever was there can always be put back.
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD; past="$root/history"; [ -d "$past/.git" ] || past="$root"
sb() { npx --yes supabase "$@"; }
plain() { tr -d ' \t\r\n' | sha256sum | cut -c1-16; }

for f in "$@"; do
  code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$SUPABASE_URL/functions/v1/$f" -H "apikey: $SUPABASE_PUBLISHABLE_KEY" -d '{}')
  if [ "$code" != 404 ]; then
    tmp=$(mktemp -d); mkdir -p "$tmp/supabase/functions"
    (cd "$tmp" && sb functions download "$f" --project-ref "$SUPABASE_REF" --use-api >"$tmp/log" 2>&1) || { sed 's/^/  /' "$tmp/log" | tail -5; echo "::error title=Not deployed::Couldn't read the live $f, so it was left alone."; exit 1; }
    live=$(find "$tmp/supabase" -path "*$f*" -name index.ts | head -1)
    [ -n "$live" ] || { echo "::error title=Not deployed::The live $f has no source to compare, so it was left alone."; exit 1; }
    want=$(plain < "$live"); known=no
    for c in $(git -C "$past" log --all --format=%H -- "supabase/functions/$f/index.ts") ; do
      [ "$(git -C "$past" show "$c:supabase/functions/$f/index.ts" 2>/dev/null | plain)" = "$want" ] && { known=${c:0:7}; break; }
    done
    [ "$known" != no ] || { echo "::error title=Not deployed::The live $f is not a version from this repository, so it was left alone."; exit 1; }
    echo "The live $f is the version from $known."
  else
    echo "$f is new."
  fi
  sb functions deploy "$f" --project-ref "$SUPABASE_REF" --no-verify-jwt --yes || { echo "::error title=Edge Function deploy::$f did not deploy"; exit 1; }
done
