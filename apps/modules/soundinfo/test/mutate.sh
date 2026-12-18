#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Sound info module mutation check: every rule of apps/modules/soundinfo/test/run.sh is broken one at a time in a
# scratch copy of the module; the host test must go red for each (killed). A mutant whose text is gone counts as survived.
#   sh apps/modules/soundinfo/test/mutate.sh            (MUT_ONLY=<regex>: only the mutants whose name matches)
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
SOUNDINFO_GSI=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
export JAVA_HOME SOUNDINFO_GSI
# the fuzz part is not what the mutants break: a short one keeps each run quick
export SOUNDINFO_FUZZ=${SOUNDINFO_FUZZ:-300}
W=$(mktemp -d "${TMPDIR:-/tmp}/soundinfo_mut.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
KILLED=0
SURVIVED=0
copy() { rm -rf "$W/m" && cp -R "$HERE" "$W/m"; }
mut() {
  if [ -n "${MUT_ONLY:-}" ] && ! printf '%s\n' "$1" | grep -Eq "$MUT_ONLY"; then return; fi
  copy
  python3 - "$W/m/$2" "$3" "$4" <<'PY' || { echo "BROKEN mutant $1 (text not found)"; SURVIVED=$((SURVIVED + 1)); return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if old not in s:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
PY
  if sh "$W/m/test/run.sh" > "$W/log" 2>&1; then
    echo "SURVIVED $1"; SURVIVED=$((SURVIVED + 1))
  else
    echo "killed   $1   $(grep -m1 -E '^FAIL|error:' "$W/log" | cut -c1-110)"; KILLED=$((KILLED + 1))
  fi
}
copy
if sh "$W/m/test/run.sh" > "$W/log" 2>&1; then echo "ok       unmutated"; else echo "FAIL unmutated"; tail -5 "$W/log"; exit 1; fi
S=src/org/lumen/module/soundinfo
# TrueHD: the access unit walk (check nibble, resync, the Evolution frame, the unit's time)
mut thd_parity_unchecked "$S/TrueHd.java" "if (((parity >> 4 ^ parity) & 0xF) != 0xF) return false;" "if (false) return false;"
mut thd_resync_drops_tail "$S/TrueHd.java" "at = Math.max(at, len - 14);" "at = Math.max(at, len);"
mut thd_evolution_ignored "$S/TrueHd.java" "if ((info.flags & FLAG_EVOLUTION) != 0 && extra + 2 <= at + size)" "if (false && extra + 2 <= at + size)"
mut thd_unit_time "$S/TrueHd.java" "40.0 / 44_100 : 1.0 / 1200;" "40.0 / 44_100 : 1.0 / 1000;"
# OAMD: positions (screen wall in front, differential steps, extended precision), silent gains
mut oamd_y_flipped "$S/Oamd.java" "float y = (0.5f - clamp(p[1] + e[1], 0, 1)) * 2f;" "float y = (clamp(p[1] + e[1], 0, 1) - 0.5f) * 2f;"
mut oamd_differential_step "$S/Oamd.java" "x = prev[0] + r.readSigned(3) / 62f;" "x = prev[0] + r.readSigned(3) / 31f;"
mut oamd_ext_ignored "$S/Oamd.java" "float[] e = ext != null ? ext[i] : ZERO;" "float[] e = ZERO;"
mut oamd_ext_scale "$S/Oamd.java" "e[0] = EXT_STEPS[r.read(2)] / 310f;" "e[0] = EXT_STEPS[r.read(2)] / 31f;"
mut oamd_silent_gain "$S/Oamd.java" "else if (code == 1) newGain = GAIN_OFF;" "else if (code == 1) newGain = 0;"
# EMDF: the payload's sample offset
mut emdf_offset_lost "$S/Emdf.java" "if (r.flag()) sampleOffset = (int) r.variableBits(11, 2);" "if (r.flag()) r.variableBits(11, 2);"
# E-AC-3 / AC-3: objects flag, dependent channels, bit rates
mut eac3_joc_ignored "$S/Eac3.java" "f.joc = extensionA(r, f, programmes, fscod);" "extensionA(r, f, programmes, fscod);"
mut eac3_dependent_ignored "$S/Eac3.java" "            f.extraChannels += per[bit];" "            f.extraChannels += 0;"
mut eac3_rate_bytes "$S/Eac3.java" "f.bitrate = (long) f.size * 8 * f.rate / f.samples();" "f.bitrate = (long) f.size * f.rate / f.samples();"
mut ac3_rate_table "$S/Eac3.java" "f.bitrate = AC3_KBPS[code / 2] * 1000L;" "f.bitrate = AC3_KBPS[code / 2 - 1] * 1000L;"
# DTS: the lossless extension names MA
mut dts_ma_lost "$S/Dts.java" "i.kind = has(b, next, end, XLL_SYNC) ? Kind.MA" "i.kind = false ? Kind.MA"
# Matroska: cues, lacing
mut mkv_cues_ignored "$S/Mkv.java" "if (cuesAt >= 0) cues(cuesAt);" "if (false) cues(cuesAt);"
mut mkv_xiph_sizes "$S/Mkv.java" "                while (p < d.length && (d[p] & 0xff) == 255) p++;" ""
# levels: RMS in dB, the bar's range, the meter's fall, PCM moments
mut level_rms_20 "$S/Levels.java" "return (float) (10.0 * Math.log10(sumSquares / count));" "return (float) (20.0 * Math.log10(sumSquares / count));"
mut level_range "$S/Levels.java" "static final int RANGE_DB = 60;" "static final int RANGE_DB = 50;"
mut level_fall "$S/Levels.java" "static final float FALL_DB_PER_S = 24f;" "static final float FALL_DB_PER_S = 12f;"
mut pcm_moments "$S/Pcm.java" "static final double MOMENT_S = 1.0 / 12;" "static final double MOMENT_S = 1.0 / 10;"
# the room: dot size, a jump is a cut
mut room_dot_vanishes "$S/Room.java" "return (float) (full * (0.35 + 0.65 * linear));" "return (float) (full * linear);"
mut room_jump_moves "$S/Room.java" "                if (d > JUMP) break;" ""
# Kodi and its answers
mut kodi_climbs "$S/Kodi.java" " && !file.contains(\"..\");" ";"
mut kodi_share_local "$S/Kodi.java" "file.startsWith(\"/\")" "!file.isEmpty()"
mut json_escape "$S/KodiSocket.java" "                else if (c == '\\\\') esc = true;" ""
# the card and the rule: honest level line, status time, unchanged cards, network files, the end
mut card_meta_unsaid "$S/SoundCard.java" "        else if (w.channels.length > 0) lines.add(t.get(\"si_meta\"));" ""
mut rule_status_forever "$S/SoundInfo.java" "if (now - statusSince < STATUS_MS) show(" "if (true) show("
mut rule_resends_same "$S/SoundInfo.java" "if (now - lastShow < CoreProtocol.CARD_RATE_MS || same(card, lastCard)) return;" "if (now - lastShow < CoreProtocol.CARD_RATE_MS) return;"
mut rule_reads_shares "$S/SoundInfo.java" "        if (!Kodi.localFile(p.file)) {" "        if (false) {"
mut rule_end_keeps_card "$S/SoundInfo.java" "        core.call(CoreProtocol.CAP_OVERLAY + \".\" + CoreProtocol.OVERLAY_HIDE, null);" ""
# off by default
mut row_on_by_default "assets/lumen_module/rows.tsv" "$(printf 'default\tsoundinfo\toff')" "$(printf 'default\tsoundinfo\ton')"
echo "soundinfo mutate: $KILLED killed, $SURVIVED survived"
[ "$SURVIVED" = 0 ]
