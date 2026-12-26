// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * On which stock version a projector may take the install from a DSU try. The rows are the decisions about each model, the table
 * [release] of devices/&lt;code&gt;/model.toml with the evidence beside it. The task modelTables writes them into {@link InstallModels}, and
 * the signed list of Lumen OS Live is made of the same lines. Here are the rules: a row counts for its model code and its exact
 * version, and a version without a row is refused, whatever the other versions of the model may do.
 *
 * <p>The stock version is the vendor's {@code ro.vendor.build.version.incremental} ("v6.16.24" on the HB; during a
 * DSU try /vendor is the stock vendor, so the property is the stock one), with the version segment of
 * {@code ro.vendor.build.fingerprint} as the fallback. Lumen OS Live reads the same property on stock.
 */
public final class Revisions {
    public static final class Row {
        /** version: "" in the answer about a version without a row */
        public final String profile, model, label, version;
        public final RevisionVerdict verdict;
        /** the stock product name this model reports (ro.vendor.xgimi.product.name), null = the install is refused anyway */
        public final String product;
        /** the blobs allow-list set (set= line) the running image must carry for this stock, null = any */
        public final String blobsSet;
        /** why a real install is not open, for the report (English); null on a LIVE row. The app has its own text */
        public final String note;

        Row(String profile, String model, String label, String version, RevisionVerdict verdict, String product, String blobsSet, String note) {
            this.profile = profile; this.model = model; this.label = label; this.version = version; this.verdict = verdict;
            this.product = product; this.blobsSet = blobsSet;
            this.note = note == null && verdict == RevisionVerdict.DRY ? "trial and dry run only on this stock version" : note;
        }

        @Override public String toString() { return profile + " " + model + " " + version + " " + verdict; }
    }

    static final List<Row> TABLE = Collections.unmodifiableList(InstallModels.rows());

    /** the rows the lookups read: {@link #TABLE}; the host tests swap in their own */
    static List<Row> rows = TABLE;

    /** the model codes of a profile, in table order */
    public static List<String> models(String profile) {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        for (Row r : rows) if (r.profile.equals(profile)) s.add(r.model);
        return new ArrayList<>(s);
    }

    /** the row of (model, version), a refusal for every other version of the model, null when the table has no such model */
    public static Row lookup(String profile, String model, String version) {
        String v = normalize(version);
        Row known = null;
        for (Row r : rows) {
            if (!r.profile.equals(profile) || !r.model.equals(model)) continue;
            if (!v.isEmpty() && r.version.equals(v)) return r;
            known = r;
        }
        return known == null ? null : new Row(profile, model, known.label, "", RevisionVerdict.REFUSE, null, null, notSupported(known.label, model));
    }

    private static String notSupported(String label, String model) {
        List<String> live = versions(model, RevisionVerdict.LIVE), dry = versions(model, RevisionVerdict.DRY);
        return "this stock firmware of the " + label + " is not supported (install on: " + (live.isEmpty() ? "no version yet" : String.join(", ", live))
                + (dry.isEmpty() ? "" : "; trial and dry run on: " + String.join(", ", dry)) + ")";
    }

    private static List<String> versions(String model, RevisionVerdict verdict) {
        List<String> out = new ArrayList<>();
        for (Row r : rows) if (r.model.equals(model) && r.verdict == verdict) out.add(r.version);
        return out;
    }

    /** the stock versions with a LIVE row for this model code ("1.2.64" each), in table order */
    public static List<String> liveVersions(String model) { return versions(model, RevisionVerdict.LIVE); }

    /** the (model, version) pairs with a LIVE row, "G0130 6.17.12" each */
    public static List<String> live(String profile) {
        List<String> out = new ArrayList<>();
        for (Row r : rows) if (r.profile.equals(profile) && r.verdict == RevisionVerdict.LIVE) out.add(r.model + " " + r.version);
        return out;
    }

    /** "v6.16.24" / "V6.16.24 " / "6.16.24" -> "6.16.24"; anything that is not digits and dots -> "" */
    public static String normalize(String v) {
        if (v == null) return "";
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        return s.matches("[0-9]+(\\.[0-9]+)+") ? s : "";
    }

    private static final Pattern FP_VERSION = Pattern.compile("/[vV]([0-9]+(?:\\.[0-9]+)+):");

    /** the stock firmware version of the running vendor (see the class comment), "" when unknown */
    public static String stockVersion(Device d) {
        String v = normalize(d.prop("ro.vendor.build.version.incremental"));
        if (!v.isEmpty()) return v;
        Matcher m = FP_VERSION.matcher(d.prop("ro.vendor.build.fingerprint"));
        return m.find() ? m.group(1) : "";
    }

    private Revisions() {}
}
