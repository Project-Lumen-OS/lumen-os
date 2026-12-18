#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Static test: the XGIMI Z9X (registry horse_popular, model G0082) and the XGIMI X50 Ultra (registry g0111, model
# G0111) stay apart everywhere the tree names them. Both report ro.product.device horse_popular and their fastbootd
# answers the same product, so every tool must key on the model (ro.boot.xgimi.modelname), never on those. Reads the
# tree only (no projector, no network, no key folder):
#   bash tools/devices/test/x50_z9x_separation.sh
# registry   identify (horse_popular, G0111) = g0111, (horse_popular, G0082) = horse_popular, another model of
#            horse_popular = none (never the Z9X); models, hardware, installer ids, key folders and prop namespaces
#            apart; the fastbootd product is shared (so it is never the key)
# installer  the x50 and z9x profiles: model, board, own certificate, image token, LUMEN_PROP; x50 on the Z9X's
#            product image by FAMILY (no FB_PRODUCT of its own); restore file XR04E (the Z9X's is XR03D);
#            check-installer passes
# keys       devices/g0111/certs: platform, ota, ota_next three own keys (public key, not only the certificate,
#            differs from every other certificate of the tree: the Z9X release set, the test keys, the HB, the
#            Play 6, the installer's); the installer's x50 certificate is devices/g0111's ota one; FINGERPRINTS.txt
#            is right; no private key in the tree
# image      x50_prop.txt names the X50 (ro.lumen.device g0111 = the profile's LUMEN_PROP, ro.lumen.model G0111,
#            ro.lumen.image_family not z9x), has no Z9X OTA row (manifest URL, partition list) and its recipe never takes
#            the Z9X updater or the Z9X arm64 layer
# OTA        (open since 2026-11-14) g0111 / g0100 update through release/ota with their own wire ids, channels
#            and otacerts.zip; the public prop files read the updater's beta channel on the tag x50 (never the
#            installer's update-<id>-beta.json, never releases/latest); test images and the TITANs have no updater;
#            the Z9X manifests and the Z9X updater name only the device z9x; check-wire passes
# Exit status 0 only when every check passes.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
CONF=$G/installer/lib/devices.conf
PASS=0; FAIL=0
ok() { PASS=$((PASS + 1)); echo "ok   $1"; }
no() { FAIL=$((FAIL + 1)); echo "FAIL $1"; }
check() {  # name command...: passes when the command exits 0
  local n=$1; shift
  if "$@"; then ok "$n"; else no "$n"; fi
}
py() { python3 -B "$G/tools/devices/devices.py" --root "$G" "$@"; }
reg() { py get "$1" "$2"; }
conf() { awk -v k="$1.$2=" '{ sub(/\r$/, "") } index($0, k) == 1 { print substr($0, length(k) + 1) }' "$CONF"; }
X=$(reg g0111 installer_id); Z=$(reg g0082 installer_id)
[ "$X" = x50 ] && [ "$Z" = z9x ] || { echo "installer ids: g0111 '$X', g0082 '$Z'"; exit 1; }

# ---------------------------------------------------------------- registry
check identify_x50 test "$(py identify horse_popular G0111)" = "$(printf 'g0111\tsupported')"
check identify_z9x test "$(py identify horse_popular G0082)" = "$(printf 'g0082\tsupported')"
check identify_other_model_none eval '! py identify horse_popular G0000 >/dev/null 2>&1'
check registry_same_family test "$(reg g0111 family)" = horse_popular
check registry_models_apart test "$(reg g0111 models)" = G0111 -a "$(reg g0082 models)" = G0082
check registry_hardware_apart test "$(reg g0111 hardware)" != "$(reg g0082 hardware)"
check registry_fastboot_product_shared test "$(reg g0111 fastboot_product)" = "$(reg g0082 fastboot_product)"
check registry_keys_apart test "$(reg g0111 keys_dir)" = "~/.lumen-keys/g0111" -a "$(reg g0082 keys_dir)" != "$(reg g0111 keys_dir)"
check registry_validate eval 'py validate >/dev/null'

# ---------------------------------------------------------------- installer profiles
check profile_models test "$(conf "$X" MODEL) $(conf "$Z" MODEL)" = "G0111 G0082"
check profile_boards test "$(conf "$X" BOARD)" = "$(reg g0111 hardware)" -a "$(conf "$Z" BOARD)" = "$(reg g0082 hardware)"
check profile_x50_family test "$(conf "$X" FAMILY)" = "$Z" -a -z "$(conf "$X" FB_PRODUCT)" -a -n "$(conf "$Z" FB_PRODUCT)"
check profile_z9x_no_family test -z "$(conf "$Z" FAMILY)"
check profile_x50_restore_file test "$(conf "$X" RESTORE_BIN)" = XGIMI_HORSEPOPULAR_XR04E.bin
check profile_no_other_xr04e eval '! grep -v -e "^#" -e "^$X\." "$CONF" | grep -q XR04E'
check profile_lumen_prop test "$(conf "$X" LUMEN_PROP)" = "ro.lumen.device g0111" -a -z "$(conf "$Z" LUMEN_PROP)"
# one version property on every image since the round 2 rename: an X50 on the Z9X image is told by the missing device
# id (LUMEN_PROP, profile_lumen_prop), not by the version's namespace
check profile_version_props_one test "$(conf "$X" VERSION_PROP)" = "$(conf "$Z" VERSION_PROP)"
check profile_image_token test "$(conf "$X" IMAGE_TOKEN)" = x50
check profile_own_cert test "$(conf "$X" CERT)" = certs/x50/ota.x509.pem -a "$(conf "$Z" CERT)" = certs/ota.x509.pem
check profile_keep_product_system_ext test "$(conf "$X" KEEP)" = "vendor product system_ext"
check profile_blobs test "$(conf "$X" BLOBS_ALLOW) $(conf "$X" BLOBS_SIZE)" = "lib/x50/blobs_allow.txt 16777216"
check check_installer eval 'py check-installer >/dev/null'

# ---------------------------------------------------------------- keys (public certificates only)
CD=$G/devices/g0111/certs
spki() { openssl x509 -in "$1" -noout -pubkey 2>/dev/null | openssl pkey -pubin -outform DER 2>/dev/null | openssl dgst -sha256 -r | cut -d' ' -f1; }
der() { openssl x509 -in "$1" -outform DER 2>/dev/null | openssl dgst -sha256 -r | cut -d' ' -f1; }
bits() { openssl x509 -in "$1" -noout -text 2>/dev/null | sed -n 's/.*Public-Key: (\([0-9]*\) bit).*/\1/p' | head -n 1; }
own_ok=1
for n in platform ota ota_next; do [ -s "$CD/$n.x509.pem" ] && [ -n "$(spki "$CD/$n.x509.pem")" ] || own_ok=0; done
check keys_three_certs test "$own_ok" = 1
check keys_sizes test "$(bits "$CD/platform.x509.pem") $(bits "$CD/ota.x509.pem") $(bits "$CD/ota_next.x509.pem")" = "2048 4096 4096"
check keys_three_apart test "$(for n in platform ota ota_next; do spki "$CD/$n.x509.pem"; done | sort -u | wc -l | tr -d ' ')" = 3
others() {  # every other certificate of the tree: the Z9X release set, test keys, the other devices, the installer's
  { find "$G/apps/sdk" "$G/tools/sign" "$G/tools/play6/certs" -name '*.x509.pem' 2>/dev/null
    find "$G/devices" -path "$G/devices/g0111" -prune -o -name '*.x509.pem' -print 2>/dev/null
    find "$G/installer/certs" -path "$G/installer/certs/x50" -prune -o -name '*.x509.pem' -print 2>/dev/null
  } | LC_ALL=C sort -u
}
n_other=0; shared=""
while read -r f; do
  [ -n "$f" ] || continue
  s=$(spki "$f"); [ -n "$s" ] || continue
  n_other=$((n_other + 1))
  for n in platform ota ota_next; do [ "$s" = "$(spki "$CD/$n.x509.pem")" ] && shared="$shared ${f#"$G"/}=$n"; done
done <<EOF
$(others)
EOF
[ -z "$shared" ] || echo "     | shared public keys:$shared"
check keys_apart_from_every_other_cert test -z "$shared" -a "$n_other" -ge 5
check keys_z9x_release_cert_other test "$(spki "$G/installer/certs/ota.x509.pem")" != "$(spki "$CD/ota.x509.pem")"
check keys_installer_cert_is_the_devices cmp -s "$G/installer/certs/x50/ota.x509.pem" "$CD/ota.x509.pem"
fp() { awk -v k="$1" '$1 == k { print $2 }' "$CD/FINGERPRINTS.txt"; }
check keys_fingerprints test "$(fp platform) $(fp ota/ota) $(fp ota/ota_next)" = \
  "$(der "$CD/platform.x509.pem") $(der "$CD/ota.x509.pem") $(der "$CD/ota_next.x509.pem")"
check keys_no_private_key eval '! grep -rlE "PRIVATE KEY|^-----BEGIN (RSA |EC )?PRIVATE" "$G/devices/g0111" "$G/installer/certs" "$G/installer/lib" >/dev/null 2>&1'
check keys_no_pk8 test -z "$(find "$G/devices/g0111" "$G/installer" -name '*.pk8' -o -name '*.key' 2>/dev/null | head -n 1)"

# ---------------------------------------------------------------- image props
XP=$G/devices/g0111/image/x50_prop.txt
has() { grep -qxF -- "$1" "$XP"; }
check image_lumen_device has "+ro.lumen.device=g0111"
check image_lumen_model has "+ro.lumen.model=G0111"
check image_z9x_device_not_z9x eval '[ -n "$(sed -n "s/^+ro\.lumen\.image_family=//p" "$XP")" ] && ! has "+ro.lumen.image_family=z9x"'
check image_no_z9x_manifest eval '! grep -q "ro\.lumen\.ota\.manifest_url" "$XP"'
check image_no_ab_ota_partitions eval '! grep -q "ro\.product\.ab_ota_partitions" "$XP"'
check image_no_z9x_updater eval '! grep -qE "^[^#]*(Z9xUpdater|arm64_layer_z9x[.]tsv)" "$G/devices/g0111/image/steps.tsv"'
# the image check itself (build-logic/image/verify.py over the rows of the X50 recipe, image_updater_rows.py): the shared updater is in an image with updates, the retired one is refused
check image_updater_rows_real_check python3 -B "$HERE/image_updater_rows.py" "$G" "$G/devices/g0111/image/verify.tsv" Z9xUpdater
# the same real check on the RS 20 and Z9X recipes (a `banned` word is a part of any path): the shared updater is placed by
# their steps, so only the retired Z9X updater is banned; every other ban word is also held against the paths the steps place
LAYERS="vendors/xgimi/image/arm64_layer.tsv vendors/xgimi/image/arm64_layer_z9x.tsv"
# the first recipe is found in the build descriptor of one of its models (g0063: the effective tools= and steps=), not by a folder name
. "$G/tools/devices/descriptor.sh"
fam() { desc_lines "$G/devices/g0063/build.conf" | sed -n "s/^$1=//p"; }
FVER=$(for w in $(fam tools); do case $w in */verify.tsv) echo "$w" ;; esac; done)
FDIR=${FVER%/verify.tsv}
FSTEPS=$(fam steps)
check image_updater_rows_recipe_found test -f "$G/$FDIR/verify.tsv" -a -f "$G/$FSTEPS"
check image_updater_rows_real_check_g0063 python3 -B "$HERE/image_updater_rows.py" "$G" "$G/$FDIR/verify.tsv" Z9xUpdater $FSTEPS $LAYERS ota:release/ota/image/update_client.tsv ota:apps/live-installer/image/live_install.tsv
check image_updater_rows_real_check_g0082 python3 -B "$HERE/image_updater_rows.py" "$G" "$G/devices/g0082/image/verify.tsv" Z9xUpdater devices/g0082/image/steps.tsv $LAYERS

# ---------------------------------------------------------------- OTA (open since 2026-11-14, owner order)
check ota_x50_registry test "$(reg g0111 ota_engine) $(reg g0111 ota_wire_id) $(reg g0111 ota_conf)" = "update_engine x50 yes"
check ota_x50_channels test "$(reg g0111 channel)" = "x50-nogms x50-test x50-beta"
check ota_x50max_apart test "$(reg g0100 ota_wire_id) $(reg g0100 channel)" = "x50max x50max-nogms x50max-test x50max-beta"
check ota_tools_take_x50 eval '(cd "$G/release/ota" && python3 -B -c "import sys, ota_conf; ota_conf.device(sys.argv[1], \"g0111\", publish=True); ota_conf.device(sys.argv[1], \"g0100\", publish=True)" "$G") >/dev/null 2>&1'
check ota_tools_x50_own_certs eval '(cd "$G" && python3 -B release/ota/make_otacerts.py --device g0111 --check devices/g0111/image/otacerts.zip && python3 -B release/ota/make_otacerts.py --device g0100 --check devices/g0100/image/otacerts.zip) >/dev/null 2>&1'
check ota_otacerts_apart eval '! cmp -s "$G/devices/g0111/image/otacerts.zip" "$G/devices/g0100/image/otacerts.zip"'
XU=$G/devices/g0111/image/x50_prop_pub.txt
XM=$G/devices/g0111/image/x50max_prop_pub.txt
U=https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50
check ota_pub_props grep -qxF "+ro.lumen.ota.manifest_url=$U/update-x50-test.json" "$XU"
check ota_pub_props_max grep -qxF "+ro.lumen.ota.manifest_url=$U/update-x50max-test.json" "$XM"
check ota_pub_wire eval 'grep -qxF "+ro.lumen.ota.device=x50" "$XU" && grep -qxF "+ro.lumen.ota.device=x50max" "$XM"'
check ota_pub_never_installer_file eval '! grep -h "manifest_url" "$XU" "$XM" | grep -q -e "-beta.json" -e "releases/latest"'
check ota_pub_ab_partitions eval 'grep -qxF "+ro.product.ab_ota_partitions=boot,bootdata,dtbo,mboot,optee,owl,satf,tvconfig,tvservice,vbmeta_system" "$XU" && grep -qxF "+ro.product.ab_ota_partitions=boot,bootdata,dtbo,mboot,optee,owl,satf,tvconfig,tvservice,vbmeta_system" "$XM"'
# the last copy is a key the base image lacks: an added line (+), a plain edit stops the build (x50_props.py: once)
check ota_pub_last_copy_added eval 'grep -qxF "+ro.lumen.ota.last_copy=xgimiconfig" "$XU" && grep -qxF "+ro.lumen.ota.last_copy=xgimiconfig" "$XM"'
check ota_pub_version_code eval 'grep -qxF "+ro.lumen.version_code=@VC@" "$XU" && grep -qxF "+ro.lumen.version=@V@" "$XU"'
check ota_test_image_none eval '! grep "ro\.lumen\.ota\." "$XP" | grep -qvxF "+ro.lumen.ota.gate=0"'
# the TITAN have updates since an earlier change (their own wire ids), from their family file; the shared X50 recipe file
# (also the RS 20's) and the platform file never derive the ota flag
check ota_titan eval 'for c in h0061 h0062 h0063; do grep -qx "+ro.lumen.ota.gate=1" "$G/devices/$c/image/${c}_prop_pub.txt" && python3 "$G/tools/devices/layered.py" "$G/devices/$c/build.conf" | grep -qE "^derive=ota:pub( |\$)" || exit 1; done; ! cat "$G/vendors/xgimi/lines/x50/x50.build.conf" "$G/vendors/xgimi/platforms/mt9681/mt9681.build.conf" | grep -q "^derive=.*ota"'
check ota_gate_aidl grep -qx "hal=aidl" "$G/devices/g0111/image/ota_gate.conf"
check ota_derive eval 'python3 "$G/tools/devices/layered.py" "$G/devices/g0111/build.conf" | grep -qE "^derive=ota:pub( |\$)" && python3 "$G/tools/devices/layered.py" "$G/devices/g0100/build.conf" | grep -qE "^derive=ota:pub( |\$)"'
check ota_z9x_manifest_device grep -q '"device": "z9x"' "$G/release/ota/make_manifest.py"
check ota_z9x_updater_device grep -qx 'device z9x' "$G/devices/g0082/apps/updater/target.spec"
check ota_check_wire eval 'py check-wire >/dev/null'

echo "x50 / z9x separation: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
