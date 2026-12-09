"""생활안전지도 범죄주의구간(전체, IF_0087_WMS) 등급 그림을 서울 범위 타일로 받아 둔다.

원데이터(경찰청 밀도분석)는 공개되지 않고 도로 위에 1~10등급 색으로 칠한 WMS 그림만 제공된다.
그래서 그림을 받아 두고 classify_edges.py가 보행 간선마다 지나가는 도로 색을 읽어 등급을 매긴다.

사용:
  SAFEMAP_SERVICE_KEY=... python db/crime-zone/fetch_tiles.py <타일 저장 폴더>
  (키는 생활안전지도 오픈API 마이페이지에서 발급, BE/.env의 SAFEMAP_SERVICE_KEY. 커밋 금지)
"""
import os
import sys
import time
import urllib.parse
import urllib.request

URL = "https://www.safemap.go.kr/openapi2/IF_0087_WMS"
LAYER = "A2SM_CRMNLHSPOT_TOT"
STYLE = "A2SM_CrmnlHspot_Tot_Tot"

# 보행 간선(ways) 범위를 덮는 사각형. 타일 하나는 0.02도(약 1.8km x 2.2km), 1024px(약 2m/px)
MIN_LNG, MAX_LNG = 126.72, 127.20
MIN_LAT, MAX_LAT = 37.38, 37.72
STEP = 0.02
SIZE = 1024


def tiles():
    i = 0
    lng = MIN_LNG
    while lng < MAX_LNG - 1e-9:
        lat = MIN_LAT
        while lat < MAX_LAT - 1e-9:
            yield i, round(lng, 4), round(lat, 4), round(lng + STEP, 4), round(lat + STEP, 4)
            lat += STEP
        lng += STEP
        i += 1


def main():
    key = os.environ.get("SAFEMAP_SERVICE_KEY")
    if not key:
        sys.exit("SAFEMAP_SERVICE_KEY 환경변수가 필요하다")
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    done = 0
    for _, x0, y0, x1, y1 in tiles():
        path = os.path.join(out, f"{x0:.4f}_{y0:.4f}.png")
        if os.path.exists(path) and os.path.getsize(path) > 0:
            continue
        query = urllib.parse.urlencode({
            "serviceKey": key, "srs": "EPSG:4326", "bbox": f"{x0},{y0},{x1},{y1}",
            "format": "image/png", "width": SIZE, "height": SIZE, "transparent": "TRUE",
            "layers": LAYER, "styles": STYLE,
        }, safe=":,/")
        for attempt in range(4):
            try:
                with urllib.request.urlopen(f"{URL}?{query}", timeout=90) as res:
                    body = res.read()
                    if res.headers.get("Content-Type", "").startswith("image/png"):
                        with open(path, "wb") as f:
                            f.write(body)
                        break
                    raise RuntimeError(body[:200])
            except Exception as e:  # noqa: BLE001 - 네트워크 오류는 잠시 뒤 다시 시도
                if attempt == 3:
                    raise
                print("retry", x0, y0, e, file=sys.stderr)
                time.sleep(2 ** attempt)
        done += 1
        time.sleep(0.2)  # 서버에 부담을 주지 않게
    print("downloaded", done)


if __name__ == "__main__":
    main()
