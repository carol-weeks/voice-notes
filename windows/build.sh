#!/usr/bin/env bash
# Primary owners: Carol Weeks and Joshua Hildebrand. GNU AGPL v3 or later.
# Build Voice Notes for Windows on Linux:
#   nix-shell -p curl unzip zip nsis imagemagick --run windows/build.sh
# Makes windows/build/VoiceNotes-Setup.exe and VoiceNotes-Windows.zip from windows/app.
set -euo pipefail
cd "$(dirname "$0")"
EV=45.4.1   # Electron version
URL=https://github.com/electron/electron/releases/download/v$EV
ZIP=electron-v$EV-win32-x64.zip
CACHE=${ELECTRON_CACHE_DIR:-cache}
VERSION=$(sed -n 's/.*"version": "\([^"]*\)".*/\1/p' app/package.json)
mkdir -p "$CACHE"; rm -rf build; mkdir -p build/VoiceNotes
[ -f "$CACHE/$ZIP" ] || { curl -fL --retry 3 -o "$CACHE/$ZIP.part" $URL/$ZIP; mv "$CACHE/$ZIP.part" "$CACHE/$ZIP"; }
curl -fsSL -o "$CACHE/SHASUMS256.txt" $URL/SHASUMS256.txt
(cd "$CACHE" && grep -F "*$ZIP" SHASUMS256.txt | sha256sum -c - >/dev/null)
D=build/VoiceNotes
unzip -q "$CACHE/$ZIP" -d $D
mv $D/electron.exe $D/VoiceNotes.exe
mv $D/LICENSE $D/LICENSE.electron.txt
rm -f $D/resources/default_app.asar
cp ../LICENSE $D/LICENSE.txt
cp -r app $D/resources/app
# (the window is in app/www)
ICON=../mobile/android/res/drawable-nodpi/icon.png
if [ -n "$ICON" ] && [ -f "$ICON" ]; then
  magick "$ICON" -background none -resize 256x256 -gravity center -extent 256x256 -define icon:auto-resize=256,64,48,32,16 $D/resources/app/icon.ico
else
  magick -size 256x256 xc:'#6a2c91' -fill white -gravity center -pointsize 120 -annotate 0 'VN' -define icon:auto-resize=256,64,48,32,16 $D/resources/app/icon.ico
fi
(cd build && zip -qr9 VoiceNotes-Windows.zip VoiceNotes)
makensis -V2 -DSRC=build/VoiceNotes -DOUT=build/VoiceNotes-Setup.exe -DVERSION=$VERSION -NOCD installer.nsi
ls -l build/*.exe build/*.zip
