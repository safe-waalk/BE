# BE 배포 가이드 (Cloud Run + Supabase)

BE 컨테이너를 Google Cloud Run에 올리고 DB는 Supabase(PostgreSQL + PostGIS + pgRouting)를 쓰는 기준이다.
설정 이름은 `src/main/resources/application.properties`와 같다.

## 1. Cloud Run 서비스

| 항목 | 값 | 이유 |
|---|---|---|
| 리전 | `asia-northeast3` (서울) | 사용자·Supabase 리전과 가깝게 |
| 컨테이너 포트 | `8080` | `Dockerfile`의 `EXPOSE 8080` |
| 최소 인스턴스 | `1` | 콜드 스타트(Spring Boot 기동 수 초)를 피한다 |
| 최대 인스턴스 | `1`~`2` | 요청 제한이 인스턴스 메모리 안에서 IP별로 센다. 인스턴스가 늘면 한도도 그만큼 늘어난다 |
| 메모리 | 1GiB 이상 권장 | JVM 힙은 `-XX:MaxRAMPercentage=75`로 컨테이너 한도에 맞춘다 |

인스턴스를 3개 이상으로 늘려야 하면 먼저 요청 제한을 게이트웨이(Cloud Armor 등)나 공유 저장소 기반으로 옮긴다.

## 2. 환경변수와 비밀값

| 변수 | 넣는 곳 | 비고 |
|---|---|---|
| `SUPABASE_DB_PASSWORD` | Secret Manager | 환경변수로 노출하지 말고 Secret 참조로 연결 |
| `SUPABASE_DB_HOST` / `SUPABASE_DB_PORT` / `SUPABASE_DB_NAME` / `SUPABASE_DB_USER` | 환경변수 (또는 Secret) | |
| `SUPABASE_DB_SSL_PARAMS` | 환경변수 | 아래 "DB 연결 보안" 참고 |
| `SAFEWALK_CORS_ALLOWED_ORIGINS` | 환경변수 | FE 출처(콤마 구분). 예: FE 운영 도메인과 Vercel 프리뷰를 쓰면 그 도메인 |
| `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` | 환경변수 | 필요할 때만. 아래 "클라이언트 IP 확인" 참고 |
| `SAFEWALK_RATE_LIMIT_ROUTE` / `_REPORT` / `_MAP` | 환경변수 (선택) | 기본 60 / 5 / 300 (IP별 분당) |
| `SAFEWALK_DB_POOL_SIZE` | 환경변수 (선택) | 기본 10. Supabase 접속 수 한도 안에서 |
| `SAFEWALK_WARMUP_ENABLED` | 환경변수 (선택) | 기본 `true`. 아래 "DB 캐시 워밍업" 참고 |

`SPRING_PROFILES_ACTIVE`는 설정하지 않는다(`local` 프로필은 로컬 Docker DB용이다). `.env` 파일은 이미지에 넣지 않는다.

## 3. FE에서 BE를 부르는 방식

FE는 **BE 전용 하위 도메인(예: `api.<도메인>`)을 직접 호출**하고, BE는 CORS로 FE 출처만 허용한다.

| 방식 | 판단 | 이유 |
|---|---|---|
| `api.` 하위 도메인 + CORS (`SAFEWALK_CORS_ALLOWED_ORIGINS`) | 권장 | 요청이 사용자 브라우저에서 바로 오므로 IP별 요청 제한이 사용자 단위로 동작한다 |
| Vercel rewrites로 프록시 | 쓰지 않는다 | 모든 요청이 Vercel 서버 IP에서 온다. 여러 사용자가 한 IP로 묶여 한도에 같이 걸리고, 남용자 구분이 안 된다 |

Cloud Run 커스텀 도메인(도메인 매핑 또는 외부 HTTPS 부하 분산기)으로 `api.` 하위 도메인을 연결한다.

## 4. 클라이언트 IP 확인 (첫 배포 때 꼭)

- BE는 `server.forward-headers-strategy=native`로 Tomcat이 `X-Forwarded-For`를 반영한다. 단, 연결해 온 프록시가 신뢰 대역(기본: 사설·루프백·링크 로컬 대역)일 때만 헤더를 믿는다
- 첫 배포 직후 `request.getRemoteAddr()` 값을 임시로 로그에 남겨(예: `RateLimitInterceptor`에 디버그 로그) 실제 사용자 공인 IP가 찍히는지 본다. Cloud Run 요청 로그의 `remoteIp`와 비교한다
- 모든 요청이 같은 IP(플랫폼 프록시 주소)로 찍히면, 그 프록시 대역만 `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES`에 정규식으로 넣는다
- 모든 출처를 믿게(`.*` 등) 넓히지 않는다. 헤더 위조로 요청 제한을 피할 수 있다
- 확인이 끝나면 임시 로그는 지운다(IP는 개인정보다)

## 5. 헬스 체크

| 용도 | 경로 | 비고 |
|---|---|---|
| liveness (startup·liveness probe) | `/api/health` | DB를 보지 않는 단순 응답. 별도 작업에서 추가 중 |
| readiness | `/api/health/db` | DB 연결 확인 (`{"status":"ok"}`) |

liveness에 `/api/health/db`를 쓰지 않는다. DB가 잠깐 끊겨도 컨테이너가 재시작되는 일을 막기 위해서다.

## 6. DB 연결 보안

| 항목 | 설정 |
|---|---|
| 기본값 | `sslmode=require` (암호화만, 인증서 검증 없음) |
| 운영 권장 | `SUPABASE_DB_SSL_PARAMS=sslmode=verify-full&sslrootcert=<CA 파일 경로>` |
| CA 파일 | Supabase 대시보드(Database 설정의 SSL 항목)에서 받은 CA 인증서를 Secret Manager에 올리고 Cloud Run에 파일 볼륨으로 마운트한다 (예: `/secrets/supabase-ca.crt`) |
| 접속 호스트 | Cloud Run에서 IPv4로 닿는 주소를 쓴다(Supabase 직접 접속 호스트가 IPv6 전용이면 Supavisor 세션 모드 풀러 주소). 트랜잭션 모드 풀러는 JDBC prepared statement와 맞지 않을 수 있어 세션 모드를 쓴다 |

## 7. Supabase 플랜

| 항목 | 무료 플랜 | 판단 |
|---|---|---|
| 비활성 일시 중지 | 일정 기간 활동이 없으면 프로젝트가 일시 중지된다 | 운영 서비스에는 맞지 않는다 |
| 백업 | 자동 백업 없음 | 사고 시 복구 수단이 없다 |
| 용량 | 0.5GB | 서울 전체 그래프 적재 후 `VACUUM FULL`로 겨우 맞춘다 |

운영은 **Pro 플랜**을 권장한다. 무료 플랜을 계속 쓴다면 최소한 주기적으로 `pg_dump` 백업을 따로 받는다.

## 8. DB 준비 순서

| 순서 | 실행 | 대상 | 비고 |
|---|---|---|---|
| 1 | `db/climate/schema.sql` | 새 DB | 확장·테이블·인덱스. 몇 번 실행해도 같다 |
| 2 | `db/migrations/*.sql` (파일 이름의 날짜 순) | 이미 있던 DB | 새 DB에서는 바뀌는 것이 없다. 모두 다시 실행해도 같은 상태가 된다 |
| 3 | `db/climate/load.sh` | 로컬 DB | 그래프·기후 레이어·비용 계산 후 `components.sql`(연결 요소)까지 실행한다 |
| 3-1 | `db/climate/components.sql` | 그래프만 다시 넣은 DB | `load.sh`를 거치지 않고 `ways`를 바꿨을 때만 따로 실행 |
| 4 | `db/security/enable-rls.sql` | Supabase | Data API(anon 키) 접근 차단. BE에는 영향 없음 |

- 모든 스크립트는 `psql "<접속 정보>" -v ON_ERROR_STOP=1 -f <파일>`로 실행한다. 운영 DB에 돌리기 전에 `pg_dump`로 백업한다
- 2026-12-07 마이그레이션: `2026-12-07-ways-vertices-component.sql`(꼭짓점 연결 요소 컬럼), `2026-12-07-report-constraints.sql`(report 제약)
- 2026-12-08 마이그레이션: `2026-12-08-report-moderation.sql`(신고 사전 검수 결과 표 `report_moderation`). 검수 기능(`SAFEWALK_MODERATION_ENABLED`)은 기본 꺼짐이라 실행 전에도 BE는 정상 동작한다
- `db/legacy/`의 옛 스크립트는 실행하지 않는다
- 적재가 끝나면 `/api/health/db/counts`로 `ways`, `ways_vertices_pgr`, `cooling_shelter`, `flood_trace` 행 수를 확인한다

## 9. DB 캐시 워밍업

오래 쉬었던 DB는 버퍼 캐시가 비어 첫 장거리 경로가 3~5초 걸린다(데워진 뒤 0.3~0.9초). 경로 쿼리 상한이 5초(`safewalk.route.statement-timeout`)라 첫 요청이 503 `QUERY_TIMEOUT`이 될 수 있어, 기동 직후 캐시를 미리 데운다.

| 항목 | 내용 |
|---|---|
| 하는 일 | 앱 준비(`ApplicationReadyEvent`) 뒤 별도 스레드에서 서울 장거리 3쌍(화곡→강남, 수유→사당, 마포→잠실, 직선 17~19km)을 `SHORTEST`·`SAFE`·`RAIN`으로 한 번씩 계산하고, 시청 근처 작은 범위로 쉼터·침수흔적·안전 레이어를 한 번 조회한다 |
| 실행 시점 | 인스턴스가 뜰 때마다 한 번. 주기적으로 다시 돌지 않는다 |
| 기동 영향 | 기동·readiness를 막지 않는다. 실패해도 WARN 한 줄만 남기고 넘어간다 |
| 설정 | `safewalk.warmup.enabled` (환경변수 `SAFEWALK_WARMUP_ENABLED`, 기본 `true`). 테스트 설정에서는 `false` |
| 확인할 로그 | `DB 캐시 워밍업 시작` → `워밍업 경로 <구간> <모드>: <ms>ms` 9줄 → `워밍업 레이어 조회` → `DB 캐시 워밍업 끝: 성공 N건, 실패 N건, 총 <ms>ms` |

- 기동 직후 9건을 차례로 돌리는 동안(보통 수 초~수십 초) 커넥션 하나를 쓴다
- 최소 인스턴스 1로 인스턴스가 오래 살아 있으면 그 뒤 DB 캐시가 다시 식을 수 있다. 워밍업은 기동 시점만 돕는다

## 10. 배포 전 확인

- [ ] 단위·통합 테스트 통과 (CI)
- [ ] `SUPABASE_DB_PASSWORD`가 Secret Manager 참조로 연결됨
- [ ] `SUPABASE_DB_SSL_PARAMS`가 `verify-full` + `sslrootcert`
- [ ] 최소 인스턴스 1, 최대 인스턴스 2 이하
- [ ] `SAFEWALK_CORS_ALLOWED_ORIGINS`에 FE 출처만
- [ ] 첫 배포 후 실제 클라이언트 IP가 찍히는지 확인
- [ ] 운영 DB에 2026-12-07 마이그레이션 적용, `enable-rls.sql` 적용
