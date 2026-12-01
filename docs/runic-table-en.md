# Runic rows for English - canon

**Status:** working canon, recorded 2026-11-29 from the tables the keyboard ships
(Android `Runes.kt`, iOS `Runes.swift`). Every position is a decision of the project,
taken 2026-11-18 to 2026-11-29. The sources below describe the runes; none of them
prescribes this mapping, because there is none to prescribe:

> These rows are a **transliteration of modern English**, letter by letter, not a
> historical spelling. Nobody wrote English like this.

This file is the reference for both platforms. `tools/test_runes.py` checks the code
against it (and Kotlin against Swift); a difference is a bug, not a variant. To change
a position, change it here first, then in both `Runes` files.

Rows for this language on the keyboard: `elder` (ᚨᛒᚲ), `futhorc` (ᚣᛠᛡ). In the app's learning tab every
language written in Latin letters sees all four rows.

The Interslavic runic table (`docs/runic-table.md`) is a separate, older document and
is not part of the keyboard.

## Row `elder` - label ᚨᛒᚲ

Elder futhark, c. 150-800, 24 runes.

| letter | runes | code points | Unicode names |
|---|---|---|---|
| a | ᚨ | U+16A8 | ANSUZ A |
| b | ᛒ | U+16D2 | BERKANAN BEORC BJARKAN B |
| c | ᚲ | U+16B2 | KAUNA |
| d | ᛞ | U+16DE | DAGAZ DAEG D |
| e | ᛖ | U+16D6 | EHWAZ EH E |
| f | ᚠ | U+16A0 | FEHU FEOH FE F |
| g | ᚷ | U+16B7 | GEBO GYFU G |
| h | ᚺ | U+16BA | HAGLAZ H |
| i | ᛁ | U+16C1 | ISAZ IS ISS I |
| j | ᛃ | U+16C3 | JERAN J |
| k | ᚲ | U+16B2 | KAUNA |
| l | ᛚ | U+16DA | LAUKAZ LAGU LOGR L |
| m | ᛗ | U+16D7 | MANNAZ MAN M |
| n | ᚾ | U+16BE | NAUDIZ NYD NAUD N |
| o | ᛟ | U+16DF | OTHALAN ETHEL O |
| p | ᛈ | U+16C8 | PERTHO PEORTH P |
| q | ᚲ | U+16B2 | KAUNA |
| r | ᚱ | U+16B1 | RAIDO RAD REID R |
| s | ᛊ | U+16CA | SOWILO S |
| t | ᛏ | U+16CF | TIWAZ TIR TYR T |
| u | ᚢ | U+16A2 | URUZ UR U |
| v | ᚹ | U+16B9 | WUNJO WYNN W |
| w | ᚹ | U+16B9 | WUNJO WYNN W |
| x | ᚲᛊ | U+16B2 U+16CA | KAUNA + SOWILO S |
| y | ᚢ | U+16A2 | URUZ UR U |
| z | ᛉ | U+16C9 | ALGIZ EOLHX |
| æ | ᚨᛖ | U+16A8 U+16D6 | ANSUZ A + EHWAZ EH E |
| ø | ᛟᛖ | U+16DF U+16D6 | OTHALAN ETHEL O + EHWAZ EH E |
| å | ᚨᚨ | U+16A8 U+16A8 | ANSUZ A + ANSUZ A |
| ä | ᚨᛖ | U+16A8 U+16D6 | ANSUZ A + EHWAZ EH E |
| ö | ᛟᛖ | U+16DF U+16D6 | OTHALAN ETHEL O + EHWAZ EH E |

## Row `futhorc` - label ᚣᛠᛡ

Anglo-Saxon futhorc, c. 400-1100.

| letter | runes | code points | Unicode names |
|---|---|---|---|
| a | ᚪ | U+16AA | AC A |
| b | ᛒ | U+16D2 | BERKANAN BEORC BJARKAN B |
| c | ᚳ | U+16B3 | CEN |
| d | ᛞ | U+16DE | DAGAZ DAEG D |
| e | ᛖ | U+16D6 | EHWAZ EH E |
| f | ᚠ | U+16A0 | FEHU FEOH FE F |
| g | ᚷ | U+16B7 | GEBO GYFU G |
| h | ᚻ | U+16BB | HAEGL H |
| i | ᛁ | U+16C1 | ISAZ IS ISS I |
| j | ᛃ | U+16C3 | JERAN J |
| k | ᛣ | U+16E3 | CALC |
| l | ᛚ | U+16DA | LAUKAZ LAGU LOGR L |
| m | ᛗ | U+16D7 | MANNAZ MAN M |
| n | ᚾ | U+16BE | NAUDIZ NYD NAUD N |
| o | ᚩ | U+16A9 | OS O |
| p | ᛈ | U+16C8 | PERTHO PEORTH P |
| q | ᛢ | U+16E2 | CWEORTH |
| r | ᚱ | U+16B1 | RAIDO RAD REID R |
| s | ᛊ | U+16CA | SOWILO S |
| t | ᛏ | U+16CF | TIWAZ TIR TYR T |
| u | ᚢ | U+16A2 | URUZ UR U |
| v | ᚹ | U+16B9 | WUNJO WYNN W |
| w | ᚥ | U+16A5 | W |
| x | ᛪ | U+16EA | X |
| y | ᚣ | U+16A3 | YR |
| z | ᛎ | U+16CE | Z |
| æ | ᚫ | U+16AB | AESC |
| ø | ᚯ | U+16AF | OE |
| å | ᚪᚪ | U+16AA U+16AA | AC A + AC A |
| ä | ᚫ | U+16AB | AESC |
| ö | ᚯ | U+16AF | OE |

## Holds `futhorc`

Futhorc runes that stand for no single modern letter (owner 2026-12-01). They sit
under the hold of the key of their main letter, are typed as themselves, never take
part in a glide or the word list, and read back as themselves (no Latin letter).
Two under one key are listed in the order the hold popup shows them.

| key | rune | code point | Unicode name |
|---|---|---|---|
| t | ᚦ | U+16A6 | THURISAZ THURS THORN |
| n | ᛝ | U+16DD | ING |
| e | ᛠ | U+16E0 | EAR |
| e | ᛇ | U+16C7 | IWAZ EOH |
| i | ᛡ | U+16E1 | IOR |
| o | ᛟ | U+16DF | OTHALAN ETHEL O |
| s | ᛥ | U+16E5 | STAN |
| s | ᛋ | U+16CB | SIGEL LONG-BRANCH-SOL S |
| g | ᚸ | U+16B8 | GAR |
| x | ᛉ | U+16C9 | ALGIZ EOLHX |

- ⚠ ᛟ is `o` in the elder row and ᛉ is `z` there; here they are ethel (`oe`) and
  eolhx (`x`). Held runes are the one place where a rune means something else than in
  another row, because they are the futhorc's own values.
- With these the row's label ᚣᛠᛡ can be typed in full: ᚣ `y`, ᛠ hold `e`, ᛡ hold `i`.

## Notes

- Futhorc (owner 2026-11-29): one rune per letter, 29 runes, no shared rune except
  `ä` = `æ` and `ö` = `ø`; `å` is two runes (ᚪᚪ).
- Six letters stand on runes from outside the futhorc, chosen so that no rune means
  here something it does not mean in the other rows: `s` ᛊ (elder sowilo), `v` ᚹ,
  `w` ᚥ, `x` ᛪ, `z` ᛎ, `ø` ᚯ (medieval). Late Northumbrian runes are used for
  `k` ᛣ calc and `q` ᛢ cweorth. `j` is ᛃ jeran, as in the elder row.
- Not used: the Franks Casket runes U+16F1-U+16F8 (Unicode 7.0). Every rune here is
  in U+16A0-U+16EA (Unicode 3.0).
- The label ᚣᛠᛡ (yr, ear, ior) uses runes only English had; "the first three runes
  of the row" would give ᚠᚢᚦ, the younger futhark's label.

## Sources

- Unicode Standard, Runic block U+16A0-U+16FF: https://www.unicode.org/charts/PDF/U16A0.pdf
  (shapes and names; a name describes a shape, not a sound value).
- Wikipedia: https://en.wikipedia.org/wiki/Elder_Futhark ,
  https://en.wikipedia.org/wiki/Younger_Futhark ,
  https://en.wikipedia.org/wiki/Medieval_runes ,
  https://en.wikipedia.org/wiki/Anglo-Saxon_runes
