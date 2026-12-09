# 안전 점수 (SAFE 경로, `/api/safety/score`)

서울 보행 간선 38.8만 개의 실측 분포를 기준으로 한 **백분위 점수**다. 예전 식(기본 70 + 보너스 최대 45, 100에서 자름)은
대부분 간선이 99~100에 몰려(중앙값 99) 경로끼리 차이가 드러나지 않았다.

## 계산

1. 간선마다 원자료를 뽑는다(`01-features.sql`, 평면 좌표 EPSG:5179).
   - CCTV: 50m 안 개수(100m 길이당), 가장 가까운 거리
   - 보안등: 30m 안 개수(100m 길이당), 가장 가까운 거리
   - 안심벨: 가장 가까운 거리
   - 범죄주의구간: 간선 10m 안 최고 등급(0~10). 생활안전지도 등급을 간선마다 매긴 값이라 사실상 그 길의 등급([db/crime-zone/README.md](../crime-zone/README.md))
   - 거리는 300m에서 자른다(=주변에 없음).
2. 항목마다 서울 분포상 백분위(0~1)로 바꾼다. 가까울수록, 촘촘할수록 높다. 개수가 0이면 0.
3. 가중 평균: CCTV 밀도 0.30, CCTV 근접 0.25, 보안등 밀도 0.15, 보안등 근접 0.15, 안심벨 근접 0.15.
4. **데이터 공백 보정**: 보안등 데이터에는 강남·송파·마포·서대문·용산·동대문·성동·도봉구가 통째로 없고,
   안심벨은 서초·노원·종로구가 희박하다. 간선 1km 안에 보안등 20개, 안심벨 5개 미만이면 그 지역은
   자료가 없는 것으로 보고 해당 항목을 빼고 나머지 비중으로 다시 나눈다. 그래야 "자료 없음"이 "어두움"으로 깎이지 않는다.
5. 가중 평균을 다시 서울 간선 분포상 백분위로 바꿔 `40 + 60 × 백분위`로 펼친다.
6. 범죄주의구역 등급당 4%를 깎는다(10등급이면 40%).
7. `safety_cost = cost × (1 + (100 − score)/100 × 2)`.

지점 점수(`/api/safety/score`)는 같은 반경·기준값으로 계산하고, 지점은 길이 50m 간선으로 본다.
응답 내역은 `score = baseScore + cctvBonus + lightBonus + bellBonus − crimePenalty`로 맞아떨어진다.

## 다시 계산하기

```bash
psql "$DB_URL" -f db/safety-score/01-features.sql   # 로컬 약 7분
psql "$DB_URL" -f db/safety-score/02-score.sql      # 약 2분
```

안전 레이어를 새로 적재했다면 기준값도 다시 뽑는다.

```bash
psql "$DB_URL" -At -f db/safety-score/knots.sql
```

나온 분위수로 `SafetyScoreCalculator`의 `PercentileCurve`와 `02-score.sql`의 `ARRAY[...]`를 함께 바꾼다
(`SafetyScoreSqlConsistencyTest`가 둘이 같은지 확인한다). COMPOSITE 줄은 나머지 기준값을 넣고 `02-score.sql`의 함수를 만든 뒤 뽑는다.
