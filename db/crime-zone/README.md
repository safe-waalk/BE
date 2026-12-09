# 범죄주의구간 (crime_zone)

출처는 생활안전지도 오픈API **범죄주의구간(전체)** `IF_0087_WMS`예요. 레이어는 `A2SM_CRMNLHSPOT_TOT`, 스타일은 `A2SM_CrmnlHspot_Tot_Tot`이에요.
경찰청이 최근 1년 5대 범죄 발생을 밀도 분석해 도로 위에 1~10등급 색으로 칠한 지도예요.
원데이터는 경찰청 요청으로 공개되지 않고 그림(WMS)만 제공돼요. 지점 조회(GetFeatureInfo)도 막혀 있어요.
범례에는 "등급이 높은 지역이 현재 위험하다는 의미는 아님"이라는 단서가 붙어 있어요.

예전 `crime_zones.csv`는 구역 경계선 꼭짓점을 점으로 풀면서 꼭짓점 순번(0,1,2,…)이 등급 칸에 들어간 데이터라, 이 방식으로 교체했어요.

## 만드는 법

간선마다 지나가는 도로 색을 읽어 등급을 매겨요.

| 단계 | 명령 | 결과 |
|---|---|---|
| 1. 그림 받기 | `SAFEMAP_SERVICE_KEY=... python db/crime-zone/fetch_tiles.py tiles/` | 서울 범위 0.02도 타일 408장(1024px, 약 2m/px, 약 66MB) |
| 2. 간선 표본점 | `psql "$DB_URL" -At -f db/crime-zone/export_edge_points.sql > edge_points.csv` | 간선을 5m 간격으로 찍은 점 약 420만 개 |
| 3. 등급 읽기 | `python db/crime-zone/classify_edges.py tiles/ edge_points.csv > edge_grades.csv` | 등급 있는 간선(gid,grade) |
| 4. 적재용 CSV | `psql "$DB_URL" -At -f db/crime-zone/export_zone_csv.sql < edge_grades.csv \| sed '/^COPY /d' > crime_zone.csv` | gid,grade,lng(간선 중점),lat |
| 5. 적재 | `psql "$DB_URL" -v ON_ERROR_STOP=1 -f db/crime-zone/load.sql < crime_zone.csv` | crime_zone 교체(한 트랜잭션) |
| 6. 점수 다시 계산 | `psql "$DB_URL" -f db/compute-safety-cost.sql` | safety_score, safety_cost |

- 서비스키는 생활안전지도 마이페이지에서 발급받아 `BE/.env`의 `SAFEMAP_SERVICE_KEY`에 넣어요. 커밋하면 안 돼요.
- 5단계 전에는 `pg_dump -Fc -t crime_zone "$DB_URL" > crime_zone_backup.dump`로 백업해요.
- 간선 gid는 DB마다 다를 수 있어서, 적재용 CSV에는 좌표까지 넣어요.

## 색 읽는 규칙 (`classify_edges.py`)

- 표본점마다 주변 5x5 픽셀(약 10m)에서 가장 진한 픽셀을 골라요. 그래서 OSM 도로선과 지도 도로선이 몇 m 어긋나도 잡혀요.
- 알파가 128 미만이면 색이 없는 것으로 봐요. 이 레이어는 원래 반투명이라 알파 153으로 그려져요.
- 범례 10색 중 RGB 거리가 가장 가까운 등급을 붙여요. 받은 그림의 색은 범례와 RGB 차이 2 이내로 일치했어요.
- 간선 표본점의 30% 이상에 색이 있으면, 색 있는 점들의 중앙값 등급을 그 간선의 등급으로 해요.

2026-12-09 서울 기준: 보행 간선 38.8만 개 중 21.4만 개에 등급이 붙었어요. 등급별 간선 수는 아래와 같아요. 10등급 색은 서울 그림에 나오지 않았어요.

| 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 |
|---|---|---|---|---|---|---|---|---|
| 44,918 | 42,872 | 36,098 | 30,392 | 24,002 | 16,770 | 10,277 | 5,331 | 3,753 |

## 쓰는 곳

- 안전 점수: 간선 10m 안 최고 등급만큼, 등급 1마다 4% 감점해요(`db/safety-score/`). 사실상 그 간선 자신의 등급이에요.
- 지점 점수: 가장 가까운 간선 중점(60m 안)의 등급을 써요.
- 지도 레이어(`/api/safety/layers`의 `crimeZone`): 5등급 이상만, 높은 등급부터 보내요.
