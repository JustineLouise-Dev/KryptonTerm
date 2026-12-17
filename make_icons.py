# Generates launcher icons from the supplied logo image.
import sys, os
from collections import deque
from PIL import Image, ImageFilter, ImageDraw

src = Image.open(sys.argv[1]).convert("RGB")
W, H = src.size

# 1. Make the pure-black area outside the rounded square transparent (flood fill from corners).
px = src.load()
alpha = Image.new("L", (W, H), 255)
ap = alpha.load()
seen = bytearray(W * H)
q = deque()
for s in ((0, 0), (W - 1, 0), (0, H - 1), (W - 1, H - 1)):
    q.append(s)
while q:
    x, y = q.popleft()
    if x < 0 or y < 0 or x >= W or y >= H or seen[y * W + x]:
        continue
    r, g, b = px[x, y]
    if r > 14 or g > 14 or b > 14:
        continue
    seen[y * W + x] = 1
    ap[x, y] = 0
    q.extend(((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)))
alpha = alpha.filter(ImageFilter.GaussianBlur(1.2))
logo = src.convert("RGBA")
logo.putalpha(alpha)
logo = logo.crop(logo.getbbox())
side = max(logo.size)
sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
sq.paste(logo, ((side - logo.width) // 2, (side - logo.height) // 2))
logo = sq
print("cropped logo", logo.size)

res = "app/res"
def save(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, optimize=True)

# 2. Legacy launcher icons, round icons and adaptive foreground
legacy = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
for d, px_ in legacy.items():
    save(logo.resize((px_, px_), Image.LANCZOS), f"{res}/mipmap-{d}/ic_launcher.png")
    # round: black disc with the logo inside it
    S = px_ * 4
    disc = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(disc).ellipse((0, 0, S - 1, S - 1), fill=(9, 6, 15, 255))
    inner = int(S * 0.74)
    disc.alpha_composite(logo.resize((inner, inner), Image.LANCZOS), ((S - inner) // 2, (S - inner) // 2))
    save(disc.resize((px_, px_), Image.LANCZOS), f"{res}/mipmap-{d}/ic_launcher_round.png")
    # adaptive foreground: 108dp canvas, logo inside the 72dp safe zone
    c = int(px_ * 108 / 48)
    fg = Image.new("RGBA", (c, c), (0, 0, 0, 0))
    inner = int(c * 72 / 108)
    fg.alpha_composite(logo.resize((inner, inner), Image.LANCZOS), ((c - inner) // 2, (c - inner) // 2))
    save(fg, f"{res}/mipmap-{d}/ic_launcher_foreground.png")
