"""生成 LiRadio 的启动图标与封面图（红色 LiRadio 字母）。"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"
FONT_PATH = Path("C:/Windows/Fonts/arialbd.ttf")
FONT_CN_PATH = Path("C:/Windows/Fonts/msyhbd.ttc")
RED = (211, 47, 47, 255)
BG = (255, 248, 246, 255)

DENSITIES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def load_font(size: int, chinese: bool = False):
    path = FONT_CN_PATH if chinese and FONT_CN_PATH.exists() else FONT_PATH
    if path.exists():
        return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def fit_text(draw, text, font_path, max_width, start_size, min_size=8):
    size = start_size
    while size > min_size:
        font = load_font(size)
        box = draw.textbbox((0, 0), text, font=font)
        if box[2] - box[0] <= max_width:
            return font
        size -= 1
    return load_font(min_size)


def draw_mark(canvas, text_box, text="LiRadio"):
    draw = ImageDraw.Draw(canvas)
    x0, y0, x1, y1 = text_box
    width = x1 - x0
    font = fit_text(draw, text, FONT_PATH, int(width * 0.92), int((y1 - y0) * 0.42))
    box = draw.textbbox((0, 0), text, font=font)
    tw, th = box[2] - box[0], box[3] - box[1]
    draw.text(
        ((x0 + x1 - tw) / 2 - box[0], (y0 + y1 - th) / 2 - box[1]),
        text,
        font=font,
        fill=RED,
    )


for folder, size in DENSITIES.items():
    target = RES / folder
    target.mkdir(parents=True, exist_ok=True)

    square = Image.new("RGBA", (size, size), BG)
    draw_mark(square, (0, 0, size, size))
    square.save(target / "ic_launcher.png")

    # 圆形图标：内容限制在直径 66% 的安全区内
    circle = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
    bg = Image.new("RGBA", (size, size), BG)
    circle.paste(bg, (0, 0), mask)
    draw_mark(circle, (int(size * 0.17), int(size * 0.17), int(size * 0.83), int(size * 0.83)), "LiRadio")
    circle.putalpha(mask)
    circle.save(target / "ic_launcher_round.png")

# 封面大图（用于预览页）
cover = Image.new("RGBA", (1200, 800), BG)
draw_mark(cover, (100, 250, 1100, 550), "LiRadio")
ImageDraw.Draw(cover).text(
    (600, 590), "调频 · 调幅 · 离线也能听", font=load_font(30, chinese=True), fill=(138, 106, 106, 255), anchor="mm"
)
cover.convert("RGB").save(ROOT / "preview" / "liradio-cover.jpg", quality=92)

print("icons generated")
