"""The characters a pronunciation may be written in - one list for the builders
(what they keep) and the gate (what it accepts).

OFFICIAL is the chart of the International Phonetic Association (letters,
suprasegmentals, diacritics, tone letters). EXTRA is what the Polish
Wiktionary writes beyond the chart and the app keeps, each with the reason;
anything else in a transcription is a slip of the source and the row is left
out. THAI_ROMAN is the alphabet of the Thai line with tones (roman_th.tsv).
"""
import unicodedata

_LETTERS = ("pbtdʈɖcɟkɡqɢʔmɱnɳɲŋɴʙrʀⱱɾɽɸβfvθðszʃʒʂʐçʝxɣχʁħʕhɦɬɮʋɹɻjɰlɭʎʟ"
            "ʘǀǃǂǁɓɗʄɠʛʍwɥʜʢʡɕʑɺɧiyɨʉɯuɪʏʊeøɘɵɤoəɛœɜɞʌɔæɐaɶɑɒ")
_SUPRA = "ˈˌːˑ|‖.‿˥˦˧˨˩ꜛꜜ↗↘"
_MODIFIERS = "ʰʷʲˠˤⁿˡ˞ʼ"
_COMBINING = [0x0325, 0x030A, 0x032C, 0x0339, 0x031C, 0x031F, 0x0320, 0x0308, 0x033D, 0x0329,
              0x032F, 0x0324, 0x0330, 0x033C, 0x0334, 0x031D, 0x031E, 0x0318, 0x0319, 0x032A,
              0x033A, 0x033B, 0x0303, 0x031A, 0x0361, 0x035C, 0x0306, 0x030B, 0x0301, 0x0304,
              0x0300, 0x030F, 0x030C, 0x0302, 0x1DC4, 0x1DC5, 0x1DC8, 0x0311]
OFFICIAL = set(_LETTERS + _SUPRA + _MODIFIERS) | {chr(c) for c in _COMBINING}

EXTRA = {
    "̇": "dot above: the Polish Wiktionary's raised vowel between soft consonants (ɛ̇)",
    "̣": "dot below: its retracted consonant (ṭ in `trzy`)",
    "͇": "equals sign below: its alveolar n before an affricate",
    "̍": "vertical line above: syllabic, where the mark below would hit a descender (ŋ̍)",
    "ɫ": "velarized l (the chart writes lˠ)",
    "ɚ": "r-coloured schwa (the chart writes ə˞)",
    "ɝ": "r-coloured open-mid vowel (the chart writes ɜ˞)",
    "ʱ": "breathy-voiced release",
    "ˀ": "glottalization",
    "ʳ": "an r sounded only before a vowel",
    "ᵊ": "a schwa that may be dropped",
    "ᵉ": "a reduced e-like vowel (Russian)",
    "ᵻ": "a vowel between ɪ and ə (English dictionaries)",
    "ᵿ": "a vowel between ʊ and ə (English dictionaries)",
}
ALLOWED = OFFICIAL | set(EXTRA)

# Dropped without losing the word: the source's dental mark on s and n in
# Spanish (comma below), which is not IPA and changes nothing a learner reads.
STRIP = {"̦"}

THAI_ROMAN = set("abcdefghijklmnoprstuwyɔəɛʉ-") | {"̀", "́", "̂", "̌"}


def outside(ipa, allowed=ALLOWED):
    """The characters of [ipa] that are not in [allowed]; a precomposed letter
    of the chart (ç) counts whole, everything else letter by letter and mark by mark."""
    bad = []
    for ch in ipa:
        if ch in allowed:
            continue
        bad += [c for c in unicodedata.normalize("NFD", ch) if c not in allowed]
    return bad
