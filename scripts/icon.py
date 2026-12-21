"""Kelpie logo: puts the horse (docs/media/kelpie-horse-64.png) in front of a moonlit loch and writes every size of it.

The picture is 64x64 pixels; the frame goes around it (72x72), so it never covers the horse. Needs Pillow."""
import math
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
MEDIA = ROOT / "docs/media"
SIZE, BORDER = 64, 4
FRAMED = SIZE + 2 * BORDER

INK, NIGHT, HILL, DEEP, WATER, SHORE = "#051c23", "#082a33", "#0f414b", "#17626c", "#1b7478", "#258b89"
SEA, STAR, GLASS, FOAM, WHITE = "#2b9a90", "#45b5a3", "#8edabf", "#c4f0dc", "#effff7"


def backdrop():
    """A big moon behind the head, two ranges of hills, and water with a line of foam."""
    img = Image.new("RGBA", (SIZE, SIZE), INK)
    d = ImageDraw.Draw(img)
    cx, cy, r = 33, 25, 25
    craters = [(18, 15, 3.2), (12, 29, 2.6), (47, 34, 3.2)]
    for y in range(SIZE):
        for x in range(SIZE):
            away = math.hypot(x + .5 - cx, y + .5 - cy)
            rim = math.hypot(x + .5 - cx + 5, y + .5 - cy + 4) > r  # shaded lower right
            if away < r:
                crater = any(math.hypot(x - u, y - v) < k for u, v, k in craters)
                d.point((x, y), GLASS if rim or crater else FOAM)
            elif away < r + 3:
                d.point((x, y), HILL)
    d.point([(3, 5), (60, 4), (6, 17), (61, 38), (2, 34), (58, 12)], STAR)
    for x in range(SIZE):
        d.line([(x, 44 + round(3 * math.sin(x / 9 + 1) + 2 * math.sin(x / 4))), (x, 63)], NIGHT)
        d.line([(x, 49 + round(2 * math.sin(x / 7 + 4))), (x, 63)], HILL)
        d.line([(x, 54), (x, 63)], DEEP)
        d.point((x, 54), SHORE)
        if x // 5 % 2:
            d.point((x, 57), WATER)
        wave = 60 + round(1.6 * math.sin(x / 3.2))
        d.line([(x, wave), (x, 63)], SEA)
        d.point((x, wave), FOAM)
    return img


def logo():
    img = backdrop()
    horse = Image.new("RGBA", img.size)
    horse.paste(Image.open(MEDIA / "kelpie-horse-64.png").convert("RGBA"), (0, 2))
    img.alpha_composite(horse)
    return img


def frame():
    img = Image.new("RGBA", (FRAMED, FRAMED))
    d = ImageDraw.Draw(img)
    end = FRAMED - 1
    for i, colour in enumerate((INK, SEA, GLASS, INK)):
        d.rectangle([i, i, end - i, end - i], outline=colour)
    for x in (0, end - 6):
        for y in (0, end - 6):
            for i, colour in enumerate((INK, SEA, GLASS)):
                d.rectangle([x + i, y + i, x + 6 - i, y + 6 - i], fill=colour)
            d.point((x + 2, y + 2), WHITE)
    d.point([(0, 0), (end, 0), (0, end), (end, end)], (0, 0, 0, 0))
    return img


def save(img, times, path):
    img.resize((img.width * times, img.height * times), Image.NEAREST).save(path, optimize=True)


if __name__ == "__main__":
    picture, border = logo(), frame()
    framed = Image.new("RGBA", border.size)
    framed.paste(picture, (BORDER, BORDER))
    framed.alpha_composite(border)
    save(picture, 2, ROOT / "src/main/resources/assets/kelpie/icon.png")
    save(picture, 8, MEDIA / "kelpie-512.png")
    save(framed, 8, MEDIA / "kelpie-framed-576.png")
    save(border, 8, MEDIA / "kelpie-frame-576.png")
