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
the shape of learn_sets.tsv. Fails when two words of one language would be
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
    print("%d sets, %d words" % (sum(1 for l in out if "\t#\t" in l), len(used)))


if __name__ == "__main__":
    main()
