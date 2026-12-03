#!/bin/sh
# Play a chain of steps in the writing tab of a DEBUG build on the booted
# simulator and take a screenshot - no chip has to be on screen.
#
#   ios/uitest/try_chain.sh "pl,text=komputer,th,es,cs" out.png
#   ios/uitest/try_chain.sh "pl,text=dom,th,script=ipa" out.png
#
# A step: a language code, text=<words without commas>, script=<chip id>
# (latin cyrillic glagolitic morse thai tones ipa runes_...). Needs Maestro.
set -e
CHAIN="$1"; OUT="${2:-try_chain.png}"
DIR=$(mktemp -d)
N=$(printf '%s' "$CHAIN" | tr -cd ',' | wc -c)
WAIT=$(( (N + 3) * 1000 ))
cat > "$DIR/flow.yaml" <<YAML
appId: com.radoslove.interslavic
---
- launchApp:
    stopApp: true
    arguments:
      app_tab: "try"
      uitest_chain: "$CHAIN"
- extendedWaitUntil:
    visible:
      id: "write_box"
    timeout: 15000
- swipe:
    start: 50%, 60%
    end: 50%, 61%
    duration: $WAIT
- takeScreenshot: shot
YAML
(cd "$DIR" && maestro test flow.yaml >/dev/null 2>"$DIR/err.txt") || { cat "$DIR/err.txt"; exit 1; }
SHOT=$(find "$HOME/.maestro/tests" -name shot.png -newer "$DIR/flow.yaml" | tail -1)
[ -n "$SHOT" ] || SHOT="$DIR/shot.png"
cp "$SHOT" "$OUT"
echo "$OUT"
