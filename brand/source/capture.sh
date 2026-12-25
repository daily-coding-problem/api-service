#!/usr/bin/env bash
# Called by build.sh with the throwaway database running: seeds it, starts the API, saves its answers and draws them.
set -euo pipefail
psql -q -v ON_ERROR_STOP=1 -f brand/source/seed.sql
work=$(mktemp -d)
pid=
cleanup() { [ -z "$pid" ] || { kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; }; rm -rf "$work"; }
trap cleanup EXIT
port=$((40000 + RANDOM % 20000))
# A taken port would let another program answer, so its answers would be drawn as this API's
if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null; then echo "port $port is in use, run again" >&2; exit 1; fi

# A profile from the caller's shell could open every route (the test profile does), which visitors never see.
# MAIL_SERVICE_URL has no default and no request here sends mail.
env -u SPRING_PROFILES_ACTIVE -u DCP_SERVICE_TOKEN MAIL_SERVICE_URL=http://127.0.0.1:9 \
  java -jar target/APIService.jar --server.address=127.0.0.1 --server.port="$port" >"$work/api.log" 2>&1 &
pid=$!

get() { # name path
  local status
  status=$(curl -s --retry 60 --retry-delay 1 --retry-connrefused -o "$work/$1.json" -w '%{http_code}' "http://127.0.0.1:$port/api/v1/$2") || true
  echo "GET /api/v1/$2 -> $status"
  [ "$status" = 200 ] || { tail -40 "$work/api.log" >&2; exit 1; }
}
get one problems/two-sum
kill -0 "$pid"
lsof -nP -a -p "$pid" -iTCP -sTCP:LISTEN
get all problems
get random problems/random
get plans study-plans
get plan study-plans/top-interview-150

node brand/source/draw.js "$work"
