# VR Agent — PICO 4 悬浮助手

PICO 4 上的 2D 悬浮 Agent：

- `TYPE_APPLICATION_OVERLAY` 悬浮窗，经 WinBridge 变成 dock 上方的 PICO 面板；
- 语音输入复用系统讯飞输入法（LSPosed hook，程序化开始/停止，**不弹键盘**）；
- 语音结果通过广播直接送到悬浮窗（不依赖 InputConnection）；
- 语音停顿后先等 IME 的最终整句结果再发送；任务执行期间 🎤 变为 ⏹，可随时中止；
- 离线自定义唤醒词（sherpa-onnx KWS，默认“你好御坂”，面板打开时才监听）；
- **陪伴模式**：常开语音 + 本地 1 fps 画面感知 + 按画面变化主动吐槽，模型可通过自然语言进入/退出；
- 回复流式显示并自动跟随到底部；▲ 暂停跟随，▼ 回到最新；
- TTS 使用系统离线 TTS 引擎（讯飞语音引擎，中英混合），sherpa-onnx 兜底，音量 0–100% 可调；
- 直连 OpenCode Go，默认模型 `deepseek-v4.1-flash`，设置页可切换思考强度（默认/低/高/最高）；
- 本地 Skills 热加载：新增能力只需 push 文件，不用重新打包；内置 `panel-launch` 可通过 PICO Panel Touch 把应用以“平板模式”启动到 6DoF 面板中；
- 系统截图工具：`screenshot` / `read_screen` 使用系统截图服务（单眼广角 1920×1920，与头显截图按钮一致）；
- 设置页/悬浮窗 UI 自动跟随系统语言（中文 / English）；
- 工具/危险操作二次确认；`run_command` 可执行 shell 命令，并可设置执行前是否需要用户确认（默认开启）。

## 悬浮窗里的语音是怎么工作的

overlay 窗口在 WinBridge 的虚拟显示上，WMS 不会给它窗口焦点，系统
InputMethod 也不会给它 InputConnection。所以这里**完全绕开 IME 的输入框**：

```
点 🎤
  → VOICE_START (overlay=true)
      → 讯飞 IME hook: dkg.F() → coz.a(true,true,0)
          → 引擎识别
              → cpb.onResultCallBack (hook)
                  → 汇总 result/pgs/last
                  → 广播 IME_RESULT { text, last }
                      → 悬浮窗显示文本
                          → 停顿/结束自动发送
```

- `VOICE_START` 带 `overlay=true` 时，hook 会 **跳过 `dkg.a` 的 commitText**，
  避免把文字输入到背后的其它应用；
- 识别结果按 IME 自己的 `pgs=apd` 规则累加，`last=true` 后自动发送；
- 悬浮窗自身不支持键盘输入（这是用户明确要求的取舍）；2D 应用里的输入框
  仍可通过 `ime_text` / `app_type` 输入中文。

## 唤醒词

默认唤醒词是 **“你好御坂”**，可在 ⚙ 设置页的“唤醒词”卡片里改成任意中文短语
（2–6 个字最稳），改完点底部固定的「保存全部设置」，或点卡片里的「应用唤醒词」。

- 引擎：sherpa-onnx zipformer KWS（WenetSpeech 3.3M，int8，约 5 MB，随 APK
  内置，Apache-2.0）；完全离线；
- 运行时用 Android ICU `Han-Latin` 把唤醒词转成拼音，再按声母/韵母写入 sherpa
  的 `keywords.txt`，所以改唤醒词不需要重新打包；
- 只在**唤醒词已启用 + 悬浮窗面板打开 + 屏幕亮着 + 当前没有语音识别/任务/TTS**
  时监听；关闭面板、熄屏/睡眠会立即释放麦克风；
- 静音时不跑模型（RMS 能量门限 + 300 ms 预录），空闲 CPU 约 0.6%；检测到说话
  才短暂推理；
- 唤醒后直接开始语音输入（等同于点 🎤；面板没打开时不会监听）；
- 开始语音输入时会请求临时独占音频焦点，并直接启动识别引擎（绕过 IME 语音窗口），
  所以有其它应用占用/前台使用麦克风时不会再导致讯飞进程崩溃；停止后立即释放麦克风；
- 仅支持中文/拼音，英文按字母 token 处理。

## 陪伴模式（持续激活）

用于“陪我玩会儿游戏 / 一起看会儿番 / 随便聊两句”这类长时间陪伴场景。

进入方式：

- 普通唤醒后直接说：**“陪我玩会儿 VRChat”**、**“和我一起看会儿番”**、**“陪我聊会儿”**
- 设置页「陪伴模式（持续激活）」开关
- 悬浮窗顶部 `∞` 按钮
- 模型通过内部工具 `companion_control` 的 `enter` 动作进入；需要新应用时会先判断
  当前画面/窗口，已经在运行的应用不会重复 `open_app`

陪伴中会自动循环：

```
听 → 识别断句 → 请求模型 → TTS → 再听
```

- 半双工：模型思考/朗读时不抓帧、不识别，避免自听；
- 默认聊天模式，不调用普通工具；设置里可单独允许；
- 模型可按自然语言退出/暂停/恢复/静音，不需要固定口令：
  - `companion_control exit` / `pause` / `resume`
  - `companion_control mute seconds=120`（任意秒数）/ `unmute`
- 固定说法（“退出陪伴”“安静 2 分钟”“可以吐槽了”）仍然保留为快速路径。

### 画面感知与主动吐槽

- 新增 `ScreenWatcher`：本地最高 **1 fps** 通过系统截图服务抓取单眼广角画面（与截图按钮一致），低分辨率用于变化检测；
- 画面明显变化时生成一张高清帧；模型通过隐藏控制行调整采样策略：
  ```
  [[watch check=0.5 hi=5 gap=30 detail=low]]
  ```
  客户端解析后剥掉，不朗读、不进历史，并按设置页上下限夹紧；
- 用陀螺仪做头部运动门控，转头不会误判成场景变化；
- 用户开口时记录最近一帧作为“开口帧”，随该轮请求发给模型；
- 主动吐槽只在画面明显变化且冷却时间到的时候触发，回复 `SILENT` 则不发声；
- 图片只在内存中，不写磁盘、不进历史；
- 画面连续纯黑/受保护时告知用户并退出陪伴模式（不做降级）；
- 设置页可配：检测频率上下限、灵敏度、画面宽度、高清帧间隔/每分钟上限、
  吐槽间隔/每分钟上限、是否允许工具、省流模式（VAD 触发 ASR）。

陪伴模式目前标记为**实验性**：连续 ASR + 抓帧的耗电、不同游戏/影视 App 的
抓帧兼容性、主动吐槽频率仍需要实机调参。

## 当前状态

| 模块 | 状态 |
|---|---|
| 悬浮窗（WinBridge 面板） | ✅ |
| 讯飞语音（不弹键盘、直接进悬浮窗） | ✅ |
| 语音整句收尾（停顿后等待最终结果） | ✅ |
| 任务中止（发送后 🎤 → ⏹） | ✅ |
| 离线自定义唤醒词（默认“你好御坂”） | ✅ |
| 唤醒词门控（面板打开/亮屏才监听，静音不推理） | ✅ |
| 多应用麦克风共存（音频焦点 + 绕过 IME 窗口） | ✅ |
| 陪伴模式（常开语音 + 画面感知 + 主动吐槽） | ✅（实验性） |
| 自然语言陪伴控制（`companion_control`） | ✅ |
| 画面采样（系统截图单眼广角、本地 1 fps、头动门控、变化高清） | ✅ |
| TTS 音量 0–100%（系统/离线引擎） | ✅ |
| 工具调用轮数可配置（可“不限”） | ✅ |
| 流式输出自动滚动跟随 | ✅ |
| UI 中/英自动跟随系统语言 | ✅ |
| TTS（中英混合，讯飞引擎） | ✅ |
| TTS 兜底（sherpa-onnx） | ✅ |
| OpenCode Go 流式对话 + 工具调用 | ✅ |
| 思考强度切换（reasoning_effort） | ✅ |
| 工具：应用/窗口/媒体/搜索/设备 | ✅ |
| 读屏（多模态，系统截图引擎，阅后即删） | ✅ |
| shell 工具 `run_command`（执行前确认可开关） | ✅ |
| 平板模式启动（`panel-launch` 技能，依赖 `panel_touch` 模块） | ✅ |
| 中文/UTF-8 输入（讯飞 IME commitText） | ✅ |
| 本地技能（热加载，无需重打包） | ✅ |
| 危险操作二次确认 | ✅ |
| 会话持久化 | ✅ |
| 手柄快捷键召唤 | ⏳（暂不做） |

## 扩展技能（Skills）

Agent 每次请求都会扫描：

```
/sdcard/Android/data/com.picoxr.vragent/files/skills/
```

每个技能一个目录，包含 `SKILL.md`（说明）和可选的 `tools.json` + `scripts/`。
加新能力只需要 push 文件，不用重新打包。

启动/请求时会检查 APK 内置的 `assets/skills`，把**缺失**的内置技能目录补齐到该目录
（已存在的目录不覆盖，保留用户修改）。

内置技能：

- `app-control` 提供：
  - `app_screen`：截取指定 2D 应用（`NS_APP[package]`）窗口；
  - `app_input`：点击/滑动/长按/按键/文本，执行后自动返回新截图；
  - `app_type`：点输入框 + IME 一次提交 UTF-8/中文 + 可选回车，返回新截图。
- `panel-launch` 提供：
  - `panel_launch`：调用 `panel_touch` 模块的 `pt openapp <pkg>`，把应用以**平板模式**
    启动到 6DoF 面板中（已存在同包名面板时复用；需要安装并启用 `panel_touch` 模块）。

完整格式见 [`SKILLS.md`](SKILLS.md)；PICO VR 系统操作知识见
[`PICO_SYSTEM.md`](PICO_SYSTEM.md)。

## 安装

### 1. （可选）系统 TTS 引擎

PICO 系统没有自带 TTS。**本仓库不附带第三方 TTS 引擎 APK**（版权原因）。

- 推荐安装你有权使用的离线 TTS 引擎（例如讯飞语音引擎），并设为默认：

```sh
adb shell settings put secure tts_default_synth <engine.package>
adb shell cmd package query-services -a android.intent.action.TTS_SERVICE
```

- 不安装也可以：App 会自动回退到 sherpa-onnx 离线模型（需要自备模型文件，
  见“TTS 实现”）。

### 2. VR Agent

```powershell
cd PICO-VRAgent
powershell -ExecutionPolicy Bypass -File .\build.ps1
adb install -r VrAgent.apk
```

LSPosed：

- 启用 **VR Agent**；
- 作用域：`com.iflytek.inputmethod.pico`（必需）、`com.picovr.systemext`（预留）；
- **重启**（IME 进程会缓存模块代码，改 hook 后必须重启 IME/设备）。

授权：

```sh
# 讯飞输入法需要麦克风权限（默认未授予）
adb shell su -c "pm grant com.iflytek.inputmethod.pico android.permission.RECORD_AUDIO"
```

## API Key

打开 “VR Agent” → 填入 OpenCode Go API Key → 保存。
也可以推到文件（避免 VR 键盘输入长 Key）：

```sh
adb push opencode_key.txt /sdcard/Android/data/com.picoxr.vragent/files/opencode_key.txt
```

## 使用

- 从桌面/应用列表启动 “VR Agent” 会**直接打开悬浮窗**（不再先显示设置页），
  悬浮窗出现在 dock 上方，**每次打开都是新对话**。
- 设置页从悬浮窗右上角 `⚙` 打开；设置页里也有“打开面板/停止面板”。
- 悬浮窗只保留核心功能：对话、▲/▼ 翻页按钮、语音文本、🎤（自动发送，
  没有发送按钮），右上角 `＋` 新对话 / `⚙` 设置 / `—` 收起；不显示标题和模型名。
- 翻页用按钮而不是拖动，避免和 WinBridge 的面板拖动冲突。
- 语音：点 🎤 → 说话 → 识别文本实时显示 → 停顿/结束自动发送；
  发送后按钮变成 ⏹，任务执行期间随时点它可中止当前请求/工具批次；
  再点 ⏹ 后按钮恢复 🎤。
- 唤醒词：面板打开时直接说“你好御坂”即可开始语音输入；关闭面板或熄屏后
  自动停止监听，重新打开面板/亮屏后恢复。
- 回复流式输出时自动跟随到底部；按 ▲ 可暂停跟随回看历史，按 ▼ 回到最新。
- 设置页底部有固定的「保存全部设置」按钮，滚动到哪里都能直接保存；
  唤醒词卡片里的「应用唤醒词」只立即应用唤醒词。
- UI 跟随系统语言：中文系统显示中文，其他语言显示英文；唤醒词本身仍为中文。
- 模型收到的请求里附带语音输入说明：识别文本可能有同音字、错别字、
  漏字或断句错误，请结合上下文推断真实意图。
- 回复流式显示，结束后 TTS 朗读；默认语速 1.2x，设置页有 0.5x–2.0x 语速滑杆和
  0–100% 音量滑杆（与系统媒体音量独立）。
- 陪伴模式：普通唤醒后说“陪我玩会儿赛车游戏”等，模型会判断应用是否已启动，
  未启动才 `open_app`，然后进入陪伴模式；退出/暂停/静音也可直接用自然语言说。
- 普通模式工具调用轮数可在设置页选 10/20/50/100/不限；不再限制重复工具调用。
- “执行命令前需要用户确认”默认开启：`run_command` 会在确认条显示命令，用户确认后才执行；
  关闭后直接执行。也可用广播切换（见下方调试命令）。
- 模型、思考强度、TTS、语速、TTS 音量、System Prompt、清空会话、命令确认等在 ⚙ 设置页。

## 工具

模型通过 OpenAI 兼容的 `tools` / `tool_calls` 调用，面板会显示执行结果。

**普通工具（直接执行）**

| 工具 | 说明 |
|---|---|
| `list_apps` | 列出可启动应用（label \| package） |
| `open_app` | 按名称/包名打开应用；已在前台或窗口可见时直接返回 already，不重复启动 |
| `companion_control` | 内部工具：模型按自然语言控制陪伴模式 `enter/exit/pause/resume/mute/unmute`，普通模式也提供 |
| `close_app` | 强制停止应用 |
| `media_control` | 播放/暂停/上一首/下一首/停止 |
| `volume` | 音量加/减/设置/静音 |
| `open_url` | 用头显浏览器打开 URL |
| `web_search` | 打开搜索结果页（Bing） |
| `fetch_url` | 抓取网页正文给模型总结 |
| `current_app` | 当前前台应用/窗口 |
| `get_time` | 当前时间/时区 |
| `get_battery` | 电量/充电状态 |
| `screenshot` | 调用系统截图服务保存到 `Pictures/Screenshots`（与头显截图按钮一致：单眼广角 1920×1920 JPEG，模型看不到） |
| `read_screen` | 用系统截图引擎抓取当前屏幕（单眼广角 1920×1920），缩放后临时发给模型，**拍完立即删文件**，图像只存在于内存且不写入会话 |
| `run_command` | 执行 shell 命令并返回 stdout/stderr（默认 `su -c`，`root=false` 时用 `/system/bin/sh`；默认需用户确认，可在设置页关闭） |
| `ime_text` | 通过讯飞 IME commitText 输入中文/任意 UTF-8（先 tap 输入框） |
| `list_windows` | 列出打开的 2D 应用窗口（package、displayId、尺寸） |
| `window_control` | 移动悬浮面板：left/right/up/down/center |

`app-control` 技能还提供 `app_screen` / `app_input` / `app_type` 三个 2D 应用
截图与控制工具；`panel-launch` 技能提供 `panel_launch`（平板模式启动到
PICO Panel Touch 面板）；技能工具是动态加载的，完整说明见 [`SKILLS.md`](SKILLS.md)。

每轮请求会附带当前前台 Activity、焦点窗口和已打开的 2D 窗口（`NS_APP[pkg]`），
帮助模型判断应用是否已经启动；`open_app` 自身也会做前台/窗口/2D display 检查，
已打开时不会重新启动。

`window_control` 通过 WinBridge 在 system_server 里的广播命令通道
（`com.picoxr.winbridge.CMD`）修改面板的归一化位置，只对 WinBridge
桥接的 overlay 面板生效。

**危险工具（必须二次确认）**

| 工具 | 说明 |
|---|---|
| `uninstall_app` | 卸载应用 |
| `clear_app_data` | 清除应用数据 |
| `reboot` / `shutdown` | 重启 / 关机 |
| `write_setting` | 写 Android settings |
| `delete_file` | 删除 /sdcard 下的文件 |

模型调用危险工具时，面板底部出现红色确认条（操作描述 + 取消/确认执行），
确认后才真正执行；拒绝或关闭面板会取消并把结果回传给模型。
`run_command` 的确认行为由设置页“执行命令前需要用户确认”控制（默认开启）：
开启时也在确认条显示要执行的命令，关闭后直接执行。

### 读屏与隐私

`screenshot` / `read_screen`（以及陪伴模式的 `ScreenWatcher`）使用 PICO 系统截图服务
`com.bytedance.pico.screencapture/.ScreenCaptureService`（action
`pvr.intent.action.SCREEN_SHOT`，与系统截图按钮相同），得到**单眼右眼广角
1920×1920** 画面，而不是 `screencap` 的左右双眼拼接图。

`read_screen` 的实现：

1. 通过系统截图服务输出临时 JPEG（app 外部 files 目录，静默、不显示 toast）；
2. 解码并缩放到 1280px，转 JPEG 80；
3. **立即删除临时文件**；
4. JPEG 以 base64 只附加到下一轮请求（不写入历史、不落盘）；
5. 模型答完后清空内存里的 base64；
6. 若系统截图失败（如屏幕熄灭/受保护），回退到 `screencap` 并裁剪单眼右半画面。

`screenshot` 直接触发系统截图按钮同一流程，保存到
`/storage/emulated/0/Pictures/Screenshots/Screenshot_*.jpeg`。

`deepseek-v4.1-flash` 的 `modalities.input` 包含
`image/jpeg|png|gif|webp`，可以直接读图。

## 会话持久化

对话历史（含 tool_calls / tool 结果）和 `x-opencode-session` 保存在
`SharedPreferences("vragent")`，重开面板会恢复最近几条消息；“新对话”清空。

## TTS 实现

1. **首选**：系统 TTS 引擎（`com.iflytek.speechsuite`），
   `android.speech.tts.TextToSpeech`，中英混合、离线、低延迟。
2. **兜底**：sherpa-onnx
   - 中文：`matcha-icefall-zh-en`（快）
   - 英文：`vits-melo-tts-zh_en`
   - 纯中文最后兜底：`vits-piper-zh_CN-xiao_ya-medium`

模型目录（仅系统 TTS 不可用时使用）：

```
/sdcard/Android/data/com.picoxr.vragent/files/tts/
```

## 调试命令

```sh
# TTS 测试
adb shell am broadcast -a com.picoxr.vragent.TTS_TEST -p com.picoxr.vragent
adb shell "am broadcast -a com.picoxr.vragent.TTS_TEST \
  --es text '你好，我是你的 VR Agent。' -p com.picoxr.vragent"

# 直接打开设置页（正常启动 App 会直接开悬浮窗）
adb shell am start -n com.picoxr.vragent/.MainActivity --ez settings true

# 打开 / 收起 / 清空会话（每次打开都是新对话）
adb shell am broadcast -a com.picoxr.vragent.SHOW_UI -p com.picoxr.vragent
adb shell am broadcast -a com.picoxr.vragent.HIDE_UI -p com.picoxr.vragent
adb shell am broadcast -a com.picoxr.vragent.CLEAR_UI -p com.picoxr.vragent

# 直接发一条消息
adb shell "am broadcast -a com.picoxr.vragent.SEND_TEXT \
  --es text '你好' -p com.picoxr.vragent"

# 语音开始/停止
adb shell am broadcast -a com.picoxr.vragent.VOICE -p com.picoxr.vragent

# 陪伴模式开/关
adb shell am broadcast -a com.picoxr.vragent.SET_COMPANION \
  --ez enabled true -p com.picoxr.vragent

# 确认/拒绝危险操作（UI 按钮的等价命令）
adb shell "am broadcast -a com.picoxr.vragent.CONFIRM --ez approve true -p com.picoxr.vragent"

# 执行命令前是否需要确认（设置页同理）
adb shell "am broadcast -a com.picoxr.vragent.SET_CMD_CONFIRM --ez enabled true -p com.picoxr.vragent"

# 直接移动面板（WinBridge 命令通道）
adb shell "am broadcast -a com.picoxr.winbridge.CMD --es pkg com.picoxr.vragent --ef dx -0.08 --ef dy 0.04"

# 模拟一条语音识别结果（测试悬浮窗显示/自动发送）
adb shell "am broadcast -a com.picoxr.vragent.IME_RESULT \
  --es text '你好' --ez last true -p com.picoxr.vragent"

# 日志
adb logcat -s VrAgentIme VrAgentApi VrAgentUi VrAgentTts VrAgentCmd
```

> `--es text "带 空格 的句子"` 在 adb shell 里会被拆开，请用
> `adb shell "am broadcast ... --es text '带 空格 的句子' ..."`。

## OpenCode Go

- Base：`https://opencode.ai/inference/go`
- 模型：`GET /v1/models`
- 对话：`POST /v1/chat/completions`（SSE，OpenAI 兼容）
- 用量：`GET /v1/usage`
- Header：`Authorization`、`User-Agent: PicoVrAgent/1.4.0`、
  `x-opencode-session`（每会话稳定 UUID）
- 思考强度：默认不发送 `reasoning_effort`；低/高/最高 → `low/high/max`。

默认模型：`deepseek-v4.1-flash`。

## 已知限制

- 改 hook 后必须重启 IME 进程/设备，否则讯飞进程仍运行旧模块代码。
- 陪伴模式为实验性：本地 1 fps 系统截图抓帧可能影响部分游戏帧率；不同影视 App 的
  受保护画面会被判为黑屏并退出陪伴模式；主动吐槽频率仍可能偏多。
- 陪伴模式的连续 ASR、抓帧和主动模型请求会增加耗电与流量；可在设置里降低检测频率、
  调低吐槽频率或开启省流模式。
- 冷启动后如果键盘从未出现过，`app.dkg` 可能还没创建；hook 会退回
  `coz.a(true,true,0)` 直接启动引擎，识别结果仍由 `cpb` 回调广播。
- 系统 TTS 引擎首次启动会申请权限（已授权后不再弹）；本仓库不附带引擎 APK。
- OpenCode Go 的 `deepseek-v4.1-flash` 暴露的是 low/high/max 三档，没有 medium；
  “默认”表示不发送 `reasoning_effort`，由网关决定。
- 系统键盘在独立的 `NS_INPUT_METHOD` 显示上，2D 应用截图里可能看不到光标/键盘；
  这是正常的，点完输入框直接调用 `ime_text` / `app_type` 即可。
- `FLAG_SECURE` / DRM 应用的 `app_screen` 截图可能黑屏。
- 系统截图服务可能因屏幕熄灭、受保护内容或忙状态超时；实现会在超时后重置
  截图服务并回退到 `screencap`。
- sherpa 兜底的英文（MeloTTS）在 XR2 上较慢（RTF≈3），仅作备用。
- 手柄快捷键召唤尚未实现。
- 读屏截图只存在于内存，答完即清；详见“工具”里的 `read_screen`。

## 许可证

GPL-3.0（依赖的 LSPosed API 为 GPL-3.0）。见 `LICENSE` 和
`THIRD_PARTY_NOTICES.md`。
