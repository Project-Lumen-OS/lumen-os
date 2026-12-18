#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the X50 family model table (vendors/xgimi/modules/lumen-hal GmpfModel / GmpfHash) and its two users,
# LumenEyeGuard (Device, Gmpf) and LumenProjector (Gmpf, its remote pairing starts behind App.isX50 since lumen-remote):
# each edit below lets one model's image run on another
# model, gives a model another model's interface hash rule, or ignores ro.xgimi.modelname; the host suites of both apps
# (vendors/xgimi/apps/eyeguard/test/run.sh, apps/LumenProjector/host/activity/test/run.sh) must turn red on each, and pass unmutated.
#   sh tools/devices/test/gmpf_model_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/gmpf_model_mutate.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
PASS=0
FAIL=0
H=vendors/xgimi/modules/lumen-hal/src/org/lumen/hal
# a scratch tree: the apps the edits touch are copies (the X50 menu app is apps/LumenProjector/host/activity with its
# vendor part, the one projector app since 0c325f033), every other app folder and tools are links to this tree
setup() {
  : "${W:?}"
  rm -rf "$W/t"; mkdir -p "$W/t/apps"
  for a in eyeguard LumenProjector tvinput core; do
    cp -R "$G/apps/$a" "$W/t/apps/$a"
    find "$W/t/apps/$a" -type d -name build -prune -exec rm -rf {} +
  done
  for a in "$G"/apps/*; do [ -e "$W/t/apps/${a##*/}" ] || ln -s "$a" "$W/t/apps/${a##*/}"; done
  cp -R "$G/devices" "$W/t/devices"
  # the whole vendor layer as a copy (the XGIMI half of LumenEyeGuard, lumen-hal GmpfModel, the mt9681 adapter), without
  # build outputs; one cp into a fresh folder (a cp -R into an existing t/vendors would nest it as t/vendors/vendors)
  cp -R "$G/vendors" "$W/t/vendors"
  find "$W/t/vendors" -type d -name build -prune -exec rm -rf {} +
  # the tree the base pin of every line points into (SerialKeysTest reads lineage/bases/*/base.sha256 and its table)
  ln -s "$G/lineage" "$W/t/lineage"
  ln -s "$G/tools" "$W/t/tools"
}
suites() {
  sh "$W/t/vendors/xgimi/apps/eyeguard/test/run.sh" > "$W/out" 2>&1 && sh "$W/t/apps/LumenProjector/host/activity/test/run.sh" >> "$W/out" 2>&1
}
# name file old new
mut() {
  setup
  name=$1; f=$2; old=$3; new=$4
  if ! python3 -B - "$W/t/$f" "$old" "$new" <<'PY'
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
open(p, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "FAIL $name (edit not applied)"; return; fi
  if suites; then FAIL=$((FAIL + 1)); echo "FAIL $name (suites still green)"; else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
setup
if ! suites; then echo "FAIL unmutated suites are red"; tail -20 "$W/out"; exit 1; fi
mut any_codename "$H/GmpfModel.java" 'if (g.codename.equals(d) && g.model.equals(b)) return g;' 'if (g.model.equals(b)) return g;'
mut any_model "$H/GmpfModel.java" 'if (g.codename.equals(d) && g.model.equals(b)) return g;' 'if (g.codename.equals(d)) return g;'
mut modelname_ignored "$H/GmpfModel.java" 'if (!m.isEmpty() && !m.equals(b)) return null;' ''
mut rs30_x50_hash "$H/GmpfModel.java" 'RS30_ULTRA_MAX("g0155", "G0155", GmpfHash.RS30_RULE, "")' 'RS30_ULTRA_MAX("g0155", "G0155", GmpfHash.X50_RULE, "")'
mut rs30_codename_x50 "$H/GmpfModel.java" 'RS30_ULTRA_MAX("g0155", "G0155"' 'RS30_ULTRA_MAX("g0111", "G0155"'
mut unknown_gets_x50 "$H/GmpfModel.java" '        return HashRule.NONE;' '        return GmpfHash.X50_RULE;'
mut x50_v1254_rs30 "$H/GmpfHash.java" 'RS30_RULE = new HashRule(RS30);' 'RS30_RULE = new HashRule(RS30, X50_V1254_FIRMWARE, X50_V1254);'
mut rs30_hash_wrong "$H/GmpfHash.java" 'RS30 = "3a8aa5e6c42eb994e5922a154ac5a0bae146628f"' 'RS30 = "3a8aa5e6c42eb994e5922a154ac5a0bae1466280"'
mut eye_hash_fixed vendors/xgimi/apps/eyeguard/src/org/lumen/x50/eyeguard/Gmpf.java 'GmpfModel.ruleOf(App.bootModel())' 'GmpfModel.ruleOf("G0111")'
mut menu_hash_fixed vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Gmpf.java 'GmpfModel.ruleOf(App.bootModel())' 'GmpfModel.ruleOf("G0111")'
mut eye_any_device vendors/xgimi/apps/eyeguard/src/org/lumen/x50/eyeguard/Device.java 'if (GmpfModel.of(lumenDevice, bootModel, model) != null) return Fit.OWN;' 'if (GmpfModel.ruleOf(bootModel) != org.lumen.hal.HashRule.NONE) return Fit.OWN;'
mut family_none "$H/GmpfModel.java" 'if (g.codename.equals(d)) return true;' 'if (false) return true;'
mut family_any "$H/GmpfModel.java" 'if (g.codename.equals(d)) return true;' 'if (!d.isEmpty()) return true;'
mut titan_x50_rule "$H/GmpfModel.java" 'TITAN_NOIR_PRO("h0062", "H0062", GmpfHash.TITAN_RULE, "hd_server2")' 'TITAN_NOIR_PRO("h0062", "H0062", GmpfHash.X50_RULE, "hd_server2")'
mut titan_codename_x50 "$H/GmpfModel.java" 'TITAN_NOIR_PRO("h0062", "H0062"' 'TITAN_NOIR_PRO("g0111", "H0062"'
mut titan_max_x50_rule "$H/GmpfModel.java" 'TITAN_NOIR_MAX("h0063", "H0063", GmpfHash.TITAN_RULE' 'TITAN_NOIR_MAX("h0063", "H0063", GmpfHash.X50_RULE'
mut titan_max_codename_pro "$H/GmpfModel.java" 'TITAN_NOIR_MAX("h0063", "H0063"' 'TITAN_NOIR_MAX("h0062", "H0063"'
mut titan_v1299_everywhere "$H/GmpfHash.java" 'X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);' 'X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338, "v1.2.99", "ad74d059b11cf5c5816cff11e285f8ec3bdc9270");'
mut titan_v1299_any_fw "$H/GmpfHash.java" 'TITAN_V1299_FIRMWARE = "v1.2.99";' 'TITAN_V1299_FIRMWARE = "v1.2.64";'
mut remote_any_device apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java '        return GmpfModel.of(SystemProperties.get("ro.lumen.device", ""),' '        return GmpfModel.ruleOf(bootModel()) != org.lumen.hal.HashRule.NONE || GmpfModel.of(SystemProperties.get("ro.lumen.device", ""),'
echo "gmpf_model_mutate: $PASS killed, $FAIL survived"
[ "$FAIL" = 0 ]
