# vendor

本目录**不再包含**第三方 TTS 引擎 APK。

- `com.iflytek.speechsuite`（讯飞语音引擎）是第三方闭源软件，本仓库不分发。
  如需使用，请安装你有权使用的版本，并设置：

  ```sh
  adb shell settings put secure tts_default_synth <engine.package>
  ```

- 不安装引擎时，App 会自动回退到 sherpa-onnx 离线模型。模型文件需要自备，
  放在 `/sdcard/Android/data/com.picoxr.vragent/files/tts/`，目录结构见
  根目录 README 的“TTS 实现”。

## Matcha English lexicon

`matcha-icefall-zh-en` 官方 lexicon 只有拼音，英文会被当作 OOV 丢弃。设备上
使用的是把 MeloTTS zh_en 的英文词条（ARPAbet → IPA）合并进去的版本。
生成脚本：`../tools/build_merged_lexicon.py`（需要两份模型目录）。
