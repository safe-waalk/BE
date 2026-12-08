-- 일회성 마이그레이션: 이미 만들어진 DB(운영 Supabase 포함)에 신고 사전 검수 결과 표(report_moderation)를 만든다.
-- 실행: psql "<접속 정보>" -v ON_ERROR_STOP=1 -f db/migrations/2026-12-08-report-moderation.sql  (SQL 편집기에 붙여 넣어도 된다)
-- 몇 번 실행해도 같은 상태가 된다. 정의는 db/climate/schema.sql의 report_moderation과 같다.
-- 검수 기능(safewalk.moderation.enabled)을 켜기 전에 먼저 실행한다. 꺼져 있으면 BE는 이 표를 쓰지 않는다.
--
-- 검수는 검토자를 돕는 참고값일 뿐이며 report.status를 바꾸지 않는다(자동 승인·반려 없음).
-- 신고 원문과 좌표는 이 표에 복사하지 않는다. reason은 모델이 쓴 짧은 판단 근거다.
--   status: PENDING(검수 중) / DONE(완료) / FAILED(LLM 실패·타임아웃·응답 오류, 정규식 결과만 있음) / SKIPPED(대기열이 가득 차 건너뜀)
--   pii_types: 정규식 코드(PHONE, VEHICLE_PLATE, EMAIL, RRN)와 모델이 붙인 이름의 합집합
SET client_min_messages = warning;

BEGIN;

CREATE TABLE IF NOT EXISTS report_moderation (
    report_id           BIGINT PRIMARY KEY REFERENCES report (id) ON DELETE CASCADE,
    status              VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    category            VARCHAR(30),
    severity            VARCHAR(10),
    pii_found           BOOLEAN NOT NULL DEFAULT false,
    pii_types           TEXT[] NOT NULL DEFAULT '{}',
    abusive             BOOLEAN,
    spam_likely         BOOLEAN,
    injection_suspected BOOLEAN NOT NULL DEFAULT false,
    reason              VARCHAR(500),
    model               VARCHAR(100),
    latency_ms          INTEGER,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT report_moderation_status_check CHECK (status IN ('PENDING', 'DONE', 'FAILED', 'SKIPPED')),
    CONSTRAINT report_moderation_category_check CHECK (category IN (
        'LIGHTING', 'CCTV', 'SUSPICIOUS_AREA', 'ROAD_ENVIRONMENT', 'CRIME_RISK',
        'NOISE_GROUP', 'WOMEN_SAFETY', 'FALSE_REPORT', 'PRIVACY_RISK', 'ETC')),
    CONSTRAINT report_moderation_severity_check CHECK (severity IN ('HIGH', 'MEDIUM', 'LOW'))
);

-- 검토 화면에서 "검수 완료 + 위험 표시" 순으로 볼 때 쓴다
CREATE INDEX IF NOT EXISTS idx_report_moderation_status ON report_moderation (status);

-- Supabase Data API 노출 차단(db/security/enable-rls.sql과 같은 방식). BE는 소유 역할이라 영향이 없다
ALTER TABLE report_moderation ENABLE ROW LEVEL SECURITY;

COMMIT;
