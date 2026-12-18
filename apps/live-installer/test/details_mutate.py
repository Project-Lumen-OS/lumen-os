#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""details_mutate.py: each mutant (one edit in a scratch copy of the installer apps) must make details_tests.sh fail;
the unmutated copy must pass. Covers CheckText, the details on screen in InstallActivity, the strings, the checks
strings_check.py makes on them and its one-language rule (a language folder of an app, with the texts its app.layers
takes from shared modules, is complete or absent), and the Google services add-on image of Erofs.java as the stock
kernels read its superblock (AddonImageTest). A mutant with old None deletes the file, or writes new into it (new
starting with '@' copies that file of the tree).

    python3 apps/live-installer/test/details_mutate.py [GSI_DIR]
"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
GSI = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "..", "..", ".."))
S = "apps/live-installer/src/org/lumen/dsuinstall/"
CT, IA, ER = S + "CheckText.java", S + "InstallActivity.java", S + "Erofs.java"
R = "apps/live-installer/res/"
LI = "apps/installer/"

MUTANTS = [
    # CheckText.screen: one line per text (X50 live audit 2026-11-24: the firmware line twice)
    ("the same text twice on screen", CT, "            if (i == null) {", "            if (true) {"),
    ("an OK line hides the unusual one", CT, '            } else if ("1".equals(f[0]) && !"1".equals(out.get(i)[0])) {', "            } else if (false) {"),
    ("the screen lists the report again", IA, "        for (String[] f : CheckText.screen(rep)) {", "        for (String[] f : CheckText.screen(new String[0])) {"),
    # CheckText: the engine text or a wrong line on screen
    ("the engine text on screen", CT, '        String k = KEYS.get(level + ":" + id);\n        if (k != null) return k;',
     '        String k = KEYS.get(level + ":" + id);\n        if (k != null) return text;'),
    ("a failed check shown as done", CT, '        if ("2".equals(level)) return failKey(id, text);', ''),
    ("no Google variants", CT, '        if ("google".equals(id)) return googleKey(text);', ''),
    ("Google inside reads no", CT, '        if (text.contains("inside this image")) return "det_google_inside";', ''),
    ("trial only reads update first", CT, 'return liveVersions.isEmpty() ? "gate_trial" : "gate_dry";', 'return "gate_dry";'),
    ("update first reads trial only", CT, 'return liveVersions.isEmpty() ? "gate_trial" : "gate_dry";', 'return "gate_trial";'),
    ("a refusal reads check only", CT, '        if ("refuse".equals(gate)) return "gate_refuse";\n', ''),
    ("a live gate reads dry", CT, '        if (!"dry".equals(gate)) return "plan_only";\n', ''),
    ("help code without the rule", CT, 'steps.indexOf(step) + 1, FAILS.indexOf(fail) + 1', 'steps.indexOf(step) + 1, 0'),
    ("help code without the step", CT, 'steps.indexOf(step) + 1, FAILS.indexOf(fail) + 1', '0, FAILS.indexOf(fail) + 1'),
    ("a failure without a help number", CT, '"google", "io", "stale"', '"google", "stale"'),
    ("help numbers shifted", CT, 'List<String> FAILS = Arrays.asList("check", ', 'List<String> FAILS = Arrays.asList("none", "check", '),
    ("engine message as the help line", IA, 'body(getString(R.string.det_help_code, CheckText.helpCode(Arrays.asList(Engine.STEPS), stepId, fail)));',
     'body(SystemProperties.get(P + "msg", ""));'),
    ("a gate string lost", R + "values/strings.xml", '<string name="gate_trial">', '<string name="gate_trial_x">'),
    ("help line lost in Russian", R + "values-ru/strings_details.xml", '<string name="det_help_code">', '<string name="det_help_x">'),
    ("partition in Spanish", R + "values-ru/strings_details.xml", "Места на проекторе: хватает.", "Espacio en la partición: suficiente."),
    ("slot in Chinese", R + "values-ru/strings_details.xml", "Места на проекторе: хватает.", "投影仪插槽：足够。"),
    ("unfinished update reads unknown", CT, '"1".equals(level) && text.contains("was being prepared")', 'false'),
    ("a warning reads done", CT, '        return "1".equals(level) ? OTHER_WARN : OTHER;', '        return OTHER;'),
    ("trial line dropped from the table", CT, '            {"0", "dsu", "det_dsu"},\n', ''),
    ("room line to the catch-all", CT, '{"0", "super", "det_super"}', '{"0", "super", "det_other"}'),
    ("check-only version reads cleared", CT, '{"3", "revision", "det_revision_info"}', '{"3", "revision", "det_revision"}'),
    ("config warning reads done", CT, '{"1", "config", "det_firmware_warn"}', '{"1", "config", "det_firmware"}'),
    ("Google missing reads generic", CT, '            if (text.contains("not downloaded")) return "chk_google_missing";\n', ''),
    ("unreadable report has no reason", CT, '        if ("report".equals(id)) return "chk_internal";\n', ''),
    ("a table key that is no string", CT, '{"0", "hal", "det_hal"}', '{"0", "hal", "det_hal_ok"}'),
    ("wrong mark for a failure", CT, '            case "2": return IconStatus.FAILED;', '            case "2": return IconStatus.DONE;'),
    ("bad lines parsed", CT, 'f.length == 3 && f[0].matches("[0-3]")', 'f.length == 3'),
    # InstallActivity: engine text back on screen
    ("raw report in details", IA, '        details(plainDetails(rep));', '        details(String.join("\\n", rep));'),
    ("engine message in details", IA, '        details((step.isEmpty() ? "" : getString(R.string.det_stopped_at, step) + "\\n") + getString(R.string.det_saved));',
     '        details(SystemProperties.get(P + "msg", ""));'),
    ("download error in details", IA, '        saveForHelp("download", why);', '        details(why);'),
    ("details from the engine text", IA, 'markColor(m), text(f[1], other))', 'markColor(m), f[1])'),
    ("refusal shows the engine text", IA, '                if (f != null && "2".equals(f[0])) body(reason(f[1], f[2]));',
     '                if (f != null && "2".equals(f[0])) body(f[2]);'),
    # strings: a missing language, a technical word, a dash, a semicolon, a lost key
    ("Russian details missing", R + "values-ru/strings_details.xml", None, None),
    ("jargon in Russian", R + "values-ru/strings_details.xml", '<string name="det_dsu">', '<string name="det_dsu">DSU '),
    ("slot in Russian", R + "values-ru/strings_details.xml", 'Lumen OS работает как Lumen OS Live', 'Lumen OS работает в слоте b'),
    ("vbmeta in English", R + "values/strings_details.xml", 'Start settings for Lumen OS: ready', 'vbmeta for Lumen OS: ready'),
    ("long dash in Russian", R + "values-ru/strings_details.xml", "Lumen OS работает как Lumen OS Live", "Lumen OS \u2014 пробный запуск"),
    ("semicolon in Russian", R + "values-ru/strings_details.xml", "Lumen OS Live отвечает", "Lumen OS Live; отвечает"),
    ("a key lost in Russian", R + "values-ru/strings_details.xml", '    <string name="det_gsi">', '    <string name="det_gsi_x">'),
    ("placeholder lost in Russian", R + "values-ru/strings_details.xml", "Остановилось на шаге: %1$s", "Остановилось на шаге"),
    ("saved line gone", R + "values/strings_details.xml", '    <string name="det_saved">', '    <string name="det_saved_x">'),
    # one language per screen: a partial language folder, the shared row texts in a language the app lacks or missing
    # in one it has, an incomplete LumenDump language, the Installer's catalog notes in another language
    ("a partial Chinese Installer comes back", LI + "res/values-zh-rCN/strings.xml", None,
     '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <string name="ui_lang">zh-rCN</string>\n'
     '    <string name="versions_title">固件版本</string>\n</resources>\n'),
    ("partial German check details come back", R + "values-de/strings_details.xml", None, "@" + R + "values/strings_details.xml"),
    ("the row texts in Chinese only", LI + "lumen-about.files", "res/values/lumen_strings_about.xml",
     "res/values/lumen_strings_about.xml\nres/values-zh-rCN/lumen_strings_about.xml"),
    ("the row texts lose Russian", LI + "lumen-about.files", "res/values-ru/lumen_strings_about.xml\n", ""),
    ("LumenDump Russian incomplete", "support/apps/LumenDump/res/values-ru/strings.xml", '<string name="running">', '<string name="running_x">'),
    ("catalog notes in English on a Russian screen", LI + "res/values-ru/strings.xml", '<string name="ui_lang">ru</string>',
     '<string name="ui_lang">en</string>'),
    # the Google services add-on image (AddonImageTest): the volume name over feature_incompat (the bug of the rename),
    # a feature flag, the length guard, and the boot reader's repair marks out of step with the writer
    ("the 17-byte volume name over feature_incompat", ER, "System.arraycopy(vol, 0, b, s + VOLUME_AT, vol.length);",
     'System.arraycopy("lumen_gapps_addon".getBytes(StandardCharsets.US_ASCII), 0, b, s + VOLUME_AT, 17);'),
    ("the 17-byte volume name back", ER, 'static final String VOLUME = "lumen_gapps";', 'static final String VOLUME = "lumen_gapps_addon";'),
    ("an incompat feature set", ER, "Bin.put32le(b, s + 36, L.blocks);", "Bin.put32le(b, s + 36, L.blocks); Bin.put32le(b, s + 80, 0x40);"),
    ("a compat feature set", ER, "Bin.put32le(b, s + 36, L.blocks);", "Bin.put32le(b, s + 36, L.blocks); Bin.put32le(b, s + 8, 1);"),
    ("no length guard", ER, "        if (v.length > VOLUME_MAX) throw", "        if (false) throw"),
    ("a 16-byte name allowed", ER, "VOLUME_MAX = 15", "VOLUME_MAX = 16"),
    # the heads of release/ota/test/gapps_heads the boot reader's repair goes by (its fixed fields): the writer must
    # still build fixed.hex, broken.hex must stay the head of the rename's writer
    ("the writer's build time moved", ER, "static final long BUILD_TIME = 1230768000L;", "static final long BUILD_TIME = 1230768001L;"),
    ("another label on every inode", ER, 'static final String LABEL = "u:object_r:system_file:s0";',
     'static final String LABEL = "u:object_r:vendor_file:s0";'),
    ("broken.hex without the overflow", "release/ota/test/gapps_heads/broken.hex",
     "6c756d656e5f67617070735f6164646f6e000000", "6c756d656e5f67617070735f6164646f00000000"),
    ("fixed.hex with a feature", "release/ota/test/gapps_heads/fixed.hex",
     "6c756d656e5f6761707073000000000000000000", "6c756d656e5f6761707073000000000040000000"),
]


def copy(dst):
    for d in ("apps/live-installer/src", "apps/live-installer/res", "apps/live-installer/test",
              "apps/installer/src", "apps/installer/res", "apps/installer/contrib", "apps/core/lumen-common-strings/res",
              "apps/core/lumen-icons/src", "apps/core/lumen-about/res", "support/apps/LumenDump/res",
              "release/ota/test/gapps_heads"):
        shutil.copytree(os.path.join(GSI, d), os.path.join(dst, d))
    for f in ("apps/installer/app.layers", "apps/installer/lumen-about.files", "apps/installer/AndroidManifest.xml",
              "apps/live-installer/app.layers", "support/apps/LumenDump/app.layers"):
        shutil.copy(os.path.join(GSI, f), os.path.join(dst, f))


def run(dst):
    return subprocess.run(["sh", os.path.join(dst, "apps/live-installer/test/details_tests.sh"), dst],
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode


def main():
    base = tempfile.mkdtemp(prefix="dsu_details_mut.")
    try:
        ref = os.path.join(base, "ref")
        copy(ref)
        if run(ref) != 0:
            print("FAIL unmutated")
            return 1
        print("ok       unmutated")
        killed = survived = 0
        for name, path, old, new in MUTANTS:
            w = os.path.join(base, "m")
            shutil.rmtree(w, ignore_errors=True)
            shutil.copytree(ref, w)
            p = os.path.join(w, path)
            if old is None and new is None:
                os.remove(p)
            elif old is None:
                os.makedirs(os.path.dirname(p), exist_ok=True)
                if new.startswith("@"):
                    shutil.copy(os.path.join(w, new[1:]), p)
                else:
                    open(p, "w", encoding="utf-8").write(new)
            else:
                s = open(p, encoding="utf-8").read()
                if old not in s:
                    print("BROKEN   %s (text not found)" % name)
                    survived += 1
                    continue
                open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
            if run(w) != 0:
                print("killed   %s" % name)
                killed += 1
            else:
                print("SURVIVED %s" % name)
                survived += 1
        print("details_mutate: %d killed, %d survived" % (killed, survived))
        return 0 if survived == 0 else 1
    finally:
        shutil.rmtree(base, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
