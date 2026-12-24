#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The cards and the flags of the stock video format behaviour (core video/VideoCards, VideoFormat): the screen page
# the tip's OK opens, its 10.5 s, BACK, the logos' 3 s and their key-less window, the shown flag kept. Runs in the core
# folder and in an assembled app (its own src/). The families' wiring: the adapters' own checks.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
fail=0
has() {   # has FILE TEXT WHAT
  if grep -qF -- "$2" "$HERE/$1"; then :; else echo "FAIL $3 ($1 lacks: $2)"; fail=1; fi
}
V=src/org/lumen/projector/video
has $V/VideoCards.java '(f == Format.DOLBY_VISION ? "picture.dv_screen" : "picture.hdr")' "tip OK: the screen page of the format"
has $V/VideoCards.java "MAIN.postDelayed(sTipOff, VideoFormatRules.TIP_MS);" "tip: closes after 10.5 s"
has $V/VideoCards.java "MAIN.postDelayed(off, VideoFormatRules.BADGE_MS);" "logo: hides after 3 s"
has $V/VideoCards.java "if (k == KeyEvent.KEYCODE_BACK) {" "tip: BACK closes"
has $V/VideoCards.java "open(app, f);" "tip: OK opens the page"
has $V/VideoCards.java "OverlayHost.passive(app" "logo: never takes keys"
has $V/VideoCards.java "slot.width = VideoFormatRules.logoWidth(t.getPaint().measureText(name), Ui.pxf(app, Theme.VIDEO_LOGO_W)," "logo: the slot fits its name as drawn"
has $V/VideoCards.java "t.setSingleLine(true);" "logo: the name on one line"
has $V/VideoCards.java "t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);" "logo: the name in the middle of its slot"
has $V/VideoFormat.java "prefs.edit().putBoolean(f.key(), true).apply();" "tip: the shown flag is kept"
[ $fail = 0 ] && echo "video check_wiring: OK" || exit 1
