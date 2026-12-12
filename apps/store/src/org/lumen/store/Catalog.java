// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.lumen.control.vcontrol.Json;
import org.lumen.moduleapi.Signers;

/**
 * The Lumen Store catalog (format 1): the modules Lumen publishes and, for each, its
 * builds with the access rules (models, Lumen version codes, Core API, tester serials). Read only after its signature
 * checked (CatalogSig), and strictly: an unknown key, a malformed value or a module build signed by any other key than
 * the Lumen module key refuses the whole catalog ({@link Bad}), so a typo on the server never reaches a projector.
 * Plain Java.
 */
public final class Catalog {
    /**
     * The newest format this Store reads. Format 2 (2026-12-12): every build names the oldest Lumen OS it needs
     * ({@code min_os}, the version as users see it, and {@code min_os_code}, its ro.lumen.version_code) in place of
     * {@code min_lumen_code}; the Store greys a module the unit is too old for and says which version it needs. Format 1
     * stays readable (the catalog older Stores fetch, store/v1).
     */
    public static final int FORMAT = 2;

    /** Slava's levels (2026-12-08): 1 required for the model, 2 optional, 3 additional, 4 tester, 5 developer. */
    public enum Level {
        REQUIRED, OPTIONAL, ADDITIONAL, TESTER, DEVELOPER;

        public String token() { return name().toLowerCase(Locale.ROOT); }

        /** A level only units named by serial see (their builds carry serials). */
        public boolean named() { return this == TESTER || this == DEVELOPER; }
    }

    /** A Store module (an APK signed by the Lumen module key) or a preinstalled Lumen app updated by the Store. */
    public enum Kind { MODULE, APP }

    public static final class Build {
        public final long versionCode;
        public final String versionName, url, sha256, signer;
        public final long size;
        /** Lumen codenames (g0111, kd11cn) or "*" for every model. */
        public final Set<String> models;
        /** Lumen version codes (ro.lumen.version_code), inclusive; 0 = no bound. */
        public final long minLumen, maxLumen;
        /** Format 2: the oldest Lumen OS the build needs, as users read it (1.0.10-beta40); "" in format 1. */
        public final String minOs;
        public final int minCore;
        /** sha256 of "lumen-store:" + serial of the units that see this build; empty = every unit. */
        public final Set<String> serials;

        Build(long versionCode, String versionName, String url, String sha256, long size, String signer, Set<String> models,
                long minLumen, long maxLumen, int minCore, Set<String> serials, String minOs) {
            this.minOs = minOs == null ? "" : minOs;
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
            this.signer = signer;
            this.models = Collections.unmodifiableSet(models);
            this.minLumen = minLumen;
            this.maxLumen = maxLumen;
            this.minCore = minCore;
            this.serials = Collections.unmodifiableSet(serials);
        }
    }

    public static final class Module {
        public final String id, pkg, developer;
        public final Kind kind;
        public final Level level;
        public final boolean preinstalled;
        public final Map<String, String> name, summary;
        public final List<Build> builds;

        Module(String id, String pkg, Kind kind, Level level, boolean preinstalled, String developer,
                Map<String, String> name, Map<String, String> summary, List<Build> builds) {
            this.id = id;
            this.pkg = pkg;
            this.kind = kind;
            this.level = level;
            this.preinstalled = preinstalled;
            this.developer = developer;
            this.name = Collections.unmodifiableMap(name);
            this.summary = Collections.unmodifiableMap(summary);
            this.builds = Collections.unmodifiableList(builds);
        }

        /** The name in {@code lang} ("ru"), else English. */
        public String name(String lang) { return text(name, lang); }

        public String summary(String lang) { return text(summary, lang); }

        private static String text(Map<String, String> m, String lang) {
            String t = lang == null ? null : m.get(lang);
            return t != null ? t : m.getOrDefault("en", "");
        }
    }

    /** A catalog that is not one: where and what. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(String where, String why) {
            super(where + ": " + why);
        }
    }

    public final long serial;
    public final List<Module> modules;

    private Catalog(long serial, List<Module> modules) {
        this.serial = serial;
        this.modules = Collections.unmodifiableList(modules);
    }

    public Module module(String id) {
        for (Module m : modules) if (m.id.equals(id)) return m;
        return null;
    }

    private static final Set<String> TOP = set("format", "serial", "modules");
    private static final Set<String> MODULE = set("id", "package", "kind", "level", "preinstalled", "developer", "name",
            "summary", "builds");
    private static final Set<String> BUILD = set("version_code", "version_name", "url", "sha256", "size", "signer", "models",
            "min_lumen_code", "max_lumen_code", "min_core", "serials");
    private static final Set<String> BUILD_2 = set("version_code", "version_name", "url", "sha256", "size", "signer", "models",
            "min_os", "min_os_code", "max_lumen_code", "min_core", "serials");

    /** The catalog of {@code json}; {@code moduleKey}: the digest every module build must be signed by. */
    public static Catalog parse(String json, String moduleKey) throws Bad {
        Object root;
        try {
            root = Json.parse(json);
        } catch (Json.BadJson e) {
            throw new Bad("catalog", "not JSON: " + e.getMessage());
        }
        Map<String, Object> top = obj(root, "catalog", TOP);
        long format = num(top, "format", "catalog", true);
        if (format != 1 && format != FORMAT) throw new Bad("catalog", "format is not 1 or " + FORMAT);
        long serial = num(top, "serial", "catalog", true);
        if (serial < 1) throw new Bad("catalog", "serial");
        String key = Signers.normalize(moduleKey);
        if (key == null) throw new Bad("catalog", "no module key to check against");
        List<Module> modules = new ArrayList<>();
        Set<String> ids = new HashSet<>(), pkgs = new HashSet<>();
        List<Object> list = list(top.get("modules"), "modules");
        for (int i = 0; i < list.size(); i++) {
            Module m = module(list.get(i), "modules[" + i + "]", key, (int) format);
            if (!ids.add(m.id)) throw new Bad("modules[" + i + "]", "id " + m.id + " twice");
            if (!pkgs.add(m.pkg)) throw new Bad("modules[" + i + "]", "package " + m.pkg + " twice");
            modules.add(m);
        }
        return new Catalog(serial, modules);
    }

    private static Module module(Object o, String at, String moduleKey, int format) throws Bad {
        Map<String, Object> m = obj(o, at, MODULE);
        String id = str(m, "id", at, "[a-z][a-z0-9-]{1,39}");
        String pkg = str(m, "package", at, "[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");
        Kind kind = "module".equals(str(m, "kind", at, "module|app")) ? Kind.MODULE : Kind.APP;
        Level level = Level.valueOf(str(m, "level", at, "required|optional|additional|tester|developer").toUpperCase(Locale.ROOT));
        boolean pre = bool(m, "preinstalled", at);
        String developer = m.containsKey("developer") ? str(m, "developer", at, ".{1,60}") : "Lumen";
        Map<String, String> name = texts(m.get("name"), at + ".name", true);
        Map<String, String> summary = m.containsKey("summary") ? texts(m.get("summary"), at + ".summary", true)
                : new LinkedHashMap<>();
        if (kind == Kind.APP && !pre) throw new Bad(at, "an app is a preinstalled one (the Store installs no new app)");
        List<Build> builds = new ArrayList<>();
        Map<Long, Set<String>> codes = new HashMap<>();
        List<Object> bl = list(m.get("builds"), at + ".builds");
        for (int i = 0; i < bl.size(); i++) {
            String bat = at + ".builds[" + i + "]";
            Build b = build(bl.get(i), bat, format);
            if (kind == Kind.MODULE && !b.signer.equals(moduleKey)) throw new Bad(bat, "not signed by the Lumen module key");
            if (level.named() && b.serials.isEmpty()) throw new Bad(bat, "a " + level.token() + " build names its units");
            Set<String> seen = codes.computeIfAbsent(b.versionCode, k -> new HashSet<>());
            if (!seen.isEmpty() && (seen.contains("*") || b.models.contains("*") || !Collections.disjoint(seen, b.models))) {
                throw new Bad(bat, "version_code " + b.versionCode + " twice for one model");
            }
            seen.addAll(b.models);
            builds.add(b);
        }
        if (builds.isEmpty() && !pre) throw new Bad(at, "no build");
        return new Module(id, pkg, kind, level, pre, developer, name, summary, builds);
    }

    private static Build build(Object o, String at, int format) throws Bad {
        Map<String, Object> b = obj(o, at, format >= 2 ? BUILD_2 : BUILD);
        long vc = num(b, "version_code", at, true);
        if (vc < 1) throw new Bad(at, "version_code");
        String vn = str(b, "version_name", at, "[0-9A-Za-z.+_-]{1,40}");
        String url = str(b, "url", at, "https://[^\\s\"<>]{4,400}");
        String sha = Signers.normalize(str(b, "sha256", at, ".*"));
        if (sha == null) throw new Bad(at, "sha256");
        long size = num(b, "size", at, true);
        if (size < 1) throw new Bad(at, "size");
        String signer = Signers.normalize(str(b, "signer", at, ".*"));
        if (signer == null) throw new Bad(at, "signer");
        Set<String> models = new LinkedHashSet<>();
        for (Object x : list(b.get("models"), at + ".models")) {
            if (!(x instanceof String) || !((String) x).matches("\\*|[a-z][a-z0-9]{1,15}")) throw new Bad(at, "model " + x);
            models.add((String) x);
        }
        if (models.isEmpty()) throw new Bad(at, "no model");
        if (models.contains("*") && models.size() > 1) throw new Bad(at, "* stands alone");
        String minOs = "";
        long min;
        if (format >= 2) {                                   // every build says which Lumen OS it needs
            minOs = str(b, "min_os", at, "[0-9][0-9A-Za-z.+_-]{0,39}");
            min = num(b, "min_os_code", at, true);
            if (min < 1) throw new Bad(at, "min_os_code");
        } else {
            min = b.containsKey("min_lumen_code") ? num(b, "min_lumen_code", at, true) : 0;
        }
        long max = b.containsKey("max_lumen_code") ? num(b, "max_lumen_code", at, true) : 0;
        if (min < 0 || max < 0 || (max != 0 && max < min)) throw new Bad(at, "lumen code range");
        long core = b.containsKey("min_core") ? num(b, "min_core", at, true) : 1;
        if (core < 1 || core > 1000) throw new Bad(at, "min_core");
        Set<String> serials = new LinkedHashSet<>();
        if (b.containsKey("serials")) {
            for (Object x : list(b.get("serials"), at + ".serials")) {
                String s = x instanceof String ? Signers.normalize((String) x) : null;
                if (s == null) throw new Bad(at, "serial hash " + x);
                serials.add(s);
            }
        }
        return new Build(vc, vn, url, sha, size, signer, models, min, max, (int) core, serials, minOs);
    }

    // ---- strict readers
    private static Set<String> set(String... s) {
        return new HashSet<>(java.util.Arrays.asList(s));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> obj(Object o, String at, Set<String> keys) throws Bad {
        if (!(o instanceof Map)) throw new Bad(at, "not an object");
        Map<String, Object> m = (Map<String, Object>) o;
        for (String k : m.keySet()) if (!keys.contains(k)) throw new Bad(at, "unknown key " + k);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o, String at) throws Bad {
        if (!(o instanceof List)) throw new Bad(at, "not a list");
        return (List<Object>) o;
    }

    private static String str(Map<String, Object> m, String k, String at, String re) throws Bad {
        Object v = m.get(k);
        if (!(v instanceof String) || !((String) v).matches(re)) throw new Bad(at, k);
        return (String) v;
    }

    private static long num(Map<String, Object> m, String k, String at, boolean required) throws Bad {
        Object v = m.get(k);
        if (!(v instanceof Json.Num) || !((Json.Num) v).text.matches("-?[0-9]{1,15}")) throw new Bad(at, k);
        return Long.parseLong(((Json.Num) v).text);
    }

    private static boolean bool(Map<String, Object> m, String k, String at) throws Bad {
        Object v = m.get(k);
        if (v == null) return false;
        if (!(v instanceof Boolean)) throw new Bad(at, k);
        return (Boolean) v;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> texts(Object o, String at, boolean needEn) throws Bad {
        if (!(o instanceof Map)) throw new Bad(at, "not an object");
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
            if (!e.getKey().matches("[a-z]{2}(-r[A-Z]{2})?") || !(e.getValue() instanceof String)
                    || ((String) e.getValue()).isEmpty() || ((String) e.getValue()).length() > 400) {
                throw new Bad(at, "text " + e.getKey());
            }
            out.put(e.getKey(), (String) e.getValue());
        }
        if (needEn && !out.containsKey("en")) throw new Bad(at, "no English text");
        return out;
    }
}
