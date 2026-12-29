#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen HDMI receiver bridge (/system/etc/lumen/lumen_hdmirx.sh 0755, started by lumen_hdmirx.rc as a root oneshot).
# The signal panel (apps/core/lumen-signal HdmiRxBridge, system uid) cannot open the MStar receiver's debug node
# /proc/utopia_mdb/HDMIRX (0600 root). It sets sys.lumen.hdmirx.req to a fresh token; this script asks the receiver
# once, keeps only its info lines and answers in sys.lumen.hdmirx.done = "<token> ok|busy|none|refused".
#
# Asking the receiver: the node prints its info dump into the kernel log (at EMERG level, nothing comes back to the
# reader). First the read the stock XGIMI log collector uses (vendor/bin/autolog/modules/bsp/hdmirx: cat of the node);
# only if no dump follows, the one command proven live: the exact bytes "help" (it prints the
# command list and the dump). Never anything else: every other command of the node (fixedeq, hdmiloglevel, hpddelay,
# rst, ptg, set_edid) and the conf node write the hardware (the test ReceiverScriptTest holds this file to it).
# Cost of one dump (MUTEX_INFO lines in the captures): the Z9X holds the receiver's lock for 7-11 ms, the Z9X HB for
# 359 and 393 ms right after the read (the picture can stall about 0.4 s), and its dump takes 1.6 s to print. Both
# models run the same way: the app asks on a timer only while its panel is on screen (on a change and every
# 5 s, or every 1 s when the user chose Fast), for its other readers seldom (ReceiverReport); this script refuses requests
# closer than MIN_GAP_CS on its own.
# The node has no cheaper read: its help lists only write commands (fixedeq, hdmiloglevel, hpddelay, rst, ptg) and a
# read always prints every port and every receiver (MDBCMD_GETINFO).
# The same receiver driver, with the same node, dump lines and help text, is in the vendor of every model with hdmi_receiver = 'yes'
# in its [capabilities]. The cost of a dump is measured on the Z9X and the HB alone.
#
# Output /dev/lumen_hdmirx/info.txt 0644 (tmpfs, gone at reboot): "token <t>", "trigger read|help", then only the
# whitelisted info lines without the time stamps (receiver blocks, colour space and depth, AVI / VS / GC / HDR / SPD
# packet bytes, the port on screen and its size, the receiver's own depth and link rate). No EDID bytes, no HDCP lines,
# nothing of other drivers.
# Output /dev/lumen_hdmirx/ports.txt 0644, for the problem report (helpers/lumen_hdmirx.txt): what each port saw (ports() below), one look behind the other,
# the last LOOKS of this start. Only a request that ends in -look<port> writes it (HdmiRxBridge): nothing comes from the source on that port of the
# receiver. What the panel and Core ask leaves it as it is, also where a port that is no input of the projector reads 5 V (the Z9X has two).
# mksh + toybox only, no number above 2^31 in $(( )).

# R is empty on the device (init gives services a clean environment); the host test sets it.
R=${LUMEN_HDMIRX_ROOT:-}
NODE=$R/proc/utopia_mdb/HDMIRX
HELP=help
OUT=$R/dev/lumen_hdmirx
KMSG=$R/dev/kmsg
MIN_GAP_CS=90
# 0.1 s steps: the Z9X dump ends in about 0.3 s, the HB dump in 1.6 s
WAIT_STEPS=30
LOOKS=20
KEEP='^-+ +Mstar HDMI (IP|port)[0-9] Info|^Signal invalid|^Active HDMI Port [0-9]|^HDE: *[0-9]+ *$|^VDE: *[0-9]+ *$|^Interlace mode: *[0-9]|^Color space |^Color depth |^AVMute:[0-9]|^(AVI|VS|GC|HDR|SPD) packet Byte [0-9]+: 0x[0-9a-fA-F]+ *$|^u8FRLRate +[0-9]+ +is +[A-Z0-9_]+ *$|^-+ HDMI Utopia PollingInfo HDMI IP [0-9]|^ucHDMIInfoSource |^bYUV420Flag |^u8Colordepth |^HDE: *[0-9]+ +VDE: *[0-9]+ *$|^=+ eARC Start'

req=$(getprop sys.lumen.hdmirx.req)
case "$req" in ''|*[!0-9a-z-]*) exit 0 ;; esac
[ "${#req}" -le 24 ] || exit 0
# this request has its answer: init only looks for a newer one (lumen_hdmirx.rc)
case "$(getprop sys.lumen.hdmirx.done)" in "$req "*) exit 0 ;; esac
case "$req" in *-look[0-9]) look=${req##*-look} ;; *) look= ;; esac

answer() {
  setprop sys.lumen.hdmirx.done "$req $1"
  exit 0
}

# only on a projector that this image is for, and that has the node by its [capabilities] (devices/<code>/model.toml or its family)
model=$(getprop ro.boot.xgimi.modelname)
case " $(getprop ro.lumen.models) " in *" ${model:-none} "*) ;; *) answer refused ;; esac
[ "$(getprop ro.lumen.cap.hdmi_receiver)" = yes ] || answer refused
[ -e "$NODE" ] || answer none
[ -d "$OUT" ] || mkdir -p "$OUT" || answer none

# the floor between two dumps, in 1/100 s of uptime
now=$(sed -n 's/^\([0-9]*\)\.\([0-9][0-9]\).*/\1\2/p' "$R/proc/uptime" 2>/dev/null)
case "$now" in ''|*[!0-9]*) answer none ;; esac
last=$(cat "$OUT/last" 2>/dev/null)
case "$last" in ''|*[!0-9]*) last=0 ;; esac
gap=$((now - last))
[ "$last" -eq 0 ] || [ "$gap" -lt 0 ] || [ "$gap" -ge "$MIN_GAP_CS" ] || answer busy
echo "$now" > "$OUT/last"

mark="lumen_hdmirx $req"
echo "$mark" >> "$KMSG" || answer none

since() { dmesg 2>/dev/null | sed -n "/$mark\$/,\$p"; }

wait_dump() {
  n=0
  while [ "$n" -lt "$WAIT_STEPS" ]; do
    since | grep -q 'eARC End' && return 0
    sleep 0.1
    n=$((n + 1))
  done
  since | grep -qE 'Mstar HDMI IP[0-9] Info'
}

heard() { since | sed 's/^\[[ 0-9.]*\] //'; }

# A line for each port of the receiver (signal.tsv says which HDMI input it is): its 5 V, its clock and the EDID that a source reads there, as kind, size
# and md5 of the bytes in the receiver. The vendor writes its files unchanged (in three reports the bytes are those of a stock file), so the md5 is that of
# one of xgimiconfig/<model>/tv/edid*.bin, or the EDID is spoiled. The FreeSync files have a third block, which only their HDMI Forum block (E2 78) counts.
# An EDID with a row that the kernel log has lost gets no md5. Behind them the eARC block.
# The hot plug line has no read here: the kernel log has the vendor's commands (HPD High, HPD Low), and the eARC state fell to that of no cable with each Low.
ports() {
  echo "asked at ${now%??} s of uptime, nothing comes on port $look, $req"
  heard | awk '
    function byte(k) { return 16 * (index(D, substr(hex, 3 * k + 2, 1)) - 1) + index(D, substr(hex, 3 * k + 3, 1)) - 1 }
    BEGIN { D = "0123456789ABCDEF" }
    $2 == "Mstar" && $4 ~ /^port[0-9]$/ { port = substr($4, 5); hex = ""; rows = 0; whole = 1; next }
    port == "" && /^(bEnableHPDInvert|u8EARCSupportMode|u8EARCTXConnectState) / { print $1 " " $2; next }
    port == "" { next }
    rows < 32 && /^[01][0-9A-F]: [0-9A-F][0-9A-F] / {
      if (16 * (index(D, substr($1, 1, 1)) - 1) + index(D, substr($1, 2, 1)) - 1 != rows) whole = 0
      for (k = 2; k <= 17; k++) hex = hex " " $k
      rows++
    }
    /^Input clock / {
      line = "port " port ": 5 V " $NF ", clock " ($3 == "stable," ? "stable" : "unstable")
      bytes = ""
      if (!whole || rows < 32) line = line ", EDID not read whole"
      else if (substr(hex, 1, 24) != " 00 FF FF FF FF FF FF 00") line = line ", no EDID"
      else {
        size = 128 * (1 + (substr(hex, 3 * 132 + 1, 6) == " E2 78" ? byte(134) : byte(126)))
        if (size > 512) size = 512
        line = line ", EDID HDMI " (index(hex, " D8 5D C4") ? "2.0" : "1.4") ", " size " bytes"
        for (k = 0; k < size; k++) bytes = bytes sprintf("\\%03o", byte(k))
      }
      print line "|" bytes
      port = ""
    }' | while IFS='|' read -r line bytes; do
    [ -z "$bytes" ] || line="$line, md5 $(printf "$bytes" | md5sum | cut -c1-32)"
    echo "$line"
  done
}

# the looks before this one that stay: a source that is unplugged now does not cover what was seen with its cable in
before() {
  [ ! -e "$OUT/ports.txt" ] || awk -v keep=$((LOOKS - 1)) '
    /^asked at / { n++ }
    { line[NR] = $0; look[NR] = n }
    END { for (i = 1; i <= NR; i++) if (look[i] > n - keep) print line[i] }' "$OUT/ports.txt"
}

trigger=read
cat "$NODE" > /dev/null 2>&1
if ! wait_dump; then
  trigger=help
  printf '%s' "$HELP" > "$NODE" 2>/dev/null
  wait_dump || answer none
fi

{
  echo "token $req"
  echo "trigger $trigger"
  heard | grep -E "$KEEP" | head -n 400
} > "$OUT/info.new" 2>/dev/null || answer none
chmod 0644 "$OUT/info.new"
mv -f "$OUT/info.new" "$OUT/info.txt" || answer none
[ -z "$look" ] || { { before; ports; } > "$OUT/ports.new" 2>/dev/null && chmod 0644 "$OUT/ports.new" && mv -f "$OUT/ports.new" "$OUT/ports.txt"; }
answer ok
