// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The HAL items of one model as data: signal.tsv of the model or its family, in the app as {@link #ASSET}, and where a
 * family shares one table, what the model has otherwise (signal.model.tsv, {@link #MODEL_ASSET}). One row per item (column 1 =
 * SignalItem token, then the vendor call it uses and a note), '#' starts a comment. An unknown token is skipped here and
 * refused by the host test. Pure.
 */
public final class SignalItems {
    public static final String ASSET = "lumen_signal/items.tsv", MODEL_ASSET = "lumen_signal/model.tsv";

    private static final int PORTS_MAX = 4, MSTAR_MAX = 3;
    private static final Pattern COSTLY = Pattern.compile("\\bcostly\\b");
    private static final Pattern PORTS = Pattern.compile("\\bports=((?:\\d:\\d)(?:,\\d:\\d)*)\\b");

    private SignalItems() {}

    /** The rows of a table of items (this one, and sensors.tsv of lumen-sensors) without its comments and its header; null has none. */
    private static Stream<String> lines(String tsv) {
        return tsv == null ? Stream.empty()
                : tsv.lines().map(String::trim).filter(l -> !l.isEmpty() && !l.startsWith("#") && !l.startsWith("item\t"));
    }

    private static String token(String line) { return line.split("\t", 2)[0].trim(); }

    /** The items a table of items names, in its order. */
    public static List<String> tokens(String tsv) { return lines(tsv).map(SignalItems::token).toList(); }

    /**
     * The rows of a model out of those of its family: "-item" in {@code model} takes a row away, a row of the same item
     * takes its place, another one comes on top. Either may be null.
     */
    public static String rows(String family, String model) {
        Map<String, String> out = new LinkedHashMap<>();
        Stream.concat(lines(family), lines(model)).forEach(line -> {
            String item = token(line);
            if (item.startsWith("-")) out.remove(item.substring(1));
            else out.put(item, line);
        });
        return String.join("\n", out.values());
    }

    public static Set<SignalItem> parse(String tsv) {
        Set<SignalItem> out = EnumSet.noneOf(SignalItem.class);
        tokens(tsv).stream().map(SignalItem::of).filter(i -> i != null && i.by != SignalItem.By.ANDROID).forEach(out::add);
        return out;
    }

    /**
     * What can be read on this model: the model's HAL items the reader has, the model's bridge items (the image
     * ships the bridge, no reader part), plus the Android items.
     */
    public static Set<SignalItem> shown(Set<SignalItem> model, Set<SignalItem> reader) {
        Set<SignalItem> out = EnumSet.allOf(SignalItem.class);
        out.removeIf(i -> switch (i.by) {
            case HAL -> !model.contains(i) || !reader.contains(i);
            case BRIDGE -> !model.contains(i);
            case ANDROID -> false;
        });
        return out;
    }

    /** The call column of the hdmi_format row, "" without one. */
    private static String receiver(String tsv) {
        return lines(tsv).filter(l -> SignalItem.HDMI_FORMAT.token.equals(token(l))).map(l -> l.split("\t"))
                .filter(c -> c.length > 1).map(c -> c[1]).findFirst().orElse("");
    }

    /**
     * The receiver's port of each HDMI input: the call column of the hdmi_format row names them, "ports=1:2,2:0" (HDMI 1
     * is MStar port 2). Index = the HDMI input (1..n), value = the MStar port, -1 = unknown (its rows stay hidden).
     */
    public static int[] ports(String tsv) {
        int[] out = new int[PORTS_MAX + 1];
        Arrays.fill(out, -1);
        Matcher m = PORTS.matcher(receiver(tsv));
        if (!m.find()) return out;
        for (String pair : m.group(1).split(",")) {
            int in = Character.digit(pair.charAt(0), 10), mstar = Character.digit(pair.charAt(2), 10);
            if (in >= 1 && in <= PORTS_MAX && mstar <= MSTAR_MAX) out[in] = mstar;
        }
        return out;
    }

    /**
     * The word "costly" in the call column of the hdmi_format row: a dump holds this model's receiver so long that the
     * picture can stall (0.4 s), so nobody but a person at the panel has it read on a timer.
     */
    public static boolean costly(String tsv) { return COSTLY.matcher(receiver(tsv)).find(); }

    /** The MStar port of HDMI {@code input} in {@code ports}, -1 = none. */
    public static int port(int[] ports, int input) {
        return input < 1 || input >= ports.length ? -1 : ports[input];
    }
}
