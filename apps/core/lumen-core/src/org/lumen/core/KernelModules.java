// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;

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
        /** An installed package that Android has switched on. */
        boolean enabled(String pkg);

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
    private static final List<String> GPL = Arrays.asList("GPL", "GPL v2", "GPL and additional rights", "Dual BSD/GPL", "Dual MIT/GPL", "Dual MPL/GPL");

    private final Unit unit;
    private int seq;
    /** What the loader said last (module name -> sha256 loaded now), the blocked builds, the last failures. */
    private final Map<String, String> loaded = new LinkedHashMap<>();
    private final Set<String> blocked = new LinkedHashSet<>();
    private final Map<String, String> reasons = new LinkedHashMap<>();
    private boolean disabled;
    /** The loader has said what it holds: that changes only by the requests of this Core, and every answer says it anew. */
    private boolean told;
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
        String profile = "";
        int api = 0;
        try {
            Kernel kernel = kernel();
            profile = kernel.profile().name();
            if (kernel.hub() != null) api = kernel.hub().api();
        } catch (Refused none) {
            // this kernel loads nothing
        }
        return Map.of(CoreProtocol.KEY_PROFILE, profile, CoreProtocol.KEY_HUB_API, String.valueOf(api));
    }

    @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        if (!Arrays.asList(verbs()).contains(verb)) return null;
        String pkg = CoreCalls.pkg(client);
        boolean module = client instanceof CoreCalls.Caller who && who.module;
        if (pkg == null || !module && !CoreProtocol.KMOD_INFO.equals(verb)) return CoreCalls.refused(CoreProtocol.KMOD_CALLER);
        return switch (verb) {
            case CoreProtocol.KMOD_INFO -> info(pkg);
            case CoreProtocol.KMOD_LOAD -> load(pkg, false);
            case CoreProtocol.KMOD_UNLOAD -> unload(pkg, true);
            default -> param(pkg, CorePort.s(args, CoreProtocol.KEY_NAME), wanted(args));
        };
    }

    /** The module's process died: nothing (its kernel modules are not its process; removal is {@link #removed}). */
    @Override public void clientGone(Object client) {}

    // ---- the unit

    /** What was asked is not done, and why (a KMOD_ reason of the protocol). */
    private static final class Refused extends Exception {
        private static final long serialVersionUID = 1L;

        Refused(String why) { super(why); }
    }

    /** The running kernel as the image's table has it, and the image's hub for it, null when it has none. */
    private record Kernel(KernelProfiles.Profile profile, KernelProfiles.Hub hub) { }

    private Kernel kernel() throws Refused {
        String text = unit.profiles();
        if (text == null) throw new Refused(CoreProtocol.KMOD_NO_LOADER);
        try {
            KernelProfiles table = KernelProfiles.parse(text);
            KernelProfiles.Profile profile = table.ofBanner(unit.banner());
            if (profile == null) throw new Refused(CoreProtocol.KMOD_NO_PROFILE);
            return new Kernel(profile, table.hub(profile.name()));
        } catch (KernelProfiles.Bad b) {
            throw new Refused(CoreProtocol.KMOD_NO_LOADER);
        }
    }

    private Map<String, Object> info(String pkg) {
        Map<String, Object> r = new HashMap<>();
        List<KmodRows.Row> rows = List.of();
        try {
            Kernel kernel = kernel();
            rows = rowsOf(pkg, kernel);
            r.put(CoreProtocol.KEY_PROFILE, kernel.profile().name());
            if (disabled) r.put(CoreProtocol.KEY_REASON, CoreProtocol.KMOD_DISABLED);
        } catch (Refused none) {
            r.put(CoreProtocol.KEY_REASON, none.getMessage());
        }
        r.put(CoreProtocol.KEY_NAMES, rows.stream().map(KmodRows.Row::name).toArray(String[]::new));
        r.put(CoreProtocol.KEY_STATES, rows.stream().map(this::state).toArray(String[]::new));
        r.put(CoreProtocol.KEY_REASONS, rows.stream().map(row -> reasons.getOrDefault(row.name(), "")).toArray(String[]::new));
        r.put(CoreProtocol.KEY_ON, wanted(pkg));
        return r;
    }

    private String state(KmodRows.Row row) {
        if (row.sha256().equals(loaded.get(row.name()))) return LOADED;
        if (blocked.contains(row.name() + " " + row.sha256())) return BLOCKED;
        return reasons.containsKey(row.name()) ? FAILED : OFF;
    }

    /** The package's kernel modules for this kernel, in the file's order. */
    private List<KmodRows.Row> rowsOf(String pkg, Kernel kernel) {
        try {
            return KmodRows.parse(unit.rows(pkg)).stream().filter(row -> row.profile().equals(kernel.profile().name())).toList();
        } catch (KmodRows.Bad b) {
            return List.of();
        }
    }

    /** The module wants its kernel modules after every boot, and it is switched on: off, the wish is kept and counts for nothing. */
    private boolean wanted(String pkg) { return unit.enabled(pkg) && "1".equals(unit.get(WANT + pkg)); }

    // ---- load

    /**
     * Loads the package's kernel modules for the running kernel ({@code auto}: Core's own load after a boot or an
     * update; a build the loader blocked after a crash stays out). On success the module wants them after every boot.
     */
    synchronized Map<String, Object> load(String pkg, boolean auto) throws Exception {
        try {
            if (!unit.enabled(pkg) || !unit.trusted(pkg)) throw new Refused(CoreProtocol.KMOD_CALLER);      // the one door to the loader: also for an update of a module that is off
            Kernel kernel = kernel();
            if (unit.modulesDisabled()) throw new Refused(CoreProtocol.KMOD_MODULES_DISABLED);
            List<KmodRows.Row> rows = rowsOf(pkg, kernel);
            if (rows.isEmpty()) throw new Refused(CoreProtocol.KMOD_NO_BUILD);
            List<String> lines = new ArrayList<>();
            Map<String, byte[]> files = checked(pkg, rows, kernel, lines);
            settings(pkg, rows, lines);
            return load(pkg, rows, kernel, auto, lines, files);
        } catch (Refused no) {
            return CoreCalls.refused(no.getMessage());
        }
    }

    /** Checks the hub, if one is needed, and every file. The files by their hash, and into {@code lines} what loads them, the hub first. */
    private Map<String, byte[]> checked(String pkg, List<KmodRows.Row> rows, Kernel kernel, List<String> lines) throws Refused {
        int[] apis = rows.stream().mapToInt(KmodRows.Row::api).filter(api -> api > 0).distinct().toArray();
        if (apis.length > 1) throw new Refused(CoreProtocol.KMOD_API);
        KoFile stock = null;
        if (apis.length == 1) {
            KernelProfiles.Hub hub = kernel.hub();
            byte[] file = hub == null || hub.api() != apis[0] ? null : unit.hub(hub.file());
            if (file == null || !hub.sha256().equals(Signers.sha256Hex(file))) throw new Refused(CoreProtocol.KMOD_NO_HUB);
            stock = stock(kernel.profile());
            try {
                fits(read(file, hub.sha256()), HUB_NAME, kernel.profile(), stock);
            } catch (Refused no) {
                throw new Refused("hub_" + no.getMessage());
            }
            lines.add("ko " + HUB_NAME + " " + hub.sha256() + " hub");
        }
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (KmodRows.Row row : rows) {
            byte[] file = unit.asset(pkg, row.asset());
            if (file == null) throw new Refused(CoreProtocol.KMOD_MISSING);
            if (stock == null) stock = stock(kernel.profile());
            try {
                KoFile ko = read(file, row.sha256());
                fits(ko, row.name(), kernel.profile(), stock);
                importsOnlyTheHub(ko, row.api());
            } catch (Refused no) {
                reasons.put(row.name(), no.getMessage());
                throw no;
            }
            files.put(row.sha256(), file);
            lines.add("ko " + row.name() + " " + row.sha256());
        }
        return files;
    }

    /** What is set with the load: the place of the modules at the hub, and the parameters that Core keeps for them. */
    private void settings(String pkg, List<KmodRows.Row> rows, List<String> lines) {
        int order = unit.installOrder(pkg);
        boolean hub = rows.stream().anyMatch(row -> row.api() > 0);
        if (hub && order > 0) for (KmodRows.Row row : rows) lines.add("order " + row.name() + " " + order);
        for (KmodRows.Row row : rows) {
            for (String key : row.params()) {
                String v = unit.get(PARAM + pkg + "." + row.name() + "." + key);
                if (v != null && VALUE.matcher(v).matches()) lines.add("param " + row.name() + " " + key + " " + v);
            }
        }
    }

    /** The files are good: they go to the loader, and then those of the build before this one that had more of them go out. */
    private Map<String, Object> load(String pkg, List<KmodRows.Row> rows, Kernel kernel, boolean auto, List<String> lines, Map<String, byte[]> files)
            throws Exception {
        List<String> names = rows.stream().map(KmodRows.Row::name).toList(), old = has(pkg);
        old.removeAll(names);
        List<String> all = new ArrayList<>(old);
        all.addAll(names);
        if (!unit.put(HAS + pkg, String.join(" ", all))) throw new Refused(CoreProtocol.KMOD_LOADER);      // before one is in: Core may die in between
        String why = ask(CoreProtocol.KMOD_LOAD, kernel, auto ? "auto" : "user", lines, files);
        if (why == null) {
            names.forEach(reasons::remove);
            unit.put(WANT + pkg, "1");
            outdated.remove(pkg);
            List<String> left = out(old);
            if (!left.isEmpty()) ask(CoreProtocol.KMOD_UNLOAD, kernel, "auto", left, Map.of());
        } else {
            for (String name : names) reasons.putIfAbsent(name, why);
        }
        note(pkg, all);
        if (owed(pkg)) debt.owe(Debt.FIRST_MS);         // no answer: they may be in, and the module has heard that they are not
        return answer(why, pkg);
    }

    /** Why the loader refused, if it did, and how the kernel modules of the package stand now. */
    private Map<String, Object> answer(String why, String pkg) {
        Map<String, Object> r = why == null ? new HashMap<>() : CoreCalls.refused(why);
        r.putAll(info(pkg));
        return r;
    }

    /** The loader has answered: {@code pkg} has those of {@code names} that are in. Without an answer all of them may be, and stay noted. */
    private void note(String pkg, List<String> names) {
        if (!told) return;
        String in = names.stream().filter(loaded::containsKey).collect(Collectors.joining(" "));
        if (in.isEmpty()) unit.remove(HAS + pkg);
        else unit.put(HAS + pkg, in);
    }

    /** {@code pkg} has kernel modules in, or may have, that nobody wants: it is gone or switched off, or its build of now has none for this kernel. */
    private boolean owed(String pkg) {
        return !has(pkg).isEmpty() && (outdated.contains(pkg) || !wanted(pkg) || !unit.installed(pkg));
    }

    /** The packages of {@link #owed}. */
    private List<String> owed() {
        return unit.keys(HAS).stream().map(key -> key.substring(HAS.length())).filter(this::owed).toList();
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
                // still owed
            }
        }
        if (!owed().isEmpty() && next < Debt.MAX_MS) debt.owe(next);
    }

    private List<String> has(String pkg) {
        String s = unit.get(HAS + pkg);
        return s == null || s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(" ")));
    }

    /** The loader's lines that take those of {@code names} out that are loaded, the last one first. */
    private List<String> out(List<String> names) {
        List<String> lines = new ArrayList<>();
        for (String name : names) if (loaded.containsKey(name)) lines.add(0, "unload " + name);
        return lines;
    }

    // ---- one file against the kernel

    private static KoFile read(byte[] file, String sha) throws Refused {
        if (!sha.equals(Signers.sha256Hex(file))) throw new Refused(CoreProtocol.KMOD_SHA);
        try {
            return KoFile.parse(file);
        } catch (KoFile.Bad x) {
            throw new Refused(CoreProtocol.KMOD_ELF);
        }
    }

    /** The kernel of {@code p} takes the module, and it is the one that it says: held against {@code stock}, a module of the vendor. */
    private static void fits(KoFile ko, String name, KernelProfiles.Profile p, KoFile stock) throws Refused {
        need(ko.is64 == p.is64() && ko.machine == (p.is64() ? KoFile.EM_AARCH64 : KoFile.EM_ARM), CoreProtocol.KMOD_ARCH);
        need(ko.thisModuleSize() == p.structModule(), CoreProtocol.KMOD_STRUCT_MODULE);
        need(ofKernel(ko, p), CoreProtocol.KMOD_MODULE_LAYOUT);
        need(stock.vermagicTail().equals(ko.vermagicTail()), CoreProtocol.KMOD_VERMAGIC);
        need(name.equals(ko.info("name")), CoreProtocol.KMOD_NAME);
        need(GPL.contains(ko.info("license")), CoreProtocol.KMOD_LICENSE);
    }

    /** It takes nothing from another module but the hub, and from the hub only what the {@code api} of its row has (0: no hub). */
    private static void importsOnlyTheHub(KoFile ko, int api) throws Refused {
        List<String> modules = api > 0 ? List.of(HUB_NAME) : List.of(), namespaces = api > 0 ? List.of(HUB_NAMESPACE) : List.of();
        need(modules.containsAll(ko.depends()), CoreProtocol.KMOD_VENDOR_IMPORT);
        need(namespaces.containsAll(ko.infos("import_ns")), CoreProtocol.KMOD_NAMESPACE);
        String own = HUB_SYMBOL_PREFIX + "v" + api + "_";
        need(ko.undefined().stream().noneMatch(s -> s.startsWith(HUB_SYMBOL_PREFIX) && (api == 0 || !s.startsWith(own))), CoreProtocol.KMOD_API);
        need(ko.depends().containsAll(modules), CoreProtocol.KMOD_API);
    }

    private static void need(boolean good, String why) throws Refused {
        if (!good) throw new Refused(why);
    }

    private static boolean ofKernel(KoFile ko, KernelProfiles.Profile p) {
        Long layout = ko.crc("module_layout");
        return layout != null && layout == p.moduleLayout();
    }

    /** A stock vendor module of this unit built for the profile's kernel (the same module_layout). */
    private KoFile stock(KernelProfiles.Profile p) throws Refused {
        List<byte[]> stock = unit.stockModules();
        if (stock != null) for (byte[] file : stock) {
            try {
                KoFile ko = KoFile.parse(file);
                if (ofKernel(ko, p) && ko.vermagicTail() != null) return ko;
            } catch (KoFile.Bad ignored) {
                // the next one
            }
        }
        throw new Refused(CoreProtocol.KMOD_REFERENCE);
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
        Kernel kernel;
        try {
            kernel = kernel();
        } catch (Refused no) {
            return CoreCalls.refused(no.getMessage());
        }
        refresh(kernel);
        if (!told) return CoreCalls.refused(CoreProtocol.KMOD_LOADER);      // nobody knows what is in, so nothing counts as out
        List<String> mine = has(pkg);                  // the package may be gone, and its rows with it
        for (KmodRows.Row row : rowsOf(pkg, kernel)) if (!mine.contains(row.name())) mine.add(row.name());
        List<String> lines = out(mine);
        boolean others = loaded.keySet().stream().anyMatch(name -> !HUB_NAME.equals(name) && !mine.contains(name));
        if (loaded.containsKey(HUB_NAME) && !others) lines.add("unload " + HUB_NAME);
        String why = lines.isEmpty() ? null : ask(CoreProtocol.KMOD_UNLOAD, kernel, "user", lines, Map.of());
        note(pkg, mine);
        return answer(why, pkg);
    }

    /**
     * The parameters of a kmod.param call, in their order: several (keys, values; level 15) or one (key, value). None when they
     * are not whole.
     */
    private static Map<String, String> wanted(Map<String, Object> args) {
        boolean several = args != null && (args.get(CoreProtocol.KEY_KEYS) != null || args.get(CoreProtocol.KEY_VALUES) != null);
        String[] keys = several ? CorePort.texts(args, CoreProtocol.KEY_KEYS) : new String[] {CorePort.s(args, CoreProtocol.KEY_KEY)};
        String[] values = several ? CorePort.texts(args, CoreProtocol.KEY_VALUES) : new String[] {CorePort.s(args, CoreProtocol.KEY_VALUE)};
        if (keys.length != values.length) return Map.of();
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < keys.length; i++) if (keys[i] == null || values[i] == null || m.put(keys[i], values[i]) != null) return Map.of();
        return m;
    }

    /** Keeps the parameters for every load and, when the module is loaded, sets them now, all in one request to the loader. */
    private Map<String, Object> param(String pkg, String name, Map<String, String> wanted) throws Exception {
        boolean whole = name != null && !wanted.isEmpty() && wanted.values().stream().allMatch(v -> VALUE.matcher(v).matches());
        if (!whole) return CoreCalls.refused(CoreProtocol.KMOD_PARAM_KEY);
        Kernel kernel;
        try {
            kernel = kernel();
        } catch (Refused no) {
            return CoreCalls.refused(no.getMessage());
        }
        KmodRows.Row row = rowsOf(pkg, kernel).stream().filter(r -> r.name().equals(name)).findFirst().orElse(null);
        if (row == null || !row.params().containsAll(wanted.keySet())) return CoreCalls.refused(CoreProtocol.KMOD_PARAM_KEY);
        List<String> lines = new ArrayList<>();
        wanted.forEach((key, value) -> {
            unit.put(PARAM + pkg + "." + name + "." + key, value);
            lines.add("param " + name + " " + key + " " + value);
        });
        refresh(kernel);
        if (!row.sha256().equals(loaded.get(name))) return CoreCalls.refused(CoreProtocol.KMOD_NOT_LOADED);
        return answer(ask(CoreProtocol.KMOD_PARAM, kernel, "user", lines, Map.of()), pkg);
    }

    /** The package was removed (not replaced): its kernel modules out, its wishes and parameters forgotten. What is still in stays noted. */
    public synchronized void removed(String pkg) {
        try {
            unload(pkg, true);
        } catch (Exception x) {
            // still owed
        }
        forget(pkg);
    }

    /** The package is switched off: its kernel modules out, its wishes and parameters kept for the day it is on again. */
    public synchronized void off(String pkg) {
        try {
            unload(pkg, false);
        } catch (Exception x) {
            // still owed
        }
    }

    private void forget(String pkg) {
        unit.remove(WANT + pkg);
        for (String k : unit.keys(PARAM + pkg + ".")) unit.remove(k);
    }

    /** After the boot completed (and after an update of a module): every module that wants its kernel modules, in. */
    public synchronized List<String> bootLoad() {
        try {
            refresh(kernel());
        } catch (Refused none) {
            return List.of();
        }
        List<String> done = new ArrayList<>();
        List<String> pkgs = unit.keys(WANT).stream().map(key -> key.substring(WANT.length())).sorted(Comparator.comparingInt(unit::installOrder)).toList();
        for (String pkg : pkgs) {
            if (!unit.installed(pkg)) {                       // removed while no Core was there to hear it
                forget(pkg);
                continue;
            }
            if (!wanted(pkg) || !unit.trusted(pkg)) continue;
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
        if (!wanted(pkg)) return;
        try {
            bring(pkg);
        } catch (Exception x) {
            // the module asks for them, or the next start of Core does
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
    private void refresh(Kernel kernel) {
        if (told) return;
        try {
            ask(CoreProtocol.KMOD_STATE, kernel, "auto", List.of(), Map.of());
        } catch (Exception x) {
            // not told
        }
    }

    /** One request to the loader. Null when it is done, or why not. */
    private String ask(String verb, Kernel kernel, String mode, List<String> lines, Map<String, byte[]> files) throws Exception {
        String req = verb + "-" + token();
        List<String> request = new ArrayList<>(List.of("req " + req, "core " + Math.max(0L, unit.coreVersion()), "profile " + kernel.profile().name(), "mode " + mode));
        request.addAll(lines);
        told = false;                                  // until this answer is there
        Result res = Result.parse(unit.ask(req, String.join("\n", request) + "\n", files), req);
        if (res == null) return CoreProtocol.KMOD_LOADER;
        told = true;
        loaded.clear();
        loaded.putAll(res.loaded);
        blocked.clear();
        blocked.addAll(res.blocked);
        disabled = res.disabled;
        reasons.putAll(res.failed);
        return res.ok() ? null : res.reason();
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
                    case "status" -> r.status = l.substring(7).trim();
                    case "disabled" -> r.disabled = w.length == 2 && "1".equals(w[1]);
                    case "loaded" -> { if (w.length == 3) r.loaded.put(w[1], w[2]); }
                    case "blocked" -> { if (w.length == 3) r.blocked.add(w[1] + " " + w[2]); }
                    case "failed" -> { if (w.length == 4) r.failed.put(w[1], w[3]); }
                    default -> { }
                }
            }
            return r.status.isEmpty() ? null : r;
        }
    }
}
