#!/system/bin/sh
# Launch an installed app in tablet/panel mode via the panel_touch module.
# Env: SKILL_APP (app label resolved to package when possible)

pkg="${SKILL_APP:-}"
if [ -z "$pkg" ]; then
  echo "ERROR: app is required"
  exit 1
fi

PT=/data/adb/modules/panel_touch/bin/pt
if [ ! -f "$PT" ]; then
  echo "ERROR: panel_touch CLI not found at $PT (is the panel_touch module installed?)"
  exit 1
fi

if ! pm list packages 2>/dev/null | grep -qx "package:$pkg"; then
  echo "ERROR: package not installed: $pkg (call list_apps to get the exact package name)"
  exit 1
fi

out=$(sh "$PT" openapp "$pkg" 2>&1)
echo "$out"
case "$out" in
  ok*) exit 0 ;;
  *) exit 1 ;;
esac
