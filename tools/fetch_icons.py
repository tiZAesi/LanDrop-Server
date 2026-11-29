#!/usr/bin/env python3
"""Fetch Material Symbols Rounded icons and generate Android vectors + web icon map."""
import json
import os
import re
import sys
import urllib.request
from pathlib import Path

BASE = "https://fonts.gstatic.com/s/i/short-term/release/materialsymbolsrounded/{name}/default/24px.svg"

ANDROID_ICONS = [
    "folder", "folder_open", "settings", "power_settings_new", "wifi", "qr_code",
    "content_copy", "open_in_browser", "refresh", "lock", "check_circle", "arrow_back",
    "storage", "devices", "info", "share", "chevron_right", "more_vert", "upload",
    "download", "delete", "edit", "add", "home", "search", "sort", "grid_view",
    "visibility", "play_arrow", "stop_circle", "security", "link", "speed", "wifi_tethering",
]

WEB_ICONS = ANDROID_ICONS + [
    "description", "image", "movie", "music_note", "archive", "picture_as_pdf", "code",
    "android", "insert_drive_file", "view_list", "arrow_upward", "arrow_forward",
    "drive_file_rename_outline", "create_new_folder", "content_cut", "content_paste",
    "close", "check", "computer", "smartphone", "schedule", "star", "folder_zip",
    "text_snippet", "table_chart", "audio_file", "video_file", "image_file", "select_all",
    "playlist_add_check", "zoom_in", "zoom_out", "save", "keyboard_arrow_down",
    "keyboard_arrow_up", "clear", "cloud_upload", "note_add", "chevron_left", "apps",
    "restore", "delete_sweep", "language", "error", "warning", "check_circle",
    "folder_special", "photo_library", "movie", "library_music", "download_for_offline",
    "folder_off", "sync", "logout", "info", "open_in_new", "arrow_downward", "close",
]

ROOT = Path(__file__).resolve().parent.parent
DRAWABLE = ROOT / "app/src/main/res/drawable"
WWW = ROOT / "app/src/main/assets/www"


def fetch(name: str) -> str:
    url = BASE.format(name=name)
    with urllib.request.urlopen(url, timeout=30) as r:
        return r.read().decode("utf-8")


def parse(svg: str):
    view = re.search(r'viewBox="([^"]+)"', svg)
    paths = re.findall(r'<path[^>]*d="([^"]+)"', svg)
    return (view.group(1) if view else "0 -960 960 960"), paths


def main():
    cache = {}
    names = sorted(set(WEB_ICONS))
    failed = []
    for name in names:
        try:
            cache[name] = fetch(name)
        except Exception as e:
            failed.append(name)
            print("FAILED", name, e, file=sys.stderr)
    print("fetched", len(cache), "failed", failed)

    DRAWABLE.mkdir(parents=True, exist_ok=True)
    for name in ANDROID_ICONS:
        svg = cache.get(name)
        if not svg:
            continue
        view, paths = parse(svg)
        if not paths:
            continue
        if view.strip().startswith("0 -960"):
            vw, vh = 960, 960
            group = '    <group android:translateY="960">\n'
            close_group = "\n    </group>"
            indent = "        "
        else:
            parts = view.split()
            vw, vh = int(float(parts[2])), int(float(parts[3]))
            group, close_group, indent = "", "", "    "
        body = "\n".join(
            f'{indent}<path android:fillColor="#FFFFFFFF" android:pathData="{p}"/>' for p in paths
        )
        xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="24dp"\n'
            '    android:height="24dp"\n'
            f'    android:viewportWidth="{vw}"\n'
            f'    android:viewportHeight="{vh}">\n'
            f"{group}{body}{close_group}\n"
            "</vector>\n"
        )
        (DRAWABLE / f"ic_{name}.xml").write_text(xml)
    print("android icons written")

    icons = {}
    for name, svg in cache.items():
        view, paths = parse(svg)
        icons[name] = {"viewBox": view, "paths": paths}
    WWW.mkdir(parents=True, exist_ok=True)
    (WWW / "icons.js").write_text(
        "// Generated from Material Symbols Rounded (Google Fonts).\n"
        "window.ICONS = " + json.dumps(icons, ensure_ascii=False) + ";\n"
    )
    print("web icons written", len(icons))


if __name__ == "__main__":
    main()
