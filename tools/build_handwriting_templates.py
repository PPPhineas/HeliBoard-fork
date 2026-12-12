"""Convert hanzi-writer-data 2.0.1 medians into HeliBoard's offline stroke index.

Usage: python tools/build_handwriting_templates.py path/to/hanzi-writer-data-2.0.1.tgz
Source: https://registry.npmjs.org/hanzi-writer-data/-/hanzi-writer-data-2.0.1.tgz
"""
import bisect
import json
import math
from pathlib import Path
import struct
import sys
import tarfile


def encode_glyph(strokes):
    # Font coordinates increase upwards. The touch canvas increases downwards.
    points = [(x, -y) for stroke in strokes for x, y in stroke]
    xs, ys = zip(*points)
    cx = (min(xs) + max(xs)) / 2
    cy = (min(ys) + max(ys)) / 2
    span = max(max(xs) - min(xs), max(ys) - min(ys), 1)
    result = bytearray()
    for stroke in strokes:
        lengths = [0]
        for start, end in zip(stroke, stroke[1:]):
            lengths.append(lengths[-1] + math.dist(start, end))
        for sample in range(6):
            target = lengths[-1] * sample / 5
            i = min(len(stroke) - 1, bisect.bisect_left(lengths, target))
            x, y = stroke[i]
            if i and lengths[i] > lengths[i - 1]:
                t = (lengths[i] - target) / (lengths[i] - lengths[i - 1])
                x += (stroke[i - 1][0] - x) * t
                y += (stroke[i - 1][1] - y) * t
            result.extend((round(127 + (x - cx) * 250 / span),
                           round(127 + (-y - cy) * 250 / span)))
    return result


def main(archive):
    folder = Path(__file__).resolve().parents[1] / "app/src/main/assets/handwriting"
    # Stage the complete result in memory so a broken download cannot truncate the index.
    result = bytearray()
    with tarfile.open(archive, "r|gz") as data:
        for entry in data:
            path = Path(entry.name)
            if path.suffix != ".json" or len(path.stem) != 1:
                continue
            strokes = json.load(data.extractfile(entry))["medians"]
            if strokes and all(strokes):
                result.extend(struct.pack(">IB", ord(path.stem), len(strokes)))
                result.extend(encode_glyph(strokes))
    if not result:
        raise ValueError("Archive contains no stroke templates")
    (folder / "strokes.bin").write_bytes(result)


if __name__ == "__main__":
    main(sys.argv[1])
