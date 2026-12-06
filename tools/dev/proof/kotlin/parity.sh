#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# parity.sh CASES OUT [JOBS]: the golden comparison of a phase 9 batch (the design notes "The method"): every case
# runs the Python tool and its Kotlin port on the same input, and the two results must be equal.
#
# CASES: one case per line, tab separated: NAME <TAB> PYTHON COMMAND <TAB> KOTLIN COMMAND (# lines and empty lines are
# skipped). Each command runs in bash from the current folder with CASE (the name), SIDE (py or kt) and SIDE_OUT (an
# empty folder of its own: OUT/NAME/SIDE.files) in the environment; a command that writes files writes them there,
# with the same relative paths on both sides.
# Compared per case: the exit code, stdout, stderr and every file under SIDE_OUT (path and sha256). Equal cases leave
# one line in OUT/RESULT.tsv; a differing case keeps OUT/NAME/{py,kt}.{rc,out,err,files} and OUT/NAME/diff.txt, the
# only cases anyone reads. Exit 0 when every case is equal, 1 when one differs, 2 on a usage error.
set -u
CASES=${1:-}; OUT=${2:-}; JOBS=${3:-4}
[ -f "$CASES" ] && [ -n "$OUT" ] || { echo "usage: parity.sh CASES OUT [JOBS]" >&2; exit 2; }
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)

one() {  # NAME PYCMD KTCMD
  local n=$1 d=$OUT/$1 side cmd
  rm -rf "$d"; mkdir -p "$d"
  for side in py kt; do
    if [ "$side" = py ]; then cmd=$2; else cmd=$3; fi
    mkdir -p "$d/$side.files"
    CASE=$n SIDE=$side SIDE_OUT=$d/$side.files bash -c "$cmd" > "$d/$side.out" 2> "$d/$side.err" < /dev/null
    echo $? > "$d/$side.rc"
    (cd "$d/$side.files" && find . -type f -print0 | LC_ALL=C sort -z | xargs -0 -r sha256sum) > "$d/$side.list"
  done
  local what=
  cmp -s "$d/py.rc" "$d/kt.rc" || what="$what rc($(cat "$d/py.rc")/$(cat "$d/kt.rc"))"
  cmp -s "$d/py.out" "$d/kt.out" || what="$what stdout"
  cmp -s "$d/py.err" "$d/kt.err" || what="$what stderr"
  cmp -s "$d/py.list" "$d/kt.list" || what="$what files"
  if [ -z "$what" ]; then
    printf 'EQUAL\t%s\n' "$n" > "$d.row"
    rm -rf "$d"
  else
    { for f in rc out err list; do diff "$d/py.$f" "$d/kt.$f" > /dev/null || { echo "== $f"; diff "$d/py.$f" "$d/kt.$f" | head -40; }; done; } > "$d/diff.txt"
    printf 'DIFF\t%s\t%s\n' "$n" "${what# }" > "$d.row"
  fi
}
export -f one
export OUT
grep -v '^#' "$CASES" | grep -v '^[[:space:]]*$' | tr '\n' '\0' |
  xargs -0 -r -P "$JOBS" -I{} bash -c 'IFS=$'"'"'\t'"'"' read -r n p k <<< "$1"; one "$n" "$p" "$k"' _ {}
cat "$OUT"/*.row 2>/dev/null | LC_ALL=C sort -k2 > "$OUT/RESULT.tsv"
rm -f "$OUT"/*.row
e=$(grep -c '^EQUAL' "$OUT/RESULT.tsv"); x=$(grep -c '^DIFF' "$OUT/RESULT.tsv")
grep '^DIFF' "$OUT/RESULT.tsv"
echo "parity: $((e + x)) cases, $e equal, $x differ ($OUT/RESULT.tsv)"
[ "$x" = 0 ]
