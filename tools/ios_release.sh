#!/bin/bash
# Archives Mnemo for the App Store and uploads the build to App Store Connect.
#
#   tools/ios_release.sh            gate, xcodegen, archive, export + upload
#   tools/ios_release.sh --check    gate, xcodegen and the resolved signing settings only;
#                                   nothing is archived or uploaded
#
# Inputs (environment):
#   DEVELOPER_DIR   Xcode to use. Default /Applications/Xcode.app/Contents/Developer.
#                   App Store uploads need Xcode 26 or newer (since 28 Apr 2026).
#   ASC_KEY_ID      App Store Connect API key id
#   ASC_ISSUER_ID   App Store Connect issuer id
#   ASC_KEY_PATH    path to the AuthKey_<id>.p8 file (kept in the secrets repo, never here)
#                   Without all three, Xcode's signed-in account is used instead; it must
#                   list team J52ZSQ2DD2 (Xcode → Settings → Accounts).
#   BUILD_NUMBER    optional; defaults to the current time as yyyyMMddHHmm, which is what
#                   makes every upload newer than the last one
#
# Signing is automatic with team J52ZSQ2DD2 only. The team is passed on the command line
# and checked again on the finished archive, so an organisation team can never sign it.
set -euo pipefail

TEAM_ID="J52ZSQ2DD2"
BUNDLE_ID="in.vickyapp.mnemo"

REPO="$(cd "$(dirname "$0")/.." && pwd)"
IOS="$REPO/ios"
OUT="$IOS/build/release"
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"

say() { echo "ios_release: $*"; }
die() { echo "ios_release: $*" >&2; exit 1; }

CHECK_ONLY=0
case "${1:-}" in
  "") ;;
  --check) CHECK_ONLY=1 ;;
  -h|--help) sed -n '2,19p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
  *) echo "ios_release: unknown argument '$1' (try --help)" >&2; exit 2 ;;
esac

# 1. Usage gate. 20 means stop. 10 means finish the current milestone only, and a
#    release is the end of one, so it goes on.
gate=0
"$REPO/tools/usage_gate.sh" || gate=$?
if [ "$gate" -eq 20 ]; then die "usage gate says stop"; fi
if [ "$gate" -eq 10 ]; then say "usage gate: finish-only, continuing because this is the milestone's last step"; fi

# 2. Tooling.
[ -d "$DEVELOPER_DIR" ] || die "DEVELOPER_DIR '$DEVELOPER_DIR' does not exist"
command -v xcodegen >/dev/null || die "xcodegen is not installed (brew install xcodegen)"
xcode_version="$(xcodebuild -version | awk 'NR==1 {print $2}')"
xcode_major="${xcode_version%%.*}"
say "using Xcode $xcode_version at $DEVELOPER_DIR"
if [ "$xcode_major" -lt 26 ]; then
  if [ "$CHECK_ONLY" -eq 1 ]; then
    say "warning: Xcode $xcode_version cannot upload to the App Store (26 or newer is required); --check goes on"
  else
    die "App Store uploads need Xcode 26 or newer, and this is $xcode_version. Set DEVELOPER_DIR to Xcode 26."
  fi
fi

# 3. Project and build number.
BUILD_NUMBER="${BUILD_NUMBER:-$(date +%Y%m%d%H%M)}"
case "$BUILD_NUMBER" in ''|*[!0-9]*) die "BUILD_NUMBER must be digits only, got '$BUILD_NUMBER'" ;; esac
say "build number $BUILD_NUMBER"
(cd "$IOS" && xcodegen >/dev/null)

# 4. What the archive would be signed with. The team is read from the project itself, not
#    from an override, so a wrong team in ios/project.yml is caught here.
settings="$(xcodebuild -project "$IOS/Mnemo.xcodeproj" -scheme Mnemo -configuration Release \
  -destination 'generic/platform=iOS' -showBuildSettings CURRENT_PROJECT_VERSION="$BUILD_NUMBER" 2>/dev/null)"
setting() { echo "$settings" | awk -F' = ' -v key="$1" '$1 ~ "^ *" key "$" {print $2; exit}'; }
[ "$(setting DEVELOPMENT_TEAM)" = "$TEAM_ID" ] || die "DEVELOPMENT_TEAM is '$(setting DEVELOPMENT_TEAM)', expected $TEAM_ID"
[ "$(setting PRODUCT_BUNDLE_IDENTIFIER)" = "$BUNDLE_ID" ] || die "bundle id is '$(setting PRODUCT_BUNDLE_IDENTIFIER)', expected $BUNDLE_ID"
[ "$(setting CODE_SIGN_STYLE)" = "Automatic" ] || die "CODE_SIGN_STYLE is '$(setting CODE_SIGN_STYLE)', expected Automatic"
[ "$(setting CURRENT_PROJECT_VERSION)" = "$BUILD_NUMBER" ] || die "CURRENT_PROJECT_VERSION did not take '$BUILD_NUMBER'"
say "team $(setting DEVELOPMENT_TEAM), bundle $(setting PRODUCT_BUNDLE_IDENTIFIER), version $(setting MARKETING_VERSION) ($(setting CURRENT_PROJECT_VERSION)), $(setting CODE_SIGN_STYLE) signing"
store_id="$(/usr/libexec/PlistBuddy -c 'Print :MnemoAppStoreID' "$IOS/Mnemo/Info.plist" 2>/dev/null || true)"
if [ -n "$store_id" ]; then
  say "App Store id $store_id"
else
  say "warning: MnemoAppStoreID is empty, so the update screens fall back to App Store search"
fi
[ -f "$IOS/Mnemo/Resources/GoogleService-Info.plist" ] || say "warning: GoogleService-Info.plist is missing, so Firebase would be off in this build"

if [ "$CHECK_ONLY" -eq 1 ]; then
  say "check passed; nothing was archived"
  exit 0
fi

# 5. Credentials.
if [ -n "${ASC_KEY_ID:-}" ] || [ -n "${ASC_ISSUER_ID:-}" ] || [ -n "${ASC_KEY_PATH:-}" ]; then
  : "${ASC_KEY_ID:?set ASC_KEY_ID to the App Store Connect API key id}"
  : "${ASC_ISSUER_ID:?set ASC_ISSUER_ID to the App Store Connect issuer id}"
  : "${ASC_KEY_PATH:?set ASC_KEY_PATH to the AuthKey .p8 file}"
  [ -r "$ASC_KEY_PATH" ] || die "ASC_KEY_PATH '$ASC_KEY_PATH' is not a readable file"
  auth=(-allowProvisioningUpdates
        -authenticationKeyPath "$ASC_KEY_PATH"
        -authenticationKeyID "$ASC_KEY_ID"
        -authenticationKeyIssuerID "$ASC_ISSUER_ID")
else
  defaults read com.apple.dt.Xcode IDEProvisioningTeamByIdentifier 2>/dev/null | grep -q "teamID = $TEAM_ID;" \
    || die "no App Store Connect key and Xcode has no account for team $TEAM_ID"
  say "no App Store Connect key; using Xcode's signed-in account"
  auth=(-allowProvisioningUpdates)
fi

rm -rf "$OUT"
mkdir -p "$OUT"
ARCHIVE="$OUT/Mnemo.xcarchive"

# Runs xcodebuild with the log in a file and only the lines that matter on screen.
run_xcodebuild() {
  local log="$1"; shift
  local status=0
  xcodebuild "$@" > "$log" 2>&1 || status=$?
  { grep -E "error:|warning: unre|\*\* (ARCHIVE|EXPORT) |Upload|upload" "$log" || true; } | cut -c1-240 | tail -40
  if [ "$status" -ne 0 ]; then die "xcodebuild failed (exit $status), full log: $log"; fi
}

# 6. Archive.
say "archiving"
run_xcodebuild "$OUT/archive.log" archive \
  -project "$IOS/Mnemo.xcodeproj" -scheme Mnemo -configuration Release \
  -destination 'generic/platform=iOS' -archivePath "$ARCHIVE" \
  DEVELOPMENT_TEAM="$TEAM_ID" CODE_SIGN_STYLE=Automatic CURRENT_PROJECT_VERSION="$BUILD_NUMBER" \
  "${auth[@]}"

# The archive must carry the personal team and the number just chosen.
archive_team="$(/usr/libexec/PlistBuddy -c 'Print :ApplicationProperties:Team' "$ARCHIVE/Info.plist" 2>/dev/null || true)"
[ "$archive_team" = "$TEAM_ID" ] || die "archive is signed by team '$archive_team', expected $TEAM_ID; not exporting"
archive_build="$(/usr/libexec/PlistBuddy -c 'Print :ApplicationProperties:CFBundleVersion' "$ARCHIVE/Info.plist" 2>/dev/null || true)"
[ "$archive_build" = "$BUILD_NUMBER" ] || die "archive build number is '$archive_build', expected $BUILD_NUMBER"

# 7. Export straight to App Store Connect. Xcode must not renumber the build, or the
#    timestamp would stop being the build number.
cat > "$OUT/ExportOptions.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>method</key>
	<string>app-store-connect</string>
	<key>destination</key>
	<string>upload</string>
	<key>teamID</key>
	<string>$TEAM_ID</string>
	<key>signingStyle</key>
	<string>automatic</string>
	<key>uploadSymbols</key>
	<true/>
	<key>manageAppVersionAndBuildNumber</key>
	<false/>
</dict>
</plist>
PLIST

say "exporting and uploading build $BUILD_NUMBER"
run_xcodebuild "$OUT/export.log" -exportArchive \
  -archivePath "$ARCHIVE" -exportOptionsPlist "$OUT/ExportOptions.plist" -exportPath "$OUT/export" \
  "${auth[@]}"

say "done: Mnemo $(setting MARKETING_VERSION) ($BUILD_NUMBER) was sent to App Store Connect; it shows under TestFlight once processing finishes"
