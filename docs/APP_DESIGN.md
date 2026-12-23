# App design decisions

Decisions about how the app's screens behave, each with its reason, so the
next change does not undo one by accident. Both platforms follow them; where
only one does yet, `PLATFORM_PARITY.md` says so. Newest first.

## Learning tab

- **The wheels stand on a tile with an edge**, as a button does, and turn at
  once. For a few hours they slept until tapped (a finger scrolling the page
  turned them): dimmed they looked switched off, and on a tile the learner
  expects them to turn, so the sleep was taken off again the same day.
- **Translations follow the screen's language** until the right wheel is
  turned: an English screen translates into English, not into Polish.
- **The language wheels hold every language of the app**, not only the ones
  ticked on the keyboard: what is learned does not depend on what is typed.
- **The alphabet wheels start on ABC → IPA**; ⇄ between them changes their
  places, as between the language wheels.
- **The right wheel is one choice for every language learned.** Turning the
  left wheel never moves it, and the language learned cannot be chosen on it
  (passing over it there used to swap the sides). Only the left wheel swaps:
  set to the language of the right wheel, the two change places.
- **Review is greyed while there is nothing to review**: no card of the
  chosen language, topic or pair yet, or a typing lesson with no word typed.
  Study is what gives Review something to do.
- **No language stands in for another.** A ready set gives a word only when
  it has one in the language of the right wheel; a card's stored dictionary
  answer in another language is replaced by the answer in the language chosen
  now. An answer the learner wrote is never replaced.
- **IPA is learned by ear.** A sign with a recording is answered by its sound
  alone, said once, played when the card turns and on a tap in the sheet; no
  Latin letters "translate" it and no word stands or is played for it. A sign
  with no recording (stress, length, nasal vowels) is in the sheet, silent,
  and in no pass of cards.
- **Every pair of scripts with IPA or Thai has cards.** From IPA: the letter
  on the front, its sound as the answer. From Thai: the Thai sign with that
  sound.
- **A card's answer is heard as it is shown**: the sound of an IPA or Thai
  sign, the translation of a word in the voice of its language.
- **"Don't know" is neutral**, drawn like "So-so": red read as a reprimand.
- **The mode button for alphabets** shows one sign per script, without "ABC"
  in front; the one for typing is the keyboard sign alone, no letter of any
  one language.

- **A looked-up translation belongs to the pair of wheels it was looked up
  for.** The cache is keyed by language, word and the language of the answer:
  keyed by the first two alone, a word kept the answer of the right wheel's
  former language after the left wheel had gone elsewhere and come back. A
  stored answer that is the dictionary's word in a third language never stands
  in for the right wheel's language. With no word in that language the card has
  no answer and stays out of a pass.

## Typing course (Thai)

- **The course is a mode of the learning tab**, beside words and alphabets:
  its lessons are tiles, Study opens the lesson chosen, Review goes through
  the words already typed in that lesson and records nothing.
- **Over the word stand its syllables**, each with its reading and its voice;
  the word itself stays clean, under it only its meaning.
- **Every sign typed is heard**, the wrong one too; the finished word is read
  whole. A switch beside the reading chips turns this off.
- **A vowel sign is heard as its sound** (a recording), a consonant by its
  name in the system's voice; a bar under the chips shows how far the lesson is;
  the whole word's reading stands quietly under the word.
- **Yellow is "press this"**: the next key on the picture of the keyboard
  (⌫ after a wrong sign), as on the course's web page.
- **A wrong sign has a yellow frame, a finished word a green one with a tick.**
- **Whatever was typed right stays** until → or Return, a word and a drill
  of signs alike.
- **The reading chips are `àâá` and `IPA`**, the same names as in the writing tab.

## Writing tab

- **A language tapped in the box is a guest on the keyboard**: it is there
  while the box writes in it and leaves when the box goes on. Before, every
  language tapped stayed ticked in the settings.
- **The speaker stands before the text, ✕ alone at the far end**: side by
  side, ✕ was hit in place of the speaker.
- **An emptied box offers its text back where ✕ stood.** The row of arrows
  under the box is hidden by the keyboard.
- **Hearing the text never changes what the box shows**: a pronunciation
  (IPA, tone marks) stays on screen while its original is read.
- **Inflected words find their dictionary entry by their ending** in the
  languages whose tables hold dictionary forms only.
- **The script row holds only the scripts the language is written in**, and
  IPA (before: every script, so that none looked locked).
- **With Thai in the box the script row is short**: Thai and its two
  readings. No other script writes Thai.
- **Thai text is cut into dictionary words** before it is translated: Thai is
  written without spaces.

## Settings tab

- **The app's language is the first row**, its list in the order of the
  language chips of the writing tab (by code).
- **No "Letters" section**: the held letters of the language typed are not
  listed in the settings; under a screen in another language they read as
  that language's letters.
- **The alphabet row names the language typed** ("Polish: Latin /
  Glagolitic / ·−"): it is about the keyboard's language, not the screen's,
  and lists every alphabet the keyboard writes that language in, runes and
  Morse included.

## Sounds and their licences

- **The app names the sources of what it carries, on screen**: a row in the
  settings, "© Wikimedia Commons · Wiktionary · CC BY-SA", opens the authors,
  licences and pages of the IPA recordings and says how the files were
  changed; the same row names Wiktionary for meanings and readings. With
  that row the recordings (CC BY-SA) are in the app; for a few hours of
  2026-12-05 the app shipped the public-domain one alone.
- The recordings and their table live in `dictionary/ipa_sounds/` and
  `dictionary/ipa_sounds_credits.tsv`; `tools/build_ipa_sounds.py --all`
  copies them into the assets.
- **The sources row links the text of both licences (CC BY-SA 3.0 and 4.0) and
  both Wiktionary editions**, above the list of authors: each version of the
  licence asks for a link to itself.
- **The privacy policy opens on the project's own domain, in the language of the
  screen** (`?lang=`). The site's Serbian codes are the other way round (`sr` is
  Cyrillic there), so the link swaps them.
- **No section about writing Polish in Glagolitic in the settings.** Alphabets
  are described on the website, not in the app. The row that picks the script
  stays.

## Languages and matching

- **Danish and Swedish are app languages for writing and learning** wherever
  Norwegian is: translation targets, the wheels, alphabets, held letters,
  system voices. The screen language list does not have them.
- **A language chip keeps the alphabet in use when the next language has it
  too** (Glagolitic to Glagolitic, Morse to Morse, the same rune row), as the
  keyboard's own language switch and the website do. A language without it
  opens in the alphabet it remembers. A language chosen by an alphabet chip
  takes that alphabet, and the IPA view is never carried.
- **The three apostrophes (`'`, `’`, `ʼ`) are one sign when a word is looked
  up or a card is found**, and what was typed is shown as typed. In Ukrainian
  and Belarusian a word with an apostrophe is one word. Elsewhere it is one
  word only when the dictionary knows it whole.
- **The how-to above the learning wheels shows only while there is no word card
  in any language**, so it does not come and go as the wheels turn.
