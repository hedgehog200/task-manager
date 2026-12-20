"""Генерация иконок TaskTrek: PC (.ico + raw RGBA) и Android (mipmap PNG)."""
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BG = (15, 17, 21, 255)
GREEN = (47, 209, 143, 255)
GREEN_DARK = (26, 120, 82, 255)


def draw(size: int) -> Image.Image:
    s = size * 4
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # скруглённый тёмный фон
    pad = int(s * 0.06)
    r = int(s * 0.22)
    d.rounded_rectangle((pad, pad, s - pad, s - pad), radius=r, fill=BG)
    # зелёное кольцо
    ring = int(s * 0.05)
    box = (int(s * 0.24), int(s * 0.24), int(s * 0.76), int(s * 0.76))
    d.ellipse(box, outline=GREEN, width=ring)
    # галочка
    w = max(3, int(s * 0.055))
    p1 = (int(s * 0.36), int(s * 0.51))
    p2 = (int(s * 0.46), int(s * 0.62))
    p3 = (int(s * 0.65), int(s * 0.39))
    d.line([p1, p2, p3], fill=GREEN, width=w, joint="curve")
    d.ellipse((p1[0] - w // 2, p1[1] - w // 2,
               p1[0] + w // 2, p1[1] + w // 2), fill=GREEN)
    d.ellipse((p3[0] - w // 2, p3[1] - w // 2,
               p3[0] + w // 2, p3[1] + w // 2), fill=GREEN)
    return img.resize((size, size), Image.LANCZOS)


pc_assets = os.path.join(ROOT, "crates", "tasktrek-pc", "assets")
os.makedirs(pc_assets, exist_ok=True)
sizes = [16, 24, 32, 48, 64, 128, 256]
imgs = [draw(n) for n in sizes]
imgs[0].save(os.path.join(pc_assets, "icon.ico"),
             format="ICO", sizes=[(n, n) for n in sizes])
raw = draw(64).convert("RGBA").tobytes()
with open(os.path.join(pc_assets, "icon.rgba"), "wb") as f:
    f.write(raw)

res = os.path.join(ROOT, "android-app", "app", "src", "main", "res")
for folder, size in [("mipmap-mdpi", 48), ("mipmap-hdpi", 72),
                     ("mipmap-xhdpi", 96), ("mipmap-xxhdpi", 144),
                     ("mipmap-xxxhdpi", 192)]:
    path = os.path.join(res, folder)
    os.makedirs(path, exist_ok=True)
    img = draw(size)
    img.save(os.path.join(path, "ic_launcher.png"))
    # круглая версия: маска по кругу
    mask = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size * 4, size * 4), fill=255)
    base = draw(size * 4)
    base.putalpha(mask)
    base.resize((size, size), Image.LANCZOS).save(
        os.path.join(path, "ic_launcher_round.png"))

print("icons written")
