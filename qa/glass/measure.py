#!/usr/bin/env python3
"""Re-run the comparison on two lossless emulator captures, not on the PDF. Pillow only."""
from pathlib import Path
from PIL import Image, ImageStat
import json
import sys

EVIDENCE = Path(__file__).resolve().parent / 'evidence'
REGIONS = {
    'page': (175, 890, 366, 920),
    'address': (175, 948, 366, 952),
    'left': (58, 945, 83, 949),
    'right': (455, 948, 482, 952),
}


def sample(name):
    with Image.open(name) as source:
        assert source.size == (540, 1080)
        image = source.convert('RGB')
    row = {}
    for label, bounds in REGIONS.items():
        stats = ImageStat.Stat(image.crop(bounds))
        row[label] = {key: [round(x, 2) for x in getattr(stats, key)] for key in ['mean', 'stddev']}
    return row


if __name__ == '__main__':
    a, b = sys.argv[1:] or [EVIDENCE/'cool.png', EVIDENCE/'warm.png']
    cool, warm = sample(a), sample(b)
    for m in (cool, warm):
        assert max(m['page']['stddev']) > 60, 'Control stripes missing'
        assert max(m['address']['stddev']) < 6, 'Stripes should be smoothed within the capsule'
    for label in REGIONS:
        assert warm[label]['mean'][0] - cool[label]['mean'][0] > 25, 'Expected a visible change in the red channel: '+label
        assert cool[label]['mean'][2] > warm[label]['mean'][2], label
    print(json.dumps({'cool': cool, 'warm': warm}, indent=2))
