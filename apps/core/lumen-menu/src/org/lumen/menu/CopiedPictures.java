// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What {@link InputCopy} keeps: the switch and every entry, as one text (tab separated lines; values are tokens and numbers). A
 * stored text of an earlier release is read as it was meant then.
 */
final class CopiedPictures {
    /** The text version of the store. */
    static final String VERSION = "inputs 1";

    /**
     * What every release with the switch could share. The professional rows came into the menu of some projectors after it, so a text
     * without {@link #asked} that knows none of them is from a release where the yes was not for them.
     */
    static final Set<FeatureId> FROM_THE_START = Collections.unmodifiableSet(EnumSet.of(FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST,
            FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_AI_CONTRAST,
            FeatureId.PICTURE_SUPER_RES));

    /** One picture mode and signal type: its shared values, what each input took, what Undo gives back. */
    static final class Entry {
        /** The newest version of a value in it. */
        int ver;
        /** The version of the copy Undo belongs to, 0: no copy to undo. */
        int undo;
        final Map<String, String> vals = new LinkedHashMap<>();
        final Map<String, Integer> vers = new LinkedHashMap<>();
        final Map<Integer, Integer> taken = new TreeMap<>();
        /** The values an input had before it took the copy (Undo gives them back). */
        final Map<Integer, Map<String, String>> before = new TreeMap<>();
        /** The values Undo gives back to an input the next time it shows this mode. */
        final Map<Integer, Map<String, String>> back = new TreeMap<>();

        void put(String k, String v) {
            vals.put(k, v);
            vers.put(k, ver);
        }

        int took(int input) {
            Integer t = taken.get(input);
            return t == null ? 0 : t;
        }

        /** The values {@code input} has not taken yet. */
        Map<String, String> need(int input) {
            int t = took(input);
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<String, String> v : vals.entrySet()) {
                Integer at = vers.get(v.getKey());
                if (at != null && at > t) out.put(v.getKey(), v.getValue());
            }
            return out;
        }

        boolean empty() { return vals.isEmpty() && back.isEmpty(); }
    }

    boolean same;
    /** The rows that the yes to the switch was for; null in a text of a release that did not write them down. */
    Set<String> asked;
    final Map<String, Entry> entries = new TreeMap<>();

    /** An input has shared a row that was not in every menu {@link #FROM_THE_START}. */
    boolean knowsProfessional() {
        for (Entry e : entries.values()) {
            for (String k : e.vals.keySet()) if (!FROM_THE_START.contains(FeatureId.of(k.split("@", 2)[0]))) return true;
        }
        return false;
    }

    String text() {
        if (!same && entries.isEmpty()) return "";
        StringBuilder b = new StringBuilder(VERSION).append('\n');
        if (same) b.append("same\n");
        if (same && asked != null) b.append("asked\t").append(String.join("\t", asked)).append('\n');
        for (Map.Entry<String, Entry> me : entries.entrySet()) {
            Entry e = me.getValue();
            b.append("entry\t").append(me.getKey()).append('\t').append(e.ver).append('\t').append(e.undo).append('\n');
            for (Map.Entry<String, String> v : e.vals.entrySet()) {
                b.append("val\t").append(v.getKey()).append('\t').append(e.vers.get(v.getKey())).append('\t')
                        .append(v.getValue()).append('\n');
            }
            for (Map.Entry<Integer, Integer> t : e.taken.entrySet()) {
                b.append("taken\t").append(t.getKey()).append('\t').append(t.getValue()).append('\n');
            }
            values(b, "before", e.before);
            values(b, "back", e.back);
        }
        return b.toString();
    }

    private static void values(StringBuilder b, String tag, Map<Integer, Map<String, String>> m) {
        for (Map.Entry<Integer, Map<String, String>> i : m.entrySet()) {
            if (i.getValue().isEmpty()) b.append(tag).append('\t').append(i.getKey()).append('\n');
            for (Map.Entry<String, String> v : i.getValue().entrySet()) {
                b.append(tag).append('\t').append(i.getKey()).append('\t').append(v.getKey()).append('\t')
                        .append(v.getValue()).append('\n');
            }
        }
    }

    /** The stored text; anything it cannot read gives nothing stored (stock). */
    static CopiedPictures parse(String text) {
        CopiedPictures s = new CopiedPictures();
        if (text == null || text.isEmpty()) return s;
        try {
            String[] lines = text.split("\n");
            if (!VERSION.equals(lines[0])) return new CopiedPictures();
            Entry e = null;
            for (int i = 1; i < lines.length; i++) {
                String[] p = lines[i].split("\t", -1);
                switch (p[0]) {
                    case "same": s.same = true; break;
                    case "asked": s.asked = new LinkedHashSet<>(Arrays.asList(p).subList(1, p.length)); break;
                    case "entry":
                        e = new Entry();
                        e.ver = Integer.parseInt(p[2]);
                        e.undo = Integer.parseInt(p[3]);
                        s.entries.put(p[1], e);
                        break;
                    case "val":
                        e.vals.put(p[1], p[3]);
                        e.vers.put(p[1], Integer.parseInt(p[2]));
                        break;
                    case "taken": e.taken.put(Integer.parseInt(p[1]), Integer.parseInt(p[2])); break;
                    case "before":
                    case "back": {
                        Map<Integer, Map<String, String>> m = "before".equals(p[0]) ? e.before : e.back;
                        Map<String, String> vs = m.computeIfAbsent(Integer.parseInt(p[1]), k -> new LinkedHashMap<>());
                        if (p.length >= 4) vs.put(p[2], p[3]);
                        break;
                    }
                    default: break;
                }
            }
            return s;
        } catch (RuntimeException ex) {
            return new CopiedPictures();
        }
    }
}
