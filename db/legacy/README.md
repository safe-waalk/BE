# db/legacy

예전 적재 스크립트(osm2pgrouting 보행망, IF NOT EXISTS 없는 초기 스키마)다. 지금은 쓰지 않는다. 안전 점수 단독 배치는 이 폴더가 아니라 현행 `db/compute-safety-cost.sql`을 쓴다.
현행 파이프라인은 [db/climate](../climate/README.md)(`schema.sql` → `load.sh`)이고, 기존 DB 변경은 [db/migrations](../migrations)에 둔다.
기록용으로만 남겨 두며, 운영 DB에 다시 실행하지 않는다.
