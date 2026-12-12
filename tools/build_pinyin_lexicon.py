"""Build the offline lexicon from AOSP PinyinIME's jni/data/rawdict_utf16_65105_freq.txt.

Source revision 49aebad1c1cfbbcaa9288ffed5161e79e57c3679, Apache License 2.0.
Usage: python tools/build_pinyin_lexicon.py PATH_TO_RAWDICT
"""
import math
import sys
from collections import defaultdict
from pathlib import Path

target = Path(__file__).resolve().parents[1] / "app/src/main/assets/pinyin"
target.mkdir(parents=True, exist_ok=True)
groups = defaultdict(list)
for line in Path(sys.argv[1]).read_text(encoding="utf-16").splitlines():
    word, frequency, _, *syllables = line.split()
    spelling = "'".join(syllables)
    groups[spelling[0]].append((spelling, float(frequency), word))

total = sum(freq for entries in groups.values() for _, freq, _ in entries)
for initial, entries in groups.items():
    with (target / f"{initial}.tsv").open("w", encoding="utf-8", newline="\n") as out:
        for spelling, freq, word in sorted(entries, key=lambda e: (e[0], -e[1], e[2])):
            cost = round(100 * math.log(total / max(freq, 0.01)))
            print(spelling, word, cost, sep="\t", file=out)

