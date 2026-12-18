#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Targeted mutants of "Remote buttons" (apps/core/lumen-remote keys): every one must turn test/keys/run.sh red.

  python3 apps/core/lumen-remote/test/keys/mutate.py [NAME ...]      (builder-llm; about 5 minutes)

Each mutant runs on its own copy of the paths run.sh reads (never the live tree). A table mutant is regenerated
(gen_catalog) before the run, so it is caught by the checks, not by the stale-file check. Only meaningful when
run.sh is green first (the unmutated copy is run first and must pass).
"""
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", "..", ".."))
K = "apps/core/lumen-remote/src/org/lumen/remote/keys/"
# name, file, old text, new text (old must occur exactly once)
MUTANTS = [
    ("table_mic_not_fixed", "vendors/xgimi/remotes/fixed_keys.tsv", "SEARCH\tmic\tthe microphone key and the AI key\n", ""),
    ("table_3840_app4_off", "vendors/xgimi/remotes/keys.tsv", "xgimi_rc_3840\t144\tVIDEO3\tapp key 2121: mangotv (Mango TV)\tTV_SATELLITE_BS\tapp\thost\tmango",
     "xgimi_rc_3840\t144\tVIDEO3\tapp key 2121: mangotv (Mango TV)\tTV_SATELLITE_BS\tno\t-\t-"),
    ("table_custom4_off", "vendors/xgimi/remotes/keys.tsv", "bluetooth_rc_custom_key4_text)\tMACRO_4\tapp\tpick\tcustom_4",
     "bluetooth_rc_custom_key4_text)\tMACRO_4\tno\t-\t-"),
    ("table_shortcut_unbound_host", "vendors/xgimi/remotes/keys.tsv", "xgimi_rc_3842\t184\tSHORTCUT\tShortcut Key 2117 (stock remote_diy_button): the user picks a stock function\tTV_RADIO_SERVICE\tapp\tall_apps",
     "xgimi_rc_3842\t184\tSHORTCUT\tShortcut Key 2117 (stock remote_diy_button): the user picks a stock function\tTV_RADIO_SERVICE\tapp\thost"),
    ("layout_custom3_gone", "vendors/xgimi/image/keylayout/Vendor_000d_Product_3843.kl", "key 217        MACRO_3", "# key 217        MACRO_3"),
    ("global_hb_macro2_gone", "apps/overlays/framework/res/xml/global_keys.xml", '    <key keyCode="KEYCODE_MACRO_2" component="org.lumen.projector/.KeyReceiver" />\n', ""),
    ("global_hb_policy_eaten_key", "apps/overlays/framework/res/xml/global_keys.xml",
     '    <key keyCode="KEYCODE_MACRO_2" component="org.lumen.projector/.KeyReceiver" />\n',
     '    <key keyCode="KEYCODE_MACRO_2" component="org.lumen.projector/.KeyReceiver" />\n'
     '    <key keyCode="KEYCODE_FEATURED_APP_2" component="org.lumen.projector/.KeyReceiver" />\n'),
    ("global_x50_wrong_receiver", "vendors/xgimi/platforms/mt9681/overlays/framework/res/xml/global_keys.xml",
     '<key keyCode="KEYCODE_TV_RADIO_SERVICE" component="org.lumen.x50.projector/.KeyReceiver" />',
     '<key keyCode="KEYCODE_TV_RADIO_SERVICE" component="org.lumen.projector/.KeyReceiver" />'),
    ("rules_fixed_none", K + "KeyRules.java", "for (int c : KeyTable.FIXED) if (c == code) return true;", "for (int c : KeyTable.FIXED) if (c == code) return false;"),
    ("rules_all_remote", K + "KeyRules.java", "return i >= 0 && KeyTable.REMOTE[i];", "return i >= 0;"),
    # the update's finishing window (UpdateHold, 2026-12-02): every global key held, power excepted, never stale
    ("hold_ignored", K + "KeyBind.java", "if (UpdateHold.active() && code != KeyEvent.KEYCODE_STB_POWER && code != KeyEvent.KEYCODE_POWER) {",
     "if (false) {"),
    ("hold_eats_power", K + "KeyBind.java", "if (UpdateHold.active() && code != KeyEvent.KEYCODE_STB_POWER && code != KeyEvent.KEYCODE_POWER) {",
     "if (UpdateHold.active()) {"),
    ("hold_passes_key", K + "KeyBind.java", "            if (firstDown(e)) Log.i(KeyBinds.TAG, \"update finishing: key \" + code + \" held\");\n            return true;",
     "            if (firstDown(e)) Log.i(KeyBinds.TAG, \"update finishing: key \" + code + \" held\");\n            return false;"),
    ("hold_no_cap", K + "UpdateHold.java", "return until > now && until - now <= MAX_MS;", "return until > now;"),
    ("hold_past_end", K + "UpdateHold.java", "return until > now && until - now <= MAX_MS;", "return until >= now - 1 && until - now <= MAX_MS;"),
    ("hold_cap_long", K + "UpdateHold.java", "MAX_MS = 120_000L;", "MAX_MS = 1_200_000L;"),
    ("hold_prop", K + "UpdateHold.java", 'PROP = "sys.lumen.ota.hold";', 'PROP = "sys.lumen.ota.hold";'),
    ("hold_no_trim", K + "UpdateHold.java", 'until = Long.parseLong(value == null ? "" : value.trim());',
     'until = Long.parseLong(value == null ? "" : value);'),
    ("bind_capture_eats_power", K + "KeyBind.java", "if (code == KeyEvent.KEYCODE_STB_POWER || code == KeyEvent.KEYCODE_POWER) return false;", ""),
    ("bind_screen_open_passes", K + "KeyBind.java", "if (screenOpen) return true;", "if (screenOpen) return false;"),
    ("bind_no_launch", K + "KeyBind.java", "if (KeyTargets.open(c, p.app)) return true;", "if (p.app != null) return true;"),
    ("bind_hold_at_second_repeat", K + "KeyBind.java", "e.getRepeatCount() == 1 && ready", "e.getRepeatCount() == 2 && ready"),
    ("bind_held_up_launches", K + "KeyBind.java", "        if (p.held) return true;\n", ""),
    ("bind_gone_app_kept", K + "KeyBind.java", "if (app == null || KeyTargets.usable(c, app)) return app;", "if (app != null) return app;"),
    ("targets_action_gone", K + "KeyTargets.java", "KeyActions.known(value) : KeyApps.installed", "true : KeyApps.installed"),
    ("targets_failed_action_dropped", K + "KeyTargets.java", "        KeyActions.run(c, value);\n        return true;", "        return KeyActions.run(c, value);"),
    ("actions_no_up", K + "KeyActions.java", "&& im.injectInputEvent(event(now, KeyEvent.ACTION_UP, code)", "|| im.injectInputEvent(event(now, KeyEvent.ACTION_UP, code)"),
    ("actions_hdmi_always", K + "KeyActions.java", "if (KeyTable.ACTION_HDMI[i] > hdmi) continue;", ""),
    ("actions_children_counted", K + "KeyActions.java", " && info.getParentId() == null", ""),
    ("actions_not_system", K + "KeyActions.java", "KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD", "0, InputDevice.SOURCE_KEYBOARD"),
    ("screen_no_actions", K + "KeyScreen.java", "for (KeyApp a : env.actions()) {", "for (KeyApp a : new ArrayList<KeyApp>()) {"),
    ("table_action_loops", "vendors/xgimi/remotes/key_actions.tsv", "focus\tFOCUS\t-\t-\tfocus", "focus\tTV_SATELLITE\t-\t-\tfocus"),
    ("table_action_hdmi3", "vendors/xgimi/remotes/key_actions.tsv", "hdmi_2\tTV_INPUT_HDMI_2\t-\t-\thdmi_2\t2", "hdmi_2\tTV_INPUT_HDMI_3\t-\t-\thdmi_2\t2"),
    ("table_3d_everywhere", "vendors/xgimi/remotes/key_actions.tsv", "QUICK_3D\tpicture.3d\t3d", "QUICK_3D\t-\t3d"),
    ("table_iris_everywhere", "vendors/xgimi/remotes/key_actions.tsv", "action.IRIS\tpicture.iris\tiris", "action.IRIS\t-\tiris"),
    ("table_iris_icon_as_brightness", "vendors/xgimi/remotes/key_actions.tsv", "\tiris\t0\tcontrast\t", "\tiris\t0\tbrightness\t"),
    ("names_iris_without_text", "apps/core/lumen-remote/src/org/lumen/remote/keys/KeyNames.java",
     '            case "iris": return R.string.lumen_remote_keys_do_iris;\n', ""),
    ("table_icon_keystone_as_focus", "vendors/xgimi/remotes/key_actions.tsv", "\tkeystone\t0\tkeystone\t", "\tkeystone\t0\tfocus\t"),
    ("actions_feature_ignored", K + "KeyActions.java", "            if (KeyTable.ACTION_FEATURE[i] != null && !features.contains(KeyTable.ACTION_FEATURE[i])) continue;\n", ""),
    ("actions_3d_no_package", K + "KeyActions.java", "new Intent(action).setPackage(c.getPackageName())", "new Intent(action)"),
    ("actions_3d_activity_only", K + "KeyActions.java", "                c.sendBroadcast(i);\n", "                c.startActivity(i);\n"),
    ("features_any_key", K + "KeyFeatures.java", "if (objectAt >= 0 && depth == objectAt + 1 && last != null)", "if (last != null)"),
    ("icons_one_for_all", K + "KeyIcons.java", "if (i >= 0) return id(KeyTable.ACTION_ICON[i]);", "if (i >= 0) return id(\"settings\");"),
    ("view_no_radio", K + "KeyBindView.java", "            vector(c, radio, right - END_MARK, mid - END_MARK / 2, END_MARK, tint);\n", ""),
    ("view_radio_always_on", K + "KeyBindView.java", "int radio = r.checked ? KeyIcons.RADIO_ON : KeyIcons.RADIO_OFF;", "int radio = KeyIcons.RADIO_ON;"),
    ("view_tile_no_icon", K + "KeyBindView.java", "        vector(c, icon, x + (size - in) / 2, y + (size - in) / 2, in, focused ? ON_FOCUS : TITLE);\n", ""),
    ("view_no_chevron", K + "KeyBindView.java", "            vector(c, KeyIcons.CHEVRON, right - MARK, mid - MARK / 2, MARK, focused ? ON_FOCUS : MUTED);\n", ""),
    ("view_no_fade", K + "KeyBindView.java", "        if (first + VISIBLE < rows.size()) fade(c, rowTop(VISIBLE));\n", ""),
    ("view_list_marks_gone", K + "KeyBindView.java", "            case BINDING: mark(c, KeyRules.remote(r.code) ? KeyIcons.REMOTE : KeyIcons.KEYBOARD, mid, ink); break;\n", ""),
    ("text_ru_bilibili_generic", "apps/core/lumen-remote/res/values-ru/lumen_strings_keys.xml", ">Кнопка bilibili<", ">Кнопка приложения 5<"),
    ("icon_header_wrong_pin", "apps/core/lumen-icons/res/drawable/lumen_ic_keystone.xml", "10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7", "0000000000000000000000000000000000000000"),
    ("wiring_z9x_no_inject", "apps/LumenProjector/core/AndroidManifest.xml", '<uses-permission android:name="android.permission.INJECT_EVENTS" />', ""),
    ("text_uk_no_focus", "apps/core/lumen-common-strings/res/values-uk/lumen_strings.xml", '    <string name="lumen_focus">Фокус</string>\n', ""),
    ("bind_gone_not_cleared", K + "KeyBind.java", "        binds.set(code, null);\n        KeyFilter.sync(c);\n", "        KeyFilter.sync(c);\n"),
    ("bind_bound_down_passes", K + "KeyBind.java", "return app != null || own;", "return own;"),
    # run-time actions of the projector app (lumen-menu ProKeys: one per professional settings row)
    ("more_not_listed", K + "KeyActions.java",
     "                for (KeyApp a : m.list(c)) if (seen.add(a.pkg)) out.add(a);   // one row offered once (its first place)\n", ""),
    ("more_not_run", K + "KeyActions.java", "                m.run(c, value);\n", ""),
    ("more_not_kept", K + "KeyActions.java", "return index(value) >= 0 || moreOf(value) != null;", "return index(value) >= 0;"),
    ("more_any_prefix", K + "KeyActions.java", "value.startsWith(PREFIX + m.prefix())", "value.startsWith(PREFIX)"),
    ("more_no_icon", K + "KeyIcons.java", "return more == null ? 0 : id(more);", "return 0;"),
    ("bind_filter_screen_open", K + "KeyBind.java", "if (!keyboardKey || screenOpen) return false;", "if (!keyboardKey) return false;"),
    ("bind_no_setup_gate", K + "KeyBind.java", "String app = ready ? appOf(c, code) : null;", "String app = appOf(c, code);"),
    ("binds_no_follow_key", K + "KeyBinds.java", "{{3, 237, 236}, {4, 238, 239}}", "{{3, 237}, {4, 238, 239}}"),
    ("binds_fixed_accepted", K + "KeyBinds.java", "if (pkg != null && !KeyRules.bindable(code)) {", "if (pkg == null && !KeyRules.bindable(code)) {"),
    ("binds_clear_all_noop", K + "KeyBinds.java", "for (int code : bound()) e.remove(key(code));", ""),
    ("binds_migrate_keeps_old", K + "KeyBinds.java", '        old.edit().remove("slot3").remove("slot4").apply();\n', ""),
    ("filter_twice", K + "KeyFilter.java", "if (!s.isEmpty() && !s.equals(me)) out.add(s);", "if (!s.isEmpty()) out.add(s);"),
    ("filter_sync_off", K + "KeyFilter.java", "set(c, KeyBinds.of(c).anyKeyboard());", "set(c, false);"),
    ("apps_own_listed", K + "KeyApps.java", "if (p.equals(c.getPackageName()) || byPkg.containsKey(p)) continue;", "if (byPkg.containsKey(p)) continue;"),
    ("apps_phone_first", K + "KeyApps.java", "Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);\n            return i != null ? i : pm.getLaunchIntentForPackage(pkg);",
     "Intent i = pm.getLaunchIntentForPackage(pkg);\n            return i != null ? i : pm.getLeanbackLaunchIntentForPackage(pkg);"),
    ("apps_unsorted", K + "KeyApps.java", "out.sort((a, b) -> by.compare(a.label, b.label));", ""),
    ("screen_fixed_silent", K + "KeyScreen.java", "            note = KeyNote.FIXED;\n", ""),
    ("screen_fixed_accepted", K + "KeyScreen.java", "} else if (KeyRules.bindable(code)) {", "} else if (code > 0) {"),
    ("screen_as_before_keeps", K + "KeyScreen.java", "                env.bind(target, r.pkg);\n", "                if (r.pkg != null) env.bind(target, r.pkg);\n"),
    ("screen_from_key_stays", K + "KeyScreen.java", "if (fromKey) env.close(); else showList(target);", "showList(target);"),
    # the Lumen Store's "To a remote key" (KeyScreen assign): waits at once, binds the captured key once, only an
    # action this model offers
    ("screen_assign_ignored", K + "KeyScreen.java", "            preset = assign;\n", ""),
    # run-time sources (lumen-menu ProKeys and AddOnRows, 2026-12-15): none drops another, ranked, one value once
    ("more_add_drops_others", K + "KeyActions.java", "        for (More x : MORE) if (x.prefix().equals(m.prefix())) MORE.remove(x);\n        MORE.add(m);",
     "        MORE.clear();\n        MORE.add(m);"),
    ("more_same_prefix_doubled", K + "KeyActions.java", "        for (More x : MORE) if (x.prefix().equals(m.prefix())) MORE.remove(x);\n        MORE.add(m);",
     "        MORE.add(m);"),
    ("more_rank_ignored", K + "KeyActions.java", "        out.sort(java.util.Comparator.comparingInt(More::rank));\n", ""),
    ("more_offered_twice", K + "KeyActions.java", "if (seen.add(a.pkg)) out.add(a);", "out.add(a);"),
    ("screen_assign_unchecked", K + "KeyScreen.java", "            if (!offered.pkg.equals(assign)) continue;\n", ""),
    ("screen_assign_kept", K + "KeyScreen.java", "            preset = null;\n            note = KeyNote.SAVED;", "            note = KeyNote.SAVED;"),
    ("screen_assign_back_kept", K + "KeyScreen.java", "            preset = null;\n            showList(0);", "            showList(0);"),
    ("screen_assign_not_bound", K + "KeyScreen.java", "            env.bind(code, preset);\n", ""),
    ("screen_no_reset_all", K + "KeyScreen.java", "if (bound.length > 0) out.add(", "if (bound.length > 99) out.add("),
    ("view_focus_grey", K + "KeyBindView.java", "fill.setColor(focused ? FOCUS : ROW);", "fill.setColor(ROW);"),
    ("view_fixed_note_hidden", K + "KeyBindView.java", "if (screen.note() == KeyNote.FIXED) {", "if (screen.note() == KeyNote.SAVED) {"),
    ("view_rtl_not_mirrored", K + "KeyBindView.java", "        if (rtl) c.scale(-1f, 1f, getWidth() / 2f, 0f);", ""),
    # Android's View.draw(Canvas) is public: a private draw(Canvas) of the view breaks the app build (the stub has it)
    ("view_private_draw_clash", K + "KeyBindView.java", "        drawPage(c);\n        c.restoreToCount(save);\n    }\n\n    private void drawPage(Canvas c) {",
     "        draw(c);\n        c.restoreToCount(save);\n    }\n\n    private void draw(Canvas c) {"),
    ("view_rtl_by_view_direction", K + "KeyBindView.java",
     "rtl = getContext().getResources().getConfiguration().getLayoutDirection() == LAYOUT_DIRECTION_RTL;", "rtl = false;"),
    ("view_rtl_texts_mirrored", K + "KeyBindView.java", "        if (!rtl) {\n            r.run();\n            return;\n        }",
     "        if (true) {\n            r.run();\n            return;\n        }"),
    ("wiring_core_hook_gone", "apps/LumenProjector/core/src/org/lumen/projector/KeyReceiver.java",
     "        if (org.lumen.remote.keys.KeyBind.onGlobalKey(ctx, ev, isSetupComplete(ctx))) return;\n", ""),
    ("wiring_x50_filter_open", "apps/LumenProjector/host/activity/AndroidManifest.xml", 'android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"', ""),
    ("wiring_module_row_gone", "apps/core/lumen-menu/src/org/lumen/projector/panel/ModuleScreens.java",
     "                    org.lumen.remote.keys.KeyBindActivity.class)", "                    Object.class)"),
    ("wiring_base_profile_row_gone", "devices/_menu/base.menu.json", '    "settings.remote_keys": {},\n', ""),
    ("wiring_x50_page_copy", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50MenuPages.java",
     "            case SETTINGS_CEC: return cec(menu);", "            case SETTINGS_CEC: return cec(menu);\n            // org.lumen.remote.keys.KeyBindActivity.open(app)"),
    ("text_ru_fixed", "apps/core/lumen-remote/res/values-ru/lumen_strings_keys.xml", "Эту кнопку переназначить нельзя", "Эту кнопку нельзя"),
    ("text_de_no_number", "apps/core/lumen-remote/res/values-de/lumen_strings_keys.xml", "Schnellzugriffstaste %1$d", "Schnellzugriffstaste"),
]


def copy_tree(dst):
    """The whole tree (the suite reads more of it with every module it checks, a file list went stale twice)."""
    shutil.copytree(G, dst, symlinks=True, ignore=shutil.ignore_patterns(".git", "build", "out"))


def run(tree):
    return subprocess.run(["sh", os.path.join(tree, "apps/core/lumen-remote/test/keys/run.sh")], capture_output=True,
                          text=True).returncode


def main(names):
    base = tempfile.mkdtemp(prefix="keys_mut.")
    try:
        clean = os.path.join(base, "clean")
        copy_tree(clean)
        if run(clean) != 0:
            print("mutate: FAIL the unmutated copy is red, fix run.sh first")
            return 1
        survived = []
        todo = [m for m in MUTANTS if not names or m[0] in names]
        for name, rel, old, new in todo:
            tree = os.path.join(base, name)
            copy_tree(tree)
            p = os.path.join(tree, rel)
            text = open(p, encoding="utf-8").read()
            if text.count(old) != 1:
                print("mutate: BROKEN %s: anchor found %d times in %s" % (name, text.count(old), rel))
                survived.append(name)
                continue
            open(p, "w", encoding="utf-8").write(text.replace(old, new))
            if rel.startswith("vendors/xgimi/remotes/"):
                subprocess.run([sys.executable, "-B", os.path.join(tree, "tools/remotes/gen_catalog.py")], capture_output=True)
            rc = run(tree)
            print("mutate: %s %s" % ("killed  " if rc != 0 else "SURVIVED", name))
            if rc == 0:
                survived.append(name)
            shutil.rmtree(tree)
        print("mutate: %d mutants, %d killed, %d survived %s" % (len(todo), len(todo) - len(survived), len(survived),
                                                                " ".join(survived)))
        return 1 if survived else 0
    finally:
        shutil.rmtree(base, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
