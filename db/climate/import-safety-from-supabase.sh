#!/usr/bin/env bash
# Supabase에 이미 적재된 안전 레이어(범죄주의구역·CCTV·보안등·안심벨)를 로컬 DB로 복사한다.
# load.sh의 SAFE 비용 계산(compute_costs.sql)이 이 테이블들을 읽는다.
#
# 사용: cd BE && ./db/climate/import-safety-from-supabase.sh
#   원본: .env의 SUPABASE_DB_HOST/PORT/NAME/USER/PASSWORD (SSL 필수)
#   대상: PGHOST/PGPORT/PGUSER/PGDATABASE/PGPASSWORD (기본은 docker-compose.local.yml의 로컬 DB)
# 대상 테이블은 비우고 다시 채운다(한 트랜잭션). 원본은 읽기만 한다. 몇 번 돌려도 같은 결과다.
# 사용자 신고(report)는 개인 작성 글이라 복사하지 않는다.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
[ -f .env ] || { echo ".env가 없다 (Supabase 접속 정보)" >&2; exit 1; }
set -a; source .env; set +a
: "${SUPABASE_DB_HOST:?}" "${SUPABASE_DB_PORT:?}" "${SUPABASE_DB_NAME:?}" "${SUPABASE_DB_USER:?}" "${SUPABASE_DB_PASSWORD:?}"

export PGHOST="${PGHOST:-localhost}" PGPORT="${PGPORT:-5433}" PGUSER="${PGUSER:-safewalk}"
export PGDATABASE="${PGDATABASE:-safewalk}" PGPASSWORD="${PGPASSWORD:-safewalk}"
WORK="${WORK:-osm-data/work/safety}"
mkdir -p "$WORK"

remote() {  # 비밀번호가 명령행·로그에 남지 않게 환경변수로만 넘긴다
  PGHOST="$SUPABASE_DB_HOST" PGPORT="$SUPABASE_DB_PORT" PGDATABASE="$SUPABASE_DB_NAME" \
  PGUSER="$SUPABASE_DB_USER" PGPASSWORD="$SUPABASE_DB_PASSWORD" PGSSLMODE=require \
    psql -X -q -v ON_ERROR_STOP=1 "$@"
}

psql -X -q -v ON_ERROR_STOP=1 -c 'SET client_min_messages = warning' -f db/climate/schema.sql

declare -A COLS=(
  [crime_zone]="gid, grade"
  [cctv]="address, camera_count"
  [security_light]="address"
  [safety_bell]="address"
)
for t in crime_zone cctv security_light safety_bell; do
  remote -c "\\copy (SELECT ${COLS[$t]}, ST_AsEWKT(geom) FROM $t WHERE geom IS NOT NULL ORDER BY id) TO STDOUT WITH (FORMAT csv)" \
    > "$WORK/$t.csv"
  printf '  %-15s %8s행\n' "$t" "$(wc -l < "$WORK/$t.csv" | tr -d ' ')"
done

psql -X -q -v ON_ERROR_STOP=1 --single-transaction <<SQL
TRUNCATE crime_zone, cctv, security_light, safety_bell RESTART IDENTITY;
\\copy crime_zone(gid, grade, geom) FROM '$WORK/crime_zone.csv' WITH (FORMAT csv)
\\copy cctv(address, camera_count, geom) FROM '$WORK/cctv.csv' WITH (FORMAT csv)
\\copy security_light(address, geom) FROM '$WORK/security_light.csv' WITH (FORMAT csv)
\\copy safety_bell(address, geom) FROM '$WORK/safety_bell.csv' WITH (FORMAT csv)
ANALYZE crime_zone; ANALYZE cctv; ANALYZE security_light; ANALYZE safety_bell;
SQL
psql -X -c "SELECT 'crime_zone' t, count(*) FROM crime_zone UNION ALL SELECT 'cctv', count(*) FROM cctv
            UNION ALL SELECT 'security_light', count(*) FROM security_light UNION ALL SELECT 'safety_bell', count(*) FROM safety_bell"
