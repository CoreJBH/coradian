#!/usr/bin/env python3
"""Generate Coradian's legacy launcher PNGs from the final icon artwork.

Source: downloads/corevault-icon-final.png — the dual-layer cyan card mark on
the #0B1017 field. The adaptive icon on API 26+ is the vector pair in
res/drawable (ic_launcher_background + ic_launcher_foreground); these PNGs are
only for launchers that still read mipmap/ic_launcher.png (and the round
variant), so they are cut straight from the same art and never redrawn.

Outputs
    app/src/main/res/mipmap-*/ic_launcher.png        48/72/96/144/192
    app/src/main/res/mipmap-*/ic_launcher_round.png  same sizes, circular mask
    docs/icon.png                                    512px preview
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"
SOURCE = ROOT.parent.parent / "downloads" / "corevault-icon-final.png"

DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

SS = 4  # supersampling for the round mask only


def square(source: Image.Image, px: int) -> Image.Image:
    return source.convert("RGBA").resize((px, px), Image.LANCZOS)


def round_icon(source: Image.Image, px: int) -> Image.Image:
    art = source.convert("RGBA").resize((px * SS, px * SS), Image.LANCZOS)
    mask = Image.new("L", (px * SS, px * SS), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, px * SS - 1, px * SS - 1], fill=255)
    art.putalpha(mask)
    return art.resize((px, px), Image.LANCZOS)


def save(image: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, "PNG")
    print(f"{path.relative_to(ROOT)}  {image.size[0]}x{image.size[1]}")


def main() -> None:
    if not SOURCE.is_file():
        raise SystemExit(f"source artwork missing: {SOURCE}")
    source = Image.open(SOURCE).convert("RGBA")

    for density, px in DENSITIES.items():
        save(square(source, px), RES / f"mipmap-{density}" / "ic_launcher.png")
        save(round_icon(source, px), RES / f"mipmap-{density}" / "ic_launcher_round.png")

    save(square(source, 512), ROOT / "docs" / "icon.png")


if __name__ == "__main__":
    main()
