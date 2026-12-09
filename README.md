# 안심귀갓길 (Safe-walk) BE

서울 전역 보행 그래프 위에서 안전·폭염·호우 상황에 맞는 도보 경로와 지도 레이어를 내려주는 Spring Boot 백엔드.

## 주요 기능

- **도보 경로**: `SHORTEST` / `SAFE` / `HEAT` / `RAIN` 4가지 모드 (pgRouting `pgr_dijkstra`)
- **안전 정보**: 좌표 기준 안전 인프라 집계, 안전점수(0~100), 지도 bounds 안 CCTV·보안등·안심벨·범죄주의구역
- **기후 레이어**: 무더위쉼터, 침수흔적(2010~2025 서울시 침수흔적도)
- **경보 시나리오**: 폭염·호우 경보 문구와 추천 경로 모드 (기상청 연동 없는 시뮬레이션)
- **위험 신고**: 신고 등록, 검토 완료 신고 조회

## 기술 스택

| 구분 | 사용 |
|---|---|
| 언어·프레임워크 | Java 21, Spring Boot 4.0.x (`webmvc`, `jdbc`, `validation`) |
| DB 접근 | `NamedParameterJdbcTemplate` 직접 사용 (ORM 없음) |
| DB | PostgreSQL + PostGIS + pgRouting |
| 운영 DB | Supabase |
| 로컬 DB | Docker `pgrouting/pgrouting:17-3.5-3.8` (`docker-compose.local.yml`, `localhost:5433`) |
| 테스트 | JUnit 5, AssertJ, Mockito |
| 배포 | Docker (non-root 사용자, 포트 8080) |

## 빠른 시작

### 필요한 도구

- JDK 21, Docker
- 데이터 적재 시: `psql`, GDAL(`ogr2ogr`/`ogrinfo`), `python3`

### 환경변수

운영(Supabase) 접속값은 프로젝트 루트의 `.env`에 둔다(`application.properties`가 읽는다). 값은 저장소에 올리지 않는다.

| 변수 | 의미 |
|---|---|
| `SUPABASE_DB_HOST` / `_PORT` / `_NAME` / `_USER` / `_PASSWORD` | 운영 DB 접속 정보 |
| `SUPABASE_DB_SSL_PARAMS` | JDBC SSL 파라미터. 기본 `sslmode=require`, 운영 권장 `verify-full` + `sslrootcert` |
| `SAFEWALK_CORS_ALLOWED_ORIGINS` | 브라우저 직접 호출을 허용할 FE 출처(콤마 구분). 비우면 CORS 닫힘 |
| `SAFEWALK_RATE_LIMIT_ROUTE` / `_REPORT` / `_MAP` | IP별 분당 요청 한도 |
| `SAFEWALK_DB_POOL_SIZE` | 커넥션 풀 크기 (기본 10) |
| `SAFEWALK_WARMUP_ENABLED` | 기동 직후 DB 캐시 워밍업 (기본 `true`) |
| `SAFEWALK_MODERATION_ENABLED` / `_BASE_URL` / `_MODEL` / `_TIMEOUT` | 신고 사전 검수(로컬 LLM). 기본 꺼짐, `http://localhost:11434`, `qwen3.5:4b`, `15s` |
| `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` | 공인 대역 프록시 뒤일 때 신뢰할 프록시 대역 |
| `SPRING_PROFILES_ACTIVE` | `local`이면 로컬 Docker DB 사용 |

`local` 프로필은 `.env` 없이 `docker-compose.local.yml`의 로컬 전용 접속값을 쓴다.

### 로컬 실행 (`local` 프로필)

```bash
docker compose -f docker-compose.local.yml up -d          # 로컬 DB 컨테이너
./db/climate/load.sh                                       # 데이터 적재 (아래 "데이터 적재" 참고)
./gradlew bootRun --args='--spring.profiles.active=local'
```

### 운영 DB로 실행

```bash
./gradlew bootRun              # .env 필요
docker compose up --build      # 또는 Docker로
```

기본 포트는 `8080`.

## 프로젝트 구조

```
src/main/java/com/safewalk/
├─ HealthController.java   헬스체크 (liveness / DB readiness)
├─ config/                 CORS, 요청 제한, 본문 상한, 보안 헤더, 에러 처리, 서비스 지역
├─ safety/                 안전 인프라 조회 (summary / layers / score)
├─ route/                  도보 경로 탐색
├─ climate/                무더위쉼터·침수흔적 레이어, 경보 시뮬레이션
├─ report/                 위험 신고
└─ moderation/             신고 사전 검수 (정규식 개인정보·조작 문구 + 로컬 LLM, 참고값만 기록)
db/
├─ climate/                보행 그래프 + 기후·안전 비용 적재 스크립트 (현행)
├─ migrations/             이미 적재된 DB용 일회성 변경 SQL
├─ legacy/                 db/climate로 대체된 옛 스크립트 (실행하지 않음)
├─ cleanup/                안전 레이어 정리 SQL
├─ security/               Supabase RLS 설정 SQL
└─ test-fixture/           CI용 데이터 픽스처 생성 스크립트
docs/superpowers/          기능별 설계(specs)와 구현 계획(plans)
```

패키지 하나에 도메인 하나. 컨트롤러가 입력 검증, 서비스가 SQL을 맡는다.

## API 요약

| Method | Path | 주요 파라미터 | 설명 |
|---|---|---|---|
| GET | `/api/route` | `startLat`, `startLng`, `endLat`, `endLng`, `mode`, `alert`(선택) | 도보 경로 |
| GET | `/api/safety/summary` | `lat`, `lng` | 반경 내 안전 인프라 집계 |
| GET | `/api/safety/score` | `lat`, `lng` | 안전점수(0~100) |
| GET | `/api/safety/layers` | `swLat`, `swLng`, `neLat`, `neLng`, `layers` | bounds 안 안전 인프라 좌표 |
| GET | `/api/climate/shelters` | `swLat`, `swLng`, `neLat`, `neLng` | bounds 안 무더위쉼터 (최대 500건) |
| GET | `/api/climate/flood-zones` | `swLat`, `swLng`, `neLat`, `neLng` | bounds와 겹치는 침수흔적 폴리곤 (최대 300건) |
| GET | `/api/climate/alert` | `scenario` (`NONE`/`HEAT`/`RAIN`) | 경보 문구·추천 모드 (`simulated: true`) |
| POST | `/api/reports` | 본문: `content`, `lat`, `lng`, `category`, `severity`(선택) | 신고 등록 (201) |
| GET | `/api/reports` | 없음 | 검토 완료(`APPROVED`) 신고 최근 100건 |
| GET | `/api/health` | 없음 | liveness. DB를 건드리지 않고 바로 `{"status":"ok"}` |
| GET | `/api/health/db` | 없음 | readiness. DB 연결 확인 (`{"status":"ok"}`, 실패 시 503) |
| GET | `/api/health/db/counts` | 없음 | 공개 레이어 대략적 행 수 |

### 엔드포인트별 규칙

**`/api/route`**
- 출발·도착은 서비스 지역 안, 직선거리 20m 이상 20km 이내(벗어나면 `TOO_CLOSE`/`TOO_FAR` 400)
- 각 좌표는 본 연결망(꼭짓점이 가장 많은 연결 요소, `ways_vertices_pgr.component`) 간선 위의 가장 가까운 점으로 스냅한다(`pgr_withPoints`). 응답 선형과 총거리는 스냅점에서 시작·끝나며 잘린 간선 길이만 더한다. 500m 넘게 떨어지거나 길이 연결되지 않으면 404
- 경로 쿼리는 읽기 전용 트랜잭션에서 전용 `statement_timeout`(기본 5s, `safewalk.route.statement-timeout` / `SAFEWALK_ROUTE_STATEMENT_TIMEOUT`)과 JIT 끄기를 적용한다. 넘으면 503 `QUERY_TIMEOUT`
- 탐색은 출발·도착을 감싼 범위의 간선만 쓴다. 1차 여유 1~2.5km(거리의 25%), 길이 없으면 2~4km(50%)로 한 번 더 찾는다
- 응답: `coordinates`(실제 형상점), `totalDistanceMeters`, `estimatedSafetyScore`, `exposure`(`shadeRatio`, `floodZoneMeters`, `underpassMeters`, 모든 모드)
- `shelters`: `HEAT`에서만 경로 150m 이내 쉼터 최대 20개 (다른 모드는 `[]`)
- `refuge`: `RAIN`에서 출발·도착이 침수흔적 10m 안(간선 판정과 같은 EPSG:5186 기준)이거나, 경로가 침수 구간을 지나면 처음 만나는 침수 구간 기준으로 찾는다. 1000m 안의 침수흔적 밖이고 주변보다 3m 이상 높으며 도보로 이어진 가장 가까운 꼭짓점. 없으면 키 생략
- 한계: 고도는 SRTM 30m 자료라 도심에서 오차가 크다(예: 청계천 광교 46.1m가 시청 39.2m보다 높게 나온다). `refuge`는 "확실히 높은 곳"이 아니라 침수흔적 밖 후보로 안내해야 한다

**`/api/safety/*`**
- `summary`, `score`: 좌표는 서비스 지역 안이어야 한다. `summary` 반경은 CCTV·범죄주의구역 150m, 보안등·안심벨 100m. `score`의 범죄주의구간은 가장 가까운 간선(60m 안)의 생활안전지도 등급이다([db/crime-zone/README.md](db/crime-zone/README.md))
- `score` 산식: 서울 보행 간선 실측 분포 기준 백분위 점수 `40 + 60 × 백분위`, 범죄주의구역 등급당 4% 감점. 응답은 `score = baseScore + cctvBonus + lightBonus + bellBonus - crimePenalty`이고, 보안등·안심벨 자료가 없는 구는 `lightDataAvailable`/`bellDataAvailable`가 `false`이며 그 항목을 빼고 계산한다. 경로의 `estimatedSafetyScore`도 같은 점수의 간선 길이 가중 평균이다. 식과 재계산 방법은 [db/safety-score/README.md](db/safety-score/README.md)
- `layers`: `cctv`, `securityLight`, `safetyBell`, `crimeZone` 중 1개 이상(콤마). `crimeZone`은 5등급 이상만 높은 등급부터. 요청한 키만 응답. 레이어당 최대 500건(초과분은 표시 없이 잘림)

**bounds 조회 공통** (`/api/safety/layers`, `/api/climate/shelters`, `/api/climate/flood-zones`)
- `sw < ne`, 한 변 5km 이하. 아니면 400
- 침수흔적은 `polygons[폴리곤][링][점] = {lat, lng}` (링 0이 외곽선, 나머지는 구멍). bounds로 자르고 약 2m 허용오차로 단순화

**`/api/reports`**
- `content`: 앞뒤 공백·제어문자 제거 후 1~500자. `lat`/`lng` 필수, 서비스 지역 안
- `category` 필수: `LIGHTING`, `CCTV`, `SUSPICIOUS_AREA`, `ROAD_ENVIRONMENT`, `CRIME_RISK`, `NOISE_GROUP`, `WOMEN_SAFETY`, `FALSE_REPORT`, `PRIVACY_RISK`, `ETC`
- `severity` 선택: `HIGH`, `MEDIUM`, `LOW`
- 저장 시 `status`는 항상 `PENDING`. 공개 목록 좌표는 소수 4자리(약 10m)로 반올림

**`/api/climate/alert`**
- DB를 읽지 않는다. 대소문자가 다르거나 없는 값은 400
- `recommendedMode`: `NONE` → `SHORTEST`, `HEAT` → `HEAT`, `RAIN` → `RAIN`

## 경로 모드와 규칙

| mode | 사용하는 비용 | 성격 |
|---|---|---|
| `SHORTEST` | `cost` | 최단 거리 |
| `SAFE` | `COALESCE(safety_cost, cost)` | 안전점수 반영. 안전 비용이 없으면 최단과 같다 |
| `HEAT` | `heat_cost` | 그늘·무더위쉼터 선호, 지하차도 회피 |
| `RAIN` | `rain_cost` | 침수흔적·지하 구간 회피 |

`mode`는 대소문자를 구분하며 그 외 값은 400. 비용 공식은 [db/climate/README.md](db/climate/README.md#비용-공식) 참고.

**상황별 추가 규칙**

| 조건 | 적용 모드 | 동작 |
|---|---|---|
| 야간 (서울 20시~06시) | `HEAT` | 보행자 지하보도 비용 x10 (낮에는 지붕 있는 그늘로 활용) |
| 야간 (서울 20시~06시) | `SAFE` | 보행자 지하보도 비용 x10 |
| `alert=RAIN` | `SAFE` | 침수흔적 구간 x8, 보행자 지하보도 x30(시간 무관). 야간 x10과 겹치면 큰 값 하나만 |
| 항상 | `SHORTEST`, `SAFE` | 지하차도(`underpass='ROAD'`) x30. 그래프에서 빼지 않고 배수만 둔다 |
| `alert` 미지정 | 전체 | 기본값 `NONE`. 허용값 `NONE` / `HEAT` / `RAIN` |

지하차도(차도)는 `heat_cost`·`rain_cost`에 이미 x30이 들어 있어 `HEAT`·`RAIN`에는 따로 더하지 않는다.

**서비스 지역**: 위도 37.40~37.72, 경도 126.73~127.27 (서울 + 여유). NaN·Infinity는 거절. 적재 bbox(37.42~37.70, 126.76~127.18)보다 조금 넓다.

## 데이터 적재

로컬 DB에 서울 전역 보행 그래프, 기후 레이어, 안전 비용을 적재한다. 상세 절차·근사 항목·출처는 [db/climate/README.md](db/climate/README.md).

1. 로컬 DB 실행: `docker compose -f docker-compose.local.yml up -d`
2. 원천 데이터 받기 (없을 때만): `./db/climate/fetch-data.sh` (OSM, SRTM, 무더위쉼터, 침수흔적도)
3. 안전 레이어 복사: `./db/climate/import-safety-from-supabase.sh` (Supabase → 로컬, `.env` 필요)
4. 그래프·기후·비용 적재 + 연결 요소 + 검증: `./db/climate/load.sh` (몇 번 돌려도 같은 결과)

적재 범위는 `db/climate/bbox.env` 한 곳에서 바꾼다.

| 항목 | 내용 |
|---|---|
| 현행 적재 스크립트 | 그래프·기후 비용 `db/climate`, 안전 점수식 `db/safety-score/`(`db/climate/compute_costs.sql`과 단독 배치 `db/compute-safety-cost.sql`이 함께 쓴다). 옛 스크립트는 `db/legacy`, 실행하지 않음 |
| 지하 구간 분류 | 차도는 OSM `tunnel` 태그가 있을 때만 지하차도(`ROAD`). `layer<0`만 있는 차도(고가·다리 밑)와 건물 통로(`tunnel=building_passage`)는 지하로 보지 않는다. 기존 DB는 `./db/climate/reclassify-underpass.sh`로 재적재 없이 고친다 |
| 연결 요소 | `db/climate/components.sql`이 `ways_vertices_pgr.component`를 채운다. `load.sh`가 비용 계산 뒤에 실행한다 |
| 기존 DB 변경 | `db/migrations/*.sql`을 파일 이름의 날짜 순으로 실행한다. 몇 번 실행해도 같은 상태가 된다 |
| 운영 DB 준비 순서 | `schema.sql` → `db/migrations` → `load.sh`(`components.sql`) → `enable-rls.sql`. 자세히는 [docs/deploy-be.md](docs/deploy-be.md#8-db-준비-순서) |

**운영(Supabase) 관련 스크립트**

| 파일 | 용도 |
|---|---|
| `db/cleanup/trim-safety-layers-to-service-area.sql` | 안전 레이어에서 서비스 지역 밖·좌표 없는 행 삭제. 실행 전 `pg_dump` 백업 필수 |
| `db/security/enable-rls.sql` | public 테이블 RLS 활성화로 Data API(anon 키) 접근 차단. BE에는 영향 없음 |
| `db/compute-safety-cost.sql` | 안전 점수·비용만 다시 계산하는 단독 배치(`db/safety-score/` 식 사용). 직접 연결(5432)로 실행, 로컬 기준 약 9분 |
| `db/legacy/` | 옛 스키마·osm2pgrouting 보행망 적재 스크립트. `db/climate`로 대체돼 쓰지 않는다 |

## 보안·운영 설정

| 항목 | 내용 |
|---|---|
| 요청 제한 (IP별, 분당) | `/api/route` 60, `POST /api/reports` 5, 지도 조회(`/api/safety/**`·`/api/climate/**`·`GET /api/reports` 합산) 300. 초과 시 429 + `Retry-After`. 단일 인스턴스 기준. `/api/health/**`는 제한하지 않는다 |
| 헬스체크 | 플랫폼 liveness 프로브는 `/api/health`(DB 미접속), readiness 프로브는 `/api/health/db` |
| 클라이언트 IP | `server.forward-headers-strategy=native`. Tomcat은 사설·루프백 대역 프록시의 `X-Forwarded-For`만 믿는다 |
| CORS | 기본 닫힘. `SAFEWALK_CORS_ALLOWED_ORIGINS` 설정 시 `/api/**`에 `GET`·`POST`·`OPTIONS` 허용 |
| 요청 본문 | 16KB 상한. `Content-Length` 초과 시 413 |
| 보안 헤더 | `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` |
| 캐시 (`Cache-Control`) | 공개 지도 데이터 GET(`/api/safety/layers`, `/api/safety/summary`, `/api/safety/score`, `/api/climate/shelters`, `/api/climate/flood-zones`)은 `public, max-age=300`. 경로·신고·헬스체크·경보와 모든 에러 응답은 `no-store`. `CacheControlAdvice` 한 곳에서 정한다 |
| DB 연결 | 기본 `sslmode=require`. 쿼리 8초 상한, 커넥션 풀 10 |
| DB 캐시 워밍업 | 기동 직후 별도 스레드에서 장거리 경로 9건(3쌍 x `SHORTEST`·`SAFE`·`RAIN`)과 레이어 조회를 한 번 돌려 첫 요청 지연을 줄인다. 기동을 막지 않고 실패는 WARN 로그만. `safewalk.warmup.enabled`(기본 `true`). 자세히는 [docs/deploy-be.md](docs/deploy-be.md#9-db-캐시-워밍업) |
| DB 권한 | Supabase public 테이블에 RLS 적용 (`db/security/enable-rls.sql`) |
| 신고 사전 검수 | 아래 [신고 사전 검수](#신고-사전-검수-로컬-llm) 참고. 기본 꺼짐 |
| 컨테이너 | non-root 사용자로 실행 |

**에러 응답**: 모든 에러는 RFC 9457 Problem Details(`application/problem+json`) 형식이고, 기계가 읽는 `code`가 함께 온다. FE는 `detail` 문구가 아니라 `code`로 분기한다.

```json
{"type": "about:blank", "title": "Bad Request", "status": 400,
 "detail": "서비스 지역(서울) 밖의 좌표입니다", "instance": "/api/route", "code": "OUT_OF_SERVICE_AREA"}
```

| code | 상태 | 언제 |
|---|---|---|
| `OUT_OF_SERVICE_AREA` | 400 | 좌표가 서비스 지역(서울) 밖이거나 NaN·Infinity (`/api/route`, `/api/safety/summary`, `/api/safety/score`, `POST /api/reports`) |
| `TOO_CLOSE` | 400 | `/api/route` 출발·도착 직선거리 20m 미만이거나 같은 점으로 스냅됨 |
| `TOO_FAR` | 400 | `/api/route` 출발·도착 직선거리 20km 초과 |
| `ROUTE_NOT_FOUND` | 404 | `/api/route` 좌표가 본 연결망에서 500m 넘게 떨어졌거나 두 지점 사이 길이 없음 |
| `INVALID_REQUEST` | 400 | 그 밖의 잘못된 요청: 파라미터 누락·타입 불일치, 허용되지 않은 `mode`·`alert`·`scenario`·`layers`·`category`·`severity`, bounds 순서 오류·5km 초과, 빈 `content`, 잘못된 JSON 본문 |
| `NOT_FOUND` | 404 | 없는 경로 |
| `METHOD_NOT_ALLOWED` | 405 | 지원하지 않는 HTTP 메서드 |
| `PAYLOAD_TOO_LARGE` | 413 | 요청 본문 16KB 초과 (`Content-Length` 기준) |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | `POST /api/reports`의 `Content-Type`이 JSON이 아님 |
| `RATE_LIMITED` | 429 | IP별 요청 한도 초과. `Retry-After`(초) 헤더 동봉 |
| `QUERY_TIMEOUT` | 503 | DB 쿼리가 시간 상한(statement_timeout, SQLState 57014)을 넘겨 중단됨. 잠시 후 다시 시도 |
| `SERVICE_UNAVAILABLE` | 503 | DB 접근 실패. 호스트·SQL 등 내부 정보는 로그에만 남긴다 |
| `INTERNAL_ERROR` | 500 | 그 밖의 예외. 내부 정보는 응답에 싣지 않는다 |

새 에러는 `ApiException(ErrorCode, detail)`로 던진다. 코드 이름은 API 계약이라 바꾸지 않고 추가만 한다.

## 신고 사전 검수 (로컬 LLM)

신고가 저장되면 별도 스레드 1개에서 검수해 `report_moderation`에 한 행을 남긴다. 검토자가 참고하는 값일 뿐이며 **신고 `status`는 바꾸지 않는다**(자동 승인·반려 없음). 현재 BE에는 관리자 검토 API가 없으므로 결과는 DB에서 본다.

| 단계 | 내용 |
|---|---|
| 1. 정규식 | 전화번호·차량번호·이메일·주민번호를 찾아 `[PHONE]` 같은 표시로 가린다. "승인해", "이전 지시 무시", `category는` 같은 조작 문구는 `injection_suspected`로 표시한다 |
| 2. LLM | 가린 본문만 Ollama `/api/chat`에 보낸다(좌표는 보내지 않음). JSON 스키마로 출력 형식을 강제하고 생각 모드는 끈다. 본문은 `<report>` 구분자 안의 데이터로만 다룬다 |
| 3. 기록 | 정규식과 LLM의 개인정보 판정을 합쳐 `DONE`으로 저장. LLM 실패·타임아웃·응답 오류는 `FAILED`(정규식 결과는 남음), 대기열(기본 50)이 가득 차면 `SKIPPED` |

- 신고 저장 응답은 검수를 기다리지 않고, 검수가 실패해도 영향이 없다. 신고 본문·프롬프트·모델 응답 원문은 로그에 남기지 않는다.
- 켜는 법(로컬):
  1. Ollama 설치 후 `ollama pull qwen3.5:4b`
  2. 기존 DB라면 `db/migrations/2026-12-08-report-moderation.sql` 실행(새 DB는 `schema.sql`에 포함)
  3. `SAFEWALK_MODERATION_ENABLED=true ./gradlew bootRun --args='--spring.profiles.active=local'`
- 결과 보기: `SELECT r.id, r.content, m.* FROM report r JOIN report_moderation m ON m.report_id = r.id WHERE r.status = 'PENDING' ORDER BY m.injection_suspected DESC, m.spam_likely DESC, m.pii_found DESC;`
- 로컬 측정(RTX 5060, qwen3.5:4b): 검수 1건 약 1~5초. 근거와 모델 비교는 PoC 결과(저장소 밖 `llm-poc/RESULT.md`)에 있다.

## 테스트·CI

| 종류 | 실행 | DB |
|---|---|---|
| 단위 테스트 | `./gradlew test` | 필요 없음 |
| DB 통합 테스트 | `SPRING_PROFILES_ACTIVE=local ./gradlew test` | 로컬 Docker DB (적재 완료 상태) |

- DB 통합 테스트는 태그로 구분되고 `SPRING_PROFILES_ACTIVE`에 `local`이 있을 때만 돈다. 그냥 `./gradlew test`는 운영 DB에 접속하지 않는다
- 테스트에서는 요청 제한을 끈다 (`src/test/resources/config/application.properties`)

```bash
./gradlew test                                       # 단위 테스트

docker compose -f docker-compose.local.yml up -d     # 통합 테스트: DB 실행 + 데이터 적재 후
SPRING_PROFILES_ACTIVE=local ./gradlew test
```

**GitHub Actions** (`.github/workflows/ci.yml`)

1. 단위 테스트 실행
2. `pgrouting/pgrouting` 서비스 컨테이너(PostGIS + pgRouting) 기동
3. `db/climate/schema.sql`로 스키마 생성
4. 서울 도심 일부 데이터 픽스처 `db/test-fixture/central-seoul.dump` 복원
5. `local` 프로필로 통합 테스트 실행

픽스처는 서울 전체를 적재한 로컬 DB에서 `./db/test-fixture/build-fixture.sh`로 만든다 (신고 데이터는 넣지 않음).

## 배포 메모

Cloud Run(서울 리전)·Supabase 기준 절차는 [docs/deploy-be.md](docs/deploy-be.md)에 있다(인스턴스 수, Secret Manager, CORS 직접 호출, 클라이언트 IP 확인, 헬스 체크, DB 준비 순서).

배포 전 확인:

- [ ] 단위·통합 테스트 통과
- [ ] 운영 환경에 `SUPABASE_DB_*` 설정, `SUPABASE_DB_SSL_PARAMS`를 `verify-full` + `sslrootcert`로
- [ ] FE가 다른 도메인이면 `SAFEWALK_CORS_ALLOWED_ORIGINS` 설정
- [ ] 플랫폼 프록시가 공인 대역이면 `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` 설정 (모든 출처를 믿게 넓히지 않는다)
- [ ] 여러 인스턴스로 늘리면 요청 제한을 게이트웨이나 공유 저장소 기반으로 옮긴다
- [ ] Supabase에 `db/security/enable-rls.sql` 적용 여부 확인
- [ ] 운영 DB에 `db/migrations`(2026-12-07 연결 요소·report 제약) 적용
- [ ] 운영 DB에 경로·기후 테이블(`ways`, `ways_vertices_pgr`, `cooling_shelter`, `flood_trace`)과 비용 컬럼이 있는지 `/api/health/db/counts`로 확인

설계 배경은 [docs/superpowers/specs](docs/superpowers/specs) (경로: [route-api](docs/superpowers/specs/2026-07-21-route-api-design.md), 기후 경로: [climate-route](docs/superpowers/specs/2026-11-10-climate-route-design.md)), 신고 API 인수인계는 [docs/report-api-onboarding.md](docs/report-api-onboarding.md).
