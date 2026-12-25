#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# withdraw.sh CODENAME VERSION LIVE_BEFORE [--first] [--really TAG]: take a bad beta back.
# Without --really it is a dry run: it reads what is live, says every step and changes nothing. With --really and the tag typed
# once more it does them (GH_TOKEN of an account that may write releases, gh, curl, openssl). A rerun goes on where it stopped.
#   LIVE_BEFORE   KIT/live_before, where publish.sh has saved the channel files that this beta replaced. A release of
#                 Lumen OS Live alone has none, "-" then
#   --first       the beta was the first one of the model with updates: there was no channel file before, so the new ones are deleted.
#                 Refused when LIVE_BEFORE has a channel file, or when an older release of the model has an update package
#   1. asks: the release is a beta (never a stable one, never the one marked Latest), each channel names this beta or has its earlier
#      file already, and each saved file has the signature of the model, its device and channel and a lower version code. A channel
#      that names another beta stops everything: somebody has published since
#   2. the channel files, so that no updater offers the beta any more. channel_guard.py refuses a lower version code on purpose, this
#      is the one place that puts an earlier file back
#   3. the release becomes a draft: its links answer 404 and its files stay for us to look at. An updater that has read the new channel
#      file keeps its offer and finds nothing to download
#   4. says what is left to do: the catalogue of Lumen OS Live, the word to the users, the next number
# Whoever has installed the beta stays on it: an updater takes a higher version code only. What helps them is the next beta, with the
# next number, never this one again. Ends WITHDRAW_DRY_RUN_OK, WITHDRAWN or WITHDRAW_STOPPED.
set -uo pipefail
[ $# -ge 3 ] || { sed -n '3,19p' "$0"; exit 2; }
C=$1; V=$2; BEFORE=$3; shift 3
FIRST=no; REALLY=""
while [ $# -gt 0 ]; do
  case $1 in --first) FIRST=yes; shift ;; --really) REALLY=${2:-}; [ -n "$REALLY" ] || { echo "--really TAG"; exit 2; }; shift 2 ;;
    *) echo "unknown word $1"; exit 2 ;; esac
done
H=$(cd "$(dirname "$0")" && pwd)
die() { echo "WITHDRAW_STOPPED: $*"; exit 1; }
FACTS=$(python3 -B "$H/model.py" "$C" "$V") || die "model.py $C $V"
eval "$FACTS"
[ "$KIND" != computer ] || die "$C has releases for the computer, their update goes another way"
[ -z "$REALLY" ] || [ "$REALLY" = "$TAG" ] || die "--really $REALLY, this is $TAG"
[ -z "$REALLY" ] || [ -n "${GH_TOKEN:-}" ] || die "GH_TOKEN is not set"
export GH_PROMPT_DISABLED=1 GH_NO_UPDATE_NOTIFIER=1 GH_SPINNER_DISABLED=1 NO_COLOR=1
B=https://github.com/$REPO/releases/download
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_withdraw.XXXXXX"); : "${W:?}"; trap 'rm -rf "$W"' EXIT
api() { if [ -n "${GH_TOKEN:-}" ]; then gh api "repos/$REPO/$1"; else curl -sfL -m 60 "https://api.github.com/repos/$REPO/$1"; fi; }
code() { curl -sL -o "$2" -w '%{http_code}' -m 120 "$1"; }     # URL FILE: the HTTP status, the body in FILE
sha() { if command -v sha256sum > /dev/null; then sha256sum < "$1" | cut -c1-64; else shasum -a 256 < "$1" | cut -c1-64; fi; }
say() { echo "$([ -n "$REALLY" ] && echo do || echo would) $*"; }

echo "== $TAG ($KIND), $([ -n "$REALLY" ] && echo "for real" || echo "dry run")"
# a draft has no page under its tag, only the list shows it, and only to somebody who may write
api "releases?per_page=100" > "$W/list.json" && api "releases/latest" > "$W/latest.json" || die "the releases cannot be read"
STATE=$(python3 - "$W/list.json" "$W/latest.json" "$TAG" <<'PY'
import json, sys
mine = [r for r in json.load(open(sys.argv[1], encoding="utf-8")) if r["tag_name"] == sys.argv[3]]
latest = json.load(open(sys.argv[2], encoding="utf-8"))["tag_name"]
if len(mine) != 1:
    print("none -")
elif latest == sys.argv[3]:
    print("latest -")
else:
    print("draft" if mine[0]["draft"] else "beta" if mine[0]["prerelease"] else "stable", mine[0]["id"])
PY
) || die "the list of the releases"
ID=${STATE#* }; STATE=${STATE% *}
if [ "$FIRST" = yes ]; then
  ! ls "$BEFORE"/update-*.json > /dev/null 2>&1 || die "$BEFORE has a channel file, so this was not the first beta with updates"
  OLDER=$(python3 -B - "$H" "$W/list.json" "$C" "$V" <<'PY'
import json, sys
sys.path.insert(0, sys.argv[1])
import naming
for r in json.load(open(sys.argv[2], encoding="utf-8")):
    o = naming.of_tag(r["tag_name"])
    if o and o[0] == sys.argv[3] and naming.version_key(o[1]) < naming.version_key(sys.argv[4]) and any(a["name"].endswith("-full-ota.zip") for a in r["assets"]):
        print(r["tag_name"])
        break
PY
  ) || die "the older releases"
  [ -z "$OLDER" ] || die "$OLDER had updates already, so this was not the first beta with updates: give its channel files"
fi
case $STATE in
  beta) echo "ok   $TAG is a beta" ;;
  draft) echo "ok   $TAG is a draft already" ;;
  none) die "GitHub shows no release $TAG among the newest hundred (a draft shows only to an account that may write)" ;;
  *) die "$TAG is $([ "$STATE" = latest ] && echo "marked Latest" || echo "a stable release"): it is not taken back with this program" ;;
esac

PUT=""; DEL=""
if [ "$KIND" = ota ]; then
  openssl x509 -in "$CERT" -pubkey -noout > "$W/own.pem" || die "certificate $CERT"
  for cs in $CHANNEL_LIST; do
    ch=${cs%%:*}; f=update-$ch.json
    for x in "$f" "$f.sig"; do
      rc=$(code "$B/$MANIFEST_TAG/$x?t=$RANDOM" "$W/$x") || die "$x cannot be read"
      case $rc in 200) ;; 404) rm -f "$W/$x" ;; *) die "$x answers $rc" ;; esac
    done
    if [ "$FIRST" = no ]; then
      [ -f "$BEFORE/$f" ] && [ -f "$BEFORE/$f.sig" ] || die "$BEFORE has no $f with its signature. Only the first beta with updates has none before (--first)"
      openssl dgst -sha256 -verify "$W/own.pem" -signature "$BEFORE/$f.sig" "$BEFORE/$f" > /dev/null 2>&1 || die "$BEFORE/$f has no signature of $C"
    fi
    how=$(python3 - "$W/$f" "$([ "$FIRST" = yes ] && echo - || echo "$BEFORE/$f")" "$WIRE" "$ch" "$V" "$VCODE" <<'PY'
import json, os, sys
live, before, wire, ch, v, vcode = sys.argv[1:]
def read(p):
    raw = open(p, "rb").read()
    return raw, json.loads(raw)
if before != "-":
    raw, m = read(before)
    if m["device"] != wire or m["channel"] != ch or not 0 < m["version_code"] < int(vcode):
        sys.exit("the saved file is not an earlier one of this channel: %s %s %s" % (m["device"], m["channel"], m["version"]))
if not os.path.exists(live):
    print("done" if before == "-" else "put")
else:
    now, m = read(live)
    if m["version"] == v:
        print("delete" if before == "-" else "put")
    elif before != "-" and now == raw:
        print("done")
    else:
        sys.exit("the channel names %s, not %s and not the saved file: somebody has published since" % (m["version"], v))
PY
    ) || die "$f is not taken back (the reason is above)"
    case $how in
      put) say "put $f of $(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["version"])' "$BEFORE/$f") back on $MANIFEST_TAG"; PUT="$PUT $f" ;;
      delete) say "delete $f and its signature from $MANIFEST_TAG, there was none before"; DEL="$DEL $f" ;;
      done) # a signature that a stopped run left behind counts too
        if [ "$FIRST" = no ] && ! cmp -s "$W/$f.sig" "$BEFORE/$f.sig"; then say "put $f back on $MANIFEST_TAG once more, its signature is missing"; PUT="$PUT $f"
        else echo "ok   $f is as it was before $TAG"; fi ;;
    esac
  done
fi
[ "$STATE" = draft ] || say "turn $TAG into a draft (its links answer 404, its files stay)"

if [ -n "$REALLY" ]; then
  for f in $PUT; do
    gh release upload "$MANIFEST_TAG" "$BEFORE/$f" "$BEFORE/$f.sig" --repo "$REPO" --clobber || die "upload of $f, run it again"
  done
  for f in $DEL; do
    gh release delete-asset "$MANIFEST_TAG" "$f" --repo "$REPO" --yes || die "$f is still there, run it again"
    [ ! -f "$W/$f.sig" ] || gh release delete-asset "$MANIFEST_TAG" "$f.sig" --repo "$REPO" --yes || die "$f.sig is still there, run it again"
  done
  # GitHub shows an old copy for a while
  for f in $PUT $DEL; do
    ok=0
    for i in $(seq 1 "${WITHDRAW_TRIES:-40}"); do
      rc=$(code "$B/$MANIFEST_TAG/$f?t=$i$RANDOM" "$W/back")
      case " $PUT " in *" $f "*) [ "$rc" = 200 ] && [ "$(sha "$W/back")" = "$(sha "$BEFORE/$f")" ] && ok=1 ;; *) [ "$rc" = 404 ] && ok=1 ;; esac
      [ $ok = 0 ] || break
      sleep "${WITHDRAW_PAUSE:-10}"
    done
    [ $ok = 1 ] || die "the public $f is not the earlier state yet, run it again"
    echo "ok   the public $f"
  done
  if [ "$STATE" != draft ]; then
    gh api -X PATCH "repos/$REPO/releases/$ID" -F draft=true > "$W/draft.json" || die "$TAG is still public, run it again"
    python3 -c 'import json,sys; sys.exit(0 if json.load(open(sys.argv[1]))["draft"] is True else 1)' "$W/draft.json" || die "$TAG is still public"
    echo "ok   $TAG is a draft"
  fi
fi
echo "left to do:"
echo "  - the catalogue of Lumen OS Live once more, with a higher serial (tools/devices/installer_catalog.py, tools/release/README.md). Until then the app names $V and finds no file"
echo "  - tell the users, and say what a projector with $V should do"
echo "  - the next beta of $C gets the next number, ${V} is used up (tools/release/wave.tsv)"
[ -n "$REALLY" ] && echo "WITHDRAWN $TAG" || echo "WITHDRAW_DRY_RUN_OK $TAG (nothing was changed)"
