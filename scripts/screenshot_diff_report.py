#!/usr/bin/env python3
"""Compare changed PNG screenshots between two git commits and print a Markdown report."""

from __future__ import annotations

import argparse
import io
import math
import os
import re
import statistics
import subprocess
import sys
from collections import defaultdict
from PIL import Image, ImageChops, ImageStat

DEFAULT_PATHS = ["hipda/src/test/snapshots/images/*.png"]


def git_bytes(*args: str) -> bytes:
    return subprocess.check_output(["git", "-c", "core.quotepath=false", *args])


def read_image(sha: str, path: str) -> Image.Image:
    data = git_bytes("show", f"{sha}:{path}")
    # Pixel decoding alone accepts truncated PNGs. verify() consumes its stream.
    with Image.open(io.BytesIO(data), formats=["PNG"]) as source:
        source.verify()
    with Image.open(io.BytesIO(data), formats=["PNG"]) as source:
        return source.convert("RGB")


def group_of(filename: str) -> str:
    return os.path.splitext(filename)[0].split("_", 1)[0]


def image_stats(img: Image.Image) -> tuple[float, float, bool]:
    n = img.width * img.height
    if n == 0:
        return 0.0, 1.0, True
    var = sum(ImageStat.Stat(img).var) / 3.0
    dom = max(c for c, _ in img.getcolors(maxcolors=n)) / n
    blank = var < 25.0 or dom >= 0.995 or (dom >= 0.98 and var < 120.0)
    return var, dom, blank


def diff_mask(a: Image.Image, b: Image.Image, threshold: int) -> Image.Image:
    r, g, bl = ImageChops.difference(a, b).split()
    return ImageChops.lighter(ImageChops.lighter(r, g), bl).point(lambda v: 255 if v > threshold else 0)


def diff_images(a: Image.Image, b: Image.Image, threshold: int):
    mw, mh = max(a.width, b.width), max(a.height, b.height)
    if a.size == b.size:
        mask = diff_mask(a, b, threshold)
    else:
        mask = Image.new("L", (mw, mh), 255)
        ow, oh = min(a.width, b.width), min(a.height, b.height)
        if ow > 0 and oh > 0:
            mask.paste(diff_mask(a.crop((0, 0, ow, oh)), b.crop((0, 0, ow, oh)), threshold), (0, 0))
    ratio = mask.histogram()[255] / (mw * mh) if mw * mh else 0.0
    return ratio, mask.getbbox(), (mw, mh)


def parse_region(spec: str) -> tuple[float, float, float, float]:
    vals = [float(p.strip()) for p in spec.split(",")]
    if len(vals) != 4 or not all(map(math.isfinite, vals)) or min(vals[:2]) < 0 or min(vals[2:]) <= 0:
        raise ValueError(f"invalid --expect-region: {spec}")
    return vals[0], vals[1], vals[2], vals[3]


def out_of_region(bbox: tuple[int, int, int, int], canvas: tuple[int, int], region: tuple[float, float, float, float]) -> bool:
    rx, ry, rw, rh = region
    cw, ch = canvas
    if all(v <= 1.0 for v in region):
        ex0, ey0, ex1, ey1 = rx * cw, ry * ch, (rx + rw) * cw, (ry + rh) * ch
    else:
        ex0, ey0, ex1, ey1 = rx, ry, rx + rw, ry + rh
    bx0, by0, bx1, by1 = bbox
    return bx0 < ex0 - 1e-6 or by0 < ey0 - 1e-6 or bx1 > ex1 + 1e-6 or by1 > ey1 + 1e-6


def main() -> int:
    ap = argparse.ArgumentParser(description="Markdown diff report for PNG screenshots between two git commits.")
    ap.add_argument("base", help="Base commit/ref")
    ap.add_argument("head", help="Head commit/ref")
    ap.add_argument("--paths", nargs="+", default=DEFAULT_PATHS, help="Git pathspecs to inspect")
    ap.add_argument("--threshold", type=int, default=8, help="Per-channel RGB diff threshold (default: 8)")
    ap.add_argument("--outlier", type=float, default=3.0, help="Group median outlier multiplier (default: 3.0)")
    ap.add_argument("--expect-region", type=str, default=None, help="Expected changed region x,y,w,h (px or 0-1)")
    args = ap.parse_args()

    region = parse_region(args.expect_region) if args.expect_region else None
    mb = git_bytes("merge-base", args.base, args.head).decode().strip()
    raw = git_bytes("diff", "--name-status", "-z", "--no-renames", mb, args.head, "--", *args.paths)
    fields = raw.decode().split("\0")[:-1]
    entries = [(st, p) for st, p in zip(fields[::2], fields[1::2]) if p.lower().endswith(".png")]
    if not entries:
        print(f"# 截图比对报告\n\n`{args.base}...{args.head}` 无匹配 PNG 变更。")
        return 0

    rows, by_group, group_ratios = [], defaultdict(list), defaultdict(list)
    for st, path in entries:
        name = os.path.basename(path)
        grp, flags = group_of(name), []
        row = {"path": path, "name": name, "group": grp, "status": st, "size": "-", "ratio": None, "bbox": "-", "stats": "-", "flags": flags}
        if st == "D":
            old_img = read_image(mb, path)
            row["size"] = f"{old_img.width}×{old_img.height}"
        elif st == "A":
            new_img = read_image(args.head, path)
            var, dom, blank = image_stats(new_img)
            row["size"], row["stats"] = f"{new_img.width}×{new_img.height}", f"{var:.1f} / {dom * 100:.1f}%"
            if blank:
                flags.append("BLANK?")
        else:
            old_img, new_img = read_image(mb, path), read_image(args.head, path)
            var, dom, blank = image_stats(new_img)
            ratio, bbox, canvas = diff_images(old_img, new_img, args.threshold)
            row["size"] = f"{new_img.width}×{new_img.height}" if old_img.size == new_img.size else f"{old_img.width}×{old_img.height}→{new_img.width}×{new_img.height}"
            if abs(old_img.width - new_img.width) > 2 or abs(old_img.height - new_img.height) > 2:
                flags.append("SIZE")
            row["ratio"], row["stats"] = ratio, f"{var:.1f} / {dom * 100:.1f}%"
            if bbox:
                bx0, by0, bx1, by1 = bbox
                bw, bh = bx1 - bx0, by1 - by0
                row["bbox"] = f"{bx0},{by0},{bw},{bh} ({bw / canvas[0] * 100:.0f}%×{bh / canvas[1] * 100:.0f}%)"
                if region and out_of_region(bbox, canvas, region):
                    flags.append("OUT-OF-REGION")
            if blank:
                flags.append("BLANK?")
            group_ratios[grp].append(ratio)
        rows.append(row)
        by_group[grp].append(row)

    medians = {g: statistics.median(vs) for g, vs in group_ratios.items()}
    if args.outlier > 0:
        for r in rows:
            if r["status"] == "M" and r["ratio"] is not None:
                med = medians[r["group"]]
                if abs(r["ratio"] - med) > 0.02 and (r["ratio"] > med * args.outlier or med > r["ratio"] * args.outlier):
                    r["flags"].append("OUTLIER")

    counts = {k: sum(1 for r in rows if r["status"] == k) for k in ("A", "M", "D")}
    meta = f"阈值 Δ>{args.threshold} | 离群 >{args.outlier:g}x 且 |Δ|>2%" + (f" | 期望区域 `{args.expect_region}`" if args.expect_region else "")
    print(f"# 截图比对报告\n\n- 范围：`{args.base}...{args.head}`（merge-base `{mb[:7]}`）")
    print(f"- 变更：共 {len(rows)} 张（A: {counts['A']}, M: {counts['M']}, D: {counts['D']}） | {meta}\n")
    print("| 文件名 | 状态 | 尺寸 | 变化比例 | 变化包围盒 (x,y,w,h / 占比) | 方差 / 主色占比 | 标记 |\n|---|---|---|---|---|---|---|")
    for r in rows:
        ratio_s = f"{r['ratio'] * 100:.2f}%" if r["ratio"] is not None else "-"
        print(f"| `{r['name']}` | {r['status']} | {r['size']} | {ratio_s} | {r['bbox']} | {r['stats']} | {', '.join(r['flags']) or '-'} |")

    print("\n## 分组汇总\n\n| 分组 | 数量 (A/M/D) | 变化比例中位数 | 组内变化最大 | 标记数 |\n|---|---|---|---|---|")
    group_max: dict[str, str] = {}
    for grp in sorted(by_group):
        gr = by_group[grp]
        ca, cm, cd = (sum(1 for x in gr if x["status"] == k) for k in ("A", "M", "D"))
        m_rows = [x for x in gr if x["status"] == "M" and x["ratio"] is not None]
        med_s = f"{medians[grp] * 100:.2f}%" if grp in medians else "-"
        top_s = "-"
        if m_rows:
            top = max(m_rows, key=lambda x: (x["ratio"], x["name"]))
            group_max[top["path"]] = grp
            top_s = f"`{top['name']}` ({top['ratio'] * 100:.2f}%)"
        print(f"| `{grp}` | {len(gr)} ({ca}/{cm}/{cd}) | {med_s} | {top_s} | {sum(1 for x in gr if x['flags'])} |")

    checklist = []
    covered = set()
    for r in rows:
        match = re.search(r"(?:^|_)(pure_black|dark|light)(?:_|\.png$)", r["name"])
        r["theme"] = match.group(1) if match else None
        if r["status"] == "A" or r["flags"] or r["path"] in group_max:
            covered.add(r["theme"])
    for r in rows:
        reasons = (["A"] if r["status"] == "A" else []) + list(r["flags"]) + ([f"组内最大({group_max[r['path']]})"] if r["path"] in group_max else [])
        if r["status"] == "M" and r["theme"] and r["theme"] not in covered:
            covered.add(r["theme"])
            reasons.append(f"主题抽查({r['theme']})")
        if reasons:
            checklist.append((0 if r["status"] == "A" else (1 if r["flags"] else 2), r["name"], reasons))
    checklist.sort(key=lambda x: (x[0], x[1]))
    print(f"\n## 建议目视清单（共 {len(checklist)} / {len(rows)} 张）\n")
    for _, name, reasons in checklist:
        print(f"- `{name}` — {', '.join(reasons)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
