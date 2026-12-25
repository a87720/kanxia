#!/usr/bin/env python3
"""生成「看下」启动封面：提取用户手写两字，清洗美化、等大水平对齐，
置于图标剪影上方，透明底前景图（底色由主题 #FFD800 提供）。
同时输出各密度 drawable 与一张手机比例预览图。"""
from PIL import Image, ImageFilter
import numpy as np
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
# 手写「看下」原图路径：用环境变量传入，如 KANXIA_TEXT_IMG=/path/to/handwriting.jpg
SRC_TEXT = os.environ.get("KANXIA_TEXT_IMG", "")
SRC_ICON = os.path.join(ROOT, "tools/ic_launcher_source.png")
INK = (26, 26, 26)          # #1A1A1A，与图标剪影同色
YELLOW = (255, 216, 0)      # #FFD800


def extract_char(mask, x0, x1):
    """按列范围切单个字，返回紧贴笔画的 alpha 图。"""
    sub = mask[:, x0:x1]
    ys, xs = np.where(sub > 40)
    crop = sub[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
    return Image.fromarray(crop, "L")


def beautify(alpha, box=440):
    """去噪、平滑、略加粗成毛笔感，并归一到 box×box（两字等大）。"""
    # 软阈值去 JPEG 噪点，保留笔画边缘
    a = np.asarray(alpha).astype(np.float32)
    a = np.clip((a - 70) * 255.0 / 110.0, 0, 255).astype(np.uint8)
    img = Image.fromarray(a, "L")
    # 放大后模糊+对比，边缘变顺滑；MaxFilter 略加粗笔画
    img = img.resize((img.width * 3, img.height * 3), Image.LANCZOS)
    img = img.filter(ImageFilter.MaxFilter(11))
    img = img.filter(ImageFilter.GaussianBlur(5))
    a = np.asarray(img).astype(np.float32)
    a = np.clip((a - 60) * 255.0 / 140.0, 0, 255).astype(np.uint8)
    img = Image.fromarray(a, "L")
    # 两字统一缩放到同一外框（宽高都一致 => 大小统一、上下水平对齐）
    img = img.resize((box, box), Image.LANCZOS)
    out = Image.new("RGBA", (box, box), INK + (0,))
    out.putalpha(img)
    return out


def icon_rgba(width):
    """图标源图黄底转透明，黑剪影保留，黄色镂空线透出底色。"""
    im = Image.open(SRC_ICON).convert("RGB")
    arr = np.asarray(im).astype(np.int16)
    # 与黄底的距离 -> alpha（黄处透明，黑处不透明，边缘过渡）
    dist = np.abs(arr - np.array(YELLOW)).sum(axis=2)
    alpha = np.clip(dist * 255.0 / 420.0, 0, 255).astype(np.uint8)
    ys, xs = np.where(alpha > 40)
    alpha = alpha[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
    h = round(width * alpha.shape[0] / alpha.shape[1])
    a = Image.fromarray(alpha, "L").resize((width, h), Image.LANCZOS)
    out = Image.new("RGBA", (width, h), INK + (0,))
    out.putalpha(a)
    return out


def main():
    gray = np.asarray(Image.open(SRC_TEXT).convert("L")).astype(np.int16)
    mask = np.clip(255 - gray, 0, 255).astype(np.uint8)  # 黑笔画=高 alpha
    # 两字列范围（投影实测：看 102-413，下 465-795）
    kan = beautify(extract_char(mask, 0, 440))
    xia = beautify(extract_char(mask, 440, mask.shape[1]))

    # 前景画布 1200×1480：字在上（两字同框同高、顶底齐平），图标在下
    W, H = 1200, 1480
    fg = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gap = 70
    total_w = kan.width * 2 + gap
    x = (W - total_w) // 2
    y_text = 40
    fg.alpha_composite(kan, (x, y_text))
    fg.alpha_composite(xia, (x + kan.width + gap, y_text))
    icon = icon_rgba(780)
    fg.alpha_composite(icon, ((W - icon.width) // 2, y_text + kan.height + 150))

    # 各密度：显示宽 300dp
    for name, scale in [("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2),
                        ("xxhdpi", 3), ("xxxhdpi", 4)]:
        w = int(300 * scale)
        h = round(w * H / W)
        d = os.path.join(ROOT, "res", "drawable-" + name)
        os.makedirs(d, exist_ok=True)
        fg.resize((w, h), Image.LANCZOS).save(
            os.path.join(d, "splash_foreground.png"))

    # 手机比例预览（1080×2400，黄底，前景居中宽 82%）
    prev = Image.new("RGB", (1080, 2400), YELLOW)
    pw = int(1080 * 0.82)
    ph = round(pw * H / W)
    prev.paste(fg.resize((pw, ph), Image.LANCZOS),
               ((1080 - pw) // 2, (2400 - ph) // 2), fg.resize((pw, ph), Image.LANCZOS))
    out_prev = os.path.join(ROOT, "docs", "splash-preview.png")
    os.makedirs(os.path.dirname(out_prev), exist_ok=True)
    prev.save(out_prev)
    fg.save(os.path.join(ROOT, "tools", "splash_foreground_master.png"))
    print("preview:", out_prev, prev.size)
    print("char box:", kan.size, "same for both; text top y =", y_text)


if __name__ == "__main__":
    main()
