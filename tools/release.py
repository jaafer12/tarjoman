"""Publish a new version of ترجمان.

Usage:
    python tools/release.py 1.1.0 "ميزة جديدة" "إصلاح مشكلة"
    python tools/release.py 1.1.0 "..." --push     # also commit and push to GitHub

Updates js/version.js, sw.js and version.json (adds the notes to the changelog),
so installed apps see the update button and the "what's new" window.
"""
import datetime, json, pathlib, re, subprocess, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def main():
    args = [a for a in sys.argv[1:] if a != "--push"]
    push = "--push" in sys.argv
    if len(args) < 2 or not re.fullmatch(r"\d+\.\d+\.\d+", args[0]):
        sys.exit(__doc__)
    version, notes = args[0], args[1:]
    today = datetime.date.today().isoformat()

    vj = ROOT / "version.json"
    data = json.loads(vj.read_text(encoding="utf-8"))
    old = data["version"]
    if tuple(map(int, version.split("."))) <= tuple(map(int, old.split("."))):
        sys.exit(f"الإصدار {version} لازم يكون أكبر من {old}")
    data["version"], data["date"] = version, today
    data["changelog"].insert(0, {"version": version, "date": today, "notes": notes})
    vj.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    for rel, pat in (("js/version.js", r'APP_VERSION = "[^"]+"'), ("sw.js", r'const VERSION = "[^"]+"')):
        p = ROOT / rel
        txt = p.read_text(encoding="utf-8")
        new = re.sub(pat, pat.split('"')[0] + f'"{version}"', txt, count=1)
        p.write_text(new, encoding="utf-8")

    print(f"✓ {old} → {version}")
    if push:
        subprocess.run(["git", "add", "-A"], cwd=ROOT, check=True)
        subprocess.run(["git", "commit", "-m", f"Release v{version}\n\n" + "\n".join("- " + n for n in notes)], cwd=ROOT, check=True)
        subprocess.run(["git", "push"], cwd=ROOT, check=True)
        print("✓ pushed — GitHub Pages ينشر خلال دقيقة أو دقيقتين")


if __name__ == "__main__":
    main()
