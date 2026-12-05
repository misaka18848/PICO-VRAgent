# Third-party notices

- **LSPosed API** (`libs/api-82.jar`) — GPL-3.0.
  https://github.com/LSPosed/LSPosed
  The module as a whole is distributed under GPL-3.0 for this reason.

- **sherpa-onnx** (`libs/sherpa/classes.jar`, `lib/arm64-v8a/*.so`) —
  Apache License 2.0. https://github.com/k2-fsa/sherpa-onnx

- **sherpa-onnx KWS model** (`assets/kws/*.onnx`, `assets/kws/tokens.txt`) —
  Apache License 2.0. Model: `sherpa-onnx-kws-zipformer-wenetspeech-3.3M-2024-01-01`.
  https://github.com/k2-fsa/sherpa-onnx/releases/tag/kws-models

- **Kotlin standard library** (`libs/kotlin-stdlib.jar`) — Apache License 2.0.
  https://github.com/JetBrains/kotlin

## Not included

- The iFlytek TTS engine APK (`com.iflytek.speechsuite`) is proprietary and is
  **not** redistributed. Install a licensed copy yourself if you want that
  engine; otherwise the app falls back to sherpa-onnx.
- The sherpa-onnx voices/models (`matcha-icefall-zh-en`,
  `vits-melo-tts-zh_en`, `vits-piper-zh_CN-xiao_ya-medium`) are downloaded
  separately by the user.
