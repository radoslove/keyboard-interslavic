# Runic rows for Norwegian - canon

**Status:** working canon, recorded 2026-11-29 from the tables the keyboard ships
(Android `Runes.kt`, iOS `Runes.swift`). Every position is a decision of the project,
taken 2026-11-18 to 2026-11-29. The sources below describe the runes; none of them
prescribes this mapping, because there is none to prescribe:

> These rows are a **transliteration of modern Norwegian**, letter by letter, not a
> historical spelling. Nobody wrote Norwegian like this.

This file is the reference for both platforms. `tools/test_runes.py` checks the code
against it (and Kotlin against Swift); a difference is a bug, not a variant. To change
a position, change it here first, then in both `Runes` files.

Rows for this language on the keyboard: `elder` (ᚨᛒᚲ), `young` (ᚠᚢᚦ), `medieval` (ᛆᛒᛍ). In the app's learning tab every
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

## Row `young` - label ᚠᚢᚦ

Younger futhark (long-branch), c. 800-1100, 16 runes.

| letter | runes | code points | Unicode names |
|---|---|---|---|
| a | ᛅ | U+16C5 | LONG-BRANCH-AR AE |
| b | ᛒ | U+16D2 | BERKANAN BEORC BJARKAN B |
| c | ᚴ | U+16B4 | KAUN K |
| d | ᛏ | U+16CF | TIWAZ TIR TYR T |
| e | ᛁ | U+16C1 | ISAZ IS ISS I |
| f | ᚠ | U+16A0 | FEHU FEOH FE F |
| g | ᚴ | U+16B4 | KAUN K |
| h | ᚼ | U+16BC | LONG-BRANCH-HAGALL H |
| i | ᛁ | U+16C1 | ISAZ IS ISS I |
| j | ᛁ | U+16C1 | ISAZ IS ISS I |
| k | ᚴ | U+16B4 | KAUN K |
| l | ᛚ | U+16DA | LAUKAZ LAGU LOGR L |
| m | ᛘ | U+16D8 | LONG-BRANCH-MADR M |
| n | ᚾ | U+16BE | NAUDIZ NYD NAUD N |
| o | ᚬ | U+16AC | LONG-BRANCH-OSS O |
| p | ᛒ | U+16D2 | BERKANAN BEORC BJARKAN B |
| q | ᚴ | U+16B4 | KAUN K |
| r | ᚱ | U+16B1 | RAIDO RAD REID R |
| s | ᛋ | U+16CB | SIGEL LONG-BRANCH-SOL S |
| t | ᛏ | U+16CF | TIWAZ TIR TYR T |
| u | ᚢ | U+16A2 | URUZ UR U |
| v | ᚢ | U+16A2 | URUZ UR U |
| w | ᚢ | U+16A2 | URUZ UR U |
| x | ᚴ | U+16B4 | KAUN K |
| y | ᚢ | U+16A2 | URUZ UR U |
| z | ᛋ | U+16CB | SIGEL LONG-BRANCH-SOL S |
| æ | ᛅ | U+16C5 | LONG-BRANCH-AR AE |
| ø | ᚢ | U+16A2 | URUZ UR U |
| å | ᚬ | U+16AC | LONG-BRANCH-OSS O |
| ä | ᛅ | U+16C5 | LONG-BRANCH-AR AE |
| ö | ᚢ | U+16A2 | URUZ UR U |

## Row `medieval` - label ᛆᛒᛍ

Medieval (dotted) runes, c. 1100-1500.

| letter | runes | code points | Unicode names |
|---|---|---|---|
| a | ᛆ | U+16C6 | SHORT-TWIG-AR A |
| b | ᛒ | U+16D2 | BERKANAN BEORC BJARKAN B |
| c | ᛍ | U+16CD | C |
| d | ᛑ | U+16D1 | D |
| e | ᛂ | U+16C2 | E |
| f | ᚠ | U+16A0 | FEHU FEOH FE F |
| g | ᚵ | U+16B5 | G |
| h | ᚼ | U+16BC | LONG-BRANCH-HAGALL H |
| i | ᛁ | U+16C1 | ISAZ IS ISS I |
| j | ᛁ | U+16C1 | ISAZ IS ISS I |
| k | ᚴ | U+16B4 | KAUN K |
| l | ᛚ | U+16DA | LAUKAZ LAGU LOGR L |
| m | ᛘ | U+16D8 | LONG-BRANCH-MADR M |
| n | ᚿ | U+16BF | SHORT-TWIG-NAUD N |
| o | ᚮ | U+16AE | O |
| p | ᛔ | U+16D4 | DOTTED-P |
| q | ᛩ | U+16E9 | Q |
| r | ᚱ | U+16B1 | RAIDO RAD REID R |
| s | ᛋ | U+16CB | SIGEL LONG-BRANCH-SOL S |
| t | ᛐ | U+16D0 | SHORT-TWIG-TYR T |
| u | ᚢ | U+16A2 | URUZ UR U |
| v | ᚡ | U+16A1 | V |
| w | ᚥ | U+16A5 | W |
| x | ᛪ | U+16EA | X |
| y | ᛦ | U+16E6 | LONG-BRANCH-YR |
| z | ᛎ | U+16CE | Z |
| æ | ᛅ | U+16C5 | LONG-BRANCH-AR AE |
| ø | ᚯ | U+16AF | OE |
| å | ᚬ | U+16AC | LONG-BRANCH-OSS O |
| ä | ᛅ | U+16C5 | LONG-BRANCH-AR AE |
| ö | ᚯ | U+16AF | OE |

## Notes

- `æ ø å ä ö` in the elder row are two runes each (ᚨᛖ ᛟᛖ ᚨᚨ ᚨᛖ ᛟᛖ); `x` is ᚲᛊ.
  ⌫ removes the whole letter while the keyboard still holds what it wrote; text it
  did not write reads back rune by rune (ᚲᛊ = `ks`), because `oe` and `ae` are
  ordinary Norwegian.
- `c` = ᚲ in the elder row (owner 2026-11-27: ᛜ looked like a dot on the key and
  reads as `ng`; the Old English rune *cen* is c).
- The younger futhark shares runes on purpose (16 runes for 29 letters):
  ᛁ = e i j, ᚴ = c g k q x, ᛏ = d t, ᛒ = b p, ᚢ = u v w y ø ö, ᛋ = s z, ᛅ = a æ ä, ᚬ = o å.
- Medieval runes: one rune per letter except ᛁ = i j.

## Sources

- Unicode Standard, Runic block U+16A0-U+16FF: https://www.unicode.org/charts/PDF/U16A0.pdf
  (shapes and names; a name describes a shape, not a sound value).
- Wikipedia: https://en.wikipedia.org/wiki/Elder_Futhark ,
  https://en.wikipedia.org/wiki/Younger_Futhark ,
  https://en.wikipedia.org/wiki/Medieval_runes ,
  https://en.wikipedia.org/wiki/Anglo-Saxon_runes
