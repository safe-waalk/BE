-- 일회성 마이그레이션: 이미 적재된 DB(운영 Supabase 포함)에 ways_vertices_pgr.component를 추가하고 채운다.
-- 실행: psql "<접속 정보>" -v ON_ERROR_STOP=1 -f db/migrations/2026-12-07-ways-vertices-component.sql
--
-- 몇 번 실행해도 같은 상태가 된다(컬럼·인덱스는 없을 때만 만들고, 값은 매번 다시 계산한다).
-- 새로 적재하는 DB는 db/climate/schema.sql + load.sh(components.sql)가 같은 일을 하므로 이 파일이 필요 없다.
-- 서울 전체 그래프 기준 pgr_connectedComponents와 UPDATE에 수십 초~몇 분 걸린다.
SET statement_timeout = 0;
SET client_min_messages = warning;

BEGIN;

ALTER TABLE ways_vertices_pgr ADD COLUMN IF NOT EXISTS component BIGINT;

UPDATE ways_vertices_pgr SET component = NULL WHERE component IS NOT NULL;

UPDATE ways_vertices_pgr v
SET component = c.component
FROM pgr_connectedComponents('SELECT gid AS id, source, target, cost, reverse_cost FROM ways') c
WHERE c.node = v.id;

CREATE INDEX IF NOT EXISTS idx_ways_vertices_pgr_component ON ways_vertices_pgr (component);

COMMIT;

ANALYZE ways_vertices_pgr;

-- 확인: 요소별 꼭짓점 수 상위 5개와 NULL 개수
SELECT component, count(*) AS vertices
FROM ways_vertices_pgr
WHERE component IS NOT NULL
GROUP BY component
ORDER BY count(*) DESC
LIMIT 5;
SELECT count(*) AS null_component FROM ways_vertices_pgr WHERE component IS NULL;
