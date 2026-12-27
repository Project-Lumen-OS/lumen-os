// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import org.lumen.moduleapi.CorePort;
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
 * the worker and the family's watcher ({@link #onPort}, {@link #onEarc}, {@link #startup}): never call those on the
 * main thread.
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

    /** What the copies say: LPCM channels (0: the stock audio), the inputs without Dolby Vision, the Target Min PQ code of dv_black (-1: stock). */
    private record Layers(int channels, Set<Integer> dvOff, int floor) {
        static final Layers STOCK = new Layers(0, Set.of(), -1);

        Layers withChannels(int n) { return new Layers(n, dvOff, floor); }

        Layers withDvOff(Set<Integer> inputs) { return new Layers(channels, inputs, floor); }

        Layers withFloor(int code) { return new Layers(channels, dvOff, code); }
    }

    /** A layer that one module holds at a time. The monitor of the owner guards it. */
    private static final class Lease {
        /** The layer as in the vendor's files, the others as they are. */
        final UnaryOperator<Layers> stock;
        /** How the log begins when it goes. */
        final String back;
        /** Who holds it, and whose pcm or set runs now; null: nobody. */
        Object holder, asking;

        Lease(String back, UnaryOperator<Layers> stock) {
            this.back = back;
            this.stock = stock;
        }

        boolean other(Object client) { return holder != null && !CoreCalls.sameApp(holder, client); }

        /** {@code client} has it, or will when its call is through. */
        boolean of(Object client) { return client != null && (client.equals(holder) || client.equals(asking)); }
    }

    /** What lies over the vendor files and belongs to nobody. UNKNOWN: the bridge has not said yet whether an earlier run of the app left copies. */
    private enum Left { NOTHING, COPIES, UNKNOWN }

    private final Unit unit;
    /** Where the release of a gone holder runs (the family's bridge thread). */
    private final Debt.Worker worker;
    /** The bridge still owes the vendor files, or the input on screen has not read its files yet. */
    private final Debt debt;
    /** Held across the unit's slow calls, one at a time; never together with a wait for this object's monitor. */
    private final Object io = new Object();
    private final Lease pcm = new Lease("back: ", l -> l.withChannels(0)), dv = new Lease("dolby vision back: ", l -> l.withDvOff(Set.of()));
    private Layers layers = Layers.STOCK;
    /** the inputs whose stock files carry the Dolby block, null until the stock files were read */
    private Set<Integer> dvPorts;
    /** binds and unbinds running or waiting for {@link #io}: a pcm or set meanwhile is busy */
    private int steps;
    /** per input the copies bound for it now (their names and contents); absent = its stock files */
    private Map<Integer, String> want = Map.of();
    /** per input what it read last as far as Core knows; absent = its stock files */
    private final Map<Integer, String> loaded = new TreeMap<>();
    private String last = "";
    /** Under {@link #io}. */
    private Left left = Left.NOTHING;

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
    public CoreCalls.Capability dolby() { return new Dolby(); }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        return switch (verb) {
            case VERB_INFO -> info(client);
            case VERB_PCM -> {
                Object n = args == null ? null : args.get(CoreProtocol.KEY_CHANNELS);
                String why = n instanceof Integer channels && (channels == 6 || channels == 8)
                        ? take(pcm, client, l -> l.withChannels(channels), "pcm " + channels) : CHANNELS;
                yield why == null ? info(client) : CoreCalls.refused(why);
            }
            case VERB_BACK -> {
                release(pcm, "back", client);
                yield info(client);
            }
            default -> null;
        };
    }

    @Override public String[] verbs() {
        return new String[] {VERB_INFO, VERB_PCM, VERB_BACK};
    }

    @Override public Map<String, String> limits() {
        return Map.of(CoreProtocol.KEY_CHANNELS, "6|8", CoreProtocol.KEY_EARC, "required", CoreProtocol.KEY_ROUTE, unit.route());
    }

    @Override public void clientGone(Object client) { gone(pcm, client); }

    /** The kill switch: returns at once; the holder's copies go on the worker (after a bind of it that still runs). */
    private void gone(Lease lease, Object client) {
        synchronized (this) {
            if (!lease.of(client)) return;
        }
        worker.post(() -> release(lease, "client gone", client), 0);
    }

    /** The family's HDMI session moved to {@code port} (0 = none): a due reload of that input. The family's watcher. */
    public void onPort(int port) {
        if (port <= 0) return;
        synchronized (io) {
            unbindLeft();
            reloadIfDue(port);
            settle(port, Debt.FIRST_MS);
        }
    }

    /** The time of the next try has come: the bridge first, then the input on screen. */
    private void again(long next) {
        synchronized (io) {
            boolean first = left == Left.UNKNOWN;
            unbindLeft();
            syncShown(next);
            if (first && left != Left.UNKNOWN) learn();       // the bridge was not there at the start
        }
    }

    /** Under {@link #io}: what the bridge or the input {@code port} on screen did not do is asked again in {@code next} ms. */
    private void settle(int port, long next) {
        if (left != Left.NOTHING || due(port)) debt.owe(next);
    }

    /** {@code port} has read other files than those of now. */
    private synchronized boolean due(int port) { return !Objects.equals(want.get(port), loaded.get(port)); }

    /** The eARC link changed: without it the PCM layer goes at once (plain ARC carries two channels). The watcher. */
    public void onEarc(boolean linked) {
        if (linked) return;
        synchronized (io) {
            if (left != Left.NOTHING) {
                unbindLeft();
                syncShown();
            }
        }
        release(pcm, "eARC gone", null);
    }

    /**
     * Core has started: the binds that an earlier run of the app has left go, and the inputs are read once ({@link #learn}). A bridge that
     * does not answer yet is asked again. The family's bridge thread.
     */
    public void startup() {
        synchronized (io) {
            left = Left.UNKNOWN;
            unbindLeft();
            syncShown();
        }
        learn();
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
            Map<String, byte[]> stock = stock();
            if (!stock.isEmpty()) learn(stock);
        }
    }

    /** For the log and the tests: what happened last. */
    public synchronized String last() {
        return last;
    }

    /**
     * {@code client} wants its layer as {@code change} makes it. Null when it is so now, or the refusal. Nobody waits for the bridge: while a
     * bind or unbind runs the answer is busy, and so nobody else becomes the holder meanwhile.
     */
    private String take(Lease lease, Object client, UnaryOperator<Layers> change, String what) {
        synchronized (this) {
            if (lease.other(client) || steps > 0) return BUSY;
            steps++;
            lease.asking = client;
        }
        return onBridge(() -> {
            if (lease == pcm && !unit.earcLinked()) return NO_EARC;
            Layers next;
            boolean same;
            synchronized (this) {
                next = change.apply(layers);
                same = next.equals(layers);
                if (same) lease.holder = holder(lease, next, client);      // the copies of its earlier life are its own now, and stay
            }
            return same ? null : rebind(next, n -> {
                lease.holder = holder(lease, next, client);
                last = what + " files " + n;
            });
        });
    }

    /** Nobody holds a layer that says what the vendor's files say. */
    private static Object holder(Lease lease, Layers now, Object client) { return lease.stock.apply(now).equals(now) ? null : client; }

    /** The layer goes (of {@code client} only, or of anyone when null): waits for a bind that runs. */
    private void release(Lease lease, String why, Object client) {
        synchronized (this) {
            if (client != null && !lease.of(client)) return;      // nothing of its
            steps++;
        }
        this.<Void>onBridge(() -> {
            Layers without;
            synchronized (this) {
                boolean its = lease.holder != null && (client == null || client.equals(lease.holder));
                without = its ? lease.stock.apply(layers) : null;
            }
            if (without == null) return null;
            String r = rebind(without, n -> {
                lease.holder = null;
                last = lease.back + why;
            });
            if (r != null && !BRIDGE.equals(r)) stockAll(lease.back + why);      // its copies never stay
            return null;
        });
    }

    /** Does {@code job} with the bridge for itself; the caller has counted it in {@link #steps}. */
    private <T> T onBridge(Supplier<T> job) {
        try {
            synchronized (io) {
                return job.get();
            }
        } finally {
            synchronized (this) {
                steps--;
                pcm.asking = dv.asking = null;
            }
        }
    }

    /**
     * Binds the copy set of {@code next}, or unbinds when no file changes; under {@link #io}, never under the monitor. On success {@code
     * commit} records the holder under the monitor (with the number of files bound), then the input on screen reads its files again when
     * they changed. Returns null, or the refusal: EDID (no usable stock file, a copy the gate refuses), NO_DV, BRIDGE (the bridge failed:
     * everything is unbound, all layers are gone).
     */
    private String rebind(Layers next, IntConsumer commit) {
        Map<String, byte[]> copies = new LinkedHashMap<>();
        Map<Integer, String> inputs = new TreeMap<>();
        String why = next.equals(Layers.STOCK) ? null : compose(next, copies, inputs);
        if (why != null) return why;
        if (!put(copies)) {
            stockAll("bridge refused");
            return BRIDGE;
        }
        synchronized (this) {
            want = inputs;
            layers = next;
            commit.accept(copies.size());
        }
        syncShown();
        return null;
    }

    /** The stock files that {@code next} changes into {@code copies}, and what each input reads then into {@code inputs}. Null, or the refusal. */
    private String compose(Layers next, Map<String, byte[]> copies, Map<Integer, String> inputs) {
        Map<String, byte[]> stock = stock();
        if (stock.isEmpty() || stock.size() > MAX_FILES) return EDID;
        for (String name : stock.keySet()) if (EdidCap.port(name) == EdidCap.NONE) return EDID;
        if (!learn(stock).containsAll(next.dvOff())) return NO_DV;
        for (Map.Entry<String, byte[]> f : stock.entrySet()) {
            String name = f.getKey();
            int port = EdidCap.port(name);
            byte[] copy;
            try {
                copy = EdidDolby.compose(f.getValue(), next.channels(), next.dvOff().contains(port), next.floor());
            } catch (IllegalArgumentException x) {
                synchronized (this) {
                    last = "refused " + name + ": " + x.getMessage();
                }
                return EDID;
            }
            if (!EdidDolby.allowed(f.getValue(), copy)) return EDID;
            if (copy == f.getValue()) continue;                   // unchanged: the input keeps the vendor's file
            copies.put(name, copy);
            inputs.merge(port, name + ":" + Arrays.hashCode(copy) + ";", String::concat);
        }
        return null;
    }

    /** Every stock file by its name, none when the bridge does not give them. Under {@link #io}. */
    private Map<String, byte[]> stock() {
        try {
            Map<String, byte[]> stock = unit.stock();
            return stock == null ? Map.of() : stock;
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** Under {@link #io}: {@code copies} lie over the vendor files, or nothing does. False when the bridge did not bind them. */
    private boolean put(Map<String, byte[]> copies) {
        if (copies.isEmpty()) {
            unbind();                                             // nobody holds anything, also when the bridge still owes the way back
            return true;
        }
        try {
            if (!unit.bind(copies)) return false;
        } catch (Exception x) {
            return false;
        }
        if (left == Left.UNKNOWN) anyMayHoldACopy();
        left = Left.NOTHING;                                      // they lie in the place of the ones that were left
        return true;
    }

    /** Every bind away and all layers gone (a bridge that failed, a layer that cannot go alone). Under {@link #io}. */
    private void stockAll(String why) {
        unbind();                                             // a bridge that answered late may still have bound some
        synchronized (this) {
            pcm.holder = dv.holder = null;
            layers = Layers.STOCK;
            want = Map.of();
            last = why;
        }
        syncShown();
    }

    private void unbindLeft() {
        if (left != Left.NOTHING) unbind();
    }

    /** {@link #left} says whether a copy still lies there. If so it is asked again (Debt, the next input on screen), the next bind replaces it, a reboot drops it. */
    private void unbind() {
        if (left != Left.UNKNOWN) {
            left = Boolean.TRUE.equals(answer(unit::unbind)) ? Left.NOTHING : Left.COPIES;
            return;
        }
        Boolean were = answer(unit::unbindLeft);
        if (were == null) return;
        if (were) anyMayHoldACopy();
        left = Left.NOTHING;
    }

    /** What the bridge says, null when it says nothing. */
    private static Boolean answer(Callable<Boolean> question) {
        try {
            return question.call();
        } catch (Exception e) {
            return null;
        }
    }

    /** Copies of an earlier run lay over the files, and any input may have read one: it reads the stock file again when it is on screen. */
    private synchronized void anyMayHoldACopy() {
        for (int port = 1; port <= 4; port++) loaded.put(port, LEFTOVER);
        last = "leftover binds taken back";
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
        if (left != Left.NOTHING) return;                     // it would read the copy again, and count as done
        String now, why;
        synchronized (this) {
            if (!due(port)) return;
            now = want.get(port);
            why = now == null ? "stock EDID"
                    : (pcm.holder != null ? "multichannel PCM EDID" : "EDID") + (layers.dvOff().contains(port) ? " without Dolby Vision" : "");
        }
        if (!unit.reload(port, why)) return;
        synchronized (this) {
            if (now == null) loaded.remove(port);
            else loaded.put(port, now);
        }
    }

    /** The inputs of these stock files that carry the Dolby block, kept for hdmi_dv. */
    private Set<Integer> learn(Map<String, byte[]> stock) {
        Set<Integer> ports = new TreeSet<>();
        stock.forEach((name, edid) -> {
            if (EdidCap.port(name) != EdidCap.NONE && EdidDolby.hasDv(edid)) ports.add(EdidCap.port(name));
        });
        synchronized (this) {
            dvPorts = ports;
        }
        return ports;
    }

    /** The module's view; the unit's two cheap reads outside the monitor. */
    private Map<String, Object> info(Object client) {
        boolean earc = unit.earcLinked();
        String route = unit.route();
        synchronized (this) {
            boolean held = pcm.holder != null;
            return CorePort.args(CoreProtocol.KEY_EARC, earc, CoreProtocol.KEY_ROUTE, route,
                    CoreProtocol.KEY_HELD, client.equals(pcm.holder), CoreProtocol.KEY_BUSY, pcm.other(client),
                    CoreProtocol.KEY_CHANNELS, held ? layers.channels() : 2, CoreProtocol.KEY_PORTS, held ? ints(read()) : new int[0]);
        }
    }

    /** The inputs that read the copies bound for them now. Under the monitor. */
    private Set<Integer> read() {
        Set<Integer> s = new TreeSet<>(want.keySet());
        s.removeIf(this::due);
        return s;
    }

    private static int[] ints(Set<Integer> s) { return s.stream().mapToInt(Integer::intValue).toArray(); }

    /** The inputs that hold or may hold a copy (the tests). */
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
        @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
            return switch (verb) {
                case CoreProtocol.HDMI_DV_INFO -> info(client);
                case CoreProtocol.HDMI_DV_SET -> {
                    String why = set(args, client);
                    yield why == null ? info(client) : CoreCalls.refused(why);
                }
                case CoreProtocol.HDMI_DV_BACK -> {
                    release(dv, "back", client);
                    yield info(client);
                }
                default -> null;
            };
        }

        @Override public String[] verbs() {
            Set<Integer> ports = ports();
            if (ports != null && ports.isEmpty()) return new String[0];   // no input with Dolby Vision
            return new String[] {CoreProtocol.HDMI_DV_INFO, CoreProtocol.HDMI_DV_SET, CoreProtocol.HDMI_DV_BACK};
        }

        @Override public Map<String, String> limits() {
            Set<Integer> ports = ports();
            return Map.of(CoreProtocol.KEY_PORTS, ports == null ? "" : ports.stream().map(String::valueOf).collect(Collectors.joining("|")));
        }

        private Set<Integer> ports() {
            synchronized (HdmiAudioCap.this) {
                return dvPorts;
            }
        }

        @Override public void clientGone(Object client) { gone(dv, client); }

        private String set(Map<String, Object> args, Object client) {
            if (args == null || !(args.get(CoreProtocol.KEY_OFF) instanceof int[] list)) return PORTS;
            Set<Integer> off = new TreeSet<>();
            for (int p : list) {
                if (p < 1 || p > 4) return PORTS;
                off.add(p);
            }
            synchronized (HdmiAudioCap.this) {
                if (dv.other(client) || steps > 0) return BUSY;
                if (dvPorts != null && !dvPorts.containsAll(off)) return NO_DV;
            }
            return take(dv, client, l -> l.withDvOff(off), "dolby vision off " + off);
        }

        /** The input on screen is read outside the monitor. */
        private Map<String, Object> info(Object client) {
            int shown = unit.shownPort();
            synchronized (HdmiAudioCap.this) {
                return CorePort.args(CoreProtocol.KEY_PORTS, dvPorts == null ? new int[0] : ints(dvPorts), CoreProtocol.KEY_OFF, ints(layers.dvOff()),
                        CoreProtocol.KEY_PORT, shown, CoreProtocol.KEY_HELD, client.equals(dv.holder), CoreProtocol.KEY_BUSY, dv.other(client));
            }
        }
    }

    /**
     * dv_black's EDID part (Core API 11, DvBlackCap): every copy of an input whose stock files carry a version 2 Dolby
     * block says Target Min PQ {@code code} ({@link EdidDolby#compose}; -1 = the stock
     * floor), in the same copy set as the PCM and Dolby Vision off layers, so a player that tone maps itself (low
     * latency Dolby Vision) aims at the same black as the projector's own DM. Inputs with Dolby Vision off keep it off.
     * Returns null, or the refusal: busy (a bind runs), edid, bridge. Never on the main thread (the bridge's seconds).
     */
    public String floor(int code) {
        if (code < -1 || code > 31) return EDID;
        synchronized (this) {
            if (code == layers.floor()) return null;
            if (steps > 0) return BUSY;
            steps++;
        }
        return onBridge(() -> {
            Layers next;
            synchronized (this) {
                next = layers.withFloor(code);
            }
            return rebind(next, n -> last = "dolby vision floor " + code + " files " + n);
        });
    }

    /** dv_black's Target Min code in the copies now, -1 stock (the tests). */
    synchronized int floor() {
        return layers.floor();
    }
}
