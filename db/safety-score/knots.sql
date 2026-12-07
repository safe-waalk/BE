-- 01-features.sql 결과로 점수 기준 분위수(0%, 5%, ..., 100%)를 뽑는다.
-- 데이터를 새로 적재하면 다시 돌려 SafetyScoreCalculator와 02-score.sql의 기준값을 바꾼다.
--   psql "$DB_URL" -At -f db/safety-score/knots.sql
-- COMPOSITE는 02-score.sql의 함수가 먼저 만들어져 있어야 한다(없으면 그 줄만 실패).
\set q 'ARRAY[0,0.05,0.1,0.15,0.2,0.25,0.3,0.35,0.4,0.45,0.5,0.55,0.6,0.65,0.7,0.75,0.8,0.85,0.9,0.95,1]'
SELECT 'CCTV_DENSITY',  percentile_cont(:q) WITHIN GROUP (ORDER BY cctv_per_100m)  FROM way_safety_features WHERE cctv_per_100m > 0;
SELECT 'CCTV_NEAR',     percentile_cont(:q) WITHIN GROUP (ORDER BY cctv_near_m)    FROM way_safety_features;
SELECT 'LIGHT_DENSITY', percentile_cont(:q) WITHIN GROUP (ORDER BY light_per_100m) FROM way_safety_features WHERE light_per_100m > 0 AND light_cnt_1km >= 20;
SELECT 'LIGHT_NEAR',    percentile_cont(:q) WITHIN GROUP (ORDER BY light_near_m)   FROM way_safety_features WHERE light_cnt_1km >= 20;
SELECT 'BELL_NEAR',     percentile_cont(:q) WITHIN GROUP (ORDER BY bell_near_m)    FROM way_safety_features WHERE bell_cnt_1km >= 5;
SELECT 'COMPOSITE',     percentile_cont(:q) WITHIN GROUP (ORDER BY safety_composite(f)) FROM way_safety_features f;
