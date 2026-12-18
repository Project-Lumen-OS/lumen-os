// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

/**
 * The frame rate of the film a projector app plays (the panel's "Video" line), as far as it can be trusted. Over the
 * apps the vendor's getVideoInfo answers in mHz (24000, 23976), not in the 1/100 Hz it uses over HDMI, and it also
 * answers when nothing plays: the idle screen reads 60000 with ok, an old film's value can outlive the film. So a rate
 * is shown only when ALL of these hold, and every doubt turns it into "unknown", never into the last value:
 * <ul>
 *   <li>fresh playback evidence: the video app in front plays now ({@link #playback}, see {@link PlaybackEvidence}),
 *       the evidence is at most {@link #the working notes} old, and it has held for the same playback without a break
 *       since before the read was asked (a pause, a resume, a new session or another app starts a new run, so an
 *       answer to an older question never counts);</li>
 *   <li>the answer is ok and one of the rates measured on a real unit ({@link #VERIFIED}: Flagship Live beta7, Lumen
 *       Play, 24000 and 23976 in 20 of 20 reads; the idle default 60000 is not among them, any other rate stays
 *       unknown until it is measured);</li>
 *   <li>{@link #AGREE} reads in a row name the same rate, and the last one is at most {@link #READ_MS} old; another
 *       rate (a new file in the same app and mode) is unknown until it is confirmed too, never the old rate;</li>
 *   <li>an answer to a question older than one already taken is dropped (a late old answer never overwrites a newer
 *       one, e.g. a film's 24000 arriving after Home's invalid read).</li>
 * </ul>
 * A failed, invalid or foreign read, a pause, the end of the evidence and a change of the source drop the rate at
 * once. Plain Java, no clock of its own (times are uptime ms the caller gives), host tested.
 */
public final class LocalVideo {
    /** The rates in mHz a real unit gave while a film of that rate played (see the class comment). */
    static final int[] VERIFIED = {23976, 24000};
    /** Playback evidence older than this counts for nothing (the panel asks every tick, 500 ms). */
    public static final long EVIDENCE_MS = 1_500L;
    /** A confirmed read lives this long (the card reads every 2 s). */
    public static final long READ_MS = 5_000L;
    /** Reads in a row that must name the same rate. */
    static final int AGREE = 2;

    private boolean playing;
    private String playback;
    private long evidenceAt, playingSince, lastAsked;
    private int candidate, agree, shown;
    private long shownAt;

    /** The evidence now, without telling which playback it is (one anonymous playback). */
    public void playback(boolean now, long at) { playback(now ? "" : null, at); }

    /**
     * The evidence now: {@code id} names the playback that plays (the app in front and its session), null = nothing
     * plays. Nothing playing, or another playback than the one a rate was read for (a pause and a resume, another
     * session, another app), starts over: no read of the old run counts for the new one.
     */
    public void playback(String id, long at) {
        if (id == null) {
            playing = false;
            playback = null;
            drop();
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
     * One read: {@code milli} in mHz (0 = the call failed or said not ok), asked at {@code askedAt}, answered at
     * {@code now}. Counts only under unbroken, fresh playback evidence that began before it was asked.
     */
    public void read(int milli, long askedAt, long now) {
        if (askedAt < lastAsked) return;                    // a late answer to an older question
        lastAsked = askedAt;
        if (!playing || now - evidenceAt > EVIDENCE_MS || askedAt < playingSince) return;
        if (!verified(milli)) {
            drop();
            return;
        }
        if (milli == candidate) agree++;
        else {
            candidate = milli;
            agree = 1;
            shown = 0;
        }
        if (agree >= AGREE) {
            shown = milli;
            shownAt = now;
        }
    }

    /** The read failed as a whole (no answer): nothing stays. */
    public void failed() { drop(); }

    /** The rate to show in mHz, 0 = unknown. */
    public int value(long now) {
        return playing && now - evidenceAt <= EVIDENCE_MS && shown > 0 && now - shownAt <= READ_MS ? shown : 0;
    }

    /** A rate waits for its confirming read: ask again soon. */
    public boolean pending() { return playing && candidate > 0 && agree < AGREE; }

    /** The source changed (another input, the panel opened again): start over. */
    public void reset() {
        playing = false;
        playback = null;
        lastAsked = 0;
        drop();
    }

    static boolean verified(int milli) {
        for (int r : VERIFIED) if (r == milli) return true;
        return false;
    }

    private void drop() { candidate = agree = shown = 0; }
}
