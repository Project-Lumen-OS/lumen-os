// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.Objects;

/**
 * The size and the frame rate of the film a projector app plays (the panel's "Video" line), as far as they can be trusted:
 * a part of {@link SignalState}. Over the apps the vendor's getVideoInfo answers in mHz (24000, 23976), not in the 1/100 Hz
 * it uses over HDMI, and it also answers when nothing plays: the idle screen reads 60000 with ok, an old film's value can
 * outlive the film. So a size or a rate is shown only when ALL of these hold, and every doubt turns it into "unknown", never
 * into the last value:
 * <ul>
 *   <li>fresh playback evidence: the video app in front plays now ({@link #playback}, see {@link PlaybackEvidence}),
 *       the evidence is at most {@link #EVIDENCE_MS} old, and it has held for the same playback without a break
 *       since before the read was asked (a pause, a resume, a new session or another app starts a new run, so an
 *       answer to an older question never counts);</li>
 *   <li>the answer is ok and names a size that a film can have ({@link FilmSize}), or one of the rates measured on a real
 *       unit ({@link #VERIFIED}: Lumen Play, 24000 and 23976 in 20 of 20 reads; the idle default 60000 is not among them,
 *       any other rate stays unknown until it is measured). Neither waits for the other: a film at 50 frames a second has
 *       its size and no rate;</li>
 *   <li>{@link #AGREE} reads in a row name the same one, and the last one is at most {@link #READ_MS} old; another
 *       one (a new file in the same app and mode) is unknown until it is confirmed too, never the old one;</li>
 *   <li>an answer to a question older than one already taken is dropped (a late old answer never overwrites a newer
 *       one, e.g. a film's 24000 arriving after Home's invalid read).</li>
 * </ul>
 * A failed, invalid or foreign read, a pause, the end of the evidence and a change of the source drop both at
 * once. Plain Java, no clock of its own (times are uptime ms the caller gives), host tested.
 */
final class LocalVideo {
    /** The rates in mHz a real unit gave while a film of that rate played (see the class comment). */
    static final int[] VERIFIED = {23976, 24000};
    /** Playback evidence older than this counts for nothing (the state asks every tick, 500 ms). */
    static final long EVIDENCE_MS = 1_500L;
    /** A confirmed read lives this long (the card reads every 2 s). */
    static final long READ_MS = 5_000L;
    /** Reads in a row that must name the same size, or the same rate. */
    static final int AGREE = 2;

    private boolean playing;
    private String playback;
    private long evidenceAt, playingSince, lastAsked;
    private final Agreed<FilmSize> size = new Agreed<>();
    private final Agreed<Integer> rate = new Agreed<>();

    /** One thing that the answers tell, shown once {@link #AGREE} of them in a row name it. */
    private static final class Agreed<T> {
        private T candidate, shown;
        private int agree;
        private long shownAt;

        /** {@code v}: what this answer names, null = nothing that counts. */
        void read(T v, long now) {
            if (!Objects.equals(v, candidate)) drop();
            candidate = v;
            if (++agree >= AGREE) {
                shown = v;
                shownAt = now;
            }
        }

        T value(long now) { return now - shownAt <= READ_MS ? shown : null; }

        boolean pending() { return candidate != null && agree < AGREE; }

        void drop() {
            candidate = shown = null;
            agree = 0;
        }
    }

    /**
     * The evidence now: {@code id} names the playback that plays (the app in front and its session), null = nothing
     * plays. Nothing playing, or another playback than the one that was read (a pause and a resume, another
     * session, another app), starts over: no read of the old run counts for the new one.
     */
    void playback(String id, long at) {
        if (id == null) {
            playing = false;                                // nothing shows or counts until a new run starts
            return;
        }
        if (!playing || !id.equals(playback)) {
            playing = true;
            playback = id;
            playingSince = at;
            drop();
        }
        evidenceAt = at;
    }

    /**
     * One read: {@code milli} in mHz (0 = the call failed or said not ok) and the {@code frame} it named (null = none that a
     * film can have), asked at {@code askedAt}, answered at {@code now}. Counts only under unbroken, fresh playback evidence
     * that began before it was asked.
     */
    void read(int milli, FilmSize frame, long askedAt, long now) {
        if (askedAt < lastAsked) return;                    // a late answer to an older question
        lastAsked = askedAt;
        if (!playing || now - evidenceAt > EVIDENCE_MS || askedAt < playingSince) return;
        size.read(frame, now);
        rate.read(verified(milli) ? Integer.valueOf(milli) : null, now);
    }

    /** The read failed as a whole (no answer): nothing stays. */
    void failed() { drop(); }

    /** The size to show, null = unknown. */
    FilmSize size(long now) { return plays(now) ? size.value(now) : null; }

    /** The rate to show in mHz, 0 = unknown. */
    int rate(long now) {
        Integer milli = plays(now) ? rate.value(now) : null;
        return milli == null ? 0 : milli;
    }

    private boolean plays(long now) { return playing && now - evidenceAt <= EVIDENCE_MS; }

    /** A size or a rate waits for its confirming read: ask again soon. */
    boolean pending() { return playing && (size.pending() || rate.pending()); }

    /** The source changed (another input, the panel opened again): start over. */
    void reset() {
        playing = false;                                    // the next evidence is a new run
        lastAsked = 0;
    }

    static boolean verified(int milli) {
        for (int r : VERIFIED) if (r == milli) return true;
        return false;
    }

    private void drop() {
        size.drop();
        rate.drop();
    }
}
