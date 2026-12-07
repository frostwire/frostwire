---
name: frostwire-desktop-release
description: Use when asked to release, ship, tag, sign, notarize or package FrostWire Desktop. The release is NOT done from this repo - it is scripted in frostwire-tools because it involves signing secrets. Points to the right skill and commands and lists the rules that apply here.
---

# FrostWire Desktop release: use frostwire-tools

Do not improvise a release from this repository. Signing (Apple Developer ID and notarization,
the DigiCert hardware token with `jsign`, GPG) and the private installer staging live in
`~/workspace/frostwire-tools` and in CI secrets, never in this repo.

## What to use

1. Load the skill `frostwire-release-pipeline` (source: `frostwire-tools/skills/frostwire-release-pipeline/SKILL.md`,
   also in the MentisDB skill registry). Section 3.1 is FrostWire Desktop.
2. From `~/workspace/frostwire-tools`: `make desktop-release-preflight`, `make desktop-release-status`,
   `make desktop-release`. The script is `installer_builders/macosx/frostwire-dmg-jre/release`
   (phases linux, mac-arm64, mac-x86_64, windows, upload, publish, website, deploy). CI doc:
   `installer_builders/CI.md`.
3. Changelog: `desktop/changelog.txt` header must match `FrostWireUtils.FROSTWIRE_VERSION` and
   `BUILD_NUMBER` (`DesktopReleasePackagingStructureTest` enforces it).

## Rules that apply here

- Never create, move or delete a release tag, and never start a release, unless the maintainer asks.
  The signed tag `frostwire-desktop-X.Y.Z-build-N` is created by the maintainer.
- Never read, print, copy or ask for signing credentials, tokens or keys. The Windows step needs the
  maintainer's token plugged in; the publish and deploy phases ask before they run.
- CI must be green on the exact commit that gets tagged (`gh run list --branch master`): `desktop tests`,
  `Build` and `android unit tests`. Red CI is never "pre-existing".
- Fixes landing after the tag wait for the next weekly release.
