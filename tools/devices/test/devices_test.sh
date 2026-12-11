#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# devices_test.sh: tests of tools/devices/devices.py. Each case builds a small
# registry in a scratch dir (made-up projectors, no real device values) and runs one command on it.
#
#   bash tools/devices/test/devices_test.sh
#
# The good registry must pass validate, check-installer and check-wire; every broken copy (a bad line, an unknown
# key, a key given twice, a folder that is not the codename, two devices with one installer id, an AIDL check
# without its allowlist, an installer file that disagrees, a wire id the tools do not carry) must fail. Exit 0 only
# when every case gives what it should.
#
# Identity cases: two entries on one family (ro.product.device) are allowed only with different model codes;
# identify FAMILY MODEL finds the entry; a stock analysis entry (status=stock analysis) carries only who the projector is, is
# left out of list and load(), and get and image refuse it. On the real tree (horse_popular, G0082) is the Z9X
# and (horse_popular, G0111) the X50 stock analysis entry.
#
# OTA cases: ota_wire_id must equal installer_id; ota_conf takes only yes,
# and only with ota_engine=update_engine; for ota_conf=yes check-wire reads devices/<codename>/ota.conf (missing,
# another wire id or two wire_id lines: red), without it the tools' own literals; ota.py runs the release/ota tool
# with --device for ota_conf=yes and fails for a missing tool. The horse_popular route of the real tree: every case of
# fixtures/ota_route/*.cases gives the same stdout, stderr and exit code (cmp) through ota.py as through the
# release/ota program itself, --help included, and --dry-run prints exactly the command release/ota gets.
set -u
D=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$D/../.." && pwd)
FX=$D/test/fixtures/ota_route
py() { python3 -B "$D/devices.py" "$@"; }
ota() { python3 -B "$D/ota.py" "$@"; }
W=$(mktemp -d "${TMPDIR:-/tmp}/devices_test.XXXXXX")
trap 'rm -rf "$W"' EXIT
PASS=0 FAIL=0

conf() { # dir codename installer_id app_prefix: a valid device.conf of a made-up projector
  mkdir -p "$1/devices/$2"
  cat > "$1/devices/$2/device.conf" <<EOF
# test device
codename=$2
name=Test $2
models=T$3
platform=tp1
hardware=th$3
abi=arm32
base_product=lineage_gsi_tv_arm
vendor_sdk=33
vendor_firmware=v1.0.1 v1.0.0
hal_transport=aidl
image_fs=erofs
slots=ab-virtual
install_flow=ab-fastbootd
ota_engine=none
ota_wire_id=none
prop_namespace=ro.lumen
keys_dir=~/.lumen-keys/$2
app_prefix=$4
channel=none
installer_id=$3
fastboot_product=$2
forks=none
hal_check=aidl-table
hal_app=apps/${4}Boot
hal_codes=none
hal_banned=none
hal_allowed=apps/${4}Boot/allowed.tsv
EOF
  mkdir -p "$1/apps/${4}Boot"
  printf '# service\tcode\tmethod\treason\n' > "$1/apps/${4}Boot/allowed.tsv"
}
inst() { # dir codename installer_id: installer lines that agree with conf
  mkdir -p "$1/installer/lib"
  cat >> "$1/installer/lib/devices.conf" <<EOF
$3.NAME=Test $2
$3.MODEL=T$3
$3.BOARD=th$3
$3.FB_PRODUCT=$2
$3.VENDOR_OK=v1.0.1 v1.0.0
$3.IMAGE_FS=erofs
$3.VERSION_PROP=ro.lumen.version
$3.LUMEN_PROP=ro.lumen.device $2
$3.FLOW=ab-fastbootd
EOF
}
good() { # dir: two projectors, installer lines for both
  rm -rf "$1"; mkdir -p "$1"
  conf "$1" alpha_one ta Ta
  conf "$1" beta_two tb Tb
  inst "$1" alpha_one ta
  inst "$1" beta_two tb
}
expect() { # name want(0|1) command...
  n=$1 want=$2; shift 2
  "$@" > "$W/out" 2>&1; got=$?
  if [ "$got" = "$want" ]; then PASS=$((PASS + 1)); echo "ok   $n"
  else FAIL=$((FAIL + 1)); echo "FAIL $n (exit $got, want $want)"; sed 's/^/     /' "$W/out"; fi
}

R=$W/r
good "$R"
expect good_validate 0 py --root "$R" validate
expect good_check_installer 0 py --root "$R" check-installer
expect good_check_wire 0 py --root "$R" check-wire
expect good_get 0 test "$(py --root "$R" get beta_two vendor_firmware)" = "v1.0.1 v1.0.0"
expect get_unknown_device 1 py --root "$R" get gamma_three name
expect get_unknown_key 1 py --root "$R" get alpha_one colour

good "$R"; echo "this line has no equals sign" >> "$R/devices/alpha_one/device.conf"
expect bad_line 1 py --root "$R" validate
good "$R"; echo "colour=red" >> "$R/devices/alpha_one/device.conf"
expect unknown_key 1 py --root "$R" validate
good "$R"; echo "name=Again" >> "$R/devices/alpha_one/device.conf"
expect duplicate_key 1 py --root "$R" validate
good "$R"; echo 'apps=$(reboot)' >> "$R/devices/alpha_one/device.conf"
expect bad_value 1 py --root "$R" validate
good "$R"; mv "$R/devices/alpha_one" "$R/devices/alpha_two"
expect wrong_folder 1 py --root "$R" validate
good "$R"; sed -i.bak 's/^installer_id=tb$/installer_id=ta/' "$R/devices/beta_two/device.conf"
expect same_installer_id 1 py --root "$R" validate
good "$R"; sed -i.bak '/^slots=/d' "$R/devices/alpha_one/device.conf"
expect missing_key 1 py --root "$R" validate
good "$R"; sed -i.bak 's/^slots=.*/slots=single/' "$R/devices/alpha_one/device.conf"
expect fastbootd_needs_ab 1 py --root "$R" validate
good "$R"; sed -i.bak 's#^keys_dir=.*#keys_dir=~/keys#' "$R/devices/alpha_one/device.conf"
expect keys_dir_outside 1 py --root "$R" validate
good "$R"; sed -i.bak 's#^forks=none#forks=devices/alpha_one/forks.tsv#' "$R/devices/alpha_one/device.conf"
expect missing_path 1 py --root "$R" validate
good "$R"; sed -i.bak '/^hal_allowed=/d' "$R/devices/alpha_one/device.conf"
expect aidl_needs_allowed 1 py --root "$R" validate
good "$R"; sed -i.bak 's/^tb.BOARD=.*/tb.BOARD=other/' "$R/installer/lib/devices.conf"
expect installer_mismatch 1 py --root "$R" check-installer
good "$R"; sed -i.bak '/^tb.FLOW=/d' "$R/installer/lib/devices.conf"
expect installer_no_flow 1 py --root "$R" check-installer
good "$R"; echo "tc.NAME=Unknown" >> "$R/installer/lib/devices.conf"
expect installer_unknown_id 1 py --root "$R" check-installer
good "$R"; sed -i.bak 's/^tb.VERSION_PROP=.*/tb.VERSION_PROP=ro.build.version.incremental/' "$R/installer/lib/devices.conf"
expect installer_prop_namespace 1 py --root "$R" check-installer
good "$R"; sed -i.bak -e 's/^ota_engine=.*/ota_engine=update_engine/' -e 's/^ota_wire_id=.*/ota_wire_id=ta/' \
  "$R/devices/alpha_one/device.conf"
mkdir -p "$R/release/ota"; echo 'md = "pre-device=zz\n"' > "$R/release/ota/make_ota.py"; echo '"device": "ta"' > "$R/release/ota/make_manifest.py"
expect wire_mismatch 1 py --root "$R" check-wire
echo 'md = "pre-device=ta\n"' > "$R/release/ota/make_ota.py"
expect wire_match 0 py --root "$R" check-wire
# build.conf: the registry reads its host keys (the builder checks the rest: tools/build/build.py check)
good "$R"; printf '%s\n' host=h remote_dir=r variants=t: fs=erofs 'version=t:t[0-9]+' steps=x > "$R/devices/alpha_one/build.conf"
expect image_host_keys 0 py --root "$R" validate
expect image_remote_dir 0 test "$(py --root "$R" image alpha_one remote_dir)" = r
sed -i.bak 's/^fs=.*/fs=ext4/' "$R/devices/alpha_one/build.conf"
expect image_fs_not_image_fs 1 py --root "$R" validate
sed -i.bak -e 's/^fs=.*/fs=erofs/' -e 's/^variants=.*/variants=T/' "$R/devices/alpha_one/build.conf"
expect image_variant_not_name_args 1 py --root "$R" validate

# ---- identity: (family, model) = (ro.product.device, ro.boot.xgimi.modelname); stock analysis entries
research() { # dir codename family model: a stock analysis entry (only who the projector is)
  mkdir -p "$1/devices/$2"
  printf '%s\n' "# test research entry" "codename=$2" "family=$3" status=research "name=Test $2" "models=$4" \
    platform=tp1 hardware=thx > "$1/devices/$2/device.conf"
}
good "$R"; research "$R" gamma_x alpha_one Tzz
expect family_other_model_ok 0 py --root "$R" validate
expect family_check_installer_unchanged 0 py --root "$R" check-installer
expect family_check_wire_unchanged 0 py --root "$R" check-wire
expect identify_supported 0 test "$(py --root "$R" identify alpha_one Tta)" = "$(printf 'alpha_one\tsupported')"
expect identify_research 0 test "$(py --root "$R" identify alpha_one Tzz)" = "$(printf 'gamma_x\tresearch')"
expect identify_other_family 1 py --root "$R" identify beta_two Tzz
expect identify_unknown_model 1 py --root "$R" identify alpha_one Tqq
expect research_not_listed 0 test "$(py --root "$R" list | cut -f1 | tr '\n' ' ')" = "alpha_one beta_two "
expect research_get_refused 1 py --root "$R" get gamma_x name
expect research_image_refused 1 py --root "$R" image gamma_x host
expect research_get_family_of_supported 0 test "$(py --root "$R" get alpha_one family)" = alpha_one
expect research_not_loaded 0 python3 -B -c 'import sys; sys.path.insert(0, sys.argv[1]); import devices
r = devices.load(sys.argv[2]); a = devices.load_all(sys.argv[2])
assert sorted(r) == ["alpha_one", "beta_two"] and sorted(a) == ["alpha_one", "beta_two", "gamma_x"]
assert devices.by_model(sys.argv[2], "Tzz") is None
assert devices.identify(sys.argv[2], "alpha_one", "Tzz")["codename"] == "gamma_x"' "$D" "$R"
good "$R"; research "$R" gamma_x alpha_one Tta
expect family_same_model 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; sed -i.bak 's/^models=.*/models=Tzz Tta/' "$R/devices/gamma_x/device.conf"
expect family_same_second_model 1 py --root "$R" validate
good "$R"; research "$R" gamma_x beta_two Tta
expect other_family_same_model_ok 0 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; echo "installer_id=tg" >> "$R/devices/gamma_x/device.conf"
expect research_with_installer_id 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; echo "install_flow=ab-fastbootd" >> "$R/devices/gamma_x/device.conf"
expect research_with_install_flow 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; : > "$R/devices/gamma_x/build.conf"
expect research_with_build_conf 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; sed -i.bak '/^models=/d' "$R/devices/gamma_x/device.conf"
expect research_missing_models 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; sed -i.bak 's/^status=.*/status=maybe/' "$R/devices/gamma_x/device.conf"
expect bad_status 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; sed -i.bak '/^status=/d' "$R/devices/gamma_x/device.conf"
expect family_entry_without_status_needs_every_key 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; sed -i.bak 's/^family=.*/family=Alpha-One/' "$R/devices/gamma_x/device.conf"
expect bad_family 1 py --root "$R" validate
good "$R"; research "$R" alpha_x beta_two Tzz; research "$R" gamma_x alpha_x Tyy
expect codename_is_other_family 1 py --root "$R" validate
good "$R"; research "$R" gamma_x alpha_one Tzz; echo "tg.NAME=Test gamma_x" >> "$R/installer/lib/devices.conf"
expect installer_id_of_research_refused 1 py --root "$R" check-installer
good "$R"; conf "$R" delta_four td Td; sed -i.bak 's/^models=.*/models=Tta/' "$R/devices/delta_four/device.conf"
echo "family=alpha_one" >> "$R/devices/delta_four/device.conf"
expect family_supported_same_model 1 py --root "$R" validate
sed -i.bak 's/^models=.*/models=Ttd/' "$R/devices/delta_four/device.conf"
expect family_supported_other_model_ok 0 py --root "$R" validate
expect identify_supported_family 0 test "$(py --root "$R" identify alpha_one Ttd)" = "$(printf 'delta_four\tsupported')"
# FAMILY: a projector on another one's product image takes that one's fastbootd product (it names none itself)
fam() { # dir: delta_four on alpha_one's product image, with installer lines that say FAMILY=ta
  good "$1"; conf "$1" delta_four td Td; echo "family=alpha_one" >> "$1/devices/delta_four/device.conf"
  sed -i.bak 's/^fastboot_product=.*/fastboot_product=alpha_one/' "$1/devices/delta_four/device.conf"
  inst "$1" delta_four td; sed -i.bak -e 's/^td\.FB_PRODUCT=.*/td.FAMILY=ta/' "$1/installer/lib/devices.conf"
}
fam "$R"
expect installer_family_ok 0 py --root "$R" check-installer
fam "$R"; echo "td.FB_PRODUCT=alpha_one" >> "$R/installer/lib/devices.conf"
expect installer_family_and_fb_product 1 py --root "$R" check-installer
fam "$R"; sed -i.bak 's/^td\.FAMILY=.*/td.FAMILY=tb/' "$R/installer/lib/devices.conf"
expect installer_family_not_the_registry_family 1 py --root "$R" check-installer
fam "$R"; sed -i.bak 's/^td\.FAMILY=.*/td.FAMILY=td/' "$R/installer/lib/devices.conf"
expect installer_family_of_itself 1 py --root "$R" check-installer
fam "$R"; sed -i.bak 's/^fastboot_product=.*/fastboot_product=other/' "$R/devices/delta_four/device.conf"
expect installer_family_product_differs 1 py --root "$R" check-installer
# one projector's identity each: (MODEL, BOARD), IMAGE_TOKEN, the LUMEN_PROP value, the CERT bytes
good "$R"; printf '%s\n' ta.IMAGE_TOKEN=same tb.IMAGE_TOKEN=same >> "$R/installer/lib/devices.conf"
expect installer_same_image_token 1 py --root "$R" check-installer
good "$R"; sed -i.bak 's/^tb\.LUMEN_PROP=.*/tb.LUMEN_PROP=ro.lumen.device alpha_one/' "$R/installer/lib/devices.conf"
expect installer_same_lumen_value 1 py --root "$R" check-installer
good "$R"; mkdir -p "$R/installer/certs/ta" "$R/installer/certs/tb"
printf 'CERT-A\n' > "$R/installer/certs/ta/ota.x509.pem"; printf 'CERT-B\n' > "$R/installer/certs/tb/ota.x509.pem"
printf '%s\n' ta.CERT=certs/ta/ota.x509.pem tb.CERT=certs/tb/ota.x509.pem >> "$R/installer/lib/devices.conf"
expect installer_own_certs_ok 0 py --root "$R" check-installer
cp "$R/installer/certs/ta/ota.x509.pem" "$R/installer/certs/tb/ota.x509.pem"
expect installer_same_cert 1 py --root "$R" check-installer
printf 'CERT-B\n' > "$R/installer/certs/tb/ota.x509.pem"; mkdir -p "$R/devices/beta_two/certs"
printf 'CERT-B\n' > "$R/devices/beta_two/certs/ota.x509.pem"
expect installer_cert_is_the_devices 0 py --root "$R" check-installer
printf 'CERT-C\n' > "$R/devices/beta_two/certs/ota.x509.pem"
expect installer_cert_not_the_devices 1 py --root "$R" check-installer
# TODO: a profile that is not finished (only the keys the port may still lack, only with FLOW=ab-fastbootd); a
# registry entry that still says TODO keeps its profile unfinished; ABI is the registry's abi
good "$R"; echo "tb.SYSTEM_MAX=TODO" >> "$R/installer/lib/devices.conf"
expect installer_todo_ok 0 py --root "$R" check-installer
expect installer_todo_noted 0 sh -c 'python3 -B "$1/devices.py" --root "$2" check-installer | grep -q "installer id tb: NOT FINISHED, TODO for SYSTEM_MAX"' sh "$D" "$R"
good "$R"; echo "tb.IMAGE_TOKEN=TODO" >> "$R/installer/lib/devices.conf"
expect installer_todo_identity_key 1 py --root "$R" check-installer
good "$R"; sed -i.bak 's/^tb\.FLOW=.*/tb.FLOW=play6-wifi/' "$R/installer/lib/devices.conf"
sed -i.bak 's/^install_flow=.*/install_flow=play6-wifi/' "$R/devices/beta_two/device.conf"
expect installer_other_flow_ok 0 py --root "$R" check-installer
echo "tb.KEEP=TODO" >> "$R/installer/lib/devices.conf"
expect installer_todo_other_flow 1 py --root "$R" check-installer
good "$R"; sed -i.bak 's/^base_product=.*/base_product=TODO/' "$R/devices/beta_two/device.conf"
expect registry_todo_profile_finished 1 py --root "$R" check-installer
echo "tb.RESTORE_BIN=TODO" >> "$R/installer/lib/devices.conf"
expect registry_todo_profile_unfinished 0 py --root "$R" check-installer
good "$R"; echo "tb.ABI=arm32" >> "$R/installer/lib/devices.conf"
expect installer_abi_is_the_registrys 0 py --root "$R" check-installer
sed -i.bak 's/^tb\.ABI=.*/tb.ABI=arm64/' "$R/installer/lib/devices.conf"
expect installer_abi_not_the_registrys 1 py --root "$R" check-installer

# ---- the real tree: the Z9X and the X50 share ro.product.device, the model code tells them apart
expect real_identify_z9x 0 test "$(cd "$G" && py identify horse_popular G0082)" = "$(printf 'g0082\tsupported')"
# the HB line: three model folders (g0130 the entry of the one image, g0148 and g0118 model.conf), one entry
expect real_identify_hb_g0148 0 test "$(cd "$G" && py identify goat_elegant G0148)" = "$(printf 'g0130\tsupported')"
expect real_identify_hb_g0118 0 test "$(cd "$G" && py identify goat_elegant G0118)" = "$(printf 'g0130\tsupported')"
expect real_identify_x50 0 test "$(cd "$G" && py identify horse_popular G0111)" = "$(printf 'g0111\tsupported')"
# since 2026-11-07 the X50 is a supported device of its own (test images only): never the Z9X's entry
expect real_x50_family 0 test "$(py get g0111 family)" = horse_popular
# since 2026-11-14 (maintainer order) with updates: wire id = installer id, the updater's pair plus the installer's file
expect real_x50_own_ids 0 sh -c 'test "$(python3 -B "$1/devices.py" get g0111 installer_id)" = x50 &&
  test "$(python3 -B "$1/devices.py" get g0111 ota_wire_id)" = x50 &&
  test "$(python3 -B "$1/devices.py" get g0111 channel)" = "x50-nogms x50-test x50-beta" &&
  test "$(python3 -B "$1/devices.py" image g0111 remote_dir)" = x50-out' sh "$D"
expect real_x50_listed 0 sh -c 'python3 -B "$1/devices.py" list | cut -f1 | grep -qx g0111' sh "$D"
expect real_x50_by_model 0 python3 -B -c 'import sys; sys.path.insert(0, sys.argv[1]); import devices
assert devices.by_model(devices.ROOT, "G0111")["codename"] == "g0111"
assert devices.by_model(devices.ROOT, "G0082")["codename"] == "g0082"
assert devices.identify(devices.ROOT, "horse_popular", "G0082")["codename"] == "g0082"' "$D"
# the RS30 Ultra Max (G0155): a third entry of the family; its installer profile is data that is not finished (TODO)
expect real_identify_rs30 0 test "$(cd "$G" && py identify horse_popular G0155)" = "$(printf 'g0155\tsupported')"
expect real_rs30_profile_unfinished 0 sh -c 'cd "$2" && python3 -B "$1/devices.py" check-installer | grep -q "installer id rs30: NOT FINISHED, TODO for "' sh "$D" "$G"

# ---- OTA: one id per device, ota_conf=yes, the wire id in ota.conf, the ota.py route
ue() { # dir codename wire_id [ota_conf value]: the device gets update_engine OTA
  sed -i.bak -e 's/^ota_engine=.*/ota_engine=update_engine/' -e "s/^ota_wire_id=.*/ota_wire_id=$3/" \
    "$1/devices/$2/device.conf"
  [ -n "${4:-}" ] && echo "ota_conf=$4" >> "$1/devices/$2/device.conf"
  return 0
}
neutral() { # dir: alpha_one with ota_conf=yes, a matching ota.conf and stub tools that print their arguments
  good "$1"; ue "$1" alpha_one ta yes
  mkdir -p "$1/release/ota"
  for t in make_ota.py make_manifest.py; do
    printf 'import sys\nprint("%s " + " ".join(sys.argv[1:]))\n' "$t" > "$1/release/ota/$t"
  done
  printf '# test ota.conf\nwire_id=ta\nsuper_group=main=4096\n' > "$1/devices/alpha_one/ota.conf"
}
good "$R"; ue "$R" alpha_one tx
expect wire_id_not_installer_id 1 py --root "$R" validate
neutral "$R"
expect ota_conf_valid 0 py --root "$R" validate
expect ota_conf_match 0 py --root "$R" check-wire
expect ota_conf_no_tools_literal 0 sh -c '! grep -q "pre-device=ta" "$1/release/ota/make_ota.py"' sh "$R"
expect ota_get_conf 0 test "$(py --root "$R" get alpha_one ota_conf)" = "yes"
neutral "$R"; sed -i.bak 's#^ota_conf=.*#ota_conf=no#' "$R/devices/alpha_one/device.conf"
expect ota_conf_not_yes 1 py --root "$R" validate
neutral "$R"; sed -i.bak -e 's/^ota_engine=.*/ota_engine=none/' -e 's/^ota_wire_id=.*/ota_wire_id=none/' \
  "$R/devices/alpha_one/device.conf"
expect ota_conf_needs_update_engine 1 py --root "$R" validate
neutral "$R"; rm "$R/devices/alpha_one/ota.conf"
expect ota_conf_missing 1 py --root "$R" check-wire
neutral "$R"; sed -i.bak '/^wire_id=/d' "$R/devices/alpha_one/ota.conf"
expect ota_conf_wire_missing 1 py --root "$R" check-wire
neutral "$R"; sed -i.bak 's/^wire_id=.*/wire_id=tb/' "$R/devices/alpha_one/ota.conf"
expect ota_conf_wire_other 1 py --root "$R" check-wire
neutral "$R"; echo "wire_id=ta" >> "$R/devices/alpha_one/ota.conf"
expect ota_conf_wire_twice 1 py --root "$R" check-wire
neutral "$R"; ue "$R" beta_two tb
expect ota_no_conf_needs_literals 1 py --root "$R" check-wire
mkdir -p "$R/release/ota"; echo 'md = "pre-device=tb\n"' > "$R/release/ota/make_ota.py"; echo '"device": "tb"' > "$R/release/ota/make_manifest.py"
expect ota_no_conf_literals 0 py --root "$R" check-wire
neutral "$R"
expect ota_py_neutral_manifest 0 test "$(ota --root "$R" --device alpha_one manifest --out x 2>&1)" = \
  "make_manifest.py --device alpha_one --out x"
expect ota_py_neutral_payload 0 test "$(ota --root "$R" --device alpha_one payload --new a.img 2>&1)" = \
  "make_ota.py unsigned --device alpha_one --new a.img"
expect ota_py_neutral_finish 0 test "$(ota --root "$R" --device alpha_one finish --out d 2>&1)" = \
  "make_ota.py finish --device alpha_one --out d"
expect ota_py_neutral_dry_run 0 test "$(ota --root "$R" --device alpha_one --dry-run manifest --out x | sed -n '3,$p')" = \
  "$(printf '%s\n' "$(python3 -c 'import os, sys; print(os.path.abspath(sys.argv[1]))' "$R")/release/ota/make_manifest.py" \
  --device alpha_one --out x)"
expect ota_py_none_stops 1 ota --root "$R" --device beta_two manifest --help
expect ota_py_unknown_device 1 ota --root "$R" --device gamma_three manifest --help
expect ota_py_usage 2 ota --root "$R" --device alpha_one
neutral "$R"; rm "$R/release/ota/make_manifest.py"
expect ota_py_neutral_tool_missing 1 ota --root "$R" --device alpha_one manifest --out x
neutral "$R"; sed -i.bak 's/^wire_id=.*/wire_id=tb/' "$R/devices/alpha_one/ota.conf"
expect ota_py_neutral_wire_mismatch 1 ota --root "$R" --device alpha_one manifest --out x

# ---- the horse_popular route of the real tree: ota.py == release/ota, byte for byte
route() { # verb tool_path tool_prefix... -- : every case of fixtures/ota_route/<verb>.cases through both routes
  verb=$1 tool=$2; shift 2
  while IFS=$'\t' read -r name rest; do
    case $name in ''|'#'*) continue ;; esac
    args=()
    set -f
    for w in $rest; do w=${w//@W@/$W/rt}; args+=("${w//@F@/$FX}"); done
    set +f
    rm -rf "$W/rt"; mkdir -p "$W/rt"
    ( cd "$G" && DELTA_GENERATOR=/usr/bin/false python3 -B "$G/$tool" "$@" "${args[@]}" \
      > "$W/rt.want.out" 2> "$W/rt.want.err"; echo $? > "$W/rt.want.rc" )
    rm -rf "$W/rt"; mkdir -p "$W/rt"
    ( cd "$G" && DELTA_GENERATOR=/usr/bin/false python3 -B "$D/ota.py" --device horse_popular "$verb" "${args[@]}" \
      > "$W/rt.got.out" 2> "$W/rt.got.err"; echo $? > "$W/rt.got.rc" )
    expect "route_${verb}_$name" 0 sh -c 'cmp "$1.want.out" "$1.got.out" && cmp "$1.want.err" "$1.got.err" &&
      cmp "$1.want.rc" "$1.got.rc"' sh "$W/rt"
  done < "$FX/$verb.cases"
}
route manifest release/ota/make_manifest.py
route payload release/ota/make_ota.py unsigned
route finish release/ota/make_ota.py finish
expect route_manifest_help_text 0 sh -c 'cd "$1" && python3 -B tools/devices/ota.py manifest --help | diff - "$2"' sh "$G" \
  <(cd "$G" && python3 -B release/ota/make_manifest.py --help)
expect route_payload_help_text 0 sh -c 'cd "$1" && python3 -B tools/devices/ota.py payload --help | diff - "$2"' sh "$G" \
  <(cd "$G" && python3 -B release/ota/make_ota.py unsigned --help)
expect route_dry_run 0 test "$(ota --dry-run payload --new a.img --out d)" = \
  "$(printf '%s\n' "$(python3 -c 'import sys; print(sys.executable)')" -B "$G/release/ota/make_ota.py" unsigned --new a.img --out d)"
expect route_dry_run_manifest 0 test "$(ota --device horse_popular --dry-run manifest --version 1.0.8)" = \
  "$(printf '%s\n' "$(python3 -c 'import sys; print(sys.executable)')" -B "$G/release/ota/make_manifest.py" --version 1.0.8)"

# NAMES: the name users see per model code (installer catalog, Lumen OS Live, README tables, release titles): the
# entry's name for its first code, the name with the code for the others, or a code's own model_names name with the
# code (the stock edition: XGIMI Z9X Flagship (G0118) next to XGIMI Z9X HB (G0148) on one image)
good "$R"; sed -i.bak 's/^models=Tta$/models=Tta Ttx Tty/' "$R/devices/alpha_one/device.conf"
echo "model_names=Ttx:Test Flagship" >> "$R/devices/alpha_one/device.conf"
expect names_validate 0 py --root "$R" validate
expect names_list 0 test "$(py --root "$R" names | tr '\t' '|' | tr '\n' ';')" = \
  "Tta|Test alpha_one;Ttx|Test Flagship (Ttx);Tty|Test alpha_one (Tty);Ttb|Test beta_two;"
good "$R"; echo "model_names=Tzz:Test Flagship" >> "$R/devices/alpha_one/device.conf"
expect names_not_a_model 1 py --root "$R" validate
good "$R"; echo "model_names=Tta Test Flagship" >> "$R/devices/alpha_one/device.conf"
expect names_no_code 1 py --root "$R" validate
good "$R"; echo "model_names=Tta:" >> "$R/devices/alpha_one/device.conf"
expect names_empty 1 py --root "$R" validate
good "$R"; sed -i.bak 's/^models=Tta$/models=Tta Ttx/' "$R/devices/alpha_one/device.conf"
echo "model_names=Ttx:Test beta_two" >> "$R/devices/alpha_one/device.conf"
expect names_taken_by_other_entry 1 py --root "$R" validate
good "$R"; sed -i.bak 's/^name=Test beta_two$/name=Test alpha_one/' "$R/devices/beta_two/device.conf"
expect names_two_entries_one_name 1 py --root "$R" validate

# ---- devices/ALIASES.tsv: an old registry name (the stock codename a folder had) means its model code
good "$R"; printf '# old name\tmodel code\nold_one\talpha_one\n' > "$R/devices/ALIASES.tsv"
expect alias_valid 0 py --root "$R" validate
expect alias_get 0 test "$(py --root "$R" get old_one codename)" = alpha_one
expect alias_resolve 0 test "$(python3 -B "$D/layered.py" --resolve "$R" old_one)" = alpha_one
expect alias_other_name_unchanged 0 test "$(python3 -B "$D/layered.py" --resolve "$R" beta_two)" = beta_two
good "$R"; printf 'old_one\tgone_one\n' > "$R/devices/ALIASES.tsv"
expect alias_to_no_entry 1 py --root "$R" validate
good "$R"; printf 'beta_two\talpha_one\n' > "$R/devices/ALIASES.tsv"
expect alias_old_folder_left 1 py --root "$R" validate
good "$R"; printf 'old_one alpha_one\n' > "$R/devices/ALIASES.tsv"
expect alias_not_two_fields 1 py --root "$R" validate
good "$R"; printf 'old_one\talpha_one\nold_one\tbeta_two\n' > "$R/devices/ALIASES.tsv"
expect alias_twice 1 py --root "$R" validate
good "$R"; printf 'old_one\tmid_one\nmid_one\talpha_one\n' > "$R/devices/ALIASES.tsv"
expect alias_chain 1 py --root "$R" validate

# ---- devices/<code>/model.conf: a model code sold on another entry's image, named by its code, sharing the line file
line() { # dir: alpha_one sold as Tta and Ttm on one image, its stock facts in vendors/t/lines/tl, devices/ttm a model folder
  good "$1"; mkdir -p "$1/vendors/t/lines/tl" "$1/devices/ttm"
  printf '# test line\nplatform=tp1\n' > "$1/vendors/t/lines/tl/tl.device.conf"
  { echo "include=vendors/t/lines/tl/tl.device.conf"
    sed -e '/^platform=/d' -e 's/^models=Tta$/models=Tta Ttm/' "$1/devices/alpha_one/device.conf"; } > "$1/devices/alpha_one/d"
  mv "$1/devices/alpha_one/d" "$1/devices/alpha_one/device.conf"
  printf '# test model\nmodel=Ttm\nline=vendors/t/lines/tl/tl.device.conf\nimage=alpha_one\n' > "$1/devices/ttm/model.conf"
}
line "$R"
expect model_folder_valid 0 py --root "$R" validate
expect model_folder_no_entry 0 test "$(py --root "$R" list | grep -c '^ttm')" = 0
expect model_folder_identify 0 test "$(py --root "$R" identify alpha_one Ttm)" = "$(printf 'alpha_one\tsupported')"
line "$R"; sed -i.bak 's/^image=.*/image=beta_two/' "$R/devices/ttm/model.conf"
expect model_folder_not_a_model_of_its_image 1 py --root "$R" validate
line "$R"; sed -i.bak 's/^image=.*/image=gone_one/' "$R/devices/ttm/model.conf"
expect model_folder_image_no_entry 1 py --root "$R" validate
line "$R"; sed -i.bak 's/^model=.*/model=Ttn/' "$R/devices/ttm/model.conf"
expect model_folder_not_its_code 1 py --root "$R" validate
line "$R"; sed -i.bak 's#^line=.*#line=vendors/t/lines/tl/none.device.conf#' "$R/devices/ttm/model.conf"
expect model_folder_line_missing 1 py --root "$R" validate
line "$R"; sed -i.bak '/^include=/d' "$R/devices/alpha_one/device.conf"; echo platform=tp1 >> "$R/devices/alpha_one/device.conf"
expect model_folder_line_not_included 1 py --root "$R" validate
line "$R"; echo 'name=x' >> "$R/devices/ttm/model.conf"
expect model_folder_other_key 1 py --root "$R" validate
line "$R"; mkdir -p "$R/devices/tta"; printf 'model=Tta\nline=vendors/t/lines/tl/tl.device.conf\nimage=alpha_one\n' > "$R/devices/tta/model.conf"
expect model_folder_first_model 1 py --root "$R" validate
line "$R"; cp "$R/devices/alpha_one/device.conf" "$R/devices/ttm/device.conf"
expect model_folder_with_device_conf 1 py --root "$R" validate

echo "devices_test: $PASS passed, $FAIL failed"
[ $FAIL = 0 ]
