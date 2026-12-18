#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of ak/AkSteps and ak/AkBoards (the auto keystone screen's event rules and boards): each one, applied to a
# scratch copy (the tree is never edited), must make the test/ak checks fail. sh test/ak/mutate.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
A=$HERE/src/org/lumen/projector/ak
T=$(mktemp -d "${TMPDIR:-/tmp}/akmut.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT
killed=0; alive=0
check() {
    rm -rf "$T/out" && mkdir -p "$T/out"
    "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$T/out" "$T/src/AkSteps.java" "$T/src/AkBoards.java" \
        "$A/AkLayout.java" "$A/AkPatternSpec.java" "$HERE/test/ak/AkStepsTest.java" "$HERE/test/ak/AkBoardsTest.java" \
        && "$JAVA_HOME/bin/java" -cp "$T/out" org.lumen.projector.ak.AkStepsTest
}
mkdir -p "$T/src"
cp "$A/AkSteps.java" "$A/AkBoards.java" "$T/src/"
check >/dev/null 2>&1 || { echo "FAIL the unmutated copy is red"; exit 1; }
mutant() {
    cp "$A/AkSteps.java" "$A/AkBoards.java" "$T/src/"
    python3 - "$T/src/$1" "$2" "$3" <<'EOF'
import sys
p, old, new = sys.argv[1:]
t = open(p).read()
assert t.count(old) == 1, "mutant anchor not unique: " + old
open(p, "w").write(t.replace(old, new))
EOF
    if check >/dev/null 2>&1; then alive=$((alive + 1)); echo "ALIVE $4"; else killed=$((killed + 1)); fi
}
S=AkSteps.java
mutant $S 'if (!boards) return NOT_OURS;' '' "108 drawn for the lattice families too"
mutant $S '                if (!boards) return NOT_OURS;' '                if (boards) return NOT_OURS;' "108 never drawn for the board families"
mutant $S 'case 109: return CORNERS;' 'case 109: return NOT_OURS;' "109 corners not taken"
mutant $S 'case 110: return HIDE;' 'case 110: return NOT_OURS;' "110 does not hide"
mutant $S 'case 108: return FADE_GONE;' 'case 108: return FADE;' "108 stays up after its fade"
mutant $S 'case 114: return END;' 'case 114: return HIDE;' "114 hides without its ack"
mutant $S 'case 115: return ZOOM;' 'case 115: return PATTERN;' "115 without the zoom caption"
mutant $S 'case 116: return WHITE;' 'case 116: return FADE;' "116 is a fade"
mutant $S 'default: return DONE;' 'default: return END;' "118 ends the screen"
mutant $S 'return value != null && value.endsWith(DETECT_END) ? DETECT : NOT_OURS;' 'return NOT_OURS;' "detect leaves the curtain up"
mutant $S '|| (boards && lck(value) > 0);' ';' "LCK values not drawn"
mutant $S '|| (boards && lck(value) > 0);' '|| lck(value) > 0;' "LCK values drawn by the lattice families"
mutant $S 'return n >= 1 && n <= 4 ? n : 0;' 'return n >= 0 && n <= 5 ? n : 0;' "LCK P0 and P5 accepted"
mutant $S 'return action >= CURTAIN && action <= DONE;' 'return action >= HIDE && action <= DONE;' "110 acked"
mutant $S 'return action >= CURTAIN && action <= DONE;' 'return action >= CURTAIN && action < DONE;' "118 not acked"
mutant $S 'if (!shortThrow || action == ZOOM) return AkBoards.AK4;' 'if (!shortThrow) return AkBoards.AK4;' "115 on short throw is an LCK board"
mutant $S 'if (action == CORNERS) return AkBoards.LCK2;' 'if (action == CORNERS) return AkBoards.LCK1;' "short 109 on LCK1"
mutant $S '            return current != null ? current : AkBoards.LCK1;
        }' '            return AkBoards.LCK1;
        }' "short 107 other value resets to LCK1"
mutant $S 'static final long GONE_AFTER_FADE_MS = 180;' 'static final long GONE_AFTER_FADE_MS = 0;' "108 gone at once"
mutant $S 'return a.compareTo("4") >= 0 && !"1".equals(t) && !"2".equals(t);' 'return a.compareTo("4") >= 0 && !"1".equals(t);' "the HB one-key type drawn as the board"
mutant $S 'return a.compareTo("4") >= 0 && !"1".equals(t) && !"2".equals(t);' 'return a.compareTo("4") >= 0 && !"2".equals(t);' "the Z9X 30w type drawn as the board"
mutant $S 'return a.compareTo("4") >= 0 && !"1".equals(t) && !"2".equals(t);' 'return !"1".equals(t) && !"2".equals(t);' "no supportAk4 drawn as the board"
mutant $S 'String a = adaptive != null ? adaptive.trim() : "3";' 'String a = adaptive != null ? adaptive.trim() : "5";' "no feature list is the board"
mutant $S 'String t = type != null ? type.trim() : "0";' 'String t = type != null ? type : "0";' "type not trimmed"
mutant $S 'return type == 105 && FIT_GUIDE.equals(value);' 'return type == 105;' "every 105 opens the fit window"
mutant $S 'return type == 105 && FIT_GUIDE.equals(value);' 'return FIT_GUIDE.equals(value);' "the fit guide value on another event"
mutant $S 'FIT_GUIDE = "AK_Curtain_Fit_Guide";' 'FIT_GUIDE = "AK_Curtain_Fit";' "another fit guide value"
mutant $S 'if (sinceLastUpMs <= FIT_KEY_GAP_MS) return FIT_STAY;' '' "fit window keys not debounced"
mutant $S 'if (sinceLastUpMs <= FIT_KEY_GAP_MS) return FIT_STAY;' 'if (sinceLastUpMs < FIT_KEY_GAP_MS) return FIT_STAY;' "fit window key 200 ms after taken"
mutant $S 'FIT_KEY_GAP_MS = 200;' 'FIT_KEY_GAP_MS = 100;' "fit window debounce shorter"
mutant $S 'if (ok) return FIT_CONTINUE;' 'if (ok) return FIT_CANCEL;' "OK closes the fit window without the fit"
mutant $S 'return back ? FIT_CANCEL : FIT_STAY;' 'return FIT_CANCEL;' "any key closes the fit window"
mutant $S 'return back ? FIT_CANCEL : FIT_STAY;' 'return back ? FIT_CONTINUE : FIT_STAY;' "BACK continues the fit"
mutant $S 'FIT_STAY = 0, FIT_CANCEL = 1, FIT_CONTINUE = 2;' 'FIT_STAY = 0, FIT_CANCEL = 2, FIT_CONTINUE = 2;' "BACK and OK the same result"
B=AkBoards.java
mutant $B 'int t = g.y + row * CELL;' 'int t = g.y + row * CELL + 1;' "grid rows one pixel low"
mutant $B 'private static final int[][] FRAMES = frames(353, 940);' 'private static final int[][] FRAMES = frames(353, 939);' "right frame one pixel left"
mutant $B 'rect(left, 524, left + 274, 556),' 'rect(left, 524, left + 274, 555),' "frame middle bar thinner"
mutant $B '@Override public boolean caption() { return AK4.equals(key); }' '@Override public boolean caption() { return true; }' "caption over the LCK boards"
mutant $B 'while (end < line.length() && line.charAt(end) == '"'"'#'"'"') end++;' 'while (end < line.length() && line.charAt(end) != '"'"'.'"'"') end++; end = Math.min(end + 1, line.length());' "runs one cell too long"
mutant $B '                        grid(385, 554,' '                        grid(385, 555,' "AK4 bottom left marker one pixel low"
echo "ak mutants: $killed killed, $alive alive"
[ "$alive" -eq 0 ]
