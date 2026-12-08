#!/usr/bin/env bash
# 기후 경로(폭염/호우) 기능용 원천 데이터 내려받기 → BE/osm-data/ (gitignore 대상)
#   - OSM(도로·건물·가로수·공원): Geofabrik 대한민국 추출본을 서울 bbox로 잘라 osmium으로 거른다
#   - 고도: AWS Terrain Tiles (SRTM 1", 공개 버킷)
#   - 무더위쉼터: 서울 열린데이터광장 OA-21065 (CSV)
#   - 침수흔적도: 서울 열린데이터광장 OA-15636 (연도별 SHP zip, 공공누리 1유형)
# 사용: cd BE && ./db/climate/fetch-data.sh
# 필요한 것: curl, python3, osmium(없으면 Docker)
set -euo pipefail

# 서울시 전체. bbox.env와 같아야 한다.
# shellcheck source=bbox.env
source "$(dirname "${BASH_SOURCE[0]}")/bbox.env"
OUT="osm-data"
mkdir -p "$OUT/raw/flood"

# osmium: 로컬에 있으면 그대로, 없으면 Docker 이미지(db/legacy/download-seoul-osm.sh와 같은 것)로 돌린다.
osmium_run() {
  if command -v osmium > /dev/null 2>&1; then
    (cd "$OUT" && osmium "$@")
  else
    MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd)/$OUT:/data" -w /data iboates/osmium:latest "$@"
  fi
}

echo "== OSM (Geofabrik 대한민국 PBF → 서울 bbox → 보행·그늘 관련 요소만 XML)"
# 예전에는 OSM API를 0.008도 타일로 나눠 받았지만 서울 전체는 수천 번 요청이라 API 이용 정책에 맞지 않는다.
[ -s "$OUT/south-korea-latest.osm.pbf" ] || curl -fL -o "$OUT/south-korea-latest.osm.pbf" \
  https://download.geofabrik.de/asia/south-korea-latest.osm.pbf
if [ ! -s "$OUT/seoul-walk.osm" ] || [ "$OUT/south-korea-latest.osm.pbf" -nt "$OUT/seoul-walk.osm" ]; then
  osmium_run extract --bbox="$BBOX_W,$BBOX_S,$BBOX_E,$BBOX_N" --strategy=complete_ways \
    -o seoul.osm.pbf --overwrite south-korea-latest.osm.pbf
  # build_graph.py가 쓰는 것만 남긴다: 보행 highway, 건물, 가로수, 수림·공원 (참조 node는 osmium이 같이 남긴다)
  osmium_run tags-filter seoul.osm.pbf \
    w/highway nwr/building n/natural=tree w/natural=tree_row \
    nwr/natural=wood nwr/landuse=forest nwr/leisure=park \
    -o seoul-walk.osm --overwrite
fi
ls -lh "$OUT/seoul-walk.osm"

echo "== 고도 타일"
for tile in N37E126 N37E127; do
  [ -s "$OUT/$tile.hgt.gz" ] || curl -sS -m 180 -o "$OUT/$tile.hgt.gz" \
    "https://elevation-tiles-prod.s3.amazonaws.com/skadi/N37/$tile.hgt.gz"
done

echo "== 무더위쉼터 (서울시, CP949 CSV)"
[ -s "$OUT/raw/shelters_seoul.csv" ] || curl -sS -m 120 -A "Mozilla/5.0" -X POST \
  "https://datafile.seoul.go.kr/bigfile/iot/sheet/csv/download.do" \
  -d "srvType=S&infId=OA-21065&serviceKind=1&pageNo=1&gridTotalCnt=10000&ssUserId=SAMPLE_VIEW" \
  -o "$OUT/raw/shelters_seoul.csv"

echo "== 침수흔적도 (서울시, 연도별)"
# 데이터셋 페이지의 파일 seq ↔ 연도 (2015·2021년 파일은 제공되지 않음)
for m in 4:2010 5:2011 6:2012 7:2013 8:2014 9:2016 10:2017 11:2018 12:2019 13:2020 30:2022 31:2023 32:2024 103:2025; do
  seq=${m%%:*}; year=${m##*:}
  [ -s "$OUT/raw/flood/$year.zip" ] && continue
  curl -sS -m 180 -A "Mozilla/5.0" -X POST \
    "https://datafile.seoul.go.kr/bigfile/iot/inf/nio_download.do?&useCache=false" \
    -d "infId=OA-15636&seqNo=$seq&seq=$seq&infSeq=1" -o "$OUT/raw/flood/$year.zip"
  sleep 1
done
ls -la "$OUT/raw" "$OUT/raw/flood"
