#!/usr/bin/env bash
# Makes a release, in two steps:
#
#   scripts/release.sh prepare              Tests, builds and checks the version in app/build.gradle.kts.
#                                           Nothing leaves this computer.
#   scripts/release.sh publish notes.md     Pushes main, waits for GitHub's tests, and publishes what was
#                                           prepared with these release notes. TVs then offer it as an update.
#
# Both work on main with everything committed. The app shows the first four points ("- ...") of the notes.
# Needs JAVA_HOME (or java on the PATH), the Android SDK, the signing key, and gh signed in for publishing.
# Adapted from the script of Aurral TV by hjman65.
set -euo pipefail

REPO=Aminminminn/aurral-tv
PACKAGE=fr.aminminminn.aurraltv
# The certificate of every release. A TV refuses an update signed with another key.
CERTIFICATE=e1e95664237f631bfce3d829a5111c2c300585080036b19e003a44876388cc61

cd "$(dirname "$0")/.."
BUILT=app/build/outputs/apk/release

say() { printf '\n==> %s\n' "$*"; }
fail() { printf '\nStopped: %s\n' "$*" >&2; exit 1; }
usage() { sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }
sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }

VERSION=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' app/build.gradle.kts)
CODE=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' app/build.gradle.kts)
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "\"$VERSION\" isn't a version like 1.2.3."
TAG=v$VERSION
OUT=build/release/$VERSION
# The app looks for these names. The .dm files tell Android 9 to 11, and 12 and newer, what to compile while installing.
FILES=(aurral-tv.apk aurral-tv-android9.dm aurral-tv-android12.dm)

check_tree() {
    [ "$(git branch --show-current)" = main ] || fail "releases are made from main, and this is $(git branch --show-current)."
    [ -z "$(git status --porcelain)" ] || fail "there are changes that aren't committed."
    git fetch -q origin main --tags
    git merge-base --is-ancestor origin/main HEAD || fail "main on GitHub has commits this copy doesn't. Pull first."
    [ -z "$(git ls-remote origin "refs/tags/$TAG")" ] || fail "$TAG has been released already. Raise versionName and versionCode."
}

prepare() {
    check_tree
    [ -z "${JAVA_HOME:-}" ] || export PATH="$JAVA_HOME/bin:$PATH"
    command -v java >/dev/null || fail "Java wasn't found. Set JAVA_HOME."
    local sdk tools badging signer
    sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null | sed 's/\\\(.\)/\1/g' || true)}
    sdk=${sdk:-${LOCALAPPDATA:-}/Android/Sdk}
    tools=$(ls -d "${sdk//\\//}"/build-tools/* 2>/dev/null | sort -V | tail -1)
    [ -n "$tools" ] || fail "the Android SDK's build-tools weren't found. Set ANDROID_HOME."

    say "Testing and building $VERSION"
    ./gradlew --parallel --console=plain -q :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease

    say "Checking the APK"
    badging=$("$tools/aapt2" dump badging "$BUILT/app-release.apk" | sed -n 1p)
    [[ $badging == *"name='$PACKAGE' versionCode='$CODE' versionName='$VERSION'"* ]] || fail "the APK is something else: $badging"
    # Every signer, however this version of the tools words it.
    signer=$(java -jar "$tools/lib/apksigner.jar" verify --print-certs "$BUILT/app-release.apk" | tr -d '\r' | sed -nE 's/^(Signer #|V[0-9.]+ Signer).*certificate SHA-256 digest: //p' | sort -u)
    [ "$signer" = "$CERTIFICATE" ] || fail "the APK isn't signed with the release key, so TVs would refuse it."
    [ -z "$(git status --porcelain)" ] || fail "the build changed files in the repository."

    rm -rf "$OUT"
    mkdir -p "$OUT"
    cp "$BUILT/app-release.apk" "$OUT/${FILES[0]}"
    cp "$BUILT/baselineProfiles/1/app-release.dm" "$OUT/${FILES[1]}"
    cp "$BUILT/baselineProfiles/0/app-release.dm" "$OUT/${FILES[2]}"
    { git rev-parse HEAD; for f in "${FILES[@]}"; do sha256 "$OUT/$f"; done; } > "$OUT/built-from"
    say "Ready in $OUT. Try it on a TV, then: scripts/release.sh publish notes.md"
}

publish() {
    local notes=${1:-} commit run f
    [ -s "$notes" ] || fail "the release notes are missing or empty."
    gh auth status >/dev/null 2>&1 || fail "gh isn't signed in. Run: gh auth login"
    check_tree
    [ -f "$OUT/built-from" ] || fail "nothing is prepared. Run: scripts/release.sh prepare"
    commit=$(git rev-parse HEAD)
    { echo "$commit"; for f in "${FILES[@]}"; do sha256 "$OUT/$f"; done; } | cmp -s - "$OUT/built-from" || fail "there are commits since the APK was built, or it has changed. Prepare it again."
    { cat "$notes"; printf '\nSHA-256 of `aurral-tv.apk`: `%s`\n' "$(sha256 "$OUT/${FILES[0]}")"; } > "$OUT/notes.md"

    say "Pushing main"
    git push -q origin main
    say "Waiting for GitHub's tests"
    for _ in $(seq 24); do
        run=$(gh run list -R "$REPO" -w Tests -c "$commit" -L 1 --json databaseId --jq '.[0].databaseId // empty')
        [ -z "$run" ] || break
        sleep 5
    done
    [ -n "${run:-}" ] || fail "GitHub hasn't started its tests. Nothing is published."
    # Asked again and again rather than watched: a moment without a connection isn't a failed test.
    local result=
    for _ in $(seq 80); do
        result=$(gh run view "$run" -R "$REPO" --json status,conclusion --jq 'select(.status == "completed").conclusion' 2>/dev/null || true)
        [ -z "$result" ] || break
        sleep 15
    done
    [ -n "$result" ] || fail "GitHub's tests didn't end within 20 minutes, so nothing is published. Try publishing again later."
    [ "$result" = success ] || fail "GitHub's tests ended with \"$result\", so nothing is published: gh run view $run -R $REPO --log-failed"

    say "Publishing $TAG"
    # As a draft until every file is there, so that no TV finds half a release.
    gh release create "$TAG" "${FILES[@]/#/$OUT/}" -R "$REPO" --target "$commit" --title "Aurral for TV $VERSION" --notes-file "$OUT/notes.md" --draft >/dev/null
    gh release edit "$TAG" -R "$REPO" --draft=false --latest >/dev/null

    say "Checking the download"
    for f in "${FILES[@]}"; do
        curl -fsSL -m 120 -o "$OUT/downloaded" "https://github.com/$REPO/releases/latest/download/$f" || fail "$TAG is out, but $f can't be downloaded."
        [ "$(sha256 "$OUT/downloaded")" = "$(sha256 "$OUT/$f")" ] || fail "$TAG is out, but its $f isn't the one that was built. Look at it now."
    done
    rm "$OUT/downloaded"
    git fetch -q origin --tags
    say "$VERSION is out: https://github.com/$REPO/releases/tag/$TAG"
}

case ${1:-} in
    prepare) prepare ;;
    publish) publish "${2:-}" ;;
    *) usage ;;
esac
