// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * dv_black (Core API 11) over a fake unit that behaves like the vendor's DV parser and the image's bridge: the vendor
 * keeps a table (Tmax of its DV screen size, Tmin it read once), writes it into the user file on each rebuild and then
 * reads the file back as its DM target; the bridge's layer is one writable or read-only copy of every user file. The
 * corrected floor reaches the DM with the vendor's own size, the real files never change, stock comes back on set
 * stock, back and the holder's death, a screen size change keeps the floor, every refusal leaves nothing behind.
 */
class DvBlackCapTest {
    static final Object A = "module-a", B = "module-b";

    static byte[] user(String tmax, String tmin) {
        return DvTargetTest.user(tmax, tmin);
    }

    static String text(byte[] b) {
        return new String(b, StandardCharsets.US_ASCII);
    }

    /** The vendor (its table, its DM) and the bridge (stock copies, the layer) of one unit. */
    static class Fake implements DvBlackCap.Unit {
        final Map<String, byte[]> real = new TreeMap<>();
        /** the layer over the real files: null none */
        Map<String, byte[]> layer;
        boolean ro, noVerbs, openFails, sealRefused, rebuildRefused, staleFlag, writeRefusedSeen;
        /** the vendor's table: the Tmax of its DV screen size; its Tmin as read at its start */
        String size = "307.5000", tableTmin = "0.1000";
        /** what the DM aims at now: the Tmin lines of the file the vendor read last */
        final Map<String, double[]> dm = new TreeMap<>();
        int edidFloor = -1, rebuilds;
        final List<String> trace = new ArrayList<>();

        Fake() {
            real.put("dolby_user_01.txt", user("307.5000", "0.1000"));
            real.put("dolby_user_02.txt", user("307.5000", "0.1000"));
        }

        Map<String, byte[]> view() {
            return layer != null ? layer : real;
        }

        @Override public Map<String, byte[]> stock() {
            trace.add("stock");
            Map<String, byte[]> m = new TreeMap<>();
            for (Map.Entry<String, byte[]> e : real.entrySet()) m.put(e.getKey(), e.getValue().clone());
            return m;
        }

        @Override public int open() {
            trace.add("open");
            if (noVerbs || openFails) return -1;
            if (layer == null) {
                layer = new TreeMap<>();
                for (Map.Entry<String, byte[]> e : real.entrySet()) layer.put(e.getKey(), e.getValue().clone());
            }
            ro = false;
            return layer.size();
        }

        /** libdvpqcfg cmd 3: the table into each user file (fails on a read-only layer), then genBin reads them. */
        @Override public boolean rebuild() {
            trace.add("rebuild");
            rebuilds++;
            if (rebuildRefused) return false;
            Map<String, byte[]> v = view();
            for (String n : new ArrayList<>(v.keySet())) {
                if (layer != null && ro) writeRefusedSeen = true;        // fopen "w" fails: the vendor logs and goes on
                else v.put(n, user(size, tableTmin));
                dm.put(n, DvTarget.tmins(v.get(n)));
            }
            return true;
        }

        @Override public Map<String, byte[]> top() {
            trace.add("top");
            Map<String, byte[]> m = new TreeMap<>();
            if (layer != null) for (Map.Entry<String, byte[]> e : layer.entrySet()) m.put(e.getKey(), e.getValue().clone());
            return m;
        }

        @Override public boolean seal(Map<String, byte[]> files) {
            trace.add("seal");
            if (sealRefused || layer == null) return false;
            for (Map.Entry<String, byte[]> f : files.entrySet()) {
                if (!layer.containsKey(f.getKey()) || !DvTarget.allowed(layer.get(f.getKey()), f.getValue())) return false;
            }
            for (Map.Entry<String, byte[]> f : files.entrySet()) layer.put(f.getKey(), f.getValue().clone());
            ro = true;
            return true;
        }

        @Override public int layered() {
            return noVerbs ? -1 : layer == null ? 0 : layer.size();
        }

        @Override public String floor(int code) {
            trace.add("floor " + code);
            edidFloor = code;
            return null;
        }

        @Override public boolean stale() {
            return staleFlag;
        }

        @Override public void stale(boolean on) {
            staleFlag = on;
        }

        /** A restart: the layer and the DM go, the vendor's table is read from the real files. */
        void restart() {
            layer = null;
            ro = false;
            dm.clear();
            tableTmin = text(real.values().iterator().next()).contains("Tmin = 0.1000") ? "0.1000" : "?";
        }
    }

    final Fake u = new Fake();
    final Map<String, byte[]> realAtStart = copy(u.real);
    final DvBlackCap cap = new DvBlackCap(u);

    static Map<String, byte[]> copy(Map<String, byte[]> m) {
        Map<String, byte[]> c = new TreeMap<>();
        for (Map.Entry<String, byte[]> e : m.entrySet()) c.put(e.getKey(), e.getValue().clone());
        return c;
    }

    static Map<String, Object> args(String k, Object v) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put(k, v);
        return a;
    }

    Map<String, Object> set(String v, Object client) {
        return cap.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, v), client);
    }

    Map<String, Object> info(Object client) {
        return cap.call(CoreProtocol.DV_BLACK_INFO, new LinkedHashMap<>(), client);
    }

    void realNeverChanged() {
        assertThat(u.real.keySet()).isEqualTo(realAtStart.keySet());
        for (String n : realAtStart.keySet()) assertThat(u.real.get(n)).isEqualTo(realAtStart.get(n));
    }

    void dmAims(double tmin) {
        assertThat(u.dm).isNotEmpty();
        for (double[] v : u.dm.values()) for (double x : v) assertThat(x).isEqualTo(tmin);
    }

    @Test void correctedReachesTheDmWithTheVendorsOwnSize() {
        Map<String, Object> r = set(DvBlackCap.CORRECTED, A);
        assertThat(r.get(CoreProtocol.KEY_REFUSED)).isNull();
        assertThat(r.get(CoreProtocol.KEY_VALUE)).isEqualTo(DvBlackCap.CORRECTED);
        assertThat(r.get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_TMIN)).isEqualTo("0.0050");
        assertThat(r.get(CoreProtocol.KEY_FILES)).isEqualTo(2);
        assertThat(u.trace).containsExactly("stock", "open", "rebuild", "top", "seal", "rebuild", "floor 3").inOrder();
        assertThat(u.ro).isTrue();
        assertThat(u.writeRefusedSeen).isTrue();                     // the vendor's write after the seal hit RAM, read-only
        dmAims(DvTarget.CORRECTED);
        for (byte[] f : u.layer.values()) assertThat(f).isEqualTo(user("307.5000", "0.0050"));
        assertThat(u.edidFloor).isEqualTo(3);
        assertThat(cap.applied()).isEqualTo(DvBlackCap.CORRECTED);
        assertThat(cap.holder()).isEqualTo(A);
        assertThat(info(B).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        realNeverChanged();
    }

    @Test void stockComesBackInTheLayer() {
        set(DvBlackCap.CORRECTED, A);
        Map<String, Object> r = set(DvBlackCap.STOCK, A);
        assertThat(r.get(CoreProtocol.KEY_VALUE)).isEqualTo(DvBlackCap.STOCK);
        dmAims(0.1);
        for (byte[] f : u.layer.values()) assertThat(f).isEqualTo(user("307.5000", "0.1000"));
        assertThat(u.edidFloor).isEqualTo(-1);
        assertThat(cap.holder()).isNull();
        assertThat(u.layer).isNotNull();                             // never unbound before a restart
        realNeverChanged();
    }

    @Test void backAndTheHoldersDeathGiveStockBack() {
        set(DvBlackCap.CORRECTED, A);
        cap.call(CoreProtocol.DV_BLACK_BACK, new LinkedHashMap<>(), A);
        dmAims(0.1);
        assertThat(cap.holder()).isNull();
        set(DvBlackCap.CORRECTED, A);
        dmAims(DvTarget.CORRECTED);
        cap.clientGone(B);                                           // not the holder: nothing
        dmAims(DvTarget.CORRECTED);
        cap.clientGone(A);
        dmAims(0.1);
        assertThat(u.edidFloor).isEqualTo(-1);
        assertThat(cap.applied()).isEqualTo(DvBlackCap.STOCK);
        realNeverChanged();
    }

    @Test void theHoldersDeathRunsOnTheWorker() {
        List<Runnable> jobs = new ArrayList<>();
        DvBlackCap c = new DvBlackCap(u, (job, afterMs) -> jobs.add(job));
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A);
        c.clientGone(A);
        dmAims(DvTarget.CORRECTED);                                  // returns at once
        assertThat(jobs).hasSize(1);
        jobs.get(0).run();
        dmAims(0.1);
    }

    @Test void anotherClientAndBadValuesAreRefused() {
        set(DvBlackCap.CORRECTED, A);
        int before = u.trace.size();
        assertThat(set(DvBlackCap.STOCK, B).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BUSY);
        assertThat(set("off", A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.VALUE);
        assertThat(cap.call(CoreProtocol.DV_BLACK_SET, null, A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.VALUE);
        assertThat(u.trace.size()).isEqualTo(before);
        assertThat(cap.call("nope", null, A)).isNull();
        assertThat(cap.verbs()).asList().containsExactly("info", "set", "back");
        assertThat(cap.limits().get(CoreProtocol.KEY_TMIN)).isEqualTo("0.0050");
    }

    @Test void aScreenSizeChangeKeepsTheCorrectedFloor() {
        set(DvBlackCap.CORRECTED, A);
        u.size = "169.2000";                                         // the menu's new DV screen size, in the vendor's table
        u.rebuild();                                                 // the menu's own call: its write hits the sealed layer
        dmAims(DvTarget.CORRECTED);                                  // the DM keeps the sealed floor, but the old size
        assertThat(text(u.layer.get("dolby_user_01.txt"))).contains("Tmax = 307.5000");
        cap.onScreen();
        dmAims(DvTarget.CORRECTED);
        for (byte[] f : u.layer.values()) assertThat(f).isEqualTo(user("169.2000", "0.0050"));
        assertThat(u.staleFlag).isTrue();                            // the real files still hold the old size
        realNeverChanged();
    }

    @Test void aStaleSizeIsWrittenByTheVendorItselfAtTheNextStart() {
        set(DvBlackCap.CORRECTED, A);
        u.size = "169.2000";
        cap.onScreen();
        u.restart();
        DvBlackCap again = new DvBlackCap(u);
        again.startup();
        assertThat(u.staleFlag).isFalse();
        assertThat(u.real.get("dolby_user_01.txt")).isEqualTo(user("169.2000", "0.1000"));   // its table, its floor
        assertThat(again.applied()).isNull();
    }

    @Test void anAppRestartFindsTheLayerOfTheEarlierRun() {
        set(DvBlackCap.CORRECTED, A);
        DvBlackCap again = new DvBlackCap(u);
        again.startup();
        assertThat(again.applied()).isEqualTo(DvBlackCap.CORRECTED);
        assertThat(again.call(CoreProtocol.DV_BLACK_INFO, null, A).get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        set(DvBlackCap.STOCK, A);
        DvBlackCap third = new DvBlackCap(u);
        third.startup();
        assertThat(third.applied()).isEqualTo(DvBlackCap.STOCK);
    }

    @Test void stockWithoutALayerTouchesNothing() {
        Map<String, Object> r = set(DvBlackCap.STOCK, A);
        assertThat(r.get(CoreProtocol.KEY_REFUSED)).isNull();
        assertThat(u.trace).containsExactly("floor -1");
        assertThat(u.layer).isNull();
        assertThat(cap.holder()).isNull();
    }

    @Test void refusalsLeaveNothingSealed() {
        Fake none = new Fake();
        none.real.clear();
        DvBlackCap c = new DvBlackCap(none);
        Map<String, Object> r = c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.NO_FILES);
        assertThat(none.trace).doesNotContain("open");
        assertThat(c.holder()).isNull();

        u.openFails = true;
        assertThat(set(DvBlackCap.CORRECTED, A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        assertThat(u.trace).doesNotContain("seal");
        u.openFails = false;

        u.sealRefused = true;
        assertThat(set(DvBlackCap.CORRECTED, A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        assertThat(u.ro).isFalse();
        assertThat(u.edidFloor).isEqualTo(-1);
        assertThat(cap.holder()).isNull();
        u.sealRefused = false;
        realNeverChanged();
    }

    @Test void aVendorFileOfAnotherShapeIsRefused() {
        Fake odd = new Fake() {
            @Override public boolean rebuild() {
                rebuilds++;
                if (layer != null && !ro) for (String n : layer.keySet()) {
                    layer.put(n, "[Global]\nTmax = 1\nTmin=0.1\n".getBytes(StandardCharsets.US_ASCII));
                }
                return true;
            }
        };
        DvBlackCap c = new DvBlackCap(odd);
        Map<String, Object> r = c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.FILE);
        assertThat(odd.trace).doesNotContain("seal");
        assertThat(odd.edidFloor).isEqualTo(-1);
    }

    @Test void aVendorThatDoesNotRebuildStillGetsTheSealedFloorNextTime() {
        u.rebuildRefused = true;
        Map<String, Object> r = set(DvBlackCap.CORRECTED, A);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.HAL);
        assertThat(u.ro).isTrue();
        for (byte[] f : u.layer.values()) assertThat(DvTarget.tmins(f)).isEqualTo(new double[] {0.005, 0.005, 0.005, 0.005});
        assertThat(cap.holder()).isEqualTo(A);                       // in effect: the kill switch must find it
        u.rebuildRefused = false;
        u.rebuild();
        dmAims(DvTarget.CORRECTED);
        cap.clientGone(A);
        dmAims(0.1);
    }

    @Test void aUnitWithoutTheDvVerbs() {
        u.noVerbs = true;
        assertThat(set(DvBlackCap.CORRECTED, A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        assertThat(u.layer).isNull();
        cap.startup();
        assertThat(cap.applied()).isNull();
    }

    /** Runs {@code during} on a thread of its own inside the unit's next rebuild, until it is through or waits for the set. */
    static final class Meanwhile extends Fake {
        Runnable during;
        Thread other;

        @Override public boolean rebuild() {
            Runnable d = during;
            during = null;
            if (d != null) {
                other = new Thread(d);
                other.start();
                while (other.isAlive() && !waitsForThisOne()) Thread.onSpinWait();
            }
            return super.rebuild();
        }

        /** BLOCKED alone is no answer: on a busy computer a thread also waits for a moment for a class that somebody else loads. */
        private boolean waitsForThisOne() {
            ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(other.getId());
            return info != null && info.getLockOwnerId() == Thread.currentThread().getId();
        }
    }

    /** The module's process ends while the vendor still works on its set: the corrected floor must not stay without a holder. */
    @Test void aModuleGoneInTheMiddleOfItsSetGivesStockBack() throws Exception {
        Meanwhile m = new Meanwhile();
        DvBlackCap c = new DvBlackCap(m);
        m.during = () -> c.clientGone(A);
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A);
        m.other.join(60_000);
        assertThat(c.holder()).isNull();
        assertThat(c.applied()).isEqualTo(DvBlackCap.STOCK);
        assertThat(m.edidFloor).isEqualTo(-1);
    }

    /** ... and when that set was refused there is nothing to give back. */
    @Test void aModuleGoneInARefusedSetGivesNothingBack() throws Exception {
        Meanwhile m = new Meanwhile();
        m.sealRefused = true;
        DvBlackCap c = new DvBlackCap(m);
        m.during = () -> c.clientGone(A);
        assertThat(c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        m.other.join(60_000);
        assertThat(m.trace).containsExactly("stock", "open", "rebuild", "top", "seal").inOrder();
        assertThat(c.applied()).isNull();
    }

    /** While one module's set runs the other hears busy at once, and its back or its end waits for nothing and changes nothing. */
    @Test void whileASetRunsNobodyElseGetsIn() {
        Meanwhile m = new Meanwhile();
        List<Runnable> jobs = new ArrayList<>();
        DvBlackCap c = new DvBlackCap(m, (job, afterMs) -> jobs.add(job));
        List<Object> answers = new ArrayList<>();
        m.during = () -> {
            answers.add(c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), B).get(CoreProtocol.KEY_REASON));
            answers.add(c.call(CoreProtocol.DV_BLACK_BACK, null, B).get(CoreProtocol.KEY_HELD));
            c.clientGone(B);
        };
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A);
        assertThat(m.other.getState()).isEqualTo(Thread.State.TERMINATED);
        assertThat(answers).containsExactly(DvBlackCap.BUSY, false).inOrder();
        assertThat(jobs).isEmpty();
        assertThat(c.holder()).isEqualTo(A);
        assertThat(m.rebuilds).isEqualTo(2);
    }

    /** The holder gives back and asks again before that is through: it hears busy, for the vendor is still at work. */
    @Test void aSetWhileTheFloorGoesBackIsBusy() {
        Meanwhile m = new Meanwhile();
        DvBlackCap c = new DvBlackCap(m);
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A);
        List<Object> answers = new ArrayList<>();
        m.during = () -> answers.add(c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A).get(CoreProtocol.KEY_REASON));
        Map<String, Object> r = c.call(CoreProtocol.DV_BLACK_BACK, null, A);
        assertThat(answers).containsExactly(DvBlackCap.BUSY);
        assertThat(r).containsAtLeast(CoreProtocol.KEY_VALUE, DvBlackCap.STOCK, CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        assertThat(c.last()).isEqualTo("back: back");
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), B);
        assertThat(c.holder()).isEqualTo(B);
    }

    /** A layer that opens over no file is none: the vendor's own call would now write into the real files. */
    @Test void aLayerOverNoFileIsNotUsed() {
        Fake empty = new Fake() {
            @Override public int open() {
                trace.add("open");
                return 0;
            }
        };
        DvBlackCap c = new DvBlackCap(empty);
        assertThat(c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        assertThat(empty.rebuilds).isEqualTo(0);
        assertThat(c.last()).isEqualTo("bridge: the layer did not open");
    }

    /** What the layer shows is no file of this unit, or no file the gate takes: nothing is sealed. */
    @Test void aLayerOfOtherFilesIsRefused() {
        Fake more = new Fake() {
            @Override public Map<String, byte[]> top() {
                Map<String, byte[]> m = super.top();
                m.put("dolby_user_09.txt", user("307.5000", "0.1000"));
                return m;
            }
        };
        assertThat(new DvBlackCap(more).call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        assertThat(more.trace).doesNotContain("seal");
        Fake cut = new Fake() {
            @Override public Map<String, byte[]> top() {
                Map<String, byte[]> m = super.top();
                m.put("dolby_user_01.txt", "Tmin = 0.1000".getBytes(StandardCharsets.US_ASCII));
                return m;
            }
        };
        DvBlackCap c = new DvBlackCap(cut);
        assertThat(c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.FILE);
        assertThat(c.last()).isEqualTo("file: dolby_user_01.txt: the gate refused the copy");
        assertThat(cut.trace).doesNotContain("seal");
    }

    /** The bridge dies in the middle: a refusal with its reason for the log, and nobody holds anything. */
    @Test void aBridgeThatDiesInTheMiddle() {
        Fake dead = new Fake() {
            @Override public Map<String, byte[]> top() { throw new IllegalStateException("no answer"); }
        };
        DvBlackCap c = new DvBlackCap(dead);
        assertThat(c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        assertThat(c.last()).isEqualTo("bridge: corrected: java.lang.IllegalStateException: no answer");
        assertThat(c.holder()).isNull();
        dead.layer = new TreeMap<>(dead.real);
        c.startup();
        assertThat(c.last()).isEqualTo("startup: java.lang.IllegalStateException: no answer");
        assertThat(c.applied()).isNull();
    }

    /** The capability's thread on a clock of the test: what is due runs in {@link #pass}. */
    static final class Later implements Debt.Worker {
        final TreeMap<Long, Runnable> jobs = new TreeMap<>();
        long now;

        @Override public void post(Runnable job, long afterMs) { assertThat(jobs.put(now + afterMs, job)).isNull(); }

        /** Lets {@code ms} go by. Returns when something was due, in seconds. */
        List<Long> pass(long ms) {
            List<Long> ran = new ArrayList<>();
            long end = now + ms;
            while (!jobs.isEmpty() && jobs.firstKey() <= end) {
                now = jobs.firstKey();
                ran.add(now / 1000);
                jobs.remove(now).run();
            }
            now = end;
            return ran;
        }
    }

    final Later later = new Later();

    Map<String, Object> set(DvBlackCap c, String v, Object client) {
        return c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, v), client);
    }

    /** The bridge refuses the way back: the module is out all the same, and Core asks again, less and less often, until the floor is stock. */
    @Test void aWayBackThatTheBridgeRefusesIsAskedAgain() {
        DvBlackCap c = new DvBlackCap(u, later);
        set(c, DvBlackCap.CORRECTED, A);
        u.sealRefused = true;
        c.clientGone(A);
        assertThat(later.pass(0)).containsExactly(0L);
        assertThat(c.holder()).isNull();
        assertThat(c.last()).isEqualTo("back: client gone (bridge)");
        assertThat(c.applied()).isEqualTo(DvBlackCap.CORRECTED);
        assertThat(later.pass(1_000_000)).containsExactly(5L, 15L, 35L, 75L, 155L, 315L, 615L, 915L).inOrder();
        assertThat(c.applied()).isEqualTo(DvBlackCap.CORRECTED);
        u.sealRefused = false;
        assertThat(later.pass(1_000_000)).containsExactly(1215L);
        assertThat(c.applied()).isEqualTo(DvBlackCap.STOCK);
        dmAims(0.1);
        assertThat(u.edidFloor).isEqualTo(-1);
    }

    /** The bridge dies behind the seal, so the module hears a refusal and holds nothing: the corrected floor lies there all the same, and goes. */
    @Test void aSetThatBreaksOffHalfWayLeavesNothing() {
        boolean[] dies = {true};
        Fake cut = new Fake() {
            @Override public String floor(int code) {
                if (dies[0]) throw new IllegalStateException("no answer");
                return super.floor(code);
            }
        };
        DvBlackCap c = new DvBlackCap(cut, later);
        assertThat(set(c, DvBlackCap.CORRECTED, A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        assertThat(c.holder()).isNull();
        dies[0] = false;
        assertThat(later.pass(100_000)).containsExactly(5L);
        for (byte[] f : cut.layer.values()) assertThat(DvTarget.all(f, DvTarget.CORRECTED)).isFalse();
        assertThat(c.applied()).isEqualTo(DvBlackCap.STOCK);
        assertThat(later.jobs).isEmpty();
    }

    /** A start without a layer has the stock files, so nothing is owed, also when the vendor does not answer then. */
    @Test void aStartWithoutALayerOwesNothing() {
        Fake silent = new Fake() {
            @Override public boolean rebuild() { throw new IllegalStateException("no answer"); }
        };
        silent.staleFlag = true;
        new DvBlackCap(silent, later).startup();
        assertThat(silent.staleFlag).isTrue();
        assertThat(later.jobs).isEmpty();
    }

    /** The app starts again over a layer that nobody can read now: it may be the corrected one, so the stock floor goes in. */
    @Test void aLayerThatCannotBeReadAtTheStartGetsTheStockFloor() {
        set(DvBlackCap.CORRECTED, A);
        boolean[] silent = {true};
        Fake same = new Fake() {
            @Override public Map<String, byte[]> top() {
                if (silent[0]) throw new IllegalStateException("no answer");
                return super.top();
            }
        };
        same.layer = u.layer;
        DvBlackCap c = new DvBlackCap(same, later);
        c.startup();
        silent[0] = false;
        assertThat(later.pass(60_000)).containsExactly(60L);
        assertThat(c.applied()).isEqualTo(DvBlackCap.STOCK);
        for (byte[] f : same.layer.values()) assertThat(DvTarget.all(f, DvTarget.CORRECTED)).isFalse();
    }

    /** The layer is stock again, but the vendor did not read it: its target is still the corrected one. */
    @Test void aWayBackThatTheVendorDoesNotReadIsAskedAgain() {
        DvBlackCap c = new DvBlackCap(u, later);
        set(c, DvBlackCap.CORRECTED, A);
        u.rebuildRefused = true;
        assertThat(set(c, DvBlackCap.STOCK, A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.HAL);
        dmAims(DvTarget.CORRECTED);
        u.rebuildRefused = false;
        assertThat(later.pass(100_000)).containsExactly(5L);
        dmAims(0.1);
    }

    /** A unit whose EDID copies are busy with another bind for a while, as when one module held both and has ended. */
    static final class BusyEdid extends Fake {
        int refusals;

        @Override public String floor(int code) {
            if (refusals-- > 0) return "busy";
            return super.floor(code);
        }
    }

    @Test void theFloorOfTheInputsFollowsWhenTheirCopiesAreFreeAgain() {
        BusyEdid e = new BusyEdid();
        DvBlackCap c = new DvBlackCap(e, later);
        set(c, DvBlackCap.CORRECTED, A);
        assertThat(e.edidFloor).isEqualTo(3);
        e.refusals = 2;
        c.clientGone(A);
        assertThat(later.pass(100_000)).containsExactly(0L, 5L, 15L).inOrder();
        assertThat(e.edidFloor).isEqualTo(-1);
        assertThat(c.last()).isEqualTo("stock files 2");
        e.refusals = 1;                                              // the same without a layer, after a restart
        e.restart();
        e.edidFloor = 3;
        c = new DvBlackCap(e, later);
        assertThat(set(c, DvBlackCap.STOCK, A)).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        assertThat(later.pass(100_000)).hasSize(1);
        assertThat(e.edidFloor).isEqualTo(-1);
    }

    /** A module asks for the corrected floor before the next try: it holds it now, and the old debt is none any more. */
    @Test void aNewHolderEndsTheTries() {
        DvBlackCap c = new DvBlackCap(u, later);
        set(c, DvBlackCap.CORRECTED, A);
        u.sealRefused = true;
        c.clientGone(A);
        later.pass(1_000);
        u.sealRefused = false;
        assertThat(set(c, DvBlackCap.CORRECTED, B).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        later.pass(1_000_000);
        dmAims(DvTarget.CORRECTED);
        assertThat(c.holder()).isEqualTo(B);
        c.clientGone(B);
        later.pass(0);
        dmAims(0.1);
        assertThat(later.jobs).isEmpty();
    }

    /** The holder itself asks for stock and is refused: it keeps the corrected floor and hears so, and nothing changes behind its back. */
    @Test void aHolderThatIsRefusedKeepsWhatItHas() {
        DvBlackCap c = new DvBlackCap(u, later);
        set(c, DvBlackCap.CORRECTED, A);
        u.sealRefused = true;
        assertThat(set(c, DvBlackCap.STOCK, A).get(CoreProtocol.KEY_REASON)).isEqualTo(DvBlackCap.BRIDGE);
        u.sealRefused = false;
        later.pass(1_000_000);
        assertThat(c.applied()).isEqualTo(DvBlackCap.CORRECTED);
        assertThat(c.holder()).isEqualTo(A);
    }

    /** The menu changes the screen size while the way back is still owed: the new size comes with the stock floor, and the tries end. */
    @Test void aNewScreenSizeBringsTheOwedFloorBack() {
        DvBlackCap c = new DvBlackCap(u, later);
        set(c, DvBlackCap.CORRECTED, A);
        u.sealRefused = true;
        c.clientGone(A);
        later.pass(0);
        u.sealRefused = false;
        u.size = "169.2000";
        c.onScreen();
        assertThat(later.pass(0)).hasSize(1);
        for (byte[] f : u.layer.values()) assertThat(f).isEqualTo(user("169.2000", "0.1000"));
        int calls = u.trace.size();
        later.pass(1_000_000);
        assertThat(u.trace).hasSize(calls);
    }

    /** The app starts again and finds a corrected floor: it stays for the module that asks for it again, and goes when nobody does. */
    @Test void aCorrectedFloorOfAnEarlierRunThatNobodyWants() {
        set(DvBlackCap.CORRECTED, A);
        DvBlackCap again = new DvBlackCap(u, later);
        again.startup();
        assertThat(later.pass(59_000)).isEmpty();
        assertThat(set(again, DvBlackCap.CORRECTED, A).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        later.pass(1_000_000);
        assertThat(again.applied()).isEqualTo(DvBlackCap.CORRECTED);
        again = new DvBlackCap(u, later);
        again.startup();
        assertThat(later.pass(60_000)).hasSize(1);
        assertThat(again.applied()).isEqualTo(DvBlackCap.STOCK);
        again = new DvBlackCap(u, later);
        again.startup();                                             // a stock layer owes nothing
        assertThat(later.jobs).isEmpty();
    }

    /** A module that asks while a try is at work hears busy, as in every other step of the vendor, and is free to ask after it. */
    @Test void aSetDuringATryIsBusy() {
        Meanwhile m = new Meanwhile();
        DvBlackCap c = new DvBlackCap(m, later);
        set(c, DvBlackCap.CORRECTED, A);
        m.sealRefused = true;
        c.clientGone(A);
        later.pass(0);
        m.sealRefused = false;
        List<Object> answers = new ArrayList<>();
        m.during = () -> answers.add(set(c, DvBlackCap.CORRECTED, B).get(CoreProtocol.KEY_REASON));
        later.pass(5_000);
        assertThat(answers).containsExactly(DvBlackCap.BUSY);
        assertThat(c.applied()).isEqualTo(DvBlackCap.STOCK);
        assertThat(set(c, DvBlackCap.CORRECTED, B).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
    }

    /** The size only counts as unsaved when the vendor wrote another one than its real file has. */
    @Test void aFloorAloneLeavesNoStaleSize() {
        set(DvBlackCap.CORRECTED, A);
        assertThat(u.staleFlag).isFalse();
        set(DvBlackCap.STOCK, A);
        assertThat(u.staleFlag).isFalse();
    }

    @Test void theStockFilesAreReadOnceButAnEmptyAnswerIsNoneForGood() {
        Fake late = new Fake() {
            @Override public Map<String, byte[]> stock() {
                Map<String, byte[]> m = super.stock();
                return trace.size() == 1 ? null : m;
            }
        };
        DvBlackCap c = new DvBlackCap(late);
        assertThat(c.call(CoreProtocol.DV_BLACK_INFO, null, A).get(CoreProtocol.KEY_FILES)).isEqualTo(0);
        for (String want : new String[] {DvBlackCap.CORRECTED, DvBlackCap.CORRECTED, DvBlackCap.STOCK}) c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, want), A);
        assertThat(java.util.Collections.frequency(late.trace, "stock")).isEqualTo(2);
        assertThat(c.applied()).isEqualTo(DvBlackCap.STOCK);
    }

    @Test void whatTheLogSays() {
        Fake loud = new Fake() {
            @Override public String floor(int code) {
                super.floor(code);
                return code < 0 ? null : "busy";
            }
        };
        DvBlackCap c = new DvBlackCap(loud);
        c.startup();
        assertThat(c.last()).isEqualTo("no layer");
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.STOCK), A);
        assertThat(c.last()).isEqualTo("stock: no layer");
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED), A);
        assertThat(c.last()).isEqualTo("corrected files 2, EDID floor busy");
        new DvBlackCap(loud).startup();
        DvBlackCap again = new DvBlackCap(loud);
        again.startup();
        assertThat(again.last()).isEqualTo("layer of an earlier run: corrected");
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.STOCK), A);
        assertThat(c.last()).isEqualTo("stock files 2");
        again.startup();
        assertThat(again.last()).isEqualTo("layer of an earlier run: stock");
        loud.rebuildRefused = true;
        c.call(CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, DvBlackCap.STOCK), A);
        assertThat(c.last()).isEqualTo("hal: stock files 2, the vendor did not rebuild");
    }

    /** A size that the vendor refuses to write stays noted for the next start. */
    @Test void aStaleSizeTheVendorDoesNotWriteStaysNoted() {
        u.staleFlag = true;
        u.rebuildRefused = true;
        cap.startup();
        assertThat(u.staleFlag).isTrue();
        u.rebuildRefused = false;
        cap.startup();
        assertThat(u.staleFlag).isFalse();
    }
}
