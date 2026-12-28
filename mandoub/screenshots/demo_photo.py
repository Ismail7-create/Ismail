#!/usr/bin/env python3
"""Makes the sample photo used by the screenshot harness: a printed delivery
note (بوليصة) lying on a desk, shot slightly crooked, the way a rep's phone
photo would look. Only the screenshots use it; it is never in the APK.

    python3 screenshots/demo_photo.py /tmp/mandoub-shots/photos/demo.jpg
"""
import os
import random
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

from PIL import features

if features.check("raqm"):
    # Pillow with libraqm does Arabic shaping and bidi itself: hand it the raw
    # string. Reshaping first would reverse it twice.
    def ar(t):
        return t
else:
    try:
        import arabic_reshaper
        from bidi.algorithm import get_display

        def ar(t):
            return get_display(arabic_reshaper.reshape(t))
    except Exception:  # shaping is only cosmetic
        def ar(t):
            return t

FONT_DIR = "/usr/share/fonts/truetype/noto"
F_REG = os.path.join(FONT_DIR, "NotoSansArabic-Regular.ttf")
F_BOLD = os.path.join(FONT_DIR, "NotoSansArabic-Bold.ttf")
F_LATIN = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/mandoub-shots/photos/demo.jpg"

CANVAS = (1200, 1600)
PAPER = (880, 1220)
GREEN = (15, 123, 90)
INK = (26, 33, 38)
SOFT = (108, 120, 128)
LINE = (214, 220, 224)


def font(path, size):
    try:
        return ImageFont.truetype(path, size)
    except Exception:
        return ImageFont.load_default()


def draw_paper():
    W, H = PAPER
    paper = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(paper)
    d.rounded_rectangle([0, 0, W - 1, H - 1], radius=6, fill=(255, 255, 255, 255))

    # header band
    d.rectangle([0, 0, W, 130], fill=GREEN)
    d.text((44, 30), "My Way", font=font(F_LATIN, 44), fill=(255, 255, 255))
    d.text((W - 44, 26), ar("بوليصة توصيل"), font=font(F_BOLD, 40),
           fill=(255, 255, 255), anchor="ra")
    d.text((W - 44, 80), ar("قسم التوزيع - فرع القاهرة"), font=font(F_REG, 22),
           fill=(212, 238, 228), anchor="ra")

    # waybill number and date
    d.text((W - 44, 156), ar("رقم البوليصة"), font=font(F_REG, 22), fill=SOFT, anchor="ra")
    d.text((W - 44, 186), "45231", font=font(F_LATIN, 52), fill=INK, anchor="ra")
    d.text((44, 156), ar("التاريخ"), font=font(F_REG, 22), fill=SOFT, anchor="la")
    d.text((44, 190), "28 / 12 / 2026", font=font(F_LATIN, 28), fill=INK, anchor="la")

    d.line([44, 282, W - 44, 282], fill=LINE, width=2)

    rows = [
        ("اسم العميل", "أحمد سيد محمد"),
        ("الهاتف", "010 2345 6789"),
        ("العنوان", "شبين القناطر - شارع بورسعيد - عمارة 12"),
        ("المندوب", "إسماعيل أحمد"),
    ]
    y = 306
    for label, value in rows:
        d.text((W - 44, y), ar(label), font=font(F_REG, 22), fill=SOFT, anchor="ra")
        d.text((W - 44, y + 30), ar(value), font=font(F_BOLD, 27), fill=INK, anchor="ra")
        y += 92

    d.line([44, 694, W - 44, 694], fill=LINE, width=2)

    d.text((W - 44, 716), ar("الأصناف"), font=font(F_BOLD, 25), fill=GREEN, anchor="ra")
    d.text((W - 44, 758), ar("الوصف"), font=font(F_REG, 21), fill=SOFT, anchor="ra")
    d.text((340, 758), ar("الكمية"), font=font(F_REG, 21), fill=SOFT, anchor="ra")
    d.text((178, 758), ar("الإجمالي"), font=font(F_REG, 21), fill=SOFT, anchor="ra")
    d.line([44, 790, W - 44, 790], fill=LINE, width=1)

    d.text((W - 44, 806), ar("كرتونة ملابس - 3 قطع"), font=font(F_REG, 25), fill=INK, anchor="ra")
    d.text((340, 806), "1", font=font(F_LATIN, 24), fill=INK, anchor="ra")
    d.text((178, 806), "1,950.00", font=font(F_LATIN, 24), fill=INK, anchor="ra")
    d.line([44, 858, W - 44, 858], fill=LINE, width=1)

    d.text((W - 44, 874), ar("الإجمالي المستحق"), font=font(F_BOLD, 26), fill=SOFT, anchor="ra")
    d.text((W - 150, 912), "1,950.00", font=font(F_LATIN, 46), fill=GREEN, anchor="ra")
    d.text((W - 44, 932), ar("ج.م"), font=font(F_REG, 24), fill=GREEN, anchor="ra")
    d.text((44, 926), ar("الدفع: كاش"), font=font(F_REG, 25), fill=INK, anchor="la")

    d.line([44, 1000, W - 44, 1000], fill=LINE, width=2)

    # barcode
    by = 1024
    x = 44
    random.seed(7)
    while x < W - 140:
        w = random.choice([2, 3, 5, 7])
        if random.random() > 0.45:
            d.rectangle([x, by, x + w, by + 86], fill=INK)
        x += w + random.choice([2, 3, 4])
    d.text((W - 44, by + 92), "MNDB 45231 0028", font=font(F_LATIN, 21), fill=SOFT, anchor="ra")
    d.text((44, by + 92), ar("توقيع المستلم"), font=font(F_REG, 21), fill=SOFT, anchor="la")

    return paper.rotate(-2.6, expand=True, resample=Image.BICUBIC)


def main():
    canvas = Image.new("RGBA", CANVAS, (232, 228, 221, 255))
    # desk: soft vertical gradient plus a warm corner
    top = Image.new("RGBA", (1, CANVAS[1]))
    for y in range(CANVAS[1]):
        t = y / CANVAS[1]
        top.putpixel((0, y), (int(238 - 22 * t), int(233 - 20 * t), int(225 - 18 * t), 255))
    canvas = top.resize(CANVAS, Image.BILINEAR)
    canvas = canvas.filter(ImageFilter.GaussianBlur(1))

    paper = draw_paper()
    px = (CANVAS[0] - paper.size[0]) // 2 + 6
    py = (CANVAS[1] - paper.size[1]) // 2 + 10

    shadow = Image.new("RGBA", paper.size, (0, 0, 0, 0))
    shadow.paste((30, 24, 18, 105), (0, 0), paper.split()[3])
    shadow = shadow.filter(ImageFilter.GaussianBlur(22))
    canvas.alpha_composite(shadow, (px + 10, py + 18))
    canvas.alpha_composite(paper, (px, py))

    rgb = canvas.convert("RGB")
    # a little phone-camera grain
    noise = Image.effect_noise(CANVAS, 14).convert("L")
    rgb = Image.blend(rgb, Image.merge("RGB", (noise, noise, noise)), 0.045)
    rgb = rgb.filter(ImageFilter.GaussianBlur(0.4))

    os.makedirs(os.path.dirname(OUT) or ".", exist_ok=True)
    rgb.save(OUT, "JPEG", quality=80, optimize=True)
    print("wrote", OUT, rgb.size, os.path.getsize(OUT), "bytes")

    # A second file: what the app really stores — one line cut out of the page
    # by «قصّ السطر». The screenshots use this one, so they show the real thing.
    if len(sys.argv) > 2:
        strip_out = sys.argv[2]
        box = (250, 528, CANVAS[0], 816)
        rgb.crop(box).save(strip_out, "JPEG", quality=80, optimize=True)
        print("wrote", strip_out, os.path.getsize(strip_out), "bytes")


if __name__ == "__main__":
    main()
