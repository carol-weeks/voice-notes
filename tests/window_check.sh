#!/usr/bin/env bash
# Private window test: hidden Xvfb screen, own D-Bus session, own folders,
# stand-in microphone and speech. Never touches the real desktop or sound.
# Usage: tests/window_check.sh PATH_TO_voice-notes SAMPLE.wav
set -u
APP=$1; SAMPLE=$2
HERE=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d /tmp/vnw.XXXX)
mkdir -p "$T/run" "$T/home" && chmod 700 "$T/run"
export XDG_RUNTIME_DIR=$T/run HOME=$T/home XDG_CONFIG_HOME=$T/home/.config
export XDG_DATA_HOME=$T/home/.local/share VOICE_NOTES_DIR=$T/notes
export VN_SAMPLE=$SAMPLE VN_SPEECH_LOG=$T/speech.log NO_AT_BRIDGE=1
export PATH="$HERE/stubs:$PATH"
unset WAYLAND_DISPLAY DBUS_SESSION_BUS_ADDRESS
[ "$(command -v spd-say)" = "$HERE/stubs/spd-say" ] || { echo "stub spd-say not first"; exit 1; }
[ "$(command -v pw-record)" = "$HERE/stubs/pw-record" ] || { echo "stub pw-record not first"; exit 1; }
# The model is shared read-only from the real data folder.
mkdir -p "$XDG_DATA_HOME/voice-notes" && ln -s "$REAL_MODELS" "$XDG_DATA_HOME/voice-notes/models"
Xvfb :87 -screen 0 1280x800x24 -nolisten tcp >/dev/null 2>&1 & XPID=$!
export DISPLAY=:87
sleep 1
fail=0
dbus-run-session -- bash -c '
  "$0" & APID=$!
  sleep 3
  W=$(xdotool search --name "^Voice Notes$" | head -1)
  [ -n "$W" ] || { echo "window did not open"; kill $APID; exit 1; }
  xdotool windowfocus --sync $W
  xdotool type --delay 20 "Shopping list"; xdotool key Return
  xdotool key ctrl+d; sleep 2; xdotool key ctrl+d; sleep 4
  xdotool key ctrl+n; xdotool type --delay 20 "Second idea"; sleep 2
  xdotool key ctrl+s; sleep 1
  xdotool key ctrl+Page_Down; sleep 1
  xdotool key ctrl+Page_Up; sleep 1
  xdotool key ctrl+r; sleep 2
  xdotool key ctrl+shift+l; sleep 2
  L=$(xdotool search --name "^Note Library$" | head -1)
  [ -n "$L" ] && xdotool windowfocus --sync $L
  xdotool key Down; sleep 1
  xdotool key Return; sleep 2
  xdotool key ctrl+q; sleep 1
  kill $APID 2>/dev/null; wait $APID 2>/dev/null; exit 0
' "$APP" || fail=1
kill $XPID; wait $XPID 2>/dev/null
echo "--- notes"; for f in "$T"/notes/*.txt; do echo "[$f]"; cat "$f"; echo; done
ls "$T"/notes
echo "--- speech log"; cat "$T/speech.log" 2>/dev/null
grep -q "Shopping list" "$T"/notes/*.txt && grep -qi "milk" "$T"/notes/*.txt || fail=1
ls "$T"/notes/*.wav >/dev/null 2>&1 || fail=1
grep -q "Second idea" "$T"/notes/*.txt || fail=1
grep -q "Saved" "$T/speech.log" || fail=1
grep -q "Note 2 of 2" "$T/speech.log" || fail=1
grep -q "Note 1 of 2" "$T/speech.log" || fail=1
grep -q "^-w -- Second idea" "$T/speech.log" || fail=1
grep -q "All notes: 2 notes" "$T/speech.log" || fail=1
grep -q "Opened Shopping list" "$T/speech.log" || fail=1
[ $fail = 0 ] && echo "WINDOW TEST PASSED" || echo "WINDOW TEST FAILED"
rm -rf "$T"
exit $fail
