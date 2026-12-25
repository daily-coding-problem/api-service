#!/usr/bin/env bash
# Rebuilds brand/banner.png and brand/banner.gif from the running API. Run inside the Flox environment.
set -euo pipefail
cd "$(dirname "$0")/../.."
mvn -B -ntp -q -DskipTests clean package
bash scripts/with-postgres.sh -f src/main/resources/schema.sql bash brand/source/capture.sh
