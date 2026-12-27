// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntConsumer;

import org.lumen.moduleapi.CoreProtocol;

/**
 * The one owner of the EDID copies Lumen Core binds over the vendor files of the HDMI inputs (the image's root bridge
 * lumen_edid of the vendor layer: ONE copy set per unit), with two layers and a capability for each:
 * <ul>
 *   <li>"hdmi_audio" (Core API level 3, this object): multichannel PCM from the HDMI inputs to an eARC receiver. A
 *       module asks {@code hdmi_audio.pcm channels=6|8}; every EDID file of every HDMI input becomes a copy of the
 *       unit's own stock file whose LPCM descriptor and speaker allocation say 5.1 or 7.1 ({@link EdidAudio});</li>
 *   <li>"hdmi_dv" (Core API level 10, {@link #dolby}): Dolby Vision off per input. A module asks {@code hdmi_dv.set
 *       off=[2]}; the files of those inputs that carry the Dolby block become copies without it ({@link EdidDolby}: the
 *       OUI's first byte and the checksum), so the source sends HDR10 there.</li>
 *   <li>dv_black's floor (Core API level 11, {@link #floor(int)}, asked by Lumen Core's DvBlackCap, not by a module):
 *       the Dolby block's Target Min PQ lowered to the corrected Dolby Vision black (one byte and the checksum).</li>
 * </ul>
 * Every copy is composed from the stock file with both layers ({@link EdidDolby#compose}: at most four bytes, below the
 * bridge's limit of five) and passes {@link EdidDolby#allowed}, or nothing is bound. A layer that goes leaves the other
 * bound (a rebind without it); both gone = the stock files (unbind). The input on screen reads its EDID again at once
 * (the relink's own flip and write back: two HPD pulses), an input that is not on screen when it comes on screen
 * ({@link #onPort}); the vendor loads an input's file only when its EDID index is written. Per input Core keeps what
 * the input read last, so an input whose files did not change never reloads.
 *
 * <p>Safety, Core's and not the module's: (1) PCM only while the sound output is HDMI eARC with the link up: plain ARC
 * (IEC 60958, two channels) cannot carry it, and a source told "5.1 PCM" would send what the receiver never gets, so
 * {@code pcm} is refused without eARC and Core takes the PCM layer back the moment eARC goes ({@link #onEarc}); (2)
 * every copy passes the gate; (3) one holder per layer; (4) kill switch: a holder's session dies, closes or its package
 * goes ({@link #clientGone}) = its layer goes, each input reloaded when it is on screen, and what the bridge or that input does not do is
 * asked again ({@link Debt}); (5) a reboot drops the binds (tmpfs). Dolby Vision off is offered only on inputs whose stock files carry the block (hdmi_dv lists no verb on a
 * unit whose inputs have none).
 *
 * <p>What the PCM copies do NOT do: route the PCM. With them the receiver gets what the vendor's default sound path
 * makes of a multichannel PCM input; the chip's HDMI RX to eARC hardware bypass (mik.ko MI_AOUT attr 0x120D) and the
 * vendor's "customer SAD" mode (MI_EXTIN attr 24) are refused to every user space caller by mik.ko's parameter size
 * tables (kernel callers only). {@link Unit#route} names the path so a module can say it.
 *
 * <p>Threads: any. The unit's slow calls (the bridge's stock, bind and unbind take seconds, a reload is a relink on the
 * HAL) run one at a time under a lock of their own, never under this object's monitor, which only guards the state
 * for a moment: info, {@link #last}, {@link #clientGone} and every other reader answer at once while a bind runs
 * (a user report: the main thread waited in clientGone for the monitor a binder thread held across 16 s of bridge waits,
 * and the projector app was killed). A pcm or set that comes while a bind or unbind runs is refused busy instead of
 * waiting. A gone holder's release runs on the worker given at construction, never on the thread that reports it
 * (Core's gone thread is the family's HAL thread). The lock of the slow calls is taken only by module binder threads,
 * the worker and the family's watcher ({@link #onPort}, {@link #onEarc}, {@link #leftover}, {@link #learn}): never
 * call those on the main thread.
 */
public final class HdmiAudioCap implements CoreCalls.Capability {
    /** The family's side: its vendor files, the root bridge, the relink and the eARC link. */
    public interface Unit {
        /** The sound output is HDMI eARC and its link is up now (a cheap read). */
        boolean earcLinked();

        /** Every EDID file of every HDMI input, file name ("edid21_3.bin") to the unit's own stock bytes. */
        Map<String, byte[]> stock() throws Exception;

        /** Binds these copies over the vendor files (replaces an earlier bind). */
        boolean bind(Map<String, byte[]> files) throws Exception;

        /** Takes every bind away: true when the vendor files are stock again, else it is asked again ({@link Debt}). */
        boolean unbind() throws Exception;

        /** The same at the start of Core: whether an earlier run of the app had left binds, null when the bridge did not do it. */
        default Boolean unbindLeft() throws Exception { return unbind() ? Boolean.FALSE : null; }

        /** The HDMI input on screen (1..4), 0 when none (a cheap read). */
        int shownPort();

        /** The input on screen reads its EDID again (the relink's flip and write back). */
        boolean reload(int port, String why);

        /** The sound path the received PCM takes on this family (limits "route"). */
        String route();
    }

    public static final String VERB_INFO = "info", VERB_PCM = "pcm", VERB_BACK = "back";
    /** Refusal reasons (KEY_REASON). */
    public static final String NO_EARC = "no_earc", BUSY = "busy", EDID = "edid", BRIDGE = "bridge", CHANNELS = "channels";
    /** hdmi_dv refusals: an input whose stock files carry no Dolby block, an input list that is no list of 1..4. */
    public static final String NO_DV = CoreProtocol.HDMI_DV_NO_DV, PORTS = CoreProtocol.KEY_PORTS;
    /** At most this many files are bound (8 names x 4 inputs). */
    static final int MAX_FILES = 32;
    /** What an input read when an earlier run of the app left a bind: it reads the stock files when on screen. */
    private static final String LEFTOVER = "leftover";

    private final Unit unit;
    /** Where the release of a gone holder runs (the family's bridge thread). */
    private final Debt.Worker worker;
    /** The bridge still owes the vendor files, or the input on screen has not read its files yet. */
    private final Debt debt;
    /** Held across the unit's slow calls, one at a time; never together with a wait for this object's monitor. */
    private final Object io = new Object();
    private final Dolby dolby = new Dolby();
    /** the PCM layer: its holder and channel count (0 = none, without a holder) */
    private Object holder;
    private int channels;
    /** the Dolby Vision layer: its holder and the inputs whose Dolby Vision is off */
    private Object dvHolder;
    private final Set<Integer> dvOff = new TreeSet<>();
    /** the inputs whose stock files carry the Dolby block, null until the stock files were read */
    private Set<Integer> dvPorts;
    /** dv_black's floor (Core API 11): the Target Min PQ code of every Dolby block, -1 = stock */
    private int floor = -1;
    /** binds and unbinds running or waiting for {@link #io}: a pcm or set meanwhile is busy */
    private int steps;
    /** the client whose pcm or set runs now, null when none */
    private Object binding;
    /** per input the copies bound for it now (their names and contents); absent = its stock files */
    private final Map<Integer, String> want = new TreeMap<>();
    /** per input what it read last as far as Core knows; absent = its stock files */
    private final Map<Integer, String> loaded = new TreeMap<>();
    private String last = "";
    /** An unbind that did not go through: copies that belong to nobody lie over the vendor files. Under {@link #io}. */
    private boolean stuck;
    /** The bridge has not said yet whether an earlier run of the app left copies. Under {@link #io}. */
    private boolean unknown;

    /** A capability whose gone holders are released on the reporting thread, tried once (the host tests). */
    public HdmiAudioCap(Unit unit) {
        this(unit, Debt.ONCE);
    }

    /** {@code worker}: the thread a gone holder's release runs on, never the main or a HAL thread. */
    public HdmiAudioCap(Unit unit, Debt.Worker worker) {
        this.unit = unit;
        this.worker = worker;
        debt = new Debt(worker, this::again);
    }

    /** The capability "hdmi_dv" (Core API level 10) over the same copy set. */
    public CoreCalls.Capability dolby() {
        return dolby;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        switch (verb) {
            case VERB_INFO: return info(client);
            case VERB_PCM: return pcm(args, client);
            case VERB_BACK: {
                release("back", client);
                return info(client);
            }
            default: return null;
        }
    }

    @Override public String[] verbs() {
        return new String[] {VERB_INFO, VERB_PCM, VERB_BACK};
    }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(CoreProtocol.KEY_CHANNELS, "6|8");
        m.put(CoreProtocol.KEY_EARC, "required");
        m.put(CoreProtocol.KEY_ROUTE, unit.route());
        return m;
    }

    /** The kill switch: returns at once; the holder's copies go on the worker (after a bind of it that still runs). */
    @Override public void clientGone(Object client) {
        if (client == null) return;
        synchronized (this) {
            if (!client.equals(holder) && !client.equals(binding)) return;
        }
        worker.post(() -> release("client gone", client), 0);
    }

    /** The family's HDMI session moved to {@code port} (0 = none): a due reload of that input. The family's watcher. */
    public void onPort(int port) {
        if (port <= 0) return;
        synchronized (io) {
            if (stuck) unbindQuietly();
            reloadIfDue(port);
            settle(port, Debt.FIRST_MS);
        }
    }

    /** The time of the next try has come: the bridge first, then the input on screen. */
    private void again(long next) {
        synchronized (io) {
            boolean first = unknown;
            if (stuck) unbindQuietly();
            syncShown(next);
            if (first && !unknown) learn();                   // the bridge was not there at the start
        }
    }

    /** Under {@link #io}: what the bridge or the input {@code port} on screen did not do is asked again in {@code next} ms. */
    private void settle(int port, long next) {
        if (stuck || due(port)) debt.owe(next);
        else debt.paid();
    }

    /** {@code port} has read other files than those of now. */
    private synchronized boolean due(int port) { return !Objects.equals(want.get(port), loaded.get(port)); }

    /** The eARC link changed: without it the PCM layer goes at once (plain ARC carries two channels). The watcher. */
    public void onEarc(boolean linked) {
        if (linked) return;
        synchronized (io) {
            if (stuck && unbindQuietly()) syncShown();
        }
        synchronized (this) {
            if (holder == null && steps == 0) return;
        }
        release("eARC gone", null);
    }

    /**
     * Core has started: the binds that an earlier run of the app has left go, and the inputs are read once ({@link #learn}). A bridge that
     * does not answer yet is asked again. The family's bridge thread.
     */
    public void startup() {
        synchronized (io) {
            unknown = stuck = true;
            unbindQuietly();
            syncShown();
        }
        learn();
    }

    /**
     * Core started while a bind of an earlier run was still there (the projector app restarted; the root bridge said it
     * took binds away): these inputs may still hold a copy and read the stock file again when they are on screen.
     */
    public void leftover(int... ports) {
        if (ports == null) return;
        mayHoldACopy(ports);
        synchronized (io) {
            syncShown();
        }
    }

    private synchronized void mayHoldACopy(int... ports) {
        for (int p : ports) if (p > 0) loaded.put(p, LEFTOVER);
        last = "leftover binds taken back";
    }

    /**
     * Reads the stock files once (the family's bridge thread, after the leftover binds went) so that hdmi_dv knows the
     * inputs with Dolby Vision before a module asks; nothing when they were read already or the bridge has none.
     */
    public void learn() {
        synchronized (io) {
            synchronized (this) {
                if (dvPorts != null) return;
            }
            Map<String, byte[]> stock;
            try {
                stock = unit.stock();
            } catch (Exception e) {
                return;
            }
            if (stock != null && !stock.isEmpty()) learn(stock);
        }
    }

    /** For the log and the tests: what happened last. */
    public synchronized String last() {
        return last;
    }

    private Map<String, Object> pcm(Map<String, Object> args, Object client) throws Exception {
        Object c = args == null ? null : args.get(CoreProtocol.KEY_CHANNELS);
        int ch = c instanceof Integer ? (Integer) c : -1;
        if (ch != 6 && ch != 8) return refused(CHANNELS);
        synchronized (this) {
            if (holder != null && !CoreCalls.sameApp(holder, client)) return refused(BUSY);
            if (steps > 0) return refused(BUSY);              // a bind or unbind runs: nobody waits for the bridge
            steps++;
            binding = client;
        }
        try {
            synchronized (io) {
                return bindPcm(ch, client);
            }
        } finally {
            synchronized (this) {
                steps--;
                binding = null;
            }
        }
    }

    /** The PCM layer of {@code ch} channels for {@code client}; under {@link #io}, never under the monitor. */
    private Map<String, Object> bindPcm(int ch, Object client) throws Exception {
        if (!unit.earcLinked()) return refused(NO_EARC);
        Set<Integer> off;
        int fl;
        synchronized (this) {                             // nobody else became the holder since: steps keeps them out
            if (ch == channels) {
                holder = client;                          // the copies of its earlier life are its own now, and stay
                return info(client);
            }
            off = new TreeSet<>(dvOff);
            fl = floor;
        }
        String why = rebind(ch, off, fl, n -> {
            holder = client;
            channels = ch;
            last = "pcm " + ch + " files " + n;
        });
        return why == null ? info(client) : refused(why);
    }

    /** The PCM layer goes (of {@code client} only, or of anyone when null): waits for a bind that runs. */
    private void release(String why, Object client) {
        synchronized (this) {
            if (client != null && !client.equals(holder) && !client.equals(binding)) return;   // nothing of its
            steps++;
        }
        try {
            synchronized (io) {
                Set<Integer> off;
                int fl;
                synchronized (this) {
                    if (holder == null || (client != null && !client.equals(holder))) return;
                    off = new TreeSet<>(dvOff);
                    fl = floor;
                }
                String r = rebind(0, off, fl, n -> {
                    holder = null;
                    channels = 0;
                    last = "back: " + why;
                });
                if (r != null && !BRIDGE.equals(r)) stockAll("back: " + why);     // the PCM copies never stay
            }
        } finally {
            synchronized (this) {
                steps--;
            }
        }
    }

    /**
     * Binds the copy set of these layers (PCM of {@code ch} channels, 0 none; Dolby Vision off on the inputs {@code
     * off}; dv_black's Target Min code {@code fl}, -1 stock), or unbinds when no file changes; under {@link #io}. On
     * success {@code commit} records the layers under the
     * monitor (with the number of files bound), then the input on screen reads its files again when they changed.
     * Returns null, or the refusal: EDID (no usable stock file, a copy the gate refuses), NO_DV, BRIDGE (the bridge
     * failed: everything is unbound, both layers are gone).
     */
    private String rebind(int ch, Set<Integer> off, int fl, IntConsumer commit) {
        Map<String, byte[]> copies = new LinkedHashMap<>();
        Map<Integer, String> sig = new TreeMap<>();
        if (ch > 0 || !off.isEmpty() || fl >= 0) {
            Map<String, byte[]> stock;
            try {
                stock = unit.stock();
            } catch (Exception e) {
                stock = null;
            }
            if (stock == null || stock.isEmpty() || stock.size() > MAX_FILES) return EDID;
            for (String name : stock.keySet()) if (port(name) <= 0) return EDID;
            if (!learn(stock).containsAll(off)) return NO_DV;
            for (Map.Entry<String, byte[]> f : stock.entrySet()) {
                int port = port(f.getKey());
                byte[] e;
                try {
                    e = EdidDolby.compose(f.getValue(), ch, off.contains(port), fl);
                } catch (IllegalArgumentException x) {
                    synchronized (this) {
                        last = "refused " + f.getKey() + ": " + x.getMessage();
                    }
                    return EDID;
                }
                if (!EdidDolby.allowed(f.getValue(), e)) return EDID;
                if (e == f.getValue()) continue;                  // unchanged: the input keeps the vendor's file
                copies.put(f.getKey(), e);
                sig.merge(port, f.getKey() + ":" + java.util.Arrays.hashCode(e) + ";", String::concat);
            }
        }
        boolean ok;
        try {
            if (copies.isEmpty()) {
                unbindQuietly();                                  // nobody holds anything, also when the bridge still owes the way back
                ok = true;
            } else {
                ok = unit.bind(copies);
                if (ok) {                                         // they lie in the place of the ones that were left
                    stuck = false;
                    if (unknown) leftCopies();
                }
            }
        } catch (Exception x) {
            ok = false;
        }
        if (!ok) {
            stockAll("bridge refused");
            return BRIDGE;
        }
        synchronized (this) {
            want.clear();
            want.putAll(sig);
            commit.accept(copies.size());
        }
        syncShown();
        return null;
    }

    /** Every bind away and both layers gone (a bridge that failed, a layer that cannot go alone). Under {@link #io}. */
    private void stockAll(String why) {
        unbindQuietly();                                      // a bridge that answered late may still have bound some
        synchronized (this) {
            holder = null;
            channels = 0;
            dvHolder = null;
            dvOff.clear();
            floor = -1;
            want.clear();
            last = why;
        }
        syncShown();
    }

    /** True when no copy is left. Else it is asked again (Debt, the next input on screen), the next bind replaces them, a reboot drops them. */
    private boolean unbindQuietly() {
        try {
            if (unknown) {
                Boolean left = unit.unbindLeft();
                stuck = left == null;
                if (Boolean.TRUE.equals(left)) leftCopies();
                if (left != null) unknown = false;
            } else {
                stuck = !unit.unbind();
            }
        } catch (Exception e) {
            stuck = true;
        }
        return !stuck;
    }

    /** Under {@link #io}: copies of an earlier run lay over the files, and any input may have read one. */
    private void leftCopies() {
        unknown = false;
        mayHoldACopy(1, 2, 3, 4);
    }

    /** The input on screen reads its files again when they are not what it read last. Under {@link #io}. */
    private void syncShown() { syncShown(Debt.FIRST_MS); }

    private void syncShown(long next) {
        int port = unit.shownPort();                          // 0, no input: nothing is ever wanted there
        reloadIfDue(port);
        settle(port, next);
    }

    /** {@code port} reads its files again when they are not what it read last. Under {@link #io}. */
    private void reloadIfDue(int port) {
        if (stuck) return;                                    // it would read the copy again, and count as done
        String w, why;
        synchronized (this) {
            w = want.get(port);
            if (Objects.equals(w, loaded.get(port))) return;
            why = w == null ? "stock EDID"
                    : (holder != null ? "multichannel PCM EDID" : "EDID") + (dvOff.contains(port) ? " without Dolby Vision" : "");
        }
        if (!unit.reload(port, why)) return;
        synchronized (this) {
            if (w == null) loaded.remove(port);
            else loaded.put(port, w);
        }
    }

    /** The inputs of these stock files that carry the Dolby block, kept for hdmi_dv. */
    private Set<Integer> learn(Map<String, byte[]> stock) {
        Set<Integer> dv = new TreeSet<>();
        for (Map.Entry<String, byte[]> f : stock.entrySet()) {
            int p = port(f.getKey());
            if (p > 0 && EdidDolby.hasDv(f.getValue())) dv.add(p);
        }
        synchronized (this) {
            dvPorts = dv;
        }
        return dv;
    }

    /** The module's view; the unit's two cheap reads outside the monitor. */
    private Map<String, Object> info(Object client) {
        boolean earc = unit.earcLinked();
        String route = unit.route();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_EARC, earc);
        r.put(CoreProtocol.KEY_ROUTE, route);
        synchronized (this) {
            r.put(CoreProtocol.KEY_HELD, client.equals(holder));
            r.put(CoreProtocol.KEY_BUSY, holder != null && !CoreCalls.sameApp(client, holder));
            r.put(CoreProtocol.KEY_CHANNELS, holder != null ? channels : 2);
            r.put(CoreProtocol.KEY_PORTS, holder != null ? ints(read()) : new int[0]);
        }
        return r;
    }

    /** The inputs that read the copies bound for them now. Under the monitor. */
    private Set<Integer> read() {
        Set<Integer> s = new TreeSet<>();
        for (Map.Entry<Integer, String> w : want.entrySet()) if (w.getValue().equals(loaded.get(w.getKey()))) s.add(w.getKey());
        return s;
    }

    private static int[] ints(Set<Integer> s) {
        int[] p = new int[s.size()];
        int k = 0;
        for (int x : s) p[k++] = x;
        return p;
    }

    private static Map<String, Object> refused(String why) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_REFUSED, true);
        r.put(CoreProtocol.KEY_REASON, why);
        return r;
    }

    /** The input of a vendor EDID file name: "edid21_freesync_3.bin" -> 3; 0 when the name is no such file. */
    public static int port(String name) {
        if (name == null || !name.matches("edid[0-9a-z_]*_[1-4]\\.bin")) return 0;
        return name.charAt(name.length() - 5) - '0';
    }

    /** The inputs that hold or may hold a copy (the tests and the log). */
    synchronized Set<Integer> held() {
        return Collections.unmodifiableSet(new TreeSet<>(loaded.keySet()));
    }

    /**
     * Capability "hdmi_dv" (Core API level 10): Dolby Vision off per HDMI input, the second layer of the copy set.
     * {@code info}: {@link CoreProtocol#KEY_PORTS} (the inputs whose stock files carry the Dolby block; empty until
     * Core read them), {@link CoreProtocol#KEY_OFF} (the inputs whose Dolby Vision is off now), {@link
     * CoreProtocol#KEY_PORT} (the input on screen, 0 none), {@link CoreProtocol#KEY_HELD} / {@link CoreProtocol#KEY_BUSY}.
     * {@code set off=int[]}: the whole list of inputs whose Dolby Vision is off (empty: all on, as back); refused busy
     * (another module holds the layer, a bind runs), no_dv (an input without the block), ports (no list of 1..4), edid,
     * bridge. {@code back}: the caller's layer goes. One holder; its stop, death or removal gives the stock block back.
     * No verb on a unit whose inputs carry no Dolby block (caps then lacks it).
     */
    private final class Dolby implements CoreCalls.Capability {
        /** the client whose set runs now */
        private Object setting;

        @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
            switch (verb) {
                case CoreProtocol.HDMI_DV_INFO: return dvInfo(client);
                case CoreProtocol.HDMI_DV_SET: return set(args, client);
                case CoreProtocol.HDMI_DV_BACK: {
                    dvRelease("back", client);
                    return dvInfo(client);
                }
                default: return null;
            }
        }

        @Override public String[] verbs() {
            synchronized (HdmiAudioCap.this) {
                if (dvPorts != null && dvPorts.isEmpty()) return new String[0];   // no input with Dolby Vision
            }
            return new String[] {CoreProtocol.HDMI_DV_INFO, CoreProtocol.HDMI_DV_SET, CoreProtocol.HDMI_DV_BACK};
        }

        @Override public Map<String, String> limits() {
            Map<String, String> m = new LinkedHashMap<>();
            synchronized (HdmiAudioCap.this) {
                StringBuilder s = new StringBuilder();
                if (dvPorts != null) for (int p : dvPorts) s.append(s.length() == 0 ? "" : "|").append(p);
                m.put(CoreProtocol.KEY_PORTS, s.toString());
            }
            return m;
        }

        @Override public void clientGone(Object client) {
            if (client == null) return;
            synchronized (HdmiAudioCap.this) {
                if (!client.equals(dvHolder) && !client.equals(setting)) return;
            }
            worker.post(() -> dvRelease("client gone", client), 0);
        }

        private Map<String, Object> set(Map<String, Object> args, Object client) {
            Object o = args == null ? null : args.get(CoreProtocol.KEY_OFF);
            if (!(o instanceof int[])) return refused(PORTS);
            Set<Integer> off = new TreeSet<>();
            for (int p : (int[]) o) {
                if (p < 1 || p > 4) return refused(PORTS);
                off.add(p);
            }
            synchronized (HdmiAudioCap.this) {
                if (dvHolder != null && !CoreCalls.sameApp(dvHolder, client)) return refused(BUSY);
                if (steps > 0) return refused(BUSY);
                if (dvPorts != null && !dvPorts.containsAll(off)) return refused(NO_DV);
                steps++;
                setting = client;
            }
            try {
                synchronized (io) {
                    int ch, fl;
                    synchronized (HdmiAudioCap.this) {
                        if (off.equals(dvOff)) {
                            dvHolder = off.isEmpty() ? null : client;      // as the PCM layer of an earlier life
                            return dvInfo(client);
                        }
                        ch = channels;
                        fl = floor;
                    }
                    String why = rebind(ch, off, fl, n -> {
                        dvOff.clear();
                        dvOff.addAll(off);
                        dvHolder = off.isEmpty() ? null : client;
                        last = "dolby vision off " + off + " files " + n;
                    });
                    return why == null ? dvInfo(client) : refused(why);
                }
            } finally {
                synchronized (HdmiAudioCap.this) {
                    steps--;
                    setting = null;
                }
            }
        }
    }

    /** The Dolby Vision layer of {@code client} goes: waits for a bind that runs. */
    private void dvRelease(String why, Object client) {
        synchronized (this) {
            if (!client.equals(dvHolder) && !client.equals(dolby.setting)) return;
            steps++;
        }
        try {
            synchronized (io) {
                int ch, fl;
                synchronized (this) {
                    if (!client.equals(dvHolder)) return;
                    ch = channels;
                    fl = floor;
                }
                String r = rebind(ch, Collections.emptySet(), fl, n -> {
                    dvHolder = null;
                    dvOff.clear();
                    last = "dolby vision back: " + why;
                });
                if (r != null && !BRIDGE.equals(r)) stockAll("dolby vision back: " + why);
            }
        } finally {
            synchronized (this) {
                steps--;
            }
        }
    }

    /**
     * dv_black's EDID part (Core API 11, DvBlackCap): every copy of an input whose stock files carry a version 2 Dolby
     * block says Target Min PQ {@code code} ({@link EdidDolby#compose(byte[], int, boolean, int)}; -1 = the stock
     * floor), in the same copy set as the PCM and Dolby Vision off layers, so a player that tone maps itself (low
     * latency Dolby Vision) aims at the same black as the projector's own DM. Inputs with Dolby Vision off keep it off.
     * Returns null, or the refusal: busy (a bind runs), edid, bridge. Never on the main thread (the bridge's seconds).
     */
    public String floor(int code) {
        if (code < -1 || code > 31) return EDID;
        synchronized (this) {
            if (code == floor) return null;
            if (steps > 0) return BUSY;
            steps++;
        }
        try {
            synchronized (io) {
                int ch;
                Set<Integer> off;
                synchronized (this) {
                    ch = channels;
                    off = new TreeSet<>(dvOff);
                }
                return rebind(ch, off, code, n -> {
                    floor = code;
                    last = "dolby vision floor " + code + " files " + n;
                });
            }
        } finally {
            synchronized (this) {
                steps--;
            }
        }
    }

    /** dv_black's Target Min code in the copies now, -1 stock (the tests and the log). */
    public synchronized int floor() {
        return floor;
    }

    /** hdmi_dv's view; the input on screen read outside the monitor. */
    private Map<String, Object> dvInfo(Object client) {
        int shown = unit.shownPort();
        Map<String, Object> r = new LinkedHashMap<>();
        synchronized (this) {
            r.put(CoreProtocol.KEY_PORTS, dvPorts == null ? new int[0] : ints(dvPorts));
            r.put(CoreProtocol.KEY_OFF, ints(dvOff));
            r.put(CoreProtocol.KEY_PORT, shown);
            r.put(CoreProtocol.KEY_HELD, client.equals(dvHolder));
            r.put(CoreProtocol.KEY_BUSY, dvHolder != null && !CoreCalls.sameApp(client, dvHolder));
        }
        return r;
    }
}
