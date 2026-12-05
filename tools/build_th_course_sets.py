"""Word sets for the Thai writing course, one per stage of the course.

The course (the site's kurs_th.json) gives signs in portions and, with each
portion, the commonest words that can be written with the signs known so far.
This script turns every stage into a ready set of the learning tab: the words
of that stage as cards, in the course's order.

  stages, order, readings   kurs_th.json (path given as the argument)
  meanings                  dictionary/th_course_words.tsv
  words of "Greetings"      learn_sets.tsv (same English, Polish and reading,
                            so a greeting stays one card)

Writes android-app/app/src/main/assets/learn_sets_th.tsv, a second table in
the shape of learn_sets.tsv, and course_th.tsv (stage, its signs, its words)
for the typing course. Fails when two words of one language would be
the same card, or a word uses a sign its stage has not given yet.

Usage:  python tools/build_th_course_sets.py <path to kurs_th.json>
"""
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "android-app", "app", "src", "main", "assets")
COMBINING = set("ัิีึืุู็่้๊๋์ํฺ")


def main():
    course = json.load(open(sys.argv[1], encoding="utf-8"))
    meanings = {}
    for line in open(os.path.join(ROOT, "dictionary", "th_course_words.tsv"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            th, en, pl = line.rstrip("\n").split("\t")
            meanings[th] = (en, pl)
    greet = {}
    rows = [l.rstrip("\n").split("\t") for l in open(os.path.join(ASSETS, "learn_sets.tsv"), encoding="utf-8")]
    head = rows[0]
    for r in rows[1:]:
        c = dict(zip(head, r))
        if c.get("th"):
            greet[c["th"]] = (c["en"], c["pl"], c.get("th_rtgs", ""))

    out = ["set\tid\ten\tpl\tth\tth_rtgs"]
    known, seen, used = set(), {"en": {}, "pl": {}}, set()
    errors = []
    for n, stage in enumerate(course["etapy"], 1):
        known |= set(stage["znaki"])
        signs = " ".join("อ" + z if z in COMBINING else z for z in stage["znaki"])
        name = "thk%02d" % n
        lines = []
        for w in stage["slowa"]:
            th = w["th"]
            if th not in meanings or th in used:
                continue
            used.add(th)
            missing = set(th) - known
            if missing:
                errors.append("stage %d: %s uses %s" % (n, th, " ".join(sorted(missing))))
            en, pl = meanings[th]
            rtgs = w.get("rtgs", "")
            if th in greet:
                en, pl, rtgs = greet[th]
            for lang, word in (("en", en), ("pl", pl)):
                if seen[lang].setdefault(word, th) != th:
                    errors.append("%s '%s' is both %s and %s" % (lang, word, seen[lang][word], th))
            lines.append("%s\t%s\t%s\t%s\t%s\t%s" % (name, "k%02d_%d" % (n, len(lines) + 1), en, pl, th, rtgs))
        if lines:
            out.append("%s\t#\tThai %d: %s\tTajski %d: %s" % (name, n, signs, n, signs))
            out += lines
    left = set(meanings) - used
    if left:
        errors.append("meanings for words the course does not have: " + " ".join(sorted(left)))
    if errors:
        sys.exit("\n".join(errors))
    with open(os.path.join(ASSETS, "learn_sets_th.tsv"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out) + "\n")
    # The typing course of the app: every stage with its signs and ALL its
    # words in the course's order (also the ones with no card), so the app
    # and the site give the same signs and the same words to type.
    # The keys: the keyboard's own table is the source, the course's copy
    # must be the same, and the app draws its picture from what is written here.
    import re
    src = open(os.path.join(ROOT, "ios", "Keyboard", "Layout.swift"), encoding="utf-8").read()
    layers = {}
    for name, key in (("thaiBase", "base"), ("thaiUpper", "upper")):
        m = re.search(r"static let %s = \[(.*?)\]\n" % name, src)
        layers[key] = [bytes(x, "utf-8").decode("unicode_escape").encode("latin-1").decode("utf-8") if "\\" in x else x
                       for x in re.findall(r'"((?:[^"\\]|\\.)*)"', m.group(1))]
        if layers[key] != course["uklad"][key]:
            sys.exit("the course's %s layer is not the keyboard's:\n%s\n%s" % (key, course["uklad"][key], layers[key]))
    with open(os.path.join(ASSETS, "course_th.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for key in ("base", "upper"):
            f.write("#%s\t%s\n" % (key, "\t".join(layers[key])))
        for n, stage in enumerate(course["etapy"], 1):
            f.write("%d\t%s\t%s\n" % (n, " ".join(stage["znaki"]), " ".join(w["th"] for w in stage["slowa"])))
        # Every word cut into syllables as written, each with its part of
        # the reading (IPA, Latin letters): the tiles over the word. A word
        # not in the table is one syllable; the cut must spell the word and
        # count the syllables the reading has.
        cuts = {}
        for line in open(os.path.join(ROOT, "dictionary", "th_course_syllables.tsv"), encoding="utf-8"):
            if line.strip() and not line.startswith("#"):
                th, pieces = line.rstrip("\n").split("\t")
                cuts[th] = pieces.split(" ")
        bad = []
        for stage in course["etapy"]:
            for w in stage["slowa"]:
                th, ipa, lat = w["th"], w["ipa"].split("."), w["lat"].split("-")
                pieces = cuts.pop(th, [th])
                spans = [2 if x.endswith("*2") else 1 for x in pieces]
                text = [x[:-2] if x.endswith("*2") else x for x in pieces]
                if "".join(text) != th or sum(spans) != len(ipa):
                    bad.append("%s: %s against %s" % (th, " ".join(pieces), w["ipa"]))
                    continue
                if len(lat) != len(ipa):
                    lat = [""] * len(ipa)
                i, ipas, lats = 0, [], []
                for n in spans:
                    ipas.append(".".join(ipa[i:i + n])); lats.append("-".join(lat[i:i + n])); i += n
                f.write("~%s\t%s\t%s\t%s\n" % (th, " ".join(text), " ".join(ipas), " ".join(lats)))
        if cuts:
            bad.append("cuts for words the course does not have: " + " ".join(sorted(cuts)))
        if bad:
            sys.exit("\n".join(bad))
    print("%d sets, %d words" % (sum(1 for l in out if "\t#\t" in l), len(used)))


if __name__ == "__main__":
    main()
