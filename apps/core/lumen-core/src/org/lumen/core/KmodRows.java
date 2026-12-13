// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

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
    static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,54}");
    static final Pattern PROFILE = Pattern.compile("[a-z][a-z0-9]{0,15}");
    static final Pattern ASSET = Pattern.compile("lumen_kmod/[A-Za-z0-9_][A-Za-z0-9_.-]{0,80}\\.ko");
    static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,39}");
    static final Pattern STAGE = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)*:-?[0-9]{1,4}");
    static final int MAX_API = 99;

    /** One built kernel module for one profile. */
    public static final class Row {
        public final String name, profile, asset, sha256;
        /** The hub API major it imports, 0 = no hub. */
        public final int api;
        public final List<String> params, stages;

        Row(String name, String profile, String asset, String sha256, int api, List<String> params, List<String> stages) {
            this.name = name;
            this.profile = profile;
            this.asset = asset;
            this.sha256 = sha256;
            this.api = api;
            this.params = Collections.unmodifiableList(params);
            this.stages = Collections.unmodifiableList(stages);
        }

        @Override public String toString() {
            return "ko " + name + " " + profile + " " + asset + " " + sha256 + (api > 0 ? " api=" + api : "");
        }
    }

    /** A file outside the grammar: nothing of it is used. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(int line, String why) {
            super("line " + line + ": " + why);
        }
    }

    private final List<Row> rows;

    private KmodRows(List<Row> rows) {
        this.rows = Collections.unmodifiableList(rows);
    }

    public static KmodRows none() {
        return new KmodRows(new ArrayList<>());
    }

    public static KmodRows parse(String text) throws Bad {
        List<Row> out = new ArrayList<>();
        if (text == null) return new KmodRows(out);
        Set<String> seen = new HashSet<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int n = i + 1;
            String l = lines[i];
            int hash = l.indexOf('#');
            if (hash >= 0) l = l.substring(0, hash);
            l = l.trim();
            if (l.isEmpty()) continue;
            String[] w = l.split("[ \t]+");
            if (!"ko".equals(w[0])) throw new Bad(n, "not a ko row: " + w[0]);
            if (w.length < 5) throw new Bad(n, "a ko row needs NAME PROFILE ASSET SHA256");
            String name = need(NAME, w[1], n, "name"), profile = need(PROFILE, w[2], n, "profile");
            String asset = need(ASSET, w[3], n, "asset"), sha = need(SHA256, w[4], n, "sha256");
            int api = 0;
            List<String> params = new ArrayList<>(), stages = new ArrayList<>();
            Set<String> opts = new HashSet<>();
            for (int k = 5; k < w.length; k++) {
                int eq = w[k].indexOf('=');
                if (eq <= 0) throw new Bad(n, "not an option: " + w[k]);
                String key = w[k].substring(0, eq), value = w[k].substring(eq + 1);
                if (!opts.add(key)) throw new Bad(n, "option twice: " + key);
                switch (key) {
                    case "api": api = api(value, n); break;
                    case "params": params = list(value, KEY, MAX_PARAMS, n, "parameter"); break;
                    case "stage": stages = list(value, STAGE, MAX_STAGES, n, "stage"); break;
                    default: throw new Bad(n, "unknown option " + key);
                }
            }
            if (!seen.add(name + " " + profile)) throw new Bad(n, name + " twice for " + profile);
            if (!stages.isEmpty() && api == 0) throw new Bad(n, "stages without a hub api");
            if (out.size() >= MAX_ROWS) throw new Bad(n, "more than " + MAX_ROWS + " rows");
            out.add(new Row(name, profile, asset, sha, api, params, stages));
        }
        return new KmodRows(out);
    }

    private static String need(Pattern p, String v, int line, String what) throws Bad {
        if (!p.matcher(v).matches()) throw new Bad(line, "bad " + what + ": " + v);
        return v;
    }

    private static int api(String v, int line) throws Bad {
        if (!v.matches("[1-9][0-9]?")) throw new Bad(line, "bad api: " + v);
        int a = Integer.parseInt(v);
        if (a > MAX_API) throw new Bad(line, "bad api: " + v);
        return a;
    }

    private static List<String> list(String v, Pattern p, int max, int line, String what) throws Bad {
        List<String> out = new ArrayList<>();
        for (String s : v.split(",", -1)) {
            if (!p.matcher(s).matches()) throw new Bad(line, "bad " + what + ": " + s);
            if (out.contains(s)) throw new Bad(line, what + " twice: " + s);
            out.add(s);
        }
        if (out.size() > max) throw new Bad(line, "more than " + max + " " + what + "s");
        return out;
    }

    public List<Row> all() {
        return rows;
    }

    /** The rows for one kernel profile, in the file's order (the order Core loads them in). */
    public List<Row> forProfile(String profile) {
        List<Row> out = new ArrayList<>();
        for (Row r : rows) if (r.profile.equals(profile)) out.add(r);
        return out;
    }
}
