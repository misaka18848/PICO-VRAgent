# -*- coding: utf-8 -*-
"""Append English words from the MeloTTS lexicon to the Matcha zh_en lexicon.

MeloTTS lexicon lines look like:  hello hh ah l ow 7 8 7 9
(the trailing digits are tone ids).  Matcha's lexicon uses espeak-style IPA
tokens, so convert ARPAbet -> IPA and split diphthongs into single phones.
"""
import io
import os
import re

BASE = os.environ.get(
    "VRAGENT_MODELS",
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
MELO = os.path.join(BASE, "vits-melo-tts-zh_en", "lexicon.txt")
MATCHA = os.path.join(BASE, "matcha-icefall-zh-en", "lexicon.txt")
OUT = os.path.join(BASE, "matcha-icefall-zh-en", "lexicon-merged.txt")

ARPA = {
    "AA": "ɑ", "AE": "æ", "AH": "ʌ", "AO": "ɔ", "AW": "a ʊ", "AY": "a ɪ",
    "B": "b", "CH": "t ʃ", "D": "d", "DH": "ð", "EH": "ɛ", "ER": "ɜ r",
    "EY": "e ɪ", "F": "f", "G": "g", "HH": "h", "IH": "ɪ", "IY": "i",
    "JH": "d ʒ", "K": "k", "L": "l", "M": "m", "N": "n", "NG": "ŋ",
    "OW": "o ʊ", "OY": "ɔ ɪ", "P": "p", "R": "r", "S": "s", "SH": "ʃ",
    "T": "t", "TH": "θ", "UH": "ʊ", "UW": "u", "V": "v", "W": "w",
    "Y": "j", "Z": "z", "ZH": "ʒ",
}

word_re = re.compile(r"^[a-z][a-z'\-\.]*$", re.I)

existing = set()
merged = []
with io.open(MATCHA, encoding="utf-8") as f:
    for line in f:
        line = line.rstrip("\n")
        if not line.strip():
            continue
        merged.append(line)
        existing.add(line.split()[0].lower())

added = 0
with io.open(MELO, encoding="utf-8") as f:
    for line in f:
        parts = line.split()
        if len(parts) < 2:
            continue
        word = parts[0]
        if not word_re.match(word):
            continue
        # A line is ASCII English if every phone before the numeric tones is
        # an ARPAbet symbol.
        phones = []
        ok = True
        for p in parts[1:]:
            if p.isdigit():
                break
            if p.upper() in ARPA:
                phones.extend(ARPA[p.upper()].split())
            else:
                ok = False
                break
        if not ok or not phones:
            continue
        key = word.lower()
        if key in existing:
            continue
        existing.add(key)
        merged.append(key + " " + " ".join(phones))
        added += 1

with io.open(OUT, "w", encoding="utf-8", newline="\n") as f:
    f.write("\n".join(merged) + "\n")

print("matcha entries:", len(merged) - added, "added:", added, "total:", len(merged))
print("out:", OUT)
