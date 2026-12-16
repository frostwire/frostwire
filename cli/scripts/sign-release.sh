#!/bin/bash
# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
set -euo pipefail
tools=${FROSTWIRE_TOOLS_DIR:-"$HOME/workspace/frostwire-tools"}
signer="$tools/installer_builders/windows/clean-installer-jdk/release.py"
identity=${APP_SIGN_IDENTITY:-"Developer ID Application: FrostWire, LLC (KET68JTS3L)"}
# shellcheck disable=SC1091
source "$tools/installer_builders/macosx/frostwire-dmg-jre/notarytool-auth.sh"
for arch in arm64 x86_64; do
    file="$1/fw_macos.$arch"
    test "$(lipo -archs "$file")" = "$arch"
    codesign --force --timestamp --options runtime -s "$identity" "$file"
    codesign --verify --strict "$file"
    authority=$(codesign -dvv "$file" 2>&1)
    grep -F "Authority=$identity" <<<"$authority"
    ditto -c -k --keepParent "$file" "$file.zip"
    xcrun notarytool submit "$file.zip" "${NOTARY_AUTH_ARGS[@]}" --wait --output-format json |
        jq -e '.status == "Accepted"'
    mv "$file.zip" "$1/../notarized-$arch.zip"
done
python3 "$signer" --sign "$1/fw.exe"
python3 "$signer" --is-signed "$1/fw.exe"
