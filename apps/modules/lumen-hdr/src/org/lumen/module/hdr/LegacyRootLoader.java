// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.IOException;

/**
 * The legacy path (LoadPath.LEGACY_ROOT: images without Lumen Core's kmod): the once-per-boot root step, over the
 * unit's own adbd: check the unit (model, kernel, the three vendor display
 * drivers, against the rows of {@link Support.Table}), adb root, copy the module and the guard to /dev/lhdr (tmpfs)
 * and check both hashes, start the guard (it leaves adbd's process group), then adb unroot. Nothing is written to a partition, /data outside the app's own
 * files, a persistent property or a setting. Pure Java: the tests drive it with a scripted adbd.
 */
final class LegacyRootLoader {
    /** One authenticated connection to adbd (one per adbd run: root: and unroot: restart adbd). */
    interface Conn {
        String shell(String cmd) throws IOException;

        String service(String name) throws IOException;

        void close();
    }

    /** Connects and authenticates (the unit may show its "Allow debugging?" prompt first). */
    interface Adb {
        Conn open() throws IOException;
    }

    interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    enum Step { CONNECT, CHECK, ROOT, STAGE, GUARD, UNROOT, DONE }

    interface Progress {
        void step(Step s);
    }

    enum Reason { NO_ADB, AUTH, UNSUPPORTED, ROOT_REFUSED, STAGE, GUARD, STILL_LOADED }

    static final class Failure extends Exception {
        final Reason reason;
        final String detail;

        Failure(Reason reason, String detail) {
            super(reason + ": " + detail);
            this.reason = reason;
            this.detail = detail == null ? "" : detail.trim();
        }
    }

    static final String D = "/dev/lhdr", GUARD = "lumen_hdr_guard.sh";
    /** How long adbd may take to come back after root: / unroot: (it restarts). */
    static final int RECONNECT_TRIES = 20;

    private final Support.Table table;
    private final Adb adb;
    private final Sleeper sleeper;
    private final String filesDir, appDir;
    Support.Facts facts;
    Support.Match match;

    LegacyRootLoader(Support.Table table, Adb adb, Sleeper sleeper, String filesDir, String appDir) {
        if (!safe(filesDir) || !safe(appDir)) throw new IllegalArgumentException("unexpected app path");
        this.table = table;
        this.adb = adb;
        this.sleeper = sleeper;
        this.filesDir = filesDir;
        this.appDir = appDir;
    }

    /** Paths go into root shell commands: only plain path characters. */
    static boolean safe(String path) { return path != null && path.matches("/[A-Za-z0-9/._-]+"); }

    private Conn open() throws Failure {
        try {
            return adb.open();
        } catch (AdbClient.AuthRefused e) {
            throw new Failure(Reason.AUTH, e.getMessage());
        } catch (IOException e) {
            throw new Failure(Reason.NO_ADB, e.getMessage());
        }
    }

    private Support.Match probe(Conn c) throws Failure {
        try {
            facts = Support.parse(c.shell(table.probe));
        } catch (IOException e) {
            throw new Failure(Reason.NO_ADB, e.getMessage());
        }
        match = Support.match(table, facts);
        return match;
    }

    /** The unit check alone (no root): OK, NEED_ROOT (drivers are checked as root at the start) or why not. */
    Support.Match check(Progress p) throws Failure {
        p.step(Step.CONNECT);
        Conn c = open();
        try {
            p.step(Step.CHECK);
            return probe(c);
        } finally {
            c.close();
        }
    }

    /** Starts the guard for this boot. guardSha = sha256 of the guard file the app wrote into its files dir. */
    void start(String guardSha, Progress p) throws Failure {
        p.step(Step.CONNECT);
        Conn c = open();
        try {
            p.step(Step.CHECK);
            Support.Match m = probe(c);
            if (m.verdict != Support.Verdict.OK && m.verdict != Support.Verdict.NEED_ROOT) {
                throw new Failure(Reason.UNSUPPORTED, m.verdict.name());
            }
            boolean wasRoot = facts.root();
            if (!wasRoot) {
                p.step(Step.ROOT);
                c = root(c);
            }
            if (m.verdict == Support.Verdict.NEED_ROOT) {
                m = probe(c);
                if (m.verdict != Support.Verdict.OK) throw new Failure(Reason.UNSUPPORTED, m.verdict.name());
            }
            p.step(Step.STAGE);
            String out = run(c, stageCommand(m.row, guardSha));
            if (!out.contains("LHDR_STAGED")) throw new Failure(Reason.STAGE, out);
            p.step(Step.GUARD);
            out = run(c, guardCommand(m.row));
            if (!out.contains("LHDR_GUARD_OK")) throw new Failure(Reason.GUARD, out);
            if (!wasRoot) {
                p.step(Step.UNROOT);
                unroot(c);
                c = null;
            }
            p.step(Step.DONE);
        } finally {
            if (c != null) c.close();
        }
    }

    /** Without a guard (it was not started by this app this boot): disable and unload directly, as root. */
    void offDirect(Progress p) throws Failure {
        p.step(Step.CONNECT);
        Conn c = open();
        try {
            p.step(Step.CHECK);
            probe(c);
            if (!facts.loaded()) {
                p.step(Step.DONE);
                return;
            }
            boolean wasRoot = facts.root();
            if (!wasRoot) {
                p.step(Step.ROOT);
                c = root(c);
            }
            String out = run(c, OFF_COMMAND);
            if (!out.contains("LHDR_OFF")) throw new Failure(Reason.STILL_LOADED, out);
            if (!wasRoot) {
                p.step(Step.UNROOT);
                unroot(c);
                c = null;
            }
            p.step(Step.DONE);
        } finally {
            if (c != null) c.close();
        }
    }

    static final String OFF_COMMAND = "P=/sys/module/lumen_hdr/parameters; if [ -d $P ]; then echo 0 > $P/enable;"
            + " sleep 1; rmmod lumen_hdr; fi; if [ -d /sys/module/lumen_hdr ]; then echo LHDR_STILL; else echo LHDR_OFF; fi";

    private static String run(Conn c, String cmd) throws Failure {
        try {
            return c.shell(cmd);
        } catch (IOException e) {
            throw new Failure(Reason.NO_ADB, e.getMessage());
        }
    }

    /** adb root, then a new connection to the restarted adbd that must be root. */
    private Conn root(Conn c) throws Failure {
        String out;
        try {
            out = c.service("root:");
        } catch (IOException e) {
            out = "";
        } finally {
            c.close();
        }
        if (!out.isEmpty() && !out.contains("restarting adbd as root") && !out.contains("already running as root")) {
            throw new Failure(Reason.ROOT_REFUSED, out);
        }
        Conn r = reconnect();
        String id;
        try {
            id = r.shell("id -u").trim();
        } catch (IOException e) {
            r.close();
            throw new Failure(Reason.NO_ADB, e.getMessage());
        }
        if (!"0".equals(id)) {
            r.close();
            throw new Failure(Reason.ROOT_REFUSED, out.isEmpty() ? "uid " + id : out);
        }
        return r;
    }

    /** adb unroot: adbd as it was before the app (best effort: the guard is already running). */
    private void unroot(Conn c) {
        try {
            c.service("unroot:");
        } catch (IOException ignored) {
            // adbd restarts while answering
        } finally {
            c.close();
        }
    }

    private Conn reconnect() throws Failure {
        Failure last = null;
        for (int i = 0; i < RECONNECT_TRIES; i++) {
            try {
                sleeper.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Failure(Reason.NO_ADB, "interrupted");
            }
            try {
                return open();
            } catch (Failure f) {
                if (f.reason == Reason.AUTH) throw f;
                last = f;
            }
        }
        throw last != null ? last : new Failure(Reason.NO_ADB, "adbd did not come back");
    }

    /**
     * Stops an older guard of this app (only a process whose command line names the guard: a stale pid may belong to
     * anything else by now), copies the module and the guard into /dev/lhdr and checks both hashes.
     */
    String stageCommand(Support.Row row, String guardSha) {
        if (!row.assetSha.matches("[0-9a-f]{64}") || !guardSha.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("bad hash");
        }
        String f = filesDir;
        return "D=" + D + "; if [ -f $D/guard.pid ]; then p=$(cat $D/guard.pid);"
                + " if tr '\\0' ' ' < /proc/$p/cmdline 2>/dev/null | grep -q " + GUARD + "; then kill $p;"
                + " n=0; while [ -d /proc/$p ] && [ $n -lt 10 ]; do sleep 1; n=$((n+1)); done; fi; fi;"
                + " mkdir -p $D && chmod 700 $D && cp '" + f + "/" + row.asset + "' $D/lumen_hdr.ko && cp '" + f + "/"
                + GUARD + "' $D/" + GUARD + " && chmod 600 $D/lumen_hdr.ko $D/" + GUARD
                + " && [ \"$(sha256sum $D/lumen_hdr.ko | cut -d' ' -f1)\" = " + row.assetSha + " ]"
                + " && [ \"$(sha256sum $D/" + GUARD + " | cut -d' ' -f1)\" = " + guardSha + " ] && echo LHDR_STAGED";
    }

    /** Starts the guard detached (its own session, stdio closed) and checks that it runs. */
    String guardCommand(Support.Row row) {
        if (!row.kernel.matches("[A-Za-z0-9._-]+") || !row.drivers().matches("[0-9a-f,]+")) {
            throw new IllegalArgumentException("bad row");
        }
        String args = "'" + filesDir + "' '" + appDir + "' " + row.assetSha + " '" + row.kernel + "' " + row.drivers();
        return "D=" + D + "; rm -f $D/guard.pid; ( if command -v setsid >/dev/null; then exec setsid sh $D/" + GUARD
                + " " + args + "; else exec sh $D/" + GUARD + " " + args + "; fi ) </dev/null >/dev/null 2>&1 &"
                + " n=0; while [ ! -s $D/guard.pid ] && [ $n -lt 10 ]; do sleep 1; n=$((n+1)); done;"
                + " p=$(cat $D/guard.pid 2>/dev/null); if [ -n \"$p\" ] && tr '\\0' ' ' < /proc/$p/cmdline 2>/dev/null"
                + " | grep -q " + GUARD + "; then echo LHDR_GUARD_OK $p; else echo LHDR_GUARD_FAILED; fi";
    }
}
