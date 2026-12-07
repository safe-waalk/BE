-- ways.underpass 재분류(그래프 재적재 없이).
-- 차도는 tunnel 태그가 있을 때만 지하차도(ROAD). tunnel 없이 layer<0만 있는 차도(고가·다리 밑 지상 도로)와
-- tunnel=building_passage(건물 통로)는 NONE으로 바꾼다. 분류 규칙은 db/climate/build_graph.py의 classify_underpass.
--
-- 입력: db/climate/reclassify_underpass.py가 seoul-walk.osm에서 만든 CSV(osm_id,underpass)
-- 실행: psql -v ON_ERROR_STOP=1 -v csv=<CSV 경로> -f db/migrations/2026-12-07-reclassify-underpass.sql
--       (db/climate/reclassify-underpass.sh가 두 단계를 묶어 실행한다)
-- 바뀐 간선만 underpass와 heat_cost·rain_cost를 다시 계산한다(식은 db/climate/compute_costs.sql과 같다).
-- shade_ratio는 PEDESTRIAN 또는 covered면 1.0이라, 지붕(covered) 없는 간선이 PEDESTRIAN으로 바뀌거나 빠지면
-- 그늘 비율을 다시 계산해야 하므로 중단한다(건물 통로는 covered라 그대로 1.0).
-- 몇 번 실행해도 같은 결과다.
SET client_min_messages = warning;
BEGIN;

CREATE TEMP TABLE reclass (osm_id BIGINT, underpass TEXT) ON COMMIT DROP;
-- \copy는 psql 변수를 직접 펼치지 않아서 명령 문자열을 만들어 실행한다
\set copy_cmd '\\copy reclass FROM ' :'csv' ' WITH (FORMAT csv)'
:copy_cmd
CREATE INDEX ON reclass (osm_id);
ANALYZE reclass;

CREATE TEMP TABLE changed ON COMMIT DROP AS
SELECT w.gid, w.underpass AS old_underpass, r.underpass AS new_underpass
FROM ways w JOIN reclass r ON r.osm_id = w.osm_id
WHERE w.underpass IS DISTINCT FROM r.underpass;

DO $$
DECLARE n BIGINT;
BEGIN
    SELECT count(*) INTO n FROM changed c JOIN ways w USING (gid)
    WHERE (c.old_underpass = 'PEDESTRIAN' OR c.new_underpass = 'PEDESTRIAN') AND NOT w.covered;
    IF n > 0 THEN
        RAISE EXCEPTION '지붕 없는 보행자 지하보도 분류가 바뀌는 간선 %개: shade_ratio 재계산이 필요해 load.sh 전체를 다시 돌려야 한다', n;
    END IF;
END $$;

SELECT old_underpass, new_underpass, count(*) AS edges, round(sum(w.length_m)) AS meters
FROM changed c JOIN ways w USING (gid)
GROUP BY 1, 2 ORDER BY 1, 2;

UPDATE ways w
SET underpass = c.new_underpass,
    heat_cost = w.length_m * (1 + 1.5 * (1 - w.shade_ratio))
                           * CASE WHEN w.near_shelter THEN 0.85 ELSE 1.0 END
                           * CASE WHEN c.new_underpass = 'ROAD' THEN 30 ELSE 1 END,
    rain_cost = w.length_m * CASE WHEN w.in_flood_zone THEN 8 ELSE 1 END
                           * CASE WHEN c.new_underpass <> 'NONE' THEN 30 ELSE 1 END
FROM changed c
WHERE w.gid = c.gid;

SELECT underpass, count(*) AS edges, round(sum(length_m)) AS meters FROM ways GROUP BY 1 ORDER BY 1;
COMMIT;
ANALYZE ways;
