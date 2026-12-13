// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executor;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "hdmi_audio" (Core API level 3): multichannel PCM from the HDMI inputs to an eARC receiver. A module asks
 * {@code hdmi_audio.pcm channels=6|8}; Core then makes every EDID file of every HDMI input a copy of the unit's own stock
 * file whose LPCM descriptor and speaker allocation say 5.1 or 7.1 ({@link EdidAudio}, nothing else changes), binds the
 * copies from RAM over the vendor files (the image's root bridge lumen_edid of the vendor layer) and lets the input on screen read its
 * EDID again (the relink's own flip and write back: two HPD pulses). An input that is not on screen reads it when it
 * comes on screen ({@link #onPort}); the vendor loads an input's file only when its EDID index is written.
 *
 * <p>Safety, Core's and not the module's: (1) only while the sound output is HDMI eARC with the link up: plain ARC
 * (IEC 60958, two channels) cannot carry it, and a source told "5.1 PCM" would send what the receiver never gets, so
 * {@code pcm} is refused without eARC and Core takes the copies back the moment eARC goes ({@link #onEarc}); (2) every
 * copy passes {@link EdidAudio#onlyAudioChanged} or nothing is bound; (3) one holder; (4) kill switch: the holder's
 * session dies, closes or its package goes ({@link #clientGone}) = the stock files back, each input reloaded when it is
 * on screen; (5) a reboot drops the binds (tmpfs).
 *
 * <p>What the copies do NOT do: route the PCM. With them the receiver gets what the vendor's default sound path makes of
 * a multichannel PCM input; the chip's HDMI RX to eARC hardware bypass (mik.ko MI_AOUT attr 0x120D) and the vendor's
 * "customer SAD" mode (MI_EXTIN attr 24) are refused to every user space caller by mik.ko's parameter size tables (kernel
 * callers only). {@link Unit#route} names the path so a module can say it.
 *
 * <p>Threads: any. The unit's slow calls (the bridge's stock, bind and unbind take seconds, a reload is a relink on the
 * HAL) run one at a time under a lock of their own, never under this object's monitor, which only guards the state
 * for a moment: info, {@link #last}, {@link #clientGone} and every other reader answer at once while a bind runs
 * (LR-DSYG5C: the main thread waited in clientGone for the monitor a binder thread held across 16 s of bridge waits,
 * and the projector app was killed). A pcm that comes while a bind or unbind runs is refused busy instead of waiting.
 * A gone holder's release runs on the worker given at construction, never on the thread that reports it (Core's gone
 * thread is the family's HAL thread). The lock of the slow calls is taken only by module binder threads, the worker and
 * the family's watcher ({@link #onPort}, {@link #onEarc}, {@link #leftover}): never call those on the main thread.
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

        /** Takes every bind away: the vendor files are stock again. */
        boolean unbind() throws Exception;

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
    /** At most this many files are bound (8 names x 4 inputs). */
    static final int MAX_FILES = 32;

    private final Unit unit;
    /** Where the release of a gone holder runs (the family's bridge thread). */
    private final Executor worker;
    /** Held across the unit's slow calls, one at a time; never together with a wait for this object's monitor. */
    private final Object io = new Object();
    private Object holder;
    private int channels;
    private boolean bound;
    /** binds and unbinds running or waiting for {@link #io}: a pcm meanwhile is busy */
    private int steps;
    /** the client whose pcm runs now, null when none */
    private Object binding;
    /** inputs reloaded with the copies while bound */
    private final Set<Integer> done = new TreeSet<>();
    /** inputs whose receiver may still hold a copy: reloaded when they are on screen after the copies went */
    private final Set<Integer> held = new TreeSet<>();
    private String last = "";

    /** A capability whose gone holders are released on the reporting thread (the host tests). */
    public HdmiAudioCap(Unit unit) {
        this(unit, Runnable::run);
    }

    /** {@code worker}: the thread a gone holder's release runs on, never the main or a HAL thread. */
    public HdmiAudioCap(Unit unit, Executor worker) {
        this.unit = unit;
        this.worker = worker;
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
        worker.execute(() -> release("client gone", client));
    }

    /** The family's HDMI session moved to {@code port} (0 = none): a due reload of that input. The family's watcher. */
    public void onPort(int port) {
        if (port <= 0) return;
        synchronized (io) {
            boolean copy;
            synchronized (this) {
                if (bound && !done.contains(port)) {
                    copy = true;
                } else if (!bound && held.contains(port)) {
                    copy = false;
                } else {
                    return;
                }
            }
            if (!unit.reload(port, copy ? "multichannel PCM EDID" : "stock EDID")) return;
            synchronized (this) {
                if (copy) {
                    done.add(port);
                    held.add(port);
                } else {
                    held.remove(port);
                }
            }
        }
    }

    /** The eARC link changed: without it the copies go at once (plain ARC carries two channels). The family's watcher. */
    public void onEarc(boolean linked) {
        if (linked) return;
        synchronized (this) {
            if (!bound && steps == 0) return;
        }
        release("eARC gone", null);
    }

    /**
     * Core started while a bind of an earlier run was still there (the projector app restarted; the root bridge said it
     * took binds away): these inputs may still hold a copy and read the stock file again when they are on screen.
     */
    public void leftover(int... ports) {
        if (ports == null) return;
        synchronized (this) {
            for (int p : ports) if (p > 0) held.add(p);
            last = "leftover binds taken back";
        }
        synchronized (io) {
            shownBack();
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
            if (holder != null && !holder.equals(client)) return refused(BUSY);
            if (steps > 0) return refused(BUSY);              // a bind or unbind runs: nobody waits for the bridge
            steps++;
            binding = client;
        }
        try {
            synchronized (io) {
                return bindCopies(ch, client);
            }
        } finally {
            synchronized (this) {
                steps--;
                binding = null;
            }
        }
    }

    /** The copies of {@code ch} channels bound for {@code client}; under {@link #io}, never under the monitor. */
    private Map<String, Object> bindCopies(int ch, Object client) throws Exception {
        if (!unit.earcLinked()) return refused(NO_EARC);
        synchronized (this) {
            if (holder != null && !holder.equals(client)) return refused(BUSY);
            if (bound && ch == channels) return info(client);
        }
        Map<String, byte[]> stock = unit.stock();
        if (stock == null || stock.isEmpty() || stock.size() > MAX_FILES) return refused(EDID);
        Map<String, byte[]> copies = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> f : stock.entrySet()) {
            if (port(f.getKey()) <= 0) return refused(EDID);
            byte[] e;
            try {
                e = EdidAudio.withPcm(f.getValue(), ch, 0);
            } catch (IllegalArgumentException x) {
                synchronized (this) {
                    last = "refused " + f.getKey() + ": " + x.getMessage();
                }
                return refused(EDID);
            }
            if (!EdidAudio.onlyAudioChanged(f.getValue(), e)) return refused(EDID);
            copies.put(f.getKey(), e);
        }
        boolean ok;
        try {
            ok = unit.bind(copies);
        } catch (Exception x) {
            ok = false;
        }
        if (!ok) {
            try {
                unit.unbind();                        // a bridge that answered late may still have bound some
            } catch (Exception ignored) {
                // the next bind replaces them, a reboot drops them
            }
            boolean was;
            synchronized (this) {
                was = bound;
                if (bound) {                          // the earlier copies went with it
                    bound = false;
                    holder = null;
                    channels = 0;
                    done.clear();
                }
                last = "bridge refused";
            }
            if (was) shownBack();
            return refused(BRIDGE);
        }
        synchronized (this) {
            holder = client;
            channels = ch;
            bound = true;
            done.clear();
            last = "pcm " + ch + " files " + copies.size();
        }
        int shown = unit.shownPort();
        if (shown > 0 && unit.reload(shown, "multichannel PCM EDID")) {
            synchronized (this) {
                done.add(shown);
                held.add(shown);
            }
        }
        return info(client);
    }

    /** The copies go (of {@code client} only, or of anyone when null): waits for a bind that runs, then unbinds. */
    private void release(String why, Object client) {
        synchronized (this) {
            if (client != null && !client.equals(holder) && !client.equals(binding)) return;   // nothing of its
            steps++;
        }
        try {
            synchronized (io) {
                synchronized (this) {
                    if (!bound || (client != null && !client.equals(holder))) return;
                }
                try {
                    unit.unbind();
                } catch (Exception ignored) {
                    // nothing more to do: a reboot drops the binds
                }
                synchronized (this) {
                    bound = false;
                    holder = null;
                    channels = 0;
                    done.clear();
                    last = "back: " + why;
                }
                shownBack();
            }
        } finally {
            synchronized (this) {
                steps--;
            }
        }
    }

    /** The input on screen reads the stock file again when it may hold a copy. Under {@link #io}. */
    private void shownBack() {
        int shown = unit.shownPort();
        boolean due;
        synchronized (this) {
            due = shown > 0 && held.contains(shown);
        }
        if (due && unit.reload(shown, "stock EDID")) {
            synchronized (this) {
                held.remove(shown);
            }
        }
    }

    /** The module's view; the unit's two cheap reads outside the monitor. */
    private Map<String, Object> info(Object client) {
        boolean earc = unit.earcLinked();
        String route = unit.route();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_EARC, earc);
        r.put(CoreProtocol.KEY_ROUTE, route);
        synchronized (this) {
            r.put(CoreProtocol.KEY_HELD, bound && client != null && client.equals(holder));
            r.put(CoreProtocol.KEY_BUSY, bound && (client == null || !client.equals(holder)));
            r.put(CoreProtocol.KEY_CHANNELS, bound ? channels : 2);
            int[] p = new int[done.size()];
            int k = 0;
            for (int x : done) p[k++] = x;
            r.put(CoreProtocol.KEY_PORTS, p);
        }
        return r;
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
        return Collections.unmodifiableSet(new TreeSet<>(held));
    }
}
