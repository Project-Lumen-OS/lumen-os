// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The HAL items of one model as data: signal.tsv of the model or its family, in the app as {@link #ASSET}, and where a
 * family shares one table, what the model has otherwise (signal.model.tsv, {@link #MODEL_ASSET}). One row per item (column 1 =
 * SignalItem token, then the vendor call it uses and a note), '#' starts a comment. An unknown token is skipped here and
 * refused by the host test. Pure.
 */
public final class SignalItems {
    public static final String ASSET = "lumen_signal/items.tsv", MODEL_ASSET = "lumen_signal/model.tsv";

    private SignalItems() {}

    /**
     * The rows of a model out of those of its family: "-item" in {@code model} takes a row away, a row of the same item
     * takes its place, another one comes on top. Either may be null.
     */
    public static String rows(String family, String model) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String tsv : new String[] {family, model}) {
            if (tsv == null) continue;
            for (String line : tsv.split("\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#") || t.startsWith("item\t")) continue;
                String item = t.split("\t", 2)[0].trim();
                if (item.startsWith("-")) out.remove(item.substring(1));
                else out.put(item, t);
            }
        }
        return String.join("\n", out.values());
    }

    public static Set<SignalItem> parse(String tsv) {
        Set<SignalItem> out = EnumSet.noneOf(SignalItem.class);
        if (tsv == null) return out;
        for (String line : tsv.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith("item\t")) continue;
            SignalItem i = SignalItem.of(t.split("\t", 2)[0].trim());
            if (i != null && (i.hal || i.bridge)) out.add(i);
        }
        return out;
    }

    /**
     * What can be read on this model: the model's HAL items the reader has, the model's bridge items (the image
     * ships the bridge, no reader part), plus the Android items.
     */
    public static Set<SignalItem> shown(Set<SignalItem> model, Set<SignalItem> reader) {
        Set<SignalItem> out = EnumSet.noneOf(SignalItem.class);
        for (SignalItem i : SignalItem.values()) {
            if (i.bridge ? model.contains(i) : !i.hal || (model.contains(i) && reader.contains(i))) out.add(i);
        }
        return out;
    }

    /**
     * The receiver's port of each HDMI input: the call column of the hdmi_format row names them, "ports=1:2,2:0" (HDMI 1
     * is MStar port 2). Index = the HDMI input (1..n), value = the MStar port, -1 = unknown (its rows stay hidden).
     */
    public static int[] ports(String tsv) {
        int[] out = new int[PORTS_MAX + 1];
        java.util.Arrays.fill(out, -1);
        if (tsv == null) return out;
        for (String line : tsv.split("\n")) {
            String[] c = line.split("\t");
            if (c.length < 2 || !SignalItem.HDMI_FORMAT.token.equals(c[0].trim())) continue;
            java.util.regex.Matcher m = PORTS.matcher(c[1]);
            if (!m.find()) continue;
            for (String pair : m.group(1).split(",")) {
                String[] kv = pair.split(":");
                int in = Integer.parseInt(kv[0]), mstar = Integer.parseInt(kv[1]);
                if (in >= 1 && in <= PORTS_MAX && mstar >= 0 && mstar <= MSTAR_MAX) out[in] = mstar;
            }
        }
        return out;
    }

    /**
     * The word "costly" in the call column of the hdmi_format row: a dump holds this model's receiver so long that the
     * picture can stall (Z9X HB, 0.4 s), so nobody but a person at the panel has it read on a timer.
     */
    public static boolean costly(String tsv) {
        if (tsv == null) return false;
        for (String line : tsv.split("\n")) {
            String[] c = line.split("\t");
            if (c.length >= 2 && SignalItem.HDMI_FORMAT.token.equals(c[0].trim()) && COSTLY.matcher(c[1]).find()) return true;
        }
        return false;
    }

    /** The MStar port of HDMI {@code input} in {@code ports}, -1 = none. */
    public static int port(int[] ports, int input) {
        return ports == null || input < 1 || input >= ports.length ? -1 : ports[input];
    }

    private static final int PORTS_MAX = 4, MSTAR_MAX = 3;
    private static final java.util.regex.Pattern COSTLY = java.util.regex.Pattern.compile("\\bcostly\\b");
    private static final java.util.regex.Pattern PORTS =
            java.util.regex.Pattern.compile("\\bports=((?:\\d:\\d)(?:,\\d:\\d)*)\\b");
}
