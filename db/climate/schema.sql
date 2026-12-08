-- 기후 경로(폭염/호우) 기능용 스키마
-- 실행: psql -d safewalk -f db/climate/schema.sql   (load.sh가 맨 처음 실행한다)
--
-- 몇 번을 실행해도 같은 상태가 된다. 테이블을 지우지 않으므로 이미 적재된 데이터는 남는다.
-- 데이터를 비우고 다시 채우는 일은 load.sh가 한다.

CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgrouting;

-- ── 보행 그래프 ─────────────────────────────────────────────
-- 교차 노드에서 분할된 OSM way 조각 하나가 한 행이다.
-- the_geom에는 조각 안의 형상점이 전부 들어간다(꼭짓점 2개짜리 직선이 아니다).
CREATE TABLE IF NOT EXISTS ways (
    gid           BIGINT PRIMARY KEY,
    osm_id        BIGINT,
    source        BIGINT,
    target        BIGINT,
    highway       TEXT,
    underpass     TEXT,               -- 'NONE' | 'PEDESTRIAN'(지하보도) | 'ROAD'(지하차도)
    covered       BOOLEAN,
    name          TEXT,
    length_m      DOUBLE PRECISION,
    cost          DOUBLE PRECISION,   -- = length_m (양방향 보행)
    reverse_cost  DOUBLE PRECISION,   -- = length_m
    shade_ratio   DOUBLE PRECISION,   -- 0.0~1.0
    in_flood_zone BOOLEAN,
    near_shelter  BOOLEAN,
    heat_cost     DOUBLE PRECISION,
    rain_cost     DOUBLE PRECISION,
    safety_score  DOUBLE PRECISION,   -- NULL (SAFE 모드는 COALESCE(safety_cost, cost)로 폴백)
    safety_cost   DOUBLE PRECISION,   -- NULL
    the_geom      GEOMETRY(LineString, 4326),
    CONSTRAINT ways_underpass_check CHECK (underpass IN ('NONE', 'PEDESTRIAN', 'ROAD'))
);

-- 분할점 노드만 담는다. id는 1부터 새로 매기고 원래 OSM node id는 osm_id에 둔다.
CREATE TABLE IF NOT EXISTS ways_vertices_pgr (
    id          BIGINT PRIMARY KEY,
    osm_id      BIGINT,
    lat         DOUBLE PRECISION,
    lon         DOUBLE PRECISION,
    elevation_m DOUBLE PRECISION,
    the_geom    GEOMETRY(Point, 4326),
    component   BIGINT                -- 연결 요소 번호(components.sql이 채운다). 꼭짓점이 가장 많은 요소가 본 연결망
);
-- 이 컬럼이 생기기 전에 만든 DB에도 붙인다. 새 DB와 열 순서가 같도록 CREATE TABLE에서도 맨 끝에 둔다
ALTER TABLE ways_vertices_pgr ADD COLUMN IF NOT EXISTS component BIGINT;

-- ── 기후 레이어 ─────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS cooling_shelter (
    id            BIGSERIAL PRIMARY KEY,
    name          TEXT,
    facility_type TEXT,
    address       TEXT,
    open_time     TEXT,
    close_time    TEXT,
    source        TEXT,
    geom          GEOMETRY(Point, 4326)
);

CREATE TABLE IF NOT EXISTS flood_trace (
    id     BIGSERIAL PRIMARY KEY,
    year   INT,
    source TEXT,
    geom   GEOMETRY(MultiPolygon, 4326)
);

CREATE INDEX IF NOT EXISTS idx_ways_the_geom              ON ways              USING GIST (the_geom);
CREATE INDEX IF NOT EXISTS idx_ways_source                ON ways              (source);
CREATE INDEX IF NOT EXISTS idx_ways_target                ON ways              (target);
CREATE INDEX IF NOT EXISTS idx_ways_vertices_pgr_the_geom ON ways_vertices_pgr USING GIST (the_geom);
CREATE INDEX IF NOT EXISTS idx_ways_vertices_pgr_component ON ways_vertices_pgr (component);
CREATE INDEX IF NOT EXISTS idx_cooling_shelter_geom       ON cooling_shelter   USING GIST (geom);
CREATE INDEX IF NOT EXISTS idx_flood_trace_geom           ON flood_trace       USING GIST (geom);

-- ── 기존 안전 레이어 (옛 db/legacy/schema.sql의 DDL을 재실행 가능하게) ──────────
-- db/legacy/schema.sql은 IF NOT EXISTS가 없어 두 번 실행하면 실패하므로 여기서 같은 정의를 다시 만든다.
-- report는 여기서 제약을 더했다(이 파일이 현행 정의다).
-- 기존 SAFE 모드와 /api/safety/layers가 죽지 않도록 빈 테이블로라도 있어야 한다.
CREATE TABLE IF NOT EXISTS crime_zone (
    id    BIGSERIAL PRIMARY KEY,
    gid   INT,
    grade INT NOT NULL,
    geom  GEOMETRY(Point, 4326)
);

CREATE TABLE IF NOT EXISTS cctv (
    id           BIGSERIAL PRIMARY KEY,
    address      VARCHAR(300),
    camera_count INT,
    geom         GEOMETRY(Point, 4326)
);

CREATE TABLE IF NOT EXISTS security_light (
    id      BIGSERIAL PRIMARY KEY,
    address VARCHAR(300),
    geom    GEOMETRY(Point, 4326)
);

CREATE TABLE IF NOT EXISTS safety_bell (
    id      BIGSERIAL PRIMARY KEY,
    address VARCHAR(300),
    geom    GEOMETRY(Point, 4326)
);

-- 위험 신고. 허용값은 ReportController(VALID_CATEGORIES, VALID_SEVERITIES)와 같다.
-- category·severity는 DB에서는 NULL을 허용한다(API는 category를 필수로 받지만 ReportService는 NULL도 저장한다).
-- 이미 만들어진 DB는 CREATE TABLE IF NOT EXISTS가 건드리지 않으므로 db/migrations/2026-12-07-report-constraints.sql로 맞춘다.
CREATE TABLE IF NOT EXISTS report (
    id          BIGSERIAL PRIMARY KEY,
    content     TEXT NOT NULL,
    category    VARCHAR(30),
    severity    VARCHAR(10),
    status      VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    geom        GEOMETRY(Point, 4326) NOT NULL,
    created_at  TIMESTAMPTZ DEFAULT now(),
    reviewed_at TIMESTAMPTZ,            -- 검토(APPROVED/REJECTED) 시각. 검토 전에는 NULL
    CONSTRAINT report_status_check CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT report_category_check CHECK (category IN (
        'LIGHTING', 'CCTV', 'SUSPICIOUS_AREA', 'ROAD_ENVIRONMENT', 'CRIME_RISK',
        'NOISE_GROUP', 'WOMEN_SAFETY', 'FALSE_REPORT', 'PRIVACY_RISK', 'ETC')),
    CONSTRAINT report_severity_check CHECK (severity IN ('HIGH', 'MEDIUM', 'LOW'))
);

-- 위험 신고 사전 검수 결과(LLM + 정규식). 신고 1건당 1행이며 report.status를 바꾸지 않는다(자동 승인·반려 없음).
-- 원문·좌표는 복사하지 않는다. status: PENDING(검수 중) / DONE / FAILED(LLM 실패, 정규식 결과만) / SKIPPED(대기열 가득)
-- pii_types: 정규식 코드(PHONE, VEHICLE_PLATE, EMAIL, RRN)와 모델이 붙인 이름의 합집합. 기존 DB는 db/migrations/2026-12-08-report-moderation.sql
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

CREATE INDEX IF NOT EXISTS idx_crime_zone_geom ON crime_zone     USING GIST (geom);
CREATE INDEX IF NOT EXISTS idx_cctv_geom       ON cctv           USING GIST (geom);
CREATE INDEX IF NOT EXISTS idx_light_geom      ON security_light USING GIST (geom);
CREATE INDEX IF NOT EXISTS idx_bell_geom       ON safety_bell    USING GIST (geom);
CREATE INDEX IF NOT EXISTS idx_report_geom     ON report         USING GIST (geom);
