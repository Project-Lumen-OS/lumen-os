// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

import org.lumen.moduleapi.CoreProtocol;

/**
 * SoundInfo's rule, run every {@link #TICK_MS} while its row is on: asks Kodi what it plays at most once a second,
 * reads the sound track of that file ahead of the playhead on a reader thread (10 s at a time, the next stretch 4 s
 * before the end), and hands Lumen Core's overlay host the card of the moment, only when it changed and never faster
 * than Core takes it. Without anything to show it says why for {@link #STATUS_MS}, then hides. Core hides the card
 * under every menu by itself and removes it when the module stops.
 */
final class SoundInfo {
    static final long TICK_MS = CoreProtocol.CARD_RATE_MS, KODI_MS = 1000, STATUS_MS = 8000;

    /** Lumen Core (the module's ModuleLink). */
    interface Core {
        Map<String, Object> call(String op, Map<String, Object> args);
    }

    /** Opens a file for reading. */
    interface Files {
        Mkv.Source open(String path) throws IOException;
    }

    private final Core core;
    private final Kodi kodi;
    private final Files files;
    private final SoundCard.Texts texts;
    private final Executor reader;
    private final LongSupplier clock;

    private long kodiAt = Long.MIN_VALUE / 2;
    private Kodi.Now playing;
    private long anchorMs;
    private volatile String openFile;
    private volatile Mkv.Source source;
    private volatile Mkv mkv;
    private volatile Mkv.Track track;
    private volatile String problem;
    private volatile Window window;
    private volatile boolean reading;
    private float[] shown = new float[0];
    private long meterAt;
    private Map<String, Object> lastCard;
    private long lastShow = Long.MIN_VALUE / 2;
    private String status;
    private long statusSince;
    private boolean hidden = true;

    SoundInfo(Core core, Kodi kodi, Files files, SoundCard.Texts texts, Executor reader, LongSupplier clock) {
        this.core = core;
        this.kodi = kodi;
        this.files = files;
        this.texts = texts;
        this.reader = reader;
        this.clock = clock;
    }

    void tick() {
        long now = clock.getAsLong();
        if (now - kodiAt >= KODI_MS) {
            kodiAt = now;
            playing = kodi.now();
            anchorMs = now;
        }
        Kodi.Now p = playing;
        if (p == null) {
            status(kodi.missing == Kodi.Missing.NO_ANSWER ? "si_st_kodi_off" : "si_st_kodi", now);
            return;
        }
        if (!Kodi.localFile(p.file)) {
            status("si_st_net", now);
            return;
        }
        if (!p.file.equals(openFile)) open(p.file, p.audioIndex);
        if (problem != null) {
            status(problem, now);
            return;
        }
        double t = p.seconds + p.speed * (now - anchorMs) / 1000.0;
        Window w = window;
        if (Window.needsRead(w, t) && !reading && mkv != null && track != null) read(t);
        if (w == null) {
            status("si_st_reading", now);
            return;
        }
        int index = w.indexAt(t);
        meters(w, index, now);
        show(SoundCard.of(w, index, shown, texts), now);
    }

    /** The card goes (the row went off, the service stops). */
    void stop() {
        core.call(CoreProtocol.CAP_OVERLAY + "." + CoreProtocol.OVERLAY_HIDE, null);
        lastCard = null;
        hidden = true;
    }

    /** The service ends: the card goes and the file is let go. */
    void end() {
        stop();
        Mkv.Source s = source;
        source = null;
        close(s);
    }

    private static void close(Mkv.Source s) {
        if (s instanceof java.io.Closeable) {
            try {
                ((java.io.Closeable) s).close();
            } catch (IOException e) {
                // nothing held any more either way
            }
        }
    }

    private void open(String file, int audioIndex) {
        openFile = file;
        mkv = null;
        track = null;
        window = null;
        problem = null;
        reading = true;
        Mkv.Source old = source;
        source = null;
        reader.execute(() -> {
            close(old);
            try {
                Mkv.Source s = files.open(file);
                source = s;
                Mkv m = Mkv.open(s);
                if (m == null) problem = "si_st_format";
                else if (m.audio.isEmpty()) problem = "si_st_track";
                else {
                    track = audioIndex >= 0 && audioIndex < m.audio.size() ? m.audio.get(audioIndex) : m.audio.get(0);
                    mkv = m;
                }
            } catch (SecurityException e) {
                problem = "si_st_access";
            } catch (IOException e) {
                problem = e instanceof java.io.FileNotFoundException ? "si_st_access" : "si_st_track";
            } finally {
                reading = false;
            }
        });
    }

    private void read(double t) {
        reading = true;
        Mkv m = mkv;
        Mkv.Track tr = track;
        String file = openFile;
        double from = Math.max(0, t - Window.BACK);
        reader.execute(() -> {
            try {
                Window w = Analyzer.read(m, tr, from, from + Window.SECONDS);
                if (file.equals(openFile)) window = w;
            } catch (IOException | RuntimeException e) {
                if (file.equals(openFile)) problem = "si_st_track";
            } finally {
                reading = false;
            }
        });
    }

    /** The shown meters: up at once, falling at Levels.FALL_DB_PER_S. */
    private void meters(Window w, int index, long now) {
        Window.Moment m = index >= 0 ? w.moments.get(index) : null;
        if (shown.length != w.channels.length) {
            shown = new float[w.channels.length];
            Arrays.fill(shown, Levels.SILENT);
        }
        long dt = now - meterAt;
        meterAt = now;
        for (int c = 0; c < shown.length; c++) {
            float db = m != null && c < m.levels.length ? m.levels[c] : Levels.SILENT;
            shown[c] = Levels.fall(shown[c], db, dt);
        }
    }

    private void status(String key, long now) {
        if (!key.equals(status)) {
            status = key;
            statusSince = now;
            lastCard = null;
        }
        if (now - statusSince < STATUS_MS) show(SoundCard.status(texts.get(key), texts), now);
        else if (!hidden) stop();
    }

    private void show(Map<String, Object> card, long now) {
        if (now - lastShow < CoreProtocol.CARD_RATE_MS || same(card, lastCard)) return;
        // a moment's card (image or bars) ends the status, so a later status shows its full time again
        if (card.get(CoreProtocol.KEY_IMG) != null || card.get(CoreProtocol.KEY_BARS) != null) status = null;
        Map<String, Object> r = core.call(CoreProtocol.CAP_OVERLAY + "." + CoreProtocol.OVERLAY_SHOW, new HashMap<>(card));
        lastShow = now;
        if (r != null && Boolean.TRUE.equals(r.get(CoreProtocol.KEY_REFUSED))
                && CoreProtocol.WHY_RATE.equals(r.get(CoreProtocol.KEY_REASON))) return;
        lastCard = card;
        hidden = false;
    }

    /** Two cards draw the same (text, image, bars). */
    static boolean same(Map<String, Object> a, Map<String, Object> b) {
        if (a == null || b == null) return a == b;
        if (!a.keySet().equals(b.keySet())) return false;
        for (Map.Entry<String, Object> e : a.entrySet()) {
            Object x = e.getValue(), y = b.get(e.getKey());
            if (x instanceof byte[] && y instanceof byte[]) {
                if (!Arrays.equals((byte[]) x, (byte[]) y)) return false;
            } else if (x instanceof int[] && y instanceof int[]) {
                if (!Arrays.equals((int[]) x, (int[]) y)) return false;
            } else if (x instanceof String[] && y instanceof String[]) {
                if (!Arrays.equals((String[]) x, (String[]) y)) return false;
            } else if (x == null ? y != null : !x.equals(y)) return false;
        }
        return true;
    }
}
