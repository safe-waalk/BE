#!/usr/bin/env bash
# ways.underpass를 OSM 원본 태그로 다시 분류한다(그래프 재적재 없이). 바뀐 간선만 heat_cost·rain_cost를 다시 계산한다.
# 사용: cd BE && ./db/climate/reclassify-underpass.sh
#   입력 OSM: OSM_DATA/seoul-walk.osm (기본 osm-data)
#   대상 DB: PGHOST/PGPORT/PGUSER/PGDATABASE/PGPASSWORD (기본은 로컬 DB). 운영 DB에 돌리기 전 ways를 pg_dump로 백업한다
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
export PGHOST="${PGHOST:-localhost}" PGPORT="${PGPORT:-5433}" PGUSER="${PGUSER:-safewalk}"
export PGDATABASE="${PGDATABASE:-safewalk}" PGPASSWORD="${PGPASSWORD:-safewalk}"
OSM_DATA="${OSM_DATA:-osm-data}"
WORK="${WORK:-osm-data/work/climate}"
mkdir -p "$WORK"

python3 db/climate/reclassify_underpass.py "$OSM_DATA/seoul-walk.osm" "$WORK/underpass.csv"
psql -X -v ON_ERROR_STOP=1 -v csv="$WORK/underpass.csv" -f db/migrations/2026-12-07-reclassify-underpass.sql
