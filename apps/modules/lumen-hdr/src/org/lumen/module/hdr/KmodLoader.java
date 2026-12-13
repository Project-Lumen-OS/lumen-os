// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen HDR through Lumen Core's capability kmod (Core API 7, {@link LoadPath#CORE_KMOD}): the kernel module is the hub
 * client the vendor module gives (assets/lumen_kmod/kmod.rows and its .ko). Core checks it against this unit's kernel,
 * the image's root loader loads it with the Lumen kernel hub first, sets the parameters this class asks for and loads it
 * again after every power-on until Off. No adb, no root of this app, no debugging setting. Before it asks Core, the unit
 * is checked against the proven sets ({@link Support}, the same table as the legacy path) with the probe in this app's
 * own shell: model, kernel, the three vendor display drivers. Off = Core unloads it (the hub puts the vendor curve back
 * byte for byte); removing the module makes Core unload it too. Plain Java: the host tests run it against a fake Core.
 */
final class KmodLoader {
    /** The kernel module's name in kmod.rows (its .modinfo name). */
    static final String NAME = "lumen_hdr";
    static final String PARAM = CoreProtocol.CAP_KMOD + CoreProtocol.CAPABILITY_SEPARATOR + CoreProtocol.KMOD_PARAM;
    static final String LOAD = CoreProtocol.CAP_KMOD + CoreProtocol.CAPABILITY_SEPARATOR + CoreProtocol.KMOD_LOAD;
    static final String UNLOAD = CoreProtocol.CAP_KMOD + CoreProtocol.CAPABILITY_SEPARATOR + CoreProtocol.KMOD_UNLOAD;
    static final String INFO = LoadPath.KMOD_INFO;
    /** Core's state of a loaded module and of one the loader blocked after a crash (kmod.info). */
    static final String LOADED = "loaded", BLOCKED = "blocked";
    /** The module's status file (world-readable sysfs; first line "enable N mode N ... hdr10 N ... pq_active N"). */
    static final String STATS = "/sys/kernel/lumen_hdr/stats";
    /** The screen peak of a level in tenths of a nit: 200 (brighter mid tones) or 340.5 (the panel value of HDR.ini). */
    static final String DNITS_200 = "2000", DNITS_340 = "3405";

    /** This app's own shell (no root): runs the Support probe. */
    interface Shell {
        String run(String cmd) throws IOException;
    }

    /** Why Lumen HDR is not on: the unit (a Support verdict) or Core's reason (a refusal, an error, no answer). */
    static final class Failure extends Exception {
        private static final long serialVersionUID = 1L;
        final Support.Verdict verdict;
        final String reason;

        Failure(Support.Verdict verdict, String reason) {
            super(verdict != null ? verdict.name() : reason);
            this.verdict = verdict;
            this.reason = reason == null ? "" : reason;
        }
    }

    /** What Core says about this module's kernel module now (kmod.info). */
    static final class State {
        final String profile, reason, state, why;
        final boolean on;

        State(String profile, String reason, String state, String why, boolean on) {
            this.profile = profile;
            this.reason = reason;
            this.state = state;
            this.why = why;
            this.on = on;
        }

        boolean loaded() { return LOADED.equals(state); }

        boolean blocked() { return BLOCKED.equals(state); }
    }

    /** What the loaded module does now (its stats file): HDR10 on screen, the Lumen curve in force. */
    static final class Now {
        final boolean hdr10, active;

        Now(boolean hdr10, boolean active) {
            this.hdr10 = hdr10;
            this.active = active;
        }
    }

    private final CorePort core;
    private final Support.Table table;
    private final Shell shell;
    Support.Facts facts;

    KmodLoader(CorePort core, Support.Table table, Shell shell) {
        this.core = core;
        this.table = table;
        this.shell = shell;
    }

    /**
     * The parameters of a level, in the order of kmod.rows (Core sets them after a load in that order: the curve's
     * settings first, enable last): the scene adaptive curve, the screen peak of the level, the stream's MaxCLL /
     * mastering peak capping the scene peak, knee 200 %, knee floor 25 %, end slope 85 %, on.
     */
    static Map<String, String> params(String level) {
        String n = "200".equals(level) ? DNITS_200 : DNITS_340;
        Map<String, String> p = new LinkedHashMap<>();
        p.put("mode", "3");
        p.put("panel_dnits", n);
        p.put("target_dnits", n);
        p.put("meta_mode", "1");
        p.put("knee_pct", "200");
        p.put("knee_min_pct", "25");
        p.put("end_slope_pct", "85");
        p.put("enable", "1");
        return p;
    }

    /** The unit against the proven sets, without root (the vendor drivers are world-readable files). */
    Support.Match check() throws Failure {
        try {
            facts = Support.parse(shell.run(table.probe));
        } catch (IOException e) {
            throw new Failure(null, "probe: " + e.getMessage());
        }
        return Support.match(table, facts);
    }

    /** Core's kmod.info for this module. */
    State state() {
        Map<String, Object> r = core.call(INFO, new HashMap<>());
        String profile = str(r, CoreProtocol.KEY_PROFILE), reason = str(r, CoreProtocol.KEY_REASON);
        String st = "", why = "";
        Object names = r == null ? null : r.get(CoreProtocol.KEY_NAMES);
        Object states = r == null ? null : r.get(CoreProtocol.KEY_STATES);
        Object whys = r == null ? null : r.get(CoreProtocol.KEY_REASONS);
        if (names instanceof String[] && states instanceof String[]) {
            String[] n = (String[]) names, s = (String[]) states;
            String[] w = whys instanceof String[] ? (String[]) whys : new String[0];
            for (int k = 0; k < n.length && k < s.length; k++) {
                if (!NAME.equals(n[k])) continue;
                st = s[k] == null ? "" : s[k];
                why = k < w.length && w[k] != null ? w[k] : "";
            }
        }
        if (!CorePort.ok(r)) reason = str(r, CoreProtocol.KEY_ERROR);
        return new State(profile, reason, st, why, CorePort.b(r, CoreProtocol.KEY_ON));
    }

    /**
     * On at a level: the unit checked against the proven sets first (nothing is asked of Core on a unit that fails it),
     * the level's parameters handed to Core (Core keeps them; a module not loaded yet takes them at its load), then the
     * load. Returns Core's state after it.
     */
    State on(String level) throws Failure {
        Support.Match m = check();
        if (m.verdict != Support.Verdict.OK) throw new Failure(m.verdict, "");
        for (Map.Entry<String, String> e : params(level).entrySet()) {
            Map<String, Object> a = new HashMap<>();
            a.put(CoreProtocol.KEY_NAME, NAME);
            a.put(CoreProtocol.KEY_KEY, e.getKey());
            a.put(CoreProtocol.KEY_VALUE, e.getValue());
            refusal(core.call(PARAM, a), CoreProtocol.KMOD_NOT_LOADED);
        }
        refusal(core.call(LOAD, new HashMap<>()), null);
        return state();
    }

    /** Off: Core unloads it (and the hub when nothing else needs it) and no longer loads it after a power-on. */
    State off() throws Failure {
        refusal(core.call(UNLOAD, new HashMap<>()), null);
        return state();
    }

    /** A failed call or a refusal (but {@code allowed}) as a Failure. */
    private static void refusal(Map<String, Object> r, String allowed) throws Failure {
        if (!CorePort.ok(r)) throw new Failure(null, str(r, CoreProtocol.KEY_ERROR));
        if (!CorePort.b(r, CoreProtocol.KEY_REFUSED)) return;
        String why = str(r, CoreProtocol.KEY_REASON);
        if (allowed != null && allowed.equals(why)) return;
        throw new Failure(null, why);
    }

    /**
     * The Support verdict a Core reason stands for, for the user's message: the kernel (no profile or build for it, the
     * file does not fit it, no hub of the API), module loading off; null for the others (shown as they are).
     */
    static Support.Verdict verdictOf(String reason) {
        if (reason == null) return null;
        switch (reason) {
            case CoreProtocol.KMOD_MODULES_DISABLED:
                return Support.Verdict.MODULES_DISABLED;
            case CoreProtocol.KMOD_NO_PROFILE: case CoreProtocol.KMOD_NO_BUILD: case CoreProtocol.KMOD_ARCH:
            case CoreProtocol.KMOD_STRUCT_MODULE: case CoreProtocol.KMOD_MODULE_LAYOUT: case CoreProtocol.KMOD_VERMAGIC:
            case CoreProtocol.KMOD_NO_HUB: case CoreProtocol.KMOD_API: case CoreProtocol.KMOD_REFERENCE:
                return Support.Verdict.KERNEL;
            default:
                return reason.startsWith("hub_") ? Support.Verdict.KERNEL : null;
        }
    }

    /** The stats file's first line read, null when it is not the module's (absent, unreadable, another format). */
    static Now now(String stats) {
        if (stats == null) return null;
        String[] w = stats.split("\n", 2)[0].trim().split(" +");
        Map<String, String> v = new HashMap<>();
        for (int k = 0; k + 1 < w.length; k += 2) v.put(w[k], w[k + 1]);
        if (!v.containsKey("hdr10") || !v.containsKey("pq_active") || !v.containsKey("enable")) return null;
        boolean hdr10 = "1".equals(v.get("hdr10"));
        return new Now(hdr10, hdr10 && "1".equals(v.get("enable")) && "1".equals(v.get("pq_active")));
    }

    private static String str(Map<String, Object> r, String k) {
        Object v = r == null ? null : r.get(k);
        return v instanceof String ? (String) v : "";
    }
}
