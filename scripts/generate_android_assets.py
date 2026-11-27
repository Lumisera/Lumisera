#!/usr/bin/env python3
from pathlib import Path
import shutil

from PIL import Image, ImageOps


ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app" / "src" / "main" / "res"
ICON = ROOT / "Icon.png"
WALLPAPER = ROOT / "Bg.jpg"

if not ICON.is_file() or not WALLPAPER.is_file():
    raise SystemExit("Icon.png and Bg.jpg must exist in the workspace root")

icon = Image.open(ICON).convert("RGBA")
for density, pixels in {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}.items():
    directory = RES / f"mipmap-{density}"
    directory.mkdir(parents=True, exist_ok=True)
    resized = ImageOps.fit(icon, (pixels, pixels), method=Image.Resampling.LANCZOS)
    resized.save(directory / "ic_launcher.png", optimize=True)
    resized.save(directory / "ic_launcher_round.png", optimize=True)

foreground = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
artwork = ImageOps.fit(icon, (250, 250), method=Image.Resampling.LANCZOS)
foreground.alpha_composite(artwork, ((432 - 250) // 2, (432 - 250) // 2))
drawable = RES / "drawable-nodpi"
drawable.mkdir(parents=True, exist_ok=True)
foreground.save(drawable / "ic_launcher_foreground.png", optimize=True)

adaptive = RES / "mipmap-anydpi-v26"
adaptive.mkdir(parents=True, exist_ok=True)
for name in ("ic_launcher", "ic_launcher_round"):
    (adaptive / f"{name}.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@color/launcher_background" />\n'
        '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
        '</adaptive-icon>\n',
        encoding="utf-8",
    )

colors = RES / "values"
colors.mkdir(parents=True, exist_ok=True)
(colors / "launcher_colors.xml").write_text(
    '<?xml version="1.0" encoding="utf-8"?>\n'
    '<resources><color name="launcher_background">#101522</color></resources>\n',
    encoding="utf-8",
)

drawable_dir = RES / "drawable"
drawable_dir.mkdir(parents=True, exist_ok=True)
shutil.copy2(WALLPAPER, drawable_dir / "app_bg.jpg")
