#!/bin/bash
# Release archive of the iPhone app WITHOUT any Apple account, certificate, profile or registered device.
# usage (in apps/ios, project generated): archive-release.sh <archive path> <derived data> <build number> <marketing version>
#
# Why not Xcode's own automatic archive: it signs the archive with a *development* profile, and Apple cannot make one without a
# registered iPhone ("Your team has no devices from which to generate a provisioning profile"). We have no iPhone. So:
#   1. archive ad hoc signed (CODE_SIGN_IDENTITY=-): no profile needed, and the entitlements (App Group, Push) are embedded in the
#      signature, which is what `xcodebuild -exportArchive` later preserves (an unsigned archive has none to preserve);
#   2. testflight.yml exports with automatic cloud signing: Xcode registers the App IDs and the App Group, makes the App Store
#      profiles (they need no devices) and signs with Apple's cloud-managed distribution certificate.
# If ad hoc signing is refused, the script falls back to an unsigned archive (CODE_SIGNING_ALLOWED=NO) so that the structure can
# still be proven, and says so (archive_mode=unsigned): such an archive carries no entitlements.
# Writes archive_mode=adhoc|unsigned to $GITHUB_ENV (and to stdout).
set -uo pipefail
ARCHIVE=${1:?archive path}; DD=${2:?derived data path}; BUILD=${3:?build number}; VERSION=${4:?marketing version}
LOG_DIR=$(dirname "$ARCHIVE")
common=(-project Autark.xcodeproj -scheme Autark -configuration Release -destination 'generic/platform=iOS'
        -derivedDataPath "$DD" CURRENT_PROJECT_VERSION="$BUILD" MARKETING_VERSION="$VERSION")
if ! command -v xcbeautify >/dev/null 2>&1; then brew install xcbeautify >/dev/null 2>&1 || true; fi
pretty() { if command -v xcbeautify >/dev/null 2>&1; then xcbeautify --renderer github-actions; else cat; fi; }

echo "== archive, ad hoc signed (no team, no profile, no device)"
rm -rf "$ARCHIVE"
xcodebuild archive "${common[@]}" -archivePath "$ARCHIVE" \
  CODE_SIGN_STYLE=Manual CODE_SIGN_IDENTITY=- DEVELOPMENT_TEAM= PROVISIONING_PROFILE_SPECIFIER= \
  2>&1 | tee "$LOG_DIR/archive-adhoc.log" | pretty
if [ "${PIPESTATUS[0]}" -eq 0 ] && [ -d "$ARCHIVE/Products/Applications/Autark.app" ]; then
  MODE=adhoc
else
  echo "::warning::the ad hoc signed archive failed (see the log above); trying an unsigned one to prove the structure"
  grep -E "error:" "$LOG_DIR/archive-adhoc.log" | sort -u | head -10 || true
  rm -rf "$ARCHIVE"
  xcodebuild archive "${common[@]}" -archivePath "$ARCHIVE" CODE_SIGNING_ALLOWED=NO \
    2>&1 | tee "$LOG_DIR/archive-unsigned.log" | pretty
  [ "${PIPESTATUS[0]}" -eq 0 ] && [ -d "$ARCHIVE/Products/Applications/Autark.app" ] || { echo "::error::no archive could be made"; exit 1; }
  MODE=unsigned
fi
echo "archive_mode=$MODE"
[ -z "${GITHUB_ENV:-}" ] || echo "ARCHIVE_MODE=$MODE" >> "$GITHUB_ENV"