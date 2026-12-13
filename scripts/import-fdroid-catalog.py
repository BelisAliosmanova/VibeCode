"""Build the bundled Android catalog from F-Droid's public index-v1.jar.

Usage: python scripts/import-fdroid-catalog.py path/to/index-v1.jar
Index source: https://f-droid.org/repo/index-v1.jar
Only listing facts are extracted. Descriptions are generated from the categories,
and icons and downloads are linked to F-Droid.
"""
import argparse
import json
import re
import unicodedata
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote

REPO = "https://f-droid.org/repo"
ROOT = Path(__file__).resolve().parents[1]
CATALOG = ROOT / "src/main/resources/catalog"
PACKAGE = re.compile(r"[A-Za-z0-9_]+(?:[.][A-Za-z0-9_]+)+")
ICON = re.compile(r"[A-Za-z0-9_.=+-]+[.](?:png|webp|jpg|jpeg)", re.I)
LOCALE = re.compile(r"[A-Za-z0-9_-]+")
TAGS = {
    "Audiobook": "Audiobooks", "Bookmark": "Bookmarks", "Calendar & Agenda": "Calendar",
    "Cloud Storage & File Sync": "Cloud Storage", "Draw": "Drawing", "Ebook Reader": "E-books",
    "File Transfer": "File Sharing", "Finance Manager": "Personal Finance",
    "Habit Tracker": "Habit Tracking", "Health Manager": "Health Tracking",
    "Inventory": "Inventory Management", "Note": "Note Taking", "Password & 2FA": "Password Management",
    "Podcast": "Podcasts", "Recorder": "Recording", "Schedule": "Scheduling",
    "Social Network": "Social Networking", "Task": "Task Management", "Workout": "Fitness Tracking",
}


def clean(value):
    value = unicodedata.normalize("NFC", value or "")
    return " ".join("".join(c for c in value if unicodedata.category(c) != "Cf").replace("|", " ").split())


def localized(app):
    fields = app.get("localized", {})
    languages = ["en-US", "en", "en-GB"] + sorted(fields)
    return [(lang, fields[lang]) for lang in dict.fromkeys(languages)
            if lang in fields and LOCALE.fullmatch(lang)]


def icon_url(app, package, translations):
    legacy = app.get("icon") or ""
    if ICON.fullmatch(legacy):
        return f"{REPO}/icons/{quote(legacy)}"
    for locale, fields in translations:
        filename = fields.get("icon") or ""
        if ICON.fullmatch(filename):
            return f"{REPO}/{package}/{locale}/{quote(filename)}"
    return ""


def vendor_names():
    paths = [CATALOG / "starter-apps.txt", CATALOG / "featured-apps.txt"]
    return {line.split("|", 1)[0].strip().casefold() for path in paths if path.is_file()
            for line in path.read_text(encoding="utf-8").splitlines() if line and not line.startswith("#")}


def build(apps, packages):
    seen = vendor_names()
    rows = []
    # Keep the most recently maintained listing when two packages share a title.
    for app in sorted(apps, key=lambda a: (-a.get("lastUpdated", 0), a["packageName"])):
        package = app["packageName"]
        if not PACKAGE.fullmatch(package) or not packages.get(package):
            continue
        translations = localized(app)
        name = clean(next((v.get("name") for _, v in translations if v.get("name")), None) or app.get("name"))
        if len(name) > 120:
            name = clean(re.split(r"\s+[–—-]\s+|:\s+", name, maxsplit=1)[0])
        if not name or len(name) > 120 or name.casefold() in seen:
            continue
        categories = [clean(cat) for cat in app.get("categories", []) if clean(cat)]
        tags = list(dict.fromkeys(TAGS.get(cat, cat) for cat in categories if len(cat) <= 40))
        topics = categories[:3]
        topic = " and ".join(filter(None, (", ".join(topics[:-1]), next(iter(topics[-1:]), ""))))
        description = f"Open-source Android app listed in {topic} on F-Droid." if topic else (
            "Open-source Android app available through F-Droid.")
        icon = icon_url(app, package, translations)
        rows.append((package, name, icon, description, ",".join(tags[:8])))
        seen.add(name.casefold())
    return sorted(rows, key=lambda row: row[0])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("index", type=Path)
    args = parser.parse_args()
    with zipfile.ZipFile(args.index) as archive:
        data = json.loads(archive.read("index-v1.json"))
    stamp = datetime.fromtimestamp(data["repo"]["timestamp"] / 1000, tz=timezone.utc).date()
    rows = build(data["apps"], data["packages"])
    path = CATALOG / "fdroid-apps.txt"
    header = f"# F-Droid active repository snapshot from {stamp} (UTC)\n# package|name|icon URL|description|features\n"
    path.write_text(header + "".join("|".join(row) + "\n" for row in rows), encoding="utf-8", newline="\n")
    print(f"{len(rows)} app listings written ({sum(bool(row[2]) for row in rows)} with F-Droid icons).")


if __name__ == "__main__":
    main()
