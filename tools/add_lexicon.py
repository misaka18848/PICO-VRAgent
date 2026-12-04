# -*- coding: utf-8 -*-
import io
p = r"C:\Users\idea\AppData\Local\Temp\opencode\vr_agent\matcha-icefall-zh-en\lexicon-merged.txt"
extra = {
    "youtube": "j u t u b",
    "opencode": "o ʊ p ə n k o ʊ d",
    "deepseek": "d i p s i k",
    "github": "g ɪ t h ʌ b",
    "google": "g u g ə l",
    "pico": "p i k o ʊ",
    "vr": "v i ɑ r",
    "ai": "e ɪ a ɪ",
    "api": "e ɪ p i a ɪ",
    "chatgpt": "t ʃ æ t g i p i t i",
    "netflix": "n ɛ t f l ɪ k s",
    "tiktok": "t ɪ k t ɔ k",
    "spotify": "s p ɔ t ɪ f a ɪ",
    "whatsapp": "w ʌ t s æ p",
    "opencode.ai": "o ʊ p ə n k o ʊ d e ɪ a ɪ",
}
has = set()
with io.open(p, encoding="utf-8") as f:
    for line in f:
        s = line.split()
        if s:
            has.add(s[0].lower())
add = []
for w, ph in extra.items():
    if w not in has:
        add.append(w + " " + ph)
if add:
    with io.open(p, "a", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(add) + "\n")
print("added", add)
