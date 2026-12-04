#!/system/bin/sh
# Send input to a specific NS_APP 2D display.
# Env: SKILL_APP, SKILL_ACTION, SKILL_X/Y, SKILL_X1/Y1/X2/Y2,
#      SKILL_DURATION, SKILL_KEYCODE, SKILL_TEXT

pkg="${SKILL_APP:-}"
action="${SKILL_ACTION:-tap}"

if [ -z "$pkg" ]; then
  echo "ERROR: app is required"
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
  echo "ERROR: no NS_APP display for $pkg after 3s (open the app first)"
  exit 1
fi

case "$action" in
  tap)
    input -d "$id" tap "${SKILL_X:-0}" "${SKILL_Y:-0}" || exit 1
    ;;
  swipe)
    input -d "$id" swipe "${SKILL_X1:-0}" "${SKILL_Y1:-0}" \
      "${SKILL_X2:-0}" "${SKILL_Y2:-0}" "${SKILL_DURATION:-300}" || exit 1
    ;;
  long_press)
    input -d "$id" swipe "${SKILL_X:-0}" "${SKILL_Y:-0}" \
      "${SKILL_X:-0}" "${SKILL_Y:-0}" "${SKILL_DURATION:-800}" || exit 1
    ;;
  key)
    input -d "$id" keyevent "${SKILL_KEYCODE:-4}" || exit 1
    ;;
  text)
    # Use the iFlytek IME commit path: supports UTF-8/Chinese and does not
    # depend on key events. The target field must already be focused.
    am broadcast -a com.picoxr.vragent.IME_COMMIT \
      -p com.iflytek.inputmethod.pico --es text "${SKILL_TEXT:-}" >/dev/null 2>&1
    ;;
  *)
    echo "ERROR: unknown action $action"
    exit 1
    ;;
esac

cache="${SKILL_CACHE:-/data/local/tmp}"
mkdir -p "$cache" 2>/dev/null
out="$cache/skill-input-$$.png"
screencap -p -d "$id" "$out" 2>/dev/null
if [ -s "$out" ]; then
  echo "IMAGE_FILE:$out"
fi

echo "OK: $action on $pkg display $id"
