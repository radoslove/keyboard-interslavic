// Logic test for Spacing and Abbrev, the same edges as Android's SpacingTest
// and AbbrevTest. Top-level code has to sit in a file named main.swift, so
// from the repo root:
//   mkdir -p /tmp/logic && cp ios/uitest/logic_spacing_abbrev.swift /tmp/logic/main.swift
//   swiftc -o /tmp/logic/run ios/Keyboard/Spacing.swift ios/Keyboard/Abbrev.swift /tmp/logic/main.swift && /tmp/logic/run
import Foundation

var failed = 0
func check(_ ok: Bool, _ what: String) { if !ok { failed += 1; print("FAIL", what) } }

let spacing: [(String, Bool)] = [
    ("", false), ("Hello", true), ("Hello ", false), ("Line one\n", false),
    ("Hello.", true), ("Hello,", true), ("typography (", false), ("list [", false),
    ("a {", false), ("mówi „", false), ("say «", false), ("¿", false), ("¡", false),
    ("say '", false), ("'", false), ("say \"", false), ("(\"", false), ("say “", false),
    ("'yes'", true), ("\"yes\"", true), ("„tak“", true), ("(yes)", true),
]
for (before, want) in spacing { check(Spacing.leadSpace(before) == want, "spacing [\(before)]") }
// Negative control: the rule before 261209 put a space after an opening quote.
func old(_ b: String) -> Bool { b.last.map { !$0.isWhitespace && !"([{„‚«‹¿¡\n".contains($0) } ?? false }
for b in ["say '", "say \"", "say “", "'"] { check(old(b) && !Spacing.leadSpace(b), "old rule on [\(b)]") }

for t in ["Kup np.", "było to m.in.", "(np.", "ok.", "„itp.", "Jest godz."] { check(Abbrev.endsWithAbbrev(t, lang: "pl"), t) }
check(Abbrev.endsWithAbbrev("fruit, e.g.", lang: "en"), "e.g.")
check(Abbrev.endsWithAbbrev("apples etc.", lang: "en"), "etc.")
check(Abbrev.endsWithAbbrev("Np.", lang: "pl"), "Np.")
check(Abbrev.endsWithAbbrev("Obst, z.B.", lang: "de"), "z.B.")
// Negative controls: a real sentence end, and lists per language.
for t in ["Koniec.", "To jest dom.", "np", "Kup np. chleb."] { check(!Abbrev.endsWithAbbrev(t, lang: "pl"), "not " + t) }
check(!Abbrev.endsWithAbbrev("The end.", lang: "en"), "The end.")
check(!Abbrev.endsWithAbbrev("np.", lang: "en"), "np. in en")
check(!Abbrev.endsWithAbbrev("e.g.", lang: "pl"), "e.g. in pl")
check(!Abbrev.endsWithAbbrev("np.", lang: "th"), "np. in th")
for lang in Abbrev.byLang.keys { check(!Abbrev.endsWithAbbrev("x.", lang: lang), "x. in " + lang) }
check(Abbrev.lastToken("Kup („np.") == "np.", "lastToken")
check(Abbrev.byLang.count == 23, "23 languages")
print(failed == 0 ? "OK: spacing \(spacing.count) edges, abbrev \(Abbrev.byLang.values.map(\.count).reduce(0, +)) entries in \(Abbrev.byLang.count) languages" : "FAILED \(failed)")
exit(failed == 0 ? 0 : 1)
