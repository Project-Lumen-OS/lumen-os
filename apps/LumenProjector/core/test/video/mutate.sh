#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of the stock video format behaviour (core video/VideoFormatRules, VideoCards, VideoFormat): each edit runs
# test/video/run.sh in a copy of the files it reads and must turn it red. sh test/video/mutate.sh (from
# apps/LumenProjector/core); prints "video mutants: N/N killed", exit 1 when one survives or does not apply.
set -eu
R=$(cd "$(dirname "$0")/../.." && pwd)
C=.
FILES="src/org/lumen/projector/video test/video"
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
killed=0; total=0; bad=0
RULES=src/org/lumen/projector/video/VideoFormatRules.java
CARDS=src/org/lumen/projector/video/VideoCards.java
FMT=src/org/lumen/projector/video/VideoFormat.java
mut() {   # mut NAME FILE OLD NEW
  total=$((total + 1))
  rm -rf "$W/t"; mkdir -p "$W/t"
  (cd "$R" && tar cf - $FILES) | (cd "$W/t" && tar xf -)
  if ! grep -qF -- "$3" "$W/t/$2"; then echo "BROKEN $1 (0 matches)"; bad=1; return; fi
  OLD="$3" NEW="$4" perl -0pi -e 's/\Q$ENV{OLD}\E/$ENV{NEW}/' "$W/t/$2"
  if sh "$W/t/test/video/run.sh" >"$W/out" 2>&1; then echo "SURVIVED $1"; bad=1; else killed=$((killed + 1)); fi
}
rm -rf "$W/t"; mkdir -p "$W/t"; (cd "$R" && tar cf - $FILES) | (cd "$W/t" && tar xf -)
sh "$W/t/test/video/run.sh" >"$W/out" 2>&1 || { cat "$W/out"; echo "the copy is red without a mutant"; exit 2; }
mut bit_hlg "$RULES" 'HLG(8)' 'HLG(4)'
mut bit_dv "$RULES" 'DOLBY_VISION(4)' 'DOLBY_VISION(8)'
mut key_name "$RULES" '"curtain_guide_shown_" + name()' '"curtain_guide_" + name()'
mut tip_ms "$RULES" 'TIP_MS = 10_500' 'TIP_MS = 10_000'
mut badge_ms "$RULES" 'BADGE_MS = 3_000' 'BADGE_MS = 5_000'
mut hdr_dv "$RULES" 'case "Hdrtype:2": return Format.DOLBY_VISION;' ''
mut hdr_hlg "$RULES" 'case "Hdrtype:4": return Format.HLG;' 'case "Hdrtype:3": return Format.HLG;'
mut hdr_plus "$RULES" 'case "Hdrtype:5": return Format.HDR10_PLUS;' ''
mut hdr_vivid "$RULES" 'case "Hdrtype:6": return Format.HDR_VIVID;' ''
mut imax "$RULES" 'msg.equals("picturemode:2")' 'msg.equals("picturemode:3")'
mut hdr10_type "$RULES" 'io.hdrType() == HDR_TYPE_HDR10' 'io.hdrType() != 0'
mut hdr10_shown_first "$RULES" '&& !io.shown(Format.HDR10)
                    && io.hdrType()' '&& io.hdrType()'
mut tip_bit "$RULES" 'if (f == null || !m.screenTip(f) || io.shown(f)) return false;' 'if (f == null || io.shown(f)) return false;'
mut tip_once "$RULES" 'if (f == null || !m.screenTip(f) || io.shown(f)) return false;' 'if (f == null || !m.screenTip(f)) return false;'
mut tip_mark "$RULES" 'io.markShown(f);
        io.showTip(f);' 'io.showTip(f);'
mut chain_order "$RULES" 'if (tip(m, type, msg, io)) return;' 'tip(m, type, msg, io);'
mut dolby_version "$RULES" 'return dolbyVision && pictureModeVersion != 0;' 'return dolbyVision;'
mut dolby_support "$RULES" 'return dolbyVision && pictureModeVersion != 0;' 'return pictureModeVersion != 0;'
mut dolby_on "$RULES" 'io.setDolbyDefaultMode(1);' ''
mut dolby_badge "$RULES" 'io.showBadge(Badge.DOLBY_VISION);' ''
mut dolby_off_read "$RULES" '} else if (io.dolbyDefaultMode() == 1) {' '} else {'
mut dolby_off "$RULES" 'io.setDolbyDefaultMode(0);' ''
mut dolby_hide "$RULES" 'io.hideBadge();' ''
mut audio_ac3 "$RULES" 'AUDIO_AC3 = 5' 'AUDIO_AC3 = 4'
mut audio_eac3 "$RULES" 'code == AUDIO_AC3 || code == AUDIO_EAC3' 'code == AUDIO_AC3'
mut audio_dedupe "$RULES" 'if (code == lastAudio) return;' ''
mut atmos_out "$RULES" 'io.audioOutput() == OUTPUT_SPEAKER && ' ''
mut atmos_sound "$RULES" ' && io.soundProcessType() == SOUND_DOLBY' ''
mut wants_audio "$RULES" 'return type == EVENT_AUDIO || ' 'return '
mut parse_dv "$RULES" 'else if (k.equals("support_dolby_vision")) dv = Boolean.parseBoolean(v);' ''
mut parse_caps "$RULES" 'if (k.equals("capacity_hdr_screen")) screens = number(v);' 'if (k.equals("capacity_hdr_screen")) screens = 63;'
mut card_page "$CARDS" '(f == Format.DOLBY_VISION ? "picture.dv_screen" : "picture.hdr")' '"picture.hdr"'
mut card_back "$CARDS" 'if (k == KeyEvent.KEYCODE_BACK) {' 'if (k == KeyEvent.KEYCODE_MENU) {'
mut card_passive "$CARDS" 'OverlayHost.passive(app' 'OverlayHost.params(app'
mut flag_kept "$FMT" 'prefs.edit().putBoolean(f.key(), true).apply();' ''
mut logo_fixed_width "$RULES" 'return (int) Math.ceil(Math.max(minW, textW + h));' 'return (int) Math.ceil(minW);'
mut logo_no_ends "$RULES" 'Math.max(minW, textW + h)' 'Math.max(minW, textW)'
mut logo_not_wired "$CARDS" 'slot.width = VideoFormatRules.logoWidth(' 'slot.width = VideoFormatRules.logoWidth(0f * '
mut logo_two_lines "$CARDS" '        t.setSingleLine(true);
' ''
mut logo_from_the_edge "$CARDS" '        t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
' ''
echo "video mutants: $killed/$total killed"
[ $bad = 0 ] && [ $killed = $total ] || exit 1
