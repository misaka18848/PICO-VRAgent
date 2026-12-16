# VR Agent 技能（Skills）

技能让 Agent 在不重新打包 APK 的情况下获得新工具：放一个目录进去，下一次请求就会加载。

## 目录

```
/sdcard/Android/data/com.picoxr.vragent/files/skills/
```

启动/请求时会检查 APK 内置的 `assets/skills`，把**缺失**的内置技能目录补齐到这里（已存在的目录不覆盖，保留用户修改）；之后可以直接用 adb / 文件管理器增删改。
每次请求都会重新扫描目录，所以**不需要重启或重装**。

可选共享目录（如果系统允许读取）：

```
/sdcard/PICO-VRAgent/skills/
```

## 结构

```
skills/
  app-control/
    SKILL.md          # 必需：给模型看的说明
    tools.json        # 可选：暴露给模型的工具
    scripts/
      app_screen.sh
      app_input.sh
```

### SKILL.md

```markdown
---
name: app-control
description: Capture and control a specific 2D app.
---

# 这里写详细说明
什么时候用、参数含义、注意事项……
```

- `name` / `description` 会注入 system prompt；
- 模型可以调用内置的 `read_skill(name)` 读取完整正文；
- 正文最多 24 KB。

### tools.json

```json
{
  "tools": [
    {
      "name": "app_screen",
      "description": "Capture a specific 2D app window.",
      "parameters": {
        "type": "object",
        "properties": {
          "app": { "type": "string" }
        },
        "required": ["app"]
      },
      "command": "scripts/app_screen.sh",
      "timeout": 15000,
      "root": true,
      "destructive": false
    }
  ]
}
```

字段：

| 字段 | 说明 |
|---|---|
| `name` | 工具名，只能包含字母/数字/下划线，不能和已有工具重名 |
| `description` | 给模型看的工具说明 |
| `parameters` | JSON Schema |
| `command` | 相对技能目录的脚本路径 |
| `timeout` | 毫秒，默认 15000，最大 120000 |
| `root` | 是否用 `su -c` 执行，默认 true |
| `destructive` | true 时复用现有的“危险操作二次确认” |

## 脚本参数

脚本以技能目录为 cwd 执行，环境变量：

```
SKILL_ARGS        # 完整参数 JSON
SKILL_NAME        # 技能目录名
SKILL_TOOL        # 工具名
SKILL_DIR         # 技能目录绝对路径
SKILL_CACHE       # App 可写缓存目录
SKILL_<KEY>       # 每个参数一个，例如 SKILL_APP、SKILL_X
```

`app` / `package` 参数会先经过应用名解析，脚本拿到的是包名。

## 图片输出

脚本打印下面任意一行，Agent 会把图片附到下一次模型请求：

```
IMAGE_FILE:/absolute/path.png
IMAGE_BASE64:<base64>
```

- `IMAGE_FILE` 必须位于 `SKILL_CACHE` 下；
- Agent 会缩放成最大 1280 宽、JPEG 80，然后**删除源文件**；
- 截图不会写进历史，也不会持久化；
- 内置 `screenshot` / `read_screen` 使用系统截图服务（与系统截图按钮一致的单眼广角 1920×1920），不再使用左右双眼拼接图；`app_screen` 仍按 `displayId` 截取指定 2D 应用窗口。

## 内置管理工具

| 工具 | 作用 |
|---|---|
| `list_skills` | 列出已加载技能、工具数、目录 |
| `read_skill` | 读取某个 SKILL.md 的完整正文 |
| `reload_skills` | 重新扫描（通常不需要，每次请求都会扫） |
| `list_windows` | 列出当前打开的 2D 应用窗口（包名、displayId、尺寸） |

## 文本输入

- 优先 `app_type(app, x, y, text, submit)`：点输入框 → 讯飞 IME commitText
  一次写入整段（支持中文/任意 UTF-8）→ 返回新截图；
- 已经点过输入框时，也可以用 `ime_text(text)`；
- `app_input action=text` 现在也走 IME commit；
- 系统键盘在独立的 `NS_INPUT_METHOD` 显示上，应用截图里可能看不到光标或
  键盘；这是正常的，不要因此按返回；
- 提交/搜索用 `app_input action=key keycode=66`（回车）。

## 默认技能：app-control

安装后自带：

- `app_screen`：截取指定 2D 应用的 `NS_APP[包名]` 窗口（最多等 5 秒）；
- `app_input`：`tap` / `swipe` / `long_press` / `key` / `text`，
  执行后自动返回新的应用截图，模型不需要再单独调用 `app_screen` 验证；
- `app_type`：点击输入框后通过讯飞 IME 提交整段 UTF-8/中文文本。

它通过 `dumpsys display` 找 `NS_APP[包名]` 的 displayId，再执行：

```bash
screencap -p -d <displayId> ...
input -d <displayId> tap x y
input -d <displayId> swipe x1 y1 x2 y2 300
```

## 默认技能：panel-launch

`panel-launch` 提供 `panel_launch(app)`，把应用以**平板模式**启动到
`panel_touch` 模块创建的 6DoF 面板中（对应资源库长按菜单的“平板模式启动”）：

- `app` 可以是应用名（中/英文）或包名，执行前会先解析成包名；
- 脚本校验包已安装且 `/data/adb/modules/panel_touch/bin/pt` 存在后执行
  `pt openapp <pkg>`；
- 返回 `ok <panelId>`（新建面板）或 `ok <panelId> reused`（复用同包名面板），
  失败返回 `ERROR: ...`（如未安装 `panel_touch`、包未安装、无启动 Intent）；
- 面板模式应用不在 `NS_APP[包名]` 虚拟显示上，`app_screen` / `app_input`
  不适用；需要查看屏幕用 `read_screen`（系统截图），或让用户直接用手追触控面板。

## 添加新技能

```powershell
# 例：my-skill 目录里有 SKILL.md / tools.json / scripts/
adb push my-skill /sdcard/Android/data/com.picoxr.vragent/files/skills/
```

下一次对话就会看到新技能。删除同理：

```powershell
adb shell rm -rf /sdcard/Android/data/com.picoxr.vragent/files/skills/my-skill
```

## 注意

- 技能脚本默认以 root 执行，只放可信技能；
- DRM / `FLAG_SECURE` 应用截图可能黑屏；
- 目标应用必须先有 `NS_APP[包名]` 的 2D 窗口（先 `open_app`）；
- 坐标是应用窗口的逻辑坐标，不是 VR 屏幕坐标；
- 内置的 `app-control` / `panel-launch` 放在 `assets/skills`，修改它们需要重新打包一次；用户自己的技能不需要。
