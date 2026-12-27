// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "kmod" (Core API level 7): Lumen kernel modules into the running STOCK kernel, for Store modules. A module
 * declares its built kernel modules in its APK ({@link KmodRows}, assets/lumen_kmod/kmod.rows); only Core asks the
 * image's root loader (platform/image/lumen_kmod.sh, a root oneshot started by a property, never before the boot
 * completed) to load, unload or set a declared parameter. Core checks first, so a module that cannot load never
 * reaches root:
 * <ol>
 * <li>the caller is a trusted module (CoreGuard, ModuleTrust) and the image has the loader (its kprofiles.tsv);</li>
 * <li>the running kernel's /proc/version is a {@code kernel} row of {@link KernelProfiles} (else no_profile: a family
 *     or firmware without proof loads nothing) and kernel.modules_disabled is 0;</li>
 * <li>the module has a row for that profile; the file's sha256 is the row's; its ELF class and machine are the
 *     profile's; .gnu.linkonce.this_module is the profile's struct module size; its module_layout CRC is the profile's;
 *     a stock vendor module of this unit with the same module_layout has the same vermagic after the release (the
 *     kernel's own comparison under MODVERSIONS), so even a wrong table row cannot load a module built for another
 *     kernel; .modinfo name is the row's name; it imports from no module but the Lumen port hub (depends=) and from no
 *     namespace but LUMEN_PORT; every lumen_port_* symbol it imports carries the API major its row declares and the
 *     image has a hub of that API for this profile; its licence is GPL-compatible;</li>
 * <li>the same checks for the hub of the image (its sha256 = the table's).</li>
 * </ol>
 * The full import check (every CRC against the stock kernel's own table) is done offline for every stock kernel of a
 * profile before a build is published, never on the unit.
 *
 * <p>Then the root loader runs ONE transaction (the hub first, then the module's kernel modules in file order, then the
 * install order and the parameters), rolled back in reverse order on a refused insmod or an Oops / BUG / Unknown symbol
 * / disagrees about version / CFI line in the kernel log; its crash guard blocks a build that took the kernel down
 * (pending from an earlier boot, a crash trace in pstore) for the automatic load, and every module after crashes in
 * two boots until Core is updated. Core loads a module's kernel modules again after every boot while the module wants
 * them ({@link #bootLoad}: after the boot completed, "mode auto"), sets its parameters again, and unloads them when the
 * module asks or is removed ({@link #removed}); a module's process dying changes nothing (the kernel module is not the
 * app). What a package has in the kernel is noted before the loader is asked and until the loader has said that it is out: a refused or
 * unanswered unload of what nobody wants any more is asked again ({@link Debt}), also by the next Core ({@link #bootLoad}).
 * Plain Java; the Android side is {@link Unit}.
 */
public final class KernelModules implements CoreCalls.Capability {
    /** The Android side: files, the module package, the root loader. */
    public interface Unit {
        /** The image's kprofiles.tsv, null when the image has no loader. */
        String profiles();

        /** /proc/version, null when unreadable. */
        String banner();

        /** kernel.modules_disabled is not 0. */
        boolean modulesDisabled();

        /** The stock vendor modules of this unit, a few at most, in a stable order (the vermagic reference). */
        List<byte[]> stockModules();

        /** The module package is installed and trusted now (its signer, ModuleTrust). */
        boolean trusted(String pkg);

        /** The package is there, whoever signed it. */
        boolean installed(String pkg);

        /** The package's kmod.rows text, null when it has none. */
        String rows(String pkg);

        /** One asset of the package (\"lumen_kmod/x.ko\"), null when missing. */
        byte[] asset(String pkg, String path);

        /** The image's hub file of that name (/system/etc/lumen), null when missing. */
        byte[] hub(String file);

        /** The package's place among the installed modules (first installed = 1), 0 unknown. */
        int installOrder(String pkg);

        /** This Core's version code (the loader's lock after crashes in two boots lifts for a newer one). */
        long coreVersion();

        /**
         * Hands one request to the root loader and waits for it: {@code request} the request file's text,
         * {@code files} sha256 -> bytes of the module copies it names. Returns the loader's result file's text, null
         * when the loader did not answer in time.
         */
        String ask(String req, String request, Map<String, byte[]> files) throws Exception;

        /** Core's own small store for the wishes of the modules (kept over reboots). */
        String get(String key);

        /** True when it is on the disk. */
        boolean put(String key, String value);

        void remove(String key);

        List<String> keys(String prefix);
    }

    public static final String HUB_NAME = "lumen_port", HUB_NAMESPACE = "LUMEN_PORT", HUB_SYMBOL_PREFIX = "lumen_port_";
    /** States in KEY_STATES. */
    public static final String LOADED = "loaded", OFF = "off", FAILED = "failed", BLOCKED = "blocked";
    /**
     * HAS: the kernel modules that a package has or may have in the kernel, in the order of their load. Its own rows are gone when it is
     * removed, so this is the only word of them.
     */
    static final String WANT = "want.", PARAM = "param.", HAS = "has.";
    static final Pattern VALUE = Pattern.compile("[A-Za-z0-9_.,:-]{0,64}");
    /** The loader's longest transaction (a few insmods, a 1 s settle, the copies staged), how often Core looks for the answer
     *  and when it sets a request without one again. */
    static final long TIMEOUT_MS = 20_000L, POLL_MS = 50L, AGAIN_MS = 500L;
    static final Set<String> GPL = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "GPL", "GPL v2", "GPL and additional rights", "Dual BSD/GPL", "Dual MIT/GPL", "Dual MPL/GPL")));

    private final Unit unit;
    private int seq;
    /** What the loader said last (module name -> sha256 loaded now), the blocked builds, the last failures. */
    private final Map<String, String> loaded = new LinkedHashMap<>();
    private final Set<String> blocked = new LinkedHashSet<>();
    private final Map<String, String> reasons = new LinkedHashMap<>();
    private boolean disabled;
    /** The loader has said what it holds: that changes only by the requests of this Core, and every answer says it anew. */
    private boolean told;
    /** volatile: read without the monitor ({@link #last}) while a transaction holds it */
    private volatile String last = "";
    /** The packages whose build of now has nothing for this kernel: they want kernel modules, but not those that are in. */
    private final Set<String> outdated = new LinkedHashSet<>();
    /** Kernel modules that nobody wants any more are still in ({@link #owed}). */
    private final Debt debt;

    /** What the loader refuses is not asked again (the host tests). */
    public KernelModules(Unit unit) {
        this(unit, Debt.ONCE);
    }

    /** {@code worker}: where an unload is asked again, a thread that may wait for the loader. */
    public KernelModules(Unit unit, Debt.Worker worker) {
        this.unit = unit;
        debt = new Debt(worker, this::again);
    }

    @Override public String[] verbs() {
        return new String[] {CoreProtocol.KMOD_INFO, CoreProtocol.KMOD_LOAD, CoreProtocol.KMOD_UNLOAD, CoreProtocol.KMOD_PARAM};
    }

    /**
     * Without the monitor: a transaction holds it across the root loader's answer (up to 20 s), and every module's
     * caps (CoreCalls OP_CAPS) reads these limits; they come from the image's table and the running kernel only.
     */
    @Override public Map<String, String> limits() {
        Map<String, String> m = new LinkedHashMap<>();
        Env e = env();
        m.put(CoreProtocol.KEY_PROFILE, e.profile == null ? "" : e.profile.name);
        KernelProfiles.Hub h = e.profile == null || e.table == null ? null : e.table.hub(e.profile.name);
        m.put(CoreProtocol.KEY_HUB_API, h == null ? "0" : Integer.toString(h.api));
        return m;
    }

    @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client)
            throws Exception {
        String pkg = client instanceof CoreCalls.Caller ? ((CoreCalls.Caller) client).pkg : null;
        boolean module = client instanceof CoreCalls.Caller && ((CoreCalls.Caller) client).module;
        switch (verb) {
            case CoreProtocol.KMOD_INFO: return pkg == null ? refused(CoreProtocol.KMOD_CALLER) : info(pkg);
            case CoreProtocol.KMOD_LOAD:
                if (pkg == null || !module) return refused(CoreProtocol.KMOD_CALLER);
                return load(pkg, false);
            case CoreProtocol.KMOD_UNLOAD:
                if (pkg == null || !module) return refused(CoreProtocol.KMOD_CALLER);
                return unload(pkg, true);
            case CoreProtocol.KMOD_PARAM:
                if (pkg == null || !module) return refused(CoreProtocol.KMOD_CALLER);
                return param(pkg, str(args, CoreProtocol.KEY_NAME), wanted(args));
            default: return null;
        }
    }

    /** The module's process died: nothing (its kernel modules are not its process; removal is {@link #removed}). */
    @Override public void clientGone(Object client) {}

    // ---- the unit

    private static final class Env {
        KernelProfiles table;
        KernelProfiles.Profile profile;
        String reason;
    }

    /** The image's table and the running kernel's profile, or why none. */
    private Env env() {
        Env e = new Env();
        String text = unit.profiles();
        if (text == null) {
            e.reason = CoreProtocol.KMOD_NO_LOADER;
            return e;
        }
        try {
            e.table = KernelProfiles.parse(text);
        } catch (KernelProfiles.Bad b) {
            e.reason = CoreProtocol.KMOD_NO_LOADER;
            last = "kprofiles.tsv: " + b.getMessage();
            return e;
        }
        e.profile = e.table.ofBanner(unit.banner());
        if (e.profile == null) e.reason = CoreProtocol.KMOD_NO_PROFILE;
        return e;
    }

    private Map<String, Object> info(String pkg) {
        Env e = env();
        Map<String, Object> r = new LinkedHashMap<>();
        if (e.profile != null) r.put(CoreProtocol.KEY_PROFILE, e.profile.name);
        if (e.reason != null) r.put(CoreProtocol.KEY_REASON, e.reason);
        else if (disabled) r.put(CoreProtocol.KEY_REASON, CoreProtocol.KMOD_DISABLED);
        List<KmodRows.Row> rows = e.profile == null ? Collections.emptyList() : rowsOf(pkg, e.profile.name);
        String[] names = new String[rows.size()], states = new String[rows.size()], why = new String[rows.size()];
        for (int k = 0; k < rows.size(); k++) {
            KmodRows.Row row = rows.get(k);
            names[k] = row.name;
            states[k] = state(row);
            String w = reasons.get(row.name);
            why[k] = w == null ? "" : w;
        }
        r.put(CoreProtocol.KEY_NAMES, names);
        r.put(CoreProtocol.KEY_STATES, states);
        r.put(CoreProtocol.KEY_REASONS, why);
        r.put(CoreProtocol.KEY_ON, "1".equals(unit.get(WANT + pkg)));
        return r;
    }

    private String state(KmodRows.Row row) {
        if (row.sha256.equals(loaded.get(row.name))) return LOADED;
        if (blocked.contains(row.name + " " + row.sha256)) return BLOCKED;
        if (reasons.containsKey(row.name)) return FAILED;
        return OFF;
    }

    private List<KmodRows.Row> rowsOf(String pkg, String profile) {
        try {
            return KmodRows.parse(unit.rows(pkg)).forProfile(profile);
        } catch (KmodRows.Bad b) {
            last = pkg + ": kmod.rows " + b.getMessage();
            return Collections.emptyList();
        }
    }

    // ---- load

    /**
     * Loads the package's kernel modules for the running kernel ({@code auto}: Core's own load after a boot or an
     * update; a build the loader blocked after a crash stays out). On success the module wants them after every boot.
     */
    synchronized Map<String, Object> load(String pkg, boolean auto) throws Exception {
        if (!unit.trusted(pkg)) return refused(CoreProtocol.KMOD_CALLER);
        Env e = env();
        if (e.reason != null) return refusal(pkg, e.reason);
        if (unit.modulesDisabled()) return refusal(pkg, CoreProtocol.KMOD_MODULES_DISABLED);
        List<KmodRows.Row> rows = rowsOf(pkg, e.profile.name);
        if (rows.isEmpty()) return refusal(pkg, CoreProtocol.KMOD_NO_BUILD);
        Map<String, byte[]> files = new LinkedHashMap<>();
        List<String> lines = new ArrayList<>();
        int hubApi = 0;
        for (KmodRows.Row row : rows) if (row.api > 0) hubApi = hubApi == 0 || hubApi == row.api ? row.api : -1;
        if (hubApi < 0) return refusal(pkg, CoreProtocol.KMOD_API);
        KoFile ref = null;
        if (hubApi > 0) {
            KernelProfiles.Hub hub = e.table.hub(e.profile.name);
            if (hub == null || hub.api != hubApi) return refusal(pkg, CoreProtocol.KMOD_NO_HUB);
            byte[] hubKo = unit.hub(hub.file);
            if (hubKo == null || !hub.sha256.equals(sha256(hubKo))) return refusal(pkg, CoreProtocol.KMOD_NO_HUB);
            ref = reference(e.profile);
            if (ref == null) return refusal(pkg, CoreProtocol.KMOD_REFERENCE);
            String why = check(hubKo, HUB_NAME, hub.sha256, 0, true, e.profile, ref);
            if (why != null) return refusal(pkg, "hub_" + why);
            lines.add("ko " + HUB_NAME + " " + hub.sha256 + " hub");
        }
        for (KmodRows.Row row : rows) {
            byte[] b = unit.asset(pkg, row.asset);
            if (b == null) return refusal(pkg, CoreProtocol.KMOD_MISSING);
            if (ref == null) ref = reference(e.profile);
            if (ref == null) return refusal(pkg, CoreProtocol.KMOD_REFERENCE);
            String why = check(b, row.name, row.sha256, row.api, false, e.profile, ref);
            if (why != null) {
                reasons.put(row.name, why);
                last = pkg + " " + row.name + ": " + why;
                return refused(why);
            }
            files.put(row.sha256, b);
            lines.add("ko " + row.name + " " + row.sha256);
        }
        int order = unit.installOrder(pkg);
        if (hubApi > 0 && order > 0) for (KmodRows.Row row : rows) lines.add("order " + row.name + " " + order);
        for (KmodRows.Row row : rows) {
            for (String key : row.params) {
                String v = unit.get(PARAM + pkg + "." + row.name + "." + key);
                if (v != null && VALUE.matcher(v).matches()) lines.add("param " + row.name + " " + key + " " + v);
            }
        }
        List<String> names = new ArrayList<>(), old = has(pkg);
        for (KmodRows.Row row : rows) names.add(row.name);
        old.removeAll(names);                           // of the build before this one, which had more of them
        List<String> all = new ArrayList<>(old);
        all.addAll(names);
        if (!unit.put(HAS + pkg, String.join(" ", all))) return refusal(pkg, CoreProtocol.KMOD_LOADER);      // before one is in: Core may die in between
        Map<String, Object> r = ask(CoreProtocol.KMOD_LOAD, e.profile.name, auto ? "auto" : "user", lines, files);
        boolean ok = !r.containsKey(CoreProtocol.KEY_REFUSED);
        for (KmodRows.Row row : rows) {
            if (ok) reasons.remove(row.name);
            else if (!reasons.containsKey(row.name)) reasons.put(row.name, str(r, CoreProtocol.KEY_REASON));
        }
        if (ok) {
            unit.put(WANT + pkg, "1");
            outdated.remove(pkg);
            List<String> left = out(old);
            if (!left.isEmpty()) ask(CoreProtocol.KMOD_UNLOAD, e.profile.name, "auto", left, Collections.emptyMap());
        }
        note(pkg, all);
        if (owed(pkg)) debt.owe(Debt.FIRST_MS);         // no answer: they may be in, and the module has heard that they are not
        r.putAll(info(pkg));
        return r;
    }

    /** The loader has answered: {@code pkg} has those of {@code names} that are in. Without an answer all of them may be, and stay noted. */
    private void note(String pkg, List<String> names) {
        if (!told) return;
        List<String> in = new ArrayList<>(names);
        in.retainAll(loaded.keySet());
        if (in.isEmpty()) unit.remove(HAS + pkg);
        else unit.put(HAS + pkg, String.join(" ", in));
    }

    /** {@code pkg} has kernel modules in, or may have, that nobody wants: it is gone or switched off, or its build of now has none for this kernel. */
    private boolean owed(String pkg) {
        return !has(pkg).isEmpty() && (outdated.contains(pkg) || !"1".equals(unit.get(WANT + pkg)) || !unit.installed(pkg));
    }

    /** The packages of {@link #owed}. */
    private List<String> owed() {
        List<String> out = new ArrayList<>();
        for (String k : unit.keys(HAS)) if (owed(k.substring(HAS.length()))) out.add(k.substring(HAS.length()));
        return out;
    }

    /**
     * The time of the next try has come. Each one starts the root loader, so the tries end when their pause has grown to the longest: the
     * next start of Core asks once more, and a restart of the projector leaves none in.
     */
    private synchronized void again(long next) {
        for (String pkg : owed()) {
            try {
                out(pkg);
            } catch (Exception x) {
                last = pkg + ": unload again " + x;
            }
        }
        if (owed().isEmpty() || next >= Debt.MAX_MS) debt.paid();
        else debt.owe(next);
    }

    private List<String> has(String pkg) {
        String s = unit.get(HAS + pkg);
        return s == null || s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(" ")));
    }

    /** The loader's lines that take those of {@code names} out that are loaded, the last one first. */
    private List<String> out(List<String> names) {
        List<String> lines = new ArrayList<>();
        for (int k = names.size() - 1; k >= 0; k--) if (loaded.containsKey(names.get(k))) lines.add("unload " + names.get(k));
        return lines;
    }

    /** One file against the profile and the stock reference; null = it may be handed to the loader, else why not. */
    static String check(byte[] b, String name, String sha, int api, boolean hub, KernelProfiles.Profile p, KoFile ref) {
        if (!sha.equals(sha256(b))) return CoreProtocol.KMOD_SHA;
        KoFile ko;
        try {
            ko = KoFile.parse(b);
        } catch (KoFile.Bad x) {
            return CoreProtocol.KMOD_ELF;
        }
        if (ko.is64 != p.is64() || ko.machine != (p.is64() ? KoFile.EM_AARCH64 : KoFile.EM_ARM)) return CoreProtocol.KMOD_ARCH;
        if (ko.thisModuleSize != p.structModule) return CoreProtocol.KMOD_STRUCT_MODULE;
        Long ml = ko.crc("module_layout");
        if (ml == null || ml != p.moduleLayout) return CoreProtocol.KMOD_MODULE_LAYOUT;
        String tail = ko.vermagicTail();
        if (tail == null || !tail.equals(ref.vermagicTail())) return CoreProtocol.KMOD_VERMAGIC;
        if (!name.equals(ko.info("name"))) return CoreProtocol.KMOD_NAME;
        if (!GPL.contains(ko.info("license"))) return CoreProtocol.KMOD_LICENSE;
        if (hub) return null;
        for (String d : ko.depends()) if (!HUB_NAME.equals(d) || api == 0) return CoreProtocol.KMOD_VENDOR_IMPORT;
        for (String ns : ko.infos("import_ns")) if (!HUB_NAMESPACE.equals(ns) || api == 0) return CoreProtocol.KMOD_NAMESPACE;
        String own = HUB_SYMBOL_PREFIX + "v" + api + "_";
        for (String s : ko.undefined()) {
            if (s.startsWith(HUB_SYMBOL_PREFIX) && (api == 0 || !s.startsWith(own))) return CoreProtocol.KMOD_API;
        }
        if (api > 0 && !ko.depends().contains(HUB_NAME)) return CoreProtocol.KMOD_API;
        return null;
    }

    /** A stock vendor module of this unit built for the profile's kernel (the same module_layout), null when none. */
    private KoFile reference(KernelProfiles.Profile p) {
        List<byte[]> stock = unit.stockModules();
        if (stock == null) return null;
        for (byte[] b : stock) {
            try {
                KoFile k = KoFile.parse(b);
                Long ml = k.crc("module_layout");
                if (ml != null && ml == p.moduleLayout && k.vermagicTail() != null) return k;
            } catch (KoFile.Bad ignored) {
                // the next one
            }
        }
        return null;
    }

    // ---- unload, parameters, removal, boot

    /** The package's kernel modules out (newest first), the hub too when no other loaded module needs it. */
    synchronized Map<String, Object> unload(String pkg, boolean forget) throws Exception {
        if (forget) unit.remove(WANT + pkg);
        Map<String, Object> r = out(pkg);
        if (owed(pkg)) debt.owe(Debt.FIRST_MS);
        return r;
    }

    private Map<String, Object> out(String pkg) throws Exception {
        Env e = env();
        if (e.profile == null) {
            if (owed(pkg)) unit.remove(HAS + pkg);     // a note from another system: this kernel takes none
            return refusal(pkg, e.reason);
        }
        refresh(e.profile.name);
        if (!told) return refusal(pkg, CoreProtocol.KMOD_LOADER);      // nobody knows what is in, so nothing counts as out
        List<String> mine = has(pkg);                  // the package may be gone, and its rows with it
        for (KmodRows.Row row : rowsOf(pkg, e.profile.name)) if (!mine.contains(row.name)) mine.add(row.name);
        List<String> lines = out(mine);
        boolean others = false;
        for (String n : loaded.keySet()) if (!HUB_NAME.equals(n) && !mine.contains(n)) others = true;
        if (loaded.containsKey(HUB_NAME) && !others) lines.add("unload " + HUB_NAME);
        Map<String, Object> r = lines.isEmpty() ? new LinkedHashMap<>()
                : ask(CoreProtocol.KMOD_UNLOAD, e.profile.name, "user", lines, Collections.emptyMap());
        note(pkg, mine);
        r.putAll(info(pkg));
        return r;
    }

    /**
     * The parameters of a kmod.param call, in their order: several (keys, values; level 15) or one (key, value). Null when they
     * are not whole.
     */
    private static Map<String, String> wanted(Map<String, Object> args) {
        Object keys = args == null ? null : args.get(CoreProtocol.KEY_KEYS), values = args == null ? null : args.get(CoreProtocol.KEY_VALUES);
        if (keys == null && values == null) {
            keys = new String[] {str(args, CoreProtocol.KEY_KEY)};
            values = new String[] {str(args, CoreProtocol.KEY_VALUE)};
        }
        if (!(keys instanceof String[]) || !(values instanceof String[])) return null;
        String[] k = (String[]) keys, v = (String[]) values;
        if (k.length == 0 || k.length != v.length) return null;
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < k.length; i++) if (k[i] == null || v[i] == null || m.put(k[i], v[i]) != null) return null;
        return m;
    }

    /** Keeps the parameters for every load and, when the module is loaded, sets them now, all in one request to the loader. */
    private Map<String, Object> param(String pkg, String name, Map<String, String> wanted) throws Exception {
        if (name == null || wanted == null) return refused(CoreProtocol.KMOD_PARAM_KEY);
        for (String value : wanted.values()) if (!VALUE.matcher(value).matches()) return refused(CoreProtocol.KMOD_PARAM_KEY);
        Env e = env();
        if (e.profile == null) return refusal(pkg, e.reason);
        KmodRows.Row row = null;
        for (KmodRows.Row r : rowsOf(pkg, e.profile.name)) if (r.name.equals(name)) row = r;
        if (row == null || !row.params.containsAll(wanted.keySet())) return refused(CoreProtocol.KMOD_PARAM_KEY);
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, String> p : wanted.entrySet()) {
            unit.put(PARAM + pkg + "." + name + "." + p.getKey(), p.getValue());
            lines.add("param " + name + " " + p.getKey() + " " + p.getValue());
        }
        refresh(e.profile.name);
        if (!row.sha256.equals(loaded.get(name))) return refused(CoreProtocol.KMOD_NOT_LOADED);
        Map<String, Object> r = ask(CoreProtocol.KMOD_PARAM, e.profile.name, "user", lines, Collections.emptyMap());
        r.putAll(info(pkg));
        return r;
    }

    /** The package was removed (not replaced): its kernel modules out, its wishes and parameters forgotten. What is still in stays noted. */
    public synchronized void removed(String pkg) {
        try {
            unload(pkg, true);
        } catch (Exception x) {
            last = pkg + ": unload after removal " + x;
        }
        forget(pkg);
    }

    private void forget(String pkg) {
        unit.remove(WANT + pkg);
        for (String k : unit.keys(PARAM + pkg + ".")) unit.remove(k);
    }

    /** After the boot completed (and after an update of a module): every module that wants its kernel modules, in. */
    public synchronized List<String> bootLoad() {
        Env e = env();
        if (e.profile == null) return Collections.emptyList();
        List<String> done = new ArrayList<>();
        refresh(e.profile.name);
        List<String> pkgs = new ArrayList<>();
        for (String k : unit.keys(WANT)) pkgs.add(k.substring(WANT.length()));
        Collections.sort(pkgs, (a, b) -> Integer.compare(unit.installOrder(a), unit.installOrder(b)));
        for (String pkg : pkgs) {
            if (!unit.installed(pkg)) {                       // removed while no Core was there to hear it
                forget(pkg);
                continue;
            }
            if (!unit.trusted(pkg)) continue;
            try {
                Map<String, Object> r = bring(pkg);
                done.add(pkg + " " + (r.containsKey(CoreProtocol.KEY_REFUSED) ? "refused " + r.get(CoreProtocol.KEY_REASON) : "ok"));
            } catch (Exception x) {
                done.add(pkg + " failed " + x);
            }
        }
        if (!owed().isEmpty()) again(Debt.FIRST_MS);          // theirs, and what the Core before this one did not get out
        return done;
    }

    /** An update of a module that wants its kernel modules: the new build in (the old one out first). */
    public synchronized void updated(String pkg) {
        if (!"1".equals(unit.get(WANT + pkg))) return;
        try {
            bring(pkg);
        } catch (Exception x) {
            last = pkg + ": load after update " + x;
        }
    }

    /** The build of now in. When it has nothing for this kernel, what the one before it has loaded belongs to nobody. */
    private Map<String, Object> bring(String pkg) throws Exception {
        Map<String, Object> r = load(pkg, true);
        if (CoreProtocol.KMOD_NO_BUILD.equals(r.get(CoreProtocol.KEY_REASON)) && !has(pkg).isEmpty()) {
            outdated.add(pkg);
            unload(pkg, false);
        }
        return r;
    }

    // ---- the root loader

    /**
     * What the loader holds (its state request): the loaded modules, the blocked builds, its lock. Asked only while it is not
     * known: after a start of Core, and after a request without an answer.
     */
    private void refresh(String profile) {
        if (told) return;
        try {
            ask(CoreProtocol.KMOD_STATE, profile, "auto", Collections.emptyList(), Collections.emptyMap());
        } catch (Exception x) {
            last = "state: " + x;
        }
    }

    private Map<String, Object> ask(String verb, String profile, String mode, List<String> lines,
            Map<String, byte[]> files) throws Exception {
        String req = verb + "-" + token();
        StringBuilder t = new StringBuilder();
        t.append("req ").append(req).append('\n');
        t.append("core ").append(Math.max(0L, unit.coreVersion())).append('\n');
        t.append("profile ").append(profile).append('\n');
        t.append("mode ").append(mode).append('\n');
        for (String l : lines) t.append(l).append('\n');
        told = false;                                  // until this answer is there
        String text = unit.ask(req, t.toString(), files);
        Result res = Result.parse(text, req);
        if (res == null) {
            last = req + ": no answer";
            return refused(CoreProtocol.KMOD_LOADER);
        }
        told = true;
        loaded.clear();
        loaded.putAll(res.loaded);
        blocked.clear();
        blocked.addAll(res.blocked);
        disabled = res.disabled;
        for (Map.Entry<String, String> f : res.failed.entrySet()) reasons.put(f.getKey(), f.getValue());
        last = req + ": " + res.status;
        if (res.ok()) return new LinkedHashMap<>();
        return refused(res.reason());
    }

    /**
     * Sets a request and waits until it is {@code answered}; false when no answer came in {@link #TIMEOUT_MS}. The loader of older
     * images loses a request that comes while it is just ending (init does not start a oneshot that still runs), so one without an
     * answer is set again every {@link #AGAIN_MS}, the same with the same token: init ignores that while the loader works on it,
     * and the loader does not serve a request twice that has its answer.
     */
    public static boolean await(Runnable set, BooleanSupplier answered, LongSupplier clock, LongConsumer sleep) {
        long start = clock.getAsLong(), last = start;
        set.run();
        while (!answered.getAsBoolean()) {
            long now = clock.getAsLong();
            if (now - start >= TIMEOUT_MS) return false;
            if (now - last >= AGAIN_MS) {
                set.run();
                last = now;
            }
            sleep.accept(POLL_MS);
        }
        return true;
    }

    private String token() {
        seq = (seq + 1) % 1_000_000;
        return Long.toString(System.nanoTime() & 0xffffffffffL, 36) + "-" + seq;
    }

    /** The loader's result file. */
    static final class Result {
        String status = "";
        final Map<String, String> loaded = new LinkedHashMap<>();
        final Set<String> blocked = new LinkedHashSet<>();
        final Map<String, String> failed = new LinkedHashMap<>();
        boolean disabled;

        boolean ok() {
            return "ok".equals(status);
        }

        /** The second word of a refusal or failure, "loader" when none. */
        String reason() {
            String[] w = status.split(" ");
            return w.length >= 2 && w[1].matches("[a-z_]{1,32}") ? w[1] : CoreProtocol.KMOD_LOADER;
        }

        /** null when there is no file, or it is for another request. */
        static Result parse(String text, String req) {
            if (text == null || !text.startsWith("req " + req + "\n")) return null;
            Result r = new Result();
            for (String l : text.split("\n")) {
                String[] w = l.split(" ");
                switch (w[0]) {
                    case "status": r.status = l.substring(7).trim(); break;
                    case "disabled": r.disabled = w.length == 2 && "1".equals(w[1]); break;
                    case "loaded": if (w.length == 3) r.loaded.put(w[1], w[2]); break;
                    case "blocked": if (w.length == 3) r.blocked.add(w[1] + " " + w[2]); break;
                    case "failed": if (w.length == 4) r.failed.put(w[1], w[3]); break;
                    default: break;
                }
            }
            return r.status.isEmpty() ? null : r;
        }
    }

    // ---- helpers

    private Map<String, Object> refusal(String pkg, String why) {
        last = pkg + ": " + why;
        Map<String, Object> r = refused(why);
        return r;
    }

    private static Map<String, Object> refused(String why) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_REFUSED, true);
        r.put(CoreProtocol.KEY_REASON, why == null ? CoreProtocol.KMOD_LOADER : why);
        return r;
    }

    private static String str(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        return v instanceof String ? (String) v : null;
    }

    static String sha256(byte[] b) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] h = d.digest(b);
            StringBuilder s = new StringBuilder();
            for (byte x : h) s.append(String.format("%02x", x & 0xff));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** For the log and the tests: what happened last (never waits for a transaction). */
    public String last() {
        return last;
    }
}
