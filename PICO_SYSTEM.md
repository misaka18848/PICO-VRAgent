# PICO 4 / VR 系统操作知识（内置到 Agent prompt）

这部分不是某个 App 的知识，而是 Agent 理解的 PICO VR 系统模型。每次请求都会随
system prompt 发给模型（`AgentOverlay.PICO_PROMPT`）。

## 1. 这不是手机

- 真正的 Android HOME 是 `com.pvr.vrshell`（VR 主控室），不是普通 Launcher；
- 2D 应用不是普通 Activity 栈，而是由 `com.picovr.systemext` 创建的虚拟显示
  `NS_APP[package]` 上的浮动面板；
- Agent 自己的悬浮窗是 WinBridge overlay，`window_control` 只移动 Agent 面板，
  **不能**移动或点击其它应用；
- `read_screen` 使用系统截图引擎截取单眼广角 1920×1920 画面（与系统截图按钮一致），不是某个 2D 应用；2D 应用要用 `app_screen`。

## 2. 2D 应用操作流程

```
open_app(app)               # 没打开才调用
wait 1-2s                   # 系统创建 NS_APP 虚拟显示
app_screen(app)             # 截图（脚本最多等 5s 找 display）
app_input(app, tap/swipe)   # 坐标用截图的像素坐标，原点左上
                            # 执行后自动返回新截图
```

- 不要反复 `list_apps` / `open_app`；
- `app_screen` 找不到窗口时最多重试一次，然后停止并报告；
- `list_windows` 可以列出当前打开的 2D 面板和 displayId。

## 3. 坐标与手势

- 坐标是应用窗口的逻辑像素（如 1602×902、1127×752、508×902），不是 VR 屏幕坐标；
- 点击可见文字/按钮的中心，不要点边缘；
- 列表滚动：从下往上滑，小幅度（300–500 px）；
- 页面返回：`app_input` action=key, keycode=4；
- Home：keycode=3；Enter：keycode=66；
- 文本输入（英文/中文）：优先 `app_type(app, x, y, text, submit)`：它会点输入框、
  用讯飞 IME 的 commitText 一次写入整段文字、并返回截图；系统键盘在独立的
  `NS_INPUT_METHOD` 显示上，`app_screen` 里可能看不到光标/键盘，这是正常的；
  已经点过输入框时也可以用 `ime_text(text)`；回车用 key 66；不要为了收键盘按返回；
- 音量是全局的，应用内播放控制要点应用 UI。

## 4. 任务完成判断

每次行动前先看最新截图：

- 如果截图已经显示用户要的页面/歌单/歌曲/搜索结果，**立即停止并汇报成功**；
- 不要成功后继续点击，也不要用返回键“再确认”；
- `open_app` 可能恢复应用上次的页面，目标页面可能本来就在屏幕上；
- 播放音乐的请求：看到目标歌单和带播放/暂停按钮的播放器即为成功，报出歌曲名后停止。

## 5. 工具使用纪律

- 同一个工具、同样参数不要连续调用超过两次；
- 两次失败就停止，把看到的画面/错误告诉用户；
- 不要用 `window_control` 控制其它 App；
- 不要把 VR/3D 应用当成 2D 面板去点坐标；3D 应用用 `read_screen` 看画面。
- `run_command` 可执行 shell 命令；若设置开启“执行命令前需要用户确认”，调用后会等待用户确认，不要重复调用。

## 6. 限制

- `FLAG_SECURE` / DRM 应用截图可能黑屏；
- 2D 应用必须先打开，才有 `NS_APP[package]` 显示；
- Dock 是 `com.pvr.shortcut`，不要假设 keyevent 能打开它；
- 应用 UI 布局由应用自己决定，Agent 只依赖截图，不内置某个 App 的坐标。
