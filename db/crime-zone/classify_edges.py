"""fetch_tiles.py로 받은 범죄주의구간 등급 그림에서 보행 간선마다 등급(1~10, 없으면 0)을 읽는다.

입력 1: 타일 폴더(fetch_tiles.py 결과)
입력 2: 간선 표본점 CSV(gid,lng,lat). 간선을 5m 간격으로 찍은 점(export_edge_points.sql)
출력  : gid,grade CSV (grade >= 1인 간선만, 표준 출력)

읽는 법
- 점마다 주변 5x5 픽셀(약 10m) 중 가장 진한(알파가 가장 큰) 픽셀을 고른다. OSM 도로선과 지도 도로선이
  몇 m 어긋나도 잡히게 하기 위함이다. 알파가 128 미만이면 색이 없는 것(등급 없음)으로 본다.
- 색은 범례(lgdInfo IF_0087) 10색 중 RGB 거리가 가장 가까운 등급으로 바꾼다.
- 간선 표본점의 30% 이상에 색이 있으면 색 있는 점들의 중앙값 등급을 간선 등급으로 한다.
"""
import csv
import os
import sys
from collections import defaultdict

import numpy as np
from PIL import Image

STEP = 0.02
SIZE = 1024
WINDOW = 2  # 좌우 2픽셀씩 → 5x5
MIN_ALPHA = 128
MIN_COVERED = 0.3

# 생활안전지도 범례(IF_0087, 범죄주의구간(전체)) 1~10등급 색
LEGEND = ["#ffffb2", "#fee88b", "#fed165", "#fdb751", "#fd9b43",
          "#fa7a35", "#f45629", "#ea3420", "#d31a23", "#bd0026"]
LEGEND_RGB = np.array([[int(c[i:i + 2], 16) for i in (1, 3, 5)] for c in LEGEND], dtype=np.int32)


def load_tiles(folder):
    tiles = {}
    for name in os.listdir(folder):
        if not name.endswith(".png"):
            continue
        x0, y0 = (float(v) for v in name[:-4].split("_"))
        tiles[(round(x0, 4), round(y0, 4))] = np.asarray(Image.open(os.path.join(folder, name)).convert("RGBA"))
    xs = sorted({k[0] for k in tiles})
    ys = sorted({k[1] for k in tiles})
    return tiles, xs[0], ys[0]


def grade_of(rgb):
    d = ((LEGEND_RGB - rgb.astype(np.int32)) ** 2).sum(axis=1)
    return int(d.argmin()) + 1


def main():
    tiles, base_x, base_y = load_tiles(sys.argv[1])
    samples = defaultdict(list)  # gid -> [grade or 0]
    with open(sys.argv[2], newline="") as f:
        for gid, lng, lat in csv.reader(f):
            lng, lat = float(lng), float(lat)
            ix = int((lng - base_x) // STEP)
            iy = int((lat - base_y) // STEP)
            x0 = round(base_x + ix * STEP, 4)
            y0 = round(base_y + iy * STEP, 4)
            img = tiles.get((x0, y0))
            if img is None:
                samples[gid].append(0)
                continue
            px = int((lng - x0) / STEP * SIZE)
            py = int((y0 + STEP - lat) / STEP * SIZE)
            win = img[max(0, py - WINDOW):py + WINDOW + 1, max(0, px - WINDOW):px + WINDOW + 1].reshape(-1, 4)
            if win.size == 0:
                samples[gid].append(0)
                continue
            best = win[win[:, 3].argmax()]
            samples[gid].append(grade_of(best[:3]) if best[3] >= MIN_ALPHA else 0)

    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(["gid", "grade"])
    for gid, grades in samples.items():
        colored = [g for g in grades if g > 0]
        if colored and len(colored) >= MIN_COVERED * len(grades):
            writer.writerow([gid, int(np.median(colored))])


if __name__ == "__main__":
    main()
