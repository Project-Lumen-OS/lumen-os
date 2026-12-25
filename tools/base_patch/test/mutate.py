#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the A2DP, About, focus, switch, chooser and install icon fixes, of base_patch.py and axml.py: each one must turn test/run.sh red (run.sh green first).
  python3 tools/base_patch/test/mutate.py"""
import os
import shutil
import subprocess
import sys
import tempfile

T = os.path.dirname(os.path.abspath(__file__))
P = os.path.dirname(T)
FIX = "tools/base_patch/tvsettings_a2dp/BluetoothA2dpConnector.java"
AB = "tools/base_patch/tvsettings_about/AboutFragment.java"
FO = "tools/base_patch/tvsettings_focus/SettingsPreferenceFragment.java"
CH = "tools/base_patch/intentresolver_focus/ResolverViewPager.java"
PI = "tools/base_patch/packageinstaller_icon/AppSnippet.java"
BP = "tools/base_patch/base_patch.py"
AX = "tools/base_patch/axml.py"
SW = "tools/base_patch/tvsettings_switch/RestrictedSwitchPreference.java"
SD = "tools/devices/sign_device.py"
COPY = ("tools/base_patch", "tools/devices", "tools/sign", "tools/play6", "devices", "vendors")
EARLY = ("            if (isTargetConnected()) { // Already connected, no need to wait.\n"
         "                mA2dpProfile.setConnectionPolicy(mTarget,\n"
         "                        BluetoothProfile.CONNECTION_POLICY_ALLOWED);\n")
LATE = ("                    if (isTargetConnected()) { // False timeout\n"
        "                        mA2dpProfile.setConnectionPolicy(mTarget,\n"
        "                                BluetoothProfile.CONNECTION_POLICY_ALLOWED);\n")
MUTANTS = {
    # the fix
    "early_check_off": (FIX, "if (isTargetConnected()) { // Already connected", "if (false) { // Already connected"),
    "timeout_check_off": (FIX, "if (isTargetConnected()) { // False timeout", "if (false) { // False timeout"),
    "any_device_counts": (FIX, "return connectedDevices.contains(mTarget);", "return !connectedDevices.isEmpty();"),
    "early_keeps_waiting": (FIX, "                succeeded();\n                return;\n", "                succeeded();\n"),
    "early_no_policy": (FIX, EARLY, "            if (isTargetConnected()) { // Already connected, no need to wait.\n"),
    "timeout_no_policy": (FIX, LATE, "                    if (isTargetConnected()) { // False timeout\n"),
    "timeout_always_ok": (FIX, "Log.w(TAG, \"handleMessage(MSG_CONNECT_TIMEOUT)\");\n                        failed();",
                          "Log.w(TAG, \"handleMessage(MSG_CONNECT_TIMEOUT)\");\n                        succeeded();"),
    "connecting_only_kept": (FIX, "if (previousState == BluetoothA2dp.STATE_CONNECTING) {",
                             "if (previousState == BluetoothA2dp.STATE_CONNECTING && state != BluetoothA2dp.STATE_CONNECTED) {"),
    # base_patch.py
    "base_pin_off": (BP, "    if have != r[\"base\"]:\n", "    if False:\n"),
    "out_pin_off": (BP, "    if sha256(data) != r[\"out\"]:\n", "    if False:\n"),
    "dex_deflated": (BP, "if i.compress_type == zipfile.ZIP_STORED:\n                    payload = data",
                     "if False:\n                    payload = data"),
    "other_entries_changed": (BP, "payload = f.read(i.compress_size)",
                              "payload = f.read(i.compress_size)[:-1] + b\"\\x5a\""),
    "changed_class_passes": (BP, "    if diff:\n        raise", "    if False:\n        raise"),
    "lost_class_passes": (BP, "    if missing:\n        raise", "    if False:\n        raise"),
    "nested_not_swapped": (BP, "name == c or name.startswith(c[:-1] + \"$\") for c", "name == c for c"),
    "opcode_normalised_away": (BP, "(re.compile(r\"^\\|[0-9a-f]{4}: \", re.M), \"|\"),",
                               "(re.compile(r\"^\\|[0-9a-f]{4}: [a-z-/0-9]+\", re.M), \"|\"),"),
    "other_file_patched": (BP, "        if r[\"path\"] != path:\n            continue\n", ""),
    "other_chain_taken": (BP, "            if c[0][\"base\"] == have:\n", "            if True:\n"),
    "chain_last_only": (BP, "    for r in fixes:\n", "    for r in fixes[-1:]:\n"),
    "chain_first_only": (BP, "    for r in fixes:\n", "    for r in fixes[:1]:\n"),
    "files_first_fix_only": (BP, "            for r in chain(path, data):\n", "            for r in chain(path, data)[:1]:\n"),
    "build_skips_chain": (BP, "        dex = open(fixed_dex(prev, dex, out_dir), \"rb\").read()\n", "        pass\n"),
    "link_never_stops": (BP, "    if bad:\n        raise Stop(f\"{len(bad)} references", "    if False:\n        raise Stop(f\"{len(bad)} references"),
    "link_any_static": (BP, "            elif where != op.startswith(STATIC_OPS) and not holder.startswith(\"[\"):",
                        "            elif False:"),
    "link_no_platform_members": (BP, "        if key in mem:\n            return mem[key]\n        todo.extend",
                                 "        if key in mem or c not in classes:\n            return mem.get(key, False)\n        todo.extend"),
    "link_no_inheritance": (BP, "        todo.extend(([sup] if sup else []) + ifs)\n    return None",
                            "    return None"),
    "classfile_long_one_slot": (BP, "            pos += 9\n            i += 1\n", "            pos += 9\n"),
    "classfile_static_off": (BP, "mem[(utf[nm], utf[desc])] = bool(acc & 0x0008)", "mem[(utf[nm], utf[desc])] = False"),
    # the About fix
    "about_any_app": (AB, "\n                    || (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {", ") {"),
    "about_any_key": (AB, "key == null || !key.startsWith(\"lumen_\") || ", "key == null || "),
    "about_no_title_check": (AB, " || TextUtils.isEmpty(title)) continue;", ") continue;"),
    "about_failure_breaks_page": (AB, "} catch (RuntimeException e) {", "} catch (IllegalStateException e) {"),
    "about_saved": (AB, "p.setPersistent(false);", "p.setPersistent(true);"),
    "about_screen_of_any_app": (AB, "setClassName(pi.packageName, screen)", "setClassName(\"com.android.tv.settings\", screen)"),
    "about_screen_empty_opens": (AB, "if (!TextUtils.isEmpty(screen)) p.setIntent", "if (screen != null) p.setIntent"),
    "about_model_moves": (AB, "if (p.getOrder() > order) p.setOrder", "if (p.getOrder() >= order) p.setOrder"),
    "about_rows_on_model": (AB, "p.setOrder(++order);", "p.setOrder(order++);"),
    "about_rest_not_moved": (AB, "p.setOrder(p.getOrder() + rows.size());", "p.setOrder(p.getOrder());"),
    "about_not_called": (AB, "        LumenRows.insert(screen, findPreference(KEY_DEVICE_MODEL),\n                LumenRows.of(getPreferenceManager().getContext()));\n", ""),
    "about_lineage_line_dropped": (AB, "        updateTutorials();\n\n        LumenRows", "\n        LumenRows"),
    # the focus fix
    "focus_row_not_enabled": (FO, "                    holder.itemView.setEnabled(true);\n", "                    holder.itemView.setEnabled(false);\n"),
    "focus_before_super": (FO, "                super.onBindViewHolder(holder, position);\n                Preference pref = getItem(position);\n",
                           "                Preference pref = getItem(position);\n                if (pref != null) pref.isEnabled();\n"),
    "focus_any_disabled_row": (FO, "pref != null && pref.isSelectable() && !pref.isEnabled()", "pref != null && !pref.isEnabled()"),
    "focus_row_clickable": (FO, "                    holder.itemView.setEnabled(true);\n",
                            "                    holder.itemView.setEnabled(true);\n                    pref.setEnabled(true);\n"),
    "focus_method_gone": (FO, "            public void onBindViewHolder(@NonNull PreferenceViewHolder holder, int position) {",
                          "            public void onBindViewHolderX(@NonNull PreferenceViewHolder holder, int position) {"),
    "focus_lineage_line_dropped": (FO, "                vh.itemView.setFocusableInTouchMode(true);\n", ""),
    # the switch fix
    "switch_not_drawn": (SW, "            ((Checkable) androidSwitch).setChecked(isChecked());\n", ""),
    "switch_drawn_inverted": (SW, "((Checkable) androidSwitch).setChecked(isChecked());", "((Checkable) androidSwitch).setChecked(!isChecked());"),
    "switch_overrides_compat": (SW, "if (switchView == null && androidSwitch instanceof Checkable)", "if (androidSwitch instanceof Checkable)"),
    "switch_any_view_cast": (SW, "if (switchView == null && androidSwitch instanceof Checkable)", "if (switchView == null && androidSwitch != null)"),
    "switch_touch_filter_off": (SW, "            androidSwitch.getRootView().setFilterTouchesWhenObscured(true);\n", ""),
    "switch_rest_of_bind_gone": (SW, "        mHelper.onBindViewHolder(holder);\n\n        CharSequence switchSummary;", "        if (true) return;\n        CharSequence switchSummary;"),
    # the manifest additions (axml.py, base_patch.py)
    "axml_alias_not_after_target": (AX, "    if o.get(\"after\"):", "    if False:"),
    "axml_clone_children_always": (AX, "    if o.get(\"children\"):", "    if True:"),
    "axml_filter_all_actions": (AX, "            if not first:\n                continue\n", ""),
    "axml_filter_no_categories": (AX, "        if j != f and doc.tag(n) == \"action\":", "        if j != f and doc.tag(n) != \"action\":\n            continue\n        if j != f:"),
    "axml_bool_inverted": (AX, "[NONE, T_BOOL, NONE if value else 0]", "[NONE, T_BOOL, 0 if value else NONE]"),
    "axml_twice_allowed": (AX, "        raise Stop(\"<%s android:name=%s> is there already\" % (o[\"tag\"], new))", "        pass"),
    "axml_missing_attr_added": (AX, "        if a is None:\n            raise Stop", "        if False:\n            raise Stop"),
    "manifest_not_swapped": (BP, "    if xml == base_xml:\n", "    if True:\n"),
    "manifest_base_pin_off": (BP, "    if sha256(xml) != spec[\"base\"]:", "    if False:"),
    "manifest_out_pin_off": (BP, "    if spec[\"out\"] != PENDING and sha256(out) != spec[\"out\"]:", "    if False:"),
    "manifest_chain_dropped": (BP, "        xml = fixed_manifest(r, xml)\n    out = os.path.join", "        pass\n    out = os.path.join"),
    "new_class_check_off": (BP, "    if old:\n        raise Stop", "    if False:\n        raise Stop"),
    "row_first_class_only": (BP, "    return [c.lstrip(\"+\") for c in cls.split(\",\")]", "    return [cls.split(\",\")[0].lstrip(\"+\")]"),
    # the chooser fix
    # the install dialog icon fix
    "icon_unsized_drawn_unsized": (PI, "        int origW = sized ? drawable.getIntrinsicWidth() : Math.max(1, iconSize);",
                                   "        int origW = drawable.getIntrinsicWidth();"),
    "icon_height_unchecked": (PI, "\n                && drawable.getIntrinsicHeight() > 0;", ";"),
    "icon_null_unchecked": (PI, "final boolean sized = drawable != null && ", "final boolean sized = "),
    "icon_square_not_kept": (PI, "        int origH = sized ? drawable.getIntrinsicHeight() : origW;",
                             "        int origH = sized ? drawable.getIntrinsicHeight() : 1;"),
    "icon_binder_limit_off": (PI, "        if (Math.max(origW, origH) > maxSide) {", "        if (false) {"),
    "icon_thin_side_zero": (PI, "            h = Math.max(1, (int) (ratio * h));", "            h = (int) (ratio * h);"),
    "icon_unsized_not_drawn": (PI, "            drawable.setBounds(0, 0, w, h);\n            drawable.draw(canvas);\n",
                               "            drawable.setBounds(0, 0, w, h);\n"),
    "icon_unsized_bounds_kept": (PI, "            drawable.setBounds(0, 0, w, h);\n", ""),
    "icon_bounds_not_restored": (PI, "            drawable.setBounds(bounds);\n", ""),
    "icon_sized_draws_filled": (PI, "        if (sized) {\n            drawable.draw(canvas);", "        if (false) {\n            drawable.draw(canvas);"),
    "chooser_page_kept_blocked": (CH, "            ((ViewGroup) child).setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);\n",
                                  ""),
    "chooser_page_after": (CH, "setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);",
                           "setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);"),
    "chooser_any_page_changed": (CH, "                && ((ViewGroup) child).getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS) {",
                                 "                ) {"),
    "chooser_field_private": (CH, "    public boolean mSwipingEnabled = true;", "    private boolean mSwipingEnabled = true;"),
    "chooser_no_stranded_focus": (CH, "        hideOffRow(this);\n        takeStrandedFocus();\n", "        hideOffRow(this);\n"),
    "chooser_stranded_in_touch_mode": (CH, "if (isInTouchMode() || !isShown()) {", "if (!isShown()) {"),
    "chooser_takes_any_focus": (CH, "            if (p == focused) {", "            if (p != null) {"),
    "chooser_keeps_own_focus": (CH, "        for (ViewParent p = this; p != null; p = p.getParent()) {",
                                "        for (ViewParent p = getParent(); p != null; p = p.getParent()) {"),
    "chooser_no_layout_listener": (CH, "        super(context, attrs);\n        getViewTreeObserver().addOnGlobalLayoutListener(this::onSheetLayout);\n",
                                   "        super(context, attrs);\n"),
    "chooser_off_row_kept": (CH, "        hideOffRow(this);\n        takeStrandedFocus();", "        takeStrandedFocus();"),
    "chooser_never_restored": (CH, "            if (outsideRow(e.getKey())) {\n                return false;",
                               "            if (true) {\n                return false;"),
    "chooser_off_row_right_only": (CH, " || view.getRight() - row.getScrollX() <= 0;", ";"),
    "chooser_off_row_left_only": (CH, "return view.getLeft() - row.getScrollX() >= row.getWidth() || ", "return "),
    "chooser_off_row_no_scroll": (CH, "return view.getLeft() - row.getScrollX() >= row.getWidth() || view.getRight() - row.getScrollX() <= 0;",
                                  "return view.getLeft() >= row.getWidth() || view.getRight() <= 0;"),
    "chooser_off_row_unlaid": (CH, " || view.getWidth() <= 0) {", ") {"),
    "chooser_off_row_into_groups": (CH, "            } else if (child instanceof ViewGroup) {", "            } else if (false) {"),
    # base_patch.py: what the rest of the dex uses of a fix
    "inbound_never_stops": (BP, "    if bad:\n        raise Stop(f\"{len(bad)} uses of", "    if False:\n        raise Stop(f\"{len(bad)} uses of"),
    "inbound_private_ignored": (BP, "            elif (holder, member, ty) in private:", "            elif False:"),
    "inbound_any_static": (BP, "            elif where != op.startswith(STATIC_OPS):\n                bad.append(f\"{name} uses",
                           "            elif False:\n                bad.append(f\"{name} uses"),
    "inbound_nested_counted": (BP, "        if swapped(cls, name):\n            continue\n        for op, holder, member",
                               "        for op, holder, member"),
    # the signer
    "signer_bypasses_fix": (SD, "resign_input(r, work), r[\"out_file\"]", "r[\"file\"], r[\"out_file\"]"),
    "signer_signs_base": (SD, "    return p or r[\"file\"]", "    return r[\"file\"]"),
}


def run(tree):
    p = subprocess.run(["sh", os.path.join(tree, "tools", "base_patch", "test", "run.sh")], stdout=subprocess.PIPE,
                       stderr=subprocess.STDOUT, text=True, env=dict(os.environ, BASE_APK="", CHOOSER_APK="", INSTALLER_APK=""))
    return p.returncode, p.stdout


def main():
    work = tempfile.mkdtemp(prefix="base-patch-mut-")
    try:
        tree = os.path.join(work, "g")
        g = os.path.dirname(os.path.dirname(P))
        for d in COPY:
            shutil.copytree(os.path.join(g, d), os.path.join(tree, d), ignore=shutil.ignore_patterns("__pycache__"))
        shutil.copy(os.path.join(g, "inputs.lock"), tree)
        rc, out = run(tree)
        if rc != 0:
            print(out)
            print("run.sh is red without a mutant: fix that first")
            return 1
        alive = []
        for name, (rel, old, new) in MUTANTS.items():
            f = os.path.join(tree, rel)
            src = open(f, encoding="utf-8").read()
            if src.count(old) != 1:
                print(f"BROKEN {name}: anchor found {src.count(old)} times in {rel}")
                alive.append(name)
                continue
            open(f, "w", encoding="utf-8").write(src.replace(old, new))
            try:
                rc, out = run(tree)
            finally:
                open(f, "w", encoding="utf-8").write(src)
            lines = out.splitlines()
            why = next((ln for ln in lines if ln.startswith("FAIL")), "") or \
                next((ln for ln in lines if "error" in ln.lower()), "")
            print(("killed  " if rc else "ALIVE   ") + name + ("   (" + why.strip()[:90] + ")" if rc else ""))
            if not rc:
                alive.append(name)
        print(f"mutants: {len(MUTANTS) - len(alive)}/{len(MUTANTS)} killed" + (f", alive {alive}" if alive else ""))
        return 1 if alive else 0
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
