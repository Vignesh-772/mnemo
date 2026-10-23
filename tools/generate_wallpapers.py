#!/usr/bin/env python3
"""Generates Mnemo's Pro wallpapers into shared-assets/wallpapers.

Procedural, so no third-party image licence is involved. Every wallpaper is
deliberately low-contrast: diary text sits on top of it, so a texture that
competes with the words is a worse wallpaper, not a richer one. 1080x2340
WebP covers both platforms; the apps scale-to-fill and centre-crop.
"""
import os
import numpy as np
from PIL import Image, ImageFilter

W, H = 1080, 2340
OUT = os.path.join(os.path.dirname(__file__), "..", "shared-assets", "wallpapers")
rng = np.random.default_rng(7)


def hexrgb(h):
    return np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)], dtype=float)


def grain(img, amount):
    return img + rng.normal(0, amount, (H, W, 1))


def vertical(top, bottom):
    t = np.linspace(0, 1, H)[:, None, None]
    return hexrgb(top) * (1 - t) + hexrgb(bottom) * t * np.ones((H, W, 1))


def soft_noise(scale, blur):
    small = rng.random((H // scale, W // scale))
    im = Image.fromarray((small * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC)
    return np.asarray(im.filter(ImageFilter.GaussianBlur(blur)), dtype=float)[:, :, None] / 255


def fibers(img, colour, count, alpha):
    layer = Image.new("L", (W, H), 0)
    px = layer.load()
    for _ in range(count):
        x, y = rng.integers(0, W), rng.integers(0, H)
        dx, dy = rng.normal(0, 1, 2)
        for s in range(int(rng.integers(20, 90))):
            xi, yi = int(x + dx * s), int(y + dy * s)
            if 0 <= xi < W and 0 <= yi < H:
                px[xi, yi] = 255
    m = np.asarray(layer.filter(ImageFilter.GaussianBlur(0.6)), dtype=float)[:, :, None] / 255
    return img * (1 - alpha * m) + hexrgb(colour) * alpha * m


def paper():
    img = vertical("#FBF7F1", "#F4EDE2") + (soft_noise(40, 30) - 0.5) * 10
    return grain(fibers(img, "#D9CBB5", 900, 0.25), 3)


def kraft():
    img = vertical("#E8D9C0", "#DCC7A6") + (soft_noise(30, 25) - 0.5) * 18
    return grain(fibers(img, "#B89A6E", 2500, 0.35), 5)


def dot_grid():
    img = vertical("#FBF8F2", "#F6F1E8")
    yy, xx = np.mgrid[0:H, 0:W]
    step = 54
    d = np.hypot((xx % step) - step / 2, (yy % step) - step / 2)
    dots = np.clip(2.6 - d, 0, 1)[:, :, None]
    return grain(img * (1 - 0.22 * dots) + hexrgb("#9C8F80") * 0.22 * dots, 1.5)


def lined():
    img = vertical("#FCFAF5", "#F7F3EA")
    yy = np.mgrid[0:H, 0:W][0]
    rule = (np.abs((yy % 72) - 71) < 1.2)[:, :, None].astype(float)
    img = img * (1 - 0.35 * rule) + hexrgb("#9DB7D5") * 0.35 * rule
    margin = np.zeros((H, W, 1)); margin[:, 128:131] = 1
    return grain(img * (1 - 0.3 * margin) + hexrgb("#E39A9A") * 0.3 * margin, 1.5)


def dusk():
    return grain(vertical("#3B2F63", "#E9A88F") + (soft_noise(8, 120) - 0.5) * 30, 2.5)


def ocean():
    return grain(vertical("#CFE8EC", "#1F4E68") + (soft_noise(8, 140) - 0.5) * 24, 2.5)


def starry():
    img = vertical("#0C1024", "#2B2350") + (soft_noise(6, 160) - 0.5) * 22
    stars = np.zeros((H, W))
    ys, xs = rng.integers(0, H, 900), rng.integers(0, W, 900)
    stars[ys, xs] = rng.random(900) ** 3
    glow = Image.fromarray((stars * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.4))
    s = np.asarray(glow, dtype=float)[:, :, None] / 255 * 6 + stars[:, :, None]
    return img + np.clip(s, 0, 1) * 220


def watercolor():
    base = vertical("#FBF5F2", "#F3F1FA")
    for colour, scale, blur in (("#F6C9D0", 5, 90), ("#C9DDF6", 6, 110), ("#D8F0DC", 7, 100)):
        m = np.clip((soft_noise(scale, blur) - 0.4) * 3.5, 0, 1)
        base = base * (1 - 0.6 * m) + hexrgb(colour) * 0.6 * m
    return grain(base, 2)


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, fn in (("paper", paper), ("kraft", kraft), ("dot-grid", dot_grid), ("lined", lined),
                     ("dusk", dusk), ("ocean", ocean), ("starry", starry), ("watercolor", watercolor)):
        img = Image.fromarray(np.clip(fn(), 0, 255).astype(np.uint8), "RGB")
        path = os.path.join(OUT, f"{name}.webp")
        img.save(path, "WEBP", quality=80, method=6)
        img.resize((216, 468)).save(os.path.join(OUT, f"{name}-thumb.webp"), "WEBP", quality=80)
        print(name, os.path.getsize(path) // 1024, "KB")


if __name__ == "__main__":
    main()
