"""A short text view of a uiautomator dump, for emulator walk-throughs (CLAUDE.md §8).

A raw dump of one screen is about 30 KB of XML, and screenshots are black under FLAG_SECURE, so a
walk-through that reads dumps whole fills the context fast. This prints one line per node that has text or
a content description (bounds, `[C]` when clickable, the text), or the centre of a node to tap.

    python3 -I tools/agent/ui_text.py list <dump.xml>
    python3 -I tools/agent/ui_text.py find <dump.xml> <text> [n]   # centre "x y" of the nth match

`tools/agent/ui.sh` wraps both with adb. The dump is our own app's screen; it is parsed with the standard
library and nothing in it is executed. Python 3.9 compatible.
"""
import re
import sys
import xml.etree.ElementTree as ElementTree
from typing import List, Tuple

MAX_TEXT_CHARS = 110


def _labelled_nodes(path: str) -> List[Tuple[str, bool, str]]:
    nodes = []
    for node in ElementTree.parse(path).getroot().iter("node"):
        label = node.get("text") or node.get("content-desc") or ""
        if label:
            text = label.replace("\n", " | ")[:MAX_TEXT_CHARS]
            nodes.append((node.get("bounds", ""), node.get("clickable") == "true", text))
    return nodes


def _centre(bounds: str) -> Tuple[int, int]:
    x1, y1, x2, y2 = (int(n) for n in re.findall(r"-?\d+", bounds)[:4])
    return (x1 + x2) // 2, (y1 + y2) // 2


def main(argv: List[str]) -> int:
    if len(argv) >= 2 and argv[0] == "list":
        for bounds, clickable, text in _labelled_nodes(argv[1]):
            print("{} {} {}".format(bounds, "[C]" if clickable else "   ", text))
        return 0
    if len(argv) in (3, 4) and argv[0] == "find":
        wanted, nth = argv[2], int(argv[3]) if len(argv) == 4 else 1
        hits = []
        for node in ElementTree.parse(argv[1]).getroot().iter("node"):
            if wanted in (node.get("text") or "") + " " + (node.get("content-desc") or ""):
                hits.append(node.get("bounds", ""))
        if len(hits) < nth:
            print("no match {} for: {}".format(nth, wanted))
            return 1
        print("{} {}".format(*_centre(hits[nth - 1])))
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
