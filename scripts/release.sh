#!/usr/bin/env bash
# Makes a release of the app (README, "Making a release").
#
#   scripts/release.sh <versionName> [--notes-it "..."] [--notes-en "..."] [--no-publish]
#   scripts/release.sh <versionName> --publish-only [--notes-it "..."] [--notes-en "..."]
#   scripts/release.sh <versionName> --verify [<direct.apk> <store.apk>]
#
# 1. versionCode + 1 and versionName in version.properties
# 2. assembleRelease, from scratch: the signed APKs of both builds
# 3. checks on both: id, version, our certificate, a v2 or v3 signature, no
#    list of dependencies encrypted for Google (F-Droid refuses it), no hash of
#    a commit; on the store build: no updater and no permission to install
# 4. dist/tidebox-<versionName>.apk (direct),
#    dist/tidebox-<versionName>-store.apk (store) and dist/SHA256SUMS, with
#    these two files only (to check them: cd dist && sha256sum -c SHA256SUMS)
# 5. commit of the new version (with CHANGELOG.md, if changed)
# 6. only when a server is set below: the direct APK is published there with
#    tidebox:app-release, for the phones paired with it
#
# If something fails or is interrupted before the commit, version.properties
# goes back to the old version and dist/ stays as it was.
#
# --publish-only repeats step 6 with the APK already in dist/.
#
# --verify checks that anyone can build a release again: it builds this
# checkout, which must be at that version with no changes, and compares the
# result with the two APKs in dist/, or with the two given. Everything but the
# signature must be the same. It needs no key, commits nothing and leaves dist/
# alone.
#
# Release notes: --notes-it / --notes-en, otherwise the section
# "## <versionName>" of CHANGELOG.md, with "### it" and "### en" inside.
#
# Needs Linux; --verify also needs Python 3.
#
# Settings, from the environment or from scripts/release.env (ignored by git;
# the environment wins):
#   JAVA_HOME, ANDROID_HOME   JDK 21 and the Android SDK without an NDK, like
#                             F-Droid: with others the APKs come out different
#   TIDEBOX_SIGNING           properties file of the signing key (README)
#   TIDEBOX_SIGNING_CERT      SHA-256 of the certificate of that key, when it is
#                             not the one in docs/fdroid/ (a fork, a rehearsal)
#   TIDEBOX_BUILD_LOCK        a file to hold a lock on while building, for
#                             machines that run other heavy jobs
# and for step 6, one of:
#   TIDEBOX_ARTISAN           path of artisan, run as the current user
#   TIDEBOX_APP_DIR           folder of the server on this machine, with
#                             artisan run through sudo as TIDEBOX_APP_USER
set -euo pipefail

usage() {
    awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"
}

# fail <message> [<exit code>]
fail() {
    echo "$1" >&2
    exit "${2:-1}"
}

NOTES_IT=""
NOTES_EN=""
NOTES_IT_SET=0
NOTES_EN_SET=0
PUBLISH=1
PUBLISH_ONLY=0
VERIFY=0
ARGS=()
while [ $# -gt 0 ]; do
    case "$1" in
        -h|--help) usage; exit ;;
        --notes-it) [ $# -ge 2 ] || fail "$1 needs a text." 2; NOTES_IT=$2; NOTES_IT_SET=1; shift 2 ;;
        --notes-it=*) NOTES_IT=${1#*=}; NOTES_IT_SET=1; shift ;;
        --notes-en) [ $# -ge 2 ] || fail "$1 needs a text." 2; NOTES_EN=$2; NOTES_EN_SET=1; shift 2 ;;
        --notes-en=*) NOTES_EN=${1#*=}; NOTES_EN_SET=1; shift ;;
        --no-publish) PUBLISH=0; shift ;;
        --publish-only) PUBLISH_ONLY=1; shift ;;
        --verify) VERIFY=1; shift ;;
        -*) fail "Unknown option: $1 (--help lists them)" 2 ;;
        *) ARGS+=("$1"); shift ;;
    esac
done
[ ${#ARGS[@]} -ge 1 ] || { usage >&2; exit 2; }

VERSION_NAME=${ARGS[0]}
if ! [[ $VERSION_NAME =~ ^[0-9]+\.[0-9]+\.[0-9]+([.-][0-9A-Za-z]+)*$ ]]; then
    fail "Not a valid versionName: $VERSION_NAME (for example 1.2.0)" 2
fi
if [ "$PUBLISH" = 0 ] && [ "$PUBLISH_ONLY" = 1 ]; then
    fail "--no-publish and --publish-only together do nothing." 2
fi
if [ "$VERIFY" = 1 ] && [ "$PUBLISH_ONLY" = 1 ]; then
    fail "--verify and --publish-only do not go together." 2
fi

DIRECT_NAME=tidebox-$VERSION_NAME.apk
STORE_NAME=tidebox-$VERSION_NAME-store.apk
OUT=dist/$DIRECT_NAME
OUT_STORE=dist/$STORE_NAME

# The APKs given to --verify, before leaving the current folder.
if [ "$VERIFY" = 1 ] && [ ${#ARGS[@]} -eq 3 ]; then
    OUT=$(realpath -- "${ARGS[1]}")
    OUT_STORE=$(realpath -- "${ARGS[2]}")
elif [ "$VERIFY" = 1 ] && [ ${#ARGS[@]} -ne 1 ]; then
    fail "--verify takes two APKs, the direct one and then the store one, or none." 2
elif [ ${#ARGS[@]} -ne 1 ]; then
    fail "Not expected: ${ARGS[1]}" 2
fi

ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

if [ -f scripts/release.env ]; then
    from_env=$(export -p | grep -E '^declare -x (JAVA_HOME|ANDROID_HOME|TIDEBOX_[A-Z_]+)=') || true
    set -a
    # shellcheck disable=SC1091
    . scripts/release.env
    set +a
    eval "$from_env"
fi

: "${JAVA_HOME:?Set JAVA_HOME to a JDK 21}"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
export JAVA_HOME ANDROID_HOME
export PATH="$JAVA_HOME/bin:$PATH"
BUILD_TOOLS=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1) || true
[ -n "$BUILD_TOOLS" ] || fail "No build-tools in $ANDROID_HOME"
[ -x "$BUILD_TOOLS/apksigner" ] || fail "No apksigner in $BUILD_TOOLS (this script needs Linux)"
[ -x "$JAVA_HOME/bin/jar" ] || fail "No jar in $JAVA_HOME/bin: JAVA_HOME must be a JDK."
PACKAGE=dev.tidebox.app
ARTISAN=${TIDEBOX_ARTISAN:-}
APP_DIR=${TIDEBOX_APP_DIR:-}
APP_USER=${TIDEBOX_APP_USER:-}
VERSION_FILE=version.properties

# What cleanup has to put right.
VERSION_WRITTEN=0  # version.properties has a version that is not committed
WORK=""            # temporary folder of the APKs being checked
PUBLISH_DIR=""     # temporary folder the server reads the APK from

# Ctrl+C, a closed terminal or a closed pipe (| tee) must go through cleanup.
exit_on_signals() {
    trap 'exit 129' HUP
    trap 'exit 130' INT
    trap 'exit 141' PIPE
    trap 'exit 143' TERM
}

ignore_signals() {
    trap '' HUP INT PIPE TERM
}

# Runs at every exit, whatever the reason.
cleanup() {
    local status=$? note="Not released: $VERSION_FILE is as it was."
    ignore_signals
    set +e
    [ "$VERSION_WRITTEN" = 0 ] || git checkout -q HEAD -- "$VERSION_FILE" ||
        note="Not released. Before trying again: git checkout HEAD -- $VERSION_FILE"
    [ -z "$WORK" ] || rm -rf "$WORK"
    [ -z "$PUBLISH_DIR" ] || rm -rf "$PUBLISH_DIR"
    [ "$VERSION_WRITTEN" = 0 ] || echo "$note" >&2
    exit "$status"
}
trap cleanup EXIT
exit_on_signals

# Section "### <language>" inside "## <version>" of the CHANGELOG.
changelog_notes() {
    [ -f CHANGELOG.md ] || return 0
    awk -v ver="$VERSION_NAME" -v lang="$1" '
        /^## / { insec = ($2 == ver); inlang = 0; next }
        insec && /^### / { inlang = ($2 == lang); next }
        insec && inlang { print }
    ' CHANGELOG.md | sed -e '/./,$!d' | sed -e :a -e '/^\n*$/{$d;N;ba' -e '}'
}

# Publishes $OUT with tidebox:app-release.
publish() {
    if [ -n "$ARTISAN" ]; then
        TIDEBOX_ANDROID_BUILD_TOOLS="$BUILD_TOOLS" php "$ARTISAN" tidebox:app-release "$ROOT/$OUT" --notes-it="$NOTES_IT" --notes-en="$NOTES_EN"
        return
    fi

    # A server installed on this machine: artisan runs as $APP_USER, who can
    # read neither this folder nor the SDK. The APK and the build-tools (the
    # server checks the APK with aapt2 and apksigner) go to a temporary folder
    # that user can read, deleted at the end. A cached configuration ignores
    # the environment: APP_CONFIG_CACHE names a file that does not exist, so
    # this one run reads .env plus the variables below. No file of the server
    # changes.
    local app_home
    if [ ! -f "$APP_DIR/artisan" ]; then
        echo "No $APP_DIR/artisan: check TIDEBOX_APP_DIR." >&2
        return 1
    fi
    app_home=$(getent passwd "$APP_USER" | cut -d: -f6) || true
    if [ -z "$APP_USER" ] || [ -z "$app_home" ]; then
        echo "TIDEBOX_APP_USER must name the user the server runs as." >&2
        return 1
    fi
    PUBLISH_DIR=$(mktemp -d /tmp/tidebox-publish.XXXXXX) || return 1
    if ! { cp -r "$BUILD_TOOLS" "$PUBLISH_DIR/build-tools" && cp "$OUT" "$PUBLISH_DIR/" && chmod -R a+rX "$PUBLISH_DIR"; }; then
        echo "Could not prepare $PUBLISH_DIR for $APP_USER." >&2
        return 1
    fi
    (cd / && sudo -u "$APP_USER" env -C "$APP_DIR" HOME="$app_home" \
        APP_CONFIG_CACHE="$PUBLISH_DIR/no-config-cache.php" \
        TIDEBOX_ANDROID_BUILD_TOOLS="$PUBLISH_DIR/build-tools" \
        JAVA_HOME="$JAVA_HOME" PATH="$JAVA_HOME/bin:/usr/local/bin:/usr/bin:/bin" \
        php artisan tidebox:app-release "$PUBLISH_DIR/$DIRECT_NAME" \
        --notes-it="$NOTES_IT" --notes-en="$NOTES_EN")
}

read_notes() {
    [ "$NOTES_IT_SET" = 1 ] || NOTES_IT=$(changelog_notes it)
    [ "$NOTES_EN_SET" = 1 ] || NOTES_EN=$(changelog_notes en)
    if [ -z "$NOTES_IT" ] && [ -z "$NOTES_EN" ]; then
        fail "No release notes: use --notes-it/--notes-en or the section \"## $VERSION_NAME\" of CHANGELOG.md."
    fi
}

# unpack <apk> <folder>: the code of the APK goes in <folder>.dex
unpack() {
    mkdir "$2"
    (cd "$2" && "$JAVA_HOME/bin/jar" xf "$ROOT/$1")
    cat "$2"/classes*.dex > "$2.dex"
}

# Two marks of the updater that shrinking the code cannot rename: the Android
# class that installs packages and the address that has the updates. The direct
# build must have both, otherwise the search in the store build proves nothing.
UPDATER_MARKS=(Landroid/content/pm/PackageInstaller app/android/latest)

check_direct_code() {
    local mark
    for mark in "${UPDATER_MARKS[@]}"; do
        grep -qaF "$mark" "$WORK/direct.dex" ||
            fail "No \"$mark\" in $DIRECT_NAME: either it is not the direct build, or this search must be corrected."
    done
}

if [ "$PUBLISH_ONLY" = 1 ]; then
    [ -n "$ARTISAN$APP_DIR" ] || fail "No server set: TIDEBOX_ARTISAN or TIDEBOX_APP_DIR."
    [ -f "$OUT" ] || fail "No $OUT: build the version first, without --publish-only."
    # Phones that got the store build from here would never update again.
    WORK=$(mktemp -d dist/.new.XXXXXX)
    unpack "$OUT" "$WORK/direct"
    check_direct_code
    if grep -qsF "  $DIRECT_NAME" dist/SHA256SUMS; then
        (cd dist && grep -F "  $DIRECT_NAME" SHA256SUMS | sha256sum --quiet -c -) || fail "$OUT is not the one in dist/SHA256SUMS."
    fi
    read_notes
    publish
    exit
fi

# F-Droid builds with JDK 21 and no NDK. Another JDK makes other code, and with
# an NDK the Android plugin strips the .so files of the libraries.
JAVA_MAJOR=$("$JAVA_HOME/bin/java" -version 2>&1 | sed -n 's/.* version "\([0-9]*\).*/\1/p') || true
[ "$JAVA_MAJOR" = 21 ] || fail "JAVA_HOME must be a JDK 21, and $JAVA_HOME is ${JAVA_MAJOR:-not a JDK}."
for ndk in "$ANDROID_HOME/ndk" "$ANDROID_HOME/ndk-bundle"; do
    [ -z "$(ls -A "$ndk" 2>/dev/null)" ] || fail "The Android SDK must have no NDK, and there is one in $ndk."
done

# local.properties can name another SDK, and Gradle would believe that one.
[ ! -e local.properties ] || fail "Remove local.properties: the Android SDK is the one in ANDROID_HOME."

# From scratch, as in a fresh clone: nothing left by an earlier build may end up
# in the APKs. The JDK is named here because a gradle.properties of the user can
# name another one. Without a daemon nothing keeps running after the build.
build() {
    local lock=()
    [ -z "${TIDEBOX_BUILD_LOCK:-}" ] || lock=(flock "$TIDEBOX_BUILD_LOCK")
    "${lock[@]}" ./gradlew --no-daemon --console=plain -Dorg.gradle.java.home="$JAVA_HOME" --rerun-tasks assembleRelease
}

# The APK Gradle has just written for a build (direct or store). Its name says
# whether it is signed, so it is read from the file Gradle leaves beside it.
built_apk() {
    local dir=app/build/outputs/apk/$1/release name
    name=$(sed -n 's/.*"outputFile": *"\([^"]*\)".*/\1/p' "$dir/output-metadata.json")
    [ -n "$name" ] && [ -f "$dir/$name" ] || fail "No APK in $dir"
    echo "$dir/$name"
}

# Everything must be in git, new files too: what is not there ends up in the
# APKs, and nobody else can build them. This is true of ignored files too, among
# the sources. Only the CHANGELOG may be waiting for the commit of the release.
CHANGES=$(git status --porcelain && git status --porcelain --ignored -- app/src | grep '^!!' || [ $? = 1 ])
[ "$VERIFY" = 1 ] || CHANGES=$(grep -v '^.. CHANGELOG\.md$' <<<"$CHANGES") || true
[ -z "$CHANGES" ] || fail "There are uncommitted changes, or files that are not in git:
$CHANGES"

OLD_CODE=$(sed -n 's/^versionCode=\([0-9]*\)[[:space:]]*$/\1/p' "$VERSION_FILE")
OLD_NAME=$(sed -n 's/^versionName=\(.*\)$/\1/p' "$VERSION_FILE" | tr -d '[:space:]')
[ -n "$OLD_CODE" ] || fail "No versionCode in $VERSION_FILE"

if [ "$VERIFY" = 1 ]; then
    command -v python3 >/dev/null || fail "--verify needs Python 3."
    [ "$OLD_NAME" = "$VERSION_NAME" ] || fail "This checkout is version $OLD_NAME: check out the tag of $VERSION_NAME first."
    for apk in "$OUT" "$OUT_STORE"; do
        [ -f "$apk" ] || fail "No $apk to compare with."
    done
    echo "Building $VERSION_NAME ($OLD_CODE) again, to compare it"
    unset TIDEBOX_SIGNING
    build
    BUILT_DIRECT=$(built_apk direct)
    BUILT_STORE=$(built_apk store)
    status=0
    python3 scripts/apk-diff.py "$OUT" "$BUILT_DIRECT" || status=1
    python3 scripts/apk-diff.py "$OUT_STORE" "$BUILT_STORE" || status=1
    exit "$status"
fi

if [ "$OLD_NAME" = "$VERSION_NAME" ]; then
    fail "The current version is already $VERSION_NAME (to publish it again: --publish-only; to check it: --verify)."
fi
NEW_CODE=$((OLD_CODE + 1))

read_notes
# The stores read their notes from the tagged commit.
for language in en-US it-IT; do
    notes=fastlane/metadata/android/$language/changelogs/$NEW_CODE.txt
    [ -s "$notes" ] || fail "No notes for the stores: write $notes and commit it."
    [ "$(LC_ALL=C.UTF-8 wc -m < "$notes")" -le 500 ] || fail "$notes is longer than 500 characters."
done

RELEASE_CERT=${TIDEBOX_SIGNING_CERT:-$(sed -n 's/^AllowedAPKSigningKeys: *//p' docs/fdroid/$PACKAGE.yml)}
[[ $RELEASE_CERT =~ ^[0-9a-f]{64}$ ]] || fail "No certificate to compare with: AllowedAPKSigningKeys in docs/fdroid/$PACKAGE.yml, or TIDEBOX_SIGNING_CERT."

echo "Release $VERSION_NAME (versionCode $NEW_CODE, was $OLD_NAME/$OLD_CODE)"

VERSION_WRITTEN=1
cat > "$VERSION_FILE" <<EOF
# Version of the app, written by scripts/release.sh and read by app/build.gradle.kts.
versionCode=$NEW_CODE
versionName=$VERSION_NAME
EOF

build

# number_at <file> <offset> <bytes, 4 or 8>
number_at() {
    od -An -v --endian=little -t "u$3" -j "$2" -N "$3" "$1" | tr -d ' '
}

# The ids of what the signing block of an APK contains, one per line. The block
# comes right before the directory of the ZIP: its size (8 bytes), the parts
# (each with its size in 8 bytes, its id in 4 and the content), the size again,
# "APK Sig Block 42". The size does not count its own first 8 bytes.
signing_block_ids() {
    local apk=$1 end directory at last
    # The last 22 bytes of a ZIP without a comment say where the directory is.
    end=$(($(stat -c %s "$apk") - 22))
    [ "$(number_at "$apk" "$end" 4)" = $((0x06054b50)) ] || fail "${apk##*/} does not end as an APK should."
    directory=$(number_at "$apk" $((end + 16)) 4)
    # "Block 42", read as a number.
    [ "$(number_at "$apk" $((directory - 8)) 8)" = $((0x3234206b636f6c42)) ] || fail "${apk##*/} has no signing block."
    last=$((directory - 24))
    at=$((directory - $(number_at "$apk" "$last" 8)))
    while [ "$at" -lt "$last" ]; do
        printf '%08x\n' "$(number_at "$apk" $((at + 8)) 4)"
        at=$((at + 8 + $(number_at "$apk" "$at" 8)))
    done
    [ "$at" -eq "$last" ] || fail "The signing block of ${apk##*/} is broken."
}

# The checks that are the same for both builds.
check_apk() {
    local apk=$1 report certificate badging ids
    if ! report=$("$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$apk" 2>&1); then
        fail "$(grep -v '^WARNING' <<<"$report")
${apk##*/} has no valid signature: is TIDEBOX_SIGNING set?"
    fi
    grep -q '^Verified using v[23] scheme .*: true' <<<"$report" || fail "${apk##*/} has no v2 or v3 signature."
    certificate=$(sed -n 's/.*certificate SHA-256 digest: *//p' <<<"$report" | sort -u)
    [ "$certificate" = "$RELEASE_CERT" ] || fail "${apk##*/} is signed with another key.
Its certificate: $certificate
Expected:        $RELEASE_CERT"

    badging=$("$BUILD_TOOLS/aapt2" dump badging "$apk" | sed -n 1p)
    case "$badging" in
        "package: name='$PACKAGE' versionCode='$NEW_CODE' versionName='$VERSION_NAME'"*) ;;
        *) fail "Unexpected id or version in ${apk##*/}: $badging" ;;
    esac

    ids=$(signing_block_ids "$apk")
    case "$ids" in
        *504b4453*) fail "${apk##*/} has the list of dependencies encrypted for Google: see dependenciesInfo in app/build.gradle.kts." ;;
    esac
}

# Inside dist/, so that the APKs only need a new name at the end.
mkdir -p dist
WORK=$(mktemp -d dist/.new.XXXXXX)
BUILT_DIRECT=$(built_apk direct)
BUILT_STORE=$(built_apk store)
cp "$BUILT_DIRECT" "$WORK/$DIRECT_NAME"
cp "$BUILT_STORE" "$WORK/$STORE_NAME"

check_apk "$WORK/$DIRECT_NAME"
check_apk "$WORK/$STORE_NAME"

STORE_PERMISSIONS=$("$BUILD_TOOLS/aapt2" dump permissions "$WORK/$STORE_NAME")
case "$STORE_PERMISSIONS" in
    *INSTALL_PACKAGES*|*UPDATE_PACKAGES*) fail "The store build must not be able to install packages." ;;
esac

unpack "$WORK/$DIRECT_NAME" "$WORK/direct"
unpack "$WORK/$STORE_NAME" "$WORK/store"

# It would be the commit before the release: a build from the tag has another.
for name in direct store; do
    [ ! -e "$WORK/$name/META-INF/version-control-info.textproto" ] ||
        fail "The $name build has the hash of a commit: see vcsInfo in app/build.gradle.kts."
done

check_direct_code
for mark in "${UPDATER_MARKS[@]}"; do
    ! grep -qaF "$mark" "$WORK/store.dex" || fail "The store build contains the updater: \"$mark\"."
done

(cd "$WORK" && sha256sum "$DIRECT_NAME" "$STORE_NAME" > SHA256SUMS)

# Commit and files together, without interruptions.
ignore_signals
git add "$VERSION_FILE"
[ ! -f CHANGELOG.md ] || git add CHANGELOG.md
git commit -q -m "Release $VERSION_NAME ($NEW_CODE)"
VERSION_WRITTEN=0
mv -f "$WORK/$DIRECT_NAME" "$WORK/$STORE_NAME" "$WORK/SHA256SUMS" dist/
exit_on_signals

cat dist/SHA256SUMS
echo "Signed with $RELEASE_CERT"
echo "Commit: $(git log --oneline -1)"

if [ "$PUBLISH" = 1 ] && [ -n "$ARTISAN$APP_DIR" ]; then
    if ! publish; then
        echo "Not published; the commit of the version stays. Once the problem is solved, repeat only:" >&2
        echo "  scripts/release.sh $VERSION_NAME --publish-only" >&2
        exit 1
    fi
else
    echo "Not published to a server."
fi
echo "Next: tag this commit v$VERSION_NAME, then git push with the tag"
