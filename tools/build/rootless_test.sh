#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# tools/build/rootless_test.sh: the rules that keep faked's records true in the rootless compose (tools/build/README.md
# "Rootless"). faked keys owners, modes and labels by (device, inode):
#  1. build.py rootless_state_keep: before a session loads the state file, only the records of live entries of the
#     image folder stay (same inode, same type); a FUSE mount's records, a gone entry's and one whose inode is now
#     another type go; a line of another format stops the compose
#  2. tree.py meta-apply stops when faked already holds a record of an entry of a fresh mount (a stale record), and
#     takes its JSON from standard input ("-"), as engine.py pipes it from meta-dump
#  3. engine.py mounts ext4 with fuse2fs -o noforget (libfuse's node ids are the inode numbers fuse2fs answers with;
#     without noforget an entry evicted by the kernel comes back with a new one and loses its records)
# Needs python3 and fakeroot (the CI host has both). Exit 0 = all green.
set -u
cd "$(dirname "$0")/../.." || exit 2
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
ok() { echo "ok: $*"; }
bad() { echo "RED: $*"; fail=1; }

# 1. state pruning
O=$T/out; mkdir -p "$O/img/d"; echo x > "$O/img/f"; ln -s f "$O/img/l"
python3 -B - "$O" <<'EOF' > "$T/keep.out" 2>&1
import os, sys
sys.path.insert(0, "tools/build")
import build
out = sys.argv[1]
st = lambda p: os.lstat(os.path.join(out, p))
dev = st(".").st_dev
row = lambda d, i, m: "dev=%x,ino=%d,mode=%o,uid=0,gid=0,nlink=1,rdev=0" % (d, i, m)
live = [row(dev, st("img/d").st_ino, 0o40755), row(dev, st("img/f").st_ino, 0o100644),
        row(dev, st("img/l").st_ino, 0o120777), row(dev, st(".").st_ino, 0o40775)]
gone = [row(dev, st("img/d").st_ino, 0o100644),       # the inode is a folder now, the record says file
        row(dev + 1, st("img/f").st_ino, 0o100644),   # another device (a FUSE mount of the last session)
        row(dev, 4000000000, 0o40755)]                 # no live entry has this inode
state = os.path.join(out, ".fakeroot.state")
open(state, "w").write("\n".join(live[:2] + gone + live[2:]) + "\n\n")
kept, dropped = build.rootless_state_keep(out, state)
now = open(state).read().splitlines()
print("kept", kept, "dropped", dropped, "rows", now == live[:2] + live[2:])
open(state, "a").write("mode=100644,uid=0,gid=0,nlink=1,rdev=0 /a/path\n")
try:
    build.rootless_state_keep(out, state)
    print("other format: accepted")
except build.RecipeError as e:
    print("other format: stopped")
EOF
grep -q "^kept 4 dropped 3 rows True$" "$T/keep.out" && ok "state: 4 live records kept, 3 stale dropped" \
  || bad "state pruning: $(cat "$T/keep.out")"
grep -q "^other format: stopped$" "$T/keep.out" && ok "state: a line of another format stops" \
  || bad "state: a line of another format: $(tail -1 "$T/keep.out")"

# 2. meta-apply: a stale record of a fresh mount's entry stops it; a fresh session applies from standard input
FR=$(command -v fakeroot) || { bad "no fakeroot"; exit 1; }
M=$T/mnt; mkdir -p "$M/sub"; echo y > "$M/sub/a"
python3 -I tools/build/tree.py meta-dump "$M" - > "$T/meta.json" 2> "$T/dump.err" || bad "meta-dump to standard output"
grep -q "entries of $M read" "$T/dump.err" && ok "meta-dump: JSON on standard output, the count on standard error" \
  || bad "meta-dump message: $(cat "$T/dump.err")"
FAKEROOTDONTTRYCHOWN=1 "$FR" -- python3 -I tools/build/tree.py meta-apply "$M" - < "$T/meta.json" > "$T/fresh.out" 2>&1 \
  && grep -q "read back ok" "$T/fresh.out" && ok "meta-apply: a fresh session applies the piped JSON" \
  || bad "meta-apply fresh: $(cat "$T/fresh.out")"
FAKEROOTDONTTRYCHOWN=1 "$FR" -- sh -c 'chown 5:5 "$1/sub/a" && exec python3 -I tools/build/tree.py meta-apply "$1" -' sh "$M" \
  < "$T/meta.json" > "$T/stale.out" 2>&1
grep -q "1 entries of the fresh mount $M already have records in faked" "$T/stale.out" \
  && ok "meta-apply: a record faked already holds stops it" || bad "meta-apply with a stale record: $(cat "$T/stale.out")"

# 3. fuse2fs keeps every node (stable inode numbers for faked)
grep -q '\["-o", "ro,fakeroot,noforget"\]' tools/build/engine.py && ok "engine: fuse2fs -o ro,fakeroot,noforget" \
  || bad "engine: fuse2fs without noforget"

[ $fail = 0 ] && echo "rootless_test: OK" || echo "rootless_test: RED"
exit $fail
