#!/usr/bin/env bash
# Same signed XPI for the local build and CI. Don't mix resources from older versions.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
version=1.75.0
sha=5b74415860456370644bd80f16125e865b0e6c356bb5dfcfb84069967eaa5287
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
xpi=${1:-"$tmp/ubo.xpi"}
if [[ -z ${1:-} ]]; then
    curl --fail --silent --show-error --location --retry 3 --output "$xpi" \
      "https://github.com/gorhill/uBlock/releases/download/$version/uBlock0_$version.firefox.signed.xpi"
fi
if command -v sha256sum >/dev/null; then
    hash=$(sha256sum <"$xpi")
else
    hash=$(shasum -a 256 <"$xpi")
fi
[[ ${hash%% *} = "$sha" ]] || { echo 'Некорректная сумма SHA-256 uBlock Origin' >&2; exit 1; }
unzip -q "$xpi" -d "$tmp/ublock"
test -s "$tmp/ublock/manifest.json"
rm -rf "$tmp/ublock/META-INF"
find "$tmp/ublock/_locales" -mindepth 1 -maxdepth 1 ! -name en ! -name ru -exec rm -rf {} +
mkdir -p "$root/app/src/main/assets"
rm -rf "$root/app/src/main/assets/ublock"
mv "$tmp/ublock" "$root/app/src/main/assets/ublock"
