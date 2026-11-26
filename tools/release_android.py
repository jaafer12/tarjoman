"""Release a new version of the ترجمان Android app.

Usage:
    python tools/release_android.py 2.1.0 "ميزة جديدة" "إصلاح مشكلة"
    python tools/release_android.py 2.0.0 --publish-current   # publish the version already in the files

1. Bumps appVersionName/appVersionCode and adds the notes to the in-app "what's new".
2. Builds the signed APK here (the signing key never leaves this PC: android/keystore.properties).
3. Commits, tags v<version>, pushes, and creates the GitHub Release with the APK.
Installed apps then see the update button and can download and install it.
"""
import datetime, json, pathlib, re, subprocess, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
ANDROID = ROOT / "android"
TOML = ANDROID / "gradle/libs.versions.toml"
CHANGELOG = ANDROID / "app/src/main/assets/changelog.json"
REPO = "jaafer12/tarjoman"


def run(*a, cwd=ROOT):
    subprocess.run(list(a), cwd=cwd, check=True)


def main():
    args = sys.argv[1:]
    if not args or not re.fullmatch(r"\d+\.\d+\.\d+", args[0]):
        sys.exit(__doc__)
    version = args[0]
    publish_current = "--publish-current" in args
    notes = [a for a in args[1:] if a != "--publish-current"]
    if not (ANDROID / "keystore.properties").is_file():
        sys.exit("ماكو android/keystore.properties — انسخه من مجلد tarjoman-signing")

    text = TOML.read_text(encoding="utf-8")
    current = re.search(r'^appVersionName = "([^"]+)"', text, re.M).group(1)
    log = json.loads(CHANGELOG.read_text(encoding="utf-8"))

    if publish_current:
        if version != current:
            sys.exit(f"الإصدار الحالي بالملفات هو {current}")
        notes = log[0]["notes"]
    else:
        if not notes:
            sys.exit("اكتب شنو الجديد بعد رقم الإصدار")
        if tuple(map(int, version.split("."))) <= tuple(map(int, current.split("."))):
            sys.exit(f"الإصدار {version} لازم يكون أكبر من {current}")
        code = int(re.search(r'^appVersionCode = "(\d+)"', text, re.M).group(1))
        text = re.sub(r'^appVersionName = "[^"]+"', f'appVersionName = "{version}"', text, flags=re.M)
        text = re.sub(r'^appVersionCode = "\d+"', f'appVersionCode = "{code + 1}"', text, flags=re.M)
        TOML.write_text(text, encoding="utf-8")
        log.insert(0, {"version": version, "date": datetime.date.today().isoformat(), "notes": notes})
        CHANGELOG.write_text(json.dumps(log, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    gradlew = str(ANDROID / ("gradlew.bat" if sys.platform == "win32" else "gradlew"))
    # --no-daemon: on Windows a background Gradle daemon keeps build files locked between runs
    run(gradlew, ":app:assembleRelease", "--no-daemon", "--console=plain", cwd=ANDROID)
    apk = ANDROID / f"app/build/outputs/apk/release/Tarjoman-{version}-release.apk"
    if not apk.is_file():
        sys.exit(f"ما لگيت {apk}")
    out = ROOT / "release"
    out.mkdir(exist_ok=True)
    final = out / f"Tarjoman-{version}.apk"
    final.write_bytes(apk.read_bytes())

    # only the app's own files, never anything else lying in the folder
    run("git", "add", "android", "tools", "README.md", ".gitignore", ".gitattributes")
    if subprocess.run(["git", "diff", "--cached", "--quiet"], cwd=ROOT).returncode != 0:
        run("git", "commit", "-m", f"Android v{version}\n\n" + "\n".join("- " + n for n in notes))
    run("git", "tag", f"v{version}")
    run("git", "push")
    run("git", "push", "origin", f"v{version}")
    notes_file = out / "notes.md"
    notes_file.write_text("\n".join("- " + n for n in notes) + "\n", encoding="utf-8")
    run("gh", "release", "create", f"v{version}", str(final), "--repo", REPO,
        "--title", f"ترجمان {version}", "--notes-file", str(notes_file), "--latest")
    print(f"✓ ترجمان {version} منشور: https://github.com/{REPO}/releases/tag/v{version}")


if __name__ == "__main__":
    main()
