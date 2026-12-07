# usage: ui.sh list            # one line per labelled node on the emulator's screen
#        ui.sh tap <text> [n]  # tap the centre of the nth node whose text or description contains <text>
# Dumps the screen with uiautomator and prints only what ui_text.py extracts, so a walk-through never
# reads the ~30 KB XML. Screenshots are black under FLAG_SECURE; this reads the accessibility tree.
here=$(cd "$(dirname "$0")" && pwd)
adb=${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}
dump=${PFT_LOG_DIR:-/tmp/pft-briefs}/ui.xml
mkdir -p "$(dirname "$dump")"
"$adb" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || { echo "uiautomator dump failed"; exit 1; }
"$adb" pull /sdcard/ui.xml "$dump" >/dev/null 2>&1 || { echo "adb pull failed"; exit 1; }
case "$1" in
  list) exec python3 -I "$here/ui_text.py" list "$dump" ;;
  tap)
    xy=$(python3 -I "$here/ui_text.py" find "$dump" "$2" "${3:-1}") || { echo "$xy"; exit 1; }
    # shellcheck disable=SC2086 # "x y" is two arguments
    "$adb" shell input tap $xy && echo "tapped $xy" ;;
  *) sed -n '1,2p' "$0"; exit 2 ;;
esac
