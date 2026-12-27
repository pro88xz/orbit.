#!/usr/bin/env bash
# Runs the schema and its tests in an empty Postgres. Needs psql and PG* variables for a throwaway server.
#   run.sh                fresh database
#   run.sh old.sql        starts from an older schema with data in it, then upgrades, like the live project does
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
db="orbit_test_$$"
createdb "$db"; trap 'dropdb --if-exists "$db"' EXIT
q() { PGOPTIONS='--client-min-messages=warning' psql -d "$db" -X -q -v ON_ERROR_STOP=1 -v VERBOSITY=terse "$@" >/dev/null; }
q -f "$here/stub.sql"
if [ $# -gt 0 ]; then
  q -1 -f "$1"
  q -f "$here/before-upgrade.sql"
  q -1 -f "$here/../schema.sql"
  q -f "$here/after-upgrade.sql"
  echo "UPGRADE KEPT EVERYTHING"
  exit 0
fi
# Twice, because every change is applied to the live project by running the whole file again.
q -1 -f "$here/../schema.sql"
q -1 -f "$here/../schema.sql"
psql -d "$db" -X -q -A -t -v ON_ERROR_STOP=1 -v VERBOSITY=terse -f "$here/trust.test.sql" 2>&1 | sed -n 's/^psql:[^ ]* NOTICE:  //p; /^—/p; /ERROR/p; /PASSED/p' | tee /tmp/orbit-trust.log
grep -q 'ALL TRUST TESTS PASSED' /tmp/orbit-trust.log
