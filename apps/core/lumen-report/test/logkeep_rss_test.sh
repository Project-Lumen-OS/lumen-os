#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Memory of the persistent log's writers (image/lumen_report.sh keep) under the awk of the images: /system/bin/awk is
# one-true-awk 20231124 (AOSP external/one-true-awk = upstream commit fbd1d5b), built here from that source. That awk
# leaks on every regular expression match (set_gototab, see the top of lumen_report.sh), so this test proves:
#  1. the awk under test leaks: one writer for a whole stream of LEAK_LINES lines gets over the low-RAM limit;
#  2. the keeper's relay and writers carry LINES lines with TAGS distinct tags: the relay and every writer stay under
#     the low-RAM limit (RSS_K_LOWRAM of the script), the writers were rotated every ROTATE_LINES lines, and every line
#     is in the log once and in order (nothing lost, nothing twice).
# bash apps/core/lumen-report/test/logkeep_rss_test.sh
#   LUMEN_LOGKEEP_RSS_LINES (300000; 2000000 for the full run), LUMEN_LOGKEEP_RSS_TAGS (50000)
#   LUMEN_TEST_AWK: a one-true-awk 20231124 binary (else built once into ${XDG_CACHE_HOME:-~/.cache}/lumen/, which needs
#   cc, curl and bison or yacc; LUMEN_TEST_BISON names one outside PATH, e.g. an AOSP prebuilts/build-tools bison)
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
SCRIPT=$HERE/image/lumen_report.sh
LINES=${LUMEN_LOGKEEP_RSS_LINES:-300000}
TAGS=${LUMEN_LOGKEEP_RSS_TAGS:-50000}
LEAK_LINES=100000
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_rss.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
: "${W:?}"
trap 'rm -rf "$W"' EXIT
fails=0 oks=0
check() { if eval "$2"; then oks=$((oks + 1)); echo "ok   $1"; else fails=$((fails + 1)); echo "FAIL $1"; fi; }
val() { sed -n "s/^$1=\${[A-Z_]*:-\([0-9]*\)}\$/\1/p; s/^$1=\([0-9]*\)\$/\1/p" "$SCRIPT" | head -n 1; }
LOW_K=$(val RSS_K_LOWRAM)
ROT=$(val ROTATE_LINES)
[ -n "$LOW_K" ] && [ -n "$ROT" ] || { echo "FAIL RSS_K_LOWRAM / ROTATE_LINES not found in $SCRIPT"; exit 1; }

# ---- the device awk
COMMIT=fbd1d5b712e27a9bb527e39ed6e9bf3b9afbb1df
SUMS="6b6babb3961f655c314e074e88a350f0a698ac88262481168481386fac6cacc2  awk.h
452c57bb2c797ab4acb6972048e883db47e9c52268dc17c984374823ed73e079  awkgram.y
90c2cfee1fab3c8ebd50721d045599e0ff52e87957e2605f7285bac86a5de848  b.c
67136cd694cc3ad95c0128cc75cc14d9d6b1e1e16d1e02fc75d9a384692308e1  lex.c
9da9f8a4f11df372cf640cd56575ca658e20eb7b09c2bc1b45ff1ae0abbf9abf  lib.c
4c0033c0d7d06dc94702ae254955be375109830201b5af91ad5bd98f6935145f  main.c
f74dada43c14a559ade42374438fc4512f831d23266c4da01ac2a78fc18748e9  maketab.c
7fc9b7167d908bdd52bdb3dae87e734047abce639e44c91a8c80776b00c79ce8  parse.c
421eee9988679155f58c6d6c8ae2c78a61b083d3b1dfed09bf5a7f3143bcfd05  proto.h
836e8dda1643d7e35a8c0909d100708d428dcbeda0dea78168fc0c054fcc183c  run.c
1ec47d18fc9da63f19e8d2416884b7ec61e512fc310e5ef1bd4e0c10356e5f41  tran.c"
sha256() { if command -v sha256sum > /dev/null 2>&1; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }
build_awk() {
  C=${XDG_CACHE_HOME:-$HOME/.cache}/lumen/one-true-awk-${COMMIT:0:7}
  [ -x "$C/a.out" ] && "$C/a.out" --version 2> /dev/null | grep -q 20231124 && { AWK=$C/a.out; return 0; }
  Y=${LUMEN_TEST_BISON:-}
  [ -n "$Y" ] || Y=$(command -v bison || command -v byacc || command -v yacc) || { echo "FAIL no bison or yacc to build the device awk (LUMEN_TEST_BISON, or LUMEN_TEST_AWK)"; exit 1; }
  command -v cc > /dev/null || { echo "FAIL no cc to build the device awk (or set LUMEN_TEST_AWK)"; exit 1; }
  rm -rf "$C.part" && mkdir -p "$C.part" || exit 1
  for i in 1 2 3 4 5; do
    curl -fsSL "https://github.com/onetrueawk/awk/archive/$COMMIT.tar.gz" -o "$C.part/src.tgz" && break
    sleep $((i * 3))
  done
  tar -xzf "$C.part/src.tgz" -C "$C.part" || { echo "FAIL cannot fetch the awk source $COMMIT"; exit 1; }
  S=$C.part/awk-$COMMIT
  (cd "$S" && echo "$SUMS" | sha256 -c - > /dev/null) || { echo "FAIL the awk source is not commit $COMMIT"; exit 1; }
  case "$Y" in *bison) YF="-d -y" ;; *) YF="-d" ;; esac
  (cd "$S" && "$Y" $YF awkgram.y && { [ -f awkgram.tab.c ] || { mv y.tab.c awkgram.tab.c && mv y.tab.h awkgram.tab.h; }; } \
    && cc -O2 -o maketab maketab.c && ./maketab awkgram.tab.h > proctab.c \
    && cc -O2 -w -o a.out awkgram.tab.c b.c main.c parse.c proctab.c tran.c lib.c run.c lex.c -lm) > "$C.part/build.log" 2>&1 \
    || { echo "FAIL the awk build:"; tail -5 "$C.part/build.log"; exit 1; }
  rm -rf "$C" && mkdir -p "$C" && cp "$S/a.out" "$C/a.out" && rm -rf "$C.part"
  AWK=$C/a.out
}
if [ -n "${LUMEN_TEST_AWK:-}" ]; then AWK=$LUMEN_TEST_AWK; else build_awk; fi
"$AWK" --version 2> /dev/null | grep -q 20231124 || { echo "FAIL $AWK is not one-true-awk 20231124"; exit 1; }
echo "awk under test: $AWK ($("$AWK" --version))"

# ---- the stream: logcat threadtime lines, TAGS tags, every line ends with its number; a third carry something the
# scrub rewrites (mail, MAC, Wi-Fi name, password, URL token, account)
gen() {  # gen LINES
  python3 - "$1" "$TAGS" << 'EOF'
import random, sys
n, ntags = int(sys.argv[1]), int(sys.argv[2])
rnd = random.Random(7)
words = ["frame", "state", "ssid", "token", "key", "password", "auth", "session", "cookie", "account", "id_str=", "mac",
         "psk", "level", "value", "update", "Motion", "GM_DISP", "\u00e9t\u00e9", "\u4e2d\u6587", "\U0001F600"]
out = sys.stdout
buf = []
for i in range(n):
    t = i // 200
    w = " ".join(rnd.choice(words) for _ in range(rnd.randrange(2, 9)))
    r = rnd.randrange(18)
    x = ""
    if r == 0: x = " mail user%d@example%d.org" % (rnd.randrange(1000), rnd.randrange(50))
    elif r == 1: x = " bssid %02x:%02x:%02x:%02x:%02x:%02x" % tuple(rnd.randrange(256) for _ in range(6))
    elif r == 2: x = ' SSID "Home%d" password=pw%d' % (rnd.randrange(100), rnd.randrange(100000))
    elif r == 3: x = " url https://x.example/a?token=%x&b=1" % rnd.getrandbits(64)
    elif r == 4: x = ' "net%d"-WPA_PSK' % rnd.randrange(1000)
    elif r == 5: x = " Account {name=a%d, type=g}" % rnd.randrange(1000)
    pid = rnd.randrange(100, 32000)
    buf.append("11-28 %02d:%02d:%02d.%03d %5d %5d %5d %s Tag%05d: %s%s n%d\n" % (10 + t // 3600 % 14, t // 60 % 60, t % 60,
               i % 1000, rnd.randrange(1000, 11000), pid, pid + 1, "VDIWEF"[rnd.randrange(6)], rnd.randrange(ntags), w, x, i))
    if len(buf) >= 5000:
        out.write("".join(buf)); buf = []
out.write("".join(buf))
EOF
}

# run ROT LINES: the relay of SCRIPT on the stream with the device awk; peak RSS (kB) of the relay and of any writer
run() {
  rot=$1 n=$2
  R=$W/r$rot; D=$R/data/misc/lumen_logs/b000001; rm -rf "$R"; mkdir -p "$D" "$W/bin"
  printf '#!/bin/sh\necho $$ >> "%s/writers.%s"\nexec "%s" "$@"\n' "$W" "$rot" "$AWK" > "$W/bin/awk"; chmod +x "$W/bin/awk"
  : > "$W/writers.$rot"
  RELAY=$("$AWK" '/^RELAY_AWK=/ { f = 1; sub(/^RELAY_AWK=\047/, "") } f { if (/\047$/) { sub(/\047$/, ""); print; exit } print }' "$SCRIPT")
  gen "$n" > "$W/in"
  PATH="$W/bin:$PATH" LUMEN_REPORT_ROOT=$R LUMEN_LOGKEEP_TAG_CAP=1000000000 \
    "$AWK" -v self="$SCRIPT" -v stream=log -v rot="$rot" -v n0=0 -v i0=0 -v open=3 -v after=0 -v dir="$D" "$RELAY" < "$W/in" &
  P=$! RELAY_PEAK=0 WRITER_PEAK=0
  while kill -0 "$P" 2> /dev/null; do
    r=$(ps -o rss= -p "$P" 2> /dev/null | tr -d ' '); [ -n "$r" ] && [ "$r" -gt "$RELAY_PEAK" ] && RELAY_PEAK=$r
    wp=$(tail -n 1 "$W/writers.$rot")
    [ -n "$wp" ] && r=$(ps -o rss= -p "$wp" 2> /dev/null | tr -d ' ') && [ -n "$r" ] && [ "$r" -gt "$WRITER_PEAK" ] && WRITER_PEAK=$r
    sleep 0.2
  done
  wait "$P"
  WRITERS=$(wc -l < "$W/writers.$rot" | tr -d ' ')
  cat "$D"/log.*.txt > "$W/out.$rot"
}

run 1000000000 "$LEAK_LINES"
echo "one writer, $LEAK_LINES lines: writer peak ${WRITER_PEAK} kB"
check "the awk under test leaks: one writer over $LOW_K kB" '[ "$WRITER_PEAK" -gt "$LOW_K" ]'

s=$(date +%s)
run "$ROT" "$LINES"
echo "relay + writers, $LINES lines, $TAGS tags, a writer every $ROT lines: relay peak $RELAY_PEAK kB, writer peak $WRITER_PEAK kB, $WRITERS writers, $(( $(date +%s) - s )) s"
check "relay under $LOW_K kB" '[ "$RELAY_PEAK" -gt 0 ] && [ "$RELAY_PEAK" -lt "$LOW_K" ]'
check "every writer under $LOW_K kB" '[ "$WRITER_PEAK" -gt 0 ] && [ "$WRITER_PEAK" -lt "$LOW_K" ]'
check "a new writer every $ROT lines" '[ "$WRITERS" = $(( (LINES + ROT - 1) / ROT )) ]'
in_order() {  # every line of out ends with n<line number - 1>, and there are LINES of them
  [ "$("$AWK" -v want="$LINES" '{ if ($NF != "n" (NR - 1)) { print "line " NR ": " $0; exit } } END { if (NR != want) print "lines " NR }' "$1")" = "" ]
}
check "every line once, in order" 'in_order "$W/out.$ROT"'
check "scrubbed" '! grep -q -E "password=pw|@example|token=[0-9a-f]|\"net[0-9]+\"" "$W/out.$ROT" && grep -q "password=<secret>" "$W/out.$ROT"'

# a quiet source: each line is in its chunk at once (the relay flushes every line to the writer)
R=$W/rq; D=$R/data/misc/lumen_logs/b000001; mkdir -p "$D"
mkfifo "$W/fifo"
PATH="$W/bin:$PATH" LUMEN_REPORT_ROOT=$R \
  "$AWK" -v self="$SCRIPT" -v stream=log -v rot="$ROT" -v n0=0 -v i0=0 -v open=3 -v after=0 -v dir="$D" "$RELAY" < "$W/fifo" &
P=$!
exec 3> "$W/fifo"
echo "11-28 10:00:00.001  1000     1     1 I Quiet: the only line" >&3
for i in $(seq 1 50); do grep -q "Quiet: the only line" "$D"/log.000001.txt 2> /dev/null && break; sleep 0.1; done
check "a line of a quiet source is in its chunk at once" 'grep -q "Quiet: the only line" "$D"/log.000001.txt 2> /dev/null'
exec 3>&-
wait "$P"

echo "logkeep rss tests passed=$oks failed=$fails"
[ "$fails" = 0 ]
