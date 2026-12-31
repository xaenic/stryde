#!/usr/bin/env bash
# Publishes a signed release to GitHub so every installed app offers it as an in-app update.
#
#   tools/release.sh "What's new in this version"
#
# 1. Bump versionCode (+1) and versionName in app/build.gradle.kts and commit first.
# 2. Run this: it builds the signed release APK, writes latest.json (versionCode, sha256, notes)
#    and creates the GitHub release v<versionName> with Stryde.apk + latest.json.
# The app reads releases/latest/download/latest.json, so the newest release is picked up at once.
set -euo pipefail
cd "$(dirname "$0")/.."

notes="${1:-}"
repo="xaenic/stryde"
[ -f keystore.properties ] || { echo "keystore.properties missing: release builds must be signed with the release key" >&2; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Commit your changes first" >&2; exit 1; }

export JAVA_HOME="${JAVA_HOME:-/c/Program Files/Android/Android Studio/jbr}"
# Windows sometimes holds a test's temp file a moment too long (antivirus), failing a DataStore
# rename. Retry once so that glitch doesn't block a release; a real failure fails twice.
./gradlew --console=plain testDebugUnitTest || ./gradlew --console=plain testDebugUnitTest --rerun-tasks
./gradlew --console=plain assembleRelease :wear:assembleRelease

code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
name=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts | head -1)
tag="v$name"
out="build/release/$tag"
mkdir -p "$out"
cp app/build/outputs/apk/release/app-release.apk "$out/Stryde.apk"
cp "$out/Stryde.apk" "$out/Stryde-$name.apk"
# Same file under the 1.0.0 name, so links shared before the rename keep working.
cp "$out/Stryde.apk" "$out/DailyActive.apk"
sha=$(sha256sum "$out/Stryde.apk" | cut -d' ' -f1)
size=$(stat -c %s "$out/Stryde.apk")

python - "$out/latest.json" "$code" "$name" "$repo" "$tag" "$sha" "$size" "$notes" <<'EOF'
import json, sys
path, code, name, repo, tag, sha, size, notes = sys.argv[1:]
json.dump({
    "versionCode": int(code),
    "versionName": name,
    # Pinned to this tag, so the checksum always matches the file it describes.
    "apk": f"https://github.com/{repo}/releases/download/{tag}/Stryde.apk",
    "sha256": sha,
    "size": int(size),
    "notes": notes,
}, open(path, "w"), indent=2)
EOF

if gh release view "$tag" --repo "$repo" >/dev/null 2>&1; then
    echo "Release $tag already exists: bump versionName/versionCode first" >&2; exit 1
fi
git tag -a "$tag" -m "Stryde $name"
git push origin "$tag"
gh release create "$tag" --repo "$repo" --title "Stryde $name" --notes "${notes:-Stryde $name}" \
    "$out/Stryde.apk" "$out/Stryde-$name.apk" "$out/DailyActive.apk" "$out/latest.json"
echo "Published $tag: https://github.com/$repo/releases/latest/download/Stryde.apk"

# Zepp OS watch app (watch-zepp/): attach the .zab as well when Node.js is installed. Optional, so
# a PC without Node still publishes the APK. Stable link: releases/latest/download/Stryde-zepp.zab
if command -v npx >/dev/null 2>&1 && [ -f watch-zepp/package.json ]; then
    if (cd watch-zepp && npm ci --silent && npm test --silent && rm -rf dist && npm run build --silent >/dev/null); then
        cp watch-zepp/dist/*.zab "$out/Stryde-zepp.zab"
        gh release upload "$tag" --repo "$repo" "$out/Stryde-zepp.zab"
        echo "Attached the Zepp watch app: https://github.com/$repo/releases/latest/download/Stryde-zepp.zab"
    else
        echo "Zepp watch app build failed: $tag was published without Stryde-zepp.zab" >&2
    fi
fi

# Wear OS watch app (:wear): same key and applicationId as the phone app, which the Data Layer
# requires. Built above with the phone APK. Stable link: releases/latest/download/Stryde-Wear.apk
if [ -f wear/build/outputs/apk/release/wear-release.apk ]; then
    cp wear/build/outputs/apk/release/wear-release.apk "$out/Stryde-Wear.apk"
    gh release upload "$tag" --repo "$repo" "$out/Stryde-Wear.apk"
    echo "Attached the Wear OS app: https://github.com/$repo/releases/latest/download/Stryde-Wear.apk"
fi
