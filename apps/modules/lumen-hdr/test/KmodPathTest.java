// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Host tests of the way Lumen HDR gets into the kernel (sh test/run.sh): {@link LoadPath} on the answers of Cores of
 * every kind (no Core, an older level, no kmod, no loader in the image, kmod with and without a reason) and
 * {@link KmodLoader} against a scripted Core (the unit checked before Core is asked, the level's parameters in the
 * order of kmod.rows with enable last, a module not loaded yet taking them at its load, refusals and errors as failures,
 * Off, Core's state of the module, the module's stats line, the user's message for Core's reasons).
 */
public final class KmodPathTest {
    private static int pass, fail;

    private static void check(String name, boolean ok) {
        if (ok) pass++;
        else fail++;
        System.out.println((ok ? "ok   " : "FAIL ") + name);
    }

    public static void main(String[] args) throws Exception {
        String fixtures = args[0];
        table = Support.load(new String(Files.readAllBytes(new File(fixtures, "support.rows").toPath()),
                StandardCharsets.UTF_8));
        loadPath();
        kmodLoader();
        reasons();
        stats();
        System.out.println("KmodPathTest: " + pass + " ok, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    static Support.Table table;
    /** A unit of the fixture table's one row, drivers readable without root. */
    static final String UNIT = "model=M0001\nlumen=1.0.10-beta40\nkrel=5.15.0-test-g0123abcd\nmdis=0\n"
            + "drv_kdrv_xc=" + "a".repeat(64) + "\ndrv_utpa2k=" + "b".repeat(64) + "\ndrv_mik=" + "c".repeat(64)
            + "\nuid=10123\nloaded=0\n";

    static Map<String, Object> ok() {
        Map<String, Object> m = new HashMap<>();
        m.put(CoreProtocol.KEY_OK, true);
        return m;
    }

    static Map<String, Object> info(int api, String... caps) {
        Map<String, Object> m = ok();
        m.put(CoreProtocol.KEY_API, api);
        m.put(CoreProtocol.KEY_CAPABILITIES, caps);
        return m;
    }

    static Map<String, Object> with(Map<String, Object> m, String k, Object v) {
        m.put(k, v);
        return m;
    }

    static Map<String, Object> refused(String reason) {
        return with(with(ok(), CoreProtocol.KEY_REFUSED, true), CoreProtocol.KEY_REASON, reason);
    }

    static Map<String, Object> error(String why) {
        Map<String, Object> m = new HashMap<>();
        m.put(CoreProtocol.KEY_OK, false);
        m.put(CoreProtocol.KEY_ERROR, why);
        return m;
    }

    // ---- LoadPath ----------------------------------------------------------------------------------------------------

    static void loadPath() {
        Map<String, Object> kinfo = ok();
        check("no Core (a failed call): legacy", LoadPath.choose(error("no core"), null) == LoadPath.LEGACY_ROOT);
        check("no answer at all: legacy", LoadPath.choose(null, null) == LoadPath.LEGACY_ROOT);
        check("Core API 6 even with kmod listed: legacy",
                LoadPath.choose(info(6, "kmod"), kinfo) == LoadPath.LEGACY_ROOT);
        check("Core API 7 without kmod: legacy", LoadPath.choose(info(7, "light", "stereo"), kinfo) == LoadPath.LEGACY_ROOT);
        check("Core API 7 with kmod, kmod.info not answered: legacy",
                LoadPath.choose(info(7, "kmod"), null) == LoadPath.LEGACY_ROOT
                        && LoadPath.choose(info(7, "kmod"), error("x")) == LoadPath.LEGACY_ROOT);
        check("Core with kmod on an image without the loader: legacy",
                LoadPath.choose(info(7, "kmod"), with(ok(), CoreProtocol.KEY_REASON, CoreProtocol.KMOD_NO_LOADER))
                        == LoadPath.LEGACY_ROOT);
        check("Core API 7 with kmod and the loader: Core",
                LoadPath.choose(info(7, "light", "kmod"), kinfo) == LoadPath.CORE_KMOD);
        check("a newer Core: Core", LoadPath.choose(info(9, "kmod"), kinfo) == LoadPath.CORE_KMOD);
        check("kmod with another reason (no profile): Core, which says why",
                LoadPath.choose(info(7, "kmod"), with(ok(), CoreProtocol.KEY_REASON, CoreProtocol.KMOD_NO_PROFILE))
                        == LoadPath.CORE_KMOD);
        check("capabilities not a list: legacy",
                LoadPath.choose(with(info(7), CoreProtocol.KEY_CAPABILITIES, "kmod"), kinfo) == LoadPath.LEGACY_ROOT);
        check("API as a long: read", LoadPath.choose(with(info(7, "kmod"), CoreProtocol.KEY_API, 7L), kinfo)
                == LoadPath.CORE_KMOD);

        List<String> asked = new ArrayList<>();
        CorePort old = (op, a) -> {
            asked.add(op);
            return info(6, "light");
        };
        check("ask: an older Core is asked info only", LoadPath.ask(old) == LoadPath.LEGACY_ROOT
                && asked.equals(List.of(CoreProtocol.OP_INFO)));
        asked.clear();
        CorePort now = (op, a) -> {
            asked.add(op);
            return CoreProtocol.OP_INFO.equals(op) ? info(7, "kmod") : ok();
        };
        check("ask: a Core with kmod is asked info, then kmod.info", LoadPath.ask(now) == LoadPath.CORE_KMOD
                && asked.equals(List.of(CoreProtocol.OP_INFO, "kmod.info")));
    }

    // ---- KmodLoader --------------------------------------------------------------------------------------------------

    /** A scripted Core: every call recorded; answers by operation, kmod.param by its key. */
    static final class FakeCore implements CorePort {
        final List<String> calls = new ArrayList<>();
        final Map<String, Map<String, Object>> answers = new HashMap<>();
        final Map<String, String> params = new LinkedHashMap<>();
        Map<String, Object> paramAnswer = refused(CoreProtocol.KMOD_NOT_LOADED);

        @Override public Map<String, Object> call(String op, Map<String, Object> args) {
            calls.add(op);
            if (KmodLoader.PARAM.equals(op)) {
                if (!KmodLoader.NAME.equals(args.get(CoreProtocol.KEY_NAME))) return error("name");
                params.put((String) args.get(CoreProtocol.KEY_KEY), (String) args.get(CoreProtocol.KEY_VALUE));
                return paramAnswer;
            }
            Map<String, Object> r = answers.get(op);
            return r != null ? r : ok();
        }
    }

    static Map<String, Object> kinfo(String state, boolean on) {
        Map<String, Object> m = ok();
        m.put(CoreProtocol.KEY_PROFILE, "k192");
        m.put(CoreProtocol.KEY_NAMES, new String[] {"other", KmodLoader.NAME});
        m.put(CoreProtocol.KEY_STATES, new String[] {"loaded", state});
        m.put(CoreProtocol.KEY_REASONS, new String[] {"", state.equals("failed") ? "insmod" : ""});
        m.put(CoreProtocol.KEY_ON, on);
        return m;
    }

    interface Body {
        void run() throws Exception;
    }

    static KmodLoader.Failure failure(Body b) {
        try {
            b.run();
        } catch (KmodLoader.Failure f) {
            return f;
        } catch (Exception e) {
            return new KmodLoader.Failure(null, "unexpected " + e);
        }
        return null;
    }

    static void kmodLoader() throws Exception {
        FakeCore core = new FakeCore();
        core.answers.put(KmodLoader.INFO, kinfo("loaded", true));
        List<String> ran = new ArrayList<>();
        KmodLoader k = new KmodLoader(core, table, cmd -> {
            ran.add(cmd);
            return UNIT;
        });
        KmodLoader.State s = k.on("200");
        check("on: the probe of the table ran in the app's own shell", ran.equals(List.of(table.probe)));
        check("on: the level's parameters in kmod.rows order, enable last, then the load, then the state",
                new ArrayList<>(core.params.keySet()).equals(List.of("mode", "panel_dnits", "target_dnits", "meta_mode",
                        "knee_pct", "knee_min_pct", "end_slope_pct", "enable"))
                        && core.calls.get(core.calls.size() - 2).equals(KmodLoader.LOAD)
                        && core.calls.get(core.calls.size() - 1).equals(KmodLoader.INFO)
                        && core.calls.indexOf(KmodLoader.LOAD) == 8);
        check("on 200: curve 3, 200 nits panel and target, highlights from the stream, on",
                core.params.equals(KmodLoader.params("200")) && "3".equals(core.params.get("mode"))
                        && "2000".equals(core.params.get("panel_dnits")) && "2000".equals(core.params.get("target_dnits"))
                        && "1".equals(core.params.get("meta_mode")) && "1".equals(core.params.get("enable")));
        check("on: Core's state of this module (not the other one)", s.loaded() && s.on && s.profile.equals("k192"));
        check("340: 340.5 nits", "3405".equals(KmodLoader.params("340").get("panel_dnits"))
                && "3405".equals(KmodLoader.params("340").get("target_dnits")));
        check("any other level: 340", KmodLoader.params("x").equals(KmodLoader.params("340")));

        core.calls.clear();
        core.paramAnswer = ok();
        k.on("340");
        check("on while loaded: parameters set live, the load once more (the loader keeps a loaded build)",
                core.calls.indexOf(KmodLoader.LOAD) == 8 && "3405".equals(core.params.get("panel_dnits")));

        core.calls.clear();
        core.paramAnswer = refused(CoreProtocol.KMOD_PARAM_KEY);
        KmodLoader.Failure f = failure(() -> k.on("200"));
        check("a parameter Core refuses for another reason: failure, no load",
                f != null && f.verdict == null && f.reason.equals(CoreProtocol.KMOD_PARAM_KEY)
                        && !core.calls.contains(KmodLoader.LOAD));

        core.paramAnswer = refused(CoreProtocol.KMOD_NOT_LOADED);
        core.answers.put(KmodLoader.LOAD, refused(CoreProtocol.KMOD_NO_BUILD));
        f = failure(() -> k.on("200"));
        check("the load refused: failure with Core's reason", f != null && f.reason.equals(CoreProtocol.KMOD_NO_BUILD));
        core.answers.put(KmodLoader.LOAD, error("no answer"));
        f = failure(() -> k.on("200"));
        check("a failed call: failure with Core's error", f != null && f.reason.equals("no answer"));
        core.answers.remove(KmodLoader.LOAD);

        for (String[] unit : new String[][] {{"MODEL", "M0001", "M0009"}, {"KERNEL", "g0123abcd", "g9999abcd"},
                {"DRIVER", "a".repeat(64), "d".repeat(64)}, {"MODULES_DISABLED", "mdis=0", "mdis=1"}}) {
            FakeCore c2 = new FakeCore();
            KmodLoader k2 = new KmodLoader(c2, table, cmd -> UNIT.replace(unit[1], unit[2]));
            f = failure(() -> k2.on("200"));
            check("a unit off the proven sets (" + unit[0] + "): refused before Core is asked",
                    f != null && f.verdict == Support.Verdict.valueOf(unit[0]) && c2.calls.isEmpty());
        }
        FakeCore c3 = new FakeCore();
        KmodLoader k3 = new KmodLoader(c3, table, cmd -> UNIT.replaceAll("drv_([a-z_0-9]+)=[0-9a-f]+", "drv_$1="));
        f = failure(() -> k3.on("200"));
        check("drivers this app cannot read: refused (no root on this path), Core not asked",
                f != null && f.verdict == Support.Verdict.NEED_ROOT && c3.calls.isEmpty());
        KmodLoader k4 = new KmodLoader(c3, table, cmd -> {
            throw new IOException("sh gone");
        });
        f = failure(() -> k4.on("200"));
        check("the probe fails: failure, Core not asked", f != null && f.reason.startsWith("probe:") && c3.calls.isEmpty());

        core.calls.clear();
        core.answers.put(KmodLoader.INFO, kinfo("off", false));
        s = k.off();
        check("off: Core unloads, then its state", core.calls.equals(List.of(KmodLoader.UNLOAD, KmodLoader.INFO))
                && !s.loaded() && !s.on);
        core.answers.put(KmodLoader.UNLOAD, refused(CoreProtocol.KMOD_LOADER));
        f = failure(k::off);
        check("off refused: failure", f != null && f.reason.equals(CoreProtocol.KMOD_LOADER));

        core.answers.put(KmodLoader.INFO, kinfo("blocked", true));
        s = k.state();
        check("state: blocked after a crash", s.blocked() && !s.loaded());
        core.answers.put(KmodLoader.INFO, kinfo("failed", false));
        s = k.state();
        check("state: failed with the loader's word", s.state.equals("failed") && s.why.equals("insmod"));
        core.answers.put(KmodLoader.INFO, error("gone"));
        s = k.state();
        check("state of a Core that does not answer: nothing loaded, its error", !s.loaded() && s.reason.equals("gone"));
        Map<String, Object> other = ok();
        other.put(CoreProtocol.KEY_NAMES, new String[] {"other"});
        other.put(CoreProtocol.KEY_STATES, new String[] {"loaded"});
        core.answers.put(KmodLoader.INFO, other);
        check("state without this module: not loaded", !k.state().loaded());
    }

    // ---- messages and stats ------------------------------------------------------------------------------------------

    static void reasons() {
        for (String r : new String[] {CoreProtocol.KMOD_NO_PROFILE, CoreProtocol.KMOD_NO_BUILD, CoreProtocol.KMOD_ARCH,
                CoreProtocol.KMOD_STRUCT_MODULE, CoreProtocol.KMOD_MODULE_LAYOUT, CoreProtocol.KMOD_VERMAGIC,
                CoreProtocol.KMOD_NO_HUB, CoreProtocol.KMOD_API, CoreProtocol.KMOD_REFERENCE, "hub_sha"}) {
            check("Core's " + r + ": another kernel", KmodLoader.verdictOf(r) == Support.Verdict.KERNEL);
        }
        check("module loading off", KmodLoader.verdictOf(CoreProtocol.KMOD_MODULES_DISABLED)
                == Support.Verdict.MODULES_DISABLED);
        for (String r : new String[] {CoreProtocol.KMOD_BLOCKED, "insmod", "oops", CoreProtocol.KMOD_SHA, "", null}) {
            check("Core's " + r + ": shown as it is", KmodLoader.verdictOf(r) == null);
        }
    }

    static void stats() {
        String line = "enable 1 mode 3 hdr_type 2 hdr10_type -1 hdr10 1 set 1 written 1 pq_active 1 refused 0\ncalls 9\n";
        KmodLoader.Now n = KmodLoader.now(line);
        check("stats: HDR10 with the curve in force", n != null && n.hdr10 && n.active);
        n = KmodLoader.now(line.replace("pq_active 1", "pq_active 0"));
        check("stats: HDR10, curve not yet in force", n != null && n.hdr10 && !n.active);
        n = KmodLoader.now(line.replace("hdr10 1", "hdr10 0"));
        check("stats: no HDR10 (never active)", n != null && !n.hdr10 && !n.active);
        n = KmodLoader.now(line.replace("enable 1", "enable 0"));
        check("stats: switched off in the module: not active", n != null && !n.active);
        check("stats unreadable or another file: nothing", KmodLoader.now(null) == null && KmodLoader.now("") == null
                && KmodLoader.now("calls 9 hdr10_calls 1\n") == null);
    }
}
