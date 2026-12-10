#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# model_mutate.sh: every mutant of the release facts (model.py, the data they read, the scripts that use them) must
# turn test/model_test.py red. Each mutant runs in a scratch tree: links to this tree, with tools/release and the
# Z9X model folder copied, so the tree itself is never edited. Ends MUTANTS_OK N/N or MUTANTS_RED.
set -eu
G=$(cd "$(dirname "$0")/../../.." && pwd)
T=$(mktemp -d "${TMPDIR:-/tmp}/model_mutate.XXXXXX"); : "${T:?}"
trap 'rm -rf "$T"' EXIT
farm() {  # the scratch tree: every top entry a link, tools/ and devices/ one level deeper, two folders copied
  rm -rf "$T/g"; mkdir -p "$T/g/tools" "$T/g/devices"
  for e in "$G"/* "$G"/.[!.]*; do
    [ -e "$e" ] || continue
    case ${e##*/} in tools|devices|.git) ;; *) ln -s "$e" "$T/g/${e##*/}" ;; esac
  done
  for e in "$G"/tools/*; do [ "${e##*/}" = release ] || ln -s "$e" "$T/g/tools/${e##*/}"; done
  for e in "$G"/devices/*; do [ "${e##*/}" = g0082 ] || ln -s "$e" "$T/g/devices/${e##*/}"; done
  cp -R "$G/tools/release" "$T/g/tools/release"; cp -R "$G/devices/g0082" "$T/g/devices/g0082"
}
farm
python3 -B "$T/g/tools/release/test/model_test.py" > "$T/base.log" 2>&1 || { tail -20 "$T/base.log"; echo "MUTANTS_RED: the test is red on the unchanged tree"; exit 1; }
n=0; k=0
while IFS=$'\t' read -r file old new; do
  case $file in \#*|"") continue ;; esac
  farm; n=$((n + 1))
  python3 - "$T/g/$file" "$old" "$new" <<'PY' || { echo "MUTANT $n: anchor not found once in $file: $old"; exit 1; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(old, new))
PY
  if python3 -B "$T/g/tools/release/test/model_test.py" > "$T/m.log" 2>&1; then
    echo "SURVIVED $n $file: $old"
  else
    k=$((k + 1)); echo "killed $n $file: $(grep -m1 -E '^(FAIL|ERROR):' "$T/m.log" || tail -1 "$T/m.log")"
  fi
done << 'M'
# file	text	mutant
tools/release/model.py	chans = [(stage, "updater")] if beta == stage else	chans = [(stage, "installer")] if beta == stage else
tools/release/model.py	[(stage, "updater")] if beta == stage else [(beta, "installer"), (stage, "updater")]	[(beta, "installer"), (stage, "updater")]
tools/release/model.py	chans = [(beta, "updater")]	chans = [(beta, "installer")]
tools/release/model.py	"OTA_KEY": os.path.join(keys, "ota.pk8")	"OTA_KEY": os.path.join(keys, "ota", "ota.pk8")
tools/release/model.py	        out["CERT"] = os.path.join(G, certs[0])	        pass
tools/release/model.py	out["IMAGE"] = out.pop("IMAGE_PATTERN").replace("{version}", version)	out["IMAGE"] = "lumen-os-%s-%s-nogms-system.img" % (prefix, version)
tools/release/model.py	"SUPER_GROUP": sg}	"SUPER_GROUP": ""}
tools/release/model.py	"WIRE": d["ota_wire_id"]	"WIRE": "public"
tools/release/model.py	out = {"IMAGE_PATTERN": cat["image"], "MANIFEST_TAG": tag}	out = {"IMAGE_PATTERN": cat["image"], "MANIFEST_TAG": d["ota_wire_id"]}
tools/release/model.py	"OTA_CONF": "no"	"OTA_CONF": "yes"
devices/g0082/model.toml	'var.SUPER_GROUP' = 'group_oem=4613734400'	'var.SUPER_GROUP' = 'group_oem=4613734401'
tools/release/sign.sh	KEY=${OTA_KEY:-$KEYS/ota/ota.pk8}	KEY=$KEYS/ota/ota.pk8
tools/release/sign.sh	assert m["channel"] == sys.argv[5]	assert m["channel"].startswith(sys.argv[2])
tools/release/verify.sh	if shape == "installer":	if ch.endswith("-beta"):
tools/release/ota.sh	    CH=${cs%%:*}; [ "${cs#*:}" = updater ] || continue	    CH=${cs%%:*}
tools/release/ota.sh	      --super-group "$SUPER_GROUP" --out	      --out
tools/release/ota.sh	--cert "$CERT" --name "$FULL"	--cert "$CERT"
tools/release/ota.sh	    python3 -B release/ota/check_release_assets.py "$IMG" "$OUT/$FULL"	    true "$IMG" "$OUT/$FULL"
tools/release/model.py	"recovery-block": "computer"}	"recovery-block": "trial"}
tools/release/model.py	+ "-installer.zip"	+ "-nogms-installer.zip"
tools/release/model.py	("SHA256SUMS", "SHA256SUMS.sig", out["INSTALLER"], out["IMAGE"])	("SHA256SUMS", "SHA256SUMS.sig", out["IMAGE"])
tools/release/model.py	            out["CERT"] = out.pop("CATALOG_CERT")	            pass
tools/release/model.py	"OTA_KEY": os.path.join(os.path.expanduser(d["keys_dir"]), "ota", "ota.pk8")}	"OTA_KEY": os.path.join(os.path.expanduser(d["keys_dir"]), "ota.pk8")}
tools/release/model.py	        prefix = layered.effective	        prefix = prefix or layered.effective
tools/release/ota.sh	  *:ota|kit:computer|installer:computer) ;;	  *:ota|*:computer) ;;
tools/release/ota.sh	    ln -f "$IMG" "$K/$IMAGE" || die "link into $K (one file system)"	    cp "$IMG" "$K/$IMAGE" || die "link into $K (one file system)"
tools/release/ota.sh	    echo "$(sha "$IMG")  $IMAGE" > "$OUT/SHA256SUMS"	    echo "$(sha "$IMG")  $(basename "$IMG")" > "$OUT/SHA256SUMS"
tools/release/ota.sh	  [ -f "$K/$IMAGE" ] && [ -f "$K/SHA256SUMS" ] && [ -f "$K/SHA256SUMS.sig" ] || die	  [ -f "$K/$IMAGE" ] && [ -f "$K/SHA256SUMS" ] || die
tools/release/verify.sh	if [ "$KIND" = trial ]; then want="system_dsu.img trial.sh"; else want="$IMAGE"; fi	if [ "$KIND" = ota ]; then want="$IMAGE"; else want="system_dsu.img trial.sh"; fi
tools/release/verify.sh	pack_installer.sh" --check "$DIR/$INSTALLER" "$DIR/$IMAGE"	pack_installer.sh" --check "$DIR/$IMAGE" "$DIR/$IMAGE"
tools/release/model.py	if not sm or sm.group(1) != REPO or sm.group(2) != tag:	if not sm or sm.group(1) != REPO:
tools/release/model.py	if not sm or sm.group(1) != REPO or sm.group(2) != tag:	if not sm or sm.group(2) != tag:
tools/release/model.py	if not sm or sm.group(1) != REPO or sm.group(2) != tag:	if False:
tools/release/model.py	if sm.group(3) in [ch for ch, _ in chans]:	if False:
tools/release/model.py	out["STABLE_CHANNEL"] = sm.group(3)	out["STABLE_CHANNEL"] = sm.group(3).replace("-nogms", "-test")
tools/release/model.py	out["STABLE_FILES"] = "update-%s.json update-%s.json.sig" % (sm.group(3), sm.group(3))	out["STABLE_FILES"] = "update-%s.json" % sm.group(3)
devices/g0082/model.toml	stable_manifest = 'https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x/update-public-nogms.json'	stable_manifest = 'https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x/update-public.json'
tools/release/publish.sh	case " $CHANNELS " in *" update-$STABLE_CHANNEL.json "*)	case " $CHANNELS " in *" update-$STABLE_CHANNEL.sig "*)
tools/release/publish.sh	LATEST=$(latest) || die	LATEST=z9x-1.0.10 || die
M
[ $n -gt 0 ] && [ $k = $n ] && echo "MUTANTS_OK $k/$n" || { echo "MUTANTS_RED $k/$n"; exit 1; }
