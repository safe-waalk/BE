-- 범죄주의구간(crime_zone)을 생활안전지도 등급으로 갈아 끼운다. 한 트랜잭션이라 실패하면 그대로 남는다.
-- 행 하나 = 등급(1~10)이 있는 보행 간선의 중점. gid는 그 간선 gid(참고용).
-- 실행 전 백업: pg_dump -Fc -t crime_zone "$DB_URL" > crime_zone_backup.dump
--   psql "$DB_URL" -v ON_ERROR_STOP=1 -f db/crime-zone/load.sql < crime_zone.csv
-- 그다음 안전 점수를 다시 계산한다: psql "$DB_URL" -f db/compute-safety-cost.sql
BEGIN;
CREATE TEMP TABLE _zone (gid BIGINT, grade INT, lng DOUBLE PRECISION, lat DOUBLE PRECISION);
\copy _zone FROM pstdin WITH (FORMAT csv, HEADER true)
SELECT COUNT(*) AS old_rows FROM crime_zone;
DELETE FROM crime_zone;
INSERT INTO crime_zone (gid, grade, geom)
SELECT gid, grade, ST_SetSRID(ST_MakePoint(lng, lat), 4326) FROM _zone WHERE grade BETWEEN 1 AND 10;
SELECT grade, COUNT(*) FROM crime_zone GROUP BY grade ORDER BY grade;
COMMIT;
ANALYZE crime_zone;
