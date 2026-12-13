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
import org.lumen.moduleapi.ModuleRows;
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
    public static final int FORMAT = 3;

    /**
     * Format 3 (2026-12-13: Lumen Core updates through the Store) adds the kind {@code core}: the image's Lumen Core
     * app, one build per platform key, each build saying which Core API it answers ({@code core_api}) and which
     * permissions it requests ({@code permissions}, checked against the image's Core before it is staged). Stores that
     * read format 2 refuse an unknown kind, so format 3 lives at its own address (store/v3).
     */
    public static final int FORMAT_CORE = 3;

    /**
     * Format 3 also carries the Store's showcase (owner pick 2026-12-13): a module may name its {@code category} (the
     * tab it sits under, {@link Category}; without one a module goes under Other, Lumen's apps and Core under System),
     * its tile's glyph ({@code icon}, a lumen-icons name) and a build the changes it brings ({@code changes}, texts per
     * language, one change per line). Format 2 Stores refuse an unknown key, so these keys too live only at store/v3.
     */
    public static final int FORMAT_SHELF = 3;

    /*
     * Format 3 also carries the module's own look in the showcase (2026-12-13): a build may name its art (a small
     * PNG of how the module works, served next to the catalog and checked by sha256 and size like the APK; the catalog's
     * signature covers both) and its rows (the APK's own rows.tsv, ModuleRows, so the menu row preview shows the row's
     * real control before the module is installed). Neither is required: without them the Store leaves the art out and
     * previews the row by the module's name. Format 2 refuses both keys (BUILD_2).
     */

    /** The largest art file and picture a catalog may name (a passport-wide scheme at 2x: 1152 x 384). */
    public static final int ART_MAX_BYTES = 256 * 1024, ART_MAX_W = 2048, ART_MAX_H = 1024;

    /** The longest rows text a build may carry (the APK's rows.tsv; ModulePackage reads at most 64 KiB of it). */
    public static final int ROWS_MAX = 8192;

    /** A build's art: a PNG file the Store fetches, checks and draws (format 3). */
    public static final class Art {
        public final String url, sha256;
        public final long size;

        Art(String url, String sha256, long size) {
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
        }

        /**
         * Null when {@code data} is this art: exactly {@link #size} bytes, its sha256 and a PNG whose picture is at most
         * {@link #ART_MAX_W} x {@link #ART_MAX_H}; else what is wrong. The Store draws nothing that fails.
         */
        public String problem(byte[] data) {
            if (data == null || data.length != size) return "size " + (data == null ? -1 : data.length) + ", not " + size;
            if (!sha256.equals(Signers.sha256Hex(data))) return "sha256";
            return png(data);
        }

        private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

        /** Null for a PNG of an allowed picture size (its signature and IHDR), else why not (kt store-catalog row too). */
        public static String png(byte[] d) {
            if (d.length < 24) return "not a PNG";
            for (int i = 0; i < PNG.length; i++) if (d[i] != PNG[i]) return "not a PNG";
            long w = u32(d, 16), h = u32(d, 20);
            if (w < 1 || h < 1 || w > ART_MAX_W || h > ART_MAX_H) return "picture " + w + "x" + h;
            return null;
        }

        private static long u32(byte[] d, int at) {
            return ((d[at] & 0xffL) << 24) | ((d[at + 1] & 0xffL) << 16) | ((d[at + 2] & 0xffL) << 8) | (d[at + 3] & 0xffL);
        }
    }

    /** The tab of the Store a module sits under: the part of the projector it works on. */
    public enum Category {
        PICTURE, SOUND, STEREO, CONTROL, SYSTEM, OTHER;

        /** The catalog's token ("3d" for STEREO). */
        public String token() { return this == STEREO ? "3d" : name().toLowerCase(Locale.ROOT); }

        /** Every token a catalog may name. */
        static final String TOKENS = "picture|sound|3d|control|system|other";

        static Category parse(String token) {
            for (Category c : values()) if (c.token().equals(token)) return c;
            throw new IllegalArgumentException(token);
        }

        /** The category of an entry that names none: a module under Other, Lumen's own apps and Core under System. */
        public static Category byDefault(Kind kind) { return kind == Kind.MODULE ? OTHER : SYSTEM; }
    }

    /** Slava's levels (2026-12-08): 1 required for the model, 2 optional, 3 additional, 4 tester, 5 developer. */
    public enum Level {
        REQUIRED, OPTIONAL, ADDITIONAL, TESTER, DEVELOPER;

        public String token() { return name().toLowerCase(Locale.ROOT); }

        /** A level only units named by serial see (their builds carry serials). */
        public boolean named() { return this == TESTER || this == DEVELOPER; }
    }

    /**
     * A Store module (an APK signed by the Lumen module key), a preinstalled Lumen app updated by the Store, or Lumen
     * Core itself (format 3): the image's projector app, updated in place as a staged install that takes effect at the
     * next restart, rolled back by the image's watchdog when it does not come up healthy.
     */
    public enum Kind { MODULE, APP, CORE;

        public String token() { return name().toLowerCase(Locale.ROOT); }
    }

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
        /** Kind core: the Core API level the build answers (CoreProtocol.API of its source); 0 for other kinds. */
        public final int coreApi;
        /** Kind core: every permission the APK requests (its uses-permission rows); empty for other kinds. */
        public final Set<String> permissions;
        /** Format 3: what the build changes, one change per line, per language ("en" first); empty when not named. */
        public final Map<String, String> changes;
        /** Format 3: the build's art, or null. */
        public final Art art;
        /** Format 3: the build's menu rows (its APK's rows.tsv); none when the catalog names none. */
        public final ModuleRows rows;

        Build(long versionCode, String versionName, String url, String sha256, long size, String signer, Set<String> models,
                long minLumen, long maxLumen, int minCore, Set<String> serials, String minOs) {
            this(versionCode, versionName, url, sha256, size, signer, models, minLumen, maxLumen, minCore, serials, minOs, 0,
                    Collections.emptySet(), Collections.emptyMap());
        }

        Build(long versionCode, String versionName, String url, String sha256, long size, String signer, Set<String> models,
                long minLumen, long maxLumen, int minCore, Set<String> serials, String minOs, int coreApi,
                Set<String> permissions, Map<String, String> changes) {
            this(versionCode, versionName, url, sha256, size, signer, models, minLumen, maxLumen, minCore, serials, minOs, coreApi,
                    permissions, changes, null, ModuleRows.none());
        }

        Build(long versionCode, String versionName, String url, String sha256, long size, String signer, Set<String> models,
                long minLumen, long maxLumen, int minCore, Set<String> serials, String minOs, int coreApi,
                Set<String> permissions, Map<String, String> changes, Art art, ModuleRows rows) {
            this.art = art;
            this.rows = rows;
            this.coreApi = coreApi;
            this.permissions = Collections.unmodifiableSet(new java.util.TreeSet<>(permissions));
            this.changes = Collections.unmodifiableMap(new LinkedHashMap<>(changes));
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

        /** The changes in {@code lang}, else English, one per line; empty when the build names none. */
        public List<String> changes(String lang) {
            List<String> out = new ArrayList<>();
            for (String line : Module.text(changes, lang).split("\n")) if (!line.trim().isEmpty()) out.add(line.trim());
            return out;
        }
    }

    public static final class Module {
        public final String id, pkg, developer;
        public final Kind kind;
        public final Level level;
        public final boolean preinstalled;
        public final Map<String, String> name, summary;
        public final List<Build> builds;
        /** Format 3: the tab of the Store it sits under; {@link Category#byDefault} when the catalog names none. */
        public final Category category;
        /** Format 3: the lumen-icons glyph of its tile ("black_frame"); "" when not named (the category's glyph). */
        public final String icon;

        Module(String id, String pkg, Kind kind, Level level, boolean preinstalled, String developer,
                Map<String, String> name, Map<String, String> summary, List<Build> builds) {
            this(id, pkg, kind, level, preinstalled, developer, name, summary, builds, Category.byDefault(kind), "");
        }

        Module(String id, String pkg, Kind kind, Level level, boolean preinstalled, String developer,
                Map<String, String> name, Map<String, String> summary, List<Build> builds, Category category, String icon) {
            this.category = category == null ? Category.byDefault(kind) : category;
            this.icon = icon == null ? "" : icon;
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

        /**
         * The art the Store shows for {@code b} (the build it describes): that build's own, else the art of the first
         * build that carries one (the art of an installed version the catalog no longer offers); null when none has.
         */
        public Art art(Build b) {
            if (b != null && b.art != null) return b.art;
            for (Build x : builds) if (x.art != null) return x.art;
            return null;
        }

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
            "summary", "builds", "category", "icon");
    private static final Set<String> BUILD = set("version_code", "version_name", "url", "sha256", "size", "signer", "models",
            "min_lumen_code", "max_lumen_code", "min_core", "serials");
    private static final Set<String> BUILD_2 = set("version_code", "version_name", "url", "sha256", "size", "signer", "models",
            "min_os", "min_os_code", "max_lumen_code", "min_core", "serials");
    /**
     * Format 3: a core build also names its Core API and its permissions (only a core build carries them); any build
     * may name its changes.
     */
    private static final Set<String> BUILD_3 = set("version_code", "version_name", "url", "sha256", "size", "signer", "models",
            "min_os", "min_os_code", "max_lumen_code", "min_core", "serials", "core_api", "permissions", "changes", "art", "rows");
    private static final Set<String> ART = set("url", "sha256", "size");
    /** A permission name as a manifest writes it (android.permission.DUMP, org.lumen.permission.CORE). */
    static final String PERMISSION = "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+";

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
        if (format < 1 || format > FORMAT) throw new Bad("catalog", "format is not 1 to " + FORMAT);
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
        String kindToken = str(m, "kind", at, format >= FORMAT_CORE ? "module|app|core" : "module|app");
        Kind kind = Kind.valueOf(kindToken.toUpperCase(Locale.ROOT));
        Level level = Level.valueOf(str(m, "level", at, "required|optional|additional|tester|developer").toUpperCase(Locale.ROOT));
        boolean pre = bool(m, "preinstalled", at);
        String developer = m.containsKey("developer") ? str(m, "developer", at, ".{1,60}") : "Lumen";
        Map<String, String> name = texts(m.get("name"), at + ".name", true);
        Map<String, String> summary = m.containsKey("summary") ? texts(m.get("summary"), at + ".summary", true)
                : new LinkedHashMap<>();
        if (kind == Kind.APP && !pre) throw new Bad(at, "an app is a preinstalled one (the Store installs no new app)");
        if (kind == Kind.CORE && !pre) throw new Bad(at, "Core is the image's own app (the Store only updates it)");
        if (kind == Kind.CORE && level != Level.REQUIRED) throw new Bad(at, "Core is required on every unit it names");
        List<Build> builds = new ArrayList<>();
        Map<Long, Set<String>> codes = new HashMap<>();
        List<Object> bl = list(m.get("builds"), at + ".builds");
        for (int i = 0; i < bl.size(); i++) {
            String bat = at + ".builds[" + i + "]";
            Build b = build(bl.get(i), bat, format, kind);
            if (kind == Kind.MODULE && !b.signer.equals(moduleKey)) throw new Bad(bat, "not signed by the Lumen module key");
            if (kind == Kind.CORE && b.signer.equals(moduleKey)) throw new Bad(bat, "Core is signed by its models' platform key");
            if (level.named() && b.serials.isEmpty()) throw new Bad(bat, "a " + level.token() + " build names its units");
            Set<String> seen = codes.computeIfAbsent(b.versionCode, k -> new HashSet<>());
            if (!seen.isEmpty() && (seen.contains("*") || b.models.contains("*") || !Collections.disjoint(seen, b.models))) {
                throw new Bad(bat, "version_code " + b.versionCode + " twice for one model");
            }
            seen.addAll(b.models);
            builds.add(b);
        }
        if (builds.isEmpty() && !pre) throw new Bad(at, "no build");
        Category category = Category.byDefault(kind);
        if (m.containsKey("category")) {                     // the Store's tab (format 3; earlier Stores refuse the key)
            if (format < FORMAT_SHELF) throw new Bad(at, "category is a format " + FORMAT_SHELF + " key");
            category = Category.parse(str(m, "category", at, Category.TOKENS));
        }
        String icon = "";
        if (m.containsKey("icon")) {                         // its tile's glyph, a lumen-icons name (format 3)
            if (format < FORMAT_SHELF) throw new Bad(at, "icon is a format " + FORMAT_SHELF + " key");
            icon = str(m, "icon", at, ICON);
        }
        return new Module(id, pkg, kind, level, pre, developer, name, summary, builds, category, icon);
    }

    /** A lumen-icons name (tools/icons/icons.tsv); a Store without that glyph shows the category's. */
    static final String ICON = "[a-z0-9][a-z0-9_]{0,39}";

    private static Build build(Object o, String at, int format, Kind kind) throws Bad {
        Map<String, Object> b = obj(o, at, format >= FORMAT_CORE ? BUILD_3 : format >= 2 ? BUILD_2 : BUILD);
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
        int coreApi = 0;
        Set<String> permissions = new LinkedHashSet<>();
        if (kind == Kind.CORE) {                             // a Core build: the API it answers, what it asks of Android
            coreApi = (int) num(b, "core_api", at, true);
            if (coreApi < 1 || coreApi > 1000) throw new Bad(at, "core_api");
            for (Object x : list(b.get("permissions"), at + ".permissions")) {
                if (!(x instanceof String) || !((String) x).matches(PERMISSION) || ((String) x).length() > 200) {
                    throw new Bad(at, "permission " + x);
                }
                if (!permissions.add((String) x)) throw new Bad(at, "permission " + x + " twice");
            }
        } else if (b.containsKey("core_api") || b.containsKey("permissions")) {
            throw new Bad(at, "core_api and permissions belong to a core build");
        }
        Map<String, String> changes = b.containsKey("changes") ? texts(b.get("changes"), at + ".changes", true)
                : new LinkedHashMap<>();
        Art art = b.containsKey("art") ? art(b.get("art"), at + ".art") : null;
        ModuleRows rows = ModuleRows.none();
        if (b.containsKey("rows")) {                         // the APK's rows.tsv, by the menu's own grammar
            String text = str(b, "rows", at, "(?s).{1," + ROWS_MAX + "}");
            try {
                rows = ModuleRows.parse(text);
            } catch (ModuleRows.Bad e) {
                throw new Bad(at + ".rows", e.getMessage());
            }
        }
        return new Build(vc, vn, url, sha, size, signer, models, min, max, (int) core, serials, minOs, coreApi, permissions,
                changes, art, rows);
    }

    /** A build's art: an https PNG of at most {@link #ART_MAX_BYTES}, its sha256. */
    private static Art art(Object o, String at) throws Bad {
        Map<String, Object> a = obj(o, at, ART);
        String url = str(a, "url", at, "https://[^\\s\"<>]{4,400}");
        String sha = Signers.normalize(str(a, "sha256", at, ".*"));
        if (sha == null) throw new Bad(at, "sha256");
        long size = num(a, "size", at, true);
        if (size < 1 || size > ART_MAX_BYTES) throw new Bad(at, "size");
        return new Art(url, sha, size);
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
