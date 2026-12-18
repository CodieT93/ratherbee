#!/usr/bin/env bash
# One command Play release: bump VERSION, build the signed AAB, upload it to the Play
# closed testing track (Alpha), commit and push the bump, then publish a GitHub release
# with the AAB and both APKs.
#
#   scripts/release.sh "What changed in this version"
#   scripts/release.sh --draft "What changed"     # when the Play API only accepts draft releases
#
# Sending the release for review is not possible from here: do it in Play Console,
# Publishing overview, "Send changes for review". See docs/PLAY_UPLOAD.md.
set -euo pipefail
cd "$(dirname "$0")/.."

DRAFT=""
[ "${1:-}" = "--draft" ] && { DRAFT="--draft"; shift; }
NOTES="${1:?usage: scripts/release.sh [--draft] \"release notes\"}"

KEY="${PLAY_SERVICE_ACCOUNT_JSON:-$HOME/.config/ratherbee/play-service-account.json}"
[ -f "$KEY" ] || { echo "Missing Play service account key at $KEY (see docs/PLAY_UPLOAD.md)"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "gh is not logged in"; exit 1; }
[ -z "$(git status --porcelain VERSION)" ] || { echo "VERSION has uncommitted changes"; exit 1; }

# bumps VERSION, builds the AAB, uploads it; undo the bump if the upload fails
scripts/play-upload.py --bump $DRAFT --notes "$NOTES" || { git checkout VERSION; exit 1; }

V="$(tr -d '[:space:]' < VERSION)"
git add VERSION
git commit -q -m "Release v$V, uploaded to Play Alpha

Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>"
git push -q origin HEAD

(cd android && ./gradlew --no-daemon assemblePlayRelease assembleSideloadRelease -q)

OUT=android/app/build/outputs
STAGE="$(mktemp -d)"
cp "$OUT/bundle/playRelease/app-play-release.aab"   "$STAGE/ratherbee-$V-play.aab"
cp "$OUT/apk/play/release/app-play-release.apk"     "$STAGE/ratherbee-$V-play.apk"
cp "$OUT/apk/sideload/release/app-sideload-release.apk" "$STAGE/ratherbee-$V-sideload.apk"

gh release create "v$V" "$STAGE"/* --title "Ratherbee v$V" \
  --notes "$NOTES. AAB for Play Console, APKs for the play and sideload flavours."
echo "Done: v$V on Play Alpha (needs sending for review in Play Console) and on GitHub."
