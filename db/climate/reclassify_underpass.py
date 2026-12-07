"""OSM 원본 태그로 ways.underpass를 다시 분류할 값을 CSV(osm_id,underpass)로 낸다.

build_graph.py의 classify_underpass를 그대로 써서, 그래프를 다시 적재하지 않고 분류만 고칠 때 쓴다.
간선은 OSM way를 잘라 만든 것이라 같은 osm_id의 간선은 분류가 같다.

사용: python3 db/climate/reclassify_underpass.py <seoul-walk.osm> <출력.csv>
표준 라이브러리만 쓴다.
"""
import csv
import os
import sys
import xml.etree.ElementTree as ET

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from build_graph import classify_underpass  # noqa: E402


def main():
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    src, out = sys.argv[1], sys.argv[2]
    rows = 0
    with open(out, "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        for _, el in ET.iterparse(src, events=("end",)):
            if el.tag == "way":
                tags = {t.get("k"): t.get("v") for t in el.findall("tag")}
                if "highway" in tags:
                    w.writerow((el.get("id"), classify_underpass(tags)))
                    rows += 1
                el.clear()
            elif el.tag in ("node", "relation"):
                el.clear()
    print(f"{rows} ways -> {out}", file=sys.stderr)


if __name__ == "__main__":
    main()
