#!/bin/sh
set -eu
cd "$(dirname "$0")"
# File Provider folders can add FinderInfo while codesign is sealing the bundle.
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
app="$stage/GeneralAgent.app"
mkdir -p dist
mkdir -p "$app/Contents/MacOS"
cat > "$app/Contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>io.generalagent.desktop</string>
<key>CFBundleName</key><string>GeneralAgent</string>
<key>CFBundleExecutable</key><string>GeneralAgent</string>
<key>CFBundleVersion</key><string>1</string>
<key>CFBundleShortVersionString</key><string>0.1.0</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>NSAppTransportSecurity</key><dict><key>NSAllowsLocalNetworking</key><true/></dict>
</dict></plist>
PLIST
swiftc -O -module-cache-path "$PWD/dist/ModuleCache" main.swift -o "$app/Contents/MacOS/GeneralAgent"
codesign --force --sign - "$app"
codesign --verify --strict "$app"
ditto --norsrc --noextattr "$app" dist/GeneralAgent.app
codesign --verify dist/GeneralAgent.app
