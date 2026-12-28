#!/usr/bin/env python3
"""Render NexMem icon PNGs (preview + legacy mipmaps) from the same geometry
as art/icon.svg and the adaptive-icon vector drawables. Supersampled 4x."""
import os
from PIL import Image, ImageDraw

BG = (10, 17, 32, 255)        # #0A1120
BLUE = (46, 155, 255, 255)    # #2E9BFF
PULSE = (234, 245, 255, 255)  # #EAF5FF
SS = 4  # supersample factor


def draw_mark(d, s):
    """Draw chip+pulse in a 108-unit space scaled by s."""
    def P(x, y):
        return (x * s, y * s)
    pin_w = max(1, round(5 * s))
    for c in (44, 54, 64):
        d.line([P(c, 27), P(c, 33)], fill=BLUE, width=pin_w)
        d.line([P(c, 75), P(c, 81)], fill=BLUE, width=pin_w)
        d.line([P(27, c), P(33, c)], fill=BLUE, width=pin_w)
        d.line([P(75, c), P(81, c)], fill=BLUE, width=pin_w)
    for (x, y) in [(44, 27), (54, 27), (64, 27), (44, 81), (54, 81), (64, 81),
                   (27, 44), (27, 54), (27, 64), (81, 44), (81, 54), (81, 64)]:
        r = pin_w / 2
        d.ellipse([x * s - r, y * s - r, x * s + r, y * s + r], fill=BLUE)
    d.rounded_rectangle([34 * s, 34 * s, 74 * s, 74 * s], radius=10 * s,
                        outline=BLUE, width=max(1, round(6 * s)))
    pts = [P(44, 54), P(50, 54), P(52.5, 46.5), P(56.5, 61.5), P(59, 54), P(65, 54)]
    d.line(pts, fill=PULSE, width=max(1, round(5 * s)), joint="curve")
    for (x, y) in [pts[0], pts[-1]]:
        r = 2.5 * s
        d.ellipse([x - r, y - r, x + r, y + r], fill=PULSE)


def render(size, shape="square"):
    big = size * SS
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if shape == "circle":
        d.ellipse([0, 0, big, big], fill=BG)
    elif shape == "rounded":
        d.rounded_rectangle([0, 0, big, big], radius=big * 0.22, fill=BG)
    else:
        d.rectangle([0, 0, big, big], fill=BG)
    draw_mark(d, big / 108)
    return img.resize((size, size), Image.LANCZOS)


def main():
    root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
    res = os.path.join(root, "app/src/main/res")
    for density, px in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96),
                        ("xxhdpi", 144), ("xxxhdpi", 192)]:
        folder = os.path.join(res, f"mipmap-{density}")
        os.makedirs(folder, exist_ok=True)
        render(px, "square").save(os.path.join(folder, "ic_launcher.png"))
        render(px, "circle").save(os.path.join(folder, "ic_launcher_round.png"))
        print(density, px)
    preview = os.path.expanduser("~/workspace/your_files/NexMem-icon-preview.png")
    render(512, "rounded").save(preview)
    print("preview", preview)


if __name__ == "__main__":
    main()
