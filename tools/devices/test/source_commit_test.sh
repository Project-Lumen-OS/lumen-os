#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# source_commit_test.sh: the public commit an image is built from (2026-12-16). build-logic/image/props.py writes
# ro.lumen.source_commit right after ro.lumen.build_id when the build has LUMEN_SOURCE_COMMIT (both ways a model writes
# its props: apply/check edits and a props.tsv recipe), nothing without it, refuses a value that is no full commit id
# and a prop file that names it; tools/release/source_gate.sh lets a release out only with source_commit in its
# BUILD_INFO.txt, the commit on main of the public repository and nothing held back, and writes the public BUILD_INFO.
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
P=$G/build-logic/image/props.py
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
: "${T:?}"
fail=0; n=0
t() { n=$((n + 1)); if eval "$2" > "$T/out" 2>&1; then echo "ok   $1"; else echo "FAIL $1"; sed 's/^/     /' "$T/out"; fail=1; fi; }
C=0123456789abcdef0123456789abcdef01234567
cat > "$T/edits.txt" << 'EOF'
[system]
ro.build.display.id=Lumen
[product]
+ro.lumen.version=@V@
+ro.lumen.build_id=lumen-x-@V@-@BID@
+ro.lumen.other=1
EOF
printf 'ro.build.display.id=base\nro.lineage.display.version=x\n' > "$T/sys.base"; printf 'ro.product.x=1\n' > "$T/prod.base"
: > "$T/model.txt"
apply() { cp "$T/sys.base" "$T/sys"; cp "$T/prod.base" "$T/prod"
  python3 -B "$P" apply "$T/edits.txt" "$T/model.txt" "$T/sys" "$T/prod" 1.0.0 202612160000 MARK="# m"; }
check() { python3 -B "$P" check "$T/edits.txt" "$T/model.txt" "$T/sys.base" "$T/prod.base" "$T/sys" "$T/prod" 1.0.0 \
  202612160000 MARK="# m"; }
t "apply without LUMEN_SOURCE_COMMIT: no source line" "apply && ! grep -q '^ro.lumen.source_commit=' '$T/prod'"
t "apply with it: the line right after ro.lumen.build_id" \
  "LUMEN_SOURCE_COMMIT=$C apply && grep -A1 '^ro.lumen.build_id=' '$T/prod' | tail -1 | grep -qx 'ro.lumen.source_commit=$C'"
t "check with the same commit: green" "LUMEN_SOURCE_COMMIT=$C check"
t "check without it on a tree that has the line: red" "! check"
t "a short commit id stops the build" "! LUMEN_SOURCE_COMMIT=0123abc apply"
printf '[product]\n+ro.lumen.version=1\n+ro.lumen.build_id=x\n+ro.lumen.source_commit=%s\n' "$C" > "$T/bad.txt"
t "a prop file that names it stops the build" \
  "! python3 -B '$P' apply '$T/bad.txt' '$T/model.txt' '$T/sys' '$T/prod' 1.0.0 202612160000 MARK=m"
printf '*\tline\tro.lumen.version={v}\n*\tline\tro.lumen.build_id={b}\n*\tline\tro.x=1\n*\temit\twrite\t{out}\n' > "$T/props.tsv"
w() { python3 -B "$P" write "$T/props.tsv" root="$T" v=1.0.0 b=lumen-y out="$T/block"; }
t "a props.tsv block without it: as it was" "w && ! grep -q source_commit '$T/block'"
t "a props.tsv block with it: after the build id line" \
  "LUMEN_SOURCE_COMMIT=$C w && sed -n 3p '$T/block' | grep -qx 'ro.lumen.source_commit=$C'"
# the gate: a local bare repository stands for the public one
PUB=$T/pub.git; git init -q --bare "$PUB"; git init -q "$T/w"
git -C "$T/w" -c user.name=t -c user.email=t@example.com commit -q --allow-empty -m one
git -C "$T/w" push -q "$PUB" HEAD:refs/heads/main
ON=$(git -C "$T/w" rev-parse HEAD)
git -C "$T/w" -c user.name=t -c user.email=t@example.com commit -q --allow-empty -m off; OFF=$(git -C "$T/w" rev-parse HEAD)
mkdir -p "$T/kit" "$T/tree/docs/repo"
gate() { PUBLIC_GIT=$PUB SOURCE_GATE_CACHE=$T/cache bash "$G/tools/release/source_gate.sh" "$T/kit" "$T/tree"; }
info() { printf 'tag=t\nimage=system_t.img\nmkfs=%s/mkfs.erofs -b4096\n%s\n' "$T" "$1" > "$T/kit/BUILD_INFO.txt"; }
info ""; t "gate: no source_commit in BUILD_INFO -> red" "! gate"
info "source_commit=$OFF"; t "gate: a commit not on the public main -> red" "! gate"
info "source_commit=$ON"; t "gate: the public main's commit -> green" "gate | grep -qx 'SOURCE_GATE_OK $ON'"
t "gate: the public BUILD_INFO has no host path" \
  "grep -qx 'source_commit=$ON' '$T/kit/BUILD_INFO.public.txt' && ! grep -q mkfs '$T/kit/BUILD_INFO.public.txt'"
mkdir -p "$T/tree/docs/repo/hold/x"; : > "$T/tree/docs/repo/hold/x/f"
t "gate: a held file -> red" "! gate"
echo "source_commit_test: $n checks, $([ $fail = 0 ] && echo OK || echo FAIL)"
exit $fail
