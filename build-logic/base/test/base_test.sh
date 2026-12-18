#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# base_test.sh: the one base build (build-logic/base/base.sh, overlay.sh) and its model data ([base] tables).
#   bash build-logic/base/test/base_test.sh
# 1. every model's [base] table is typed (layered.py --typed) and names patch sets that exist, each patch relative to
#    the tree root; bad tables (unknown key, bad value, missing key, patches with out=tree) are refused
# 2. plan of every base build equals the expected product, environment, make line, attempts and patched files
# 3. overlay.sh on a scratch tree: sets in order, a file two sets patch, the sha256 list, refusals, SRC untouched
# 4. inside (the container part) with a fake build/envsetup.sh: environment at make time, retry rule, exit codes
set -eu
G=$(cd "$(dirname "$0")/../../.." && pwd)
T=$(mktemp -d "${TMPDIR:-/tmp}/base_test.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT
n=0 fails=0
ok() { n=$((n + 1)); echo "ok   $1"; }
bad() { n=$((n + 1)); fails=$((fails + 1)); echo "FAIL $1"; }
check() { if eval "$2" > "$T/out" 2>&1; then ok "$1"; else bad "$1"; sed 's/^/     /' "$T/out" | tail -8; fi; }
refuse() { if eval "$2" > "$T/out" 2>&1; then bad "$1 (not refused)"; elif grep -q -- "$3" "$T/out"; then ok "$1"; else bad "$1 (wrong error)"; tail -3 "$T/out"; fi; }
B=$G/build-logic/base/base.sh

# ---- 1. data
for m in $(cd "$G/devices" && ls); do
  python3 -B "$G/tools/devices/layered.py" --exists "$G/devices/$m/base.conf" || continue
  check "typed [base] of $m" "python3 -B '$G/tools/devices/layered.py' --typed '$G/devices/$m/base.conf'"
  for s in $(python3 -B "$G/tools/devices/layered.py" --typed "$G/devices/$m/base.conf" | sed -n 's/^\(lib_\)\{0,1\}patches=//p' | tr ' ' '\n' | sort -u); do
    check "$m: lineage/patches/$s has patches" "ls '$G/lineage/patches/$s/'*.patch"
  done
done
for d in "$G"/lineage/bases/*/; do
  m=lineage/bases/$(basename "$d")
  check "typed [base] of $m" "python3 -B '$G/tools/devices/layered.py' --typed '$G/$m/base.conf'"
  for s in $(python3 -B "$G/tools/devices/layered.py" --typed "$G/$m/base.conf" | sed -n 's/^\(lib_\)\{0,1\}patches=//p' | tr ' ' '\n' | sort -u); do
    check "$m: lineage/patches/$s has patches" "ls '$G/lineage/patches/$s/'*.patch"
  done
done
for p in "$G"/lineage/patches/*/*.patch; do
  case $p in */dsu/*|*/wifi/*|*/hdmi/*) ;; *)
    check "root-relative ${p#"$G"/lineage/patches/}" \
      "! grep -E '^\+\+\+ b/' '$p' | sed 's#^+++ b/##' | grep -v -E '^(frameworks|packages|system|hardware|bionic|art|build|external)/'" ;;
  esac
done
D=$T/data; mkdir -p "$D/devices/t0001" "$D/tools/devices"; cp "$G/tools/devices/layered.py" "$D/tools/devices/"
base_table() {   # a scratch model with the given [base] lines
  printf '[base]\n%s\n' "$1" > "$D/devices/t0001/model.toml"
}
GOOD="product = 'gsi_tv_arm'
targets = 'systemimage'
patches = 'sf'
dexpreopt = 'none'
uffd_gc = ''
out = 'separate'
attempts = '2'
jobs = '3'"
base_table "$GOOD"
check "typed scratch table" "python3 -B '$D/tools/devices/layered.py' --typed '$D/devices/t0001/base.conf' | grep -qx 'lib_jobs=3'"
base_table "$GOOD
color = 'red'"
refuse "unknown key refused" "python3 -B '$D/tools/devices/layered.py' --typed '$D/devices/t0001/base.conf'" "unknown key color"
base_table "$(printf '%s\n' "$GOOD" | sed "s/^attempts = .*/attempts = '0'/")"
refuse "bad count refused" "python3 -B '$D/tools/devices/layered.py' --typed '$D/devices/t0001/base.conf'" "attempts=0 is not"
base_table "$(printf '%s\n' "$GOOD" | sed "s/^uffd_gc = .*/uffd_gc = 'yes'/")"
refuse "bad uffd_gc refused" "python3 -B '$D/tools/devices/layered.py' --typed '$D/devices/t0001/base.conf'" "uffd_gc=yes is not"
base_table "$(printf '%s\n' "$GOOD" | sed "/^product = /d")"
refuse "missing product refused" "python3 -B '$D/tools/devices/layered.py' --typed '$D/devices/t0001/base.conf'" "no product"
refuse "a kind without types refused" "python3 -B '$G/tools/devices/layered.py' --typed '$G/devices/g0058/build.conf'" "not a typed kind"

# ---- 2. plans (HOME and LINEAGE fixed; the repository path printed as <repo>)
plan() { HOME=/h LINEAGE=/L JOBS= BASE_OUT= BASE_MEM= bash "$B" plan "$@" | sed "s#$G#<repo>#g" | grep -v -E '^(patch|file|docker) '; }
P6="kernel-compat sf tvinput input bt-sbc48k bt settings"
want() { printf '%s\n' "$@" > "$T/want"; }
want "base g0082 system" "product gsi_tv_arm64" \
  "env WITH_DEXPREOPT=true WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY=true SKIP_ABI_CHECKS=true ALLOW_MISSING_DEPENDENCIES=true" \
  "make m -j12 systemimage" "attempts 10"
check "plan g0082 system" "plan g0082 system | diff '$T/want' -"
want "base g0082 lib" "product gsi_tv_arm64" "env OUT_DIR=/out PYTHONDONTWRITEBYTECODE=1 SKIP_ABI_CHECKS=true ALLOW_MISSING_DEPENDENCIES=true" \
  "make m -j12 libandroid_servers" "attempts 1"
check "plan g0082 lib" "plan g0082 lib | diff '$T/want' -"
E6="env OUT_DIR=/out PYTHONDONTWRITEBYTECODE=1 WITH_DEXPREOPT=true WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY=true SKIP_ABI_CHECKS=true ALLOW_MISSING_DEPENDENCIES=true"
want "base g0058 system" "product gsi_tv_arm" "$E6 OVERRIDE_ENABLE_UFFD_GC=false" "make m -j12 systemimage" "attempts 10"
check "plan g0058 system" "plan g0058 system | diff '$T/want' -"
want "base g0058 lib" "product gsi_tv_arm" "$E6 OVERRIDE_ENABLE_UFFD_GC=false" "make m -j4 surfaceflinger" "attempts 1"
check "plan g0058 lib" "plan g0058 lib | diff '$T/want' -"
want "base g0155 system" "product gsi_tv_arm" "$E6 OVERRIDE_ENABLE_UFFD_GC=true" "make m -j18 systemimage apksigner" "attempts 6"
check "plan g0155 system" "plan g0155 system | diff '$T/want' -"
refuse "no lib build of g0155" "bash '$B' plan g0155 lib" "has no lib build"
# the shared bases of lineage/bases (a TABLE folder): the arm64 base of every arm64 model, its patch sets in order
check "plan lineage/bases/arm64" "HOME=/h bash '$B' plan lineage/bases/arm64 | grep -qx 'product gsi_tv_arm64'"
check "patch sets in order (arm64)" "[ \"\$(HOME=/h bash '$B' plan lineage/bases/arm64 | sed -n 's#^patch \\([^/]*\\)/.*#\\1#p' | uniq | tr '\\n' ' ')\" = 'tvinput codec2 hdmi wifi bt settings adb inputreader ' ]"
check "a TABLE folder names the container and the out folder" "HOME=/h LINEAGE=/L bash '$B' plan lineage/bases/arm64 | grep '^docker ' | grep -q -- '--name lumen-base-arm64-system .*-v /h/lumen-base/arm64-system:/out'"
check "BASE_NICE runs the build niced in the container" "HOME=/h LINEAGE=/L BASE_NICE=19 bash '$B' plan lineage/bases/arm64 | grep '^docker ' | grep -q -- ' lineage-builder nice -n 19 bash /base.sh inside '"
refuse "a folder without a base table" "bash '$B' plan devices/g0111" "devices/g0111: no valid"
check "patch sets in order (g0155)" "[ \"\$(HOME=/h bash '$B' plan g0155 | sed -n 's#^patch \([^/]*\)/.*#\1#p' | uniq | tr '\n' ' ')\" = '$P6 codec2 hdmi inputreader ' ]"
check "tree build mounts the tree read-write, no out" \
  "HOME=/h LINEAGE=/L bash '$B' plan g0082 | grep '^docker ' | grep -q -- '-v /L:/src -v ' && ! HOME=/h LINEAGE=/L bash '$B' plan g0082 | grep -q ':/out'"
check "separate build: read-only tree, out, trace file, one overlay mount per file" \
  "HOME=/h LINEAGE=/L bash '$B' plan g0058 > '$T/p' && grep -q -- '-v /L:/src:ro -v /h/lumen-base/g0058-system:/out -v /h/lumen-base/g0058-system/repo_TRACE_FILE:/src/.repo/TRACE_FILE' '$T/p' && [ \$(grep -c '^file ' '$T/p') = \$(grep '^docker ' '$T/p' | tr ' ' '\n' | grep -c '/overrides/') ]"
check "BASE_MEM and JOBS" "HOME=/h LINEAGE=/L BASE_MEM=40g JOBS=7 bash '$B' plan g0155 | grep '^docker ' | grep -q -- '--memory=40g --memory-swap=40g -e JOBS=7'"
check "BASE_CCACHE_DIR: the build compiles through ccache (cache and binary mounted)" "HOME=/h LINEAGE=/L BASE_CCACHE_DIR=/c BASE_CCACHE_EXEC=/bin/sh bash '$B' plan lineage/bases/arm64 | grep '^docker ' | grep -q -- '-v /c:/ccache -v /bin/sh:/usr/local/bin/ccache:ro -e USE_CCACHE=1 -e CCACHE_EXEC=/usr/local/bin/ccache -e CCACHE_DIR=/ccache -e CCACHE_MAXSIZE=50G '"
refuse "BASE_CCACHE_DIR without a ccache binary" "HOME=/h LINEAGE=/L BASE_CCACHE_DIR=/c BASE_CCACHE_EXEC=/nope bash '$B' plan lineage/bases/arm64" "needs BASE_CCACHE_EXEC"
check "no BASE_CCACHE_DIR: no ccache" "! HOME=/h LINEAGE=/L bash '$B' plan lineage/bases/arm64 | grep -q ccache"

# ---- 3. overlay.sh on a scratch tree with its own patch sets
O=$T/ov; mkdir -p "$O/build-logic/base" "$O/lineage/patches/one" "$O/lineage/patches/two" "$O/lineage/patches/three" "$O/lineage/patches/empty" "$O/src/a/b"
cp "$G/build-logic/base/overlay.sh" "$O/build-logic/base/"
printf 'l1\nl2\nl3\n' > "$O/src/a/b/f.txt"; printf 'x\n' > "$O/src/a/g.txt"
cat > "$O/lineage/patches/one/0001-f.patch" <<'EOF'
text before the diff is ignored
--- a/a/b/f.txt	2026-01-01 00:00:00
+++ b/a/b/f.txt	2026-01-01 00:00:01
@@ -1,3 +1,3 @@
 l1
-l2
+L2
 l3
EOF
cat > "$O/lineage/patches/two/0001-f-again.patch" <<'EOF'
--- a/a/b/f.txt
+++ b/a/b/f.txt
@@ -1,3 +1,3 @@
 l1
 L2
-l3
+L3
EOF
cat > "$O/lineage/patches/three/0001-g.patch" <<'EOF'
--- a/a/g.txt
+++ b/a/g.txt
@@ -1 +1 @@
-x
+y
EOF
OV=$O/build-logic/base/overlay.sh
before=$(cd "$O/src" && find . -type f -exec cat {} + | cksum)
check "overlay: sets in order, one file patched by two sets" \
  "out=\$(bash '$OV' '$O/src' '$O/out' one two three) && [ \"\$out\" = '-v $O/out/overrides/a/b/f.txt:/src/a/b/f.txt:ro -v $O/out/overrides/a/g.txt:/src/a/g.txt:ro ' ] && printf 'l1\nL2\nL3\n' | cmp -s - '$O/out/overrides/a/b/f.txt' && [ \"\$(cat '$O/out/overrides/a/g.txt')\" = y ]"
check "overlay: sha256 list sorted by path, checks in the tree view" \
  "[ \"\$(cut -c67- '$O/out/overrides.sha256' | tr '\n' ' ')\" = 'a/b/f.txt a/g.txt ' ] && (cd '$O/out/overrides' && { sha256sum -c --quiet '$O/out/overrides.sha256' 2>/dev/null || shasum -a 256 -c --quiet '$O/out/overrides.sha256'; })"
check "overlay: SRC untouched" "[ \"\$(cd '$O/src' && find . -type f -exec cat {} + | cksum)\" = '$before' ]"
check "overlay: no set = empty list, nothing printed" \
  "[ -z \"\$(bash '$OV' '$O/src' '$O/out')\" ] && [ ! -s '$O/out/overrides.sha256' ] && [ -f '$O/out/overrides.sha256' ]"
refuse "overlay: unknown set" "bash '$OV' '$O/src' '$O/out' nope" "no patch set lineage/patches/nope"
refuse "overlay: set without patches" "bash '$OV' '$O/src' '$O/out' empty" "no patch in lineage/patches/empty"
refuse "overlay: a patch that does not apply" "bash '$OV' '$O/src' '$O/out' two" "two/0001-f-again.patch does not apply"
refuse "overlay: a patch applied twice (reversed)" "bash '$OV' '$O/src' '$O/out' one one" "one/0001-f.patch does not apply"
check "overlay: a refused run prints nothing, leaves no sha256 list" \
  "[ -z \"\$(bash '$OV' '$O/src' '$O/out' two 2>/dev/null)\" ] && [ ! -e '$O/out/overrides.sha256' ]"
rm "$O/src/a/g.txt"
refuse "overlay: file missing in SRC" "bash '$OV' '$O/src' '$O/out' three" "a/g.txt is not in"
mkdir -p "$O/lineage/patches/four" "$O/lineage/patches/five" "$O/src/c/d"; printf 'k\n' > "$O/src/c/keep.txt"
printf 'old\n' > "$O/src/c/d/deep.txt"
cat > "$O/lineage/patches/four/0001-new.patch" <<'EOF'
--- a/a/b/f.txt
+++ b/a/b/f.txt
@@ -1,3 +1,3 @@
 l1
-l2
+M2
 l3
diff -ruN a/a/b/n.txt b/a/b/n.txt
--- a/a/b/n.txt
+++ b/a/b/n.txt
@@ -0,0 +1 @@
+new
--- a/c/n2.txt
+++ b/c/n2.txt
@@ -0,0 +1 @@
+new2
EOF
cat > "$O/lineage/patches/five/0001-newdir.patch" <<'EOF'
--- a/z/n.txt
+++ b/z/n.txt
@@ -0,0 +1 @@
+n
EOF
check "overlay: a created file mounts its folder whole (patched copies kept, subfolders too)" \
  "out=\$(bash '$OV' '$O/src' '$O/out' four) && [ \"\$out\" = '-v $O/out/overrides/a/b:/src/a/b:ro -v $O/out/overrides/c:/src/c:ro ' ] && [ \"\$(cat '$O/out/overrides/a/b/f.txt' | tr '\\n' ' ')\" = 'l1 M2 l3 ' ] && [ \"\$(cat '$O/out/overrides/a/b/n.txt')\" = new ] && [ \"\$(cat '$O/out/overrides/c/d/deep.txt')\" = old ] && [ \"\$(cat '$O/out/overrides/c/keep.txt')\" = k ] && [ ! -e '$O/src/a/b/n.txt' ]"
check "overlay: the folders' files are in the sha256 list" "grep -q '  c/d/deep.txt\$' '$O/out/overrides.sha256' && grep -q '  a/b/n.txt\$' '$O/out/overrides.sha256'"
touch -t 202001010000 "$O/out/overrides/c/keep.txt" "$O/out/overrides/a/b/f.txt"; touch -t 202101010000 "$T/ref"
check "overlay: a rebuild of the same sets keeps each copy's time (ninja then rebuilds nothing)" \
  "bash '$OV' '$O/src' '$O/out' four > /dev/null && [ ! '$O/out/overrides/c/keep.txt' -nt '$T/ref' ] && [ ! '$O/out/overrides/a/b/f.txt' -nt '$T/ref' ]"
check "overlay: a copy whose bytes changed gets a new time, a folder no set needs goes" \
  "bash '$OV' '$O/src' '$O/out' one > /dev/null && [ '$O/out/overrides/a/b/f.txt' -nt '$T/ref' ] && [ ! -e '$O/out/overrides/c' ] && [ ! -e '$O/out/overrides.new' ]"
refuse "overlay: a new file in a folder SRC lacks" "bash '$OV' '$O/src' '$O/out' five" "z/n.txt is new and its folder z is not in"

# ---- 4. inside, with a fake build/envsetup.sh (breakfast and m record what they got)
F=$T/fake; mkdir -p "$F/src/build" "$F/out"
cat > "$F/src/build/envsetup.sh" <<'EOF'
breakfast() { echo "breakfast $*" >> "$BASE_ROOT/trace"; [ "$1" != broken ]; }
m() {
  echo "m $* | $(env | grep -E '^(OUT_DIR|PYTHONDONTWRITEBYTECODE|WITH_DEXPREOPT|WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY|SKIP_ABI_CHECKS|ALLOW_MISSING_DEPENDENCIES|OVERRIDE_ENABLE_UFFD_GC)=' | LC_ALL=C sort | tr '\n' ' ')" >> "$BASE_ROOT/trace"
  case $FAKE_M in ok) return 0 ;; same) echo "FAILED: out/step-a"; return 1 ;; *) echo "FAILED: out/step-$RANDOM-$RANDOM"; return 1 ;; esac
}
EOF
run_in() {   # FAKE_M OUT DEX UFFD ATTEMPTS TARGET...: rc and trace
  local fm=$1; shift
  rm -f "$F/trace"
  (unset OUT_DIR PYTHONDONTWRITEBYTECODE WITH_DEXPREOPT WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY SKIP_ABI_CHECKS \
     ALLOW_MISSING_DEPENDENCIES OVERRIDE_ENABLE_UFFD_GC; export BASE_ROOT=$F FAKE_M=$fm JOBS=5; bash "$B" inside gsi_tv_arm "$@" > "$F/log" 2>&1) && r=0 || r=$?
  echo "rc=$r" >> "$F/trace"
}
: > "$F/out/overrides.sha256"
run_in ok separate boot-and-system-server false 10 systemimage apksigner
want "breakfast gsi_tv_arm" "m -j5 systemimage apksigner | ALLOW_MISSING_DEPENDENCIES=true OUT_DIR=$F/out OVERRIDE_ENABLE_UFFD_GC=false PYTHONDONTWRITEBYTECODE=1 SKIP_ABI_CHECKS=true WITH_DEXPREOPT=true WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY=true " "rc=0"
check "inside: environment and make line at make time" "diff '$T/want' '$F/trace'"
check "inside: log in the out folder" "grep -q '^EXIT=0' '$F/log' && [ -f '$F/out/attempt.log' ]"
run_in ok tree none '' 3 libx
want "breakfast gsi_tv_arm" "m -j5 libx | ALLOW_MISSING_DEPENDENCIES=true SKIP_ABI_CHECKS=true " "rc=0"
check "inside: tree build, no dexpreopt, GSI default GC" "diff '$T/want' '$F/trace' && [ -f '$F/src/attempt.log' ]"
run_in same separate none '' 10 systemimage
check "inside: the same failed step twice stops (EXIT=1)" "[ \$(grep -c '^m ' '$F/trace') = 2 ] && grep -q '^rc=1' '$F/trace' && grep -q '^EXIT=1 repeats: FAILED: out/step-a' '$F/log'"
run_in differ separate none '' 4 systemimage
check "inside: out of attempts (EXIT=3)" "[ \$(grep -c '^m ' '$F/trace') = 4 ] && grep -q '^rc=3' '$F/trace' && grep -q '^EXIT=3 out of attempts' '$F/log'"
(export BASE_ROOT=$F FAKE_M=ok JOBS=1; bash "$B" inside broken separate none '' 2 x > "$F/log" 2>&1) && r=0 || r=$?
check "inside: breakfast failure (EXIT=2)" "[ $r = 2 ] && grep -q '^EXIT=2 breakfast' '$F/log'"
mkdir -p "$F/src/p"; echo patched > "$F/src/p/f"; (cd "$F/src" && { sha256sum p/f 2>/dev/null || shasum -a 256 p/f; }) > "$F/out/overrides.sha256"
run_in ok separate none '' 1 x
check "inside: mounted override matches its sha" "grep -q '^rc=0' '$F/trace'"
echo unpatched > "$F/src/p/f"; run_in ok separate none '' 1 x
check "inside: an unmounted override stops before the build (EXIT=3)" "grep -q '^rc=3' '$F/trace' && ! grep -q '^breakfast' '$F/trace' && grep -q 'not mounted' '$F/log'"
rm "$F/out/overrides.sha256"; run_in ok separate none '' 1 x
check "inside: no overrides.sha256 stops (EXIT=3)" "grep -q '^rc=3' '$F/trace' && grep -q 'no /out/overrides.sha256' '$F/log'"

if [ "$fails" -gt 0 ]; then echo "base_test: $fails of $n FAILED"; exit 1; fi
echo "base_test: all $n passed"
