#!/usr/bin/env python3
"""从 OpenStreetMap（经 Nominatim）下载港澳台行政边界，写成 GCJ-02 排除区域的资源文件。

这些地区的谷歌地图用 WGS-84 底图，不能套用中国大陆的 GCJ-02 偏移。
输出 xposed/src/main/resources/region_boundaries.txt，由 coord/ExcludedRegions 在运行时读取。

用法：python3 scripts/fetch_region_boundaries.py [--output 路径]
更新后请先检查边界变动再提交：OpenStreetMap 数据会随时间变化。

数据 © OpenStreetMap contributors，ODbL 1.0（见 NOTICE）。
"""

import argparse
import json
import pathlib
import sys
import time
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_OUTPUT = ROOT / "xposed/src/main/resources/region_boundaries.txt"

# OSM relation（行政边界）
REGIONS = [
    ("HK", 20044132),  # 香港
    ("MO", 1867188),   # 澳门
    ("TW", 449220),    # 台湾
]
# 几何简化阈值（度），约 5 米；在体积和精度之间折中
SIMPLIFY_DEGREES = "0.00005"
USER_AGENT = "TimelinePlus region boundary fetcher (https://github.com/markjoker/TimelinePlus)"


def fetch(relation_id):
    query = urllib.parse.urlencode({
        "osm_ids": f"R{relation_id}",
        "format": "json",
        "polygon_geojson": 1,
        "polygon_threshold": SIMPLIFY_DEGREES,
    })
    req = urllib.request.Request("https://nominatim.openstreetmap.org/lookup?" + query,
                                 headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=60) as resp:
        results = json.load(resp)
    if not results or "geojson" not in results[0]:
        raise SystemExit(f"relation {relation_id}: Nominatim returned no geometry")
    geometry = results[0]["geojson"]
    if geometry["type"] == "Polygon":
        return [geometry["coordinates"]]
    if geometry["type"] == "MultiPolygon":
        return geometry["coordinates"]
    raise SystemExit(f"relation {relation_id}: unexpected geometry {geometry['type']}")


def fmt(value):
    return f"{value:.7f}".rstrip("0").rstrip(".")


def render(regions):
    lines = [
        "# GCJ-02 排除区域：港澳台行政边界。由 scripts/fetch_region_boundaries.py 生成，请勿手改。",
        "# 数据 © OpenStreetMap contributors，ODbL 1.0，经 Nominatim 获取，简化阈值 " + SIMPLIFY_DEGREES + " 度。",
        "# 格式：region <代码> <OSM relation>；polygon 开始一个多边形；ring 后面是 纬度,经度 点列，",
        "# 每个 polygon 的第一个 ring 是外边界，其余是内部空洞。",
    ]
    for code, relation_id, polygons in regions:
        lines.append(f"region {code} {relation_id}")
        for polygon in polygons:
            lines.append("polygon")
            for ring in polygon:
                # GeoJSON 坐标顺序是 [经度, 纬度]
                lines.append("ring " + " ".join(f"{fmt(lat)},{fmt(lng)}" for lng, lat in ring))
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--output", type=pathlib.Path, default=DEFAULT_OUTPUT)
    args = parser.parse_args()
    regions = []
    for i, (code, relation_id) in enumerate(REGIONS):
        if i:
            time.sleep(1.5)  # Nominatim 使用政策：每秒最多 1 个请求
        polygons = fetch(relation_id)
        points = sum(len(ring) for polygon in polygons for ring in polygon)
        print(f"{code}: {len(polygons)} polygon(s), {points} point(s)", file=sys.stderr)
        regions.append((code, relation_id, polygons))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(render(regions), encoding="utf-8")
    print(f"wrote {args.output.relative_to(ROOT) if args.output.is_relative_to(ROOT) else args.output}",
          file=sys.stderr)


if __name__ == "__main__":
    main()
