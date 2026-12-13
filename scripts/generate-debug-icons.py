#!/usr/bin/env python3
"""Generate the Android debug launcher icons.

Debug builds use a separate application id (``com.sayonara.app.debug``) so they can be
installed next to a release build. The icons generated here carry a DEBUG tag so the two
are obvious at a glance in the launcher.

The production icon is the source of truth; re-run this script after changing it:

    python3 scripts/generate-debug-icons.py
"""

from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "iosApp" / "iosApp" / "Assets.xcassets" / "AppIcon.appiconset" / "AppIcon.png"
RES = ROOT / "androidApp" / "src" / "debug" / "res"

MASTER = 1024
# Pill geometry in master (1024) coordinates: centred, inside the adaptive icon safe zone.
PILL_BOX = (262, 485, 762, 635)
PILL_FILL = (255, 109, 0, 255)  # debug orange
PILL_TEXT = (22, 14, 42, 255)
FONT_PATH = "/System/Library/Fonts/Supplemental/Arial Bold.ttf"

DENSITIES = {
    "mdpi": 1.0,
    "hdpi": 1.5,
    "xhdpi": 2.0,
    "xxhdpi": 3.0,
    "xxxhdpi": 4.0,
}
LEGACY_DP = 48
ADAPTIVE_DP = 108


def draw_debug_art() -> Image.Image:
    icon = Image.open(SOURCE).convert("RGBA").resize((MASTER, MASTER), Image.LANCZOS)
    draw = ImageDraw.Draw(icon)
    draw.rounded_rectangle(PILL_BOX, radius=(PILL_BOX[3] - PILL_BOX[1]) // 2, fill=PILL_FILL)
    font = ImageFont.truetype(FONT_PATH, 96)
    draw.text(
        ((PILL_BOX[0] + PILL_BOX[2]) / 2, (PILL_BOX[1] + PILL_BOX[3]) / 2),
        "DEBUG",
        font=font,
        fill=PILL_TEXT,
        anchor="mm",
    )
    return icon


def masked(icon: Image.Image, size: int, shape: str) -> Image.Image:
    """Downscale the art and clip it to the legacy launcher shapes."""
    art = icon.resize((size, size), Image.LANCZOS)
    scale = 4
    mask = Image.new("L", (size * scale, size * scale), 0)
    draw = ImageDraw.Draw(mask)
    if shape == "circle":
        draw.ellipse((0, 0, size * scale - 1, size * scale - 1), fill=255)
    else:
        draw.rounded_rectangle(
            (0, 0, size * scale - 1, size * scale - 1), radius=size * scale * 0.22, fill=255
        )
    mask = mask.resize((size, size), Image.LANCZOS)
    art.putalpha(mask)
    return art


def main() -> None:
    icon = draw_debug_art()

    for density, factor in DENSITIES.items():
        directory = RES / f"mipmap-{density}"
        directory.mkdir(parents=True, exist_ok=True)

        legacy = round(LEGACY_DP * factor)
        masked(icon, legacy, "square").save(directory / "ic_launcher.png")
        masked(icon, legacy, "circle").save(directory / "ic_launcher_round.png")

        # Adaptive layers are 108x108dp; this bitmap is used as the background layer.
        adaptive = round(ADAPTIVE_DP * factor)
        icon.resize((adaptive, adaptive), Image.LANCZOS).save(
            directory / "ic_launcher_debug_art.png"
        )

    print(f"Wrote debug launcher icons to {RES.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
