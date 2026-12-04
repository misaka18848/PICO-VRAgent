#!/system/bin/sh
# Capture a specific NS_APP 2D display.
# Env: SKILL_APP (package), SKILL_CACHE (writable dir)
# Output: DISPLAY_ID=..., IMAGE_FILE:...

pkg="${SKILL_APP:-}"
if [ -z "$pkg" ]; then
  echo "ERROR: app is required"
  exit 1
fi

find_display() {
  p="$1"
  i=0
  while [ "$i" -lt 10 ]; do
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
  echo "ERROR: no NS_APP display for $pkg after 5s (open the app first)"
  exit 1
fi

cache="${SKILL_CACHE:-/data/local/tmp}"
mkdir -p "$cache" 2>/dev/null
out="$cache/skill-screen-$$.png"

screencap -p -d "$id" "$out" 2>&1
if [ ! -s "$out" ]; then
  echo "ERROR: screencap failed for $pkg display $id"
  exit 1
fi

echo "DISPLAY_ID=$id"
echo "IMAGE_FILE:$out"
