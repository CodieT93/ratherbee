#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.10"
# dependencies = ["google-api-python-client", "google-auth"]
# ///
"""Build the signed Play AAB and upload it to a Play Console track.

  scripts/play-upload.py                    build, upload to alpha (closed testing), roll out
  scripts/play-upload.py --bump             bump VERSION patch first (new versionCode)
  scripts/play-upload.py --draft            leave the release as a draft (needed while the app has never been published)
  scripts/play-upload.py --no-build         upload the existing AAB
  scripts/play-upload.py --track production --notes "Bug fixes"

Service account key: $PLAY_SERVICE_ACCOUNT_JSON or ~/.config/ratherbee/play-service-account.json
Setup steps are in docs/PLAY_UPLOAD.md.
"""
import argparse, os, subprocess, sys
from pathlib import Path

from google.oauth2 import service_account
from googleapiclient.discovery import build
from googleapiclient.http import MediaFileUpload

PACKAGE = "com.fortbubble.ratherbee"
ROOT = Path(__file__).resolve().parent.parent
VERSION_FILE = ROOT / "VERSION"
AAB = ROOT / "android/app/build/outputs/bundle/playRelease/app-play-release.aab"
KEY = Path(os.environ.get("PLAY_SERVICE_ACCOUNT_JSON", Path.home() / ".config/ratherbee/play-service-account.json"))


def bump_version() -> str:
    major, minor, patch = VERSION_FILE.read_text().strip().split(".")
    new = f"{major}.{minor}.{int(patch) + 1}"
    VERSION_FILE.write_text(new + "\n")
    return new


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--track", default="alpha", help="alpha = Closed testing - Alpha; also internal, beta, production or a custom closed track name")
    ap.add_argument("--draft", action="store_true", help="create the release as a draft instead of rolling it out")
    ap.add_argument("--bump", action="store_true", help="bump the VERSION patch number before building")
    ap.add_argument("--no-build", action="store_true", help="skip the Gradle build")
    ap.add_argument("--notes", default="", help="en-AU release notes")
    args = ap.parse_args()

    if not KEY.exists():
        sys.exit(f"No service account key at {KEY}. See docs/PLAY_UPLOAD.md.")

    if args.bump:
        print("VERSION ->", bump_version())
    if not args.no_build:
        subprocess.run(["./gradlew", "bundlePlayRelease", "-q"], cwd=ROOT / "android", check=True)
    if not AAB.exists():
        sys.exit(f"No bundle at {AAB}")

    creds = service_account.Credentials.from_service_account_file(
        KEY, scopes=["https://www.googleapis.com/auth/androidpublisher"])
    api = build("androidpublisher", "v3", credentials=creds, cache_discovery=False).edits()

    edit = api.insert(packageName=PACKAGE, body={}).execute()["id"]
    bundle = api.bundles().upload(
        packageName=PACKAGE, editId=edit,
        media_body=MediaFileUpload(AAB, mimetype="application/octet-stream", resumable=True),
    ).execute()
    code = bundle["versionCode"]
    print("Uploaded versionCode", code)

    release = {
        "name": VERSION_FILE.read_text().strip(),
        "versionCodes": [str(code)],
        "status": "draft" if args.draft else "completed",
    }
    if args.notes:
        release["releaseNotes"] = [{"language": "en-AU", "text": args.notes}]
    api.tracks().update(packageName=PACKAGE, editId=edit, track=args.track,
                        body={"track": args.track, "releases": [release]}).execute()
    api.commit(packageName=PACKAGE, editId=edit).execute()
    print(f"Committed to track '{args.track}' as {release['status']}. Changes still need sending for review in Play Console if it says so.")


if __name__ == "__main__":
    main()
