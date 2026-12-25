// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

/**
 * The published DLP controller of a model code, read from the module's table assets/lumen_about/dlp_parts.tsv (TABLE):
 * one line per model code, the code and the controller as its maker names it, separated by a tab. The
 * task modelTables makes the table of the keys dlp_controller of the models (devices/&lt;codename&gt;/model.toml and the
 * files of the families, the published fact behind each one in its comment). The code knows no model: a model is a line of data. Lumen Installer
 * on the XGIMI system does not take the table, its controller comes from the model's row of the signed catalog.
 */
final class DlpParts {
    /** the table's asset name in the projector app */
    static final String TABLE = "lumen_about/dlp_parts.tsv";

    private DlpParts() {}

    /** the controller the table names for model (TI DLPC8455), "" when it names none or table is null */
    static String of(String table, String model) {
        if (table == null) return "";
        for (String line : table.split("\r?\n")) {
            // a comment line starts with #, which no model code does
            int tab = line.indexOf('\t');
            if (tab > 0 && line.substring(0, tab).equals(model)) return line.substring(tab + 1).trim();
        }
        return "";
    }
}
