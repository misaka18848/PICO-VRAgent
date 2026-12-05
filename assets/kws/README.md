# Wake-word model

- Model: `sherpa-onnx-kws-zipformer-wenetspeech-3.3M-2024-01-01`
- Task: keyword spotting (Chinese, pinyin initial/final tokens)
- License: Apache License 2.0
- Source: https://github.com/k2-fsa/sherpa-onnx/releases/tag/kws-models

The int8 encoder/decoder/joiner and `tokens.txt` are bundled so wake-word
detection works offline. `WakeWordEngine` copies them to the app's internal
`files/kws/` directory on first use and writes a runtime `keywords.txt`
generated from the user's wake word.
