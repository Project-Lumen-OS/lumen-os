#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test: the Windows installer (installer/lumen-install.ps1) and the shell installer (installer/lumen-install.sh)
# do the same in the XGIMI Play 6 pre-checks and the erase request of the light first start (2026-10-31):
#   - the whole ps1 parses;
#   - the erase request: P6-Bcb-Bytes (ps1) and p6_bcb_make (sh) give the same 2048 bytes, whose sha256 is the
#     pinned one of both scripts ($P6BcbSha, P6_BCB_SHA): "boot-recovery" at 0, the arguments at 64, zeros elsewhere;
#   - the USB list and the power log: P6-Usb-Parse / P6-Power-Parse (ps1) and p6_usb_parse / p6_power_parse (sh) read
#     the same fixtures the same way (chip, stick, other devices; battery level, adapter);
#   - the commands sent to the projector are the same strings in both scripts and hold no double quote (PowerShell
#     5.1 does not pass those to adb.exe intact);
#   - Fb-Allowed (ps1) lets 'flash misc' through only while the erase request is written;
#   - Load-Projector (ps1) reads the real lib/projector.conf, and a copy with a broken line, an unknown key, a key twice or
#     one left out is refused;
#   - the way back to stock (P6-Fw-Last, P6-Restore-Md5, P6-Restore-Url, P6-Fw-Back) and the AIC gate's reading of
#     the vendor dongle.cfg (P6-Vendor-Aic) give what p6_fw_last, p6_restore_md5, p6_restore_url, p6_fw_back and
#     p6_vendor_aic give, on the values of lib/projector.conf.
# The functions are taken out of the parsed scripts; the installers' main parts are not run.
#   bash release/ota/test/installer_ps1_play6.sh
# Needs PowerShell: pwsh on PATH, else docker with mcr.microsoft.com/powershell:lts-alpine-3.20. Without either it
# is skipped. What it cannot test: Windows PowerShell 5.1 itself, adb.exe and fastboot.exe on Windows.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
INST=$(cd "$HERE/../../../installer" && pwd)
IMAGE=mcr.microsoft.com/powershell:lts-alpine-3.20
if command -v pwsh >/dev/null 2>&1; then RUN=local
elif command -v docker >/dev/null 2>&1 && docker image inspect "$IMAGE" >/dev/null 2>&1; then RUN=docker
else echo "skip installer_ps1_play6 (no pwsh, no docker image $IMAGE)"; exit 77; fi
if [ "$RUN" = docker ]; then W=$(mktemp -d "$HOME/.lumen-ps1-p6.XXXXXX"); else W=$(mktemp -d "${TMPDIR:-/tmp}/lumen-ps1-p6.XXXXXX"); fi
W=$(cd "$W" && pwd) || exit 1
trap 'rm -rf "$W"' EXIT
cp "$INST/lumen-install.ps1" "$W/lumen-install.ps1"
PASS=0; FAIL=0
ok() { echo "ok   $1"; PASS=$((PASS + 1)); }
bad() { echo "FAIL $1"; FAIL=$((FAIL + 1)); }
sha() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }

# fixtures: USB lists ("<name> <vid>:<pid> <class>") and power logs, one per file
mkdir -p "$W/fx"
printf '%s\n' "usb1 1d6b:0002 09" "usb3 1d6b:0002 09" "3-1 0e8d:7663 ff" "1-1 0951:1666 08" > "$W/fx/usb1"
printf '%s\n' "usb1 1d6b:0002 09" "3-1 368b:8d90 ff" "1-1 0bda:8153 ff" > "$W/fx/usb2"
printf '%s\n' "usb1 1d6b:0002 09" "3-1 368b:8d91 ff" "1-1 05e3:0610 09" "1-1.1 0951:1666 08" "1-1.2 0bda:8153" > "$W/fx/usb3"
printf '%s\n' "usb1 1d6b:0002 09" "3-1 0e8d:7961 ff" "" "bogus" > "$W/fx/usb4"
: > "$W/fx/usb5"
printf '%s\n' "D/gmpf_main(  311): powerEvent:type{POWER_BATTERY_LEVEL},val{80}" "D/gmpf_main(  311): IsAdapterPowered:1" > "$W/fx/pwr1"
printf '%s\n' "D/gmpf_main(  311): powerEvent:type{POWER_BATTERY_LEVEL},val{91}" "D/gmpf_main(  311): powerEvent:type{POWER_BATTERY_LEVEL},val{LowPowerAlarm}" \
  "D/gmpf_main(  311): powerEvent:type{POWER_ADPATER},val{AdapterOut}" > "$W/fx/pwr2"
printf '%s\n' "I/P6Battery( 900): P6Battery: read level=64 adapter=true source=3" > "$W/fx/pwr3"
printf '%s\n' "D/gmpf_main(  311): IsAdapterPowered:0" "D/gmpf_main(  311): powerEvent:type{POWER_ADPATER},val{AdapterInsert}" > "$W/fx/pwr4"
: > "$W/fx/pwr5"
conf() { sed -n "s/^$1=//p" "$INST/lib/projector.conf"; }
# the way back to stock: VENDOR_OK, RESTORE_MD5 and RESTORE_URL of projector.conf, chip / serial prefix / firmware it ran
conf VENDOR_OK > "$W/fx/vendor_ok"; conf RESTORE_MD5 > "$W/fx/restore_md5"; conf RESTORE_URL > "$W/fx/restore_url"
FWA=$(awk '{ print $1 }' "$W/fx/vendor_ok"); FWZ=$(awk '{ print $NF }' "$W/fx/vendor_ok")
printf '%s\n' "3|$FWA" "0|$FWZ" "|$FWA" "|$FWZ" "grep: /vendor/lib/firmware/dongle.cfg: No such file or directory|$FWZ" "0|$FWA" > "$W/fx/aic"
printf '%s\n' "0e8d:7663 XHN $FWA" "0e8d:7663 XHN $FWZ" "0e8d:7663 XHN v0.0.0" "368b:8d90 XHN $FWA" "- XHF $FWA" "- XHN -" "0e8d:7663 - -" > "$W/fx/back"

cp "$INST/lib/projector.conf" "$W/fx/conf_real"
{ cat "$W/fx/conf_real"; echo "MODEL G0058"; } > "$W/fx/conf_line"; { cat "$W/fx/conf_real"; echo "FLASH_ALSO=vendor"; } > "$W/fx/conf_key"
{ cat "$W/fx/conf_real"; echo "MODEL=G9999"; } > "$W/fx/conf_twice"; grep -v '^LOGICAL=' "$W/fx/conf_real" > "$W/fx/conf_less"

# the shell installer's functions, taken out of the script (from 'name() {' to the first line '}')
# (a one-line function: that line only)
fn() { awk -v n="$1() {" 'index($0, n) == 1 { on = 1; print; l = $0; sub(/[[:space:]]+#.*$/, "", l); if (l ~ /; }$/) exit; next }
  on { print } on && /^}/ { exit }' "$INST/lumen-install.sh"; }
{ grep '^P6_BCB_ARGS=' "$INST/lumen-install.sh"
  for f in p6_chip_name p6_usb_parse p6_power_parse p6_bcb_make p6_fw_first p6_fw_last p6_restore_md5 p6_restore_url p6_fw_back \
           p6_vendor_aic; do fn "$f"; done
  cat <<'EOF'
state_get() { printf '%s\n' "$ST_VENDOR"; }
P_VENDOR_OK=$(cat "$FX/vendor_ok"); P_RESTORE_MD5=$(cat "$FX/restore_md5"); P_RESTORE_URL=$(cat "$FX/restore_url")
echo "fw first=$(p6_fw_first)|last=$(p6_fw_last)"
for v in $(p6_fw_first) $(p6_fw_last) V0.0.0; do echo "restore $v md5=$(p6_restore_md5 "$v")|url=$(p6_restore_url "$v")"; done
while read -r chip pre vend; do
  ST_VENDOR=${vend#-}; echo "back ${chip:-} ${pre} ${vend} = $(p6_fw_back "${chip#-}" "${pre#-}")"
done < "$FX/back"
adbs() { cat "$FX/aic_out"; }
while IFS='|' read -r out fw; do
  printf '%s\n' "$out" > "$FX/aic_out"
  if p6_vendor_aic "$fw"; then r=True; else r=False; fi; echo "aic '$out' $fw = $r"
done < "$FX/aic"
for i in 1 2 3 4 5; do
  p6_usb_parse "$(cat "$FX/usb$i")"; echo "usb$i chip=$P6_CHIP|id=$P6_CHIPID|stick=$P6_STICK|other=$P6_OTHER"
done
for i in 1 2 3 4 5; do
  p6_power_parse "$(cat "$FX/pwr$i")"; echo "pwr$i lvl=$P6_LVL|ad=$P6_AD"
done
p6_bcb_make "$FX/bcb_sh.bin"
EOF
} > "$W/sh_part.sh"
FX=$W/fx bash "$W/sh_part.sh" > "$W/sh.out" 2>&1 || { bad "shell functions: $(cat "$W/sh.out")"; }

cat > "$W/t.ps1" <<'EOF'
param([string]$W)
$ErrorActionPreference = "Stop"
$errs = $null; $tok = $null
$ast = [System.Management.Automation.Language.Parser]::ParseFile("$W/lumen-install.ps1", [ref]$tok, [ref]$errs)
if ($errs.Count) { $errs | ForEach-Object { "PARSE $($_.Extent.StartLineNumber): $($_.Message)" }; exit 1 }
"parse ok"
$vars = @("PKeys", "P6BcbArgs", "P6BcbSha", "P6UsbCmd", "P6PwrCmd", "P6MntCmd", "P6AicCmd")
$asg = $ast.FindAll({ param($n) $n -is [System.Management.Automation.Language.AssignmentStatementAst] -and $n.Left -is [System.Management.Automation.Language.VariableExpressionAst] -and $vars -contains $n.Left.VariablePath.UserPath }, $false)
foreach ($a in $asg) { . ([scriptblock]::Create($a.Extent.Text)) }
$want = @("P6-Chip-Name", "P6-Usb-Parse", "P6-Power-Parse", "P6-Bcb-Bytes", "Fb-Allowed", "P6-Fw-First", "P6-Fw-Last", "P6-Restore-Md5", "P6-Restore-Url", "P6-Fw-Back", "P6-Vendor-Aic", "Load-Projector")
$defs = $ast.FindAll({ param($n) $n -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $want -contains $n.Name }, $true)
foreach ($d in $defs) { . ([scriptblock]::Create($d.Extent.Text)) }
$script:StVendor = ""
function State-Get($k) { return $script:StVendor }
$script:Prof = @{ VENDOR_OK = [IO.File]::ReadAllText("$W/fx/vendor_ok").Trim(); RESTORE_MD5 = [IO.File]::ReadAllText("$W/fx/restore_md5").Trim(); RESTORE_URL = [IO.File]::ReadAllText("$W/fx/restore_url").Trim() }
"fw first=$(P6-Fw-First)|last=$(P6-Fw-Last)"
foreach ($v in @((P6-Fw-First), (P6-Fw-Last), "V0.0.0")) { "restore $v md5=$(P6-Restore-Md5 $v)|url=$(P6-Restore-Url $v)" }
foreach ($l in [IO.File]::ReadAllLines("$W/fx/back")) {
  $f = @($l -split " "); $script:StVendor = $f[2].TrimStart("-")
  $chip = $f[0]; if ($chip -ceq "-") { $chip = "" }; $pre = $f[1]; if ($pre -ceq "-") { $pre = "" }
  "back $($f[0]) $($f[1]) $($f[2]) = $(P6-Fw-Back $chip $pre)"
}
function Adb { return $script:AdbOut }
foreach ($l in [IO.File]::ReadAllLines("$W/fx/aic")) {
  $f = $l -split "\|", 2; $script:AdbOut = $f[0]
  "aic '$($f[0])' $($f[1]) = $(P6-Vendor-Aic $f[1])"
}
foreach ($i in 1..5) {
  $u = P6-Usb-Parse ([IO.File]::ReadAllText("$W/fx/usb$i"))
  "usb$i chip=$($u.Chip)|id=$($u.ChipId)|stick=$(if ($u.Stick) { 1 } else { 0 })|other=$($u.Other)"
}
foreach ($i in 1..5) {
  $p = P6-Power-Parse ([IO.File]::ReadAllText("$W/fx/pwr$i"))
  "pwr$i lvl=$($p.Lvl)|ad=$($p.Ad)"
}
[IO.File]::WriteAllBytes("$W/fx/bcb_ps.bin", (P6-Bcb-Bytes))
"sha $P6BcbSha"
"cmd usb $P6UsbCmd"
"cmd pwr $P6PwrCmd"
"cmd mnt $P6MntCmd"
"cmd aic $P6AicCmd"
$script:P6BcbOk = $false
"allow misc off $(Fb-Allowed flash misc)"
$script:P6BcbOk = $true
"allow misc on $(Fb-Allowed flash misc)"
"allow userdata on $(Fb-Allowed format userdata) $(Fb-Allowed flash userdata) $(Fb-Allowed flash vendor)"
function Die($m) { throw $m }
foreach ($c in @("real", "line", "key", "twice", "less")) {
  $ProjectorConf = "$W/fx/conf_$c"
  try { Load-Projector; "conf $c $($script:Prof['MODEL']) $($script:ImgGlob)" } catch { "conf $c refused: $_" }
}
EOF
if [ "$RUN" = local ]; then out=$(pwsh -NoProfile -File "$W/t.ps1" -W "$W" 2>&1)
else out=$(docker run --rm -v "$W":/w "$IMAGE" pwsh -NoProfile -File /w/t.ps1 -W /w 2>&1 | grep -v "^WARNING: The requested image's platform" | sed "s|/w/|$W/|g"); fi
printf '%s\n' "$out" > "$W/ps.out"

if grep -qx "parse ok" "$W/ps.out"; then ok parse; else bad "parse: $out"; fi
# the erase request: same bytes, the pinned sha256 in both scripts
SHA_SH=$(sed -n 's/^P6_BCB_SHA=//p' "$INST/lumen-install.sh")
SHA_PS=$(sed -n 's/^sha //p' "$W/ps.out")
if [ -f "$W/fx/bcb_sh.bin" ] && [ -f "$W/fx/bcb_ps.bin" ] && cmp -s "$W/fx/bcb_sh.bin" "$W/fx/bcb_ps.bin" \
   && [ "$(sha "$W/fx/bcb_sh.bin")" = "$SHA_SH" ] && [ "$SHA_SH" = "$SHA_PS" ] && [ "$(wc -c < "$W/fx/bcb_sh.bin" | tr -d ' ')" = 2048 ]; then
  ok "erase request (sha256 ${SHA_SH:0:16}...)"
else bad "erase request: sh $(sha "$W/fx/bcb_sh.bin" 2>/dev/null) ps $(sha "$W/fx/bcb_ps.bin" 2>/dev/null) pinned $SHA_SH / $SHA_PS"; fi
want=$(printf '%s' 'boot-recovery' | od -An -tx1 | tr -d ' \n')
[ "$(head -c 13 "$W/fx/bcb_sh.bin" | od -An -tx1 | tr -d ' \n')" = "$want" ] \
  && [ "$(dd if="$W/fx/bcb_sh.bin" bs=1 skip=64 count=44 2>/dev/null)" = "$(printf 'recovery\n--wipe_data\n--reason=lumen-install\n')" ] \
  && ok "erase request layout" || bad "erase request layout: $(od -c "$W/fx/bcb_sh.bin" | head -6)"
# parsing: line by line the same
for k in usb1 usb2 usb3 usb4 usb5 pwr1 pwr2 pwr3 pwr4 pwr5; do
  a=$(grep "^$k " "$W/sh.out"); b=$(grep "^$k " "$W/ps.out")
  if [ -n "$a" ] && [ "$a" = "$b" ]; then ok "$a"; else bad "$k: sh '$a', ps '$b'"; fi
done
# and what they should say (the shell side; the ps1 side equals it above)
for l in "usb1 chip=MediaTek MT7663 (0e8d:7663)|id=0e8d:7663|stick=1|other=" "usb2 chip=AIC8800 (368b:8d90)|id=368b:8d90|stick=0|other=0bda:8153" \
         "usb3 chip=AIC8800 (368b:8d91)|id=368b:8d91|stick=1|other=05e3:0610 0bda:8153" "usb5 chip=|id=|stick=0|other=" \
         "pwr1 lvl=80|ad=1" "pwr2 lvl=91|ad=0" "pwr3 lvl=64|ad=1" "pwr4 lvl=|ad=1" "pwr5 lvl=|ad="; do
  grep -qxF -- "$l" "$W/sh.out" && ok "expected: $l" || bad "expected '$l': $(cat "$W/sh.out")"
done
# the commands: the same strings, no double quote
for c in usb:P6_USB_CMD pwr:P6_PWR_CMD mnt:P6_MNT_CMD aic:P6_AIC_CMD; do
  k=${c%%:*}; v=${c#*:}
  shv=$(bash -c "$(grep "^$v=" "$INST/lumen-install.sh"); printf '%s' \"\$$v\"")
  psv=$(sed -n "s/^cmd $k //p" "$W/ps.out")
  if [ -n "$shv" ] && [ "$shv" = "$psv" ] && ! printf '%s' "$shv" | grep -q '"'; then ok "command $k"; else bad "command $k: sh '$shv' ps '$psv'"; fi
done
# the way back to stock: line by line the same, and what it should be
for k in fw restore back aic; do
  a=$(grep "^$k " "$W/sh.out"); b=$(grep "^$k " "$W/ps.out")
  if [ -n "$a" ] && [ "$a" = "$b" ]; then ok "$k: $(printf '%s\n' "$a" | wc -l | tr -d ' ') lines the same"; else bad "$k: sh '$a' ps '$b'"; fi
done
A=V${FWA#v}; Z=V${FWZ#v}
URLZ=$(tr ' ' '\n' < "$W/fx/restore_url" | awk -v v="$Z:" 'index($0, v) == 1 { print substr($0, length(v) + 1) }')
MD5Z=$(tr ' ' '\n' < "$W/fx/restore_md5" | awk -F: -v v="$Z" '$2 == v { print $1 }')
for l in "fw first=$A|last=$Z" "restore $Z md5=$MD5Z|url=$URLZ" "restore V0.0.0 md5=|url=" \
         "back 0e8d:7663 XHN $FWA = $A" "back 0e8d:7663 XHN $FWZ = $Z" "back 0e8d:7663 XHN v0.0.0 = $A" \
         "back 368b:8d90 XHN $FWA = $Z" "back - XHF $FWA = $Z" "back - XHN - = $A" \
         "aic '3' $FWA = True" "aic '0' $FWZ = False" "aic '' $FWA = False" "aic '' $FWZ = True" "aic '0' $FWA = False"; do
  grep -qxF -- "$l" "$W/sh.out" && ok "expected: $l" || bad "expected '$l': $(grep -E '^(fw|restore|back|aic) ' "$W/sh.out")"
done
case "$MD5Z:$URLZ" in a14277a6c73676487a7de5ede36dc017:https://*/XGIMI_DRAGONHEALTHY_XN03C.bin) ok "the newest firmware has its md5 and URL ($Z)" ;;
  *) bad "the newest firmware $Z: md5 '$MD5Z' url '$URLZ'" ;; esac
grep -qx "allow misc off False" "$W/ps.out" && grep -qx "allow misc on True" "$W/ps.out" && grep -qx "allow userdata on False False False" "$W/ps.out" \
  && ok "Fb-Allowed: misc only while the erase request is written" || bad "Fb-Allowed: $(grep '^allow' "$W/ps.out")"
grep -qxF "conf real $(conf MODEL) lumen-os-$(conf IMAGE_TOKEN)-*-system.img" "$W/ps.out" && [ "$(grep -cE '^conf (line|key|twice) refused: internal: .*line [0-9]+ is not valid' "$W/ps.out")" = 3 ] \
  && grep -q '^conf less refused: internal: .* has no LOGICAL' "$W/ps.out" && ok "lib/projector.conf read, and a broken one refused" || bad "projector.conf: $(grep '^conf' "$W/ps.out")"
echo "installer ps1 play6: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
