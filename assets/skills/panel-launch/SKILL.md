---
name: panel-launch
description: Launch an installed app in tablet/panel mode (PICO Panel Touch 6DoF panel) instead of the normal 2D app window.
---

# Panel Launch（平板模式启动）

Use this skill when the user asks to open/start an app in tablet/panel mode
("平板模式启动", "用面板打开", "在面板中打开", "panel mode", "tablet mode")
or explicitly wants a floating 6DoF panel instead of the normal `NS_APP`
2D app window.

## Tool

- `panel_launch(app)`: launch an app in a PICO Panel Touch 6DoF panel.
  `app` can be an app label (Chinese/English) or Android package name; the
  agent resolves labels to a package before invoking the script. If a panel
  for that package already exists, it is reused.

## Workflow

1. Call `panel_launch(app)` with the app name or package.
2. If it reports that the app is not installed, call `list_apps` and retry
   with the exact package name.
3. Report the panel id / package to the user. The app now lives in a 6DoF
   panel created by the `panel_touch` module (it can be moved, tilted, resized
   and touched with hand tracking; its bar has reset/back/close/lock/scale).
4. `app_screen` / `app_input` only work for normal `NS_APP[...]` 2D windows,
   not for Panel Touch panels. To see the panel use `read_screen` (system
   screenshot view), or ask the user to interact with the panel directly.
