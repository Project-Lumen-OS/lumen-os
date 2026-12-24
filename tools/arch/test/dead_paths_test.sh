#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# dead_paths_test.sh: tools/arch/dead_paths.sh on fixture repositories, then its mutants (each must turn a case red).
# Cases: a live caller is green; a caller of a gone script is red in shell, Python, Kotlin and after $G/; a comment,
# a Python docstring, a test folder, another variable's folder ($W/), a git-ignored input, a virtual descriptor
# (layered.py --exists) and an allowed row are green; a stale allow row is red. Ends DEAD_PATHS_TEST_OK.
set -eu
H=$(cd "$(dirname "$0")/.." && pwd)
CHK=$H/dead_paths.sh
T=$(mktemp -d "${TMPDIR:-/tmp}/dead_paths_test.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT

fixture() {  # DIR: a repository where every reference is alive
  local d=$1
  rm -rf "$d"; mkdir -p "$d/tools/x/test" "$d/tools/devices" "$d/release" "$d/build-logic/src" "$d/devices/m1"
  git -C "$d" init -q
  printf '#!/bin/sh\necho b\n' > "$d/tools/b.sh"
  printf 'X=1\n' > "$d/tools/x/data.tsv"
  cat > "$d/tools/a.sh" <<'EOF'
#!/bin/sh
# calls tools/b.sh; an old note names tools/gone_in_comment.sh
bash tools/b.sh
sh "$G/tools/b.sh"  # the repository root; tools/gone_after_hash.sh is only in this comment
cat "$W/tools/gone_in_workdir.sh"
python3 tools/devices/layered.py devices/m1/build.conf
read -r v < tools/pins/input.json
EOF
  cat > "$d/release/r.py" <<'EOF'
"""r.py: once ran tools/gone_in_doc.sh.

More text naming tools/gone_in_doc2.py.
"""
import os
G = "."
X = os.path.join(G, "tools/x/data.tsv")
# tools/gone_py_comment.py
EOF
  cat > "$d/build-logic/src/K.kt" <<'EOF'
// K.kt: tools/gone_kt_comment.sh
val f = File(root, "tools/b.sh")
val g = File(root, "$d/tools/libs_in_app_dir.sh")
EOF
  printf 'bash tools/gone_in_test.sh\n' > "$d/tools/x/test/t.sh"
  cat > "$d/tools/devices/layered.py" <<'EOF'
import sys
sys.exit(0 if sys.argv[1:] == ["--exists", "devices/m1/build.conf"] else 1)
EOF
  printf 'tools/pins/\n' > "$d/.gitignore"
  mkdir -p "$d/tools/arch"; printf '# allow\n' > "$d/tools/arch/dead_paths_allow.tsv"
  git -C "$d" add -A
}

FAILS=0
expect() {  # NAME RC PATTERN CHECKER DIR: run the checker on DIR, want exit RC and output matching PATTERN
  local name=$1 want=$2 pat=$3 chk=$4 dir=$5 rc=0 out
  out=$(bash "$chk" --root "$dir" 2>&1) || rc=$?
  if [ "$rc" = "$want" ] && printf '%s\n' "$out" | grep -qE -- "$pat"; then
    [ -n "${QUIET:-}" ] || echo "ok   $name"
  else
    [ -n "${QUIET:-}" ] || { echo "FAIL $name (exit $rc, want $want, pattern '$pat')"; printf '%s\n' "$out" | sed 's/^/     /'; }
    FAILS=$((FAILS + 1))
  fi
}
add() {  # DIR FILE LINE: append a line to a tracked file
  printf '%s\n' "$3" >> "$1/$2"; git -C "$1" add -A
}

cases() {  # CHECKER: every case, FAILS counts the red ones
  local c=$1 d=$T/repo
  fixture "$d"; expect live_tree 0 ' 0 dead, 0 allowed$' "$c" "$d"
  fixture "$d"; add "$d" tools/a.sh 'bash tools/gone.sh'
  expect shell_caller 1 '^tools/a\.sh:8: tools/gone\.sh ' "$c" "$d"
  fixture "$d"; add "$d" tools/a.sh 'sh "${GSI}/tools/gone_var.sh"'
  expect repo_variable 1 '^tools/a\.sh:8: tools/gone_var\.sh ' "$c" "$d"
  fixture "$d"; add "$d" release/r.py 'Y = open(os.path.join(G, "tools/gone.py")).read()'
  expect python_code 1 '^release/r\.py:9: tools/gone\.py ' "$c" "$d"
  fixture "$d"; add "$d" build-logic/src/K.kt 'val h = File(root, "tools/gone_kt.sh")'
  expect kotlin_code 1 '^build-logic/src/K\.kt:4: tools/gone_kt\.sh ' "$c" "$d"
  fixture "$d"; add "$d" devices/m1/run.sh 'cat devices/m1/ota.conf'
  expect not_a_descriptor 1 '^devices/m1/run\.sh:1: devices/m1/ota\.conf ' "$c" "$d"
  fixture "$d"; add "$d" tools/a.sh 'bash tools/gone_allowed.sh'
  printf 'tools/a.sh\ttools/gone_allowed.sh\tmade by the export\n' >> "$d/tools/arch/dead_paths_allow.tsv"; git -C "$d" add -A
  expect allowed 0 ' 0 dead, 1 allowed$' "$c" "$d"
  fixture "$d"; printf 'tools/a.sh\ttools/never_named.sh\told row\n' >> "$d/tools/arch/dead_paths_allow.tsv"; git -C "$d" add -A
  expect stale_allow 1 'stale row tools/a\.sh -> tools/never_named\.sh' "$c" "$d"
  fixture "$d"; printf 'tools/a.sh\ttools/x.sh\n' >> "$d/tools/arch/dead_paths_allow.tsv"; git -C "$d" add -A
  expect allow_without_why 1 'needs FILE<TAB>PATH<TAB>why' "$c" "$d"
  fixture "$d"; git -C "$d" rm -q --cached tools/b.sh
  expect untracked_is_gone 1 '^tools/a\.sh:3: tools/b\.sh ' "$c" "$d"
}

cases "$CHK"
[ "$FAILS" = 0 ] || { echo "DEAD_PATHS_TEST_RED: $FAILS case(s)"; exit 1; }

# mutants: each one breaks one rule of the checker; the cases above must catch every one
mutant() {  # NAME SED-EXPRESSION
  local m=$T/mut_$1.sh
  sed "$2" "$CHK" > "$m"
  if cmp -s "$m" "$CHK"; then echo "FAIL mutant $1: the expression changed nothing"; MRED=$((MRED + 1)); return; fi
  FAILS=0; QUIET=1 cases "$m"
  if [ "$FAILS" -gt 0 ]; then echo "ok   mutant $1 killed ($FAILS case(s) red)"; else echo "FAIL mutant $1 survived"; MRED=$((MRED + 1)); fi
}
MRED=0
mutant comments_read 's|if (line ~ /^\[ \\t\]\*#/) next|if (0) next|'
mutant docstrings_read 's|if (doc) { if (n % 2 == 1) doc = 0; next }|if (0) next|'
mutant tests_read 's#| grep -vE .(^|/)tests?/. > "$T/scan" || true#> "$T/scan" || true#'
mutant every_var_is_root 's#\^\\\$\\{?(G|GSI|REPO|ROOT|TREE)\\}?\\/#^\\$\\{?[A-Za-z_]+\\}?\\/#g'
mutant no_repo_var 's#if (hash \&\& p ~#if (0 \&\& p ~#'
mutant no_existence 's#"\$T/known" "\$T/refs" > "\$T/miss"#/dev/null "$T/refs" > "$T/miss"#'
mutant no_ignore 's#git check-ignore --no-index --stdin < "\$T/miss_paths" > "\$T/ignored" || true#true#'
mutant no_virtual 's#python3 -B tools/devices/layered.py --exists "\$p" > /dev/null 2>\&1 \&\& echo "\$p"#false#'
mutant every_conf_virtual 's#python3 -B tools/devices/layered.py --exists "\$p" > /dev/null 2>\&1 \&\& echo "\$p"#echo "$p"#'
mutant no_allow 's#!((\$1 "\\t" \$3) in a)#1#'
mutant no_stale 's#\[ "\$nd" = 0 \] \&\& \[ ! -s "\$T/stale" \]#[ "$nd" = 0 ]#'
mutant always_green 's#^\[ "\$nd" = 0 \] \&\& \[ ! -s "\$T/stale" \]$#true#'
mutant kotlin_skipped 's#grep -E .\\.(sh|py|kt|kts|gradle)\$.#grep -E "\\.(sh|py)$"#'
[ "$MRED" = 0 ] || { echo "DEAD_PATHS_TEST_RED: $MRED mutant(s) survived or did not apply"; exit 1; }
echo "DEAD_PATHS_TEST_OK"
