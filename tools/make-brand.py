#!/usr/bin/env python3
"""Turn the standard app into a client's own app before the APK is built.

  python3 tools/make-brand.py --name "SSV Bot" --icon logo.png --color "#7C3AED" \
      [--icon-bg "#FFFFFF"] [--business "Shubh Sanket Vastu"] [--config brands/ssv/brand.json]

Writes (inside app/src/main):
  res/mipmap-*/ic_launcher.png        home-screen icon for older Android
  res/mipmap-*/ic_launcher_fg.png     adaptive icon foreground (Android 8+)
  res/mipmap-anydpi-v26/ic_launcher.xml
  res/values/colors.xml               status bar / theme colour
  assets/brand.json                   starting settings + in-app logo (used on first start only)
"""
import argparse, base64, io, json, os, re, sys

from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main")
RES, ASSETS = os.path.join(ROOT, "res"), os.path.join(ROOT, "assets")
DENS = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def hexcolor(s, default):
    s = (s or "").strip()
    if re.fullmatch(r"#?[0-9a-fA-F]{6}", s):
        return "#" + s.lstrip("#").upper()
    return default


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def shade(h, f):
    return "#" + "".join(f"{max(0, min(255, round(v * (1 + f)))):02X}" for v in rgb(h))


def trim(img):
    """Cut empty transparent / white borders so the logo fills the icon."""
    rgba = img.convert("RGBA")
    bg = Image.new("RGBA", rgba.size, (255, 255, 255, 255))
    flat = Image.alpha_composite(bg, rgba).convert("RGB")
    diff = Image.eval(flat, lambda v: 255 if v < 245 else 0).convert("L")
    alpha = rgba.split()[3].point(lambda v: 255 if v > 10 else 0)
    box = Image.composite(diff, Image.new("L", rgba.size, 0), alpha).getbbox()
    return rgba.crop(box) if box else rgba


def fit(logo, size, frac):
    """Logo centred on a transparent square, using `frac` of its width."""
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    w, h = logo.size
    sc = size * frac / max(w, h)
    lw, lh = max(1, round(w * sc)), max(1, round(h * sc))
    canvas.alpha_composite(logo.resize((lw, lh), Image.LANCZOS), ((size - lw) // 2, (size - lh) // 2))
    return canvas


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--name", required=True)
    ap.add_argument("--icon")
    ap.add_argument("--color", default="")
    ap.add_argument("--icon-bg", default="#FFFFFF")
    ap.add_argument("--business", default="")
    ap.add_argument("--config")
    a = ap.parse_args()

    brand = {}
    if a.config and os.path.exists(a.config):
        with open(a.config, encoding="utf-8") as f:
            brand = json.load(f)
        brand = brand.get("config", brand) if isinstance(brand, dict) else {}
    color = hexcolor(a.color, hexcolor(brand.get("brandColor"), "#0B5D4E"))
    icon_bg = hexcolor(a.icon_bg, "#FFFFFF")
    brand["brandColor"] = color
    brand.setdefault("appTitle", a.name)
    if a.business:
        brand["businessName"] = a.business

    if a.icon:
        try:
            logo = trim(Image.open(a.icon))
        except Exception as e:
            sys.exit(f"Could not read the icon picture ({a.icon}): {e}. Use a PNG or JPG file.")
        for d, k in DENS.items():
            folder = os.path.join(RES, f"mipmap-{d}")
            os.makedirs(folder, exist_ok=True)
            # older Android: the logo on a rounded square
            n = round(48 * k)
            sq = Image.new("RGBA", (n, n), (0, 0, 0, 0))
            ImageDraw.Draw(sq).rounded_rectangle([0, 0, n - 1, n - 1], radius=round(n * 0.22), fill=rgb(icon_bg) + (255,))
            sq.alpha_composite(fit(logo, n, 0.78))
            sq.save(os.path.join(folder, "ic_launcher.png"))
            # Android 8+: foreground layer, logo kept inside the 66 dp safe circle
            m = round(108 * k)
            fit(logo, m, 0.56).save(os.path.join(folder, "ic_launcher_fg.png"))
        with open(os.path.join(RES, "values", "brand_icon.xml"), "w", encoding="utf-8") as f:
            f.write(f'<resources>\n    <color name="ic_brand_bg">{icon_bg}</color>\n</resources>\n')
        with open(os.path.join(RES, "mipmap-anydpi-v26", "ic_launcher.xml"), "w", encoding="utf-8") as f:
            f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                    '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                    '    <background android:drawable="@color/ic_brand_bg" />\n'
                    '    <foreground android:drawable="@mipmap/ic_launcher_fg" />\n'
                    '</adaptive-icon>\n')
        # the same logo inside the app (top bar)
        buf = io.BytesIO()
        fit(logo, 512, 1.0).save(buf, "PNG")
        brand["logo"] = base64.b64encode(buf.getvalue()).decode()

    # theme colours (status bar before the page loads)
    cpath = os.path.join(RES, "values", "colors.xml")
    with open(cpath, encoding="utf-8") as f:
        xml = f.read()
    xml = re.sub(r'(<color name="brand">)[^<]*', r"\g<1>" + color, xml)
    xml = re.sub(r'(<color name="brand_dark">)[^<]*', r"\g<1>" + shade(color, -0.35), xml)
    with open(cpath, "w", encoding="utf-8") as f:
        f.write(xml)

    os.makedirs(ASSETS, exist_ok=True)
    with open(os.path.join(ASSETS, "brand.json"), "w", encoding="utf-8") as f:
        json.dump(brand, f, ensure_ascii=False)
    print(f"Branded as \"{a.name}\" colour {color}" + (" with the client's icon" if a.icon else " (standard icon)"))


if __name__ == "__main__":
    main()
