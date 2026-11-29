#!/usr/bin/env python3
"""Generate README screenshots from Roborazzi baseline images.

Usage:
    python3 docs/screenshots/make_readme_shots.py <baselines_dir> <output_dir>

Example:
    python3 docs/screenshots/make_readme_shots.py hipda/src/test/snapshots/images docs/screenshots
"""

from __future__ import annotations

import argparse
import sys
from dataclasses import dataclass
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

SUPERSAMPLE = 4
SHADOW_OFFSET_Y = 6
SHADOW_BLUR_RADIUS = 12
SHADOW_ALPHA_LIGHT = 42
SHADOW_ALPHA_DARK = 72
BORDER_RGBA_LIGHT = (15, 23, 42, 34)
BORDER_RGBA_DARK = (255, 255, 255, 38)


@dataclass(frozen=True)
class Preset:
    target_width: int
    padding: int
    corner_radius: int


@dataclass(frozen=True)
class ShotSpec:
    output_name: str
    source_name: str
    preset: str
    is_dark: bool


PRESETS: dict[str, Preset] = {
    "hero": Preset(target_width=1440, padding=24, corner_radius=22),
    "foldable": Preset(target_width=1000, padding=20, corner_radius=18),
    "phone": Preset(target_width=600, padding=18, corner_radius=26),
}

# Mapping from README screenshot filename to Roborazzi baseline filename.
SHOTS: tuple[ShotSpec, ...] = (
    ShotSpec("hero-wide-3pane-light.png", "multipane_w1280_h800_light.png", "hero", False),
    ShotSpec("hero-wide-3pane-dark.png", "multipane_w1280_h800_dark.png", "hero", True),
    ShotSpec("foldable-compact-3pane-light.png", "multipane_w749_h559_light.png", "foldable", False),
    ShotSpec("foldable-compact-3pane-dark.png", "multipane_w749_h559_dark.png", "foldable", True),
    ShotSpec("foldable-drawer-overlay-light.png", "multipane_w749_h559_drawer_light.png", "foldable", False),
    ShotSpec("foldable-hinge-2pane-light.png", "multipane_hinge_twopane_w749_h559_light.png", "foldable", False),
    ShotSpec("foldable-quick-reply-light.png", "quick_reply_threepane_w749_light.png", "foldable", False),
    ShotSpec("foldable-quick-reply-dark.png", "quick_reply_threepane_w933_dark.png", "foldable", True),
    ShotSpec("phone-forum-light.png", "forum_w411_h891_light.png", "phone", False),
    ShotSpec("phone-forum-dark.png", "forum_w411_h891_dark.png", "phone", True),
    ShotSpec("phone-thread-light.png", "thread_detail_w411_light.png", "phone", False),
    ShotSpec("phone-thread-dark.png", "thread_detail_w411_dark.png", "phone", True),
    ShotSpec("phone-appearance-light.png", "settings_appearance_w411_light.png", "phone", False),
    ShotSpec("phone-appearance-oled.png", "settings_appearance_w411_oled_pure_black.png", "phone", True),
)


def render_shot(source_path: Path, preset: Preset, is_dark: bool) -> Image.Image:
    """Scale a Roborazzi baseline and add rounded corners, inner border, and drop shadow."""
    with Image.open(source_path) as raw:
        src = raw.convert("RGB")

    content_w = preset.target_width
    content_h = round(src.height * content_w / src.width)
    resized = src.resize((content_w, content_h), Image.Resampling.LANCZOS)

    hi_w = content_w * SUPERSAMPLE
    hi_h = content_h * SUPERSAMPLE
    hi_radius = preset.corner_radius * SUPERSAMPLE

    mask_hi = Image.new("L", (hi_w, hi_h), 0)
    ImageDraw.Draw(mask_hi).rounded_rectangle(
        [0, 0, hi_w - 1, hi_h - 1],
        radius=hi_radius,
        fill=255,
    )
    mask = mask_hi.resize((content_w, content_h), Image.Resampling.LANCZOS)

    rounded = Image.new("RGBA", (content_w, content_h), (0, 0, 0, 0))
    rounded.paste(resized, (0, 0), mask)

    inset = SUPERSAMPLE // 2
    border_color = BORDER_RGBA_DARK if is_dark else BORDER_RGBA_LIGHT
    border_hi = Image.new("RGBA", (hi_w, hi_h), (0, 0, 0, 0))
    ImageDraw.Draw(border_hi).rounded_rectangle(
        [inset, inset, hi_w - 1 - inset, hi_h - 1 - inset],
        radius=hi_radius,
        outline=border_color,
        width=SUPERSAMPLE,
    )
    border = border_hi.resize((content_w, content_h), Image.Resampling.LANCZOS)
    rounded = Image.alpha_composite(rounded, border)

    pad = preset.padding
    canvas_w = content_w + pad * 2
    canvas_h = content_h + pad * 2
    shadow_alpha = SHADOW_ALPHA_DARK if is_dark else SHADOW_ALPHA_LIGHT

    canvas = Image.new("RGBA", (canvas_w, canvas_h), (0, 0, 0, 0))
    shadow = Image.new("RGBA", (content_w, content_h), (0, 0, 0, shadow_alpha))
    canvas.paste(shadow, (pad, pad + SHADOW_OFFSET_Y), mask)
    canvas = canvas.filter(ImageFilter.GaussianBlur(SHADOW_BLUR_RADIUS))
    canvas.paste(rounded, (pad, pad), rounded)
    return canvas


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Generate README screenshots from Roborazzi baseline PNGs."
    )
    parser.add_argument("baselines_dir", type=Path, help="Directory containing Roborazzi baseline PNGs")
    parser.add_argument("output_dir", type=Path, help="Output directory for README screenshots")
    args = parser.parse_args(argv)

    if not args.baselines_dir.is_dir():
        print(f"Error: baselines directory not found: {args.baselines_dir}", file=sys.stderr)
        return 1

    missing = [spec.source_name for spec in SHOTS if not (args.baselines_dir / spec.source_name).is_file()]
    if missing:
        print("Error: missing source baseline(s):", file=sys.stderr)
        for name in missing:
            print(f"  - {name}", file=sys.stderr)
        return 1

    args.output_dir.mkdir(parents=True, exist_ok=True)
    for spec in SHOTS:
        preset = PRESETS[spec.preset]
        result = render_shot(args.baselines_dir / spec.source_name, preset, spec.is_dark)
        out_path = args.output_dir / spec.output_name
        result.save(out_path, format="PNG", optimize=True)
        print(f"{spec.output_name} ({result.width}x{result.height}) <- {spec.source_name}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
