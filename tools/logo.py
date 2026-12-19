"""Draws the CobbleBoosters logo as 64 x 64 pixel art and writes it scaled up (nearest neighbour):
branding/logo.png (512 x 512, CurseForge / Modrinth) and the mod icon (128 x 128).

    python tools/logo.py
"""
from pathlib import Path
from PIL import Image, ImageDraw

N = 64
ROOT = Path(__file__).resolve().parent.parent


def lerp(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(len(a)))


def draw():
    im = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    # Background: a rounded tile, deep blue at the top to purple at the bottom.
    for y in range(N):
        c = lerp((34, 52, 120), (92, 38, 118), y / (N - 1))
        d.line([(0, y), (N - 1, y)], fill=c + (255,))
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, N - 1, N - 1], radius=10, fill=255)
    im.putalpha(mask)
    d = ImageDraw.Draw(im)
    # A soft glow behind the cards.
    glow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for r in range(28, 0, -2):
        gd.ellipse([32 - r, 24 - r, 32 + r, 24 + r], fill=(255, 210, 140, round(10 + (28 - r) * 1.6)))
    im.alpha_composite(glow)
    d = ImageDraw.Draw(im)

    def card(x, y, frame, art_top, art_bottom, emblem=None, shine=False, d=d):
        w, h = 20, 28
        d.rectangle([x + 1, y + 1, x + w, y + h], fill=(20, 16, 40, 200))  # shadow
        d.rectangle([x, y, x + w - 1, y + h - 1], fill=frame)
        d.rectangle([x + 1, y + 1, x + w - 2, y + h - 2], outline=lerp(frame, (255, 255, 255), 0.45))
        # Name bar, art window, text lines.
        d.rectangle([x + 3, y + 3, x + w - 4, y + 4], fill=(40, 40, 56))
        for yy in range(y + 6, y + 17):
            d.line([(x + 3, yy), (x + w - 4, yy)], fill=lerp(art_top, art_bottom, (yy - y - 6) / 10))
        d.rectangle([x + 3, y + 19, x + w - 4, y + h - 4], fill=(48, 50, 66))
        d.line([(x + 4, y + 21), (x + w - 7, y + 21)], fill=(170, 175, 190))
        d.line([(x + 4, y + 23), (x + w - 9, y + 23)], fill=(130, 135, 150))
        if shine:
            for i in range(-2, 12):
                for t in (0, 1):
                    xx, yy = x + 4 + i + t, y + 16 - i
                    if x + 3 <= xx <= x + w - 4 and y + 6 <= yy <= y + 16:
                        d.point((xx, yy), fill=(255, 255, 255, 120))
        if emblem:
            emblem(x + w // 2 - 1, y + 11, d)

    def star(cx, cy, d=d, c=(255, 244, 170), edge=(255, 190, 60)):
        pts = [(0, -4), (1, -1), (4, -1), (2, 1), (3, 4), (0, 2), (-3, 4), (-2, 1), (-4, -1), (-1, -1)]
        d.polygon([(cx + x, cy + y) for x, y in pts], fill=c, outline=edge)

    # Three cards rising out of the pack: blue and gold either side, the holo one in front.
    card(7, 11, (70, 130, 220), (120, 200, 255), (40, 90, 170))
    card(37, 11, (230, 170, 50), (255, 230, 140), (200, 120, 40))
    card(22, 5, (225, 70, 140), (140, 230, 255), (230, 120, 255), emblem=star, shine=True, d=d)
    # The booster pack, torn open at the top.
    px, py, pw, ph = 14, 35, 36, 25
    for x in range(px, px + pw):
        t = (x - px) / (pw - 1)
        d.line([(x, py), (x, py + ph)], fill=lerp((230, 60, 70), (250, 140, 60), t))
    tear = [(px, py)] + [(px + i * 3, py + (2 if i % 2 else 0)) for i in range(pw // 3 + 1)] + [(px + pw, py)]
    d.polygon(tear + [(px + pw, py - 1), (px, py - 1)], fill=(0, 0, 0, 0))
    for i in range(pw // 3):
        d.line([(px + i * 3, py + (2 if i % 2 else 0)), (px + i * 3 + 3, py + (0 if i % 2 else 2))], fill=(255, 235, 200))
    d.rectangle([px, py + ph - 3, px + pw - 1, py + ph], fill=(170, 40, 60))
    d.rectangle([px, py, px + pw - 1, py + ph], outline=(120, 20, 40))
    # A shine stripe and a big four-point sparkle on the wrapper.
    for i in range(ph):
        for t in range(3):
            xx = px + 4 + i + t
            if xx < px + pw - 1:
                d.point((xx, py + ph - i), fill=(255, 200, 150))
    cx, cy = px + pw // 2, py + 12
    d.polygon([(cx, cy - 7), (cx + 2, cy - 2), (cx + 7, cy), (cx + 2, cy + 2), (cx, cy + 7), (cx - 2, cy + 2), (cx - 7, cy), (cx - 2, cy - 2)],
              fill=(255, 252, 235), outline=(150, 30, 50))
    # Sparkles.
    for sx, sy, s in ((6, 8, 2), (56, 6, 2), (55, 30, 1), (8, 30, 1), (46, 2, 1), (4, 50, 1), (58, 50, 2)):
        d.line([(sx - s, sy), (sx + s, sy)], fill=(255, 255, 230))
        d.line([(sx, sy - s), (sx, sy + s)], fill=(255, 255, 230))
    return im


def main():
    im = draw()
    out = ROOT / "branding"
    out.mkdir(exist_ok=True)
    im.resize((512, 512), Image.NEAREST).save(out / "logo.png")
    icon = ROOT / "src/main/resources/assets/cobbleboosters/icon.png"
    im.resize((128, 128), Image.NEAREST).save(icon)
    print("wrote", out / "logo.png", "and", icon)


if __name__ == "__main__":
    main()
