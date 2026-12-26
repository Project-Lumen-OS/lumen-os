#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# publish.sh CODENAME VERSION KIT [--dry-run | --only release | --only channel] (the build host, with GH_TOKEN of an account that may write releases)
# One model's beta, whatever the model: KIT holds the release files named by tools/release/model.py ASSETS (images may
# be hard links into the build output) and, for a model with updates, KIT/channel/ with the two signed channel
# manifests and KIT/notes.md. Steps, each resumable (a rerun keeps what is already uploaded with the right size):
#   1. preflight: the source gate (source_gate.sh: the image names its public commit P, P is on the public main, nothing
#      held back), tools/release/verify.sh on KIT, the release marked Latest noted (whichever it is: no model's
#      release is pinned as Latest, nothing new reads the flag), the tag is free or our own pre-release, the live
#      channel files saved in KIT/live_before, no channel file of KIT goes below its live version_code
#      (channel_guard.py, again right before the channel upload: nor another live trial_only; only an exact 404 of the
#      default URL, no redirect, is "not live yet", every other answer stops), none of them the model's stable channel, and
#      Lumen Store serves the apps the image left out for the model (store_gate.py, devices/_image/bare_apps.tsv)
#   2. pre-release TAG on the commit P (never main: the tag is the source the image was built from), make_latest=false,
#      never draft, body notes.md; upload every asset and BUILD_INFO.txt (the public keys of the build's record)
#   3. download back every asset from the plain public URL, sha256 equal, verify.sh on the downloads
#   4. a model with updates: its beta channel files to MANIFEST_TAG (a file that was not live goes up create-only, a
#      live one replaces the live file; both by channel_guard.py --put), public bytes equal, signatures
#   5. Latest unchanged; PUBLISHED <url> and VERIFY_GREEN
# --only release ends before step 4: the files are out and no updater offers them yet. --only channel does steps 1, 3, 4 and 5 for a release that
# is out: it uploads none of its files, and the channel changes only after all of them came back from the public page. Both together are the whole.
# A beta never touches a stable channel: the model's stable file (model.py STABLE_FILES) changes in a step of
# its own (stable.py).
# --dry-run uploads nothing and needs no token: steps 1 and, when TAG is already live, 3 on the live files (the check
# of a published release). The catalog of Lumen Installer is the next step (tools/release/README.md).
set -uo pipefail
C=${1:?CODENAME}; V=${2:?VERSION}; K=$(cd "${3:?KIT}" && pwd); MODE=real; ONLY=both
case "${4:-} ${5:-}" in " ") ;; "--dry-run ") MODE=dry ;; "--only release" | "--only channel") ONLY=$5 ;; *) echo "publish.sh: unknown word ${4:-} ${5:-}" >&2; exit 2 ;; esac
H=$(cd "$(dirname "$0")" && pwd)
eval "$(python3 -B "$H/model.py" "$C" "$V")"
# the release's deltas (tools/release/delta.py) when the kit holds them: assets beside the full package
DELTAS=$(cd "$K" && ls -- *-nogms-from-*-ota.zip *-nogms-from-*-payload_metadata.bin 2> /dev/null | tr '\n' ' ')
ASSETS="$ASSETS${DELTAS:+ $DELTAS}"
B=https://github.com/$REPO/releases/download
R=$K/publish_$MODE.log; : > "$R"
export GH_PROMPT_DISABLED=1 GH_NO_UPDATE_NOTIFIER=1 GH_SPINNER_DISABLED=1 NO_COLOR=1
log() { echo "$(date -u +%T) $*" | tee -a "$R"; }
die() { log "PUBLISH_STOPPED: $*"; exit 1; }
FAIL=0; bad() { log "FAIL: $*"; FAIL=1; }
sha() { sha256sum < "$1" | cut -c1-64; }
api() { if [ -n "${GH_TOKEN:-}" ]; then gh api "repos/$REPO/$1"; else curl -sfL -m 60 "https://api.github.com/repos/$REPO/$1"; fi; }
latest() { api releases/latest | python3 -c 'import json,sys; print(json.load(sys.stdin)["tag_name"])'; }
asset_ok() {  # TAG NAME FILE: uploaded with this size
  api "releases/tags/$1" | python3 -c '
import json, sys
m = [a for a in json.load(sys.stdin)["assets"] if a["name"] == sys.argv[1]]
sys.exit(0 if m and m[0]["state"] == "uploaded" and m[0]["size"] == int(sys.argv[2]) else 1)' "$2" "$(stat -L -c %s "$3")"
}
fetch() {  # URL OUT: retried, cache-busting query for the small channel files
  local i; for i in $(seq 1 10); do curl -sfL -m 1800 -o "$2" "$1" && return 0; sleep 15; done; return 1
}

[ $ONLY = channel ] && [ "$KIND" != ota ] && die "$C has no update channel in this release (KIND=$KIND)"
log "== preflight $TAG ($MODE, $KIND$([ $ONLY = both ] || echo ", only the $ONLY"))"
st=$(api "releases/tags/$TAG" 2>/dev/null | python3 -c 'import json,sys; r=json.load(sys.stdin); print(r["prerelease"], r["draft"])' 2>/dev/null || echo none)
if [ $MODE = dry ] && [ "$st" != none ]; then
  log "$TAG is live ($st): the dry run checks the published files"
else
  for a in $ASSETS; do [ -f "$K/$a" ] || die "no $K/$a"; done
  g=$(bash "$H/source_gate.sh" "$K" 2>&1); echo "$g" >> "$R"
  case $g in *SOURCE_GATE_OK*) SRC=${g##*SOURCE_GATE_OK }; log "ok source: the image names the public commit $SRC" ;;
    *) die "source gate: $(echo "$g" | tail -1)" ;; esac
  bash "$H/verify.sh" "$C" "$V" "$K" >> "$R" 2>&1 || die "verify.sh on the kit (see $R)"
  log "ok kit: $(tail -1 "$R")"
fi
LATEST=$(latest) || die "the release marked Latest cannot be read"
log "ok Latest is $LATEST (left as it is)"
# a bare image (devices/_image/bare_apps.tsv: the apps that left the images) goes out only while Lumen Store serves
# those apps for the model: store/v3 for the units that carry them in /system, store/v4 for the bare image's Store
if [ $MODE = dry ] && [ "$st" != none ]; then
  log "note: $TAG is live: the store gate is not asked again"
else
  python3 -B "$H/store_gate.py" "$C" >> "$R" 2>&1 || die "store_gate: Lumen Store does not serve the apps the image left out (see $R)"
  log "ok $(grep STORE_GATE_OK "$R" | tail -1)"
fi
if [ "$KIND" = ota ]; then
  case " $CHANNELS " in *" update-$STABLE_CHANNEL.json "*) die "the kit's channels hold the stable channel $STABLE_CHANNEL: a beta never writes it" ;; esac
  mkdir -p "$K/live_before"
  if [ -d "$K/channel" ]; then
    # channel_guard.py judges the live state of every channel file, the same way each time: only an exact 404 of the
    # default URL with no redirect is "not live yet" (the model's first release of that channel), a redirect that
    # ends in a 404 or any other error stops here; the live files that exist are saved in live_before (the rollback)
    rm -rf "$K/live_now"
    python3 -B "$H/channel_guard.py" $(for f in $CHANNELS; do echo "$K/channel/$f"; done) \
      --pairs --live-base "$B/$MANIFEST_TAG" --save-live "$K/live_now" >> "$R" 2>&1 \
      || die "channel_guard refuses a channel file or cannot read the live state: below its live version_code, another live trial_only, or no exact 404 / readable live file (see $R)"
    # a second run, after the channel has changed already, must not take our own files for those of before
    for f in $CHANNELS; do [ ! -f "$K/live_now/$f" ] || cmp -s "$K/live_now/$f" "$K/channel/$f" || cp "$K/live_now/$f" "$K/live_before/$f"; done
    rm -rf "$K/live_now"
    log "ok live $MANIFEST_TAG channel files saved in live_before (the rollback), no channel goes back (channel_guard)"
  fi
fi
case "$st" in none) log "ok $TAG has no release yet" ;; "True False") log "note: $TAG is a pre-release already" ;; *) die "$TAG exists: $st" ;; esac
if [ $MODE = real ]; then
  [ -n "${GH_TOKEN:-}" ] || die "GH_TOKEN is not set"
  [ -f "$K/notes.md" ] || die "no notes.md"
  log "== release $TAG"
  if [ "$st" = none ] && [ $ONLY = channel ]; then die "$TAG is not out yet: --only release comes first"; fi
  if [ "$st" = none ]; then
    gh api -X POST "repos/$REPO/releases" -f tag_name="$TAG" -f target_commitish="$SRC" -f name="$TITLE" \
      -F body=@"$K/notes.md" -F draft=false -F prerelease=true -f make_latest=false > "$K/created.json" 2>> "$R" || die "create $TAG"
  fi
  # the tag is the source commit (a rerun on a release made before: its tag must already be on it)
  tc=$(api "git/ref/tags/$TAG" 2> /dev/null | python3 -c 'import json,sys; print(json.load(sys.stdin)["object"]["sha"])' 2> /dev/null)
  [ "$tc" = "$SRC" ] || die "the tag $TAG is on ${tc:-nothing}, not on the source commit $SRC"
  log "ok $TAG is on the source commit $SRC"
fi
if [ $MODE = real ] && [ $ONLY != channel ]; then
  mkdir -p "$K/pub"; cp "$K/BUILD_INFO.public.txt" "$K/pub/BUILD_INFO.txt"
  asset_ok "$TAG" BUILD_INFO.txt "$K/pub/BUILD_INFO.txt" || gh release upload "$TAG" "$K/pub/BUILD_INFO.txt" --repo "$REPO" \
    --clobber >> "$R" 2>&1 || die "upload $TAG/BUILD_INFO.txt"
  asset_ok "$TAG" BUILD_INFO.txt "$K/pub/BUILD_INFO.txt" || die "upload $TAG/BUILD_INFO.txt"
  log "ok uploaded $TAG/BUILD_INFO.txt (source_commit $SRC)"
  for a in $ASSETS; do
    asset_ok "$TAG" "$a" "$K/$a" && { log "ok $TAG/$a already there"; continue; }
    ok=0; for i in 1 2 3 4; do gh release upload "$TAG" "$K/$a" --repo "$REPO" --clobber >> "$R" 2>&1 && asset_ok "$TAG" "$a" "$K/$a" && ok=1 && break; sleep 20; done
    [ $ok = 1 ] || die "upload $TAG/$a (a rerun resumes)"; log "ok uploaded $TAG/$a"
  done
elif [ $MODE = dry ] && [ "$st" = none ]; then
  log "PUBLISH_DRY_RUN_OK $TAG (not live yet: kit verified, nothing uploaded)"; exit 0
fi
log "== download back $TAG"
DL=$K/dl_$MODE; rm -rf "$DL"; mkdir -p "$DL/channel"
for a in $ASSETS; do
  fetch "$B/$TAG/$a" "$DL/$a" || die "download $TAG/$a"
  if [ -f "$K/$a" ]; then [ "$(sha "$DL/$a")" = "$(sha "$K/$a")" ] && log "ok download back $a = $(sha "$K/$a")" || die "download back $a differs"
  else log "ok downloaded $a $(sha "$DL/$a")"; fi
done
CHECK=$DL/channel
if [ "$KIND" = ota ] && [ $ONLY = release ]; then
  CHECK=$K/channel   # nobody reads these yet: the files that will offer the release are held to what came back
elif [ "$KIND" = ota ]; then
  if [ $MODE = real ]; then
    log "== $MANIFEST_TAG: the channel files"
    # the channels again right before the upload (another publish may have moved them since the preflight), and the
    # upload by the guard itself: a file that was not live (exact 404) goes up create-only, so a file that appears
    # after this check is not replaced; a live one (version and trial_only just checked) replaces the live file
    python3 -B "$H/channel_guard.py" $(for f in $CHANNELS; do echo "$K/channel/$f"; done) \
      --pairs --live-base "$B/$MANIFEST_TAG" --put "$REPO" "$MANIFEST_TAG" >> "$R" 2>&1 \
      || die "channel_guard: a channel file is refused, unreadable or appeared meanwhile (see $R; rollback of what went up: gh release upload $MANIFEST_TAG $K/live_before/* --clobber)"
  fi
  for f in $CHANNELS; do
    ok=0; for i in $(seq 1 40); do curl -sfL -m 60 -o "$DL/channel/$f" "$B/$MANIFEST_TAG/$f?t=$i$RANDOM" \
      && { [ $MODE = dry ] || [ "$(sha "$DL/channel/$f")" = "$(sha "$K/channel/$f")" ]; } && ok=1 && break; sleep 10; done
    [ $ok = 1 ] && log "ok public $MANIFEST_TAG/$f $(sha "$DL/channel/$f")" || bad "public $MANIFEST_TAG/$f is not the new bytes"
  done
fi
bash "$H/verify.sh" "$C" "$V" "$DL" "$CHECK" >> "$R" 2>&1 && log "ok downloads: $(tail -1 "$R")" || bad "verify.sh on the downloads (see $R)"
[ "$(latest)" = "$LATEST" ] && log "ok Latest still $LATEST" || bad "Latest changed"
rm -rf "$DL"
[ $FAIL = 0 ] || die "verification red"
[ $MODE = dry ] && { log "PUBLISH_DRY_RUN_OK $TAG (live release verified, nothing uploaded)"; exit 0; }
log "PUBLISHED https://github.com/$REPO/releases/tag/$TAG$([ $ONLY != release ] || [ "$KIND" != ota ] || echo ", the channel follows with --only channel")"
log VERIFY_GREEN
