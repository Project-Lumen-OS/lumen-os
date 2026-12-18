#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""mutate.py: targeted mutants of the shared updater and its model data (apps/core/lumen-updater). Each mutant
changes one line of the module, of a model's target spec or of the program that writes Target.java from it
(apps/updater/README.md), runs the tests that own it and must make them fail; the
file is restored after every mutant, also on an error. Run from the tree root:

  python3 apps/core/lumen-updater/test/mutate.py [NAME...]

Prints KILLED / ALIVE per mutant and exits 1 when one stays alive or a mutation no longer applies.
"""
import os
import subprocess
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", ".."))
CORE = "apps/core/lumen-updater/src/org/lumen/updater/"
Z9X = "devices/g0082/apps/updater/target.spec"
HB = "apps/updater/target.spec"
P6 = "devices/g0058/apps/updater/target.spec"
GEN = "apps/updater/tools/UpdaterTarget.java"
T_CORE = "sh apps/core/lumen-updater/test/run.sh"
T_HB = "sh apps/updater/test/neutral/run.sh"
T_Z9X = "sh apps/updater/test/fixed/run.sh"
T_P6 = "sh apps/updater/test/recovery/run.sh"
T_HOOKS = "bash apps/live-installer/test/hooks_tests.sh"
T_WIRE = "python3 -B tools/devices/devices.py check-wire"
RES = "apps/core/lumen-updater/res/"
T_WORDS = "python3 -B tools/i18n/test/ui_words_test.py"
T_PARITY = "sh apps/core/lumen-updater/test/parity/run.sh"
T_DL = "sh apps/core/lumen-updater/test/download.sh"
# the parity run must turn red with the German consent text gone (only the "key still there" rule catches it):
# green when it does, red when the rewritten-text rule lets a missing text through
T_PARITY_GONE = ("cp " + RES + "values-de/strings.xml ${TMPDIR:-/tmp}/lumen_mut_de.xml && "
                 "grep -v 'name=.consent_body.>' ${TMPDIR:-/tmp}/lumen_mut_de.xml > " + RES + "values-de/strings.xml && "
                 "{ sh apps/core/lumen-updater/test/parity/run.sh; r=$?; cp ${TMPDIR:-/tmp}/lumen_mut_de.xml " + RES
                 + "values-de/strings.xml; [ $r -ne 0 ]; }")

# the last copy's own test, alone (Finish: the request, the answer, the hold; seconds)
T_FIN = ('d=$(mktemp -d) && "${JAVA_HOME:+$JAVA_HOME/bin/}javac" -nowarn -d "$d" ' + CORE + 'Finish.java '
         'apps/core/lumen-updater/test/org/lumen/updater/FinishTest.java && "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$d" '
         'org.lumen.updater.FinishTest')
# Lumen OS Live's "Restart and reinstall with VERSION" (LiveNext: the version, the request, the answer; seconds)
T_NEXT = ('d=$(mktemp -d) && "${JAVA_HOME:+$JAVA_HOME/bin/}javac" -nowarn -d "$d" ' + CORE + 'Finish.java ' + CORE + 'LiveNext.java '
          'apps/core/lumen-updater/test/org/lumen/updater/LiveNextTest.java && "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$d" '
          'org.lumen.updater.LiveNextTest')
# Cancel during an install (CancelFlow and its wiring in UpdateService; seconds)
T_CANCEL = ('d=$(mktemp -d) && \"${JAVA_HOME:+$JAVA_HOME/bin/}javac\" -nowarn -d \"$d\" ' + CORE + 'CancelFlow.java '
            + CORE + 'ServiceJob.java ' + CORE + 'JobRunner.java '
            'apps/core/lumen-updater/test/org/lumen/updater/CancelFlowTest.java && '
            '\"${JAVA_HOME:+$JAVA_HOME/bin/}java\" -cp \"$d\" org.lumen.updater.CancelFlowTest ' + CORE + 'UpdateService.java')

# name, file, old, new, tests (any failing test kills it)
MUTANTS = [
    # an earlier change (user reports): Cancel during an install never waits for update_engine on the
    # main thread, and the clean-up still reads the engine state only after the cancel returned
    ("cancel_inline", CORE + "CancelFlow.java", "        t.start();\n        return t;", "        t.run();\n        return t;",
     [T_CANCEL]),
    ("cancel_always", CORE + "CancelFlow.java", "        if (!installing) return null;\n", "", [T_CANCEL]),
    ("cancel_never", CORE + "CancelFlow.java", "        if (!installing) return null;\n",
     "        if (true) return null;\n", [T_CANCEL]),
    ("cancel_no_wait", CORE + "CancelFlow.java", "            cancel.join(ms);", "            cancel.join(1);", [T_CANCEL]),
    ("cancel_wait_forever", CORE + "CancelFlow.java", "            cancel.join(ms);", "            cancel.join();",
     [T_CANCEL]),
    ("cancel_failure_thrown", CORE + "CancelFlow.java", "                failed.accept(e);",
     "                throw new RuntimeException(e);", [T_CANCEL]),
    ("svc_cancel_on_main", CORE + "UpdateService.java",
     "                final Thread engineCancel = CancelFlow.start(st.state() == UpdateState.INSTALLING,\n"
     "                        () -> InstallWay.current().cancel(), e -> Log.w(Ota.TAG, \"cancel\", e));",
     "                if (st.state() == UpdateState.INSTALLING) InstallWay.current().cancel();\n"
     "                final Thread engineCancel = null;", [T_CANCEL]),
    ("svc_cleanup_no_wait", CORE + "UpdateService.java", "                    CancelFlow.await(engineCancel);\n", "",
     [T_CANCEL]),
    # an earlier change (2026-12-02): the vendor's read-write xgimiconfig is copied by the updater as the last step,
    # checked, under a full-screen notice and a hold of the remote for those seconds only, then the slot switch
    ("fin_no_hold", CORE + "Finish.java", "if (!p.set(HOLD, String.valueOf(start + WAIT_MS + HOLD_EXTRA_MS))) return Result.REFUSED;",
     "if (false) return Result.REFUSED;", [T_FIN]),
    ("fin_hold_kept", CORE + "Finish.java", '            p.set(HOLD, "");', "            p.set(HOLD, String.valueOf(start + WAIT_MS));", [T_FIN]),
    ("fin_hold_long", CORE + "Finish.java", "HOLD_EXTRA_MS = 5_000;", "HOLD_EXTRA_MS = 50_000;", [T_FIN]),
    ("fin_wait_short", CORE + "Finish.java", "WAIT_MS = 110_000;", "WAIT_MS = 30_000;", [T_FIN]),
    ("fin_stale_answer", CORE + "Finish.java", 'if (!p.set(ANSWER, "") || !p.set(REQUEST, "")', 'if (!p.set(REQUEST, "")', [T_FIN]),
    ("fin_no_retrigger", CORE + "Finish.java", 'if (!p.set(ANSWER, "") || !p.set(REQUEST, "") || !p.set(REQUEST, REQUEST_VALUE))',
     'if (!p.set(ANSWER, "") || !p.set(REQUEST, REQUEST_VALUE))', [T_FIN]),
    ("fin_changed_ok", CORE + "Finish.java", 'a.startsWith("bad:write")) return Result.CHANGED;', 'a.startsWith("bad:write")) return Result.OK;', [T_FIN]),
    ("fin_refused_ok", CORE + "Finish.java", 'if (a.startsWith("bad:")) return Result.REFUSED;', 'if (a.startsWith("bad:")) return Result.OK;', [T_FIN]),
    ("fin_no_resend", CORE + "Finish.java", "if (!started && !resent && waited >= RESEND_MS) {", "if (false) {", [T_FIN]),
    ("fin_never_times_out", CORE + "Finish.java", "if (waited >= WAIT_MS) return Result.TIMEOUT;", "if (waited >= WAIT_MS * 1000) return Result.TIMEOUT;", [T_FIN]),
    ("fin_needed_blank", CORE + "Finish.java", "return list != null && !list.trim().isEmpty();", "return list != null && !list.isEmpty();", [T_FIN]),
    # Restart and reinstall (LiveNext)
    ("next_any_version", CORE + "LiveNext.java", "return version != null && version.length() <= 40 && OURS.matcher(version).matches();",
     "return version != null;", [T_NEXT]),
    ("next_long_version", CORE + "LiveNext.java", "version.length() <= 40 && ", "", [T_NEXT]),
    ("next_upper_version", CORE + "LiveNext.java", '"[0-9]+\\\\.[0-9]+\\\\.[0-9]+(-[0-9a-z]+)*"', '"[0-9]+\\\\.[0-9]+\\\\.[0-9]+(-[0-9a-zA-Z]+)*"', [T_NEXT]),
    ("next_stale_answer", CORE + "LiveNext.java", 'if (!p.set(ANSWER, "") || !p.set(VERSION, version)', 'if (!p.set(VERSION, version)', [T_NEXT]),
    ("next_no_version", CORE + "LiveNext.java", ' || !p.set(VERSION, version)', "", [T_NEXT]),
    ("next_no_retrigger", CORE + "LiveNext.java", '|| !p.set(REQUEST, "") || !p.set(REQUEST, REQUEST_VALUE)) {\n            return Result.REFUSED;',
     '|| !p.set(REQUEST, REQUEST_VALUE)) {\n            return Result.REFUSED;', [T_NEXT]),
    ("next_refused_ok", CORE + "LiveNext.java", 'if (a.startsWith("bad:")) return Result.REFUSED;', 'if (a.startsWith("bad:")) return Result.OK;', [T_NEXT]),
    ("next_no_resend", CORE + "LiveNext.java", "if (!resent && waited >= RESEND_MS) {", "if (false) {", [T_NEXT]),
    ("next_resend_always", CORE + "LiveNext.java", "if (!resent && waited >= RESEND_MS) {", "if (waited >= RESEND_MS) {", [T_NEXT]),
    ("next_never_times_out", CORE + "LiveNext.java", "if (waited >= WAIT_MS) return Result.TIMEOUT;", "if (waited >= WAIT_MS * 1000) return Result.TIMEOUT;", [T_NEXT]),
    ("next_ui_reboot_always", CORE + "UpdaterActivity.java", "if (r == LiveNext.Result.OK) reboot();", "reboot();", [T_CORE]),
    ("next_ui_any_version", CORE + "UpdaterActivity.java", "boolean next = LiveNext.ok(nv);", "boolean next = true;", [T_CORE]),
    ("next_ui_failure_unsaid", CORE + "UpdaterActivity.java", '"|" + nextFailed + "|"', '"|"', [T_CORE]),
    ("applyend_finish_always", CORE + "ApplyEnd.java", "if (code == Ota.ERR_UPDATED_BUT_NOT_ACTIVE && lastCopy) return Next.FINISH;",
     "if (code == Ota.ERR_UPDATED_BUT_NOT_ACTIVE) return Next.FINISH;", [T_CORE]),
    ("applyend_finish_never", CORE + "ApplyEnd.java", "if (code == Ota.ERR_UPDATED_BUT_NOT_ACTIVE && lastCopy) return Next.FINISH;", "", [T_CORE]),
    ("switch_header_fixed", CORE + "ApplyEnd.java", '"SWITCH_SLOT_ON_REBOOT=" + (lastCopy ? "0" : "1")', '"SWITCH_SLOT_ON_REBOOT=1"', [T_CORE]),
    ("engine_header_last_ignored", CORE + "Engine.java", "h.add(ApplyEnd.switchHeader(lastCopy));", "h.add(ApplyEnd.switchHeader(false));", [T_CORE]),
    ("engine_no_switch", CORE + "Engine.java", "ue.setShouldSwitchSlotOnReboot(meta.getAbsolutePath());", "", [T_CORE]),
    ("via_apply_switches", CORE + "ViaUpdateEngine.java", "Engine.get().apply(src, p, last);", "Engine.get().apply(src, p, false);", [T_CORE]),
    ("via_no_finish", CORE + "ViaUpdateEngine.java", "            if (st.finishDue()) h.finish();\n", "", [T_CORE]),
    ("via_watch_copies_switched", CORE + "ViaUpdateEngine.java", "if (st.finishDue() && s == Ota.UE_IDLE) {",
     "if (st.finishDue() && (s == Ota.UE_IDLE || s == Ota.UE_NEED_REBOOT)) {", [T_CORE]),
    ("svc_finish_ready", CORE + "UpdateService.java", "                st.setFinishDue(true);\n                return;",
     "                st.setState(UpdateState.READY);\n                return;", [T_CORE]),
    ("svc_switch_unchecked", CORE + "UpdateService.java", "if (r == Finish.Result.OK && meta != null && meta.isFile() && Engine.get().switchSlot(meta)) {",
     "if (meta != null && meta.isFile() && Engine.get().switchSlot(meta)) {", [T_CORE]),
    ("svc_finish_twice", CORE + "UpdateService.java", "        st.setFinishDue(false);                       // once: a second pass would copy into a switched slot\n",
     "", [T_CORE]),
    ("svc_notice_kept", CORE + "UpdateService.java", "        } finally {\n            screen.hide();\n        }",
     "        } finally {\n        }", [T_CORE]),
    ("store_due_kept", CORE + "Store.java", '        if (s != UpdateState.INSTALLING) e.remove("finish_due");', "", [T_CORE]),
    ("preflight_last_unchecked", CORE + "Preflight.java",
     'return b != null ? b : lastCopy(Ota.prop(Finish.LIST), Ota.prop("ro.boot.xgimi.modelname").trim());', "return b;", [T_CORE]),
    ("preflight_last_any", CORE + "Preflight.java", 'return why == null ? null : new Block("blk_partitions", "last copy");', "return null;", [T_HB]),
    ("ota_last_never", CORE + "Ota.java", "static boolean lastCopy() { return Finish.needed(prop(Finish.LIST)); }",
     "static boolean lastCopy() { return false; }", [T_CORE]),
    ("fin_hold_prop", CORE + "Finish.java", 'HOLD = "sys.lumen.ota.hold";', 'HOLD = "sys.lumen.ota.hold";', [T_CORE]),
    ("fin_request_prop", CORE + "Finish.java", 'REQUEST = "sys.lumen.ota.request", REQUEST_VALUE = "finish";',
     'REQUEST = "sys.lumen.ota.request", REQUEST_VALUE = "finish";', [T_CORE]),
    ("z9x_wire_id", Z9X, "\ndevice z9x\n", "\ndevice z9y\n", [T_CORE]),
    ("z9x_checks", Z9X, "\nchecks z9x_gate\n", "\nchecks lumen_gate\n", [T_CORE]),
    ("z9x_versions", Z9X, "\nversions legacy\n", "\nversions o1\n", [T_CORE]),
    ("z9x_beta_file", Z9X, " update-public-beta.json\n", " update-public-test.json\n", [T_CORE, T_Z9X]),
    ("z9x_dsu", Z9X, "\ndsu_handover false\n", "\ndsu_handover true\n", [T_CORE, T_HOOKS]),
    ("hb_rule", HB, "\nchannels pair\n", "\nchannels fixed\n", [T_CORE, T_HB]),
    ("hb_dsu", HB, "\ndsu_handover true\n", "\ndsu_handover false\n", [T_CORE, T_HOOKS]),
    ("hb_hide", HB, "\nhide_without_device true\n", "\nhide_without_device false\n", [T_CORE]),
    ("hb_default_gate", HB, " lumen_gate\n", " z9x_gate\n", [T_CORE, T_HB]),
    ("hb_versions", HB, "\nversions o1\n", "\nversions legacy\n", [T_CORE, T_HB]),
    ("p6_install", P6, "\ninstall recovery\n", "\ninstall update_engine\n", [T_CORE]),
    ("p6_dir", P6, "\ndir cache\n", "\ndir app_data\n", [T_CORE]),
    ("p6_wire_id", P6, "\ndevice play6\n", "\ndevice play7\n", [T_CORE, T_P6, T_WIRE]),
    # the program that writes Target.java from a spec: the channel tag folder, the guide address
    ("gen_channel_slash", GEN, 'append(channel).append("/\\";\\n\\n")', 'append(channel).append("\\";\\n\\n")',
     [T_CORE, T_Z9X]),
    ("gen_guide_branch", GEN, '"/blob/main/%s\\")"', '"/blob/master/%s\\")"', [T_Z9X, T_P6]),
    ("kind_skip", CORE + "InstallKind.java", "RECOVERY(false, false, true, true)", "RECOVERY(false, false, false, true)",
     [T_CORE]),
    ("kind_payload", CORE + "InstallKind.java", "UPDATE_ENGINE(true, true, false, false)",
     "UPDATE_ENGINE(false, true, false, false)", [T_CORE]),
    ("kind_meta_named", CORE + "InstallKind.java", "return payloadFacts || !p.metadataUrl.isEmpty();",
     "return payloadFacts;", [T_CORE]),
    ("pair_beta_suffix", CORE + "ChannelRule.java", 'beta = "update-" + d + "-test.json"',
     'beta = "update-" + d + "-beta.json"', [T_CORE, T_HB]),
    ("gate_name", CORE + "InstallChecks.java", 'LUMEN_GATE("lumen_ota",', 'LUMEN_GATE("lumen",', [T_HB]),
    ("first_refusal", CORE + "Preflight.java", "            if (b != null) return b;\n        }\n        return null;",
     "            if (b != null) continue;\n        }\n        return null;", [T_CORE, T_HB]),
    ("vbmeta_bit", CORE + "Preflight.java", "if ((flags & 2) == 0)", "if ((flags & 1) == 0)", [T_CORE, T_HB]),
    ("guide_format", CORE + "UpdateTarget.java", 'return g + "/" + lang + ".md#" + section;',
     'return g + "/" + lang + "#" + section;', [T_CORE, T_HB]),
    ("dsu_guard", CORE + "UpdateService.java", "if (Ota.T.dsuHandover && Dsu.running())", "if (Dsu.running())",
     [T_HOOKS]),
    ("live_offer_as_current", CORE + "LiveScreen.java", "case AVAILABLE: case PAUSED: case DOWNLOADED: return NEWER;",
     "case AVAILABLE: return NEWER;", [T_CORE]),
    ("live_job_screen", CORE + "LiveScreen.java", "            default: return CURRENT;", "            default: return ERROR;", [T_CORE]),
    ("live_off", CORE + "UpdaterActivity.java", "live = Ota.T.dsuHandover && Dsu.running();", "live = false;",
     [T_CORE, T_HOOKS]),
    ("live_download_button", CORE + "UpdaterActivity.java",
     "            addButton(row, R.string.btn_later, ButtonLook.Role.SECONDARY, b -> finish());",
     "            addButton(row, R.string.btn_later, ButtonLook.Role.SECONDARY, b -> install());", [T_CORE]),
    ("live_install_ungated", CORE + "UpdaterActivity.java", "        if (Dsu.installer(this)) {", "        if (true) {",
     [T_CORE, T_HOOKS]),
    ("pair_needs_wire_id", CORE + "ChannelRule.java", "return !t.device().isEmpty() && u.startsWith(\"https://\") ? u : \"\";",
     "return u.startsWith(\"https://\") ? u : \"\";", [T_HB]),
    ("accepts_any", CORE + "Channels.java", "if (want.equals(f)) return true;", "if (!f.isEmpty()) return true;",
     [T_HB]),
    ("vendor_check", CORE + "Preflight.java", "!vendorIncremental.contains(vendor)", "vendorIncremental.isEmpty()",
     [T_HB]),
    ("recovery_drop", CORE + "ViaRecovery.java", "{ return h.busy(); }", "{ return h.repeat(ServiceJob.INSTALL); }",
     [T_CORE]),
    # STORAGE: the vendor's Virtual A/B compression must be what the model's payloads use (X50 on, HB off)
    ("vabc_ignored", CORE + "Preflight.java", "if (on != Ota.T.compressedSnapshots())", "if (on)", [T_HB]),
    ("vabc_one_way", CORE + "Preflight.java", "if (on != Ota.T.compressedSnapshots())",
     "if (on && !Ota.T.compressedSnapshots())", [T_HB]),
    ("vabc_arg", CORE + "Preflight.java", 'on ? "compression on" : "compression off"', '"compression on"', [T_HB]),
    ("vabc_any_device", CORE + "UpdateTarget.java", "return compressedSnapshots.contains(device());",
     "return !compressedSnapshots.isEmpty();", [T_HB]),
    ("vabc_builder", CORE + "UpdateTarget.java", "compressedSnapshots = new TreeSet<>(Arrays.asList(wireIds));",
     "compressedSnapshots = new TreeSet<>();", [T_CORE, T_HB]),
    # the compressed-snapshot wire ids: the program reads devices/*/ota.conf vabc=yes, the test compares
    ("vabc_gen_all", GEN, 'if (on.equals("yes")) ids.add(id);', 'ids.add(id);', [T_CORE, T_HB]),
    ("vabc_gen_no", GEN, 'if (on.equals("yes")) ids.add(id);', 'if (on.equals("no")) ids.add(id);', [T_CORE, T_HB]),
    ("vabc_gen_last", GEN, 'if (l.startsWith("vabc=")) on = l.substring(5).trim();',
     'if (l.startsWith("vabc=") && on == null) on = "yes";', [T_CORE, T_HB]),
    ("vabc_conf_side", "apps/updater/test/neutral/run.sh", 'if c["vabc"] == "yes":', 'if c["vabc"] == "no":', [T_HB]),
    # PLAIN WORDS: no DSU, vbmeta or slot on screen, in any language (tools/i18n/ui_words.py), and the parity of the
    # updaters accepts a rewritten text only while the key keeps a text in that folder (test/parity/rewritten.txt)
    ("words_consent_slot", RES + "values/strings.xml", "copy the projector’s own XGIMI system files to the update",
     "copy the projector’s own XGIMI system files to the other slot", [T_WORDS]),
    ("words_consent_vbmeta_ru", RES + "values-ru/strings.xml", "Ничего никуда не отправляется.",
     "Ничего никуда не отправляется, vbmeta не записывается.", [T_WORDS]),
    ("words_block_slot_ja", RES + "values-ja/strings_lumen_ota.xml", "プロジェクターは再起動を待っています。",
     "プロジェクターは次にシステムスロット B から起動します。", [T_WORDS]),
    ("words_block_slot_zh", RES + "values-zh-rCN/strings_lumen_ota.xml", "投影仪正在等待重启。",
     "投影仪下次将从系统槽位 B 启动。", [T_WORDS]),
    ("words_block_dsu_de", RES + "values-de/strings_lumen_ota.xml",
     "Updates lassen sich in dieser Version nicht sicher installieren.",
     "Updates lassen sich in dieser DSU-Version nicht sicher installieren.", [T_WORDS]),
    ("words_no_russian", "tools/i18n/ui_words.py", '("slot (ru, uk, be, kk)", re.compile(r"слот", re.I)),', "",
     [T_WORDS]),
    ("words_no_arrays", "tools/i18n/ui_words.py", 'elif el.tag in ("plurals", "string-array"):',
     'elif el.tag in ("plurals",):', [T_WORDS]),
    ("words_refs_any", "tools/i18n/ui_words.py", 'if REF.fullmatch(t):', 'if REF.match(t):', [T_WORDS]),
    ("parity_rewrite_any", "apps/core/lumen-updater/test/parity/run.sh",
     "if l and not (m and m.group(2) in keys and m.group(1) in now):", "if l and not (m and m.group(2) in keys):",
     [T_PARITY_GONE]),
    ("parity_rewrite_unlisted", "apps/core/lumen-updater/test/parity/rewritten.txt", "\nconsent_body\n", "\n",
     [T_PARITY]),
    ("consent_args_back", RES + "values/strings.xml", "Your calibration and settings stay untouched.",
     "Your calibration and settings stay untouched (%1$s).", [T_CORE]),
    # CHANNEL BY BUILD TYPE, VERSION FIRST, FIRMWARE TEXT (updater-channel-fix): a beta build reads the beta channel
    # when never chosen, a manifest with nothing newer is up to date before any requirement, the firmware refusal
    # names the own and the supported firmware in plain words
    ("beta_default_off", CORE + "Ota.java", "return choice != null ? choice : betaBuild();",
     "return choice != null ? choice : false;", [T_HB, T_Z9X]),
    ("beta_default_url", CORE + "Ota.java", "return choice != null ? choice : betaBuild();",
     "return choice != null ? choice : Ota.channelFile(image).endsWith(\"-test.json\");", [T_HB, T_Z9X]),
    ("prerelease_no_rc", CORE + "VersionScheme.java", '-(beta|rc)[1-9][0-9]?"', '-(beta)[1-9][0-9]?"', [T_HB, T_Z9X]),
    ("prerelease_any_dash", CORE + "VersionScheme.java", '.matches(".*[0-9]-(beta|rc)[1-9][0-9]?")',
     '.contains("-")', [T_HB]),
    ("vendor_before_version", CORE + "Preflight.java",
     "        if (versionCode <= cur) return new Block(\"uptodate\", \"\");\n",
     "        if (!vendorIncremental.isEmpty() && !vendorIncremental.contains(Ota.prop(\"ro.vendor.build.version.incremental\")))"
     " return new Block(\"blk_vendor\", \"\");\n        if (versionCode <= cur) return new Block(\"uptodate\", \"\");\n",
     [T_HB]),
    ("channel_before_version", CORE + "Preflight.java",
     "        if (versionCode <= cur) return new Block(\"uptodate\", \"\");\n",
     "        if (!Channels.accepts(channel)) return new Block(\"blk_channel\", channel);\n"
     "        if (versionCode <= cur) return new Block(\"uptodate\", \"\");\n", [T_HB, T_Z9X]),
    ("vendor_arg_swapped", CORE + "Preflight.java", 'args(vendor.isEmpty() ? "?" : vendor, String.join(", ", vendorIncremental))',
     'args(String.join(", ", vendorIncremental), vendor.isEmpty() ? "?" : vendor)', [T_HB]),
    ("format_no_pad", CORE + "Preflight.java", 'out[i] = i < p.length ? p[i] : "?";', "out[i] = i < p.length ? p[i] : \"\";",
     [T_HB]),
    ("firmware_body_one_arg", RES + "values-fr/strings.xml", "Elle fonctionne avec le firmware %2$s.",
     "Elle fonctionne avec le firmware.", [T_CORE]),
    ("firmware_body_dash", RES + "values/strings.xml", "Nothing changes on your projector.",
     "Nothing changes on your projector \u2014 promise.", [T_CORE]),
    ("firmware_body_slot_ru", RES + "values-ru/strings.xml", "На проекторе ничего не изменится.",
     "Слот проектора не изменится.", [T_CORE]),
    # PACKAGE DOWNLOAD: the sha256 pass and the bad file (the download itself: apps/core/lumen-download/test/mutate.py)
    ("dl_no_hash_retry", CORE + "PackageDownload.java", "static final int HASH_RETRIES = 1;",
     "static final int HASH_RETRIES = 0;", [T_DL]),
    ("dl_keep_bad_file", CORE + "PackageDownload.java", "            ParallelDownload.discard(dst);\n", "", [T_DL]),
    # always the newest build (Newest, NewestTest against the fake server, the wiring checks of test/run.sh)
    ("newest_stale_copy", CORE + "Newest.java", "if (saved != null && m.versionCode < saved.versionCode) {",
     "if (saved != null && m.versionCode < 0) {", [T_CORE]),
    ("newest_replace_downloading", CORE + "Newest.java", "} else if (before == UpdateState.DOWNLOADING) {",
     "} else if (before == UpdateState.ERROR) {", [T_CORE]),
    ("newest_replace_deletes", CORE + "Newest.java", """            } else {
                o.deleteFiles();
                o.setOffer(m.json, p.json, usb, usbDir);""", """            } else {
                o.setOffer(m.json, p.json, usb, usbDir);""", [T_CORE]),
    ("newest_no_checking_while_dl", CORE + "Newest.java", "if (before != UpdateState.DOWNLOADING) o.setState(UpdateState.CHECKING);",
     "o.setState(UpdateState.CHECKING);", [T_CORE]),
    ("newest_busy_downloading", CORE + "Newest.java", "if (before == UpdateState.INSTALLING || before == UpdateState.READY) return",
     "if (before == UpdateState.INSTALLING || before == UpdateState.READY || before == UpdateState.DOWNLOADING) return",
     [T_CORE]),
    ("newest_pair_once", CORE + "Newest.java", "static final int PAIR_TRIES = 3;", "static final int PAIR_TRIES = 1;", [T_CORE]),
    ("newest_failed_hides", CORE + "Newest.java", "            if (keeps(o, before)) o.setState(before);\n            else o.setError(res, \"\");",
     "            o.setError(res, \"\");", [T_CORE]),
    ("newest_404_idle", CORE + "Newest.java", "o.setState(keeps(o, before) ? before : UpdateState.IDLE);", "o.setState(UpdateState.IDLE);", [T_CORE]),
    ("newest_drop_channel", CORE + "Newest.java", "boolean channel = saved != null && !Channels.accepts(saved.channel);",
     "boolean channel = false;", [T_CORE]),
    ("newest_drop_equal", CORE + "Outcome.java", "return offered >= 0 && offered <= current;",
     "return offered >= 0 && offered < current;", [T_CORE]),
    ("newest_superseded", CORE + "Newest.java", "return !working.equals(o.packageJson());", "return false;", [T_CORE]),
    ("newest_commit_superseded", CORE + "Newest.java", "                if (!superseded(pkg, o)) {\n                    if (ok)",
     "                if (true) {\n                    if (ok)", [T_CORE]),
    ("newest_before_install", CORE + "Newest.java", "            check.run();\n            UpdateState s = o.state();",
     "            UpdateState s = o.state();", [T_CORE]),
    ("newest_recheck_gap", CORE + "Newest.java", "if (!start && !gap && nowMs - last < EVERY_MS && nowMs >= last) return false;",
     "if (!start && nowMs - last < EVERY_MS && nowMs >= last) return false;", [T_CORE]),
    ("newest_recheck_start", CORE + "Newest.java", "if (!start && !gap && nowMs - last < EVERY_MS && nowMs >= last) return false;",
     "if (!gap && nowMs - last < EVERY_MS && nowMs >= last) return false;", [T_CORE]),
    ("newest_recheck_interval", CORE + "Newest.java", "if (!start && !gap && nowMs - last < EVERY_MS && nowMs >= last) return false;",
     "if (!start && !gap) return false;", [T_CORE]),
    ("newest_recheck_offline", CORE + "Newest.java", "if (!online) return false;", "if (false) return false;", [T_CORE]),
    ("keep_available", CORE + "Outcome.java", 'return "AVAILABLE".equals(before) || "DOWNLOADING".equals(before)',
     'return "DOWNLOADING".equals(before)', [T_CORE]),
    ("fresh_query", CORE + "Http.java", "ParallelDownload.request(OPENER, fresh(url), c -> {", "ParallelDownload.request(OPENER, url, c -> {", [T_CORE]),
    ("fresh_pragma", CORE + "Http.java", 'c.setRequestProperty("Pragma", "no-cache");', "", [T_CORE]),
    # no context handed over = the switch cannot be read = on: nothing is connected (fail closed)
    ("no_context_open", CORE + "Http.java", "if (net == null || !NoContact.allows(net, url))", "if (net != null && !NoContact.allows(net, url))", [T_CORE]),
    ("no_context_opener", CORE + "Http.java", "return net == null || NoContact.on(net);", "return net != null && NoContact.on(net);", [T_CORE]),
    ("check_fresh", CORE + "Checker.java", "CheckResult r = Newest.check(st, urls, Http::fetchFresh,", "CheckResult r = Newest.check(st, urls, Http::fetch,",
     [T_CORE]),
    ("usb_kept", CORE + "Checker.java", "if (r.kept) return r;", "", [T_CORE]),
    ("svc_install_newest", CORE + "UpdateService.java", "                if (!newest()) return;\n", "", [T_CORE]),
    # the user's word (2026-12-15): the install takes only the package he confirmed with its sha256 on screen
    ("consent_any_package", CORE + "Newest.java",
     "return confirmedSha != null && !confirmedSha.isEmpty() && confirmedSha.equalsIgnoreCase(offerSha);",
     "return true;", [T_CORE]),
    ("consent_empty_word", CORE + "Newest.java", "return confirmedSha != null && !confirmedSha.isEmpty() && ",
     "return confirmedSha != null && ", [T_CORE]),
    ("consent_case", CORE + "Newest.java", "confirmedSha.equalsIgnoreCase(offerSha);", "confirmedSha.equals(offerSha);",
     [T_CORE]),
    ("consent_not_checked", CORE + "UpdateService.java", "                if (!confirmedNow(st)) return;\n", "", [T_CORE]),
    ("consent_not_recorded", CORE + "UpdaterActivity.java",
     "Store.get(this).setConfirmedSha(shown != null ? shown.sha256 : \"\");", "", [T_CORE]),
    ("consent_no_hash_shown", CORE + "UpdaterActivity.java", "body(getString(R.string.avail_sha256, p.sha256), Ui.DIM);",
     "", [T_CORE]),
    # the update modes (2026-12-16): Notify only by default, the row, the idle window, the hash
    ("auto_default_download", CORE + "AutoMode.java", "static final int DEFAULT = NOTIFY;", "static final int DEFAULT = DOWNLOAD;", [T_CORE]),
    ("auto_store_old_default", CORE + "Store.java", 'return p.getInt("auto", AutoMode.DEFAULT);',
     'return p.getInt("auto", AUTO_DOWNLOAD);', [T_CORE]),
    ("auto_cycle_offers_off", CORE + "AutoMode.java", "static final int[] CYCLE = {NOTIFY, DOWNLOAD, INSTALL};",
     "static final int[] CYCLE = {OFF, NOTIFY, DOWNLOAD, INSTALL};", [T_CORE]),
    ("auto_cycle_stuck", CORE + "AutoMode.java", "return CYCLE[(i + 1) % CYCLE.length];", "return CYCLE[i];", [T_CORE]),
    ("auto_shown_forgets_off", CORE + "AutoMode.java", "return mode >= OFF && mode <= INSTALL ? mode : DEFAULT;",
     "return mode > OFF && mode <= INSTALL ? mode : DEFAULT;", [T_CORE]),
    ("auto_notify_downloads", CORE + "AutoMode.java", "return mode == DOWNLOAD || mode == INSTALL;", "return mode != OFF;", [T_CORE]),
    ("auto_download_installs", CORE + "AutoMode.java", "return mode == INSTALL && !installsAfterRestart;",
     "return mode >= DOWNLOAD && !installsAfterRestart;", [T_CORE]),
    ("auto_recovery_installs", CORE + "AutoMode.java", "return mode == INSTALL && !installsAfterRestart;",
     "return mode == INSTALL;", [T_CORE]),
    ("auto_off_checks", CORE + "AutoMode.java", "return mode != OFF;", "return true;", [T_CORE]),
    ("auto_idle_while_playing", CORE + "AutoMode.java", "home.equals(front) && !playing;", "home.equals(front);", [T_CORE]),
    ("auto_idle_any_front", CORE + "AutoMode.java", "home.equals(front) && !playing;", "!playing;", [T_CORE]),
    ("auto_idle_no_home", CORE + "AutoMode.java", "return home != null && !home.isEmpty() && home.equals(front)",
     "return (home == null || home.equals(front))", [T_CORE]),
    ("auto_job_not_idle", CORE + "IdleInstall.java", "                .setRequiresDeviceIdle(true)\n", "", [T_CORE]),
    ("auto_job_any_state", CORE + "IdleInstall.java", "        if (s != UpdateState.DOWNLOADED) return true;\n", "", [T_CORE]),
    ("auto_job_no_gate", CORE + "IdleInstall.java", "        if (!free(c)) return false;\n", "", [T_CORE]),
    ("auto_job_any_mode", CORE + "IdleInstall.java",
     "        if (!AutoMode.installsAlone(st.autoMode(), Ota.T.install.installsAfterRestart)) return true;\n", "", [T_CORE]),
    ("auto_no_hash_logged", CORE + "IdleInstall.java", '" sha256 " + p.sha256);', '"");', [T_CORE]),
    ("auto_no_hash_notified", CORE + "IdleInstall.java", "c.getString(R.string.avail_sha256, p.sha256));", "\"\");", [T_CORE]),
    ("auto_ignores_music", CORE + "IdleInstall.java", "boolean playing = am != null && am.isMusicActive();",
     "boolean playing = false;", [T_CORE]),
    ("auto_screensaver_front", CORE + "IdleInstall.java", " && !DREAM.equals(i.topActivity.getClassName())) return i.topActivity;",
     ") return i.topActivity;", [T_CORE]),
    ("auto_check_never_schedules", CORE + "CheckJob.java",
     "        if (AutoMode.installsAlone(mode, Ota.T.install.installsAfterRestart)) IdleInstall.schedule(this);\n", "", [T_CORE]),
    ("auto_check_download_only", CORE + "CheckJob.java", "if (AutoMode.downloads(mode) && ", "if (mode == Store.AUTO_DOWNLOAD && ", [T_CORE]),
    ("auto_finish_ungated", CORE + "UpdateService.java",
     "        if (p != null && p.sha256.equalsIgnoreCase(st.autoSha()) && !IdleInstall.free(this)) return;\n", "", [T_CORE]),
    ("auto_row_old_cycle", CORE + "UpdaterActivity.java", "st.setAutoMode(AutoMode.next(st.autoMode()));",
     "st.setAutoMode((st.autoMode() + 1) % 3);", [T_CORE]),
    ("svc_dl_install_newest", CORE + "UpdateService.java", "if (download() && then) installNewest();",
     "if (download() && then) install();", [T_CORE]),
    ("svc_superseded", CORE + "UpdateService.java", "return jobs.stopRequested() || Newest.superseded(p.json, st); }",
     "return jobs.stopRequested(); }", [T_CORE]),
    ("svc_recheck", CORE + "UpdateService.java", "Checker.check(UpdateService.this);", ";", [T_CORE]),
    ("job_paused_first", CORE + "CheckJob.java", "        // the check first, also for a paused download: a newer build replaces it before anything is resumed\n        CheckResult r = Checker.check(this);",
     "        if (st.state() == UpdateState.PAUSED) UpdateService.start(this, UpdateService.ACTION_DOWNLOAD, false);\n        CheckResult r = Checker.check(this);", [T_CORE]),
    ("job_period", CORE + "CheckJob.java", ".setPeriodic(CHECK_EVERY_MS, CHECK_FLEX_MS)", ".setPeriodic(24 * 3600 * 1000L, 6 * 3600 * 1000L)",
     [T_CORE]),
    ("screen_every_open", CORE + "UpdaterActivity.java",
     "} else if (s != UpdateState.READY && s != UpdateState.CHECKING && !Shown.preparing(s, st.installQueued())",
     "} else if (s == UpdateState.IDLE", [T_CORE]),
    # deltas (DeltaRule, Newest.deltaFailed, the fall back on every failure path): DeltaTest and the wiring checks
    ("delta_usb", CORE + "DeltaRule.java", "if (!usb) {", "if (true) {", [T_CORE]),
    ("delta_refused", CORE + "DeltaRule.java", " && !refused.contains(d.sha256)) return d;", ") return d;", [T_CORE]),
    ("delta_build_id", CORE + "DeltaRule.java", "buildId.equals(d.fromBuildId)", "!d.fromBuildId.isEmpty()", [T_CORE]),
    ("delta_no_build_id", CORE + "DeltaRule.java", "!buildId.isEmpty() && ", "", [T_CORE]),
    ("delta_version_code", CORE + "DeltaRule.java", "|| d.fromVersionCode == versionCode)", "|| true)", [T_CORE]),
    ("delta_version_code_any", CORE + "DeltaRule.java", "(d.fromVersionCode == 0 || ", "(", [T_CORE]),
    ("delta_code_space", CORE + "DeltaRule.java", "&& code != Ota.ERR_NOT_ENOUGH_SPACE ", "", [T_CORE]),
    ("delta_code_downgrade", CORE + "DeltaRule.java", " && code != Ota.ERR_TIMESTAMP;", ";", [T_CORE]),
    ("delta_code_ours", CORE + "DeltaRule.java", "return code > 0 &&", "return code != 0 &&", [T_CORE]),
    ("delta_code_cancel", CORE + "DeltaRule.java", "&& code != Ota.ERR_USER_CANCELED", "", [T_CORE]),
    ("delta_accept_usb", CORE + "Newest.java", "running, usb, o.refusedDeltas());", "running, false, o.refusedDeltas());", [T_CORE]),
    ("delta_accept_refused", CORE + "Newest.java", "running, usb, o.refusedDeltas());", "running, usb, java.util.Collections.emptySet());", [T_CORE]),
    ("delta_fail_refuse", CORE + "Newest.java", "            o.refuseDelta(d.sha256);\n", "", [T_CORE]),
    ("delta_fail_full_only", CORE + "Newest.java", "if (d == null || !d.isDelta() || full == null) return false;",
     "if (d == null || full == null) return false;", [T_CORE]),
    ("delta_fail_files", CORE + "Newest.java", "            o.refuseDelta(d.sha256);\n            o.deleteFiles();\n",
     "            o.refuseDelta(d.sha256);\n", [T_CORE]),
    ("delta_fail_state", CORE + "Newest.java", "            o.setState(next);\n            return true;", "            return true;", [T_CORE]),
    ("delta_incremental_skip", CORE + "UpdateManifest.java", "if (d.isDelta() && !d.fromBuildId.isEmpty()) incremental.add(d);",
     "incremental.add(d);", [T_CORE]),
    ("delta_incremental_first", CORE + "UpdateManifest.java", "List<Pkg> d = new ArrayList<>(incremental);",
     "List<Pkg> d = new ArrayList<>();", [T_CORE]),
    ("delta_full_first", CORE + "UpdateManifest.java", "for (Pkg p : packages) if (!p.isDelta()) return p;",
     "for (Pkg p : packages) return p;", [T_CORE]),
    ("delta_svc_hash", CORE + "UpdateService.java", "            if (Newest.deltaFailed(st, \"sha256\", UpdateState.DOWNLOADING)) return false;\n", "", [T_CORE]),
    ("delta_svc_gone", CORE + "UpdateService.java", "((HttpError) e).code == 410);", "((HttpError) e).code == 0);", [T_CORE]),
    ("delta_svc_apply", CORE + "UpdateService.java",
     "                if (Newest.deltaFailed(st, \"update_engine code \" + code, UpdateState.AVAILABLE)) {",
     "                if (false) {", [T_CORE]),
    ("delta_way_meta", CORE + "ViaUpdateEngine.java",
     "            if (Newest.deltaFailed(st, \"metadata signature\", UpdateState.AVAILABLE)) return;\n", "", [T_CORE]),
    ("delta_store_build", CORE + "Store.java", "!v.substring(0, bar).equals(Ota.buildId())", "false", [T_CORE]),
    # update screens: one focus language (ButtonLook, UiLookTest), the screens' roles and first focus,
    # one body size, the notes list, the nudge to Lumen Home's update chip (the source checks of test/run.sh)
    ("look_primary_filled_at_rest", CORE + "ButtonLook.java", "return r == Role.PRIMARY ? FILL_NONE : FILL_PILL;",
     "return r == Role.PRIMARY ? FILL_FOCUS : FILL_PILL;", [T_CORE]),
    ("look_primary_pill_at_rest", CORE + "ButtonLook.java", "return r == Role.PRIMARY ? FILL_NONE : FILL_PILL;",
     "return FILL_PILL;", [T_CORE]),
    ("look_outline_when_focused", CORE + "ButtonLook.java", "return !focused && r == Role.PRIMARY;", "return r == Role.PRIMARY;",
     [T_CORE]),
    ("look_no_accent_text", CORE + "ButtonLook.java", "return r == Role.PRIMARY ? TEXT_ACCENT : TEXT_INK;", "return TEXT_INK;",
     [T_CORE]),
    ("look_focus_text_ink", CORE + "ButtonLook.java", "if (focused) return TEXT_ON_FOCUS;", "if (focused) return TEXT_INK;",
     [T_CORE]),
    ("look_focus_flat", CORE + "ButtonLook.java", "    static boolean lifted(boolean focused) {\n        return focused;",
     "    static boolean lifted(boolean focused) {\n        return false;", [T_CORE]),
    ("look_focus_first_button", CORE + "ButtonLook.java",
     "        for (int i = 0; i < roles.length; i++) if (roles[i] == Role.PRIMARY) return i;\n", "", [T_CORE]),
    ("look_focus_destructive", CORE + "ButtonLook.java", "if (roles[i] == Role.SECONDARY) return i;",
     "if (roles[i] != Role.PRIMARY) return i;", [T_CORE]),
    ("ui_rest_face_focused", CORE + "Ui.java", "sl.addState(REST, face(c, role, false, r));",
     "sl.addState(REST, face(c, role, true, r));", [T_CORE]),
    ("consent_opens_on_deny", CORE + "UpdaterActivity.java",
     "            screen = UpdaterScreen.MAIN;\n            refresh();\n        });\n        return firstFocus();",
     "            screen = UpdaterScreen.MAIN;\n            refresh();\n        });\n        return rowButtons.get(1);", [T_CORE]),
    ("cancel_update_not_destructive", CORE + "UpdaterActivity.java",
     "addButton(row, R.string.btn_cancel_update, ButtonLook.Role.DESTRUCTIVE,",
     "addButton(row, R.string.btn_cancel_update, ButtonLook.Role.SECONDARY,", [T_CORE]),
    ("installing_cancel_secondary", CORE + "UpdaterActivity.java",
     "        addButton(row, R.string.btn_close, ButtonLook.Role.SECONDARY, v -> finish());\n"
     "        addButton(row, R.string.btn_cancel, ButtonLook.Role.DESTRUCTIVE,",
     "        addButton(row, R.string.btn_close, ButtonLook.Role.SECONDARY, v -> finish());\n"
     "        addButton(row, R.string.btn_cancel, ButtonLook.Role.SECONDARY,", [T_CORE]),
    ("installing_offers_install", CORE + "UpdaterActivity.java",
     "        addButton(row, R.string.btn_close, ButtonLook.Role.SECONDARY, v -> finish());",
     "        addButton(row, R.string.btn_install, ButtonLook.Role.PRIMARY, v -> install());", [T_CORE]),
    ("notes_before_buttons", CORE + "UpdaterActivity.java",
     "                // the buttons before the notes: a long changelog never pushes them off the screen\n                row = buttons();",
     "                if (m != null) changelog(m);\n                row = buttons();", [T_CORE]),
    ("notes_second_body_size", CORE + "UpdaterActivity.java", "TextView t = Ui.text(this, sb, Ui.BODY, Ui.TEXT);",
     "TextView t = Ui.text(this, sb, Ui.HINT, Ui.TEXT);", [T_CORE]),
    ("notes_marks_kept", CORE + "Changelog.java", "t.charAt(0) == '-' || t.charAt(0) == '*' || ", "", [T_CORE]),
    ("notes_blank_kept", CORE + "Changelog.java", "if (!t.isEmpty()) out.add(t);", "out.add(t);", [T_CORE]),
    ("figure_rtl", CORE + "UpdaterActivity.java", "            figure.setTextDirection(View.TEXT_DIRECTION_LTR);", "", [T_CORE]),
    ("chip_no_state_nudge", CORE + "Store.java", "        if (moved) Ota.announce(app, s);", "", [T_CORE]),
    ("chip_no_offer_nudge", CORE + "Store.java", "        Ota.announce(app, state());", "", [T_CORE]),
    ("chip_nudge_open", CORE + "Ota.java", "FLAG_RECEIVER_INCLUDE_BACKGROUND);\n            c.sendBroadcast(i, PERM_STATE);",
     "FLAG_RECEIVER_INCLUDE_BACKGROUND);\n            c.sendBroadcast(i);", [T_CORE]),
    # an earlier change (a tester's X50, 2026-12-01): the end of an install (ApplyEnd: code 20 once = the same package
    # again), the install shown from its last check on (Shown, Store.installQueued), the reason of a full package
    ("applyend_no_retry", CORE + "ApplyEnd.java",
     "        if (code == CODE_SOURCE_CHANGED && failedBefore + 1 < TRIES) return Next.RETRY;\n", "", [T_CORE]),
    ("applyend_retry_forever", CORE + "ApplyEnd.java", "failedBefore + 1 < TRIES", "failedBefore < TRIES + 5", [T_CORE]),
    ("applyend_full_retries", CORE + "ApplyEnd.java", "if (delta && DeltaRule.applyFailed(code)) return Next.FULL;",
     "if (DeltaRule.applyFailed(code)) return Next.FULL;", [T_CORE]),
    ("applyend_any_build", CORE + "ApplyEnd.java", " || !f[0].equals(build)", "", [T_CORE]),
    ("applyend_any_package", CORE + "ApplyEnd.java", " || !f[1].equals(sha)", "", [T_CORE]),
    ("applyend_no_build_id", CORE + "ApplyEnd.java", "build.isEmpty() || ", "", [T_CORE]),
    ("applyend_count_reset", CORE + "ApplyEnd.java", "(failures(stored, build, sha) + 1)", "1", [T_CORE]),
    ("shown_no_checking", CORE + "Shown.java", " || s == UpdateState.CHECKING", "", [T_CORE]),
    ("shown_no_downloaded", CORE + "Shown.java", "(s == UpdateState.DOWNLOADED || ", "(", [T_CORE]),
    ("shown_ignores_job", CORE + "Shown.java", "return installQueued && (", "return (", [T_CORE]),
    ("shown_installing", CORE + "Shown.java", "? UpdateState.INSTALLING : s", "? UpdateState.DOWNLOADED : s", [T_CORE]),
    ("svc_retry_after_state", CORE + "UpdateService.java",
     "                st.requestRetry();                    // first: the waiting worker reads it once the state moves\n"
     "                st.setState(UpdateState.DOWNLOADED);",
     "                st.setState(UpdateState.DOWNLOADED);\n                st.requestRetry();", [T_CORE]),
    ("svc_retry_drops_files", CORE + "UpdateService.java",
     "                st.requestRetry();                    // first: the waiting worker reads it once the state moves\n",
     "                st.requestRetry();\n                st.deleteFiles();\n", [T_CORE]),
    ("svc_retry_loop", CORE + "UpdateService.java", "} while (st.takeRetry() && !jobs.stopRequested());",
     "} while (false);", [T_CORE]),
    ("svc_watch_retry", CORE + "UpdateService.java",
     "        if (st.takeRetry() && !jobs.stopRequested()) installNewest();\n", "", [T_CORE]),
    ("svc_queued_off", CORE + "UpdateService.java", "        st.setInstallQueued(true);\n", "", [T_CORE]),
    ("svc_queued_after_check", CORE + "UpdateService.java",
     "        st.setInstallQueued(true);\n        try {\n            do {\n                if (!newest()) return;\n",
     "        try {\n            do {\n                if (!newest()) return;\n        st.setInstallQueued(true);\n", [T_CORE]),
    ("svc_count_off", CORE + "UpdateService.java",
     "        if (code == ApplyEnd.CODE_SOURCE_CHANGED) st.addApplyFailure(sha);\n", "", [T_CORE]),
    ("svc_changed_generic", CORE + "UpdateService.java", "            case CHANGED: st.setError(\"err_install_changed\", \"\"); break;\n",
     "", [T_CORE]),
    ("provider_raw_state", CORE + "StateProvider.java", "UpdateState s = Shown.of(st.state(), st.installQueued());",
     "UpdateState s = st.state();", [T_CORE]),
    ("store_queued_silent", CORE + "Store.java", "        Ota.announce(app, Shown.of(state(), on));", "", [T_CORE]),
    ("screen_prep_as_offer", CORE + "UpdaterActivity.java",
     "        if (Shown.preparing(s, st.installQueued())) return renderInstalling(st, ver);\n", "", [T_CORE]),
    ("screen_prep_key", CORE + "UpdaterActivity.java", "+ \"|\" + Shown.preparing(s, st.installQueued()) + \"|\" + st.errorRes()",
     "+ \"|\" + st.errorRes()", [T_CORE]),
    ("screen_prep_stale_percent", CORE + "UpdaterActivity.java", "progress.set(preparing ? -1f : f);", "progress.set(f);",
     [T_CORE]),
    ("screen_no_retry_note", CORE + "UpdaterActivity.java",
     "        if (p != null && st.applyFailures(p.sha256) > 0) body(getString(R.string.inst_retry), Ui.TEXT);\n", "",
     [T_CORE]),
    ("screen_no_full_reason", CORE + "UpdaterActivity.java", "                        body(getString(R.string.avail_full_after_delta), Ui.DIM);\n",
     "", [T_CORE]),
    ("delta_refused_any_build", CORE + "DeltaRule.java",
     "if (fits(d, buildId, versionCode) && refused.contains(d.sha256)) return true;",
     "if (refused.contains(d.sha256)) return true;", [T_CORE]),
    ("outcome_changed_generic", CORE + "Outcome.java", "        if (code == 20) return InstallError.CHANGED;", "", [T_CORE]),
]


def run(cmd):
    r = subprocess.run(cmd, shell=True, cwd=ROOT, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return r.returncode


def main(names):
    alive, broken, killed = [], [], 0
    for name, path, old, new, tests in MUTANTS:
        if names and name not in names:
            continue
        p = os.path.join(ROOT, path)
        src = open(p, encoding="utf-8").read()
        if src.count(old) != 1:
            print("BROKEN %s: %s does not hold the line once" % (name, path))
            broken.append(name)
            continue
        try:
            open(p, "w", encoding="utf-8").write(src.replace(old, new))
            by = next((t for t in tests if run(t) != 0), None)
        finally:
            open(p, "w", encoding="utf-8").write(src)
        if by:
            killed += 1
            print("KILLED %s by %s" % (name, by.split()[1]))
        else:
            alive.append(name)
            print("ALIVE  %s" % name)
        sys.stdout.flush()
    print("updater mutants killed=%d alive=%d broken=%d" % (killed, len(alive), len(broken)))
    return 1 if alive or broken else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
