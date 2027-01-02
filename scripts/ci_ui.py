#!/usr/bin/env python3
"""Emulator UI helper: read the view tree with uiautomator and tap visible text.

    python3 scripts/ci_ui.py list            # "x,y<TAB>text" for every visible text
    python3 scripts/ci_ui.py tap "Models"    # tap the first node with exactly that text

Exit code is non-zero when the text is not on screen, so CI can chain it with
`|| true` and keep the screenshots anyway.
"""
import re
import subprocess
import sys
import time

XML_PATH = "/tmp/ci-ui.xml"
NODE = re.compile(r'text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')


def dump() -> str:
    # uiautomator can answer with the previous screen right after a transition,
    # so dump twice and keep the second tree.
    for _ in range(2):
        subprocess.run(
            ["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"],
            capture_output=True, text=True, check=False,
        )
    subprocess.run(
        ["adb", "pull", "/sdcard/ui.xml", XML_PATH],
        capture_output=True, text=True, check=False,
    )
    try:
        with open(XML_PATH, encoding="utf-8", errors="ignore") as handle:
            return handle.read()
    except OSError:
        return ""


def nodes(xml: str):
    for match in NODE.finditer(xml):
        text = match.group(1).strip()
        x1, y1, x2, y2 = (int(match.group(i)) for i in range(2, 6))
        yield text, (x1 + x2) // 2, (y1 + y2) // 2


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    command = sys.argv[1]

    if command == "list":
        for text, x, y in nodes(dump()):
            if text:
                print(f"{x},{y}\t{text}")
        return 0

    if command == "tap":
        if len(sys.argv) < 3:
            print("missing text")
            return 2
        wanted = sys.argv[2]
        for attempt in range(3):
            for text, x, y in nodes(dump()):
                if text == wanted:
                    subprocess.run(
                        ["adb", "shell", "input", "tap", str(x), str(y)],
                        capture_output=True, text=True, check=False,
                    )
                    print(f"tapped '{wanted}' at {x},{y}")
                    return 0
            if attempt < 2:
                time.sleep(1.0)
        print(f"not on screen: {wanted}")
        return 1

    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main())
