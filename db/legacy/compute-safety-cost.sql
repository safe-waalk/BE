-- 안전 점수·비용 배치 계산(Supabase 등 기후 파이프라인 없이 안전 점수만 다시 매길 때).
--   psql "$SUPABASE_DB_URL" -f BE/db/compute-safety-cost.sql
-- 실제 식은 db/safety-score/에 있고 db/climate/compute_costs.sql도 같은 파일을 쓴다.
-- 직접 연결(5432) 필요: 트랜잭션 풀러(PgBouncer)로는 긴 배치가 끊길 수 있다. 로컬 기준 약 9분.
\ir safety-score/01-features.sql
\ir safety-score/02-score.sql
