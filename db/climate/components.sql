-- 보행 그래프의 연결 요소를 ways_vertices_pgr.component에 채운다.
-- 실행: psql -d safewalk -f db/climate/components.sql   (load.sh가 비용 계산 뒤에 실행한다)
--
-- component 값은 pgr_connectedComponents가 매긴 요소 번호(그 요소에서 가장 작은 꼭짓점 id)다.
-- 경로 탐색은 출발·도착을 꼭짓점이 가장 많은 요소(본 연결망)로만 스냅해 "길이 이어지지 않음"을 줄인다.
-- 간선에 연결되지 않은 꼭짓점은 NULL로 남는다. 몇 번 실행해도 같은 결과가 된다.
SET client_min_messages = warning;

UPDATE ways_vertices_pgr SET component = NULL WHERE component IS NOT NULL;

UPDATE ways_vertices_pgr v
SET component = c.component
FROM pgr_connectedComponents('SELECT gid AS id, source, target, cost, reverse_cost FROM ways') c
WHERE c.node = v.id;

ANALYZE ways_vertices_pgr;
