// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.lumen.moduleapi.Line;

/**
 * The kernel modules a Store module brings: its APK asset {@code assets/lumen_kmod/kmod.rows} (CoreProtocol.KMOD_ASSET),
 * read by Core's capability kmod ({@link KernelModules}). One line per built kernel module and kernel profile
 * (the vendor layer's kprofiles.tsv names the profiles), words separated by blanks, '#' starts a comment:
 * <pre>
 * ko NAME PROFILE ASSET SHA256 [api=N] [params=KEY,KEY] [stage=STAGE:PRIORITY,...]
 * </pre>
 * NAME the kernel module's own name (its .modinfo name, /proc/modules); PROFILE the kernel ABI it was built and
 * checked for (k192, k167, ...); ASSET its file under assets/lumen_kmod/; SHA256 of that file; api = the Lumen port hub's
 * API major it imports (absent: it needs no hub); params = the parameters (/sys/module/NAME/parameters/KEY) the module
 * may ask Core to set; stage = the hub stages it registers for and their priority (shown before a load; the hub orders
 * by the priority the module itself declares). Fail-closed: any word outside the grammar refuses the whole file
 * ({@link Bad}), so a module with a bad file loads nothing. Plain Java.
 */
public final class KmodRows {
    /** At most this many rows, parameters per row, stages per row. */
    static final int MAX_ROWS = 32, MAX_PARAMS = 8, MAX_STAGES = 8;
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,54}");
    private static final Pattern PROFILE = Pattern.compile("[a-z][a-z0-9]{0,15}");
    private static final Pattern ASSET = Pattern.compile("lumen_kmod/[A-Za-z0-9_][A-Za-z0-9_.-]{0,80}\\.ko");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern API = Pattern.compile("[1-9][0-9]?");
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,39}");
    private static final Pattern STAGE = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)*:-?[0-9]{1,4}");

    private KmodRows() {}

    /** One built kernel module for one profile. {@code api}: the hub API major it imports, 0 = no hub. */
    public record Row(String name, String profile, String asset, String sha256, int api, List<String> params, List<String> stages) { }

    /** A file outside the grammar: nothing of it is used. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(Line line, String why) {
            super("line " + line.number() + ": " + why);
        }
    }

    /** The rows in the file's order (the order Core loads them in), none of null. */
    public static List<Row> parse(String text) throws Bad {
        List<Row> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Line l : Line.of(text)) {
            Row r = row(l);
            if (!seen.add(r.name() + " " + r.profile())) throw new Bad(l, r.name() + " twice for " + r.profile());
            if (rows.size() >= MAX_ROWS) throw new Bad(l, "more than " + MAX_ROWS + " rows");
            rows.add(r);
        }
        return Collections.unmodifiableList(rows);
    }

    private static Row row(Line l) throws Bad {
        String[] w = l.words();
        if (!"ko".equals(w[0])) throw new Bad(l, "not a ko row: " + w[0]);
        if (w.length < 5) throw new Bad(l, "a ko row needs NAME PROFILE ASSET SHA256");
        String name = need(NAME, w[1], l, "name"), profile = need(PROFILE, w[2], l, "profile");
        String asset = need(ASSET, w[3], l, "asset"), sha = need(SHA256, w[4], l, "sha256");
        int api = 0;
        List<String> params = List.of(), stages = List.of();
        Set<String> seen = new HashSet<>();
        for (String word : l.after(5)) {
            String[] option = word.split("=", 2);
            if (option.length != 2) throw new Bad(l, "not an option: " + word);
            if (!seen.add(option[0])) throw new Bad(l, "option twice: " + option[0]);
            switch (option[0]) {
                case "api" -> api = Integer.parseInt(need(API, option[1], l, "api"));
                case "params" -> params = list(option[1], KEY, MAX_PARAMS, l, "parameter");
                case "stage" -> stages = list(option[1], STAGE, MAX_STAGES, l, "stage");
                default -> throw new Bad(l, "unknown option " + option[0]);
            }
        }
        if (!stages.isEmpty() && api == 0) throw new Bad(l, "stages without a hub api");
        return new Row(name, profile, asset, sha, api, params, stages);
    }

    private static String need(Pattern p, String v, Line l, String what) throws Bad {
        if (!p.matcher(v).matches()) throw new Bad(l, "bad " + what + ": " + v);
        return v;
    }

    private static List<String> list(String v, Pattern p, int max, Line l, String what) throws Bad {
        List<String> out = List.of(v.split(",", -1));
        for (String s : out) need(p, s, l, what);
        if (new HashSet<>(out).size() < out.size()) throw new Bad(l, "a " + what + " twice: " + v);
        if (out.size() > max) throw new Bad(l, "more than " + max + " " + what + "s");
        return out;
    }
}
