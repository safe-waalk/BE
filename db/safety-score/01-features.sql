-- 간선별 안전 시설 원자료(feature) 계산.
-- 점수(02-score.sql)와 분리해 두면 가중치를 바꿀 때 무거운 공간 조인을 다시 돌리지 않아도 된다.
--   psql "$DB_URL" -f db/safety-score/01-features.sql
-- 거리 계산은 미터 단위 평면 좌표(EPSG:5179, 한국 중부원점 UTM-K)로 한다.
-- geography 거리보다 훨씬 빠르고, 서울 범위에서는 오차가 1% 미만이다.
SET statement_timeout = 0;

-- 시설 좌표를 5179로 투영한 사본 + GiST 인덱스
DROP TABLE IF EXISTS _sf_cctv, _sf_light, _sf_bell, _sf_crime;
CREATE TEMP TABLE _sf_cctv  AS SELECT ST_Transform(geom, 5179) AS g FROM cctv           WHERE geom IS NOT NULL;
CREATE TEMP TABLE _sf_light AS SELECT ST_Transform(geom, 5179) AS g FROM security_light WHERE geom IS NOT NULL;
CREATE TEMP TABLE _sf_bell  AS SELECT ST_Transform(geom, 5179) AS g FROM safety_bell    WHERE geom IS NOT NULL;
CREATE TEMP TABLE _sf_crime AS SELECT ST_Transform(geom, 5179) AS g, grade FROM crime_zone WHERE geom IS NOT NULL;
CREATE INDEX ON _sf_cctv  USING GIST (g);
CREATE INDEX ON _sf_light USING GIST (g);
CREATE INDEX ON _sf_bell  USING GIST (g);
CREATE INDEX ON _sf_crime USING GIST (g);
ANALYZE _sf_cctv; ANALYZE _sf_light; ANALYZE _sf_bell; ANALYZE _sf_crime;

-- 02-score.sql의 함수가 이 테이블 행 타입에 의존하므로 같이 지운다(02-score.sql이 다시 만든다). 두 번째 실행부터 필요
DROP TABLE IF EXISTS way_safety_features CASCADE;
CREATE TABLE way_safety_features (
    gid            BIGINT PRIMARY KEY,
    length_m       DOUBLE PRECISION NOT NULL,
    cctv_per_100m  DOUBLE PRECISION NOT NULL, -- 간선 50m 안 CCTV 수 / 100m당
    cctv_near_m    DOUBLE PRECISION NOT NULL, -- 가장 가까운 CCTV 거리(300m 상한)
    light_per_100m DOUBLE PRECISION NOT NULL, -- 간선 30m 안 보안등 수 / 100m당
    light_near_m   DOUBLE PRECISION NOT NULL, -- 가장 가까운 보안등 거리(300m 상한)
    bell_near_m    DOUBLE PRECISION NOT NULL, -- 가장 가까운 안심벨 거리(300m 상한)
    crime_grade    DOUBLE PRECISION NOT NULL, -- 간선 10m 안 범죄주의구간 최고 등급(0~10), 없으면 0. crime_zone은 등급 있는 간선의 중점이라 사실상 그 간선의 등급
    light_cnt_1km  INTEGER NOT NULL,          -- 간선 중점 1km 안 보안등 수(데이터 수록 여부 판단용)
    bell_cnt_1km   INTEGER NOT NULL           -- 간선 중점 1km 안 안심벨 수(데이터 수록 여부 판단용)
);

INSERT INTO way_safety_features
SELECT w.gid,
       len,
       (SELECT COUNT(*) FROM _sf_cctv  c WHERE ST_DWithin(c.g, l, 50)) * 100.0 / GREATEST(len, 50.0),
       COALESCE((SELECT ST_Distance(c.g, l) FROM _sf_cctv  c WHERE ST_DWithin(c.g, l, 300) ORDER BY c.g <-> l LIMIT 1), 300.0),
       (SELECT COUNT(*) FROM _sf_light s WHERE ST_DWithin(s.g, l, 30)) * 100.0 / GREATEST(len, 50.0),
       COALESCE((SELECT ST_Distance(s.g, l) FROM _sf_light s WHERE ST_DWithin(s.g, l, 300) ORDER BY s.g <-> l LIMIT 1), 300.0),
       COALESCE((SELECT ST_Distance(b.g, l) FROM _sf_bell  b WHERE ST_DWithin(b.g, l, 300) ORDER BY b.g <-> l LIMIT 1), 300.0),
       COALESCE((SELECT MAX(z.grade) FROM _sf_crime z WHERE ST_DWithin(z.g, l, 10)), 0),
       (SELECT COUNT(*) FROM _sf_light s WHERE ST_DWithin(s.g, m, 1000)),
       (SELECT COUNT(*) FROM _sf_bell  b WHERE ST_DWithin(b.g, m, 1000))
FROM ways w,
     LATERAL (SELECT ST_Transform(w.the_geom, 5179) AS l) p,
     LATERAL (SELECT ST_LineInterpolatePoint(l, 0.5) AS m) mp,
     LATERAL (SELECT ST_Length(l) AS len) q
WHERE w.the_geom IS NOT NULL;

ANALYZE way_safety_features;
SELECT COUNT(*) AS feature_rows FROM way_safety_features;
