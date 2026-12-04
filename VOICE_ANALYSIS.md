# 讯飞输入法语音链路（完整静态分析）

设备：PICO 4 5.13.7，讯飞输入法 11.0
包：`com.iflytek.inputmethod.pico`
默认 IME：`com.iflytek.inputmethod.FlyIME`

## 1. 结论

- 讯飞语音是**IME 内部闭环**：没有 `RecognitionService`，没有导出
  Activity/Service/广播；不能从外部直接调用。
- 引擎是离线 ESR（`esrEnable=1`）+ 自带 `assets/libs/*.so` 和
  `assets/speech/esrres`，登录配置里没有云端 appid。
- **本机 `RECORD_AUDIO` 默认没有授予讯飞输入法**
  （`granted=false`）。这是“启动了但没结果”的根因。
- 授予权限后，`XFSpeechRecognizer.startListening` 返回有效 session
  （实测 `100001`），`dkg.F()` 启动成功。
- 识别结果最终通过 `dkg.a(String,boolean)` →
  `commitTextBySpeech` 写入当前输入框，不需要跨进程传数据。

## 2. 麦克风按钮调用链

```
InputView (R.id.fl_speech)
  → djq.onClick(View)
  → dkg.F()
      → RequestPermissionUtil.checkPermission(RECORD_AUDIO)
          ├─ true  → H()
          └─ false → I()  (弹权限申请)
  → dkg.H()
      → p = !p
      → p == true:
          cav.a(true)
          coz.a(true, true, 0)
      → p == false:
          cav.a(false)
          coz.a()
```

关键类：

| 类/方法 | 作用 |
|---|---|
| `app.djq.onClick` | 键盘点击；`id == doo.fl_speech` 时调 `dkg.F()` |
| `app.dkg.F()` | 公共入口；检查 RECORD_AUDIO |
| `app.dkg.H()` | 私有；切换语音状态并调用引擎 |
| `app.cav.a(boolean)` | 全局语音状态标志 |
| `app.coz.a(boolean,boolean,int)` | 启动识别 |
| `app.coz.a()` / `b()` | 正常停止 / 取消 |

## 3. 引擎初始化

`app.ckp.onCreate(InputMethodService)`（ImeProxy）→ `ckp.j()`：

```java
LoginConfig a = a(context);            // df="pico_vr", workspace=...
FileUtils.copyDirFromAssets(context, "speech/esrres", a.workspace, true);
coz.c().a(context, a, a.workspace);
```

`coz.a(Context, LoginConfig, workspace)`：

- `ekg.a(context)`：从 `assets/libs` 解压并 `System.load`：
  `libEVad.so`, `libc++_shared.so`, `libiflytek-opus.so`,
  `libmaxengine_esr.so`, `libspeex_fyj2.so`, `libvipfont.so`,
  `libxblas.so`, `libxlite.so`, `libEdgeEsr.so`, `libspeechlib.so`；
- `dqo.e().a(context)`：初始化录音服务；
- 设置 `XFSpeechRecognizerConfig`：
  - `esrEnable = 1`
  - `esrWorkSpace = workspace`
  - `customEsrEngine = false`
  - `controlConfig.debugLog`
- `XFSpeechRecognizer.setConfig(config)` → `enq.a(config)` →
  `Gson.toJson` → native `setConfig(json)`。

## 4. 启动识别

`coz.a(z, z2, lang)`：

```java
config.sessionConfig.pgs = z2;
config.sessionConfig.language = lang;
XFSpeechRecognizer.setConfig(config);
this.g = XFSpeechRecognizer.startListening(z);   // native session id
this.h = new dqn();          // 录音回调
this.h.a(this.c);            // cpa: writeAudio -> XFSpeechRecognizer
this.h.d();                  // dqo.e().a(this, true) 开始 16kHz 录音
this.b.c();                  // cox.onSessionBegin
```

`XFSpeechRecognizer` → `enq.a(boolean)` →
`XFSpeechRecognizerUtil.startListening(z)`（native）。

返回 `Long` 是 session id：

- 有效：> 0（实测 `100001`）；
- 失败：通常为 -1 / 0。

## 5. 结果回传与写入输入框

```
native callback
  → app.cpb.onResultCallBack(session, id, text, isLast)
      → Handler.post(cpg)
          → 校验 session == coz.g
          → coz.b(cox).a(text, isLast)
              → dkh.a(text, isLast)
                  → dkg.a(text, isLast)
                      → dkn / commitTextBySpeech
                          → InputConnection.commitText(...)
```

`coz.b` 是 `dkg` 构造时通过 `coz.a(new dkh(this))` 设置的 `cox` 监听器。
如果 `dkg` 不存在，`coz.a` 会在 `this.b.c()` 处 NPE。

## 6. 为什么之前的 PoC 没用

1. 直接调用 `coz.a(true,true,0)` 绕过了 `dkg.F()` 的权限检查；
2. 本机讯飞输入法 **RECORD_AUDIO granted=false**，录音器拿不到音频；
3. 引擎 session 可能返回 -1/0，或录音全静音，结果永远不回调；
4. 如果 `dkg` 尚未创建，`coz.b` 为空也会失败；
5. `app.dkg` 在运行时没有无参构造（Xposed `findMethodExact` 报
   `NoSuchMethodError`），必须用 `hookAllConstructors`。

修复：

```sh
su -c "pm grant com.iflytek.inputmethod.pico android.permission.RECORD_AUDIO"
```

之后实测：

```
VrAgentIme: native startListening -> 100001
VrAgentIme: dkg.F() start
```

## 7. 最终 Hook 设计

- `FlyIME.onCreate` after：注册动态广播；
- `app.dkg` 所有构造 after：保存当前 ViewModel；
- 广播 `VOICE_START`：
  - `dkg` 存在 → 调 `dkg.F()`（与麦克风按钮完全一致）；
  - 不存在 → 兜底 `coz.a(true,true,0)`；
- `VOICE_STOP`：`dkg.H()`（正常停止）；
- `VOICE_CANCEL`：`coz.b()`；
- 可选诊断：
  - `XFSpeechRecognizer.startListening` 记录 session id；
  - `app.cpb.onResultCallBack` / `onError` 记录识别结果；
  - `app.dkg.a(String,boolean)` 记录最终提交文本。

## 8. 部署要求

- LSPosed scope：`com.iflytek.inputmethod.pico`；
- 讯飞输入法必须是当前输入法；
- 目标输入框必须获得焦点（InputConnection 存在）；
- **RECORD_AUDIO 必须授予**（root 一次性）：
  `pm grant com.iflytek.inputmethod.pico android.permission.RECORD_AUDIO`；
- IME 升级/重装后权限可能重置，需要重新授予。

## 9. 非 Hook 方案评估

- `android.speech.RecognitionService`：系统没有注册，不可用；
- `RecognizerIntent.ACTION_RECOGNIZE_SPEECH`：讯飞没有导出对应 Activity；
- `com.pvr.voiceassistant` / `com.pvr.assistanthmd`：本机未安装；
- `com.picovr.enterpriseassistant`：ToB 助手，未运行，不作为通用方案；
- 直接复用讯飞 `.so` + `esrres`：理论可行，但需要复制 10 个 native lib、
  离线资源、FIGI/登录配置，且原生库可能校验包名/签名，风险更高。
- 结论：**LSPosed hook IME 是当前最稳的非侵入方案**，前提是授予
  RECORD_AUDIO。
