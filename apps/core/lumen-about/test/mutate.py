#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of lumen-about and its wiring: each one must turn test/run.sh red (run.sh green first).
  JAVA_HOME=... ANDROID_SDK=... python3 apps/core/lumen-about/test/mutate.py"""
import os
import shutil
import subprocess
import sys
import tempfile

T = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(T, "../../../.."))
SRC = "apps/core/lumen-about/src/org/lumen/about/"
F, RC, WB, GD, AR, AP, CS, LE = (SRC + n + ".java" for n in
                                 ("XgimiFacts", "RestoreCatalog", "WayBack", "Guide", "AboutRows", "AboutProvider",
                                  "CatalogSource", "LightEngine"))
DP, UF, UH = SRC + "DlpParts.java", SRC + "UnitFacts.java", SRC + "UsageHours.java"
TSV = "apps/core/lumen-about/assets/lumen_about/dlp_parts.tsv"
RU = "apps/core/lumen-about/res/values-ru/lumen_strings_about.xml"
COPY = ("apps/core", "apps/sdk", "apps/installer/assets", "apps/installer/src", "apps/installer/res",
        "apps/installer/app.layers", "apps/installer/lumen-about.files", "apps/app_dirs.tsv",
        "tools/devices", "apps/LumenProjector",   # check_repo assembles the HB manifest (core + patch)
        "devices", "vendors", "tools/base_patch", "tools/i18n",
        "tools/sign/sign_play6.py", "tools/sign/sign_tar.py")
MUTANTS = {
    # the projector and light source hours: light_id 0 of light_list in seconds, minutes / 60, one decimal, no row
    # for an unread value (stock SysInfoRepository getDeviceUsedTime / getLightUsedTime)
    "hours_any_light_id": (UH, 'if (!id.find() || !"0".equals(id.group(1))) continue;', "if (!id.find()) continue;"),
    "hours_vendor_error_kept": (UH, 'if (e.find() && !"0".equals(e.group(1))) return -1;', ""),
    "hours_outside_list": (UH, "item.region(list, json.length());", ""),
    "hours_minutes_as_hours": (UH, "return hours(projectorMinutes, 60);", "return hours(projectorMinutes, 1);"),
    "hours_light_as_minutes": (UH, "hours(lightSeconds, 3600);", "hours(lightSeconds, 60);"),
    "hours_locale_decimal": (UH, "String.format(Locale.ROOT, ", "String.format("),
    "hours_unknown_shown": (UH, "if (amount <= 0) return null;", ""),
    # an earlier change (X50 Ultra beta34: both rows stuck at 0): a counter nothing feeds has no row, nor the light seconds
    # the vendor caps to its minutes x 60
    "hours_zero_shown": (UH, "if (amount <= 0) return null;", "if (amount < 0) return null;"),
    "hours_light_over_idle_minutes": (UH, "return projectorMinutes == 0 ? null : hours(lightSeconds, 3600);",
                                      "return hours(lightSeconds, 3600);"),
    "hours_light_needs_minutes": (UH, "return projectorMinutes == 0 ? null : hours(lightSeconds, 3600);",
                                  "return projectorMinutes <= 0 ? null : hours(lightSeconds, 3600);"),
    "hours_no_projector_row": (AR, "if (ph != null) rows.add(", "if (ph == null) rows.add("),
    "hours_light_row_dropped": (AR, "if (lh != null) rows.add(", "if (lh == null) rows.add("),
    # UsageHours.read, the one body of every family's About hours, and its wiring into each projector app
    "hours_read_negative_kept": (UH, "if (v != null) m = Math.max(-1, v);", "if (v != null) m = v;"),
    "hours_read_light_ignored": (UH, "s = lightSeconds(lightJson.get());", "s = lightSeconds(null);"),
    "hours_read_silent": (UH, 'problems.accept("projector hours: " + e);', ""),
    "hours_read_one_try": (UH, "            problems.accept(\"projector hours: \" + e);\n        }\n        try {\n",
                           "            problems.accept(\"projector hours: \" + e);\n            return new UsageHours(m, s);\n        }\n        try {\n"),
    "hours_core_app_none": ("apps/LumenProjector/core/src/org/lumen/projector/App.java", "return Family.usageHours(this);",
                            "return org.lumen.about.UsageHours.NONE;"),
    "hours_hb_family_none": ("vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/Family.java",
                             "return org.lumen.about.UsageHours.read(g2::machineMinutes, g2::lightUsageInfo,",
                             "return org.lumen.about.UsageHours.read(() -> -1, g2::lightUsageInfo,"),
    "hours_z9x_family_none": ("vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/Family.java",
                              "return org.lumen.about.UsageHours.read(g2::machineMinutes, g2::lightUsageInfo,",
                              "return org.lumen.about.UsageHours.read(g2::machineMinutes, () -> null,"),
    # Lumen Installer takes the row texts in exactly its own languages (one language per screen)
    "installer_rows_lose_russian": ("apps/installer/lumen-about.files", "res/values-ru/lumen_strings_about.xml\n", ""),
    "installer_rows_in_chinese": ("apps/installer/lumen-about.files", "res/values/lumen_strings_about.xml\n",
                                  "res/values/lumen_strings_about.xml\nres/values-zh-rCN/lumen_strings_about.xml\n"),
    # the facts
    "no_old_model_prop": (F, "new String[] {MODEL_PROP, MODEL_PROP_OLD}", "new String[] {MODEL_PROP}"),
    "any_model_code": (F, 'Pattern.compile("[A-Z][0-9]{4}")', 'Pattern.compile(".+")'),
    "firmware_kept_raw": (F, 'return m.matches() ? "v" + m.group(1) : "";', 'return m.matches() ? trim(raw) : "";'),
    "any_bin_name": (F, 'Pattern.compile("XGIMI_[A-Z0-9_]{1,48}\\\\.bin")', 'Pattern.compile(".+\\\\.bin")'),
    "comments_read": (F, "BIN_LINE.matcher(hash < 0 ? line : line.substring(0, hash))", "BIN_LINE.matcher(line)"),
    "wrong_config_path": (F, 'file.apply(CONFIG_ROOT + m + "/" + SYSTEM_INI)', 'file.apply(CONFIG_ROOT + SYSTEM_INI)'),
    "config_without_model": (F, 'if (m.isEmpty()) return new XgimiFacts(m, fw, "");', ""),
    "dlp_wrong_folder": (F, "file.apply(CONFIG_ROOT + m + DLP_INI)", "file.apply(CONFIG_ROOT + DLP_INI)"),
    "flash_file_ignored": (F, "file.apply(CONFIG_ROOT + m + DLP_FLASH_INI)", "null"),
    # the light engine: a TI controller only where the file's own enum names its value, the part only from a
    # published fact (DlpParts), never from the vendor's driver enum (a TITAN Noir Max user, 2026-11-30: DLPC8445)
    "dlp_any_name": (LE, 'String chip = !ti ? "" : part.isEmpty() ? MAKER : part;', 'String chip = part.isEmpty() ? MAKER : part;'),
    "dlp_enum_value_ignored": (LE, "if (n.group(2).equals(v.group(1))) return n.group(1);", "return n.group(1);"),
    "dlp_part_from_driver_enum": (LE, 'String chip = !ti ? "" : part.isEmpty() ? MAKER : part;',
                                  'String chip = !ti ? "" : "TI DLPC" + named(dlpIni, DLP_TYPE, DLP_ENUM);'),
    "dlp_part_ignored": (LE, 'String chip = !ti ? "" : part.isEmpty() ? MAKER : part;', 'String chip = !ti ? "" : MAKER;'),
    # the part is data: the module's table (assets/lumen_about/dlp_parts.tsv), asked with the unit's own model code
    "dlp_part_any_model": (F, "LightEngine.parse(dlpPart.apply(m), file.apply(", 'LightEngine.parse(dlpPart.apply("G0104"), file.apply('),
    "dlp_model_not_passed": (F, "LightEngine.parse(dlpPart.apply(m), file.apply(", 'LightEngine.parse("", file.apply('),
    "dlp_part_untrimmed": (LE, "        part = part.trim();\n", ""),
    "dlp_part_null_crashes": (LE, '        if (part == null) part = "";\n', ""),
    "dlp_table_drifts": (TSV, "G0104\t2 x TI DLPC8555\n", "G0104\tTI DLPC8555\n"),
    "dlp_registry_drifts": ("vendors/xgimi/lines/titan/titan.device.conf", "dlp_controller=TI DLPC8455", "dlp_controller=TI DLPC8445"),
    "dlp_table_prefix_match": (DP, "line.substring(0, tab).equals(model)", "line.startsWith(model)"),
    "dlp_table_untrimmed": (DP, "return line.substring(tab + 1).trim();", "return line.substring(tab + 1);"),
    "dlp_table_null_crashes": (DP, '        if (table == null) return "";\n', ""),
    "dlp_table_no_tab_ok": (DP, "if (tab > 0 && ", "if (tab != 0 && "),
    "dlp_table_wrong_asset": (DP, 'TABLE = "lumen_about/dlp_parts.tsv"', 'TABLE = "lumen_about/dlp.tsv"'),
    "dlp_provider_no_table": (AP, "UnitFacts.read(this::dlpImageLine, dlpParts())", "UnitFacts.read(this::dlpImageLine, null)"),
    "dlp_facts_table_ignored": (UF, "code -> DlpParts.of(dlpParts, code)", 'code -> ""'),
    # Lumen OS Live takes no table and no model code (its public export audit): the part comes from its catalog row
    "installer_takes_table": ("apps/installer/lumen-about.files", "src/org/lumen/about/LightEngine.java\n",
                              "src/org/lumen/about/LightEngine.java\nsrc/org/lumen/about/DlpParts.java\n"),
    "dlp_model_code_in_code": (LE, "    static final LightEngine NONE", '    static final String SAMPLE = "H0063";\n    static final LightEngine NONE'),
    "dlp_commented_value": (LE, '"(?m)^\\\\s*DlpType', '"(?m)^.*DlpType'),
    "fpga_none_shown": (LE, 'if ("NONE".equals(fpga)) fpga = "";', ""),
    "firmware_without_chip": (LE, "if (!chip.isEmpty() && flashIni != null) {", "if (flashIni != null) {"),
    "odd_firmware_ok": (LE, '(?:\\\\.[0-9]{1,5}){1,3})\\\\s*(?:;|$)");', '(?:\\\\.[0-9]{1,5}){1,3})");'),
    # the FPGA firmware: only from the HAL line's words "fpga version", only for a model whose config names an FPGA
    "fpga_fw_any_words": (LE, '"(?i)\\\\bfpga version\\\\s*:', '"(?i):'),
    "fpga_fw_odd_ok": (LE, '{1,4})(?![0-9A-Za-z.])");', '{1,4})");'),
    "fpga_fw_without_fpga": (LE, "if (!fpga.isEmpty() && f.find()) fpgaFw = f.group(1);", "if (f.find()) fpgaFw = f.group(1);"),
    "fpga_fw_not_read": (F, "le = le.withChipVersions(dlpImage.get());", "dlpImage.get();"),
    "fpga_hal_always_asked": (F, "if (!le.controller.isEmpty() || !le.fpga.isEmpty()) le = le.withChipVersions(dlpImage.get());",
                              "String hal = dlpImage.get();\n        if (!le.controller.isEmpty() || !le.fpga.isEmpty()) le = le.withChipVersions(hal);"),
    # the controller firmware: the chip's own answer (the HAL line's words "flash version"), else the image info file
    "chip_fw_ignored": (LE, "if (!controller.isEmpty() && c.find()) fw = c.group(1);", ""),
    "chip_fw_without_controller": (LE, "if (!controller.isEmpty() && c.find()) fw", "if (c.find()) fw"),
    "chip_fw_any_words": (LE, '"(?i)\\\\bflash version\\\\s*:', '"(?i)version\\\\s*:'),
    "chip_fw_odd_ok": (LE, '{1,3})(?![0-9A-Za-z.])");', '{1,3})");'),
    "chip_hal_only_fpga": (F, "if (!le.controller.isEmpty() || !le.fpga.isEmpty()) le", "if (!le.fpga.isEmpty()) le"),
    "chip_null_line_crashes": (LE, "        if (dlpImage == null) return this;\n        String fw", "        String fw"),
    "fpga_fw_dropped": (AR, "part(texts, le.fpga, le.fpgaFirmware)", "le.fpga"),
    # the rows next to the model code
    "dlp_row_dropped": (AR, "if (!le.controller.isEmpty()) rows.add(row(KEY_DLP, texts.apply(RowText.DLP), part(texts, le.controller, le.firmware)));", ""),
    "dlp_firmware_dropped": (AR, "part(texts, le.controller, le.firmware)", "part(texts, le.controller, \"\")"),
    "fpga_row_always": (AR, "if (!le.fpga.isEmpty()) rows.add(row(KEY_FPGA", "if (true) rows.add(row(KEY_FPGA"),
    "first_bad_name_wins": (F, 'if (m.matches()) return BIN.matcher(m.group(1)).matches() ? m.group(1) : "";',
                            'if (m.matches()) return m.group(1);'),
    "shown_lower": (F, 'return version.isEmpty() ? "" : "V" + version.substring(1).toUpperCase(Locale.ROOT);',
                    'return version;'),
    # the catalog
    "signature_ignored": (RC, "if (!s.verify(sig)) return null;", "s.verify(sig);"),
    "no_size_cap": (RC, " || json.length > MAX_BYTES", ""),
    "any_kind": (RC, ' || !KIND.equals(o.getString("kind"))', ""),
    "any_schema": (RC, 'o.getInt("schema") != 1 || ', ""),
    "serial_zero_ok": (RC, " || serial <= 0) return null;", ") return null;"),
    "older_replaces": (RC, "(kept == null || fresh.serial >= kept.serial)", "(true)"),
    "same_not_replaced": (RC, "fresh.serial >= kept.serial", "fresh.serial > kept.serial"),
    "any_host": (RC, "return url.startsWith(CDN) && ", "return "),
    "any_file_name": (RC, ' && url.endsWith("/" + name)', ""),
    "dots_ok": (RC, ' && !url.contains("..")', ""),
    "blanks_ok": (RC, " && SAFE_URL.matcher(url).matches()", ""),
    "any_stock": (RC, '!own.equalsIgnoreCase(f.optString("stock"))', "false"),
    "older_file_offered": (RC, " || older(version, own)) return null;", ") return null;"),
    "older_reversed": (RC, "older(version, own)) return null;", "older(own, version)) return null;"),
    "older_as_text": (RC, "        String[] x = a.substring(1).split", "        if (true) return a.compareTo(b) < 0;\n        String[] x = a.substring(1).split"),
    "older_common_parts_only": (RC, "i < Math.max(x.length, y.length)", "i < Math.min(x.length, y.length)"),
    "stock_kept_raw": (RC, "String own = XgimiFacts.firmware(stock);", "String own = stock;"),
    "size_zero_ok": (RC, "version.isEmpty() || size <= 0 || ", "version.isEmpty() || "),
    "no_version_ok": (RC, "if (version.isEmpty() || size <= 0", "if (size <= 0"),
    "odd_catalog_name": (RC, 'return XgimiFacts.BIN.matcher(f).matches() ? f : "";', "return f;"),
    # the screen
    "other_name_offered": (WB, "if (o != null && !o.name.equals(file)) o = null;", ""),
    "catalog_name_first": (WB, "String file = f.usbFile.isEmpty() && catalog != null ? catalog.usbFile(f.model) : f.usbFile;",
                           "String file = catalog != null && !catalog.usbFile(f.model).isEmpty() ? catalog.usbFile(f.model) : f.usbFile;"),
    "qr_always_guide": (WB, "o != null ? o.url : Guide.backToStock(language, f.model)", "Guide.backToStock(language, f.model)"),
    "qr_page_no_model": (WB, "Guide.backToStock(language, f.model)", "Guide.backToStock(language, \"\")"),
    "guide_only_ru": (GD, 'Arrays.asList("ru", "uk", "be", "kk")', 'Arrays.asList("ru")'),
    "guide_no_anchor": (GD, '(anchor.isEmpty() ? "" : "#" + anchor)', '""'),
    "guide_upper_anchor": (GD, 'model.toLowerCase(Locale.ROOT)', 'model'),
    "guide_ru_english": (GD, '(RUSSIAN.contains(language) ? RU : EN)', 'EN'),
    # the rows
    "rows_without_model": (AR, "Function<RowText, String> texts) {\n        if (f.model.isEmpty()) return Collections.emptyList();", "Function<RowText, String> texts) {"),
    "versions_without_model": (AR, "boolean system) {\n        if (f.model.isEmpty()) return Collections.emptyList();", "boolean system) {"),
    "firmware_row_always": (AR, "if (!f.firmware.isEmpty()) {\n            rows.add(row(KEY_FIRMWARE", "if (true) {\n            rows.add(row(KEY_FIRMWARE"),
    "back_no_screen": (AR, "texts.apply(RowText.BACK), back, true)", "texts.apply(RowText.BACK), back, false)"),
    "back_summary_swapped": (AR, "String back = f.usbFile.isEmpty() ? texts.apply(RowText.BACK_SUMMARY)",
                             "String back = !f.usbFile.isEmpty() ? texts.apply(RowText.BACK_SUMMARY)"),
    "row_key_renamed": (AR, 'KEY_MODEL = "lumen_model_code"', 'KEY_MODEL = "model_code"'),
    # the app side and the wiring
    "provider_text_swapped": (AP, "case MODEL_CODE: return R.string.lumen_about_model_code;",
                              "case MODEL_CODE: return R.string.lumen_about_firmware;"),
    "provider_method_renamed": (AP, 'METHOD_ROWS = "rows"', 'METHOD_ROWS = "list"'),
    "provider_writes": (AP, "public int delete(Uri uri, String selection, String[] selectionArgs) {\n        return 0;",
                        "public int delete(Uri uri, String selection, String[] selectionArgs) {\n        return 1;"),
    "provider_runs_command": (AP, "if (!METHOD_ROWS.equals(method)) return null;",
                              "if (!METHOD_ROWS.equals(method)) return null;\n        try { Runtime.getRuntime().exec(\"true\"); } catch (Exception e) { }"),
    "cache_outside_app": (CS, "File d = new File(c.getFilesDir(), DIR);\n        if (!d.isDirectory()",
                          "File d = new File(\"/data/local/tmp\", DIR);\n        if (!d.isDirectory()"),
    # the catalog read: every hop asked of the switch (CatalogHttp over the shared request), by hand, at most five hops
    "catalog_hop_ungated": (SRC + "CatalogHttp.java", "@Override public boolean allowed(URL u) { return allowed.test(u); }",
                            "@Override public boolean allowed(URL u) { return true; }"),
    "catalog_ignores_switch": (CS, 'u -> "https".equals(u.getProtocol()) && org.lumen.privacy.NoContact.allows(c, u.toString())',
                               'u -> "https".equals(u.getProtocol())'),
    "catalog_any_scheme": (CS, 'u -> "https".equals(u.getProtocol()) && org.lumen.privacy.NoContact.allows(c, u.toString())',
                           'u -> org.lumen.privacy.NoContact.allows(c, u.toString())'),
    "catalog_no_download_module": ("apps/core/lumen-about/module.conf", "depends=lumen-qr lumen-privacy lumen-download",
                                   "depends=lumen-qr lumen-privacy"),
    "ru_english": (RU, '<string name="lumen_about_model_code">Код модели</string>',
                   '<string name="lumen_about_model_code">Model code</string>'),
    "ru_semicolon": (RU, '<string name="lumen_about_scan">', '<string name="lumen_about_scan">;'),
    "g0155_no_module": ("vendors/xgimi/platforms/mt9681/app/LumenProjector.layers", "module    lumen-about\n", ""),
    "play6_no_screen": ("devices/g0058/app/LumenProjector.manifest.xml", 'android:name="org.lumen.about.XgimiSystemActivity"',
                        'android:name="org.lumen.about.XgimiSystemScreen"'),
    "screen_not_redirect": ("apps/core/lumen-about/src/org/lumen/about/XgimiSystemActivity.java",
                            '.putExtra("section", PLACE)', '.putExtra("section", "general")'),
    "menu_skips_warning": ("apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java",
                           "confirm(s(R.string.lumen_about_back), s(R.string.lumen_about_erases), s(R.string.lumen_continue)",
                           "confirm(s(R.string.lumen_about_back), null, s(R.string.lumen_continue)"),
    "fix_other_method": ("tools/base_patch/tvsettings_about/AboutFragment.java", 'LUMEN_ROWS = "rows"', 'LUMEN_ROWS = "list"'),
    "fix_row_dropped": ("tools/base_patch/patches.tsv", "\ttvsettings_about\tLcom/android/tv/settings/about/AboutFragment;\t60131f71",
                        "\ttvsettings_about_off\tLcom/android/tv/settings/about/AboutFragment;\t60131f71"),
    "dsu_word_on_screen": (RU, '<string name="lumen_about_back_summary">', '<string name="lumen_about_back_summary">DSU '),
}


def run(tree):
    p = subprocess.run(["sh", os.path.join(tree, "apps/core/lumen-about/test/run.sh")], stdout=subprocess.PIPE,
                       stderr=subprocess.STDOUT, text=True)
    return p.returncode, p.stdout


def main():
    work = tempfile.mkdtemp(prefix="lumen-about-mut-")
    try:
        tree = os.path.join(work, "g")
        for d in COPY:
            src, dst = os.path.join(G, d), os.path.join(tree, d)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            if os.path.isdir(src):
                shutil.copytree(src, dst, ignore=shutil.ignore_patterns("__pycache__", "build"))
            else:
                shutil.copy2(src, dst)
        rc, out = run(tree)
        if rc != 0:
            print(out)
            print("run.sh is red without a mutant: fix that first")
            return 1
        alive = []
        for name, (rel, old, new) in MUTANTS.items():
            f = os.path.join(tree, rel)
            sys.path.insert(0, os.path.join(G, "tools", "devices"))
            import layered
            layered.unfold(f)   # a descriptor of the copy as its own file (the file wins over the TOML table)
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
            print(("killed  " if rc else "ALIVE   ") + name + ("   (" + why.strip()[:100] + ")" if rc else ""))
            if not rc:
                alive.append(name)
        print(f"mutants: {len(MUTANTS) - len(alive)}/{len(MUTANTS)} killed" + (f", alive {alive}" if alive else ""))
        return 1 if alive else 0
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
