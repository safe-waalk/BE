#!/usr/bin/env bash
# CI 통합 테스트용 작은 데이터 픽스처를 만든다(도심 일부: 서울시청~한성대 일대).
# 원본: 서울 전체를 적재한 로컬 DB(docker-compose.local.yml, load.sh + import-safety-from-supabase.sh 이후)
# 결과: db/test-fixture/central-seoul.dump (pg_dump -Fc, 데이터만). 스키마는 CI가 db/climate/schema.sql로 만든다.
#
# 사용: cd BE && ./db/test-fixture/build-fixture.sh
# 신고(report)는 개인 작성 글이라 넣지 않는다. 테스트가 빈 테이블에 직접 쓴다.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
export PGHOST="${PGHOST:-localhost}" PGPORT="${PGPORT:-5433}" PGUSER="${PGUSER:-safewalk}" PGPASSWORD="${PGPASSWORD:-safewalk}"
SRC_DB="${SRC_DB:-safewalk}"
FIX_DB=safewalk_fixture
OUT=db/test-fixture/central-seoul.dump

# 테스트 좌표(서울시청 37.5665,126.978 / 한성대입구·한성대 37.58~37.59,127.00~127.01)를 넉넉히 덮는 사각형
BBOX="ST_MakeEnvelope(126.955, 37.548, 127.025, 37.600, 4326)"

psql -X -q -v ON_ERROR_STOP=1 -d "$SRC_DB" -c "DROP DATABASE IF EXISTS $FIX_DB" -c "CREATE DATABASE $FIX_DB"
psql -X -q -v ON_ERROR_STOP=1 -d "$FIX_DB" -c 'SET client_min_messages = warning' -f db/climate/schema.sql

copy() {  # copy <table(cols)> <select>
  psql -X -q -v ON_ERROR_STOP=1 -d "$SRC_DB" -c "\\copy ($2) TO STDOUT" \
    | psql -X -q -v ON_ERROR_STOP=1 -d "$FIX_DB" -c "\\copy $1 FROM STDIN"
}

# 간선: bbox에 걸치는 것 전부. 꼭짓점: 그 간선이 참조하는 것 전부(bbox 밖 끝점 포함)
WAY_COLS="gid, osm_id, source, target, highway, underpass, covered, name, length_m, cost, reverse_cost, shade_ratio, in_flood_zone, near_shelter, heat_cost, rain_cost, safety_score, safety_cost, the_geom"
copy "ways($WAY_COLS)" "SELECT $WAY_COLS FROM ways WHERE the_geom && $BBOX ORDER BY gid"
# component는 서울 전체 그래프 기준 값을 그대로 복사한다(운영과 같은 본 연결망 번호를 쓰도록)
VERT_COLS="id, osm_id, lat, lon, elevation_m, the_geom, component"
copy "ways_vertices_pgr($VERT_COLS)" \
  "SELECT $VERT_COLS FROM ways_vertices_pgr v WHERE v.id IN (SELECT source FROM ways WHERE the_geom && $BBOX UNION SELECT target FROM ways WHERE the_geom && $BBOX) ORDER BY id"

copy "flood_trace(id, year, source, geom)" "SELECT id, year, source, geom FROM flood_trace WHERE geom && $BBOX ORDER BY id"
copy "cooling_shelter(id, name, facility_type, address, open_time, close_time, source, geom)" \
  "SELECT id, name, facility_type, address, open_time, close_time, source, geom FROM cooling_shelter WHERE geom && $BBOX ORDER BY id"
copy "crime_zone(gid, grade, geom)" "SELECT gid, grade, geom FROM crime_zone WHERE geom && $BBOX ORDER BY id"
copy "cctv(address, camera_count, geom)" "SELECT address, camera_count, geom FROM cctv WHERE geom && $BBOX ORDER BY id"
copy "security_light(address, geom)" "SELECT address, geom FROM security_light WHERE geom && $BBOX ORDER BY id"
copy "safety_bell(address, geom)" "SELECT address, geom FROM safety_bell WHERE geom && $BBOX ORDER BY id"

# CI의 PostgreSQL 17이 읽을 수 있게 DB 컨테이너 안의 pg_dump로 뜬다(로컬 클라이언트가 더 새 버전이면 형식이 달라진다)
PG_DUMP="${PG_DUMP:-docker exec -i be-db-1 pg_dump -U safewalk}"
$PG_DUMP -Fc --data-only --no-owner --no-privileges -d "$FIX_DB" \
  -t ways -t ways_vertices_pgr -t flood_trace -t cooling_shelter -t crime_zone -t cctv -t security_light -t safety_bell \
  > "$OUT"
psql -X -d "$FIX_DB" -c "SELECT 'ways' t, count(*) FROM ways UNION ALL SELECT 'ways_vertices_pgr', count(*) FROM ways_vertices_pgr
  UNION ALL SELECT 'flood_trace', count(*) FROM flood_trace UNION ALL SELECT 'cooling_shelter', count(*) FROM cooling_shelter
  UNION ALL SELECT 'crime_zone', count(*) FROM crime_zone UNION ALL SELECT 'cctv', count(*) FROM cctv
  UNION ALL SELECT 'security_light', count(*) FROM security_light UNION ALL SELECT 'safety_bell', count(*) FROM safety_bell"
psql -X -q -d "$SRC_DB" -c "DROP DATABASE $FIX_DB"
ls -l "$OUT"
