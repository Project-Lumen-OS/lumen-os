#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# What the logs of a problem report and the kept log of the last starts have in common (/system/etc/lumen/lumen_scrub.sh, read by lumen_report.sh and
# lumen_logkeep.sh, never started by itself): the scrub that every line passes before it is written, the place of the kept logs, and who may read them.
# scrub() takes out e-mail addresses, MAC addresses (BSSID), Wi-Fi names (ssid keys, quoted names after SSID, WifiConfiguration keys, wpa_supplicant
# id_str), passwords, keys, tokens, cookies, authorization headers, secret URL parameters and account names. The Scrubber of the app runs over everything
# again (it also knows the saved Wi-Fi names, paired device names and serials literally) and its LogcatFilter keeps only lines of the system and the
# image's own apps.
# The scrub is awk, never sed or grep: toybox 0.8.9 sed and grep crash (SIGSEGV, now and
# then) on a bracket expression over a line with non-ASCII text (an emoji, e-acute, Chinese), which cut the log at the
# first such line (Android 14); /system/bin/awk (one-true-awk) reads the same lines.
# That awk (version 20231124 on Android 14, 20240311 on Android 15) leaks on every regular expression match: its
# set_gototab() appends a transition instead of inserting it, so the table of a DFA state grows by one entry for
# nearly every character it reads and the lookups miss (each one recomputes the state). A long-running awk that
# matches every line grows by about a kilobyte a line and slows down (the logkeep writer reached 566 MB in 12 h on one
# projector, 148 MB in 6 minutes on another). Hence: the scrub runs a regular expression only when a plain index() test
# shows that it can match, the writer parses its lines with substr/index, and no awk that reads a stream lives long
# (lumen_logkeep.sh). Also never match(tolower(x), re): that awk frees the tolower() result before it computes
# RSTART from it (a use after free, upstream fix of 2023-12-24), so the first argument is always a variable.

# R is empty on the device (init gives services a clean environment); the host test sets it.
R=${LUMEN_REPORT_ROOT:-}
LK=$R/data/misc/lumen_logs
PKGS=$R/data/system/packages.list
HOSTS="org.lumen.projector org.lumen.x50.projector"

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

# the uid of the report app: its group may read the output
host_gid() {
  for p in $HOSTS; do
    re=$(printf '%s' "$p" | sed 's/\./\\./g')
    g=$(sed -n "s/^$re \([0-9][0-9]*\) .*/\1/p" "$PKGS" 2>/dev/null | head -n 1)
    [ -n "$g" ] && { echo "$g"; return 0; }
  done
  return 1
}
