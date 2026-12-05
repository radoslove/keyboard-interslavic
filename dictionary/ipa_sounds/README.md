# Recordings of single IPA sounds

`ipa_sound_<code points>.m4a`, one per IPA sign, made by `tools/build_ipa_sounds.py`
from recordings on Wikimedia Commons: re-encoded to mono AAC and cut to the
first saying of the sound, with a short fade-out.

**These files are not under the repository's MIT licence.** Each keeps the
licence of its original - CC BY-SA 3.0 or 4.0, one in the public domain -
and the changed file is offered under that same licence. Authors, licences
and the pages of the originals: `dictionary/ipa_sounds_credits.tsv`.

The app ships them together with a screen that names their authors,
licences, the pages of the originals and the changes made (settings,
"© Wikimedia Commons · Wiktionary · CC BY-SA"), read from the copy of the
credits table in the app's assets. `python3 tools/build_ipa_sounds.py <folder> --all`
copies every recording and the table into `android-app/app/src/main/assets/`;
without `--all` only the public-domain ones go there.
