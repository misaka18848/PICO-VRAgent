---
name: app-control
description: Capture a specific 2D app window and control it with tap, swipe, long press, key or text input.
---

# App Control

Use this skill when the user asks you to look at or operate a specific 2D app
(for example a music player, browser, settings page or a game's 2D panel).

## Workflow

1. If the app is not open yet, call `open_app` first.
2. Call `app_screen` with the app name or package. The screenshot of that app's
   window is attached to the next model message.
3. Estimate coordinates from the screenshot. Coordinates are in the app
   window's logical pixels (for example 1602x902), origin at top-left.
4. Call `app_input` with the same app and one of:
   - `tap` (x, y)
   - `swipe` (x1, y1, x2, y2, duration)
   - `long_press` (x, y, duration)
   - `key` (keycode, e.g. 4 = back, 3 = home)
   - `text` (text; only reliable for ASCII/simple input)
5. `app_input` automatically returns the updated app screenshot; use that image to
   verify the action. If the screenshot already shows the requested page/content,
   stop and report success — do not keep tapping or press back. If the screen did
   not change, do not repeat the same tap — adjust the coordinates or use back.

## Text fields

For a search box / text field, prefer `app_type(app, x, y, text, submit)`.
It taps the field, commits the whole UTF-8/Chinese string through the system
IME, optionally presses Enter, and returns the updated screenshot.

The system keyboard lives on a separate `NS_INPUT_METHOD` display, so you may
not see a cursor or keyboard inside `app_screen`; that is normal. After
`app_type`, just look at the returned screenshot.

## Notes

- The app must have a running `NS_APP[package]` 2D display. If `app_screen`
  says no display, call `open_app` and try again.
- The screenshot is temporary and is deleted after it is attached.
- DRM / FLAG_SECURE apps may return a black screenshot.
- Prefer small, deliberate swipes; VR panel coordinates are not screen pixels.
