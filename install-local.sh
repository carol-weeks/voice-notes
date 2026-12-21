#!/usr/bin/env bash
# Build Voice Notes and add it to this user's application menu. No administrator needed.
set -e
cd "$(dirname "$0")"
app="$HOME/.local/share/voice-notes/app"
mkdir -p "$(dirname "$app")" "$HOME/.local/share/applications" "$HOME/.local/bin"
nix-build -o "$app"
sed "s|^Exec=voice-notes|Exec=$app/bin/voice-notes|" voice-notes.desktop > "$HOME/.local/share/applications/voice-notes.desktop"
ln -sfn "$app/bin/voice-notes" "$HOME/.local/bin/voice-notes"
echo "Installed. Look for Voice Notes in the Accessories menu, or run voice-notes."
