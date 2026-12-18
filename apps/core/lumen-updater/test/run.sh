#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host checks of the shared updater (apps/core/lumen-updater): sh apps/core/lumen-updater/test/run.sh
#   1. the model-free parts on the module sources: Outcome (the result after a restart), the one-time statistics
#      notice, UpdateService's worker (JobRunner: a second "Install now" is dropped, only the newest job ends the
#      service), the gate block strings in every locale (strings_parity.py), the firmware refusal (firmware_text.py);
#   2. per updater recipe (Z9X, HB, Play 6), assembled: the statistics adapter (StatsTest), the facts of the two
#      install ways (KindTest), the model table of README.md (TargetFactsTest), the service wiring (one UpdateService, the install drop of each InstallWay);
#   3. PackageDownload over the shared download (test/download.sh; the download itself: apps/core/lumen-download/test/run.sh);
#   4. parity with the three updaters it replaced (test/parity/run.sh: behaviour transcript + static face);
#   5. always the newest build (NewestTest: a fake GitHub over HTTPS on loopback) and the wiring of every path into Newest;
#   6. deltas only for their exact source build, the full package after any delta failure (DeltaTest).
# Host only, no device, no network (the download test talks to its own server on loopback). Writes only a temp dir. The model checks stay with the
# one updater app (apps/updater/test/{fixed,neutral,recovery}/run.sh).
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
HJ=$G/apps/sdk/framework-full-headers.jar
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_updater_core.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
S=$HERE/src/org/lumen/updater
TS=$HERE/test/org/lumen/updater

"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/o" "$S/Outcome.java" "$S/BootVerdict.java" \
  "$S/GateVerdict.java" "$S/GateReason.java" "$S/InstallError.java" "$TS/OutcomeTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/o" org.lumen.updater.OutcomeTest
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/notice" "$S/NoticeRule.java" "$TS/NoticeTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/notice" org.lumen.updater.NoticeTest
# the update modes (2026-12-16): Notify only by default, a saved choice stays, the idle window's whitelist
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/auto" "$S/AutoMode.java" "$TS/AutoModeTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/auto" org.lumen.updater.AutoModeTest
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/jobs" "$S/ServiceJob.java" "$S/JobRunner.java" \
  "$TS/JobRunnerTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/jobs" org.lumen.updater.JobRunnerTest
# Cancel during an install: update_engine's cancel off the main thread, the clean-up waits for it (CancelFlow)
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/cancel" "$S/CancelFlow.java" "$S/ServiceJob.java" \
  "$S/JobRunner.java" "$TS/CancelFlowTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/cancel" org.lumen.updater.CancelFlowTest "$S/UpdateService.java"
# Lumen OS Live: "Check for updates" checks, a newer version is news with its way through the XGIMI system
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/live" "$S/UpdateState.java" "$S/LiveScreen.java" \
  "$TS/LiveScreenTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/live" org.lumen.updater.LiveScreenTest
# while an install job runs, its last check and its preparation show as the install, never as a new offer (Shown)
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/shown" "$S/UpdateState.java" "$S/Shown.java" \
  "$TS/ShownTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/shown" org.lumen.updater.ShownTest
# one focus language for every button of the update screens (2026-11-30) and the notes list
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/look" "$S/ButtonLook.java" "$S/Changelog.java" \
  "$TS/UiLookTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/look" org.lumen.updater.UiLookTest
# the screens use it: each button names its role, each screen opens on ButtonLook's first focus (the consent on Allow,
# never a destructive button), the buttons come before the notes, the button kit fills only the focused state
python3 -B - "$S/UpdaterActivity.java" "$S/Ui.java" "$S/Store.java" "$S/Ota.java" <<'EOP'
import re, sys
a = open(sys.argv[1], encoding="utf-8").read()
ui = open(sys.argv[2], encoding="utf-8").read()
store = open(sys.argv[3], encoding="utf-8").read()
ota = open(sys.argv[4], encoding="utf-8").read()
bad = []
calls = re.findall(r"addButton\(row,([^;]*?)ButtonLook\.Role\.(\w+)", a, re.S)
if len(calls) != len(re.findall(r"addButton\(row,\s*(?:R\.string|s ==|getString\(R\.string)", a)):
    bad.append("an addButton call without a ButtonLook.Role")
role = {}
for labels, r in calls:
    for label in re.findall(r"R\.string\.\w+", labels):
        role.setdefault(label, set()).add(r)
for label in ("R.string.btn_cancel", "R.string.btn_cancel_update"):
    if role.get(label) != {"DESTRUCTIVE"}:
        bad.append("%s must be DESTRUCTIVE everywhere (got %s)" % (label, role.get(label)))
for label in ("R.string.btn_download_install", "R.string.consent_allow", "R.string.btn_restart_now", "R.string.btn_check"):
    if role.get(label) != {"PRIMARY"}:
        bad.append("%s must be PRIMARY (got %s)" % (label, role.get(label)))
consent = a[a.index("private View renderConsent()"):]
consent = consent[:consent.index("\n    }\n")]
if consent.index("R.string.consent_allow") > consent.index("R.string.consent_deny"):
    bad.append("consent: Allow must come first")
if "return firstFocus();" not in consent:
    bad.append("consent: must open on firstFocus()")
main = a[a.index("private View renderMain("):]
main = main[:main.index("\n    }\n")]
avail = main[main.index("case DOWNLOADED: {"):main.index("case DOWNLOADING:")]
if avail.index("row = buttons();") > avail.index("changelog(m)"):
    bad.append("offer: the buttons must come before the notes")
if "return deny" in a or "View deny" in a:
    bad.append("a screen opens on the deny button")
# while it installs nothing offers the install again: Close (not destructive) first and focused, Cancel after it; the
# preparation before update_engine starts (Shown.preparing) is the same install screen, never the offer
inst = a[a.index("private View renderInstalling("):]
inst = inst[:inst.index("\n    }\n")]
ib = re.findall(r"addButton\(row, R\.string\.(\w+), ButtonLook\.Role\.(\w+)", inst)
if ib != [("btn_close", "SECONDARY"), ("btn_cancel", "DESTRUCTIVE")] or "return firstFocus();" not in inst:
    bad.append("installing: Close then Cancel, opening on firstFocus (got %s)" % ib)
if "R.string.inst_title" not in inst or "R.string.inst_hint" not in inst or "R.string.inst_retry" not in inst:
    bad.append("installing: the title, the hint and the second-try note")
if "case INSTALLING:\n                return renderInstalling(st, ver);" not in main:
    bad.append("installing: the INSTALLING state must use renderInstalling")
prep = "if (Shown.preparing(s, st.installQueued())) return renderInstalling(st, ver);"
if prep not in main or main.index(prep) > main.index("switch (s) {"):
    bad.append("installing: the preparation must be shown as the install before the state screens")
ref = a[a.index("private void refresh() {"):]
ref = ref[:ref.index("\n    }\n")]
if "Shown.preparing(s, st.installQueued())" not in ref:
    bad.append("refresh: the screen key must change when the preparation starts or ends")
dyn = a[a.index("private void updateDynamic(Store st) {"):]
dyn = dyn[:dyn.index("\n    }\n")]
if "boolean preparing = Shown.preparing(st.state(), st.installQueued());" not in dyn \
        or "UpdateState s = preparing ? UpdateState.INSTALLING : st.state();" not in dyn \
        or "progress.set(preparing ? -1f : f);" not in dyn or "R.string.inst_preparing" not in dyn:
    bad.append("updateDynamic: the preparation glides with its own words, no stale per cent")
# a full package offered after its delta failed on this build says so (the size jump of 772 MB was unexplained)
if "DeltaRule.refusedFits(m, Ota.buildId(), Ota.currentVersionCode(), st.refusedDeltas())" not in avail \
        or "R.string.avail_full_after_delta" not in avail:
    bad.append("offer: a full package after a failed delta must name why")
# one body size on the page: the notes in their card use the page's body role
notes = a[a.index("private void changelog("):]
notes = notes[:notes.index("\n    }\n")]
if "Ui.text(this, sb, Ui.BODY," not in notes or "CARD_TEXT" in a + ui:
    bad.append("the notes must use the page's body role Ui.BODY (no second body size)")
# the per cent figure keeps its reading order in Arabic and Hebrew
if "figure.setTextDirection(View.TEXT_DIRECTION_LTR);" not in a:
    bad.append("the progress figure must be laid out LTR")
# Lumen Home's update chip follows the updater: every state move and every new offer nudges it, only through the
# signature permission (the chip then reads the state from StateProvider)
sst = store[store.index("public void setState(UpdateState s) {"):]
sst = sst[:sst.index("\n    }\n")]
sof = store[store.index("public void setOffer("):]
sof = sof[:sof.index("\n    }\n")]
if "boolean moved = s != state();" not in sst or "if (moved) Ota.announce(app, s);" not in sst:
    bad.append("Store.setState must announce every state move to the chip")
if "Ota.announce(app, state());" not in sof:
    bad.append("Store.setOffer must announce a new offer to the chip")
siq = store[store.index("public void setInstallQueued(boolean on) {"):]
siq = siq[:siq.index("\n    }\n")]
if "Ota.announce(app, Shown.of(state(), on));" not in siq or "changed();" not in siq:
    bad.append("Store.setInstallQueued must refresh the screen and nudge the chip (the preparation is the install)")
ann = ota[ota.index("static void announce("):]
ann = ann[:ann.index("\n    }\n")]
if "c.sendBroadcast(i, PERM_STATE);" not in ann or "new Intent(ACTION_STATE)" not in ann:
    bad.append("Ota.announce must send ACTION_STATE only to holders of PERM_STATE")
btn = ui[ui.index("static TextView button("):]
btn = btn[:btn.index("\n    }\n")]
if "sl.addState(REST, face(c, role, false, r));" not in btn or "sl.addState(FOCUSED, face(c, role, true, r));" not in btn:
    bad.append("Ui.button: the rest and focus faces must come from ButtonLook")
# Lumen OS Live (LiveScreen): the screen opens (no hand-over that closes it), checks, and offers no download or install
oc = a[a.index("protected void onCreate(Bundle b) {"):]
oc = oc[:oc.index("\n    }\n")]
if "live = Ota.T.dsuHandover && Dsu.running();" not in oc or "finish()" in oc:
    bad.append("Lumen OS Live: onCreate must set live and keep the screen open")
if "if (live) {" not in main or main.index("if (live) {") > main.index("switch (s) {") \
        or "if (v == LiveScreen.NEWER || v == LiveScreen.CURRENT) return renderLive(st, v, m);" not in main:
    bad.append("Lumen OS Live: renderMain must hand NEWER and CURRENT to renderLive before the job screens")
lv = a[a.index("private View renderLive("):]
lv = lv[:lv.index("\n    }\n")]
li = a[a.index("private void liveInstall("):]
li = li[:li.index("\n    }\n")]
for word in ("UpdateService", "install()", "btn_download_install", "btn_install", "btn_resume", "startInstall"):
    if word in lv or word in li:
        bad.append("Lumen OS Live: %s on the Live screen" % word)
if lv.count("getString(R.string.status_version, Ota.currentVersion())") != 2:
    bad.append("Lumen OS Live: both the newer and the current screen name the version it runs")
if "R.string.live_newer_body" not in lv or "R.string.live_note" not in lv or "b -> check()" not in lv or lv.count("liveInstall(row);") != 2:
    bad.append("Lumen OS Live: the newer text, the note, the check button and Install permanently on both screens")
if "if (Dsu.installer(this))" not in li or "b -> Dsu.openInstaller(this)" not in li:
    bad.append("Lumen OS Live: Install permanently only when the installer is there, and it opens it")
# Restart and reinstall with VERSION (LiveNext): only for a version of ours, first on the newer screen, the restart only
# after the gate's ok, the way by hand kept
ln = a[a.index("private void liveNext(String version) {"):]
ln = ln[:ln.index("\n    }\n")]
nw = lv[:lv.index("title(getString(R.string.status_up_to_date));")]
if "boolean next = LiveNext.ok(nv);" not in nw or "addButton(row, getString(R.string.btn_live_next, nv), ButtonLook.Role.PRIMARY" not in nw \
        or "b -> liveNext(nv)" not in nw or nw.index("b -> liveNext(nv)") > nw.index("liveInstall(row);") \
        or "if (next && nextFailed) body(getString(R.string.live_next_failed), Ui.WARN);" not in nw \
        or "R.string.live_next_body" not in nw or "R.string.live_newer_body" not in nw:
    bad.append("Lumen OS Live: Restart and reinstall first on the newer screen, for a version of ours, its failure said")
if "LiveNext.Result r = LiveNext.ask(Ota.PROPS, Ota.CLOCK, version);" not in ln or "if (r == LiveNext.Result.OK) reboot();" not in ln \
        or not ln.lstrip().startswith("private void liveNext(String version) {\n        bg(() -> {"):
    bad.append("Lumen OS Live: liveNext asks the gate in the background and restarts only after its ok")
if '"|" + nextFailed + "|"' not in a:
    bad.append("Lumen OS Live: a failed request must redraw the screen (refresh key)")
if bad:
    sys.exit("FAIL update screens: " + "; ".join(bad))
print("ok   update screens: roles on every button, first focus by ButtonLook, buttons before the notes")
print("ok   update screens in Lumen OS Live: the check and its answer, Install permanently, no download or install")
EOP
python3 -B "$HERE/test/strings_parity.py" "$HERE" "$HERE/res"
# a row title without a value, or over its value (stacked, the side column), wraps and takes the row's width: a long
# title is never cut at the card's edge (ru "Установить с USB-накопителя" at a large text size)
python3 -B - "$S/Ui.java" <<'EOP'
import re, sys
s = open(sys.argv[1], encoding="utf-8").read()
row = s[s.index("static LinearLayout row(Context c, CharSequence title, CharSequence value, View.OnClickListener l, boolean stacked)"):]
row = row[:row.index("\n    }\n")]
need = ["boolean wraps = stacked || value == null || value.length() == 0;", "t.setSingleLine(!wraps);",
        "if (wraps) t.setMaxLines(ROW_TITLE_LINES);", ": new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));"]
miss = [n for n in need if n not in row]
bad = re.findall(r"t\.setSingleLine\(true\)", row)
if miss or bad:
    sys.exit("FAIL Ui.row: a title without a value or a stacked title must wrap (missing %s%s)" % (miss, " single line" if bad else ""))
print("ok   Ui.row: titles without a value and stacked titles wrap")
EOP
# the firmware refusal of a newer release: plain words, the supported and the own firmware, in every language
python3 -B "$HERE/test/firmware_text.py" "$HERE/res"
# the texts people see: no DSU, vbmeta or slot in any language of any app (the updater's consent and block texts)
python3 -B "$G/tools/i18n/test/ui_words_test.py" "$G"
# a javac argument file, one quoted path per line: the checkout path may hold blanks ("XGIMI PLAY 6")
find "$HERE/test/parity/json" -name '*.java' | sed 's/.*/"&"/' > "$OUT/json.files"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/json" @"$OUT/json.files"

# the model table (README.md): the facts of each model's Target, by the model code (every model's build has one APK
# name, the model's data makes the difference)
D=https://github.com/Project-Lumen-OS/lumen-os/releases/download/
GD=https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/
# the neutral updater's compressed-snapshot wire ids: those of every model that builds it with vabc=yes in its OTA data
# (the X50 family and, since an earlier change, the 19 RS models: RS30, RS 20, T10); the X50 family's five are pinned
VABC_IDS=$(python3 -B -c 'import os, sys
sys.path.insert(0, os.path.join(sys.argv[1], "release", "ota"))
sys.path.insert(0, os.path.join(sys.argv[1], "tools", "devices"))
import ota_conf, devices
reg, ids = devices.load(sys.argv[1]), []
for c, d in sorted(reg.items()):
    if "LumenUpdater" in d.get("apps", ()) and d.get("ota_conf") == "yes":
        o = ota_conf.parse(os.path.join(sys.argv[1], "devices", c, "ota.conf"))
        if o["vabc"] == "yes":
            ids.append(o["wire_id"])
print(",".join(sorted(ids)))' "$G")
for id in titanmax titannoir titanpro x50 x50max; do
  case ",$VABC_IDS," in *",$id,"*) ;; *) echo "FAIL the X50 family wire id $id has no compressed snapshots"; exit 1 ;; esac
done
[ "$(echo "$VABC_IDS" | tr ',' '\n' | grep -c .)" = 24 ] || { echo "FAIL compressed-snapshot wire ids: want 24 (5 X50 family + 19 RS), got $VABC_IDS"; exit 1; }
facts() {
  case $1 in
    g0082) echo "props=ro.lumen device=z9x versions=LEGACY channels=FIXED default=${D}z9x/update-public-nogms.json" \
      "beta=${D}z9x/update-public-beta.json guide=${GD}hidl/ dir=APP_DATA install=UPDATE_ENGINE checks=Z9X_GATE" \
      "dsu=false hide=false vabc=" ;;
    g0130) echo "props=ro.lumen device=prop:ro.lumen.ota.device versions=O1 channels=PAIR default= beta=null" \
      "guide=null dir=APP_DATA install=UPDATE_ENGINE checks=prop:ro.lumen.ota.boot_gate:LUMEN_GATE dsu=true" \
      "hide=true vabc=$VABC_IDS" ;;
    g0058) echo "props=ro.lumen device=play6 versions=LEGACY channels=FIXED default=${D}play6/update-play6.json" \
      "beta=null guide=${GD} dir=CACHE install=RECOVERY checks=RECOVERY dsu=false hide=false vabc=" ;;
  esac
}

for spec in "g0082 LumenUpdater" "g0130 LumenUpdater" "g0058 LumenUpdater"; do
  set -- $spec
  A=$OUT/$1
  python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --device "$1" --app "$2" --out "$A" --quiet
  mkdir -p "$OUT/stats-$1"
  "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/stats-$1" -cp "$HJ:$AJ" -sourcepath "$A/src" \
    "$A/src/org/lumen/updater/Stats.java" "$TS/StatsTest.java"
  "$JAVA_HOME/bin/java" -cp "$OUT/stats-$1:$AJ:$HJ" org.lumen.updater.StatsTest
  mkdir -p "$OUT/kind-$1"
  "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/kind-$1" -cp "$OUT/json:$HJ:$AJ" -sourcepath "$A/src" \
    "$TS/KindTest.java"
  "$JAVA_HOME/bin/java" -cp "$OUT/kind-$1:$OUT/json:$AJ:$HJ" org.lumen.updater.KindTest
  mkdir -p "$OUT/facts-$1"
  "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/facts-$1" -cp "$HJ:$AJ" -sourcepath "$A/src" \
    "$TS/TargetFactsTest.java"
  # shellcheck disable=SC2046
  "$JAVA_HOME/bin/java" -cp "$OUT/facts-$1:$AJ:$HJ" org.lumen.updater.TargetFactsTest $(facts "$1")
done

# the one UpdateService goes through JobRunner, and each way drops a second install its own way (the Z9X and the HB:
# the running INSTALL job repeats it; the Play 6: any running job, so the USB copy and the signature check never race)
svc=$S/UpdateService.java
for want in 'private final JobRunner jobs = new JobRunner();' 'if (!jobs.mayEnd()) return;' 'jobs.start(kind, () -> {' \
    'if (InstallWay.current().dropsInstall(this)) break;'; do
  grep -qF "$want" "$svc" || { echo "FAIL UpdateService: missing: $want"; exit 1; }
done
if grep -qE 'Thread (prev|w) = worker' "$svc"; then echo "FAIL UpdateService: a worker outside JobRunner"; exit 1; fi
grep -qF 'public boolean dropsInstall(ServiceHost h) { return h.repeat(ServiceJob.INSTALL); }' "$S/ViaUpdateEngine.java" \
  || { echo "FAIL update_engine way: second Install now not dropped"; exit 1; }
grep -qF 'public boolean dropsInstall(ServiceHost h) { return h.busy(); }' "$S/ViaRecovery.java" \
  || { echo "FAIL recovery way: an install races a running job"; exit 1; }
# every model is data: no model name in the module's code
if grep -nE '"(z9x|hb|play6|x50|x50max|G0[0-9]{3}|horse_popular|goat_elegant|dragon_healthy)"' "$S"/*.java; then
  echo "FAIL a model name in the shared updater code (it belongs to a Target)"; exit 1
fi
echo "service wiring passed=3 failed=0"

# always the newest build (Newest): the real check, download switch and install recheck against a fake GitHub over
# HTTPS (a throwaway certificate for 127.0.0.1 that also signs the test manifests)
N=$OUT/newest
mkdir -p "$N"
"$JAVA_HOME/bin/keytool" -genkeypair -alias lumen -keyalg RSA -keysize 2048 -dname CN=127.0.0.1 -ext SAN=ip:127.0.0.1 \
  -validity 2 -storetype PKCS12 -keystore "$N/ks.p12" -storepass lumentest -keypass lumentest -noprompt 2>/dev/null
find "$HERE/test/parity/stubs" -name '*.java' | sed 's/.*/"&"/' > "$OUT/stubs.files"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$N/stubs" -cp "$HJ:$AJ" @"$OUT/stubs.files"
python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --device g0082 --app LumenUpdater --out "$N/app" --quiet
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -implicit:class -d "$N/c" -cp "$N/stubs:$OUT/json:$HJ:$AJ" \
  -sourcepath "$N/app/src" "$TS/NewestTest.java"
"$JAVA_HOME/bin/java" -Djava.io.tmpdir="$N" -Djavax.net.ssl.trustStore="$N/ks.p12" -Djavax.net.ssl.trustStorePassword=lumentest \
  -Djavax.net.ssl.trustStoreType=PKCS12 -cp "$N/c:$N/stubs:$OUT/json:$AJ:$HJ" org.lumen.updater.NewestTest "$N/ks.p12" lumentest
# the requests of the updater under "No contact with Lumen servers": redirects by hand, every hop checked, no hidden resend
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -implicit:class -d "$N/h" -cp "$N/stubs:$OUT/json:$HJ:$AJ" \
  -sourcepath "$N/app/src" "$TS/HttpHopsTest.java"
"$JAVA_HOME/bin/java" -Djava.io.tmpdir="$N" -Djavax.net.ssl.trustStore="$N/ks.p12" -Djavax.net.ssl.trustStorePassword=lumentest \
  -Djavax.net.ssl.trustStoreType=PKCS12 -cp "$N/h:$N/stubs:$OUT/json:$AJ:$HJ" org.lumen.updater.HttpHopsTest "$N/ks.p12" lumentest
# the last step of an install on an image with a last copy (Finish): the request, the answer, the hold of the remote
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/finish" "$S/Finish.java" "$TS/FinishTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/finish" org.lumen.updater.FinishTest
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/livenext" "$S/Finish.java" "$S/LiveNext.java" "$TS/LiveNextTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/livenext" org.lumen.updater.LiveNextTest
# deltas: the source build takes its delta, anything else (and a failed delta) the full package (DeltaTest)
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -implicit:class -d "$N/d" -cp "$N/stubs:$OUT/json:$HJ:$AJ" \
  -sourcepath "$N/app/src:$HERE/test" "$TS/DeltaTest.java"
"$JAVA_HOME/bin/java" -Djava.io.tmpdir="$N" -cp "$N/d:$N/stubs:$OUT/json:$AJ:$HJ" org.lumen.updater.DeltaTest
# every path goes through Newest: the check, the download, the install, the boot, the job and the screen
want() {  # FILE TEXT
  grep -qF "$2" "$S/$1" || { echo "FAIL $1: missing: $2"; exit 1; }
}
# the user's word (2026-12-15): the install takes only the package the update screen showed with its sha256
want UpdateService.java '                if (!confirmedNow(st)) return;'
want UpdateService.java 'if (p != null && Newest.confirmed(st.confirmedSha(), p.sha256)) return true;'
want UpdaterActivity.java 'Store.get(this).setConfirmedSha(shown != null ? shown.sha256 : "");'
# the update modes (2026-12-16): the default, the row, what the check job does, the idle install and its hash
want Store.java 'public int autoMode() { return p.getInt("auto", AutoMode.DEFAULT); }'
want UpdaterActivity.java 'st.setAutoMode(AutoMode.next(st.autoMode()));'
want UpdaterActivity.java 'int mode = AutoMode.shown(st.autoMode());'
want UpdaterActivity.java 'int[] autoNames = {R.string.auto_off, R.string.auto_notify, R.string.auto_download, R.string.auto_install};'
want UpdaterActivity.java 'int autoHint = AutoMode.installsAlone(mode, Ota.T.install.installsAfterRestart) ? R.string.auto_hint_install'
want CheckJob.java 'if (!AutoMode.checks(st.autoMode())) return false;'
want CheckJob.java 'if (AutoMode.installsAlone(mode, Ota.T.install.installsAfterRestart)) IdleInstall.schedule(this);'
want CheckJob.java 'if (AutoMode.downloads(mode) && (s == UpdateState.AVAILABLE || s == UpdateState.PAUSED)) {'
want CheckJob.java 'if (params.getJobId() == IdleInstall.JOB) {'
want CheckJob.java 'again = !IdleInstall.run(this);'
want IdleInstall.java '.setRequiresDeviceIdle(true)'
want IdleInstall.java 'if (!AutoMode.installsAlone(st.autoMode(), Ota.T.install.installsAfterRestart)) return true;'
want IdleInstall.java 'if (s != UpdateState.DOWNLOADED) return true;'
want IdleInstall.java 'if (!free(c)) return false;'
want IdleInstall.java 'Log.i(Ota.TAG, "auto install (Install automatically, idle window): Lumen OS " + m.version + " sha256 " + p.sha256);'
want IdleInstall.java 'st.setConfirmedSha(p.sha256);'
want IdleInstall.java 'c.getString(R.string.avail_sha256, p.sha256));'
want IdleInstall.java 'UpdateService.start(c, UpdateService.ACTION_INSTALL, false);'
want IdleInstall.java 'boolean playing = am != null && am.isMusicActive();'
want IdleInstall.java 'boolean ok = AutoMode.idleFree(h, f, playing);'
want IdleInstall.java 'if (i.topActivity != null && !DREAM.equals(i.topActivity.getClassName())) return i.topActivity;'
want UpdateService.java 'if (p != null && p.sha256.equalsIgnoreCase(st.autoSha()) && !IdleInstall.free(this)) return;'
if grep -n 'pm.reboot\|\.reboot(' "$S/IdleInstall.java" "$S/CheckJob.java"; then
  echo "FAIL the automatic install restarts the projector by itself (the new version starts at the user's restart)"; exit 1
fi
sed -n '/public void finish() {/,/^    }$/p' "$S/UpdateService.java" | grep -m2 -E 'IdleInstall.free|setFinishDue\(false\)' | head -1 \
  | grep -q IdleInstall.free || { echo "FAIL finish: the idle gate must come before the last copy is taken"; exit 1; }
want UpdaterActivity.java 'body(getString(R.string.avail_sha256, p.sha256), Ui.DIM);'
# a delta gives way to the full package on every failure path (DeltaRule, Newest.deltaFailed)
want Newest.java 'UpdateManifest.Pkg p = DeltaRule.choose(m, Ota.buildId(), running, usb, o.refusedDeltas());'
want UpdateService.java 'if (Newest.deltaFailed(st, "metadata sha256", UpdateState.DOWNLOADING)) return false;'
want UpdateService.java 'Newest.deltaFailed(st, "payload check", UpdateState.DOWNLOADING);'
want UpdateService.java 'if (Newest.deltaFailed(st, "sha256", UpdateState.DOWNLOADING)) return false;'
want UpdateService.java 'if (gone(e) && Newest.deltaFailed(st, e.getMessage(), UpdateState.DOWNLOADING)) return false;'
# the end of an install (ApplyEnd): code 20 once = the same package again, then a delta gives way to the full package
want UpdateService.java 'if (code == ApplyEnd.CODE_SOURCE_CHANGED) st.addApplyFailure(sha);'
want UpdateService.java 'case CHANGED: st.setError("err_install_changed", ""); break;'
want UpdateService.java 'if (Newest.deltaFailed(st, "update_engine code " + code, UpdateState.AVAILABLE)) {'
want UpdateService.java '} while (st.takeRetry() && !jobs.stopRequested());'
want UpdateService.java 'if (st.takeRetry() && !jobs.stopRequested()) installNewest();'
python3 -B - "$S/UpdateService.java" <<'EOP'
import sys
s = open(sys.argv[1], encoding="utf-8").read()
oc = s[s.index("public void onComplete(int code) {"):]
oc = oc[:oc.index("\n    }\n")]
r = oc[oc.index("case RETRY:"):]
r = r[:r.index("break;")]
bad = []
# the waiting worker leaves its loop when the state moves: the request must be there before the state moves
if "st.requestRetry();" not in r or "st.setState(UpdateState.DOWNLOADED);" not in r \
        or r.index("st.requestRetry();") > r.index("st.setState(UpdateState.DOWNLOADED);"):
    bad.append("onComplete RETRY: requestRetry before DOWNLOADED, the files kept")
if "deleteFiles" in r or "refuseDelta" in r or "deltaFailed" in r:
    bad.append("onComplete RETRY: the package and its files stay")
inn = s[s.index("private void installNewest() {"):]
inn = inn[:inn.index("\n    }\n")]
need = ["st.takeRetry();", "st.setInstallQueued(true);", "if (!newest()) return;", "install();",
        "} finally {\n            st.setInstallQueued(false);"]
miss = [n for n in need if n not in inn]
if miss or inn.index("st.setInstallQueued(true);") > inn.index("if (!newest()) return;"):
    bad.append("installNewest: the install shows from its last check on, once more on request (missing %s)" % miss)
if bad:
    sys.exit("FAIL UpdateService install end: " + "; ".join(bad))
print("ok   install end: code 20 once = the same package again, the install shown from its last check on")
EOP
# the last copy (Finish): the install without the slot switch on such an image, 52 = the step, the switch only after
# a checked copy, the hold's property the one the projector app reads, the gate's request the probe's property
want Engine.java 'h.add(ApplyEnd.switchHeader(lastCopy));'
want Engine.java 'ue.setShouldSwitchSlotOnReboot(meta.getAbsolutePath());'
want ViaUpdateEngine.java 'Engine.get().apply(src, p, last);'
want ViaUpdateEngine.java 'if (st.finishDue()) h.finish();'
want ViaUpdateEngine.java 'if (st.finishDue() && s == Ota.UE_IDLE) {'
want UpdateService.java 'switch (ApplyEnd.of(code, p != null && p.isDelta(), failedBefore, Ota.lastCopy())) {'
want UpdateService.java 'st.setFinishDue(false);                       // once: a second pass would copy into a switched slot'
want UpdateService.java 'if (r == Finish.Result.OK && meta != null && meta.isFile() && Engine.get().switchSlot(meta)) {'
want Store.java 'if (s != UpdateState.INSTALLING) e.remove("finish_due");'
want Preflight.java 'return b != null ? b : lastCopy(Ota.prop(Finish.LIST), Ota.prop("ro.boot.xgimi.modelname").trim());'
want Ota.java 'static boolean lastCopy() { return Finish.needed(prop(Finish.LIST)); }'
python3 -B - "$S" "$G" <<'EOP'
import re, sys
S, G = sys.argv[1], sys.argv[2]
r = lambda p: open(p, encoding="utf-8").read()
svc = r(S + "/UpdateService.java")
fin = svc[svc.index("public void finish() {"):]
fin = fin[:fin.index("\n    }\n")]
bad = []
# the notice and the hold end on every path: the copy runs inside try, the notice goes in finally
if not re.search(r"FinishScreen screen = FinishScreen\.show\(this\);\s*Finish\.Result r;\s*try \{\s*r = Finish\.copy\(Ota\.PROPS, Ota\.CLOCK\);\s*\} finally \{\s*screen\.hide\(\);", fin):
    bad.append("finish: the notice is shown around the copy only and removed in finally")
if fin.index("st.setFinishDue(false);") > fin.index("Finish.copy("):
    bad.append("finish: the due flag goes before the copy (no second pass)")
if fin.index("Finish.copy(") > fin.index("switchSlot("):
    bad.append("finish: the switch only after the copy")
oc = svc[svc.index("public void onComplete(int code) {"):]
oc = oc[:oc.index("\n    }\n")]
f = oc[oc.index("case FINISH:"):oc.index("case READY:")]
if "st.setFinishDue(true);" not in f or "return;" not in f or "setState(" in f or "switchSlot" in f:
    bad.append("onComplete FINISH: only the due flag, the state stays INSTALLING, no switch here")
hold = re.search(r'HOLD = "([^"]+)"', r(S + "/Finish.java")).group(1)
prop = re.search(r'PROP = "([^"]+)"', r(G + "/apps/core/lumen-remote/src/org/lumen/remote/keys/UpdateHold.java")).group(1)
if hold != prop:
    bad.append("the hold property: updater %s, projector app %s" % (hold, prop))
req = re.search(r'REQUEST = "([^"]+)", REQUEST_VALUE = "finish"', r(S + "/Finish.java")).group(1)
if 'static final String REQUEST = "%s";' % req not in r(S + "/Preflight.java"):
    bad.append("the gate request property differs from Preflight.REQUEST")
rc = r(G + "/release/ota/image/lumen_ota.rc")
if "on property:%s=finish" % req not in rc or "sys.lumen.ota.finish" not in r(G + "/release/ota/image/lumen_ota.sh"):
    bad.append("lumen_ota.rc / .sh: the finish request and its answer")
if 'ANSWER = "sys.lumen.ota.finish"' not in r(S + "/Finish.java"):
    bad.append("Finish.ANSWER")
if bad:
    sys.exit("FAIL last copy wiring: " + "; ".join(bad))
print("ok   last copy: no switch at the install's end, the checked copy under the notice and the hold, then the switch")
EOP
want StateProvider.java 'UpdateState s = Shown.of(st.state(), st.installQueued());'
want StateProvider.java 'float pr = Shown.preparing(st.state(), st.installQueued()) ? 0f'
want UpdateService.java 'return e instanceof HttpError && (((HttpError) e).code == 404 || ((HttpError) e).code == 410);'
want ViaUpdateEngine.java 'if (Newest.deltaFailed(st, "metadata signature", UpdateState.AVAILABLE)) return;'
want ViaUpdateEngine.java 'if (Newest.deltaFailed(st, "applyPayload: " + e.getMessage(), UpdateState.AVAILABLE)) {'
want Store.java 'if (bar <= 0 || !v.substring(0, bar).equals(Ota.buildId())) return Collections.emptySet();'
want Store.java 'p.edit().putString("delta_refused", Ota.buildId() + "|" + String.join(",", s)).apply();'
want Checker.java 'CheckResult r = Newest.check(st, urls, Http::fetchFresh, Trust::verifyWithSystemCerts, Ota.currentVersionCode(),'
want Checker.java 'Newest.Read r = Newest.read(Http::fetchFresh, Trust::verifyWithSystemCerts, c[1]);'
want Checker.java 'return Newest.dropStale(Store.get(c), Ota.currentVersionCode(), why);'
want Checker.java 'CheckResult r = Newest.accept(st, m, true, dir.getAbsolutePath(), before, Ota.currentVersionCode(),'
want Checker.java 'if (r.kept) return r;'
want UpdateService.java 'return Newest.downloadNewest(Store.get(this), this::downloadOnce);'
want UpdateService.java 'return Newest.beforeInstall(Store.get(this), () -> Checker.check(this), this::download);'
want UpdateService.java 'if (download() && then) installNewest();'
want UpdateService.java 'if (!newest()) return;'
want UpdateService.java 'public boolean stopRequested() { return jobs.stopRequested() || Newest.superseded(p.json, st); }'
want UpdateService.java 'if (recheck.due(SystemClock.elapsedRealtime(), UpdateService.this.online())) Checker.check(UpdateService.this);'
want UpdateService.java 'recheck.offline();'
want BootReceiver.java 'if (target.isEmpty()) Checker.dropStaleOffer(c, "boot");'
want CheckJob.java 'CheckResult r = Checker.check(this);'
want CheckJob.java '.setPeriodic(CHECK_EVERY_MS, CHECK_FLEX_MS)'
want CheckJob.java 'if (periodic == null || periodic.getIntervalMillis() != CHECK_EVERY_MS) {'
want UpdaterActivity.java '} else if (s != UpdateState.READY && s != UpdateState.CHECKING && !Shown.preparing(s, st.installQueued())'
want Store.java 'public final class Store implements Newest.Offers {'
# the projector's HTTP stack (OkHttp) adds no cache header of its own: the manifest request carries them itself
want Http.java 'ParallelDownload.request(OPENER, fresh(url), c -> {'
want Http.java 'c.setIfModifiedSince(0);'
want Http.java 'c.setRequestProperty("Cache-Control", "no-cache, no-store, max-age=0");'
want Http.java 'c.setRequestProperty("Pragma", "no-cache");'
if sed -n '/private boolean downloadOnce/,/^    }$/p' "$S/UpdateService.java" | grep -q 'setState(UpdateState.DOWNLOADED)'; then
  echo "FAIL UpdateService: a download marks itself DOWNLOADED outside Newest.downloadNewest"; exit 1
fi
sed -n '/private void run(Store st)/,/^    }$/p' "$S/CheckJob.java" | grep -m1 -E 'Checker.check|ACTION_DOWNLOAD' | grep -q Checker.check \
  || { echo "FAIL CheckJob: a paused download resumes before the check"; exit 1; }
echo "newest wiring passed=1 failed=0"

sh "$HERE/test/download.sh"
sh "$HERE/test/parity/run.sh"
echo "lumen-updater host tests: green"
