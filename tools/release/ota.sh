#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# ota.sh: the build-host half of one release (tools/release/README.md): of a model with update_engine updates, the same
# steps for every such model, and the kit of a release of Lumen OS Live or for the computer; what differs (wire id, certificates, sibling, channel files, asset names) comes from
# tools/release/model.py and the registry. Keys never come here: the signing computer signs the digests and the small files with
# tools/release/sign.sh in between. Every subcommand ends <STEP>_OK or <STEP>_RED: <what>.
#
#   ota.sh unsigned CODENAME VERSION IMAGE OUT
#       release/ota/make_ota.py unsigned -> OUT/{payload.unsigned.bin,payload.hash,metadata.hash,ota.json} (OTA_CONF=yes:
#       --device; no: the timestamp of now and model.py SUPER_GROUP), then sign_payload.py --check-only: ota.json, the
#       public-image check and both digests recomputed without a key.
#       Next: the signing computer runs `sign.sh CODENAME VERSION DIR --digests` on OUT's payload.hash + metadata.hash and puts
#       payload.sig + metadata.sig back into OUT.
#   ota.sh finish CODENAME VERSION IMAGE OUT CHANGELOG.json
#       make_ota.py finish (the release names of model.py; OTA_CONF=no: --cert and the release gate
#       check_release_assets.py on the image and the package), the payload verifies with the model's certificate and
#       NOT with the sibling's (when delta_generator is on PATH), ota_extractor rebuilds IMAGE byte for byte, then the
#       unsigned file of every updater channel of model.py CHANNEL_LIST in OUT/channel (make_manifest.py --unsigned).
#   ota.sh kit CODENAME VERSION IMAGE OUT KIT NOTES CHANGELOG.json [MIN_VERSION_CODE]
#       KIT = the layout publish.sh uploads: the image, the full package and every delta file of OUT as hard links,
#       SHA256SUMS (the image line), notes.md and one file per channel of CHANNEL_LIST in KIT/channel/: an updater
#       channel from finish (with the delta entry of tools/release/delta.py when there is one), an installer channel
#       in the shape of its live file (the image, requires from the registry and the image, trial_only and a blobs set
#       the image does not list kept from the live file; a model without a live file yet, its first release with
#       updates, gets trial_only from the registry and needs the image's own blobs set, blobs_allow.txt or the list the
#       repo's recipe installs under the name its blobs.conf gives (the image's files byte for byte); LIVE_BETA = a
#       seed file or URL instead of the live file). Next: the signing computer signs KIT's small files (sign.sh), then verify.sh and publish.sh here.
# A model whose release is the computer installer (model.py KIND=computer, no updates) takes two steps only:
#   ota.sh kit CODENAME VERSION IMAGE OUT KIT NOTES
#       KIT = the image as a hard link, SHA256SUMS (the image line, also in OUT) and notes.md. Next: sign.sh.
#   ota.sh kit CODENAME VERSION IMAGE OUT KIT NOTES      (a release of Lumen OS Live alone, KIND=trial)
#       release/ota/check_finished.py on IMAGE, then KIT = system_dsu.img, a copy of IMAGE with an AVB hashtree footer behind
#       it (gsid of the stock system wants one; signed with a key that is made here and thrown away, nobody asks for it),
#       trial.sh out of vendors/<vendor>/trial.sh.in, SHA256SUMS of both (also in OUT) and notes.md. Next: sign.sh.
#   Every kit has BUILD_INFO.txt out of the receipt beside IMAGE (build_info.py), which source_gate.sh asks for.
#   ota.sh installer CODENAME VERSION IMAGE OUT KIT
#       after the signature: release/ota/pack_installer.sh writes model.py INSTALLER into KIT from the public
#       export's installer folder (INSTALLER_DIR, default $LUMEN_REPO/installer, LUMEN_REPO default ~/lumen-os) and
#       checks the pair (its name, release.conf, the image's version, SHA256SUMS + .sig). Then verify.sh, publish.sh.
set -uo pipefail
H=$(cd "$(dirname "$0")" && pwd); G=$(cd "$H/../.." && pwd)
CMD=${1:-}; C=${2:-}; V=${3:-}; IMG=${4:-}; OUT=${5:-}
die() { echo "${STEP:-OTA}_RED: $*"; exit 1; }
[ -n "$CMD" ] && [ -n "$C" ] && [ -n "$V" ] && [ -n "$IMG" ] && [ -n "$OUT" ] || { sed -n '3,39p' "$0"; exit 2; }
[ -f "$IMG" ] || die "no image $IMG"
eval "$(python3 -B "$H/model.py" "$C" "$V")" || die "model.py $C $V"
case $CMD:$KIND in
  *:ota|kit:computer|installer:computer|kit:trial) ;;
  *) die "$C has no update_engine updates (KIND=$KIND)" ;;
esac
sha() { if command -v sha256sum > /dev/null; then sha256sum < "$1" | cut -c1-64; else shasum -a 256 < "$1" | cut -c1-64; fi; }
cd "$G" || die "no tree $G"
finished() {  # the check of a finished image, for the ways on which no tool of release/ota asks it by itself (no ota table, Lumen OS Live)
  python3 -B release/ota/check_finished.py --model "$C" "$IMG" > "$OUT/finished.log" 2>&1 || { tail -20 "$OUT/finished.log"; die "check_finished"; }
  tail -1 "$OUT/finished.log"
}
policy() {  # what no image may be, for the way whose image has no signed receipt and cannot pass the whole check
  python3 -B release/ota/image_policy.py --model "$C" "$IMG" > "$OUT/policy.log" 2>&1 || { tail -20 "$OUT/policy.log"; die "image_policy"; }
  tail -1 "$OUT/policy.log"
}
build_info() {  # KIT: its BUILD_INFO.txt. A kit without one goes nowhere: source_gate.sh refuses it
  [ -f "$(dirname "$IMG")/summary.tsv" ] || { echo "note no receipt (summary.tsv) beside the image, so $1 has no BUILD_INFO.txt"; return; }
  python3 -B tools/release/build_info.py "$C" "$V" "$IMG" > "$1/BUILD_INFO.txt" 2> "$OUT/build_info.log" \
    || { cat "$OUT/build_info.log"; die "BUILD_INFO.txt"; }
}
trial_image() {  # IMAGE OUT_FILE: IMAGE with the AVB hashtree footer, as every released system_dsu.img has it
  local z w avb=tools/sign/third_party/avbtool.py
  z=$(wc -c < "$1" | tr -d ' ')
  [ $((z % 4096)) = 0 ] || die "the image is no multiple of 4096 bytes"
  w=$(mktemp -d "${TMPDIR:-/tmp}/lumen_dsu.XXXXXX") || die "mktemp"
  rm -f "$2"; cp "$1" "$2" && chmod 644 "$2" || die "copy of the image"
  openssl genrsa -out "$w/throwaway.pem" 4096 2> /dev/null || die "openssl genrsa"
  # room behind the image: its hash tree (less than a hundredth of it) and the footer, 1/40 and 64 blocks
  python3 -B "$avb" add_hashtree_footer --image "$2" --partition_name system --partition_size $((z + (z / 40 / 4096 + 64) * 4096)) \
    --do_not_generate_fec --hash_algorithm sha256 --algorithm SHA256_RSA4096 --key "$w/throwaway.pem" || die "hashtree footer"
  # avbtool looks for the partition by the name of the file
  ln -s "$(cd "$(dirname "$2")" && pwd)/$(basename "$2")" "$w/system.img"
  python3 -B "$avb" verify_image --image "$w/system.img" > /dev/null || die "avbtool verify_image"
  rm -rf "$w"
  head -c "$z" "$2" | cmp -s - "$1" || die "the first $z bytes of $(basename "$2") are not the image"
}

beta_json() {  # OUT OTA_JSON CHANGELOG LIVE WIRE CHANNEL V VCODE MODEL NAME SHA SIZE URL VF BS GIVEN IMAGE_FILE CODENAME: an Installer channel file
  python3 -B - "$@" <<'PY'
import json, sys, time, urllib.error, urllib.request
out, ota, cl, live, wire, chan, v, vc, model, name, sha, size, url, vf, bs, given, img, cn = (sys.argv[1:] + ["", "", ""])[:18]
info = json.load(open(ota, encoding="utf-8"))
text = json.load(open(cl, encoding="utf-8"))
assert set(text) >= {"en", "ru"}, "the changelog needs en and ru"
hops = []   # the redirects a request followed: GitHub redirects a file that exists, a 404 after one is not the file's own


class Hop(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        hops.append(newurl)
        return urllib.request.HTTPRedirectHandler.redirect_request(self, req, fp, code, msg, headers, newurl)


old, first = None, False
try:
    old = json.load(urllib.request.build_opener(Hop).open(live, timeout=60) if "://" in live else open(live, encoding="utf-8"))
except urllib.error.HTTPError as e:
    # a model's first release with updates has no live beta file yet: that is a 404 of the default URL itself (as in
    # channel_guard.py): not after a redirect, never a LIVE_BETA the caller gave, never another error
    if e.code == 404 and not given and not hops and e.geturl() == live:
        first = True
    else:
        sys.exit("no live %s (%s%s): give LIVE_BETA=<file or URL of the previous beta channel file>"
                 % (live, e, ", after a redirect to " + hops[-1] if hops else ""))
except Exception as e:
    sys.exit("no live %s (%s): give LIVE_BETA=<file or URL of the previous beta channel file>" % (live, e))
if not first and not isinstance(old, dict):
    sys.exit("live %s is not a JSON object (%s): give LIVE_BETA=<file or URL of the previous beta channel file>"
             % (live, type(old).__name__))
if first:
    # the first channel file of this model, nothing to keep: trial_only = the install from the trial is open nowhere
    # for the model (the registry and the in-trial installer's table, as the Installer's own list says it)
    sys.path.insert(0, "tools/devices")
    import installer_index
    ent = [e for e in installer_index.build(serial=1)["models"] if e["model"] == model and e["status"] == "supported"]
    if len(ent) != 1:
        sys.exit("no live %s and no supported Installer entry for %s: give LIVE_BETA=<file or URL of a beta channel file>" % (live, model))
    # an image whose line keeps its allow list under the name its blobs.conf gives lists its set there: taken only when
    # the image carries, byte for byte, the files the repo's own recipe for the model installs (nothing of the image is
    # parsed or run). Looked up here only, on the first file of a model (the exact 404, no LIVE_BETA): a model with a
    # live file or a seed never reads it
    if not bs.split():
        sys.path.insert(0, "release/ota")
        try:
            import make_manifest
            bs = " ".join(make_manifest.named_blobs_sets(img, cn))
        except Exception as e:
            sys.exit("no live %s and the image lists no blobs set (and is not the image of the repo's recipe for %s: %s): "
                     "give LIVE_BETA=<file or URL of a beta channel file>" % (live, cn, e))
    if not bs.split():
        sys.exit("no live %s and the image lists no blobs set: give LIVE_BETA=<file or URL of a beta channel file>" % live)
    old = {"version_code": 0, "trial_only": not any(i["install"] for i in ent[0]["stock"]), "requires": {"blobs_set": []}}
else:
    assert old["device"] == wire and old["channel"] == chan and old["model"] == model, old
    assert int(vc) > old["version_code"], "version_code %s is not above the live %s" % (vc, old["version_code"])
m = {"schema": 1, "device": wire, "channel": chan, "published_utc": int(time.time()), "version": v,
     "version_code": int(vc), "build_utc": info["timestamp"], "build_id": info["build_id"],
     # the blobs set the in-trial installer binds: the image's own list, else (an image without a blobs reader list,
     # the X50 line) the set the live file of this channel names
     "requires": {"vendor_incremental": vf.split(), "min_version_code": 0,
                  "blobs_set": bs.split() or old["requires"]["blobs_set"]},
     "model": model, "trial_only": old["trial_only"],
     "image": {"name": name, "size": int(size), "sha256": sha, "url": url},
     "changelog": {"en": text["en"], "ru": text["ru"]}, "packages": []}
open(out, "w", encoding="utf-8").write(json.dumps(m, indent=2, ensure_ascii=False) + "\n")
print(chan + " channel file: trial_only %s %s, requires %s"
      % (m["trial_only"], "from the registry (the first channel file of the model)" if first else "kept from the live file", m["requires"]))
PY
}

case $CMD in
unsigned)
  STEP=UNSIGNED
  rm -rf "$OUT"; mkdir -p "$OUT" || die "mkdir $OUT"
  if [ "$OTA_CONF" = yes ]; then
    python3 -B release/ota/make_ota.py --device "$C" unsigned --new "$IMG" --version "$V" --out "$OUT" \
      --threads "${OTA_THREADS:-8}" > "$OUT/make_ota.log" 2>&1 || { tail -20 "$OUT/make_ota.log"; die "make_ota unsigned"; }
    python3 -B release/ota/sign_payload.py --device "$C" "$OUT" --image "$IMG" --check-only > "$OUT/payload_check.log" 2>&1
  else
    finished
    # the payload's max timestamp is the time of now: never below the build any unit runs
    python3 -B release/ota/make_ota.py unsigned --new "$IMG" --version "$V" --timestamp "$(date +%s)" \
      --super-group "$SUPER_GROUP" --out "$OUT" --threads "${OTA_THREADS:-8}" > "$OUT/make_ota.log" 2>&1 \
      || { tail -20 "$OUT/make_ota.log"; die "make_ota unsigned"; }
    python3 -B release/ota/sign_payload.py "$OUT" --image "$IMG" --check-only > "$OUT/payload_check.log" 2>&1
  fi
  cat "$OUT/payload_check.log"
  grep -qE "^PAYLOAD_CHECK_OK ($C|$WIRE)$" "$OUT/payload_check.log" || die "payload check"
  [ "$(od -An -tx1 -v "$OUT/payload.hash" | tr -d ' \n')" = "$(awk '/^PAYLOAD_DIGEST /{print $2}' "$OUT/payload_check.log")" ] \
    && [ "$(od -An -tx1 -v "$OUT/metadata.hash" | tr -d ' \n')" = "$(awk '/^METADATA_DIGEST /{print $2}' "$OUT/payload_check.log")" ] \
    || die "payload.hash / metadata.hash differ from the recomputed digests"
  echo "$(sha "$IMG")  $IMAGE" > "$OUT/SHA256SUMS"
  echo "UNSIGNED_OK $C $TAG image $(cut -c1-64 "$OUT/SHA256SUMS") $(wc -c < "$IMG" | tr -d ' ')"
  ;;
finish)
  STEP=FINISH; CL=${6:-}
  [ -f "$CL" ] || die "no changelog JSON"
  for f in payload.sig metadata.sig ota.json; do [ -s "$OUT/$f" ] || die "no $OUT/$f (sign.sh --digests first)"; done
  if [ "$OTA_CONF" = yes ]; then
    python3 -B release/ota/make_ota.py --device "$C" finish --out "$OUT" > "$OUT/finish.log" 2>&1 \
      || { tail -20 "$OUT/finish.log"; die "make_ota finish"; }
  else
    python3 -B release/ota/make_ota.py finish --out "$OUT" --cert "$CERT" --name "$FULL" > "$OUT/finish.log" 2>&1 \
      || { tail -20 "$OUT/finish.log"; die "make_ota finish"; }
  fi
  [ -s "$OUT/$FULL" ] || die "make_ota finish wrote no $FULL"
  if [ "$OTA_CONF" != yes ]; then
    python3 -B release/ota/check_release_assets.py "$IMG" "$OUT/$FULL" > "$OUT/release_assets.log" 2>&1 \
      || { tail -20 "$OUT/release_assets.log"; die "check_release_assets (the image and the package)"; }
    echo "ok   check_release_assets: the image and the package"
  fi
  W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_ota.XXXXXX"); : "${W:?}"; trap 'rm -rf "$W"' EXIT
  if command -v delta_generator > /dev/null && [ -f "$OUT/payload.bin" ]; then
    openssl x509 -in "$CERT" -pubkey -noout > "$W/own.pem" || die "certificate"
    delta_generator --in_file="$OUT/payload.bin" --public_key="$W/own.pem" > /dev/null 2>&1 \
      && echo "ok   the payload verifies with the $C OTA certificate" || die "the payload does not verify with $CERT"
    if [ -n "$SIBLING_CERT" ]; then
      openssl x509 -in "$SIBLING_CERT" -pubkey -noout > "$W/sib.pem"
      ! delta_generator --in_file="$OUT/payload.bin" --public_key="$W/sib.pem" > /dev/null 2>&1 \
        && echo "ok   the sibling certificate refuses it" || die "the payload verifies with the sibling $SIBLING_CERT"
    fi
  else
    echo "note no delta_generator or payload.bin here: the payload signature is checked by verify.sh where it is"
  fi
  if command -v ota_extractor > /dev/null && [ -f "$OUT/payload.bin" ]; then
    # ota_extractor opens <output_dir>/system.img and never creates the folder itself
    mkdir -p "$W/x" || die "mkdir $W/x"
    ota_extractor --payload "$OUT/payload.bin" --output_dir "$W/x" --partitions system > "$W/x.log" 2>&1 \
      || { tail -5 "$W/x.log"; die "ota_extractor"; }
    [ "$(sha "$W/x/system.img")" = "$(sha "$IMG")" ] && echo "ok   ota_extractor rebuilds the image byte for byte" \
      || die "the payload does not rebuild $IMG"
    rm -rf "$W/x"
  fi
  rm -f "$OUT/payload.unsigned.bin"
  rm -rf "$OUT/channel"; mkdir -p "$OUT/channel"
  BID=$(python3 -B -c "import json,sys; print(json.load(open(sys.argv[1]))['build_id'])" "$OUT/ota.json" 2>/dev/null || true)
  for cs in $CHANNEL_LIST; do
    CH=${cs%%:*}; [ "${cs#*:}" = updater ] || continue
    if [ "$OTA_CONF" = yes ]; then
      python3 -B release/ota/make_manifest.py --device "$C" --image "$IMG" --full "$OUT/$FULL" --changelog "$CL" \
        --channel "$CH" --out "$OUT/channel" --unsigned ${MIN_VERSION_CODE:+--min-version-code "$MIN_VERSION_CODE"} \
        > "$OUT/manifest_$CH.log" 2>&1 || { tail -20 "$OUT/manifest_$CH.log"; die "make_manifest $CH"; }
    else
      TS=$(python3 -B -c "import json,sys; print(json.load(open(sys.argv[1]))['timestamp'])" "$OUT/ota.json") || die "timestamp of ota.json"
      BID=$(cd release/ota && python3 -B -c "import ota_conf, sys; p = ota_conf.image_props(sys.argv[1]); print(p.get('ro.lumen.build_id') or p['ro.lumen.build_id'])" "$IMG") \
        || die "the build id of the image"
      VARGS=$(python3 -B tools/devices/devices.py get "$C" vendor_firmware | tr ' ' '\n' | sed 's/^/--vendor /' | tr '\n' ' ')
      BARGS=$(cd release/ota && python3 -B -c "import make_manifest, sys; print(' '.join('--blobs-set ' + b for b in make_manifest.blobs_sets(sys.argv[1])))" "$IMG")
      # shellcheck disable=SC2086
      python3 -B release/ota/make_manifest.py --version "$V" --version-code "$VCODE" --build-id "$BID" --build-utc "$TS" \
        --image "$IMG" --full "$OUT/$FULL" --changelog "$CL" --channel "$CH" --out "$OUT/channel" --unsigned $VARGS $BARGS \
        ${MIN_VERSION_CODE:+--min-version-code "$MIN_VERSION_CODE"} > "$OUT/manifest_$CH.log" 2>&1 \
        || { tail -20 "$OUT/manifest_$CH.log"; die "make_manifest $CH"; }
    fi
    [ -s "$OUT/channel/update-$CH.json" ] && [ ! -e "$OUT/channel/update-$CH.json.sig" ] || die "manifest files of $CH"
  done
  echo "FINISH_OK $C $TAG $FULL $(sha "$OUT/$FULL") ${BID:+build $BID}"
  ;;
kit)
  STEP=KIT; K=${6:-}; NOTES=${7:-}; CL=${8:-}
  if [ "$KIND" = computer ]; then
    [ -n "$K" ] && [ -f "$NOTES" ] || die "usage: kit CODENAME VERSION IMAGE OUT KIT NOTES"
    [ "$(basename "$IMG")" = "$IMAGE" ] || [ ! -e "$K/$IMAGE" ] || die "$K/$IMAGE exists and is not $IMG"
    rm -rf "$K"; mkdir -p "$K" "$OUT" || die "mkdir $K"
    policy
    ln -f "$IMG" "$K/$IMAGE" || die "link into $K (one file system)"
    echo "$(sha "$IMG")  $IMAGE" > "$OUT/SHA256SUMS"; cp "$OUT/SHA256SUMS" "$K/SHA256SUMS"; cp "$NOTES" "$K/notes.md"
    build_info "$K"
    python3 -B release/ota/check_publish.py --files "$K/notes.md" "$K/SHA256SUMS" > "$K.check_publish.log" 2>&1 \
      || { tail -5 "$K.check_publish.log"; die "check_publish"; }
    (cd "$K" && { command -v sha256sum > /dev/null && sha256sum -c --strict SHA256SUMS || shasum -a 256 -c SHA256SUMS; }) \
      || die "SHA256SUMS of $K"
    echo "KIT_OK $C $TAG $K"; exit 0
  fi
  if [ "$KIND" = trial ]; then
    [ -n "$K" ] && [ -f "$NOTES" ] || die "usage: kit CODENAME VERSION IMAGE OUT KIT NOTES"
    rm -rf "$K"; mkdir -p "$K" "$OUT" || die "mkdir $K"
    finished
    trial_image "$IMG" "$K/system_dsu.img"
    build_info "$K"
    S=$(wc -c < "$K/system_dsu.img" | tr -d ' '); I=$(sha "$K/system_dsu.img")
    LABEL=$(python3 -B tools/devices/devices.py get "$C" name) || die "name of $C"
    TRIAL=vendors/$(python3 -B tools/devices/devices.py get "$C" vendor)/trial.sh.in
    [ -f "$TRIAL" ] || die "no $TRIAL, the start of a trial on the stock system of this vendor"
    sed -e "s/@LABEL@/$LABEL ($MODEL)/" -e "s/@NAME@/$NAME/" -e "s/@MODEL@/$MODEL/" -e "s/@VERSION@/$V/" -e "s/@SHA256@/$I/" \
        -e "s/@BUILD_ID@/$(sed -n 's/^build_id=//p' "$K/BUILD_INFO.txt")/" -e "s/@SIZE@/$S/" -e "s/@SIZE_KIB@/$(((S + 1023) / 1024))/" \
        "$TRIAL" > "$K/trial.sh"
    ! grep -q '@[A-Z_0-9]*@' "$K/trial.sh" && grep -qx "MODEL=$MODEL" "$K/trial.sh" && sh -n "$K/trial.sh" || die "trial.sh"
    printf '%s  system_dsu.img\n%s  trial.sh\n' "$I" "$(sha "$K/trial.sh")" > "$K/SHA256SUMS"
    cp "$K/SHA256SUMS" "$OUT/SHA256SUMS"; cp "$NOTES" "$K/notes.md"
    python3 -B release/ota/check_publish.py --files "$K/notes.md" "$K/SHA256SUMS" "$K/trial.sh" > "$K.check_publish.log" 2>&1 \
      || { tail -5 "$K.check_publish.log"; die "check_publish"; }
    echo "KIT_OK $C $TAG $K"; exit 0
  fi
  [ -n "$K" ] && [ -f "$NOTES" ] && [ -f "$CL" ] || die "usage: kit CODENAME VERSION IMAGE OUT KIT NOTES CHANGELOG"
  [ -s "$OUT/$FULL" ] && [ -s "$OUT/SHA256SUMS" ] || die "run unsigned + finish first"
  rm -rf "$K"; mkdir -p "$K/channel" || die "mkdir $K"
  ln -f "$IMG" "$K/$IMAGE" && ln -f "$OUT/$FULL" "$K/$FULL" && ln -f "$OUT/${FULL%-ota.zip}-payload_metadata.bin" "$K/" \
    || die "links into $K (one file system)"
  for f in "$OUT"/*-from-*-ota.zip "$OUT"/*-from-*-payload_metadata.bin; do [ -f "$f" ] && ln -f "$f" "$K/"; done
  cp "$OUT/SHA256SUMS" "$K/SHA256SUMS"; cp "$NOTES" "$K/notes.md"
  build_info "$K"
  CF=""
  for cs in $CHANNEL_LIST; do
    CH=${cs%%:*}; CF="$CF $K/channel/update-$CH.json"
    if [ "${cs#*:}" = updater ]; then
      [ -s "$OUT/channel/update-$CH.json" ] || die "no $OUT/channel/update-$CH.json (finish first)"
      cp "$OUT/channel/update-$CH.json" "$K/channel/"; continue
    fi
    LIVE=${LIVE_BETA:-https://github.com/$REPO/releases/download/$MANIFEST_TAG/update-$CH.json}
    VF=$(python3 -B tools/devices/devices.py get "$C" vendor_firmware) || die "vendor_firmware of $C"
    BS=$(cd release/ota && python3 -B -c "import make_manifest, sys; print(' '.join(make_manifest.blobs_sets(sys.argv[1])))" "$IMG") || die "blobs set of the image"
    ISHA=$(sha "$IMG"); ISIZE=$(wc -c < "$IMG" | tr -d ' '); IURL=https://github.com/$REPO/releases/download/$TAG/$IMAGE
    beta_json "$K/channel/update-$CH.json" "$OUT/ota.json" "$CL" "$LIVE" "$WIRE" "$CH" "$V" "$VCODE" "$MODEL" "$IMAGE" "$ISHA" "$ISIZE" "$IURL" "$VF" "$BS" "${LIVE_BETA:+given}" "$IMG" "$C" || die "the Installer channel file $CH"
  done
  # shellcheck disable=SC2086
  python3 -B release/ota/check_publish.py --files "$K/notes.md" "$K/SHA256SUMS" $CF > "$K.check_publish.log" 2>&1 \
    || { tail -5 "$K.check_publish.log"; die "check_publish"; }
  (cd "$K" && ls -la && { command -v sha256sum > /dev/null && sha256sum -c --strict SHA256SUMS || shasum -a 256 -c SHA256SUMS; }) \
    || die "SHA256SUMS of $K"
  echo "KIT_OK $C $TAG $K"
  ;;
installer)
  STEP=INSTALLER; K=${6:-}
  [ "$KIND" = computer ] && [ -n "$K" ] || die "usage: installer CODENAME VERSION IMAGE OUT KIT (a computer release)"
  [ -f "$K/$IMAGE" ] && [ -f "$K/SHA256SUMS" ] && [ -f "$K/SHA256SUMS.sig" ] || die "kit first, then sign.sh"
  [ "$(sha "$K/$IMAGE")" = "$(sha "$IMG")" ] || die "$K/$IMAGE is not $IMG"
  ID=${INSTALLER_DIR:-${LUMEN_REPO:-$HOME/lumen-os}/installer}
  [ -d "$ID" ] || die "no installer folder $ID (the public export)"
  rm -f "$K/$INSTALLER"
  bash release/ota/pack_installer.sh "$K/$IMAGE" "$K" --installer "$ID" > "$K.installer.log" 2>&1 \
    || { tail -5 "$K.installer.log"; die "pack_installer"; }
  [ -s "$K/$INSTALLER" ] || die "pack_installer wrote no $INSTALLER"
  echo "INSTALLER_OK $C $TAG $INSTALLER $(sha "$K/$INSTALLER")"
  ;;
*) sed -n '3,39p' "$0"; exit 2 ;;
esac
