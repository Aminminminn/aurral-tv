#!/usr/bin/env bash
# Makes a release of Aurral TV, in two steps:
#
#   scripts/release.sh prepare 0.6.6            Raise the version, commit it, then test, build
#                                               and check the APK. Nothing leaves this computer.
#   scripts/release.sh publish 0.6.6 notes.md   Push, wait for GitHub's tests, and publish
#                                               the prepared APK with these release notes.
#
# Both work on main with everything committed. The Downloader line and the APK's
# checksum are added to the notes. Needs JAVA_HOME (or java on the PATH), the
# Android SDK from local.properties or ANDROID_HOME, the signing key in
# keystore.properties, and gh signed in for publishing.
set -euo pipefail

REPO=hjman65/Aurral-Google-TV
DOWNLOADER_CODE=4049513
# The certificate of every release. A TV refuses an update signed with another key.
CERTIFICATE=ee90d2ea6102c3c6e5d64fc92cdbafe0ba3745fa38cda80a0cecd5a28f8c3ba3

cd "$(dirname "$0")/.."
GRADLE_FILE=app/build.gradle.kts
BUILT=app/build/outputs/apk/release/app-release.apk

say() { printf '\n==> %s\n' "$*"; }
fail() { printf '\nStopped: %s\n' "$*" >&2; exit 1; }
usage() { sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }

[ $# -ge 2 ] || usage
STEP=$1
VERSION=$2
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "\"$VERSION\" isn't a version like 0.6.6."
TAG=v$VERSION
OUT=build/release/$VERSION
APK=$OUT/aurral-tv.apk

version_name() { sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$GRADLE_FILE"; }
version_code() { sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' "$GRADLE_FILE"; }
sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }

check_tree() {
    [ "$(git branch --show-current)" = main ] || fail "releases are made from main, and this is $(git branch --show-current)."
    [ -z "$(git status --porcelain)" ] || fail "there are changes that aren't committed. Commit or stash them first."
    git fetch -q origin main --tags
    git merge-base --is-ancestor origin/main HEAD || fail "main on GitHub has commits this copy doesn't. Pull first."
    [ -z "$(git tag -l "$TAG")" ] || fail "$TAG has been released already."
}

prepare() {
    check_tree
    [ -f keystore.properties ] || fail "keystore.properties is missing, so the APK would be signed with a debug key."
    if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
    command -v java >/dev/null || fail "Java wasn't found. Set JAVA_HOME."
    local sdk tools current
    sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null || true)}
    tools=$(ls -d "$sdk"/build-tools/* 2>/dev/null | sort -V | tail -1)
    [ -n "$tools" ] || fail "the Android SDK's build-tools weren't found. Set ANDROID_HOME."

    current=$(version_name)
    if [ "$current" = "$VERSION" ]; then
        say "The version is $VERSION already"
    else
        [ "$(printf '%s\n%s\n' "$current" "$VERSION" | sort -V | tail -1)" = "$VERSION" ] || fail "$VERSION is older than $current."
        say "Raising the version from $current to $VERSION"
        # Not sed -i, which macOS spells differently.
        sed -e "s/^\( *versionName = \)\"$current\"$/\1\"$VERSION\"/" \
            -e "s/^\( *versionCode = \)$(version_code)$/\1$(($(version_code) + 1))/" "$GRADLE_FILE" > "$GRADLE_FILE.new"
        cat "$GRADLE_FILE.new" > "$GRADLE_FILE"
        rm "$GRADLE_FILE.new"
        [ "$(version_name)" = "$VERSION" ] || fail "the version in $GRADLE_FILE couldn't be changed."
        git commit -q -m "Release $VERSION" -- "$GRADLE_FILE"
    fi

    say "Testing and building"
    ./gradlew --parallel :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease

    say "Checking the APK"
    local badging signer
    badging=$("$tools/aapt2" dump badging "$BUILT" | sed -n 1p)
    [[ $badging == *"name='com.aurral.tv' versionCode='$(version_code)' versionName='$VERSION'"* ]] || fail "the APK is something else: $badging"
    # Every signer, however this version of the tools words it.
    signer=$("$tools/apksigner" verify --print-certs "$BUILT" | sed -nE 's/^(Signer #|V[0-9.]+ Signer).*certificate SHA-256 digest: //p' | sort -u)
    [ "$signer" = "$CERTIFICATE" ] || fail "the APK isn't signed with the release key, so TVs would refuse it."
    [ -z "$(git status --porcelain)" ] || fail "the build changed files in the repository."

    mkdir -p "$OUT"
    cp "$BUILT" "$APK"
    # What the APK was built from, for publishing to compare.
    printf '%s %s\n' "$(git rev-parse HEAD)" "$(sha256 "$APK")" > "$OUT/built-from"
    say "Ready: $APK (version code $(version_code))"
    echo "Nothing has been published. Try it on a TV, then: scripts/release.sh publish $VERSION notes.md"
}

publish() {
    local notes=${1:-} commit sum built_commit built_sum run latest
    [ -n "$notes" ] || usage
    [ -s "$notes" ] || fail "the release notes, $notes, are missing or empty."
    command -v gh >/dev/null || fail "gh wasn't found."
    gh auth status >/dev/null 2>&1 || fail "gh isn't signed in. Run: gh auth login"
    check_tree
    [ -f "$OUT/built-from" ] && [ -f "$APK" ] || fail "nothing is prepared. Run: scripts/release.sh prepare $VERSION"
    commit=$(git rev-parse HEAD)
    sum=$(sha256 "$APK")
    read -r built_commit built_sum < "$OUT/built-from"
    [ "$built_commit" = "$commit" ] || fail "there are commits since the APK was built. Prepare it again."
    [ "$built_sum" = "$sum" ] || fail "the APK has changed since it was built. Prepare it again."

    {
        printf '> **Install on your TV:** open the Downloader app, enter **%s** and press **Go**.\n\n' "$DOWNLOADER_CODE"
        cat "$notes"
        printf '\nSHA-256 of `aurral-tv.apk`: `%s`\n' "$sum"
    } > "$OUT/notes.md"

    say "Pushing main"
    git push -q origin main

    say "Waiting for GitHub's tests"
    run=
    for _ in $(seq 24); do
        run=$(gh run list -R "$REPO" -w Tests -c "$commit" -L 1 --json databaseId --jq '.[0].databaseId // empty')
        [ -z "$run" ] || break
        sleep 5
    done
    [ -n "$run" ] || fail "GitHub hasn't started its tests. Nothing is published; try publishing again later."
    gh run watch "$run" -R "$REPO" --exit-status --interval 10 >/dev/null || fail "GitHub's tests failed, so nothing is published: gh run view $run -R $REPO --log-failed"

    say "Publishing $TAG"
    gh release create "$TAG" "$APK" -R "$REPO" --target "$commit" --title "Aurral TV $VERSION" --notes-file "$OUT/notes.md" --latest

    say "Checking the download"
    latest=$OUT/downloaded.apk
    curl -fsSL -m 120 -o "$latest" "https://github.com/$REPO/releases/download/$TAG/aurral-tv.apk" || fail "$TAG is published, but its APK couldn't be downloaded to check it."
    [ "$(sha256 "$latest")" = "$sum" ] || fail "$TAG is published, but its download isn't the APK that was built. Look at it now."
    rm "$latest"
    git fetch -q origin --tags
    say "Aurral TV $VERSION is out: https://github.com/$REPO/releases/tag/$TAG"
}

case $STEP in
    prepare) prepare ;;
    publish) publish "${3:-}" ;;
    *) usage ;;
esac
