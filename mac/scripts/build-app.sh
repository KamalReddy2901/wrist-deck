#!/bin/bash
# Builds mac/dist/Wrist Deck.app from the Swift package. Needs Xcode or the Command Line Tools.
set -euo pipefail
cd "$(dirname "$0")/.."

swift build -c release --arch arm64 --build-system native
BIN="$(swift build -c release --arch arm64 --build-system native --show-bin-path)/WristDeck"

APP="dist/Wrist Deck.app"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN" "$APP/Contents/MacOS/WristDeck"
cp Resources/Info.plist "$APP/Contents/Info.plist"
cp -R Resources/Fonts "$APP/Contents/Resources/Fonts"   # Doto, Geist, Geist Mono (OFL)

# Sign with a stable identity if one exists, so macOS keeps the Accessibility grant across
# rebuilds. Ad-hoc signing works too, but every rebuild then needs Accessibility re-enabled.
IDENTITY="$(security find-identity -v -p codesigning 2>/dev/null | awk -F'"' '/Apple Development|Developer ID Application|Wrist Deck Local/ {print $2; exit}')"
if [ -n "$IDENTITY" ]; then
  codesign --force --deep --options runtime --sign "$IDENTITY" "$APP"
  echo "Signed with: $IDENTITY"
else
  codesign --force --deep --sign - "$APP"
  echo "Signed ad-hoc (after each rebuild, re-enable Wrist Deck under Privacy & Security → Accessibility)"
fi
echo "Built: $(pwd)/$APP"
