#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
repo=pixelkarma/picpop
fail() { echo "PicPop: $*" >&2; exit 1; }

version=$(cat VERSION)
[[ $version =~ ^(0|[1-9][0-9]{0,3})[.]([0-9]{1,5})$ ]] || fail "Check the major.minor number in VERSION"
major=${BASH_REMATCH[1]}
minor=${BASH_REMATCH[2]}
code=$((major * 100000 + 10#$minor))
[[ $# -le 1 ]] || fail "Use one option at a time."
case "${1:-}" in
  --bump-only)
    next=$((10#$minor + 1))
    (( next < 100000 )) || fail "Increase the major version in VERSION."
    printf '%s.%0*d\n' "$major" "${#minor}" "$next" > VERSION
    echo "Updated VERSION to $(cat VERSION)"
    exit 0 ;;
  --dry-run) preview=true ;;
  "") preview=false ;;
  *) fail "Usage: ./deploy.sh [--dry-run|--bump-only]" ;;
esac
(( code > 0 )) || fail "Android version code must be positive."
tag="v$version"
asset="build/PicPop-$version.apk"
commit=$(git rev-parse HEAD)
echo "PicPop $version • $repo • $tag • $asset"
if $preview; then
  echo "Would test, build, sign, push main and publish the release for $commit."
  exit 0
fi

check_tree() {
  [[ $(git branch --show-current) == main && $(git rev-parse HEAD) == "$commit" ]] || fail "Run from main and keep HEAD unchanged."
  [[ -z $(git status --porcelain) ]] || fail "Commit or stash changes before releasing."
}
check_tree
case "$(git remote get-url --push origin)" in
  "git@github.com:$repo.git"|"git@github.com:$repo"|"https://github.com/$repo.git"|"https://github.com/$repo") ;;
  *) fail "Expected origin to point to github.com/$repo" ;;
esac
command -v gh >/dev/null || fail "Install GitHub CLI and run gh auth login."
gh auth status --active --hostname github.com >/dev/null || fail "Run gh auth login."
remote_tag=$(git ls-remote origin "refs/tags/$tag")
[[ -z $remote_tag ]] || fail "$tag exists. Run ./deploy.sh --bump-only and commit VERSION for the next release."

if [[ -z ${JAVA_HOME:-} && -d /opt/homebrew/opt/openjdk@17 ]]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
fi
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
tools="$ANDROID_HOME/build-tools/35.0.0"
[[ -x "$tools/apksigner" ]] || fail "Set ANDROID_HOME and install Android build tools 35.0.0."
if [[ -z ${GRADLE_USER_HOME:-} && -d .gradle-user ]]; then export GRADLE_USER_HOME="$PWD/.gradle-user"; fi
./gradlew :app:testDebugUnitTest :app:assembleRelease
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
[[ -s "$unsigned" ]] || fail "No unsigned release APK found."

# Create the signing identity once, outside the checkout. Never replace a missing key silently.
keys="$HOME/.android/picpop-release"
if [[ -d "$PWD/.picpop-release" ]]; then keys="$PWD/.picpop-release"; fi
store="$keys/picpop.p12"
pass="$keys/password"
if [[ ! -d $keys ]]; then
  previous=$(git ls-remote --tags origin 'refs/tags/v*')
  [[ -z $previous ]] || fail "Restore the signing directory at $keys from backup."
  (
    umask 077
    mkdir -p "$HOME/.android"
    mkdir "$keys"
    openssl rand -hex 32 > "$pass"
    keytool -genkeypair -keystore "$store" -storetype PKCS12 -storepass:file "$pass" \
      -keypass:file "$pass" -alias picpop -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=pixelkarma"
  )
  echo "Back up $keys securely. Future updates require this key."
fi
[[ -s $store && -s $pass ]] || fail "Restore the signing key and password in $keys."
mkdir -p build
"$tools/zipalign" -c -P 16 4 "$unsigned"
"$tools/apksigner" sign --ks "$store" --ks-key-alias picpop --ks-pass "file:$pass" --out "$asset" "$unsigned"
"$tools/apksigner" verify "$asset"
badging=$("$tools/aapt" dump badging "$asset")
[[ $badging == *"name='com.pixelkarma.picpop'"* && $badging == *"versionName='$version'"* && $badging == *"versionCode='$code'"* && $badging != *application-debuggable* ]] || fail "Unexpected APK identity or debug build."
check_tree
git push origin "$commit:refs/heads/main"
gh release create "$tag" "$asset" --repo "$repo" --target "$commit" --title "PicPop $version" --generate-notes
