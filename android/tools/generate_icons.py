#!/usr/bin/env python3
"""Generate API19-compatible launcher PNGs and the Chinese TV banner.

Requires Pillow. --font selects a local font with Chinese glyphs; the font itself
is never copied into the repository or APK. PNGs are committed, so ordinary APK
builds do not require Pillow or this font.
"""
import argparse
import pathlib

from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parents[1]
ART = ROOT.parent / "branding"
NAVY = "#102537"
MINT = "#8FE3CF"
WHITE = "#F5FBFA"
AMBER = "#FFBE69"
SCALE = 4


def icon():
    """Editable master artwork, drawn at 4x then downsampled for small screens."""
    image = Image.new("RGBA", (256 * SCALE, 256 * SCALE))
    draw = ImageDraw.Draw(image)

    def box(bounds, radius, color):
        draw.rounded_rectangle(
            tuple(int(v * SCALE) for v in bounds),
            radius=int(radius * SCALE), fill=color)

    def line(points, width, color):
        draw.line([(x * SCALE, y * SCALE) for x, y in points],
                  fill=color, width=width * SCALE, joint="curve")
        r = width / 2
        for x, y in (points[0], points[-1]):
            draw.ellipse(((x-r)*SCALE, (y-r)*SCALE,
                          (x+r)*SCALE, (y+r)*SCALE), fill=color)

    box((6, 6, 250, 250), 54, NAVY)
    # The antenna and stand remain visible at the 48 px launcher size.
    line([(99, 53), (128, 75), (157, 53)], 10, MINT)
    box((40, 73, 216, 194), 28, MINT)
    box((52, 85, 204, 181), 18, NAVY)
    line([(128, 193), (128, 211)], 10, MINT)
    line([(101, 214), (155, 214)], 10, MINT)
    draw.polygon([(112*SCALE, 107*SCALE), (112*SCALE, 160*SCALE),
                  (155*SCALE, 133.5*SCALE)], fill=WHITE)
    draw.ellipse((181*SCALE, 97*SCALE, 192*SCALE, 108*SCALE),
                 fill=AMBER)
    return image


def banner(master, font_path):
    image = Image.new("RGB", (320*SCALE, 180*SCALE), NAVY)
    draw = ImageDraw.Draw(image)
    # A quiet mint accent and ample margins stay readable from the sofa.
    draw.rounded_rectangle((22*SCALE, 30*SCALE, 25*SCALE, 150*SCALE),
                           radius=SCALE, fill=MINT)
    mark = master.resize((98*SCALE, 98*SCALE), Image.Resampling.LANCZOS)
    image.paste(mark, (33*SCALE, 40*SCALE), mark)
    title = ImageFont.truetype(str(font_path), 42*SCALE)
    subtitle = ImageFont.truetype(str(font_path), 13*SCALE)
    draw.text((143*SCALE, 56*SCALE), "看电视", font=title, fill=WHITE,
              anchor="lt")
    draw.text((146*SCALE, 113*SCALE), "公共频道 · 随心看",
              font=subtitle, fill=MINT, anchor="lt")
    return image.resize((320, 180), Image.Resampling.LANCZOS)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--font", type=pathlib.Path,
        default=pathlib.Path("/System/Library/Fonts/STHeiti Medium.ttc"))
    args = parser.parse_args()
    if not args.font.is_file():
        parser.error("Use --font to specify a Chinese font, e.g. Noto Sans CJK.")
    ART.mkdir(exist_ok=True)
    master = icon()
    for density, size in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96),
                          ("xxhdpi", 144), ("xxxhdpi", 192)):
        output = ROOT / "res" / ("mipmap-" + density)
        output.mkdir(exist_ok=True)
        master.resize((size, size), Image.Resampling.LANCZOS).save(
            output / "ic_launcher.png", optimize=True)
    master.resize((512, 512), Image.Resampling.LANCZOS).save(
        ART / "app-icon.png", optimize=True)
    tv_banner = banner(master, args.font)
    output = ROOT / "res" / "drawable-xhdpi"
    output.mkdir(exist_ok=True)
    tv_banner.save(output / "tv_banner.png", optimize=True)
    preview = Image.new("RGB", (640, 240), "#0B1422")
    mark = master.resize((180, 180), Image.Resampling.LANCZOS)
    preview.paste(mark, (40, 30), mark)
    preview.paste(tv_banner, (280, 30))
    preview.save(ART / "preview.png", optimize=True)
    print("Generated launcher icons, 320x180 TV banner and branding previews.")


if __name__ == "__main__":
    main()
