#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# dead_paths.sh [--root DIR] [--allow FILE]: no tracked script calls or reads a repository file that is gone.
#
# A refactor that moves or deletes a script must move every caller with it: the release kits of the Z9X, HB, X50 and
# TITAN still called tools/lumen_v1.sh, verify_tree_x50.py, check_public_*.py, z9x_gate.sh and the .conf descriptors
# after phases 5-8 had removed them, and nothing in CI noticed until the next beta wave could not be built.
#
# What is read: every tracked .sh, .py, .kt, .kts and .gradle file under release/, tools/, devices/ and build-logic/,
# outside test folders (a test builds its own fixture trees with made-up paths and fails by itself when it calls a
# script that is gone).
# Comments are skipped: lines starting with # (shell, Python) or // and * (Kotlin, Gradle), Python docstrings, and
# the part of a shell or Python line after " #".
# What counts as a reference: a word that is a path inside the repository, starting at one of its top folders
# (release, tools, devices, build-logic, platform, vendors, apps, installer, lineage, support, comms), optionally
# after a variable (`$G/`, `${GSI}/`, `./`), and ending in .sh .py .kt .kts .conf .toml .tsv .jar .json. Templated
# words (with $ { < * ? % left after the prefix) and absolute paths are not references.
# A reference is dead when the path is neither a tracked file or folder nor ignored by git (ignored = a staged
# input that is copied in by hand: pins, prebuilt libraries). A deliberate mention of a path that does not exist
# (a guard naming a banned path, an error text naming the old file) is a row of FILE (dead_paths_allow.tsv):
# FILE<TAB>PATH<TAB>why. A row that matches nothing any more is red too, so the list only shrinks with the tree.
# Output: one line per dead reference (FILE:LINE: PATH) and the summary line `dead_paths: N files, M references,
# K dead, A allowed`; exit 1 when K > 0 or an allow row is stale, 2 on a usage error.
set -euo pipefail
ROOT=.; ALLOW=
while [ $# -gt 0 ]; do
  case "$1" in
    --root) ROOT=${2:?}; shift 2 ;;
    --allow) ALLOW=${2:?}; shift 2 ;;
    *) echo "usage: dead_paths.sh [--root DIR] [--allow FILE]" >&2; exit 2 ;;
  esac
done
cd "$ROOT" || exit 2
[ -n "$ALLOW" ] || ALLOW=tools/arch/dead_paths_allow.tsv
git rev-parse --git-dir > /dev/null 2>&1 || { echo "dead_paths: $ROOT is not a git checkout" >&2; exit 2; }
T=$(mktemp -d "${TMPDIR:-/tmp}/dead_paths.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT

git ls-files -z > "$T/files.z"
tr '\0' '\n' < "$T/files.z" > "$T/files"
# every tracked file and every folder above one
awk -F/ '{ print; p = ""; for (i = 1; i < NF; i++) { p = (p == "" ? "" : p "/") $i; print p } }' "$T/files" \
  | LC_ALL=C sort -u > "$T/known"
grep -E '^(release|tools|devices|build-logic)/' "$T/files" \
  | grep -E '\.(sh|py|kt|kts|gradle)$' \
  | grep -vE '(^|/)tests?/' > "$T/scan" || true

# FILE<TAB>LINE<TAB>PATH for every reference on a code line
: > "$T/refs"
if [ -s "$T/scan" ]; then
  tr '\n' '\0' < "$T/scan" | xargs -0 awk '
    FNR == 1 { doc = 0; py = (FILENAME ~ /\.py$/); hash = (FILENAME ~ /\.(sh|py)$/) }
    {
      line = $0
      if (py) {
        # a Python docstring: the lines between two triple quotes (a line with both is one docstring line)
        n = gsub(/"""|'"'''"'/, "&", line)
        if (doc) { if (n % 2 == 1) doc = 0; next }
        if (n % 2 == 1 && line ~ /^[ \t]*[rRbBuU]?("""|'"'''"')/) { doc = 1; next }
        if (n >= 2 && line ~ /^[ \t]*[rRbBuU]?("""|'"'''"')/) next
      }
      if (line ~ /^[ \t]*#/) next
      if (!hash && line ~ /^[ \t]*(\/\/|\*|\/\*)/) next
      if (hash) { c = index(line, " #"); if (c > 0) line = substr(line, 1, c - 1) }
      gsub(/[^A-Za-z0-9_.+\/${}()-]/, " ", line)
      m = split(line, w, " ")
      for (i = 1; i <= m; i++) {
        p = w[i]
        sub(/^\(+/, "", p); sub(/[).,]+$/, "", p)
        # the variables that hold the repository itself in our shell and Python scripts; any other $X/ is a folder
        # of its own (a work dir, an app folder, a Kotlin template) and the word is not a repository path
        if (hash && p ~ /^\$\{?(G|GSI|REPO|ROOT|TREE)\}?\//) sub(/^\$\{?(G|GSI|REPO|ROOT|TREE)\}?\//, "", p)
        else if (p ~ /^\.\//) sub(/^\.\//, "", p)
        if (p !~ /^(release|tools|devices|build-logic|platform|vendors|apps|installer|lineage|support|comms)\//) continue
        if (p ~ /[${}()<*?%]/ || p ~ /\/\// || p ~ /(^|\/)\.\.(\/|$)/) continue
        if (p !~ /\.(sh|py|kt|kts|conf|toml|tsv|jar|json)$/) continue
        printf "%s\t%d\t%s\n", FILENAME, FNR, p
      }
    }' >> "$T/refs"
fi

# dead = neither known nor ignored by git
awk -F'\t' 'FILENAME == ARGV[1] { k[$1] = 1; next } !($3 in k)' "$T/known" "$T/refs" > "$T/miss"
cut -f3 "$T/miss" | LC_ALL=C sort -u > "$T/miss_paths"
: > "$T/ignored"
[ -s "$T/miss_paths" ] && { git check-ignore --no-index --stdin < "$T/miss_paths" > "$T/ignored" || true; }
# a descriptor path (devices/<code>/build.conf, a family's <family>.device.conf) is virtual since the .conf files
# were folded into one TOML per folder: tools/devices/layered.py reads its table and says whether it exists
if [ -f tools/devices/layered.py ]; then
  grep '\.conf$' "$T/miss_paths" | while read -r p; do
    python3 -B tools/devices/layered.py --exists "$p" > /dev/null 2>&1 && echo "$p"
  done >> "$T/ignored" || true
fi
awk -F'\t' 'FILENAME == ARGV[1] { k[$1] = 1; next } !($3 in k)' "$T/ignored" "$T/miss" > "$T/dead"

# the allow-list: FILE<TAB>PATH<TAB>why; '#' lines are comments
: > "$T/allow"
if [ -f "$ALLOW" ]; then
  awk -F'\t' '/^#/ || NF == 0 { next } NF < 3 || $3 == "" { printf "dead_paths: %s line %d needs FILE<TAB>PATH<TAB>why\n", FILENAME, FNR > "/dev/stderr"; bad = 1; next }
    { print $1 "\t" $2 } END { exit bad }' "$ALLOW" > "$T/allow" || exit 1
fi
awk -F'\t' 'FILENAME == ARGV[1] { a[$1 "\t" $2] = 1; next } !(($1 "\t" $3) in a)' "$T/allow" "$T/dead" > "$T/red"
awk -F'\t' 'FILENAME == ARGV[1] { d[$1 "\t" $3] = 1; next } !(($1 "\t" $2) in d)' "$T/dead" "$T/allow" > "$T/stale"

while IFS=$'\t' read -r f n p; do echo "$f:$n: $p (gone: move this caller to the new path)"; done < "$T/red"
while IFS=$'\t' read -r f p; do echo "$ALLOW: stale row $f -> $p (no such reference any more: drop the row)"; done < "$T/stale"
nf=$(grep -c . "$T/scan" || true); nr=$(grep -c . "$T/refs" || true)
nd=$(grep -c . "$T/red" || true); na=$(( $(grep -c . "$T/dead" || true) - nd ))
echo "dead_paths: $nf files, $nr references, $nd dead, $na allowed"
[ "$nd" = 0 ] && [ ! -s "$T/stale" ]
