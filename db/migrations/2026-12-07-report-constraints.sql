-- 일회성 마이그레이션: 이미 만들어진 DB(운영 Supabase 포함)의 report 테이블을 db/climate/schema.sql 정의에 맞춘다.
-- 실행: psql "<접속 정보>" -v ON_ERROR_STOP=1 -f db/migrations/2026-12-07-report-constraints.sql
--
-- 하는 일 (한 트랜잭션, 몇 번 실행해도 같은 상태가 된다)
--   1. reviewed_at TIMESTAMPTZ 컬럼 추가 (없을 때만)
--   2. created_at TIMESTAMP → TIMESTAMPTZ (아직 TIMESTAMP일 때만), 기본값 now()
--      기존 값은 Asia/Seoul 벽시계 시각으로 보고 변환한다. 지금까지 BE를 한국 시간대 JVM에서 돌렸고,
--      PostgreSQL JDBC는 세션 TimeZone을 JVM 시간대로 맞추므로 now()가 서울 시각으로 저장됐다.
--      (2026-12 기준 운영 report는 0건이라 실제로 바뀌는 값은 없다)
--   3. status NOT NULL + 기본값 'PENDING', geom NOT NULL
--   4. CHECK 제약 3개 (이름이 같은 제약이 없을 때만 추가)
--        status   ∈ PENDING, APPROVED, REJECTED
--        category ∈ ReportController.VALID_CATEGORIES (NULL 허용)
--        severity ∈ HIGH, MEDIUM, LOW (NULL 허용)
-- 위반하는 행이 있으면 아무것도 바꾸지 않고 개수를 알려 주며 중단한다.
SET client_min_messages = warning;

BEGIN;

DO $$
DECLARE
    bad_geom     BIGINT;
    bad_status   BIGINT;
    bad_category BIGINT;
    bad_severity BIGINT;
BEGIN
    SELECT count(*) FILTER (WHERE geom IS NULL),
           count(*) FILTER (WHERE status IS NOT NULL AND status NOT IN ('PENDING', 'APPROVED', 'REJECTED')),
           count(*) FILTER (WHERE category IS NOT NULL AND category NOT IN (
               'LIGHTING', 'CCTV', 'SUSPICIOUS_AREA', 'ROAD_ENVIRONMENT', 'CRIME_RISK',
               'NOISE_GROUP', 'WOMEN_SAFETY', 'FALSE_REPORT', 'PRIVACY_RISK', 'ETC')),
           count(*) FILTER (WHERE severity IS NOT NULL AND severity NOT IN ('HIGH', 'MEDIUM', 'LOW'))
    INTO bad_geom, bad_status, bad_category, bad_severity
    FROM report;
    IF bad_geom + bad_status + bad_category + bad_severity > 0 THEN
        RAISE EXCEPTION 'report에 제약을 어기는 행이 있다: geom NULL %, status %, category %, severity %',
            bad_geom, bad_status, bad_category, bad_severity;
    END IF;
END $$;

ALTER TABLE report ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMPTZ;

DO $$
BEGIN
    IF (SELECT data_type FROM information_schema.columns
        WHERE table_schema = current_schema() AND table_name = 'report' AND column_name = 'created_at')
       = 'timestamp without time zone' THEN
        ALTER TABLE report
            ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'Asia/Seoul';
    END IF;
END $$;
ALTER TABLE report ALTER COLUMN created_at SET DEFAULT now();

UPDATE report SET status = 'PENDING' WHERE status IS NULL;
ALTER TABLE report ALTER COLUMN status SET DEFAULT 'PENDING';
ALTER TABLE report ALTER COLUMN status SET NOT NULL;
ALTER TABLE report ALTER COLUMN geom SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'report'::regclass AND conname = 'report_status_check') THEN
        ALTER TABLE report ADD CONSTRAINT report_status_check
            CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'report'::regclass AND conname = 'report_category_check') THEN
        ALTER TABLE report ADD CONSTRAINT report_category_check
            CHECK (category IN (
                'LIGHTING', 'CCTV', 'SUSPICIOUS_AREA', 'ROAD_ENVIRONMENT', 'CRIME_RISK',
                'NOISE_GROUP', 'WOMEN_SAFETY', 'FALSE_REPORT', 'PRIVACY_RISK', 'ETC'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'report'::regclass AND conname = 'report_severity_check') THEN
        ALTER TABLE report ADD CONSTRAINT report_severity_check
            CHECK (severity IN ('HIGH', 'MEDIUM', 'LOW'));
    END IF;
END $$;

COMMIT;
