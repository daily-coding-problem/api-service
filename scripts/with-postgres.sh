#!/usr/bin/env bash
# Starts a throwaway PostgreSQL that listens on 127.0.0.1 only, runs a command against it,
# then stops and deletes it. No stored secret and no outside database.
# usage: with-postgres.sh [-f file.sql] <command> [args...]
set -euo pipefail
sql=; if [ "$1" = -f ]; then sql=$2; shift 2; fi
dir=$(mktemp -d)
cleanup() { pg_ctl -D "$dir/data" -m immediate -w stop >/dev/null 2>&1 || true; rm -rf "$dir"; }
trap cleanup EXIT
unset PGSERVICE PGSERVICEFILE PGHOSTADDR
export PGHOST=127.0.0.1 PGPORT=$((20000 + RANDOM % 20000)) PGUSER=check PGPASSWORD=check PGDATABASE=testdb
initdb -D "$dir/data" -U "$PGUSER" --auth=trust --locale=C -E UTF8 >/dev/null
pg_ctl -D "$dir/data" -w -l "$dir/log" \
  -o "-p $PGPORT -c listen_addresses=127.0.0.1 -c unix_socket_directories=''" start >/dev/null \
  || { cat "$dir/log" >&2; exit 1; }
createdb "$PGDATABASE"
[ -z "$sql" ] || psql -q -v ON_ERROR_STOP=1 -f "$sql"
export DB_HOST=$PGHOST DB_PORT=$PGPORT DB_NAME=$PGDATABASE DB_USERNAME=$PGUSER DB_PASSWORD=$PGPASSWORD
export DB_LOG=$dir/log # the server's own log
"$@"
