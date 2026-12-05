# Platform parity: iOS and Android

One keyboard, written twice — Kotlin (`android-app/`) and Swift (`ios/`). The layout, the
wordlists, the glide decoder and the suggestion strip are meant to behave the same on both, so
this file lists only what currently **differs**: a contributor can then tell a missing feature
from a deliberate choice. Anything not named here works the same way on both platforms.

## Only on Android so far

| Feature | Where |
|---|---|
| Interscandinavian as a language | flavor `isc` |
| Linear frequency weighting for the Polish and Czech wordlists | `Dictionary.LINEAR_FREQ` |
| Both glide anchors read the slowest sample near their end | `KeyboardView.anchorPoint` — ported to iOS and switched off again there: iOS sends no `touchesMoved` while the finger rests, so the end of the glide is never sampled (`SwipeDecoder.slowAnchors = false`) |
| Mark counter, "my words" list and theme choice shown in the APP | iOS keeps all three inside the keyboard; the app can only show them with Full Access |
| App screen in four languages | `Ui.kt` |

## Only on iOS so far

| Feature | Where |
|---|---|
| Keyboard settings drawn inside the keyboard (theme, script, layout, own words) | `holdLayer`, `settingsPanel` |
| Write tab: the language row always shows every language (from Interslavic, which has no gloss, it showed only the keyboard's own); a long press takes a language off the keyboard (2026-11-22) | `TryView.languages`, `drop` — Android `addLanguageRow` still builds from `glossReach(cur)` |
| Thai as a typing language, a trial: Kedmanee in four rows of twelve, the second layer under shift, no capitals, no space between words, backspace by sign, glide wordlist (2026-12-03) | `Layout.thaiRows`, `thaiShift`, `Layout.strokes`, `th_swipe.bin`, `tools/build_th_wordlist.py` |
| Glide wordlist as a binary file mapped from disk, indexed by first key × last key, so a glide reads only the buckets of its two ends. Android keeps an array indexed by the first letter and is to move to the same structure | `SwipeDictionary`, `SwipeDecoder`, `build_swipe_dictionary.py` — Android `Dictionary.kt` |
| A word tapped on the suggestion bar is raised to the weight of an own word and sinks back over 30 days unless tapped again, kept per language and listed in the keyboard's settings (2026-12-03) | `SwipeInput.notePick`, `pickedFreqs` |
| One key after the last language code in the keyboard's settings ticks every language at once, and when all are ticked leaves only the one in use (2026-12-05) | `KeyboardViewController`, language list in the settings panel — Android ticks languages in the system settings |
| Learn tab: the alphabet pair on the wheels is the pair studied, even before it is taken; "all alphabets" only when tapped (a Morse card came up in a Glagolitic pass, 2026-11-22) | `LearnView.follow`, `followWheels` |

## In code on both, released on iOS test builds first

| Feature | Android | iOS |
|---|---|---|
| Slovak, Slovenian, Croatian and Serbian (Latin) keyboards | `Lang`, `Layout.skOwn` / `slOwn` / `hrSrOwn`, subtypes in `method.xml` | one extension each (`KeyboardSK`, `KeyboardSL`, `KeyboardHR`, `KeyboardSR`) |
| QWERTY or QWERTZ per language, defaulting to the language's own keyboards (QWERTZ for Czech, Slovak, Slovenian, Croatian, Serbian; Norwegian keeps its own row) | `KeyRows`, settings section in the app | `Layout.qwertz`, row in the in-keyboard settings |
| A language or script picked in the app's write tab reaches the keyboard on screen at once, without hiding it | `ImeService.running.switchToLanguage` | `followApp()` on appearing and on every text change |

## Deliberate differences

- **Languages.** iOS ships one keyboard extension per language, so the system lists them
  separately; Android ships one keyboard with an input-method subtype per language, ticked in the
  system settings and cycled with 🌐. Same languages, same layouts, each platform's own way to
  switch.
- **Full Access (iOS).** The keyboard asks for it only to reach the App Group it shares with the
  app (own words, theme, script, layout, learned touch offset). It contains no network code. With
  Full Access off it keeps all of that in its own defaults and works in full; the app then shows
  nothing of it.
- **Doubled-letter penalty.** Android only (`DOUBLE_W`). It exists there to break a tie that the
  per-word usage boost creates; iOS has no usage boost, so frequency already decides.
- **Script key** (ABC / АБВ / ⰀⰁⰂ) shows for Interslavic only, on both platforms.
