#!/system/bin/sh
# Tap a text field and commit UTF-8 text through the iFlytek IME.
# Env: SKILL_APP, SKILL_X, SKILL_Y, SKILL_TEXT, SKILL_SUBMIT (1/true)
# Output: IMAGE_FILE:... (updated screenshot)

pkg="${SKILL_APP:-}"
text="${SKILL_TEXT:-}"
if [ -z "$pkg" ]; then
  echo "ERROR: app is required"
  exit 1
fi
if [ -z "$text" ]; then
  echo "ERROR: text is required"
  exit 1
fi

find_display() {
  p="$1"
  i=0
  while [ "$i" -lt 6 ]; do
    d=$(dumpsys display 2>/dev/null \
      | grep -o "displayId=[0-9]*, uniqueId='[^']*NS_APP\[$p\]" \
      | head -1 \
      | sed 's/^displayId=\([0-9]*\).*/\1/')
    if [ -n "$d" ]; then
      echo "$d"
      return 0
    fi
    i=$((i + 1))
    sleep 0.5
  done
  return 1
}

id=$(find_display "$pkg")
if [ -z "$id" ]; then
  echo "ERROR: no NS_APP display for $pkg after 3s"
  exit 1
fi

x="${SKILL_X:-0}"
y="${SKILL_Y:-0}"

# Focus the field. The system keyboard is on NS_INPUT_METHOD, so it may not
# appear inside the app screenshot; that is fine.
input -d "$id" tap "$x" "$y" 2>/dev/null
sleep 0.5

# Commit the whole string at once through the IME's InputConnection.
am broadcast -a com.picoxr.vragent.IME_COMMIT \
  -p com.iflytek.inputmethod.pico --es text "$text" >/dev/null 2>&1
sleep 0.4

case "${SKILL_SUBMIT:-}" in
  1|true|TRUE|yes)
    input -d "$id" keyevent 66 2>/dev/null
    sleep 0.5
    ;;
esac

cache="${SKILL_CACHE:-/data/local/tmp}"
mkdir -p "$cache" 2>/dev/null
out="$cache/skill-type-$$.png"
screencap -p -d "$id" "$out" 2>/dev/null
if [ -s "$out" ]; then
  echo "IMAGE_FILE:$out"
fi

echo "OK: typed ${#text} chars into $pkg display $id"
