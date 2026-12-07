-- 안전 레이어(보안등·CCTV·안심벨·범죄주의구역)에서 서비스 지역 밖 행과 좌표가 잘못된 행을 지운다.
-- 원본 공공데이터에 경기도(수원·용인·안산 등) 행이 섞여 있어 용량만 차지하고, API는 서울 밖 좌표를 받지 않는다.
-- 서비스 지역은 BE ServiceArea와 같은 사각형(위도 37.40~37.72, 경도 126.73~127.27)이라 서울 경계 근처
-- 안전 점수 계산(반경 수백 m)에 쓰이는 경계 밖 점은 남는다.
--
-- 실행 전 반드시 백업: pg_dump -Fc -t security_light -t cctv -t safety_bell -t crime_zone "<접속 문자열>" > backup.dump
-- 실행: psql "<접속 문자열>" -v ON_ERROR_STOP=1 -f db/cleanup/trim-safety-layers-to-service-area.sql
-- 몇 번 실행해도 같은 결과다.

\set min_lat 37.40
\set max_lat 37.72
\set min_lng 126.73
\set max_lng 127.27

-- 지우기 전 개수
SELECT t AS table_name,
       count(*) FILTER (WHERE geom IS NULL OR NOT ST_Intersects(geom, ST_MakeEnvelope(:min_lng, :min_lat, :max_lng, :max_lat, 4326))) AS to_delete,
       count(*) AS total
FROM (
    SELECT 'security_light' AS t, geom FROM security_light
    UNION ALL SELECT 'cctv', geom FROM cctv
    UNION ALL SELECT 'safety_bell', geom FROM safety_bell
    UNION ALL SELECT 'crime_zone', geom FROM crime_zone
) s
GROUP BY t ORDER BY t;

BEGIN;
DELETE FROM security_light WHERE geom IS NULL OR NOT ST_Intersects(geom, ST_MakeEnvelope(:min_lng, :min_lat, :max_lng, :max_lat, 4326));
DELETE FROM cctv           WHERE geom IS NULL OR NOT ST_Intersects(geom, ST_MakeEnvelope(:min_lng, :min_lat, :max_lng, :max_lat, 4326));
DELETE FROM safety_bell    WHERE geom IS NULL OR NOT ST_Intersects(geom, ST_MakeEnvelope(:min_lng, :min_lat, :max_lng, :max_lat, 4326));
DELETE FROM crime_zone     WHERE geom IS NULL OR NOT ST_Intersects(geom, ST_MakeEnvelope(:min_lng, :min_lat, :max_lng, :max_lat, 4326));
COMMIT;

-- 지운 행이 남긴 공간을 돌려준다. 실행 중 테이블이 잠긴다
VACUUM (FULL, ANALYZE) security_light;
VACUUM (FULL, ANALYZE) cctv;
VACUUM (FULL, ANALYZE) safety_bell;
VACUUM (FULL, ANALYZE) crime_zone;

SELECT relname, pg_size_pretty(pg_total_relation_size(oid)) AS size
FROM pg_class
WHERE relname IN ('security_light', 'cctv', 'safety_bell', 'crime_zone')
ORDER BY relname;
