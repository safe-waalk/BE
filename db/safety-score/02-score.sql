-- 간선 안전 점수(safety_score)와 안전 경로 비용(safety_cost) 계산.
-- 01-features.sql을 먼저 돌려 way_safety_features를 만든다. 이 단계는 1분 안에 끝난다.
--   psql "$DB_URL" -f db/safety-score/02-score.sql
-- 식과 기준값은 SafetyScoreCalculator(Java)와 같다. 기준값을 바꾸면 양쪽을 함께 바꾼다
-- (SafetyScoreSqlConsistencyTest가 확인한다).
SET statement_timeout = 0;

-- knots[i]는 (i-1)/(n-1) 분위수. 같은 값이 여러 칸이면 가장 높은 분위수로 본다.
CREATE OR REPLACE FUNCTION safety_curve(v float8, knots float8[]) RETURNS float8
LANGUAGE plpgsql IMMUTABLE STRICT AS $$
DECLARE
    n int := array_length(knots, 1);
    i int := 1;
    span float8;
BEGIN
    IF v < knots[1] THEN RETURN 0.0; END IF;
    IF v >= knots[n] THEN RETURN 1.0; END IF;
    -- knots[i] <= v < knots[i+1] 인 칸을 찾는다(v < knots[n]이라 i는 n-1을 넘지 않는다)
    WHILE knots[i + 1] <= v LOOP
        i := i + 1;
    END LOOP;
    span := knots[i + 1] - knots[i];
    RETURN ((i - 1) + CASE WHEN span = 0 THEN 0 ELSE (v - knots[i]) / span END) / (n - 1);
END $$;

-- 항목별 가중 합(0~1 백분위 × 가중치)과 가중치 합. 보안등·안심벨 자료가 없는 지역은 그 항목을 뺀다.
CREATE OR REPLACE FUNCTION safety_weighted(f way_safety_features, OUT cctv float8, OUT light float8, OUT bell float8, OUT weight_sum float8)
LANGUAGE sql IMMUTABLE AS $$
SELECT
    0.30 * CASE WHEN f.cctv_per_100m <= 0 THEN 0 ELSE safety_curve(f.cctv_per_100m, ARRAY[0.0240, 0.9777, 1.4366, 1.8223, 2.0000, 2.0000, 2.0000, 2.0000, 2.0000, 2.0353, 2.9277, 3.8036, 4.0000, 4.0000, 4.0000, 5.7371, 6.0000, 7.7815, 8.5537, 12.0919, 134.0000]::float8[]) END
  + 0.25 * (1 - safety_curve(f.cctv_near_m, ARRAY[0.0000, 1.9742, 3.7540, 5.7593, 8.2128, 11.4977, 15.6779, 20.5381, 25.6133, 30.8458, 36.4022, 42.5385, 49.6230, 57.7530, 67.6765, 80.7963, 98.9853, 126.3325, 182.1726, 300.0000, 300.0000]::float8[])),
    CASE WHEN f.light_cnt_1km >= 20 THEN
        0.15 * CASE WHEN f.light_per_100m <= 0 THEN 0 ELSE safety_curve(f.light_per_100m, ARRAY[0.0366, 1.4155, 2.0000, 2.0000, 2.9576, 4.0000, 4.1242, 6.0000, 6.0000, 8.0000, 8.0000, 9.9368, 10.0000, 11.8359, 12.0000, 14.0000, 14.4758, 16.0000, 18.0000, 22.0000, 230.0000]::float8[]) END
      + 0.15 * (1 - safety_curve(f.light_near_m, ARRAY[0.0006, 3.2717, 5.6002, 7.2439, 8.7444, 10.4648, 12.9094, 16.8341, 22.5217, 29.6617, 38.7007, 51.1468, 69.4653, 93.9192, 129.0442, 174.2393, 233.9629, 300.0000, 300.0000, 300.0000, 300.0000]::float8[]))
    ELSE 0 END,
    CASE WHEN f.bell_cnt_1km >= 5 THEN 0.15 * (1 - safety_curve(f.bell_near_m, ARRAY[0.0000, 3.2433, 6.2482, 10.2086, 16.0839, 23.1104, 29.8443, 36.7460, 44.1288, 52.1411, 60.9165, 71.2883, 84.3177, 100.5531, 121.8487, 150.2776, 189.7509, 241.2070, 300.0000, 300.0000, 300.0000]::float8[])) ELSE 0 END,
    0.55 + CASE WHEN f.light_cnt_1km >= 20 THEN 0.30 ELSE 0 END + CASE WHEN f.bell_cnt_1km >= 5 THEN 0.15 ELSE 0 END
$$;

CREATE OR REPLACE FUNCTION safety_composite(f way_safety_features) RETURNS float8
LANGUAGE sql IMMUTABLE AS $$
SELECT (w.cctv + w.light + w.bell) / w.weight_sum FROM safety_weighted(f) w
$$;

-- 40 + 60 × (서울 간선 중 백분위), 범죄주의구역 등급당 4% 감점
CREATE OR REPLACE FUNCTION safety_score(f way_safety_features) RETURNS smallint
LANGUAGE sql IMMUTABLE AS $$
SELECT GREATEST(0, LEAST(100, ROUND(
    (40.0 + 60.0 * safety_curve(safety_composite(f), ARRAY[0.0000, 0.0439, 0.0824, 0.1110, 0.1373, 0.1645, 0.1962, 0.2368, 0.3002, 0.3566, 0.4024, 0.4447, 0.4842, 0.5231, 0.5622, 0.6032, 0.6467, 0.6944, 0.7464, 0.8092, 0.9788]::float8[]))
    * (1 - 0.04 * LEAST(10, GREATEST(0, f.crime_grade)))
)))::smallint
$$;

ALTER TABLE ways ADD COLUMN IF NOT EXISTS safety_score SMALLINT;
ALTER TABLE ways ADD COLUMN IF NOT EXISTS safety_cost  DOUBLE PRECISION;

-- 안전 경로 비용: 점수 100이면 거리 그대로, 0이면 3배. (기존과 같은 식, 점수 폭이 넓어져 차이가 실제로 난다)
UPDATE ways w
SET safety_score = s.score,
    safety_cost  = w.cost * (1.0 + (100 - s.score) / 100.0 * 2.0)
FROM (SELECT gid, safety_score(f) AS score FROM way_safety_features f) s
WHERE w.gid = s.gid;

SELECT percentile_disc(ARRAY[0.05, 0.1, 0.25, 0.5, 0.75, 0.9, 0.95]) WITHIN GROUP (ORDER BY safety_score) AS score_quantiles,
       COUNT(*) FILTER (WHERE safety_score IS NULL) AS still_null
FROM ways;
