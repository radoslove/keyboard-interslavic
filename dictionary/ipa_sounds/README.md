# Recordings of single IPA sounds

`ipa_sound_<code points>.m4a`, one per IPA sign, made by `tools/build_ipa_sounds.py`
from recordings on Wikimedia Commons: re-encoded to mono AAC and cut to the
first saying of the sound, with a short fade-out.

**These files are not under the repository's MIT licence.** Each keeps the
licence of its original - CC BY-SA 3.0 or 4.0, one in the public domain -
and the changed file is offered under that same licence. Authors, licences
and the pages of the originals: `dictionary/ipa_sounds_credits.tsv`.

Only the recordings the app may ship without an attribution screen are
copied into `android-app/app/src/main/assets/` (today: the public-domain
one). The rest wait here until the app names its sources on screen
(`python3 tools/build_ipa_sounds.py <folder> --all` copies every file).
