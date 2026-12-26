"""Draws the watch app's PNGs in the Stryde palette. Run from watch-zepp/: python tools/make_assets.py

Zeus converts these to the watch's image format at build time and scales them by
screen width / designWidth (390), so they're drawn at Bip 6 size.
"""
from pathlib import Path

from PIL import Image, ImageDraw

BG = (10, 13, 12, 255)
VOLT = (196, 242, 74, 255)
SUNRISE = (255, 138, 61, 255)
EMBER = (255, 90, 54, 255)
MUTED = (125, 135, 127, 255)
SURFACE3 = (38, 48, 43, 255)
SS = 8  # supersampling, for smooth edges after the downscale


def canvas(size):
    return Image.new("RGBA", (size * SS, size * SS), (0, 0, 0, 0))


def done(img, size):
    return img.resize((size, size), Image.LANCZOS)


def icon(size=248):
    img = canvas(size)
    d = ImageDraw.Draw(img)
    s = size * SS
    d.ellipse([0, 0, s - 1, s - 1], fill=BG)
    # A goal ring three-quarters full, like the home screen, with Stryde's forward stride mark.
    pad = s * 0.17
    w = int(s * 0.085)
    d.arc([pad, pad, s - pad, s - pad], 0, 360, fill=SURFACE3, width=w)
    d.arc([pad, pad, s - pad, s - pad], -90, 180, fill=VOLT, width=w)
    cx, cy = s / 2, s / 2
    u = s * 0.075
    for i, color in enumerate([VOLT, VOLT, SUNRISE]):
        x = cx - 2.2 * u + i * 1.6 * u
        d.polygon([(x, cy - 1.6 * u), (x + 1.1 * u, cy - 1.6 * u), (x + 2.2 * u, cy), (x + 1.1 * u, cy + 1.6 * u), (x, cy + 1.6 * u), (x + 1.1 * u, cy)], fill=color)
    return done(img, size)


def flame(color, inner, size=28):
    img = canvas(size)
    d = ImageDraw.Draw(img)
    s = size * SS

    def drop(scale, fill, dy=0.0):
        cx = s / 2
        r = s * 0.30 * scale
        cy = s * 0.64 + dy
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=fill)
        d.polygon([(cx - r * 0.97, cy - r * 0.25), (cx + r * 0.97, cy - r * 0.25), (cx + r * 0.15, cy - r * 2.5), (cx - r * 0.35, cy - r * 1.4)], fill=fill)

    drop(1.0, color)
    drop(0.5, inner, dy=s * 0.06)
    return done(img, size)


def heart(size=28):
    img = canvas(size)
    d = ImageDraw.Draw(img)
    s = size * SS
    r = s * 0.24
    d.ellipse([s * 0.06, s * 0.14, s * 0.06 + 2 * r, s * 0.14 + 2 * r], fill=EMBER)
    d.ellipse([s * 0.94 - 2 * r, s * 0.14, s * 0.94, s * 0.14 + 2 * r], fill=EMBER)
    d.polygon([(s * 0.075, s * 0.44), (s * 0.925, s * 0.44), (s * 0.5, s * 0.9)], fill=EMBER)
    return done(img, size)


def main():
    root = Path(__file__).resolve().parent.parent / "assets"
    files = {
        "icon.png": icon(),
        "flame.png": flame(SUNRISE, (255, 210, 63, 255)),
        "flame_dim.png": flame(MUTED, SURFACE3),
        "heart.png": heart(),
    }
    for shape in ("common.s", "common.r"):
        out = root / shape
        out.mkdir(parents=True, exist_ok=True)
        for name, img in files.items():
            img.save(out / name)
    print("wrote", ", ".join(files), "to", root)


if __name__ == "__main__":
    main()
