#!/usr/bin/env python3
"""Render Coradian's launcher icons from the mark's geometry.

The mark is two rounded cards on a dark field: a `#168296` card behind, a
`#00D8EB` card in front, with the gap between them cut out of the back card. In
v1.1.0 the artwork is unchanged but the whole mark is drawn at 82% inside the
108dp adaptive canvas, so on a home screen it reads at the same weight as
PocketCore and ZeroWallet instead of looking oversized.

This script is the source of truth for the legacy `mipmap-*/ic_launcher.png`
files (launchers that do not read adaptive icons). The adaptive icon itself is
the vector pair in `app/src/main/res/drawable/`, which carries the same 82%
group scale; if the artwork changes, change both.

Outputs
    app/src/main/res/mipmap-*/ic_launcher.png        48/72/96/144/192
    app/src/main/res/mipmap-*/ic_launcher_round.png  same sizes, circular mask
    docs/icon.png                                    512px preview
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"

DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

GRID = 108.0
SCALE = 0.82
SS = 4

FIELD = (0x0B, 0x10, 0x17, 255)
BACK = (0x16, 0x82, 0x96, 255)
FRONT = (0x00, 0xD8, 0xEB, 255)

# Same rectangles as res/drawable/ic_launcher_foreground.xml, in 108dp units.
BACK_CARD = (30.0, 25.0, 70.0, 75.0, 6.0)
GAP_CARD = (35.8, 30.8, 80.2, 85.2, 7.0)
FRONT_CARD = (38.0, 33.0, 78.0, 83.0, 6.0)


def scaled(rect, px_scale, offset):
    x0, y0, x1, y1, r = rect
    cx = cy = GRID / 2.0
    x0 = cx + (x0 - cx) * SCALE
    x1 = cx + (x1 - cx) * SCALE
    y0 = cy + (y0 - cy) * SCALE
    y1 = cy + (y1 - cy) * SCALE
    return [
        (offset + x0 * px_scale, offset + y0 * px_scale),
        (offset + x1 * px_scale, offset + y1 * px_scale),
        max(1.0, r * SCALE * px_scale),
    ]


def draw_mark(px: int) -> Image.Image:
    """One square icon at `px`, drawn at 4x and downsampled."""
    big = px * SS
    scale = big / GRID
    image = Image.new("RGBA", (big, big), FIELD)
    draw = ImageDraw.Draw(image)
    for rect, color in ((BACK_CARD, BACK), (GAP_CARD, FIELD), (FRONT_CARD, FRONT)):
        (x0, y0), (x1, y1), radius = scaled(rect, scale, 0.0)
        draw.rounded_rectangle([x0, y0, x1, y1], radius=radius, fill=color)
    return image.resize((px, px), Image.LANCZOS)


def round_icon(square: Image.Image) -> Image.Image:
    px = square.size[0]
    art = square.resize((px * SS, px * SS), Image.LANCZOS)
    mask = Image.new("L", (px * SS, px * SS), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, px * SS - 1, px * SS - 1], fill=255)
    art.putalpha(mask)
    return art.resize((px, px), Image.LANCZOS)


def save(image: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, "PNG")
    print(f"{path.relative_to(ROOT)}  {image.size[0]}x{image.size[1]}")


def main() -> None:
    for density, px in DENSITIES.items():
        square = draw_mark(px)
        save(square, RES / f"mipmap-{density}" / "ic_launcher.png")
        save(round_icon(square), RES / f"mipmap-{density}" / "ic_launcher_round.png")
    save(draw_mark(512), ROOT / "docs" / "icon.png")


if __name__ == "__main__":
    main()
