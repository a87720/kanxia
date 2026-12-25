#!/usr/bin/env python3
"""生成 app 图标：纯色双色——黄底 #FFD800 + 近黑 #1A1A1A
丸子头人物捧着打开的书极简剪影，细节线用底色黄镂空。
白剪影在黄底上对比太弱，故剪影用近黑，仍严格两种颜色
（抗锯齿边缘除外）。剪影整体缩小（PNG 约占宽
63%；自适应图标矢量图缩放 0.68，可见区内约占宽 67%）。
输出各密度 ic_launcher.png（与 adaptive icon 向量图同款）
和 512px 源图 tools/ic_launcher_source.png 备查。"""
import os
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..", "res")
SIZES = {"mipmap-mdpi": 48, "mipmap-hdpi": 72, "mipmap-xhdpi": 96,
         "mipmap-xxhdpi": 144, "mipmap-xxxhdpi": 192}
YELLOW = (255, 216, 0)    # #FFD800
BLACK = (26, 26, 26)      # #1A1A1A
SCALE = 1.03  # PNG 剪影约占宽 63%（与自适应图标可见区占比一致）


def bezier(p0, p1, p2, p3, steps=24):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        mt = 1 - t
        x = (mt ** 3 * p0[0] + 3 * mt * mt * t * p1[0]
             + 3 * mt * t * t * p2[0] + t ** 3 * p3[0])
        y = (mt ** 3 * p0[1] + 3 * mt * mt * t * p1[1]
             + 3 * mt * t * t * p2[1] + t ** 3 * p3[1])
        pts.append((x, y))
    return pts


def draw(size):
    ss = 4  # 超采样抗锯齿
    n = size * ss
    img = Image.new("RGB", (n, n), YELLOW)
    d = ImageDraw.Draw(img)
    k = n / 108.0

    def tx(x):
        return (54 + (x - 54) * SCALE) * k

    def ty(y):
        return (54 + (y - 54) * SCALE) * k

    def pts(coords):
        return [(tx(x), ty(y)) for x, y in coords]

    def circle(cx, cy, r, fill, outline=None, width=1):
        d.ellipse([tx(cx - r), ty(cy - r),
                   tx(cx + r), ty(cy + r)],
                  fill=fill, outline=outline, width=width)

    def curve(p0, p1, p2, p3, fill, width):
        d.line(pts(bezier(p0, p1, p2, p3)), fill=fill,
               width=max(1, int(width * SCALE * k)), joint="curve")

    # 丸子头 + 头
    circle(54, 26.1, 7.7, BLACK)
    circle(54, 43.2, 13.0, BLACK)
    # 打开的书（贝塞尔边采样成多边形，与向量图同几何）
    book = []
    book += bezier((54, 66.6), (45.9, 62.1), (34.2, 60.3), (23.4, 61.2))
    book += [(23.4, 84.6)]
    book += bezier((23.4, 84.6), (34.2, 83.7), (45.9, 85.5), (54, 89.1))
    book += bezier((54, 89.1), (62.1, 85.5), (73.8, 83.7), (84.6, 84.6))
    book += [(84.6, 61.2)]
    book += bezier((84.6, 61.2), (73.8, 60.3), (62.1, 62.1), (54, 66.6))
    d.polygon(pts(book), fill=BLACK)
    # 两侧手（黄描边与书页分开）
    circle(23.4, 73.8, 4.9, BLACK, outline=YELLOW,
           width=max(1, int(2.2 * SCALE * k)))
    circle(84.6, 73.8, 4.9, BLACK, outline=YELLOW,
           width=max(1, int(2.2 * SCALE * k)))
    # 书脊 + 页上文字行（底色黄镂空线）
    d.line(pts([(54, 67.5), (54, 88.2)]), fill=YELLOW,
           width=max(1, int(2.7 * SCALE * k)))
    curve((30.6, 69.3), (36, 68.9), (41.4, 69.8), (46.8, 71.6),
          YELLOW, 2.7)
    curve((30.6, 76.5), (36, 76.1), (41.4, 77.0), (46.8, 78.8),
          YELLOW, 2.7)
    curve((61.2, 71.6), (66.6, 69.8), (72, 68.9), (77.4, 69.3),
          YELLOW, 2.7)
    curve((61.2, 78.8), (66.6, 77.0), (72, 76.1), (77.4, 76.5),
          YELLOW, 2.7)
    return img.resize((size, size), Image.LANCZOS)


for folder, size in SIZES.items():
    out_dir = os.path.join(ROOT, folder)
    os.makedirs(out_dir, exist_ok=True)
    path = os.path.join(out_dir, "ic_launcher.png")
    draw(size).save(path)
    print(path, size)

source = os.path.join(HERE, "ic_launcher_source.png")
draw(512).save(source)
print(source, 512)
