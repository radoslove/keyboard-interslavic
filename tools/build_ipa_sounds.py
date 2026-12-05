#!/usr/bin/env python3
"""IPA sign recordings -> dictionary/ipa_sounds/ipa_sound_<code points>.m4a

    python3 tools/build_ipa_sounds.py <folder with the .ogg/.oga files> [--all]

Every file is kept in dictionary/ipa_sounds/ (see its README: they are not
MIT). Into the app's assets go only the recordings that may ship without an
attribution screen - the public-domain ones of dictionary/ipa_sounds_credits.tsv;
`--all` copies every file: the app names their sources on screen since
2026-12-05 (settings, "© Wikimedia Commons · Wiktionary · CC BY-SA"), from
the copy of the credits table this script puts beside the recordings.

The files are the recordings of the IPA chart on Wikimedia Commons, named by
the sign's code points (025b.ogg); authors and licences are listed in
dictionary/ipa_sounds_credits.tsv. A recording that says the sound more than
once ("ga, aga") is cut to its first saying, so every sign is heard the same
way (owner 261205). Needs ffmpeg.
"""
import os, re, shutil, subprocess, sys

src = sys.argv[1]
ROOT = os.path.join(os.path.dirname(__file__), "..")
out = os.path.join(ROOT, "dictionary", "ipa_sounds")
ASSETS = os.path.join(ROOT, "android-app", "app", "src", "main", "assets")
free = set()
for line in open(os.path.join(ROOT, "dictionary", "ipa_sounds_credits.tsv"), encoding="utf-8"):
    f = line.rstrip("\n").split("\t")
    if not line.startswith("#") and len(f) >= 4 and (f[3] == "Public domain" or "--all" in sys.argv):
        free.add(f[1])
for f in sorted(os.listdir(src)):
    if not f.endswith((".ogg", ".oga")) or os.path.getsize(os.path.join(src, f)) == 0:
        continue
    p = os.path.join(src, f)
    log = subprocess.run(["ffmpeg", "-hide_banner", "-i", p, "-af", "silencedetect=noise=-32dB:d=0.12", "-f", "null", "-"],
                         capture_output=True, text=True).stderr
    h, m, s = re.search(r"Duration: (\d+):(\d+):([\d.]+)", log).groups()
    dur = int(h) * 3600 + int(m) * 60 + float(s)
    starts = [float(x) for x in re.findall(r"silence_start: ([\d.]+)", log)]
    ends = [float(x) for x in re.findall(r"silence_end: ([\d.]+)", log)]
    begin = ends[0] if starts and starts[0] < 0.05 and ends else 0.0
    cut = dur
    if dur > 1.2:
        later = [x for x in starts if x > begin + 0.35]
        if later:
            cut = min(later[0] + 0.06, dur)
    # Well before the first sound: the closure and the burst of a stop are
    # quieter than the threshold (`c` came out as "ja", owner 261205).
    a = max(begin - 0.15, 0)
    dst = os.path.join(out, "ipa_sound_" + os.path.splitext(f)[0] + ".m4a")
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", p, "-ss", f"{a:.3f}", "-to", f"{cut:.3f}",
                    "-af", f"afade=t=out:st={max(cut - a - 0.05, 0):.3f}:d=0.05",
                    "-ac", "1", "-ar", "44100", "-c:a", "aac", "-b:a", "64k", dst], check=True)
    if os.path.splitext(f)[0] in free:
        shutil.copy(dst, ASSETS)
    print(f"{f}\t{dur:.2f}\t{a:.2f}-{cut:.2f}")
# Not `ipa_*.tsv`: those are the pronunciation tables the data gate reads.
shutil.copy(os.path.join(ROOT, "dictionary", "ipa_sounds_credits.tsv"), os.path.join(ASSETS, "sounds_ipa_credits.tsv"))
