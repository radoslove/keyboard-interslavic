"""More Polish -> Thai words for gloss_pl_th.tsv, through the English Wiktionary.

The Polish Wiktionary gives a Thai word for some 2 700 Polish entries. For the
rest the app's Polish table already holds an English word (`jakoś` ->
`somehow`), and the English Wiktionary lists Thai translations by hand under
its English entries. This script takes, for a Polish entry without Thai, the
first Thai translation of the first sense of that English word.

Two places hold those translations:
  * the extract of English entries (kaikki.org, en-english.jsonl.gz);
  * for the commonest words, a `<word>/translations` subpage the extract does
    not carry - read as wikitext through the MediaWiki API, 50 titles a
    request, kept in dictionary/sources_wikt/en-trans-th.json.

Writes gloss_pl_th_en.tsv (same shape as gloss_pl_th.tsv; the app reads both,
the Polish Wiktionary's own rows first). CC BY-SA 4.0, as the rest.

Usage:  python tools/build_gloss_th_en.py [--no-fetch]
"""
import gzip
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

import build_gloss as bg

SRC = os.path.join(bg.ROOT, "dictionary", "sources_wikt", "en-english.jsonl.gz")
CACHE = os.path.join(bg.ROOT, "dictionary", "sources_wikt", "en-trans-th.json")
API = "https://en.wiktionary.org/w/api.php"
THAI = re.compile(r"^[฀-๿]+$")
T = re.compile(r"\{\{t[t+]*\|th\|([^|}]+)")


def from_extract(wanted):
    """English word -> its Thai translations, and English word -> its parts of
    speech (every entry counts, also the ones without Thai)."""
    out, pos = {}, {}
    with gzip.open(SRC, "rt", encoding="utf-8") as f:
        for line in f:
            head = line[:80]
            m = re.search(r'"word": "([^"]+)"', head) or re.search(r'"word": "([^"]+)"', line)
            w = m.group(1).lower() if m else ""
            if w in wanted and '"pos": "' in line:
                pm = re.search(r'"pos": "([^"]+)"', line)
                if pm and pm.group(1) not in ("name", "character", "symbol", "phrase", "prefix", "suffix"):
                    pos.setdefault(w, set()).add(pm.group(1))
            if '"th"' not in line:
                continue
            d = json.loads(line)
            w = (d.get("word") or "").lower()
            if not w or " " in w:
                continue
            for t in d.get("translations", []):
                tw = (t.get("word") or "").strip()
                if (t.get("lang_code") or t.get("code")) == "th" and THAI.match(tw) and tw not in out.setdefault(w, []):
                    out[w].append(tw)
    return out, pos


def thai_glosses():
    """Thai word -> the English words of its own entry's glosses, and whether
    the entry is marked vulgar. The check on the way back: `how` gave a Thai
    word whose own entry says "to like" (a translation listed under another
    sense of the English word) - only a Thai word that names the English word
    in its own glosses is taken."""
    path = os.path.join(bg.ROOT, "dictionary", "sources_wikt", "en-thai.jsonl")
    words, vulgar = {}, set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            w = d.get("word") or ""
            for s_ in d.get("senses", []):
                if "vulgar" in (s_.get("tags") or []):
                    vulgar.add(w)
                for g in s_.get("glosses", []):
                    words.setdefault(w, set()).update(re.findall(r"[a-z']+", g.lower()))
    return words, vulgar


def fetch(words):
    cache = {}
    if os.path.exists(CACHE):
        with open(CACHE, encoding="utf-8") as f:
            cache = json.load(f)
    todo = [w for w in words if w not in cache]
    for i in range(0, len(todo), 50):
        batch = todo[i:i + 50]
        q = urllib.parse.urlencode({"action": "query", "prop": "revisions", "rvprop": "content", "rvslots": "main",
                                    "format": "json", "formatversion": "2",
                                    "titles": "|".join(w + "/translations" for w in batch)})
        req = urllib.request.Request(API + "?" + q, headers={"User-Agent": "wordlist-build/1.0 (offline dictionary build)"})
        data = None
        for wait in (0, 30, 90, 300):
            time.sleep(wait)
            try:
                with urllib.request.urlopen(req, timeout=60) as r:
                    data = json.load(r)
                break
            except urllib.error.HTTPError as e:
                if e.code != 429:
                    raise
                print("  429, waiting", flush=True)
        if data is None:
            print("  still refused: stopping, what is cached stays", flush=True)
            break
        got = {}
        for page in data.get("query", {}).get("pages", []):
            title = page.get("title", "")
            revs = page.get("revisions")
            if revs:
                got[title.rsplit("/", 1)[0].lower()] = revs[0]["slots"]["main"]["content"]
        for w in batch:
            found = [x.strip() for x in T.findall(got.get(w, "")) if THAI.match(x.strip())]
            cache[w] = "|".join(dict.fromkeys(found))
        with open(CACHE, "w", encoding="utf-8") as f:
            json.dump(cache, f, ensure_ascii=False)
        print(f"  subpages {min(i + 50, len(todo))}/{len(todo)}", flush=True)
        time.sleep(4)
    return {w: cache[w].split("|") for w in words if cache.get(w)}


def main():
    have = set()
    with open(os.path.join(bg.OUT, "gloss_pl_th.tsv"), encoding="utf-8") as f:
        for line in f:
            have.update(line.split("\t")[0].split(" "))
    need = []                       # (keys, english word)
    with open(os.path.join(bg.OUT, "gloss_pl.tsv"), encoding="utf-8") as f:
        for line in f:
            keys, _, val = line.rstrip("\n").partition("\t")
            ks = keys.split(" ")
            if ks[0] in have:
                continue
            en = next((p[3:] for p in val.split("|") if p.startswith("en=")), "")
            if en and " " not in en:
                need.append((ks, en.lower()))
    en2th, pos = from_extract({en for _, en in need})
    print(f"extract: {len(en2th)} English words with a Thai translation")
    missing = sorted({en for _, en in need if en not in en2th})
    if "--no-fetch" not in sys.argv:
        sub = fetch(missing)
        print(f"subpages: {len(sub)} of {len(missing)} more")
        en2th.update(sub)
    glosses, vulgar = thai_glosses()
    rows, refused = [], 0
    for ks, en in need:
        ok = [t for t in en2th.get(en, []) if en in glosses.get(t, ()) and t not in vulgar]
        # An English word that is several parts of speech (`can`, `ring`,
        # `dead`, `how`) is where the wrong sense comes in: the Polish table
        # does not say which one it meant, so those are left out.
        if len(pos.get(en, ())) != 1:
            ok = []
        if ok:
            rows.append((ks, ok[0]))
        elif en in en2th:
            refused += 1
    print(f"refused on the way back: {refused}")
    with open(os.path.join(bg.OUT, "gloss_pl_th_en.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for ks, tw in sorted(rows):
            f.write(" ".join(ks) + f"\tth={tw}\n")
    print(f"gloss_pl_th_en.tsv: {len(rows)} of {len(need)} Polish entries without Thai")


if __name__ == "__main__":
    main()
