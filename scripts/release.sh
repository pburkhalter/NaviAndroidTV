#!/usr/bin/env bash
# A release from this Mac, without GitHub Actions (docs/install.md → Releases → From the Mac): the same tests, build,
# signature, files and notes as .github/workflows/build.yml, then the tag and the GitHub release (gh CLI).
#   scripts/release.sh v1.4             test, build, sign, tag, push the tag, publish the release
#   scripts/release.sh v1.4 --dry-run   everything up to the files in build/release/v1.4/ — no tag, nothing pushed
#   scripts/release.sh v1.4 --no-tests  skip Go's and the JVM tests (they just ran)
# Needs: a clean tree whose HEAD is origin/main, the release key of scripts/sign.sh
# (~/.config/navi/release-signing.properties or NAVI_KEYSTORE…), gh logged in.
set -euo pipefail
cd "$(dirname "$0")/.."

tag="${1:-}"; shift || true
dry=0; tests=1
for a in "$@"; do
  case "$a" in
    --dry-run) dry=1 ;;
    --no-tests) tests=0 ;;
    *) echo "release.sh: unknown option $a" >&2; exit 1 ;;
  esac
done
case "$tag" in v[0-9]*) ;; *) echo "usage: scripts/release.sh v<version> [--dry-run] [--no-tests]" >&2; exit 1 ;; esac

. scripts/env.sh

# The APK must be the commit everyone can see: nothing uncommitted, nothing unpushed.
[ -z "$(git status --porcelain)" ] || { echo "release.sh: uncommitted changes" >&2; exit 1; }
git fetch -q origin main
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "release.sh: HEAD is not origin/main (push first)" >&2; exit 1; }
if git rev-parse -q --verify "refs/tags/$tag" >/dev/null; then
  [ "$(git rev-parse "$tag^{commit}")" = "$(git rev-parse HEAD)" ] || { echo "release.sh: $tag exists on another commit" >&2; exit 1; }
fi
# A debug-signed APK never becomes a release (a TV with a release-signed Navi would refuse it anyway).
if [ -z "${NAVI_KEYSTORE:-}" ] && [ ! -f "$HOME/.config/navi/release-signing.properties" ]; then
  echo "release.sh: no release key (NAVI_KEYSTORE or ~/.config/navi/release-signing.properties)" >&2; exit 1
fi

if [ "$tests" = 1 ]; then
  go test -C plugins/tailscale/go ./...
  ./gradlew -q testReleaseUnitTest
fi
NAVI_VERSION="$tag" ./gradlew -q assembleRelease

out="build/release/$tag"
rm -rf "$out"; mkdir -p "$out"
scripts/sign.sh app/build/outputs/apk/release/app-release.apk "$out/navi.apk"
cp "$out/navi.apk" "$out/navi-$tag.apk"

# What Navi's self-update reads first (app/src/full/…/update/Updater): the same fields as the workflow writes.
python3 -I - "$tag" "$out" "$(shasum -a 256 "$out/navi.apk" | cut -d' ' -f1)" <<'EOF'
import json, sys
tag, out, sha = sys.argv[1:4]
e = json.load(open("app/build/outputs/apk/release/output-metadata.json"))["elements"][0]
if e["versionName"] != tag.removeprefix("v"):
    sys.exit("release.sh: the APK's versionName %s is not %s" % (e["versionName"], tag))
json.dump({"versionCode": e["versionCode"], "versionName": e["versionName"], "tag": tag,
           "apk": "navi-%s.apk" % tag, "sha256": sha}, open(out + "/version.json", "w"), indent=2)
open(out + "/version.json", "a").write("\n")
EOF
(cd "$out" && shasum -a 256 "navi-$tag.apk" navi.apk version.json > SHA256SUMS)

repo="$(gh repo view --json nameWithOwner -q .nameWithOwner)"
prev="$(git describe --tags --abbrev=0 --match 'v*' --exclude "$tag" HEAD 2>/dev/null || true)"
{
  echo "Install or update on an Android TV: [docs/install.md](https://github.com/$repo/blob/$tag/docs/install.md)."
  echo
  if [ -n "$prev" ]; then
    echo "Changes since $prev:"
    echo
    git log --no-merges --format='- %s' "$prev..HEAD"
  else
    echo "The first release ($(git rev-list --count HEAD) commits)."
  fi
} > "$out/notes.md"

cat "$out/version.json"
if [ "$dry" = 1 ]; then
  echo "dry run: files in $out, nothing tagged or published"; exit 0
fi

git rev-parse -q --verify "refs/tags/$tag" >/dev/null || git tag "$tag"
git push -q origin "$tag"
files=("$out/navi-$tag.apk" "$out/navi.apk" "$out/version.json" "$out/SHA256SUMS")
if gh release view "$tag" >/dev/null 2>&1; then
  gh release upload "$tag" "${files[@]}" --clobber
  gh release edit "$tag" --notes-file "$out/notes.md"
else
  gh release create "$tag" "${files[@]}" --title "Navi $tag" --notes-file "$out/notes.md"
fi
echo "released $tag: https://github.com/$repo/releases/tag/$tag"
