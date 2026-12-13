#!/bin/sh
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

DEVICE="${IOS_SIMULATOR_NAME:-}"
if [ -z "$DEVICE" ]; then
  DEVICE=$(xcrun simctl list devices available | sed -n 's/.*\(iPhone [0-9][0-9][^ (]*\).*/\1/p' | head -1)
fi
if [ -z "$DEVICE" ]; then
  echo "No booted iPhone simulator found. Open Xcode first." >&2
  exit 1
fi

echo "Booting simulator: $DEVICE"
xcrun simctl boot "$DEVICE" >/dev/null 2>&1 || true
SIMULATOR_APP="$(xcode-select -p)/Applications/Simulator.app"
if [ -d "$SIMULATOR_APP" ]; then open "$SIMULATOR_APP"; fi

xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination "platform=iOS Simulator,name=$DEVICE" \
  build CODE_SIGNING_ALLOWED=NO >/tmp/sayonara-ios-build.log 2>&1 || {
    tail -40 /tmp/sayonara-ios-build.log
    exit 1
  }

APP=$(find "$HOME/Library/Developer/Xcode/DerivedData" -path '*Build/Products/Debug-iphonesimulator/Sayonara.app' -maxdepth 8 2>/dev/null | head -1)
if [ -z "$APP" ]; then
  echo "Could not find the built Sayonara.app" >&2
  exit 1
fi
xcrun simctl install "$DEVICE" "$APP"
xcrun simctl launch "$DEVICE" com.sayonara.app
