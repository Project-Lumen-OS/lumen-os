#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen problem report logs (/system/etc/lumen/lumen_report.sh 0755, started by lumen_report.rc as a root oneshot).
# The report app (apps/core/lumen-report RootLogs, inside the projector app) is not the system uid on every model, and
# Android 13+ hands such an app only its own log lines unless the user answers a dialog. Problem reports must always
# carry the system log without asking, so the app sets sys.lumen.report.req to a fresh token and this
# script collects the logs as root, answers in sys.lumen.report.done = "<token> ok|busy|none|refused", waits until the
# app acknowledged the read (sys.lumen.report.ack = <token>, at most ACK_STEPS) and removes the files again.
#
# Output /dev/lumen_report (tmpfs, gone at reboot), folder 0750 and files 0640, owner root, group = the uid of the
# report app (HOSTS, read from packages.list), so no other app can read them:
#   token              the request token (the app reads nothing whose token differs)
#   logcat.txt         logcat -d -D of main, system and events (-v threadtime -v uid), the last CAP_LOG bytes
#   crash.txt          the crash buffer, the last CAP_CRASH bytes
#   kernel.txt         dmesg, the last CAP_KERNEL bytes
#   hdmi_control.txt   dumpsys hdmi_control (CEC), audio.txt dumpsys audio, power.txt dumpsys power: the first
#                      CAP_DUMP bytes each, every dumpsys bounded to DUMP_TIMEOUT seconds
#   names.txt          the names of networks and devices that the system has stored (NAMES_AWK). No part of a report: the app takes
#                      each of them out of every line, and Android tells an app without a system permission none of them
# Every line passes scrub() before it is written: e-mail addresses, MAC addresses (BSSID), Wi-Fi names (ssid keys,
# quoted names after SSID, WifiConfiguration keys, wpa_supplicant id_str), passwords, keys, tokens, cookies,
# authorization headers, secret URL parameters and account names. The app's Scrubber runs over everything again (it
# also knows the saved Wi-Fi names, paired device names and serials literally) and its LogcatFilter keeps only lines of
# the system and the image's own apps.
# A request closer than MIN_GAP_CS after the last collection answers busy; a token that is not 1-24 of [0-9a-z-] gets
# no answer and nothing runs; an image whose reports are off (ro.lumen.report.url=off) answers refused.
# A request that comes while this runs is not started twice by init: the script serves the newest token before it exits.
# Persistent log (lumen_report.sh keep, service lumen_logkeep of lumen_report.rc): see the keep section below. A
# report request also hands the app the kept files of the last starts (persist.txt, export folder below).
# mksh + toybox + awk only. The scrub is awk, never sed or grep: toybox 0.8.9 sed and grep crash (SIGSEGV, now and
# then) on a bracket expression over a line with non-ASCII text (an emoji, e-acute, Chinese), which cut the log at the
# first such line (Android 14); /system/bin/awk (one-true-awk) reads the same lines.
# That awk (version 20231124 on Android 14, 20240311 on Android 15) leaks on every regular expression match: its
# set_gototab() appends a transition instead of inserting it, so the table of a DFA state grows by one entry for
# nearly every character it reads and the lookups miss (each one recomputes the state). A long-running awk that
# matches every line grows by about a kilobyte a line and slows down (the logkeep writer reached 566 MB in 12 h on one
# projector, 148 MB in 6 minutes on another). Hence: the scrub runs a regular expression only when a plain index() test
# shows that it can match, the writer parses its lines with substr/index, and no awk that reads a stream lives long
# (the keep section). Also never match(tolower(x), re): that awk frees the tolower() result before it computes
# RSTART from it (a use after free, upstream fix of 2023-12-24), so the first argument is always a variable.

# R is empty on the device (init gives services a clean environment); the host test sets it and the step count.
R=${LUMEN_REPORT_ROOT:-}
OUT=$R/dev/lumen_report
PKGS=$R/data/system/packages.list
HOSTS="org.lumen.projector org.lumen.x50.projector"
MIN_GAP_CS=1000
# 0.25 s steps: the app reads the files within a few seconds, 60 s at most
ACK_STEPS=${LUMEN_REPORT_ACK_STEPS:-240}
CAP_LOG=6291456
# what logcat may hand the scrub at most: the cap plus room for the markers
RAW_LOG=7340032
CAP_CRASH=524288
CAP_KERNEL=1048576
CAP_DUMP=262144
DUMP_TIMEOUT=5
FILES="token names.txt logcat.txt crash.txt kernel.txt hdmi_control.txt audio.txt power.txt persist.txt"
# the app reads the kept starts for up to some minutes (filter and scrub of up to a few hundred MB): the wait for its
# ack when it got them, 0.25 s steps
ACK_STEPS_KEPT=${LUMEN_REPORT_ACK_STEPS_KEPT:-2400}

# The scrub: awk functions (SCRUB_LIB: scrub_init() once, then scrub(line); no single quote inside: \047) shared by
# the report collection (SCRUB_AWK) and the persistent log (keep). Keys match case-insensitively on tolower(line),
# which keeps every byte offset; a rule runs only when its index() test finds what it needs on the line (the key and
# the separator after it, the five colons of a MAC, the dot after an @, the quote before a Wi-Fi type), so an
# ordinary line meets no regular expression at all.
SCRUB_LIB='
function whole(s, re, mark,   o, lc) {
  o = ""; lc = tolower(s)
  while (match(lc, re)) { o = o substr(s, 1, RSTART - 1) mark; s = substr(s, RSTART + RLENGTH); lc = tolower(s) }
  return o s
}
function keyed(s, pre, val, mark,   o, st, ln, m, lc) {
  o = ""; lc = tolower(s)
  while (match(lc, pre val)) {
    st = RSTART; ln = RLENGTH; m = substr(lc, st, ln)
    match(m, "^" pre)
    o = o substr(s, 1, st - 1) substr(s, st, RLENGTH) mark; s = substr(s, st + ln); lc = tolower(s)
  }
  return o s
}
function has_mail(s,   i, j, c) {
  while ((i = index(s, "@")) > 0) {
    if (i > 1 && index(MAILC, substr(s, i - 1, 1)))
      for (j = i + 1; (c = substr(s, j, 1)) != "" && index(DOMC, c); j++) if (c == ".") return 1
    s = substr(s, i + 1)
  }
  return 0
}
function has_mac(s,   i) {
  while ((i = index(s, ":")) > 0) {
    if (substr(s, i + 3, 1) == ":" && substr(s, i + 6, 1) == ":" && substr(s, i + 9, 1) == ":" && substr(s, i + 12, 1) == ":") return 1
    s = substr(s, i + 1)
  }
  return 0
}
function has_wifi(lc,   k) {
  for (k = 1; k <= NWW; k++) if (index(lc, "\"" WW[k]) || index(lc, "\"-" WW[k])) return 1
  return 0
}
function has_key(lc,   k) {
  for (k = 1; k <= NKE; k++) if (sep_after(lc, KE[k])) return 1
  return 0
}
# an e in lc followed by what SEP needs (a quote at most, blanks, then : or =); e == "key" may have a digit first
function sep_after(lc, e,   p, i, j, c) {
  p = 0
  while ((i = index(substr(lc, p + 1), e)) > 0) {
    p += i; j = p + length(e); c = substr(lc, j, 1)
    if (e == "key" && c != "" && index("0123456789", c)) c = substr(lc, ++j, 1)
    if (c == "\"" || c == "\047") c = substr(lc, ++j, 1)
    while (c == " " || c == "\t") c = substr(lc, ++j, 1)
    if (c == ":" || c == "=") return 1
  }
  return 0
}
# an e in lc followed by blanks (at least one when need) and then one of the characters of set
function then_char(lc, e, need, set,   p, i, j, c) {
  p = 0
  while ((i = index(substr(lc, p + 1), e)) > 0) {
    p += i; j = p + length(e); c = substr(lc, j, 1)
    while (c == " " || c == "\t") c = substr(lc, ++j, 1)
    if (j - p - length(e) >= need && c != "" && index(set, c)) return 1
  }
  return 0
}
function has_qkey(lc,   k, p, i, c) {
  for (k = 1; k <= NQK; k++) {
    p = 0
    while ((i = index(substr(lc, p + 1), QK[k] "=")) > 0) {
      p += i
      if (p > 1 && index("?&;", substr(lc, p - 1, 1))) return 1
    }
  }
  return 0
}
# the key of another value begins at j: a word and = behind it, or one of COLON and a colon. loose (behind a comma): any words and a colon
function next_key(s, j, loose,   c, w, b) {
  while ((c = substr(s, j, 1)) == " " || c == "\t") j++
  w = ""; b = 0
  while ((c = substr(s, j, 1)) != "" && (index(KEYC, c) || (loose && c == " "))) { if (c == " ") b = 1; w = w c; if (length(w) > 40) return 0; j++ }
  if (w == "" || index("0123456789-.", substr(w, 1, 1))) return 0
  if (!b) while ((c = substr(s, j, 1)) == " ") j++
  if (c == "=") return 1
  return c == ":" && (loose || index(COLON, " " tolower(w) " ") > 0)
}
# the quote q at j closes a name: what follows is no letter of it, and the next quote that is not in a word opens another text
function closes(s, j, q,   n, k, b, a) {
  n = substr(s, j + 1, 1)
  if (n != "" && !index(ENDC, n) && !(q == "\"" && wifi_type(substr(s, j + 1, 12)))) return 0
  for (k = j + 1; k <= length(s); k++) if (substr(s, k, 1) == q) {
    b = substr(s, k - 1, 1); a = substr(s, k + 1, 1)
    if (b == "\\") b = substr(s, k - 2, 1)
    if (index(OPENC, b)) return 1
    if (a == "" || index(ENDC, a)) return 0
  }
  return 1
}
function wifi_type(t,   k) {
  t = tolower(t); if (substr(t, 1, 1) == "-") t = substr(t, 2)
  for (k = 1; k <= NWW; k++) if (index(t, WW[k]) == 1) return 1
  return 0
}
# where a name ends that begins at i. It may hold blanks, commas, quotes and brackets: a quoted one ends at the quote that closes it, a bare one where the
# next key begins, at a bracket that was open before it, or with the line
function name_end(s, i,   q, n, c, j, d) {
  n = length(s); q = substr(s, i, 1)
  if (q == "\\") q = substr(s, ++i, 1)
  if (q == "\"" || q == "\047") {
    for (j = i + 1; j <= n; j++) if (substr(s, j, 1) == q && closes(s, j, q)) return j + 1
    return n + 1
  }
  d = 0
  for (j = i; j <= n; j++) {
    c = substr(s, j, 1)
    if (index("([{", c)) d++
    else if (index(")]}", c)) { if (--d < 0) return j }
    else if ((c == "," || c == ";") && next_key(s, j + 1, 1)) return j
    else if ((c == " " || c == "\t" || c == "&") && next_key(s, j + 1, 0)) return j
  }
  return n + 1
}
# every value behind the key e (sep: with : or = between them, else one in quotes) goes whole, up to name_end. A bssid is an address and has gone before
function named(s, e, mark, sep,   o, lc, i, j, c, q) {
  o = ""
  while (1) {
    lc = tolower(s); i = index(lc, e)
    if (i == 0) return o s
    j = i + length(e)
    if (e == "ssid" && i > 1 && substr(lc, i - 1, 1) == "b") { o = o substr(s, 1, j - 1); s = substr(s, j); continue }
    if (e == "wep_key" || e == "wepkey") while ((c = substr(s, j, 1)) != "" && index("0123456789", c)) j++
    c = substr(s, j, 1)
    if (c == "\\") c = substr(s, ++j, 1)
    if (c == "\"" || c == "\047") { q = substr(s, j + 1, 1); if (q == ":" || q == "=" || q == " ") c = substr(s, ++j, 1) }
    while (c == " " || c == "\t") c = substr(s, ++j, 1)
    if (c == ":" || c == "=") { j++; while ((c = substr(s, j, 1)) == " " || c == "\t") j++ }
    else if (sep || (c != "\"" && c != "\047") || j == i + length(e)) { o = o substr(s, 1, i + length(e) - 1); s = substr(s, i + length(e)); continue }
    if (c == "") return o s
    o = o substr(s, 1, j - 1) mark; s = substr(s, name_end(s, j))
  }
}
function email(s,   o, m, at) {
  o = ""
  while (match(s, /[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*\.[A-Za-z][A-Za-z]+/)) {
    m = substr(s, RSTART, RLENGTH); at = index(m, "@")
    if (substr(m, at + 1) ~ /^[0-9]+\.[0-9]/) { o = o substr(s, 1, RSTART + at - 1); s = substr(s, RSTART + at) }
    else { o = o substr(s, 1, RSTART - 1) "<email>"; s = substr(s, RSTART + RLENGTH) }
  }
  return o s
}
function wifikey(s,   o, m, q, lc) {
  o = ""; lc = tolower(s)
  while (match(lc, WIFI)) {
    m = substr(s, RSTART, RLENGTH); q = index(substr(m, 2), "\"") + 1
    o = o substr(s, 1, RSTART - 1) "\"<ssid>\"" substr(m, q + 1); s = substr(s, RSTART + RLENGTH); lc = tolower(s)
  }
  return o s
}
function scrub_init() {
  SEP = "[\"\047]?[ \t]*[:=][ \t]*"
  VAL = "(\"[^\"]*\"|\047[^\047]*\047|[^ \t,;&}\"\047)]+)"
  H = "[0-9a-f][0-9a-f]"
  MAC = H ":" H ":" H ":" H ":" H ":" H
  KEYS = "(password|passwd|passphrase|psk|pre_?shared_?key|wep_?key[0-9]?|auth_?token|access_?token|refresh_?token|id_?token|api_?key|client_?secret|secret|session_?id|cookie|authorization)"
  QKEYS = "(token|access_token|id_token|auth|key|api_key|apikey|sig|signature|password|pass|pwd|session|sid|secret|code|ticket)"
  WIFI = "\"[^\"]+\"-?(wpa|wep|sae|owe|wapi|ieee8021x|none|open|suite_b|dpp|osen|passpoint)"
  # the index() tests: what each rule above needs on the line (every KEYS word ends in one of KE)
  AZ = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
  MAILC = AZ "._%+-"; DOMC = AZ "-."
  NWW = split("wpa wep sae owe wapi ieee8021x none open suite_b dpp osen passpoint", WW, " ")
  NKE = split("password passwd passphrase psk key token secret session_id sessionid cookie authorization", KE, " ")
  NQK = split("token access_token id_token auth key api_key apikey sig signature password pass pwd session sid secret code ticket", QK, " ")
  NKW = split("pass psk key token secret session cookie auth", KW, " ")
  # the words of a password, which may hold blanks as the name of a network does
  NPW = split("password passwd passphrase psk pre_shared_key presharedkey wep_key wepkey", PW, " ")
  KEYC = AZ "_-."; ENDC = " \t,;.:)]}\\"; OPENC = " \t=:([{,<"
  COLON = " bssid mac rssi freq frequency security state supplicant nid id psk pass password passphrase flags level caps channel link score linkspeed hidden "
}
function has_word(lc,   k) {
  for (k = 1; k <= NKW; k++) if (index(lc, KW[k])) return 1
  return 0
}
function nonblank_after(lc, e,   p, i, c) {
  p = 0
  while ((i = index(substr(lc, p + 1), e)) > 0) {
    p += i; c = substr(lc, p + length(e), 1)
    if (c != "" && c != " " && c != "\t") return 1
  }
  return 0
}
function scrub(s,   lc, k) {
  lc = tolower(s)
  if (index(s, "@") && has_mail(s)) s = email(s)
  if (index(s, ":") && has_mac(s)) s = whole(s, MAC, "<mac>")
  if (index(lc, "ssid")) s = named(s, "ssid", "<ssid>", 0)
  if (index(s, "\"") && has_wifi(tolower(s))) s = wifikey(s)
  if (index(lc, "id_str=") && nonblank_after(tolower(s), "id_str=")) s = keyed(s, "id_str=", "[^ \t]+", "<ssid>")
  if (has_word(lc)) {
    for (k = 1; k <= NPW; k++) if (index(lc, PW[k])) s = named(s, PW[k], "<secret>", 1)
    if (has_key(tolower(s))) s = keyed(s, KEYS SEP, "((bearer|basic|digest|token)[ \t]+)?" VAL, "<secret>")
    if (index(s, "=") && has_qkey(tolower(s))) s = keyed(s, "[?&;]" QKEYS "=", "[^&# \t\"\047<>]+", "<secret>")
  }
  if (index(lc, "account") && then_char(tolower(s), "account", 0, "{") && index(tolower(s), "name="))
    s = keyed(s, "account[ \t]*[{][ \t]*name=", "[^,}]*", "<account>")
  return s
}'
SCRUB_AWK=$SCRUB_LIB'
BEGIN { scrub_init() }
{ print scrub($0) }'
scrub() { awk "$SCRUB_AWK"; }

# scrubbed IN OUT: IN scrubbed into OUT, or one line saying it could not be: never an unscrubbed line
scrubbed() {
  scrub < "$1" > "$2" && return 0
  echo "(left out: the text could not be scrubbed)" > "$2"
}

# collect NAME CAP COMMAND...: the scrubbed output of COMMAND, its newest CAP bytes
collect() {
  name=$1 cap=$2
  shift 2
  "$@" 2>&1 | tail -c "$RAW_LOG" > "$OUT/.raw"
  scrubbed "$OUT/.raw" "$OUT/.scrubbed"
  tail -c "$cap" "$OUT/.scrubbed" > "$OUT/$name.new"
  rm -f "$OUT/.raw" "$OUT/.scrubbed"
  put "$name"
}

# "<wifi|bluetooth> <name>" of every network, of the own hotspot and of every device in the files of the system, for names.txt
NAMES_AWK='
index(FILENAME, ".xml") {
  if (!index($0, "name=\"SSID\"") && !index($0, "name=\"WifiSsid\"")) next
  v = substr($0, index($0, ">") + 1); i = index(v, "</")
  if (i > 1) print "wifi " substr(v, 1, i - 1)
  next
}
index($0, "Name = ") == 1 || index($0, "Aliase = ") == 1 { print "bluetooth " substr($0, index($0, "= ") + 2) }'
names() {
  set --
  for f in "$R/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml" "$R/data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml" \
      "$R/data/misc_ce/0/apexdata/com.android.wifi/WifiConfigStore.xml" "$R/data/misc/bluedroid/bt_config.conf"; do
    [ -f "$f" ] && set -- "$@" "$f"
  done
  : > "$OUT/names.txt.new"
  [ $# -gt 0 ] && awk "$NAMES_AWK" "$@" 2> /dev/null | head -c 65536 > "$OUT/names.txt.new"
  put names.txt
}

valid() {
  case "$1" in ''|*[!0-9a-z-]*) return 1 ;; esac
  [ "${#1}" -le 24 ]
}

clear_out() {
  for f in $FILES; do rm -f "$OUT/$f" "$OUT/$f.new"; done
  rm -f "$OUT/.raw" "$OUT/.scrubbed"
  rm -rf "$LK/export"
}

# the kept starts for the app: LK/export (0750, group = the report app) holds a hard link of every finished
# (compressed) chunk and a copy of every open one, named <start>.<file>; persist.txt lists "<name> <bytes>" (pstore
# files as <start>.pstore.<file>) plus budget.txt. The chunks were scrubbed when they were written (keep).
export_kept() {
  X=$LK/export
  rm -rf "$X"
  ls -d "$LK"/b[0-9]* > /dev/null 2>&1 || return 1
  mkdir -p "$X" && chown "0:$gid" "$X" && chmod 0750 "$X" || return 1
  : > "$OUT/persist.txt.new"
  for b in "$LK"/b[0-9]*; do
    [ -d "$b" ] || continue
    bn=${b##*/}
    for f in "$b"/* "$b"/pstore/*; do
      [ -f "$f" ] || continue
      case "$f" in "$b"/pstore/*) name=$bn.pstore.${f##*/} ;; *) name=$bn.${f##*/} ;; esac
      case "$f" in
        *.gz) ln "$f" "$X/$name" 2> /dev/null || cp "$f" "$X/$name" ;;
        *) cp "$f" "$X/$name" ;;                     # an open chunk: the writer goes on adding to it
      esac
      chown "0:$gid" "$X/$name" && chmod 0640 "$X/$name" || continue
      echo "$name $(stat -c %s "$X/$name")" >> "$OUT/persist.txt.new"
    done
  done
  [ -f "$LK/budget.txt" ] && cp "$LK/budget.txt" "$X/budget.txt" && chown "0:$gid" "$X/budget.txt" && chmod 0640 "$X/budget.txt" && echo "budget.txt $(stat -c %s "$X/budget.txt")" >> "$OUT/persist.txt.new"
  put persist.txt
}

# the uid of the report app: its group may read the output
host_gid() {
  for p in $HOSTS; do
    re=$(printf '%s' "$p" | sed 's/\./\\./g')
    g=$(sed -n "s/^$re \([0-9][0-9]*\) .*/\1/p" "$PKGS" 2>/dev/null | head -n 1)
    [ -n "$g" ] && { echo "$g"; return 0; }
  done
  return 1
}

# put NAME: OUT/NAME.new (written by the caller) gets its owner and mode, then replaces NAME
put() {
  chown "0:$gid" "$OUT/$1.new" && chmod 0640 "$OUT/$1.new" && mv -f "$OUT/$1.new" "$OUT/$1"
}

serve() {
  clear_out
  [ "$(getprop ro.lumen.report.url)" = off ] && { setprop sys.lumen.report.done "$req refused"; return; }
  gid=$(host_gid) || { setprop sys.lumen.report.done "$req none"; return; }
  mkdir -p "$OUT" && chown "0:$gid" "$OUT" && chmod 0750 "$OUT" || { setprop sys.lumen.report.done "$req none"; return; }

  # the floor between two collections, in 1/100 s of uptime
  now=$(sed -n 's/^\([0-9]*\)\.\([0-9][0-9]\).*/\1\2/p' "$R/proc/uptime" 2>/dev/null)
  case "$now" in ''|*[!0-9]*) setprop sys.lumen.report.done "$req none"; return ;; esac
  last=$(cat "$OUT/.last" 2>/dev/null)
  case "$last" in ''|*[!0-9]*) last=0 ;; esac
  gap=$((now - last))
  if [ "$last" -ne 0 ] && [ "$gap" -ge 0 ] && [ "$gap" -lt "$MIN_GAP_CS" ]; then
    setprop sys.lumen.report.done "$req busy"
    return
  fi
  echo "$now" > "$OUT/.last"
  chmod 0600 "$OUT/.last"
  umask 077

  names
  collect logcat.txt "$CAP_LOG" logcat -d -D -b main,system,events -v threadtime -v uid
  collect crash.txt "$CAP_CRASH" logcat -d -b crash -v threadtime -v uid
  collect kernel.txt "$CAP_KERNEL" dmesg
  for s in hdmi_control audio power; do
    dumpsys -t "$DUMP_TIMEOUT" "$s" 2>&1 | head -c "$CAP_DUMP" > "$OUT/.raw"
    scrubbed "$OUT/.raw" "$OUT/.scrubbed"
    head -c "$CAP_DUMP" "$OUT/.scrubbed" > "$OUT/$s.txt.new"
    rm -f "$OUT/.raw" "$OUT/.scrubbed"
    put "$s.txt"
  done
  steps=$ACK_STEPS
  export_kept && steps=$ACK_STEPS_KEPT
  printf '%s\n' "$req" > "$OUT/token.new"
  if ! put token; then
    clear_out
    setprop sys.lumen.report.done "$req none"
    return
  fi
  setprop sys.lumen.report.done "$req ok"

  # the app reads the files, then acknowledges; they never stay longer than ACK_STEPS (ACK_STEPS_KEPT with kept starts)
  n=0
  while [ "$n" -lt "$steps" ]; do
    [ "$(getprop sys.lumen.report.ack)" = "$req" ] && break
    [ "$(getprop sys.lumen.report.req)" = "$req" ] || break
    sleep 0.25
    n=$((n + 1))
  done
  clear_out
}

# ============================================================================================================ keep
# The persistent log of this start and the 5 before it: lumen_report.sh keep, service lumen_logkeep of
# lumen_report.rc, started at post-fs-data and restarted by init whenever it ends. The logcat ring of these images
# (256 KiB compressed, Android 14 logd ignores its size props) holds about a minute next to the vendor's flood
# (Motion_det_ctl, FaceCutout, GM_DISP) and the previous start's log is not readable, so a report lost the first
# minutes of a start and the moments before a freeze or a power cut. Here, under LK (0711; every start's folder 0700):
#   bNNNNNN/info.txt          start number, kernel boot id, wall time, build; later the boot reason of the next start
#   bNNNNNN/log.NNNNNN.txt    logcat main, system, events, crash, radio (-D -v threadtime -v uid, the report's format)
#   bNNNNNN/imp.NNNNNN.txt    the important lines of the same stream (crash buffer, E/F, system tags IMP): small, so
#                             a report can take them for every start
#   bNNNNNN/kernel.NNNNNN.txt dmesg -w (the kernel ring from the start of this boot on)
#   bNNNNNN/snap.NNNNNN.txt   dumpsys SNAP_SERVICES and the SNAP_PROCESSES largest processes at SNAP_FIRST_S after boot completed, then every SNAP_S
#   bNNNNNN/anr.NNNNNN.txt    the stacks of system_server at the moment when an app of the image did not answer (anr_trace)
#   bNNNNNN/pstore/           pstore / last_kmsg read at the NEXT start (the kernel's own record of a hard stop)
#   ends.txt                  "<kernel boot id> <word>" for every start before this one, how it ended (lk_end), for the report app
# Every line is scrubbed when written (SCRUB_LIB). After the first OPEN_MIN minutes of a start, a tag that is not
# important keeps at most TAG_CAP lines a minute (the rest is one counted line), so the vendor flood can neither fill the budget nor push out our lines. A chunk ends
# at CHUNK_LOG / CHUNK_SMALL bytes and is gzipped once finished (written whole, synced, then renamed); the open chunk
# is synced every SYNC_S seconds, so a power cut loses at most those last seconds.
# Each stream is one logcat / dmesg -w for the whole start, read by a relay awk that matches nothing and hands every
# line to a writer awk; a writer ends after ROTATE_LINES lines and the next one goes on from its saved state, because
# a long-lived awk that matches would grow without end (the leak at the top of this file). The guard checks the
# resident memory of every relay and writer each round and restarts a stream over RSS_K (one lumen-logkeep line).
# Budget (budget.txt): CAP_MAX_K at most, PCT % of what /data has free plus what these logs hold (PCT_LIVE and at most
# CAP_LIVE_K on Lumen OS Live, whose data is small), half of that on a low-RAM unit, and never so much that /data keeps
# less than FLOOR_K free. Over it, chunks go in this order: the middle of an older start's log, the middle of this
# start's log, the middle of an older start's other streams, whole older starts (oldest first), the middle of this
# start's other streams; the first HEAD_CHUNKS and last TAIL_CHUNKS chunks of this start always stay.
# persist.lumen.logkeep=off: nothing is kept.
LK=$R/data/misc/lumen_logs
KEEP_BOOTS=6
CHUNK_LOG=${LUMEN_LOGKEEP_CHUNK:-4194304}
CHUNK_SMALL=${LUMEN_LOGKEEP_CHUNK_SMALL:-1048576}
HEAD_CHUNKS=2
TAIL_CHUNKS=2
TAG_CAP=${LUMEN_LOGKEEP_TAG_CAP:-600}
# the first minutes of a start are kept whole (the boot itself is a burst of every tag)
OPEN_MIN=3
CAP_MAX_K=5242880
PCT=10
PCT_LIVE=5
CAP_LIVE_K=1048576
LOWRAM_K=2621440
FLOOR_K=1048576
MIN_K=16384
SYNC_S=${LUMEN_LOGKEEP_SYNC_S:-2}
HOUSE_S=${LUMEN_LOGKEEP_HOUSE_S:-60}
SNAP_FIRST_S=${LUMEN_LOGKEEP_SNAP_FIRST_S:-60}
SNAP_S=900
SNAP_S_LOWRAM=1800
SNAP_CAP=262144
SNAP_SERVICES="hdmi_control audio power input"
SNAP_PROCESSES=40
PSTORE_CAP=2097152
# a kernel log in memory with more than this share of odd bytes (percent) has been without power for a moment: an intact one has 0.3 at most, a
# broken one 20 and more. Android fell silent when its last line is this much older than that of the kernel
ODD_PCT=5
SILENT_S=60
ANR_MAX=3
ANR_CAP=1048576
LOGCAT_ARGS="-b main,system,events,crash,radio -D -v threadtime -v uid"
# the awk leak (top of this file): a writer awk lives for ROTATE_LINES lines, then the relay starts the next one; the
# guard restarts a stream whose relay or writer still gets over RSS_K kB resident (RSS_K_LOWRAM on a low-RAM unit)
SELF=$0
ROTATE_LINES=${LUMEN_LOGKEEP_ROTATE:-10000}
RSS_K=${LUMEN_LOGKEEP_RSS_K:-32768}
RSS_K_LOWRAM=16384
PROC=${LUMEN_LOGKEEP_PROC:-/proc}
# never capped, and copied to imp: crashes, the system's life cycle, power, HDMI-CEC, sound, input, updates, ours
IMP='^(AndroidRuntime|DEBUG|libc|crash_dump(32|64)?|tombstoned|Watchdog|SystemServer|Zygote|zygote(64)?|ActivityManager|ActivityTaskManager|PowerManagerService|ShutdownThread|BootReceiver|bootstat|lowmemorykiller|lmkd|init|vold|HDMI|Hdmi[A-Za-z]*|CEC[A-Za-z]*|AudioService|InputDispatcher|update_engine|UpdateEngine|gsid|apexd|[Ll]umen.*|Z9x.*|Hb[A-Z].*|X50.*|am_[a-z_]+|boot_progress_[a-z_]+|power_[a-z_]+|screen_toggled|sysui_[a-z_]+|wm_on_[a-z_]+|input_focus|[Tt]hermal.*)$'

# the writer: stdin (logcat or dmesg) into dir/<stream>.NNNNNN.txt (+ dir/imp.NNNNNN.txt), scrubbed, capped per tag,
# every line flushed; -v dir stream chunk ichunk n0 i0 cap open (minutes without the cap: the boot) after (kernel:
# drop lines up to this time) imp (regex) state gen. It reads its lines from the relay (RELAY_AWK) and lives for
# ROTATE_LINES lines: on the relay's NEXT_LINE it saves its state (chunk numbers and sizes, the minute, the tag
# counts of that minute, the buffer) into the file state and ends, and the next writer (gen 2, 3, ...) goes on from
# that state, so the files are the ones a single writer would write. Without a state (lost) a later writer starts a
# chunk after the newest one on disk. Lines are parsed with substr/index (hdr: the threadtime header
# /^[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]\.[0-9]+ +[^ ]+ +[0-9]+ +[0-9]+ [VDIWEFSA] /, khdr:
# /^\[ *[0-9]+\.[0-9]+\]/), and the IMP match runs once per tag (IMPC, cleared at IMPC_MAX tags).
WRITER_AWK='
function next_chunk() {
  if (cur != "") close(cur)
  n++; cur = sprintf("%s/%s.%06d.txt", dir, stream, n); bytes = 0
}
function next_imp() {
  if (icur != "") close(icur)
  ni++; icur = sprintf("%s/imp.%06d.txt", dir, ni); ibytes = 0
}
function put(line) {
  if (cur == "" || bytes >= chunk) next_chunk()
  print line >> cur; fflush(cur); bytes += length(line) + 1
}
function put_imp(line) {
  if (icur == "" || ibytes >= ichunk) next_imp()
  print line >> icur; fflush(icur); ibytes += length(line) + 1
}
function capped(   t, m) {
  for (t in drop) {
    if (stream == "log") m = (last != "" ? last : "01-01 00:00:00.000") "  root     0     0 W lumen-logkeep: " t ": " drop[t] " more lines in that minute left out (over " cap ")"
    else m = "[lumen-logkeep] " t ": " drop[t] " more lines in that minute left out (over " cap ")"
    put(m)
    if (stream == "log") put_imp(m)
    delete drop[t]
  }
  for (t in cnt) delete cnt[t]
}
function run(s, p, set,   c) {
  while ((c = substr(s, p, 1)) != "" && index(set, c)) p++
  return p
}
function hdr(s,   p, q, c, k) {
  for (p = 1; p <= 15; p++) {
    c = substr(s, p, 1); k = substr("dd-dd dd:dd:dd.", p, 1)
    if (k == "d") { if (c == "" || !index(DIG, c)) return 0 } else if (c != k) return 0
  }
  if ((q = run(s, 16, DIG)) == 16) return 0
  if ((p = run(s, q, " ")) == q) return 0
  q = p
  while ((c = substr(s, q, 1)) != "" && c != " ") q++
  if (q == p) return 0
  if ((p = run(s, q, " ")) == q) return 0
  if ((q = run(s, p, DIG)) == p) return 0
  if ((p = run(s, q, " ")) == q) return 0
  if ((q = run(s, p, DIG)) == p) return 0
  c = substr(s, q + 1, 1)
  if (substr(s, q, 1) != " " || c == "" || !index("VDIWEFSA", c) || substr(s, q + 2, 1) != " ") return 0
  return q + 2
}
function khdr(s,   p, q) {
  if (substr(s, 1, 1) != "[") return 0
  p = run(s, 2, " ")
  if ((q = run(s, p, DIG)) == p || substr(s, q, 1) != ".") return 0
  p = q + 1
  if ((q = run(s, p, DIG)) == p || substr(s, q, 1) != "]") return 0
  return q
}
function cut(s,   k, i, m) {
  m = 0
  for (k = 1; k <= 4; k++) if ((i = index(s, substr(" :[(", k, 1))) > 0 && (m == 0 || i < m)) m = i
  return m ? substr(s, 1, m - 1) : s
}
function isimp(t) {
  if (!(t in IMPC)) {
    if (++nimpc > IMPC_MAX) { split("", IMPC); nimpc = 1 }
    IMPC[t] = (t ~ imp) ? 1 : 0
  }
  return IMPC[t]
}
function seen(f,   r, x) { r = (getline x < f); close(f); return r >= 0 }
function newest(st, k) {
  while (seen(sprintf("%s/%s.%06d.txt", dir, st, k + 1)) || seen(sprintf("%s/%s.%06d.txt.gz", dir, st, k + 1))) k++
  return k
}
# an app of the image did not answer: "am_anr  : [0,<pid>,<process>,...". Its stacks are in the DropBox, those of system_server are not (anr_trace)
function frozen(s,   a) {
  if (split(substr(s, index(s, "[")), a, ",") < 3 || (index(a[3], "org.lumen.") != 1 && index(a[3], "com.android.") != 1)) return
  system("sh \047" self "\047 anr \047" dir "\047 > /dev/null 2>&1 &")
}
function save(   t, co, ci) {
  co = cur != "" ? 1 : 0; ci = icur != "" ? 1 : 0
  printf "s\034%d\034%d\034%d\034%d\034%d\034%d\034%d\034%d\034%s\034%s\034%s\n", n, bytes, co, ni, ibytes, ci, win, wins, buf, last, stamp > state
  for (t in cnt) printf "c\034%s\034%d\n", t, cnt[t] > state
  for (t in drop) printf "d\034%s\034%d\n", t, drop[t] > state
  close(state)
}
function load(   l, a, k, ok) {
  ok = 0
  while ((getline l < state) > 0) {
    k = split(l, a, "\034")
    if (a[1] == "s" && k == 12) {
      n = a[2] + 0; bytes = a[3] + 0; ni = a[5] + 0; ibytes = a[6] + 0; win = a[8] + 0; wins = a[9] + 0
      buf = a[10]; last = a[11]; stamp = a[12]
      cur = a[4] == 1 ? sprintf("%s/%s.%06d.txt", dir, stream, n) : ""
      icur = a[7] == 1 ? sprintf("%s/imp.%06d.txt", dir, ni) : ""
      ok = 1
    } else if (a[1] == "c" && k == 3) cnt[a[2]] = a[3] + 0
    else if (a[1] == "d" && k == 3) drop[a[2]] = a[3] + 0
  }
  close(state)
  if (!ok) { split("", cnt); split("", drop); n = newest(stream, n); ni = newest("imp", ni) }
}
BEGIN {
  scrub_init(); n = n0 + 0; ni = i0 + 0; cur = ""; icur = ""; win = -1; buf = "main"; after = after + 0; wins = 0
  DIG = "0123456789"; IMPC_MAX = 4096; NEXT_LINE = "\001lumen-logkeep next writer\001"
  if (gen + 0 > 1) load()
}
{
  line = $0; tag = ""; lvl = ""; w = win
  if (line == NEXT_LINE) { save(); rotated = 1; exit }
  if (stream == "log") {
    if (substr(line, 1, 10) == "--------- ") {
      if (substr(line, 11, 13) == "beginning of ") buf = substr(line, 24)
      else if (substr(line, 11, 10) == "switch to ") buf = substr(line, 21)
      else buf = line
      put(line); next
    }
    if ((h = hdr(line)) > 0) {
      lvl = substr(line, h - 1, 1); rest = substr(line, h + 1)
      c = index(rest, ": "); tag = c ? substr(rest, 1, c - 1) : rest
      while (substr(tag, length(tag), 1) == " ") tag = substr(tag, 1, length(tag) - 1)
      w = substr(line, 7, 2) * 60 + substr(line, 10, 2); stamp = substr(line, 1, 18)
    }
  } else if ((h = khdr(line)) > 0) {
    ts = substr(line, 2, h - 2) + 0
    if (ts <= after) next
    w = int(ts / 60); tag = substr(cut(substr(line, h + 2)), 1, 32)
  }
  if (tag == "am_anr") frozen(rest)
  if (w != win) { if (win >= 0) capped(); win = w; wins++ }
  if (stamp != "") last = stamp
  keep = buf == "crash" || (tag != "" && isimp(tag))
  if (tag != "" && !keep && wins > open && ++cnt[tag] > cap) { drop[tag]++; next }
  line = scrub(line)
  put(line)
  if (stream == "log" && (keep || lvl == "E" || lvl == "F")) put_imp(line)
}
END { if (!rotated && win >= 0) capped() }'

# the relay: stdin to the current writer, line by line (every line flushed); after rot lines it hands the writer
# NEXT_LINE, waits until it has ended and starts the next one (sh SELF writer STREAM GEN N0 I0 OPEN AFTER DIR). It
# matches no regular expression, so it does not grow, and no writer lives longer than rot lines: nothing is lost and
# nothing read twice, logcat and dmesg go on as one stream.
RELAY_AWK='
function start() { g++; cmd = "exec sh \047" self "\047 writer " stream " " g " " n0 " " i0 " " open " " after " \047" dir "\047" }
BEGIN { NEXT_LINE = "\001lumen-logkeep next writer\001"; g = 0; k = 0; start() }
{
  if (k >= rot) { print NEXT_LINE | cmd; close(cmd); start(); k = 0 }
  print | cmd; fflush(cmd); k++
}
END { close(cmd) }'

# eviction order: "<bytes> <path>" of every kept file in, "<class> <start> <index> <bytes> <path>" out (class 1 goes
# first); -v cur (this start's folder) head tail. The head and tail chunks and info.txt of this start never appear.
EVICT_AWK='
{
  p = $2; k = split(p, a, "/")
  if (a[k] == "pstore" || p ~ /\/export\//) next
  if (a[k - 1] == "pstore") { b = a[k - 2]; st = "pstore"; ix = "000000" }
  else { b = a[k - 1]; st = a[k]; sub(/\..*$/, "", st); ix = a[k]; sub(/^[^.]*\./, "", ix); sub(/\..*$/, "", ix) }
  if (st == "info" || st == "budget") ix = "999999"
  N++; S[N] = $1; P[N] = p; B[N] = b; T[N] = st; I[N] = ix
  if (st == "log" || st == "imp" || st == "kernel" || st == "snap") pos[N] = ++cnt[b SUBSEP st]
}
END {
  cb = cur; sub(/^.*\//, "", cb)
  for (i = 1; i <= N; i++) {
    mid = (i in pos) && pos[i] > head && pos[i] <= cnt[B[i] SUBSEP T[i]] - tail
    old = B[i] != cb
    if (T[i] == "log" && mid) c = old ? 1 : 2
    else if (old && mid) c = 3
    else if (old) c = 4
    else if (mid) c = 5
    else continue
    printf "%d %s %s %d %s\n", c, B[i], I[i], S[i], P[i]
  }
}'

lk_num() { awk -v s="$1" 'BEGIN { sub(/^.*\//, "", s); sub(/^[a-z]*\.?/, "", s); sub(/\..*$/, "", s); print s + 0 }'; }
lk_starts() { ls -d "$LK"/b[0-9][0-9][0-9][0-9][0-9][0-9] 2> /dev/null; }
# the newest chunk of a stream in a start's folder (finished or open), empty when none
lk_last() { ls "$1/$2".[0-9]*.txt* 2> /dev/null | tail -n 1; }
lk_last_line() {
  case "$1" in '') ;; *.gz) gzip -dc "$1" 2> /dev/null | tail -n 1 ;; *) tail -n 1 "$1" ;; esac
}

lk_start() {
  mkdir -p "$LK" && chown 0:0 "$LK" && chmod 0711 "$LK" || return 1
  rm -rf "$LK/export"
  bid=$(cat "$R/proc/sys/kernel/random/boot_id" 2> /dev/null)
  D=$(lk_starts | tail -n 1)
  RESUME=0
  if [ -n "$D" ] && [ -n "$bid" ] && [ "$(sed -n 's/^boot_id=//p' "$D/info.txt" 2> /dev/null)" = "$bid" ]; then
    RESUME=1
    return 0
  fi
  prev=$D
  seq=$(cat "$LK/seq" 2> /dev/null)
  case "$seq" in ''|*[!0-9]*) seq=0 ;; esac
  [ -n "$prev" ] && [ "$(lk_num "$prev")" -gt "$seq" ] && seq=$(lk_num "$prev")
  seq=$((seq + 1))
  D=$LK/b$(printf '%06d' "$seq")
  mkdir -p "$D" && chmod 0700 "$D" || return 1
  echo "$seq" > "$LK/seq"
  {
    echo "start=$seq"
    echo "boot_id=$bid"
    echo "started=$(date '+%Y-%m-%d %H:%M:%S %z')"
    echo "uptime_at_start=$(cut -d' ' -f1 "$R/proc/uptime" 2> /dev/null)"
    for p in ro.lumen.version ro.lumen.build_id ro.boot.xgimi.modelname ro.product.device ro.build.fingerprint \
        ro.gsid.image_running ro.boot.slot_suffix; do
      echo "$p=$(getprop "$p")"
    done
  } > "$D/info.txt"
  if [ -n "$prev" ]; then
    echo "end=$(lk_end "$prev")" >> "$prev/info.txt"
    lk_pstore "$prev"
  fi
  lk_ends
  # this start and the KEEP_BOOTS - 1 before it
  lk_starts | sort -r | awk -v k="$KEEP_BOOTS" 'NR > k' | while read -r old; do rm -rf "$old"; done
  return 0
}

# How the start before this one (its folder) ended, one word. The kernel keeps its log in memory, and it is there after every warm start:
#   kept     it is there: a freeze, a panic or a restart, the plug was in
#   power    it is gone, or broken as memory is after a moment without power: somebody pulled the plug
#   asleep   the same, and the last thing the kernel said was that it goes to sleep
#   silent   the same, but Android wrote nothing any more while the kernel went on (SILENT_S): it froze before the plug
#   unknown  this projector has never shown such a log (LK/.ram), so a missing one says nothing
lk_end() {
  c=
  for f in "$R"/sys/fs/pstore/console-ramoops* "$R/proc/last_kmsg"; do [ -f "$f" ] && [ -s "$f" ] && c=$f; done
  if [ -n "$c" ]; then
    : > "$LK/.ram"
    all=$(wc -c < "$c") odd=$(tr -d ' -~\n\r\t' < "$c" | wc -c)
    # nearly everything odd is a tr that cannot do this, not a broken log
    if [ $((odd * 100)) -le $((all * ODD_PCT)) ] || [ $((odd * 100)) -ge $((all * 90)) ]; then echo kept; return; fi
  elif [ ! -f "$LK/.ram" ]; then
    echo unknown
    return
  fi
  l=$(lk_last "$1" log) k=$(lk_last "$1" kernel)
  if [ -n "$k" ]; then
    case "$k" in *.gz) gzip -dc "$k" 2> /dev/null ;; *) cat "$k" ;; esac \
      | awk 'index($0, "PM: suspend entry") { s = 1 } index($0, "PM: suspend exit") { s = 0 } END { exit !s }' && { echo asleep; return; }
    if [ -n "$l" ] && [ $(($(stat -c %Y "$k") - $(stat -c %Y "$l"))) -ge "$SILENT_S" ]; then echo silent; return; fi
  fi
  echo power
}

# ends.txt, readable for the report app alone
lk_ends() {
  awk 'index($0, "boot_id=") == 1 { id = substr($0, 9) } index($0, "end=") == 1 { print id, substr($0, 5) }' "$LK"/b[0-9]*/info.txt > "$LK/ends.txt.new"
  g=$(host_gid) && chown "0:$g" "$LK/ends.txt.new" && chmod 0640 "$LK/ends.txt.new"
  mv -f "$LK/ends.txt.new" "$LK/ends.txt"
}

# the kernel's own record of the previous start (pstore console and dmesg-ramoops, last_kmsg on older kernels; the
# binary pmsg-ramoops as text through logcat -L). The record of a panic (dmesg-ramoops) stays in memory over several warm starts and belongs to the
# start that a look found it behind first (.panics: the sums of those that were there at the last look)
lk_pstore() {
  mkdir -p "$1/pstore" && chmod 0700 "$1/pstore" || return 0
  known=$(cat "$LK/.panics" 2> /dev/null)
  : > "$LK/.panics.new"
  for f in "$R"/sys/fs/pstore/* "$R/proc/last_kmsg"; do
    [ -f "$f" ] && [ -s "$f" ] || continue
    case "${f##*/}" in pmsg-*) continue ;; esac
    case "${f##*/}" in dmesg-*)
      sum=$(cksum < "$f")
      echo "$sum" >> "$LK/.panics.new"
      case "$known" in *"$sum"*) continue ;; esac
    esac
    head -c "$PSTORE_CAP" "$f" | awk "$SCRUB_AWK" > "$1/pstore/${f##*/}.txt"
  done
  mv -f "$LK/.panics.new" "$LK/.panics"
  if ls "$R"/sys/fs/pstore/pmsg-* > /dev/null 2>&1; then
    logcat -L -d -b all -D -v threadtime -v uid 2> /dev/null | tail -c "$PSTORE_CAP" | awk "$SCRUB_AWK" > "$1/pstore/logcat_pmsg.txt"
    [ -s "$1/pstore/logcat_pmsg.txt" ] || rm -f "$1/pstore/logcat_pmsg.txt"
  fi
  rmdir "$1/pstore" 2> /dev/null
  return 0
}

lk_budget() {
  free=$(df -k "$R/data" 2> /dev/null | awk 'NR == 2 { print $4 + 0 }')
  used=$(du -sk "$LK" 2> /dev/null | awk '{ print $1 + 0 }')
  mem=$(awk '/^MemTotal:/ { print $2 + 0 }' "$R/proc/meminfo" 2> /dev/null)
  LIVE=0
  [ "$(getprop ro.gsid.image_running)" = 1 ] && LIVE=1
  LOW=0
  [ "$(getprop ro.config.low_ram)" = true ] && LOW=1
  [ -n "$mem" ] && [ "$mem" -gt 0 ] && [ "$mem" -lt "$LOWRAM_K" ] && LOW=1
  CAP_K=$(awk -v free="${free:-0}" -v used="${used:-0}" -v live="$LIVE" -v low="$LOW" -v pct="$PCT" -v pctl="$PCT_LIVE" \
      -v max="$CAP_MAX_K" -v maxl="$CAP_LIVE_K" -v floor="$FLOOR_K" -v min="$MIN_K" 'BEGIN {
    pool = free + used; cap = pool * (live ? pctl : pct) / 100; m = live ? maxl : max
    if (low) m = m / 2
    if (cap > m) cap = m
    if (cap > pool - floor) cap = pool - floor
    if (cap < min) cap = min
    printf "%d\n", cap
  }')
  printf 'cap_kib=%s\nused_kib=%s\nfree_kib=%s\nmem_kib=%s\nlive=%s\nlow_ram=%s\nstarts=%s\n' "$CAP_K" "$used" \
    "$free" "$mem" "$LIVE" "$LOW" "$(lk_starts | wc -l | tr -d ' ')" > "$LK/budget.txt"
}

lk_evict() {
  used=$(du -sk "$LK" 2> /dev/null | awk '{ print $1 + 0 }')
  need=$(awk -v u="${used:-0}" -v c="$CAP_K" 'BEGIN { printf "%d\n", (u - c) * 1024 }')
  [ "$need" -gt 0 ] || return 0
  stat -c '%s %n' "$LK"/b[0-9]*/* "$LK"/b[0-9]*/pstore/* 2> /dev/null \
    | awk -v cur="$D" -v head="$HEAD_CHUNKS" -v tail="$TAIL_CHUNKS" "$EVICT_AWK" \
    | sort -k1,1n -k2,2 -k3,3 \
    | awk -v need="$need" '{ if (got >= need) exit; print $5; got += $4 }' \
    | while read -r f; do rm -f "$f"; done
  for b in $(lk_starts); do [ "$b" = "$D" ] || { rmdir "$b/pstore" 2> /dev/null; rmdir "$b" 2> /dev/null; }; done
  return 0
}

# finished chunks (every one but the newest of each stream of this start) into .gz: written whole and synced before
# the plain file goes, so a power cut leaves one of the two complete. The list of chunks is taken first and the newest
# of each stream after it: taken the other way round, a chunk a writer had just started was in the list but not yet
# the newest, and went into .gz while the writer still added to it (those lines were lost).
lk_compress() {
  lk_compress_in "$LK"/b[0-9]*/*.txt
}
lk_compress_in() {
  ol=$(lk_last "$D" log) oi=$(lk_last "$D" imp) ok=$(lk_last "$D" kernel) os=$(lk_last "$D" snap)
  nf=$#
  for f in "$@"; do
    [ -f "$f" ] || continue
    case "$f" in "$ol"|"$oi"|"$ok"|"$os"|*/info.txt) continue ;; esac
    if nice -n 19 gzip -6 -c "$f" > "$f.gz.part" 2> /dev/null; then set -- "$@" "$f"; else rm -f "$f.gz.part"; fi
  done
  shift "$nf"
  [ $# -gt 0 ] || return 0
  sync
  for f in "$@"; do mv -f "$f.gz.part" "$f.gz" && rm -f "$f"; done
  sync
}

# the open chunk of a stream of this start as OPEN, empty when none. The shell alone finds it, without ls and tail: this is asked every SYNC_S
# seconds for as long as the projector runs
lk_open() {
  set -- "$D/$1".[0-9]*.txt*
  shift $(($# - 1))
  OPEN=
  [ -e "$1" ] && OPEN=$1
}

# the open chunks to the disk: sync -d FILE (data only) where toybox has it, else everything
lk_sync() {
  if [ "$SYNCF" = 1 ]; then
    set --
    for s in log imp kernel; do
      lk_open "$s"
      [ -z "$OPEN" ] || set -- "$@" "$OPEN"
    done
    sync -d "$@" 2> /dev/null
  else
    sync
  fi
}

lk_snap() {
  f=$(lk_last "$D" snap)
  case "$f" in *.gz) f= ;; esac
  if [ -z "$f" ] || [ "$(stat -c %s "$f" 2> /dev/null || echo 0)" -ge "$CHUNK_SMALL" ]; then
    i=$(lk_num "$(lk_last "$D" snap)")
    f=$D/snap.$(printf '%06d' $((i + 1))).txt
  fi
  for s in $SNAP_SERVICES; do
    {
      echo "===== $(date '+%m-%d %H:%M:%S') uptime $(cut -d' ' -f1 "$R/proc/uptime") dumpsys $s ====="
      nice -n 10 dumpsys -t 10 "$s" 2>&1 | head -c "$SNAP_CAP"
      echo
    } | awk "$SCRUB_AWK" >> "$f"
  done
  # who holds the memory, by the kernel's own count. dumpsys meminfo reads every page table of every process for some seconds, too much
  # beside a film
  {
    echo "===== $(date '+%m-%d %H:%M:%S') uptime $(cut -d' ' -f1 "$R/proc/uptime") memory ====="
    awk "/^(MemTotal|MemFree|MemAvailable|Cached|SwapTotal|SwapFree):/" "$R/proc/meminfo"
    ps -A -o PID,RSS,NAME | sort -rn -k 2 | head -n "$SNAP_PROCESSES"
    echo
  } >> "$f"
  sync -d "$f" 2> /dev/null || sync
}

# boot completed: its time in this start's info, the boot reason in the previous start's (how that one ended)
lk_completed() {
  echo "boot_completed_uptime=$(cut -d' ' -f1 "$R/proc/uptime")" >> "$D/info.txt"
  p=$(lk_starts | awk -v d="$D" '$0 == d { print prev; exit } { prev = $0 }')
  [ -n "$p" ] || return 0
  echo "next_boot_reason=$(getprop sys.boot.reason)" >> "$p/info.txt"
  echo "next_boot_reason_last=$(getprop sys.boot.reason.last)" >> "$p/info.txt"
}

# the log writer and the kernel writer of this start: logcat / dmesg -w into a relay (RELAY_AWK) that feeds the
# writers. RESUME=1 (a restart in the same start): the cap from the first line on, logcat from the last kept line, the
# kernel log after the last kept time.
lk_wlog() {
  nl=$(lk_last "$D" log) T= O=$OPEN_MIN
  if [ "$RESUME" = 1 ]; then
    O=0
    T=$(lk_last_line "$nl" | awk '/^[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]\.[0-9]+ / { print $1 " " $2 }')
  fi
  rm -f "$LK/.wstate.log" "$LK/.wpid.log"
  if [ -n "$T" ]; then logcat $LOGCAT_ARGS -T "$T" 2> /dev/null; else logcat $LOGCAT_ARGS 2> /dev/null; fi \
    | awk -v self="$SELF" -v stream=log -v rot="$ROTATE_LINES" -v n0="$(lk_num "$nl")" \
        -v i0="$(lk_num "$(lk_last "$D" imp)")" -v open="$O" -v after=0 -v dir="$D" "$RELAY_AWK" &
  LW=$!
}
lk_wkernel() {
  nk=$(lk_last "$D" kernel) A=0 O=$OPEN_MIN
  if [ "$RESUME" = 1 ]; then
    O=0
    A=$(lk_last_line "$nk" | awk 'match($0, /^\[ *[0-9]+\.[0-9]+\]/) { print substr($0, 2, RLENGTH - 2) + 0 }')
  fi
  rm -f "$LK/.wstate.kernel" "$LK/.wpid.kernel"
  dmesg -w 2> /dev/null \
    | awk -v self="$SELF" -v stream=kernel -v rot="$ROTATE_LINES" -v n0="$(lk_num "$nk")" -v i0=0 -v open="$O" \
        -v after="${A:-0}" -v dir="$D" "$RELAY_AWK" &
  KW=$!
}

# one writer (sh lumen_report.sh writer STREAM GEN N0 I0 OPEN AFTER DIR, started by the relay): its pid in
# LK/.wpid.STREAM for the guard, then the awk itself
writer() {
  case "$1" in log) c=$CHUNK_LOG ;; kernel) c=$CHUNK_SMALL ;; *) exit 1 ;; esac
  echo "$$" > "$LK/.wpid.$1"
  exec awk -v dir="$7" -v stream="$1" -v chunk="$c" -v ichunk="$CHUNK_SMALL" -v n0="$3" -v i0="$4" -v cap="$TAG_CAP" \
    -v open="$5" -v after="$6" -v imp="$IMP" -v state="$LK/.wstate.$1" -v gen="$2" -v self="$SELF" "$SCRUB_LIB$WRITER_AWK"
}

# The stacks of system_server into DIR/anr.NNNNNN.txt (sh lumen_report.sh anr DIR, started by the writer at am_anr). An app often waits for it, and
# Android writes only the stacks of the app itself in the first ten minutes of a start (AnrHelper, SELF_ONLY_AFTER_BOOT_MS), where most of these
# freezes are. It asks as Android does later on (SIGQUIT), ANR_MAX times a start at most, one at a time.
anr_trace() {
  mkdir "$1/.anr" 2> /dev/null || exit 0
  i=$(lk_num "$(lk_last "$1" anr)") pid=$(pidof system_server)
  if [ "$i" -lt "$ANR_MAX" ] && [ -n "$pid" ]; then
    timeout 20 debuggerd -j "${pid%% *}" 2>&1 | head -c "$ANR_CAP" | awk "$SCRUB_AWK" > "$1/.anr/part"
    [ -s "$1/.anr/part" ] && mv "$1/.anr/part" "$1/anr.$(printf '%06d' $((i + 1))).txt"
  fi
  rm -rf "$1/.anr"
}

# PID's resident memory (kB) and parent from /proc: RSS and PPID, 0 and empty when it is gone
lk_proc() {
  RSS=0 PPID_=
  [ -n "$1" ] && [ -r "$PROC/$1/status" ] || return 0
  while read -r k v _; do
    case "$k" in VmRSS:) RSS=$v ;; PPid:) PPID_=$v ;; esac
  done < "$PROC/$1/status"
  case "$RSS" in ''|*[!0-9]*) RSS=0 ;; esac
}

# the guard: a relay or its writer over RSS_K (RSS_K_LOWRAM on a low-RAM unit) is ended, one line goes to the log
# and the caller starts that stream again (RESUME); returns 1 while both are within the limit
lk_guard() {  # lk_guard STREAM RELAY_PID
  lim=$RSS_K
  [ "$LOW" = 1 ] && [ "$lim" -gt "$RSS_K_LOWRAM" ] && lim=$RSS_K_LOWRAM
  wp=
  [ -f "$LK/.wpid.$1" ] && read -r wp < "$LK/.wpid.$1"
  lk_proc "$wp"
  [ "$PPID_" = "$2" ] || wp=
  top=$RSS who=writer
  [ -n "$wp" ] || top=0
  lk_proc "$2"
  [ "$RSS" -gt "$top" ] && top=$RSS who=relay
  [ "$top" -gt "$lim" ] || return 1
  log -p w -t lumen-logkeep "$1 $who at $top kB resident, over $lim kB: restarted after its last kept line" 2> /dev/null
  # no wait for the relay: sh waits for its whole pipeline, and an idle logcat or dmesg -w ends only at its next line
  kill "$2" $wp 2> /dev/null
  n=0
  while [ -n "$wp" ] && [ "$n" -lt 20 ] && kill -0 "$wp" 2> /dev/null; do sleep 0.1; n=$((n + 1)); done
  return 0
}

keep() {
  if [ "$(getprop persist.lumen.logkeep)" = off ]; then
    while :; do sleep 86400; done                    # init restarts a service that ends
  fi
  umask 077
  lk_start || exit 1
  SYNCF=0
  sync -d "$D/info.txt" 2> /dev/null && SYNCF=1
  lk_budget
  lk_wlog
  lk_wkernel
  t=0 house=$HOUSE_S snap= rounds=${LUMEN_LOGKEEP_ROUNDS:-0} r=0 SP=
  [ "$RESUME" = 1 ] && [ "$(getprop sys.boot_completed)" = 1 ] && snap=$SNAP_FIRST_S
  while :; do
    sleep "$SYNC_S"
    lk_sync
    t=$((t + SYNC_S))
    if [ "$t" -ge "$house" ]; then
      lk_compress
      lk_budget
      lk_evict
      house=$((t + HOUSE_S))
    fi
    if [ -z "$snap" ] && [ "$(getprop sys.boot_completed)" = 1 ]; then
      lk_completed
      snap=$((t + SNAP_FIRST_S))
    fi
    if [ -n "$snap" ] && [ "$t" -ge "$snap" ] && ! { [ -n "$SP" ] && kill -0 "$SP" 2> /dev/null; }; then
      lk_snap &
      SP=$!
      if [ "$LOW" = 1 ]; then snap=$((t + SNAP_S_LOWRAM)); else snap=$((t + SNAP_S)); fi
    fi
    if lk_guard log "$LW"; then RESUME=1; lk_wlog; fi
    if lk_guard kernel "$KW"; then RESUME=1; lk_wkernel; fi
    kill -0 "$LW" 2> /dev/null || break             # logcat ended (logd restarted): init starts us again
    r=$((r + 1))
    [ "$rounds" -gt 0 ] && [ "$r" -ge "$rounds" ] && break
  done
  kill "$LW" "$KW" 2> /dev/null
  lk_drain
  [ -n "$SP" ] && wait "$SP" 2> /dev/null
  lk_sync
  exit 0
}

# the writers end on their own once their relay is gone (they write what they read, then the cap lines): wait for
# them (at most 2 s), so a keeper started again goes on after their last line
lk_drain() {
  for s in log kernel; do
    wp=
    [ -f "$LK/.wpid.$s" ] && read -r wp < "$LK/.wpid.$s"
    n=0
    while [ -n "$wp" ] && [ "$n" -lt 20 ] && kill -0 "$wp" 2> /dev/null; do sleep 0.1; n=$((n + 1)); done
  done
}

# ---- halt: who keeps the data partition in use when the projector goes off (service lumen_halt of lumen_report.rc)
# init ends all services, then vold, and unmounts /data, which takes about 1.5 s. If somebody still uses /data, init tries until 6 s are over, writes some
# seconds of debug output, kills everything and tries once more: 12 s in place of 4 on X50, TITAN and T10, and that output pushes the names out of the
# memory of the kernel. init starts this one itself when the power goes off ("shutdown critical") and leaves it alone until the end. HALT_WAIT steps after
# vold it writes who holds /data, and sends those the same KILL that init sends some seconds later, so /data gets its clean end. A usual power-off says
# nothing. Its lines (tag lumen-halt) go into pmsg, which outlives a warm start: pstore/logcat_pmsg.txt of the next report.
# No personal data: names of programs, and of a path only its first folders.
HALT_STEPS=70    # of 0.2 s
HALT_WAIT=12
HALT_AGAIN=22
# never ended here: init's own helpers for this very moment, the watchdog, and the server of an update that is not merged yet
HALT_SPARED=" init ueventd apexd vdc watchdogd fsck.f2fs e2fsck "
# reads ls -l of the folders fd and the links cwd, root and exe, then the maps under the names that head writes. The expressions stand behind substr and index: see the
# leak at the top of this file
HALT_AWK='
function short(p,   a, n, i, m, s) {
  n = split(p, a, "/"); m = 5
  if (a[3] == "media") m = 3
  if (a[3] == "local") m = 4
  for (i = 2; i <= n && i <= m; i++) s = s "/" a[i]
  gsub(/[^A-Za-z0-9_.@:\/-]/, "_", s)
  return s
}
function pid(p) { sub(/^.*\/proc\//, "", p); sub(/\/.*$/, "", p); return p }
function seen(id, how, p) {
  if (id == "" || (id in got) || (p != "/data" && substr(p, 1, 6) != "/data/")) return
  got[id] = 1; print id, how, short(p)
}
substr($0, 1, 4) == "==> " { now = pid($2); next }
substr($0, 1, 1) == "/" { now = pid($0); next }
{ at = index($0, " -> /data") }
at {
  how = "open"; id = now; from = substr($0, 1, at - 1)
  if (match(from, /\/proc\/[0-9]+\/(cwd|root|exe)$/)) { id = pid(from); how = substr(from, length(from) - 2); if (how == "oot") how = "root" }
  seen(id, how, substr($0, at + 4)); next
}
{ at = index($0, " /data/") }
at && now != "" { seen(now, "mapped", substr($0, at + 1)) }'

halt_say() { log -p w -t lumen-halt "$1"; }
halt_mounted() {
  while read -r _ m _; do [ "$m" = /data ] && return 0; done < "$R/proc/mounts"
  return 1
}
# the holders, one line each, and their numbers in HELD
halt_holders() {
  HELD= n=0
  set -- $({ ls -l "$R"/proc/[0-9]*/fd "$R"/proc/[0-9]*/cwd "$R"/proc/[0-9]*/root "$R"/proc/[0-9]*/exe; head -v -n 20000 "$R"/proc/[0-9]*/maps; } 2> /dev/null | awk "$HALT_AWK")
  while [ $# -ge 3 ]; do
    c=
    read -r c 2> /dev/null < "$R/proc/$1/comm"
    if [ -n "$c" ] && [ "$1" != $$ ]; then
      HELD="$HELD $1"
      n=$((n + 1))
      [ "$n" -gt 12 ] || halt_say "/data is held by $c ($1): $2 $3"
    fi
    shift 3
  done
  while read -r d m k _; do
    case "$m" in /data) continue ;; esac
    case "$d $m" in /data/*|*" /data/"*) n=$((n + 1)); halt_say "/data is held by a mount: $k on $(echo "$m" | cut -d/ -f1-4)" ;; esac
  done < "$R/proc/mounts"
  for f in "$R"/sys/block/loop*/loop/backing_file; do
    b=
    read -r b 2> /dev/null < "$f"
    case "$b" in /data/*) n=$((n + 1)); f=${f%/loop/*}; halt_say "/data is held by ${f##*/}: $(echo "$b" | cut -d/ -f1-4)" ;; esac
  done
  [ "$n" -gt 0 ] || halt_say "/data is held by no program, mount or loop device: the kernel itself keeps it"
}
halt_end() {
  for p in $HELD; do
    c=
    read -r c 2> /dev/null < "$R/proc/$p/comm"
    case "$HALT_SPARED" in *" $c "*) continue ;; esac
    case "$c" in ''|snapuserd*) continue ;; esac
    [ "$p" -gt 1 ] && kill -9 "$p" 2> /dev/null && halt_say "ended $c ($p)"
  done
}
halt() {
  t=0 gone=0
  while [ "$t" -lt "$HALT_STEPS" ]; do
    if ! halt_mounted; then
      [ "$gone" -le "$HALT_WAIT" ] || halt_say "/data is free, $(((gone - HALT_WAIT) * 2)) tenths of a second after the first look"
      exit 0
    fi
    if [ "$gone" -gt 0 ] || ! pidof vold > /dev/null; then gone=$((gone + 1)); fi
    case "$gone" in
      "$HALT_WAIT") halt_say "/data is still in use $((HALT_WAIT * 2)) tenths of a second after vold"; halt_holders; halt_end ;;
      "$HALT_AGAIN") halt_say "/data is still in use"; halt_holders ;;
    esac
    sleep 0.2
    t=$((t + 1))
  done
  exit 0
}

[ "${1:-}" = halt ] && halt
[ "${1:-}" = keep ] && keep
[ "${1:-}" = writer ] && { shift; writer "$@"; }
[ "${1:-}" = anr ] && { umask 077; anr_trace "$2"; exit 0; }

req=$(getprop sys.lumen.report.req)
valid "$req" || exit 0
# this request has its answer: init only looks for a newer one (lumen_report.rc)
case "$(getprop sys.lumen.report.done)" in "$req "*) exit 0 ;; esac
while :; do
  serve
  next=$(getprop sys.lumen.report.req)
  [ "$next" != "$req" ] && valid "$next" || break
  req=$next
done
exit 0
