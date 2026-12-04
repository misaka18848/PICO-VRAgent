# VR Agent — 设计文档

## 1. 目标

在 PICO 4 里跑一个**2D 悬浮 Agent**：

- 通过 WinBridge 显示在 dock 上方，游戏内可见、不挡射线；
- 语音输入复用**系统讯飞输入法**（LSPosed hook，程序化启动/停止）；
- 本地/离线 TTS 朗读回复（本机没有 Android TTS 引擎）；
- 直连 **OpenCode Go**，默认模型 `deepseek-v4.1-flash`（ds4.1f），可切换；
- 工具可直接执行；**卸载/删除/清数据/重启/写系统等破坏性操作必须二次确认**。

不做 3D、不做 avatar、不做空间音频、不引入 PC 后端。

## 2. 总体架构

```
┌──────────────────────────── PICO 头显 ────────────────────────────┐
│                                                                   │
│  VrAgent App (com.picoxr.vragent)                                 │
│    ├─ AgentPanel (TYPE_APPLICATION_OVERLAY, 2D Compose UI)         │
│    │    └─ WinBridge → PICO 面板（视觉层 flg=0 + 输入层 flg=1）     │
│    ├─ AgentService (前台服务)                                      │
│    │    ├─ OpenCodeGoClient (SSE / chat / models / usage)          │
│    │    ├─ SessionStore (Room)                                    │
│    │    ├─ ToolRouter (SAFE / DESTRUCTIVE)                        │
│    │    ├─ TtsPlayer (离线 sherpa-onnx / 云端)                     │
│    │    └─ VoiceClient (发广播给 IME hook)                         │
│    └─ MainActivity (设置/调试/模型 Key)                            │
│                                                                   │
│  ImeVoiceBridge (LSPosed, scope com.iflytek.inputmethod.pico)     │
│    ├─ hook FlyIME.onCreate → 注册广播                             │
│    ├─ hook app.dkg 构造 → 保存当前键盘 ViewModel                  │
│    └─ VOICE_START/STOP → dkg.F() / dkg.H() / coz.b()              │
│                                                                   │
│  ControllerShortcut (LSPosed, SystemExt)  [M2]                    │
│    └─ 长按菜单 → 召唤 Agent + 临时输入层 + 语音                    │
└───────────────────────────────────────────────────────────────────┘
```

## 3. 关键决策

| 项 | 决定 |
|---|---|
| 形态 | 2D 悬浮窗，WinBridge overlay，dock 上方 |
| 语音 | 讯飞 IME，LSPosed hook 启动；不自己做 STT |
| TTS | 本机**没有** Android TTS 引擎（`TTS_SERVICE` 为空）；需内置离线 TTS（sherpa-onnx VITS/Piper）或云端 TTS |
| 后端 | 全部在头显内 |
| 模型 | OpenCode Go，默认 ds4.1f，可切 |
| 工具 | SAFE 直接执行；DESTRUCTIVE 二次确认 |
| 3D | 不做 |

## 4. 悬浮窗与 WinBridge

- Agent 创建一个 `TYPE_APPLICATION_OVERLAY` 窗口（默认 900×520dp），
  WinBridge 自动桥接成 PICO 面板：
  - 视觉层 `FLAG_NO_TOUCHABLE`（`Panel+0x4=0`），游戏内不挡射线；
  - 输入层 `flags=0`，dock 展开时创建，收起时销毁。
- 召唤/收起：
  - dock 展开时可点；
  - M2 加手柄快捷键：临时创建输入层 + 显示面板 + 弹出 IME + 启动语音。
- 面板状态：
  - `orb`：小圆角条，显示状态/波形；
  - `compact`：语音条 + 最近一句；
  - `full`：完整聊天。

## 5. 语音链路

### 5.1 免手（hook 讯飞 IME）

完整静态分析见 `VOICE_ANALYSIS.md`。调用链：

```
djq.onClick (R.id.fl_speech)
  → dkg.F()
      → 检查 RECORD_AUDIO
          ├─ true  → dkg.H()
          │            → cav.a(true)
          │            → coz.a(true, true, 0)
          └─ false → 权限申请
```

引擎初始化（`ckp.j()`）：

- 复制 `assets/speech/esrres` 到 workspace；
- `coz.c().a(context, LoginConfig, workspace)`：
  - 解压并加载 `assets/libs/*.so`（`libspeechlib.so`、`libEdgeEsr.so`、
    `libmaxengine_esr.so` 等）；
  - `esrEnable=1`，初始化离线 ESR，无云端 appid；
  - `XFSpeechRecognizer.setConfig(json)`。

启动识别：

```
coz.a(z, z2, lang)
  → XFSpeechRecognizer.startListening(z)  // native session id
  → new dqn() + dqo 16kHz 录音
  → cox.onSessionBegin
```

结果：

```
cpb.onResultCallBack
  → cpg（校验 session id）
  → cox.a(text, isLast) → dkh.a
  → dkg.a(text, isLast) → commitTextBySpeech
  → InputConnection.commitText
```

**关键前提**：本机 `RECORD_AUDIO` 默认没有授予讯飞输入法
（`granted=false`）。未授权时引擎 session 无效/录音无音频，表现为
“启动了但没结果”。授权：

```sh
su -c "pm grant com.iflytek.inputmethod.pico android.permission.RECORD_AUDIO"
```

授权后实测 `native startListening -> 100001`，`dkg.F()` 启动成功。

### 5.2 手动兜底

- 用户点输入框 → 系统 IME → 点麦克风（现有行为）；
- 若 hook 失效，不阻塞手动路径。

### 5.3 触发

- M0/M1：Agent 面板上的麦克风按钮（需 dock 展开）；
- M2：长按菜单键（SystemExt hook）→ 临时输入层 + IME + 语音；
- 可选：离线 KWS 唤醒词（后续，不在 MVP）。

## 6. TTS

本机 `cmd package query-services -a android.intent.action.TTS_SERVICE`
返回空，`TextToSpeech` 初始化 `-1`，**没有系统 TTS 引擎**。

方案：

| 方案 | 优点 | 缺点 |
|---|---|---|
| 离线 sherpa-onnx VITS/Piper | 无网络、隐私、稳定 | APK/模型体积（约 30–100MB），需 JNI/AAR |
| 云端 TTS（Edge/Azure/OpenAI 等） | 音质好、体积小 | 需要网络/Key，延迟 |
| 自建 TTS 服务 | 可控 | 需要后端（本设计不引入 PC 后端） |

默认建议：**离线 sherpa-onnx 中文 VITS**（M1 先接一个模型，后续可换）。
如果用户更在意音质且网络稳定，可切云端 TTS。

## 7. OpenCode Go

- Base：`https://opencode.ai/zen/go`（实现时以官方文档为准）。
- Auth：`Authorization: Bearer <Go API Key>`，存 `EncryptedSharedPreferences`。
- 模型目录：`/models`，缓存；字段：
  - `id/name`、协议（chat/messages/responses）、`go.monthly_usage`、
    `training`、`zdr`、`limited_regions`。
- 默认模型：`deepseek-v4.1-flash`（ds4.1f）。
- 对话：OpenAI 兼容 `/chat/completions` SSE；其它协议做 adapter。
- 工具调用：流式解析 `tool_calls` → 本地执行 → 回填 → 继续。
- 用量：本地按模型累计；显示 5h/周/月窗口；额度预警。
- Provider 抽象：预留 Zen / 自带 Key / Ollama。

## 8. 会话与存储

Room 表：

- `sessions(id, title, model, system_prompt, created_at, updated_at)`
- `messages(id, session_id, role, content, reasoning, created_at, usage_json)`
- `tool_calls(id, message_id, name, args, result, status, risk)`
- `memories(id, key, value, updated_at)`（长期记忆，M3）
- `usage(model, day, input_tokens, output_tokens, cost_micros)`

上下文管理：保留最近 N 轮 + 摘要；附件只存路径/OCR 文本。

## 9. 工具与风险分级

### SAFE（直接执行）
- 时间/日期/电量/存储/温度；
- 打开/关闭/切换应用；
- 移动/缩放/隐藏 WinBridge 窗口；
- dock 展开/收起、返回主页；
- 媒体播放/暂停/下一首、音量、亮度；
- 通知、闹钟、提醒、剪贴板；
- 网页搜索/抓取、天气；
- 读文件（白名单目录）、PDF/图片文本；
- 截屏/OCR、摄像头抓帧；
- 受控 shell 只读命令（`dumpsys`/`top`/`df`/`pm list`）。

### DESTRUCTIVE（必须确认）
- 卸载应用、清除应用数据；
- 删除/覆盖文件、格式化；
- force-stop 关键应用/系统进程；
- 重启/关机/恢复出厂；
- 修改系统设置（`settings put` 关键项）、禁用系统应用；
- 写 `/system`、`/data/adb`；
- shell 写/删除/权限变更。

确认 UI：Agent 面板弹卡片，TTS 念摘要；点“确认”或说“确认”才执行。
`ToolRouter` 强制执行，模型输出无法绕过。

## 10. 模块划分

```
MODULE/vr_agent/
  app/                     com.picoxr.vragent（UI + service）
  xposed/                  LSPosed hooks
    AgentHook.java         xposed_init
    ImeVoiceBridge.java    讯飞 IME
    ControllerShortcut.java (M2)
  VOICE_ANALYSIS.md        讯飞语音完整静态分析
  DESIGN.md
  build.ps1
```

## 11. 里程碑

- **M0 PoC**：IME hook + RECORD_AUDIO 授权 + 广播 + 测试输入框；
  验证识别文字自动进入输入框。
- **M1**：Agent 悬浮窗 + OpenCode Go 流式 + 模型选择 + 离线 TTS +
  会话。
- **M2**：手柄快捷键 + WinBridge 临时输入层 + 工具
  （应用/窗口/媒体/搜索/OCR）。
- **M3**：破坏性确认、记忆、用量、设置页、稳定性。

## 12. 风险

- 讯飞 IME 混淆类随版本变化；保留手动麦克风兜底。
- **RECORD_AUDIO 是运行时权限，默认未授予**；需 root 授权或首次手动授权。
- 讯飞语音是离线 ESR；如果模型/资源损坏，需要重新初始化 IME。
- 本机无系统 TTS，必须内置离线引擎或接云端。
- WinBridge 临时输入层在游戏内会短暂占用射线；用完立即销毁。
- OpenCode Go 各模型协议不同，需要 adapter 和逐模型验证。
