#!/usr/bin/env python3
"""Gate for the names of languages and nations in the English list (owner 261221).

`en_rejected.txt` took most language names out of English (`norwegian`, `czech`,
`croatian`), so "Norwegian" could be neither glided nor saved. Two files bring
them back:

* dictionary/sources_en/en_restore_names.txt     - forms of en_50k.txt kept
  despite the reject list;
* dictionary/sources_en/en_added_owner_261221.txt - forms en_50k.txt lacks,
  added by hand (`slovenian`, `interslavic`, `futhorc`).

Checks on the shipped list (android-app assets, the artifact, not the source):

* every restored form and every added form is in main_en.combined;
* forms the reject list still rejects (`eeyore`, `tthe`) stay out;
* no added form outranks `norwegian` (f 114).

Negative control, run every time: the English list is rebuilt from a temporary
copy of the sources with one word taken out of each file; that word must then
be missing, and a word put back on the reject list must vanish again.

    python tools/test_en_names.py
"""
import importlib.util
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "dictionary" / "sources_en"
ASSET = ROOT / "android-app" / "app" / "src" / "main" / "assets" / "main_en.combined"
STILL_REJECTED = ["eeyore", "tthe", "chffffff"]


def words_of(name):
    out = []
    for line in (SRC / name).read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#"):
            out.append(line.split()[0].lower())
    return out


def freqs(path):
    f = {}
    for m in re.finditer(r"^ word=([^,]+),f=(\d+)", Path(path).read_text(encoding="utf-8"), re.M):
        f[m.group(1)] = int(m.group(2))
    return f


def check(f, restore, added):
    bad = []
    bad += [f"restored form missing: {w}" for w in restore if w not in f]
    bad += [f"added form missing: {w}" for w in added if w not in f]
    bad += [f"rejected form present: {w}" for w in STILL_REJECTED if w in f]
    top = f.get("norwegian", 0)
    bad += [f"added form above norwegian: {w} {f[w]} > {top}"
            for w in added if w in f and f[w] > top and w not in restore]
    return bad


def rebuild(tmp, drop_restore, drop_added, reject_again):
    """Build main_en.combined from a temporary copy of the sources."""
    d = Path(tmp) / "dictionary"
    shutil.copytree(SRC, d / "sources_en")
    for name, drop in (("en_restore_names.txt", drop_restore), ("en_added_owner_261221.txt", drop_added)):
        p = d / "sources_en" / name
        lines = [l for l in p.read_text(encoding="utf-8").splitlines() if l.split()[:1] != [drop]]
        p.write_text("\n".join(lines) + "\n", encoding="utf-8")
    spec = importlib.util.spec_from_file_location("bfw", ROOT / "tools" / "build_freq_wordlist.py")
    bfw = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(bfw)
    bfw.DICT = str(d)
    # put a restored name back on the reject list by deleting it from restore too
    p = d / "sources_en" / "en_restore_names.txt"
    lines = [l for l in p.read_text(encoding="utf-8").splitlines() if l.strip() != reject_again]
    p.write_text("\n".join(lines) + "\n", encoding="utf-8")
    import contextlib, io
    with contextlib.redirect_stdout(io.StringIO()):
        bfw.main("en")
    return freqs(d / "main_en.combined")


def main():
    restore, added = words_of("en_restore_names.txt"), words_of("en_added_owner_261221.txt")
    bad = check(freqs(ASSET), restore, added)
    for b in bad:
        print("FAIL", b)
    print(f"{len(restore)} restored + {len(added)} added names checked in {ASSET.name}")

    # Negative control: drop `norwegian` from restore, `futhorc` from added,
    # and `czech` from restore too; all three must be gone from the rebuilt list.
    with tempfile.TemporaryDirectory() as tmp:
        f = rebuild(tmp, "norwegian", "futhorc", "czech")
    neg = check(f, restore, added)
    want = {"restored form missing: norwegian", "added form missing: futhorc",
            "restored form missing: czech"}
    if not want <= set(neg):
        print("FAIL negative control: the gate did not see", sorted(want - set(neg)))
        bad.append("negative control")
    else:
        print("ok   negative control: removed norwegian / futhorc / czech are reported")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
