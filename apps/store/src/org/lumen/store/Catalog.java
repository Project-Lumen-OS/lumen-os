// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.ToNumberPolicy;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.lumen.moduleapi.ModuleRows;
import org.lumen.moduleapi.Signers;

/**
 * The catalog of Lumen Store: the entries that Lumen publishes and, for each, its builds with the rules of who may have them (models, Lumen OS, Core API, ABI, named units).
 * It is read only after its signature was checked (CatalogSig), and strictly: an unknown key, a malformed value or a build signed by the wrong key refuses the whole catalog
 * ({@link Bad}), so a typo on the server never reaches a projector. Each field has its key and its rule at one place, in the constructor of its class. Plain Java.
 *
 * <p>Two formats are served. Format 4 (store/v4) is the one that this Store loads. Format 3 (store/v3) is for the Stores of the images that carry the apps of Lumen in their
 * system. They refuse a key that they do not know, so what format 4 added must not stand in a catalog of format 3: an app that the Store installs, {@code access}, {@code abis}
 * and {@code units}. This class reads format 3 because the draft of both catalogs is checked with it before somebody signs them (Offers of lumen-modules).
 */
public final class Catalog {
    public static final int FORMAT = 4, FORMAT_OF_OLDER_STORES = 3;

    /** It reads a whole number as a Long. */
    private static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();

    private static final Set<String> TOP = Set.of("format", "serial", "modules");
    private static final Set<String> MODULE_3 = Set.of("id", "package", "kind", "level", "preinstalled", "developer", "name", "summary", "builds", "category", "icon");
    private static final Set<String> MODULE = with(MODULE_3, "access");
    private static final Set<String> BUILD_3 = Set.of("version_code", "version_name", "url", "sha256", "size", "signer", "models", "min_os", "min_os_code", "max_lumen_code",
            "min_core", "core_api", "permissions", "changes", "art", "rows");
    private static final Set<String> BUILD = with(BUILD_3, "abis", "units");
    private static final Set<String> ART = Set.of("url", "sha256", "size");

    private static final String URL = "https://[^\\s\"<>]{4,400}";
    /** The ABIs a build may name (Android's names, Build.SUPPORTED_ABIS). */
    private static final String ABI = "arm64-v8a|armeabi-v7a|armeabi|x86_64|x86";
    /** A permission as a manifest writes it (android.permission.DUMP, org.lumen.permission.CORE), at most 200 characters. */
    private static final String PERMISSION = "(?=.{1,200}$)[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+";
    /** The UnitId of a projector (lumen-privacy UnitId.of: 4 lower-case hex digits). */
    public static final String UNIT_ID = "[0-9a-f]{4}";
    /** A lumen-icons name (apps/core/lumen-icons); a Store without that glyph shows the category's. */
    static final String ICON = "[a-z0-9][a-z0-9_]{0,39}";

    /** The largest art file and picture a catalog may name (a passport-wide scheme at 2x: 1152 x 384). */
    public static final int ART_MAX_BYTES = 256 * 1024, ART_MAX_W = 2048, ART_MAX_H = 1024;

    /** The longest rows text a build may carry (the APK's rows.tsv; ModulePackage reads at most 64 KiB of it). */
    public static final int ROWS_MAX = 8192;

    /**
     * The path of the download endpoint of entitled builds (Entitlement):
     * an entitled build's URL is {@code .../entitled/<id>/<file>.apk}, a free build's never names it.
     */
    public static final String ENTITLED_PATH = "/entitled/";

    /** A build's art: a small PNG of how the module works. The Store fetches, checks and draws it before the module is installed. */
    public static final class Art {
        private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

        public final String url, sha256;
        public final long size;

        private Art(Fields a) throws Bad {
            url = a.text("url", URL);
            sha256 = a.digest("sha256");
            size = a.number("size", 1, ART_MAX_BYTES);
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

        /** Null for a PNG of an allowed picture size (its signature and IHDR), else why not (checkLumenOs of lumen-modules asks it of every picture before it is published). */
        public static String png(byte[] d) {
            if (d.length < PNG.length + 8 || !Arrays.equals(d, 0, PNG.length, PNG, 0, PNG.length)) return "not a PNG";
            ByteBuffer size = ByteBuffer.wrap(d, PNG.length, 8);
            long w = Integer.toUnsignedLong(size.getInt()), h = Integer.toUnsignedLong(size.getInt());
            return w < 1 || h < 1 || w > ART_MAX_W || h > ART_MAX_H ? "picture " + w + "x" + h : null;
        }
    }

    /** The tab of the Store an entry sits under: the apps the Store installs, or the part of the projector a module works on. */
    public enum Category {
        APPS, PICTURE, SOUND, STEREO, CONTROL, SYSTEM, OTHER;

        /** The catalog's token ("3d" for STEREO). */
        public String token() { return this == STEREO ? "3d" : name().toLowerCase(Locale.ROOT); }

        /** The category of an entry that names none: a module under Other, an app that the Store installs under Apps, an app of the image and Core under System. */
        static Category byDefault(Kind kind, boolean preinstalled) {
            return switch (kind) {
                case MODULE -> OTHER;
                case APP -> preinstalled ? SYSTEM : APPS;
                case CORE -> SYSTEM;
            };
        }
    }

    /**
     * The terms an entry is offered on: FREE to every unit its builds name (the default), or
     * ENTITLED, only to a unit that holds a valid entitlement for it (Entitlement: a token signed by the Lumen module key naming the entry, the unit and an expiry). An
     * entitled entry never carries a kernel part: every kernel module Lumen ships is GPL-2.0 and public (the Store refuses an
     * entitled APK that carries one, Entitlement.kernelPart).
     */
    public enum Terms {
        FREE, ENTITLED;

        public String token() { return name().toLowerCase(Locale.ROOT); }
    }

    /** The levels: 1 required for the model, 2 optional, 3 additional, 4 tester, 5 developer. */
    public enum Level {
        REQUIRED, OPTIONAL, ADDITIONAL, TESTER, DEVELOPER;

        public String token() { return name().toLowerCase(Locale.ROOT); }

        /** A level only the units a build names see (its {@code units}). */
        public boolean named() { return this == TESTER || this == DEVELOPER; }
    }

    /**
     * A Store module (an APK signed by the Lumen module key), a Lumen app (one the image carries, updated
     * by the Store, or one the Store installs, {@link Module#installable}), or Lumen Core itself:
     * the image's projector app, updated in place as a staged install that takes effect at the next restart, rolled back
     * by the image's watchdog when it does not come up healthy.
     */
    public enum Kind {
        MODULE, APP, CORE;

        public String token() { return name().toLowerCase(Locale.ROOT); }
    }

    public static final class Build {
        public final long versionCode;
        public final String versionName, url, sha256, signer;
        public final long size;
        /** Lumen codenames (g0111, kd11cn) or "*" for every model. */
        public final Set<String> models;
        /** The oldest Lumen OS the build needs, as users read it (1.0.10-beta40). A module that the unit is too old for is grey and says it. */
        public final String minOs;
        /** Lumen version codes (ro.lumen.version_code), inclusive: that of {@link #minOs}, and the newest, 0 = no bound. */
        public final long minLumen, maxLumen;
        public final int minCore;
        /**
         * The UnitIds of the units that see this build, empty: every unit (lumen-privacy UnitId, docs/privacy/UNIT_ID.md: 4 hex
         * digits, 16 bits of a slow hash of the serial, so a name stands for thousands of serials and gives none back;
         * another unit with the same 4 digits sees the build too).
         */
        public final Set<String> units;
        /** The ABIs the build's native code is for; the unit must run one of them. Empty: no native code, or every ABI. */
        public final Set<String> abis;
        /** What the build changes, one change per line, per language ("en" first); empty when not named. */
        public final Map<String, String> changes;
        /** The build's art, or null: the Store leaves it out. */
        public final Art art;
        /** The build's menu rows (its APK's rows.tsv), so that the preview shows the real control before the install; none: it shows the row by the module's name. */
        public final ModuleRows rows;
        /** Kind core: the Core API level the build answers (CoreProtocol.API of its source); 0 for other kinds. */
        public final int coreApi;
        /** Kind core: every permission the APK requests (its uses-permission rows), checked against the image's Core before it is staged; empty for other kinds. */
        public final Set<String> permissions;

        private Build(Fields b, Kind kind) throws Bad {
            versionCode = b.number("version_code", 1, Fields.MOST);
            versionName = b.text("version_name", "[0-9A-Za-z.+_-]{1,40}");
            url = b.text("url", URL);
            sha256 = b.digest("sha256");
            size = b.number("size", 1, Fields.MOST);
            signer = b.digest("signer");
            models = inOrder(b.texts("models", "\\*|[a-z][a-z0-9]{1,15}"));
            minOs = b.text("min_os", "[0-9][0-9A-Za-z.+_-]{0,39}");
            minLumen = b.number("min_os_code", 1, Fields.MOST);
            maxLumen = b.has("max_lumen_code") ? b.number("max_lumen_code", 0, Fields.MOST) : 0;
            minCore = b.has("min_core") ? (int) b.number("min_core", 1, 1000) : 1;
            units = b.has("units") ? b.distinct("units", UNIT_ID) : Collections.emptySet();
            abis = b.has("abis") ? b.distinct("abis", ABI) : Collections.emptySet();
            changes = b.has("changes") ? b.translations("changes") : Collections.emptyMap();
            art = b.has("art") ? new Art(b.object("art", ART)) : null;
            rows = b.has("rows") ? b.rows("rows") : ModuleRows.none();
            boolean core = kind == Kind.CORE;
            coreApi = core ? (int) b.number("core_api", 1, 1000) : 0;
            permissions = core ? b.distinct("permissions", PERMISSION) : Collections.emptySet();

            refuse(!core && (b.has("core_api") || b.has("permissions")), b.at, "core_api and permissions belong to a core build");
            refuse(models.isEmpty(), b.at, "no model");
            refuse(models.contains("*") && models.size() > 1, b.at, "* stands alone");
            refuse(maxLumen != 0 && maxLumen < minLumen, b.at, "lumen code range");
            refuse(b.has("units") && units.isEmpty(), b.at, "units names no unit");
            refuse(b.has("abis") && abis.isEmpty(), b.at, "abis names no ABI");
        }

        /** Some unit could take either of the two: they share a model, and no ABI keeps them apart. */
        private boolean meets(Build other) {
            boolean model = models.contains("*") || other.models.contains("*") || !Collections.disjoint(models, other.models);
            boolean perAbi = !abis.isEmpty() && !other.abis.isEmpty() && Collections.disjoint(abis, other.abis);
            return model && !perAbi;
        }

        /** The name of its file on the server, the one that it has on a USB stick too. */
        public String file() { return url.substring(url.lastIndexOf('/') + 1); }

        /** The changes in {@code lang}, else English, one per line; empty when the build names none. */
        public List<String> changes(String lang) {
            return Module.text(changes, lang).lines().map(String::trim).filter(line -> !line.isEmpty()).toList();
        }
    }

    public static final class Module {
        public final String id, pkg, developer;
        public final Kind kind;
        public final Level level;
        public final boolean preinstalled;
        public final Map<String, String> name, summary;
        public final List<Build> builds;
        /** The tab of the Store it sits under. */
        public final Category category;
        /** The lumen-icons glyph of its tile ("black_frame"); "" when not named (the category's glyph). */
        public final String icon;
        public final Terms access;

        private Module(Fields m, String moduleKey, int format) throws Bad {
            id = m.text("id", "[a-z][a-z0-9-]{1,39}");
            pkg = m.text("package", "[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");
            kind = m.token("kind", Kind.values(), Kind::token);
            level = m.token("level", Level.values(), Level::token);
            preinstalled = m.flag("preinstalled");
            developer = m.has("developer") ? m.text("developer", ".{1,60}") : "Lumen";
            name = m.translations("name");
            summary = m.has("summary") ? m.translations("summary") : Collections.emptyMap();
            category = m.has("category") ? m.token("category", Category.values(), Category::token) : Category.byDefault(kind, preinstalled);
            icon = m.has("icon") ? m.text("icon", ICON) : "";
            access = m.has("access") ? m.token("access", Terms.values(), Terms::token) : Terms.FREE;
            List<Build> read = new ArrayList<>();
            for (Fields b : m.objects("builds", format == FORMAT ? BUILD : BUILD_3)) read.add(new Build(b, kind));
            builds = Collections.unmodifiableList(read);

            boolean installs = kind == Kind.APP && !preinstalled, core = kind == Kind.CORE, entitled = access == Terms.ENTITLED;
            refuse(installs && format != FORMAT, m.at, "an app is a preinstalled one (the Store installs apps from format " + FORMAT + ")");
            refuse(core && !preinstalled, m.at, "Core is the image's own app (the Store only updates it)");
            refuse(core && level != Level.REQUIRED, m.at, "Core is required on every unit it names");
            refuse(builds.isEmpty() && !preinstalled, m.at, "no build");
            refuse((category == Category.APPS) != installs, m.at, "category apps is for the apps the Store installs");
            // only what the Store installs and the user may take off is ever entitled
            refuse(entitled && core, m.at, "Lumen Core is never entitled");
            refuse(entitled && preinstalled, m.at, "an entry the image carries is never entitled");
            refuse(entitled && level == Level.REQUIRED, m.at, "a required entry is never entitled");
            for (int i = 0; i < builds.size(); i++) check(builds.get(i), builds.subList(0, i), m.at + ".builds[" + i + "]", moduleKey);
        }

        /** What the entry asks of a build of it; {@code before}: the builds that stand before it. */
        private void check(Build b, List<Build> before, String at, String moduleKey) throws Bad {
            boolean byModuleKey = b.signer.equals(moduleKey);
            refuse(kind == Kind.MODULE && !byModuleKey, at, "not signed by the Lumen module key");
            refuse(kind == Kind.CORE && byModuleKey, at, "Core is signed by its models' platform key");
            // Core trusts the module key as a module's (the CORE permission, every capability): never an app's key
            refuse(kind == Kind.APP && byModuleKey, at, "an app is never signed by the module key");
            refuse(level.named() && b.units.isEmpty(), at, "a " + level.token() + " build names its units");
            for (Build x : before) refuse(x.versionCode == b.versionCode && x.meets(b), at, "version_code " + b.versionCode + " twice for one model");
            // an entitled APK only behind the endpoint that checks the token
            String door = ENTITLED_PATH + id + "/";
            refuse(access == Terms.ENTITLED && !b.url.contains(door), at, "an entitled build is served at " + door);
            refuse(access == Terms.FREE && b.url.contains(ENTITLED_PATH), at, ENTITLED_PATH + " serves entitled entries only");
        }

        private Module(Module m, List<Build> builds) {
            id = m.id;
            pkg = m.pkg;
            kind = m.kind;
            level = m.level;
            preinstalled = m.preinstalled;
            developer = m.developer;
            name = m.name;
            summary = m.summary;
            category = m.category;
            icon = m.icon;
            access = m.access;
            this.builds = builds;
        }

        /**
         * This entry as a unit without the entitlement it needs sees it: no build at all, so the Store neither shows
         * nor installs nor updates it (an installed copy stays installed and removable). Every other fact is kept.
         */
        public Module withoutBuilds() { return new Module(this, Collections.emptyList()); }

        /** The name in {@code lang} ("ru"), else English. */
        public String name(String lang) { return text(name, lang); }

        public String summary(String lang) { return text(summary, lang); }

        /**
         * An entry the Store installs where it is absent and removes on the user's word: a module, or an app the image
         * does not carry (Lumen AirPlay, Lumen Play). A preinstalled app and Core are only ever updated.
         */
        public boolean installable() {
            return kind == Kind.MODULE || (kind == Kind.APP && !preinstalled);
        }

        /**
         * The art the Store shows for {@code b} (the build it describes): that build's own, else the art of the first
         * build that carries one (the art of an installed version the catalog no longer offers); null when none has.
         */
        public Art art(Build b) {
            if (b != null && b.art != null) return b.art;
            for (Build x : builds) if (x.art != null) return x.art;
            return null;
        }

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

    /** The catalog of {@code json}; {@code moduleKey}: the digest every module build must be signed by. */
    public static Catalog parse(String json, String moduleKey) throws Bad {
        Object root;
        try {
            root = GSON.fromJson(json, Object.class);
        } catch (JsonParseException e) {
            throw new Bad("catalog", "not JSON: " + e.getMessage());
        }
        Fields top = new Fields(root, "catalog", TOP);
        int format = (int) top.number("format", FORMAT_OF_OLDER_STORES, FORMAT);
        long serial = top.number("serial", 1, Fields.MOST);
        String key = Signers.normalize(moduleKey);
        refuse(key == null, top.at, "no module key to check against");
        List<Module> modules = new ArrayList<>();
        Set<String> ids = new HashSet<>(), pkgs = new HashSet<>();
        for (Fields entry : top.objects("modules", format == FORMAT ? MODULE : MODULE_3)) {
            Module m = new Module(entry, key, format);
            refuse(!ids.add(m.id), entry.at, "id " + m.id + " twice");
            refuse(!pkgs.add(m.pkg), entry.at, "package " + m.pkg + " twice");
            modules.add(m);
        }
        return new Catalog(serial, modules);
    }

    private static void refuse(boolean wrong, String at, String why) throws Bad {
        if (wrong) throw new Bad(at, why);
    }

    private static Set<String> with(Set<String> keys, String... more) {
        Set<String> all = new HashSet<>(keys);
        Collections.addAll(all, more);
        return all;
    }

    private static Set<String> inOrder(Collection<String> texts) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(texts));
    }

    /** One object of the catalog with its place in it. A reader refuses a value that is absent or not exactly what its field allows. */
    private static final class Fields {
        /** The largest number: 15 digits, exact also for a reader that knows only double. */
        static final long MOST = 999_999_999_999_999L;

        final String at;
        private final Map<?, ?> of;

        Fields(Object o, String at, Set<String> known) throws Bad {
            if (!(o instanceof Map<?, ?> m)) throw new Bad(at, "not an object");
            for (Object key : m.keySet()) refuse(!known.contains(key), at, "unknown key " + key);
            this.at = at;
            this.of = m;
        }

        boolean has(String key) { return of.containsKey(key); }

        String text(String key, String pattern) throws Bad {
            if (of.get(key) instanceof String s && s.matches(pattern)) return s;
            throw new Bad(at, key);
        }

        long number(String key, long least, long most) throws Bad {
            if (of.get(key) instanceof Long v && v >= least && v <= most) return v;
            throw new Bad(at, key);
        }

        /** True or false, false when it is not named. */
        boolean flag(String key) throws Bad {
            Object v = of.get(key);
            if (v == null) return false;
            if (v instanceof Boolean b) return b;
            throw new Bad(at, key);
        }

        /** A sha256, of a file or of a certificate. */
        String digest(String key) throws Bad {
            String sha = Signers.normalize(text(key, ".*"));
            refuse(sha == null, at, key);
            return sha;
        }

        /** The one of {@code values} whose token stands there. */
        <T> T token(String key, T[] values, Function<T, String> token) throws Bad {
            for (T v : values) if (token.apply(v).equals(of.get(key))) return v;
            throw new Bad(at, key);
        }

        Fields object(String key, Set<String> known) throws Bad { return new Fields(of.get(key), at + "." + key, known); }

        List<Fields> objects(String key, Set<String> known) throws Bad {
            List<Fields> out = new ArrayList<>();
            for (Object o : list(key)) out.add(new Fields(o, (at.equals("catalog") ? "" : at + ".") + key + "[" + out.size() + "]", known));
            return out;
        }

        private List<?> list(String key) throws Bad {
            if (of.get(key) instanceof List<?> l) return l;
            throw new Bad(at + "." + key, "not a list");
        }

        List<String> texts(String key, String pattern) throws Bad {
            List<String> out = new ArrayList<>();
            for (Object o : list(key)) {
                if (!(o instanceof String s) || !s.matches(pattern)) throw new Bad(at, key + " " + o);
                out.add(s);
            }
            return out;
        }

        /** The texts, none of them twice. */
        Set<String> distinct(String key, String pattern) throws Bad {
            List<String> all = texts(key, pattern);
            Set<String> once = inOrder(all);
            refuse(once.size() != all.size(), at, key + " has one twice");
            return once;
        }

        /** A text per language, English among them ({@code ru}, {@code pt-rBR}). */
        Map<String, String> translations(String key) throws Bad {
            if (!(of.get(key) instanceof Map<?, ?> m)) throw new Bad(at + "." + key, "not an object");
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String lang = (String) e.getKey();
                boolean good = lang.matches("[a-z]{2}(-r[A-Z]{2})?") && e.getValue() instanceof String t && !t.isEmpty() && t.length() <= 400;
                refuse(!good, at + "." + key, "text " + lang);
                out.put(lang, (String) e.getValue());
            }
            refuse(!out.containsKey("en"), at + "." + key, "no English text");
            return Collections.unmodifiableMap(out);
        }

        /** Menu rows, by the menu's own grammar. */
        ModuleRows rows(String key) throws Bad {
            try {
                return ModuleRows.parse(text(key, "(?s).{1," + ROWS_MAX + "}"));
            } catch (ModuleRows.Bad e) {
                throw new Bad(at + "." + key, e.getMessage());
            }
        }
    }
}
