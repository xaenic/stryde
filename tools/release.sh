#!/usr/bin/env bash
# Publishes a signed release to GitHub so every installed app offers it as an in-app update.
#
#   tools/release.sh "What's new in this version"
#
# 1. Bump versionCode (+1) and versionName in app/build.gradle.kts and commit first.
# 2. Run this: it builds the signed release APK, writes latest.json (versionCode, sha256, notes)
#    and creates the GitHub release v<versionName> with DailyActive.apk + latest.json.
# The app reads releases/latest/download/latest.json, so the newest release is picked up at once.
set -euo pipefail
cd "$(dirname "$0")/.."

notes="${1:-}"
repo="xaenic/daily-active"
[ -f keystore.properties ] || { echo "keystore.properties missing: release builds must be signed with the release key" >&2; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Commit your changes first" >&2; exit 1; }

export JAVA_HOME="${JAVA_HOME:-/c/Program Files/Android/Android Studio/jbr}"
./gradlew --console=plain testDebugUnitTest assembleRelease

code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
name=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts | head -1)
tag="v$name"
out="build/release/$tag"
mkdir -p "$out"
cp app/build/outputs/apk/release/app-release.apk "$out/DailyActive.apk"
cp "$out/DailyActive.apk" "$out/DailyActive-$name.apk"
sha=$(sha256sum "$out/DailyActive.apk" | cut -d' ' -f1)
size=$(stat -c %s "$out/DailyActive.apk")

python - "$out/latest.json" "$code" "$name" "$repo" "$tag" "$sha" "$size" "$notes" <<'EOF'
import json, sys
path, code, name, repo, tag, sha, size, notes = sys.argv[1:]
json.dump({
    "versionCode": int(code),
    "versionName": name,
    # Pinned to this tag, so the checksum always matches the file it describes.
    "apk": f"https://github.com/{repo}/releases/download/{tag}/DailyActive.apk",
    "sha256": sha,
    "size": int(size),
    "notes": notes,
}, open(path, "w"), indent=2)
EOF

if gh release view "$tag" --repo "$repo" >/dev/null 2>&1; then
    echo "Release $tag already exists: bump versionName/versionCode first" >&2; exit 1
fi
git tag -a "$tag" -m "Daily Active $name"
git push origin "$tag"
gh release create "$tag" --repo "$repo" --title "Daily Active $name" --notes "${notes:-Daily Active $name}" \
    "$out/DailyActive.apk" "$out/DailyActive-$name.apk" "$out/latest.json"
echo "Published $tag: https://github.com/$repo/releases/latest/download/DailyActive.apk"
