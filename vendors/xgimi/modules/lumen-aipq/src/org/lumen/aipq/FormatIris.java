// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The user's option "Separate iris for SDR and HDR". Off (the default) = stock: the vendor has one iris for everything, and nothing is read or
 * sent here.
 *
 * <p>On: one stop for SDR, to which the home screen and the menus belong, and one for HDR of every kind. What the user picks ({@link #pick}) or a
 * stored lens position brings ({@link #placed}) belongs to the picture on screen. When a picture of the other group is there, its stop goes out,
 * once and only if the iris stands elsewhere. The iris is a motor, so SDR has to stay for {@link #SDR_STAYS_MS} first: the menu of an app between
 * two films in HDR moves nothing. A stop that the vendor does not take, or takes back, goes out once more, and after that the iris stays as it is
 * until the next change.
 *
 * <p>Which of the two stands is not kept on the disk: after a start of the app the first look compares the iris with the stop of its group. Plain
 * Java. Every call that has an {@link Iris} is on a thread for the vendor, one at a time; {@link #on} and {@link #stop} are for any thread.
 */
public final class FormatIris extends LentValue {
    /** What shares one stop of the iris. */
    public enum Group {
        SDR("iris_sdr", SDR_STAYS_MS), HDR("iris_hdr", 0);

        final String key;
        /** So long a picture of this group has to be there before the iris moves for it. */
        final long staysMs;

        Group(String key, long staysMs) {
            this.key = key;
            this.staysMs = staysMs;
        }

        /** The group of an answer of getHdrType: 0 is SDR, every number above it a kind of HDR. Null for no answer. */
        public static Group of(int hdrType) { return hdrType < 0 ? null : hdrType == 0 ? SDR : HDR; }

        public Group other() { return this == SDR ? HDR : SDR; }
    }

    /** The projector, as far as the option needs it. */
    public interface Iris {
        int hdrType() throws Exception;

        /** The stop of now, in the number of the vendor. */
        int stop() throws Exception;

        /** Sends a stop as its row does, with the light that belongs to it. What is read back. */
        int send(int stop) throws Exception;

        /** The row of this model has the stop. */
        boolean known(int stop);

        /** Something else has the picture, and the iris may not move to {@code stop}. Its end has to bring another {@link #look}. */
        boolean held(int stop) throws Exception;
    }

    /** The option's key in the store: 1 on, anything else off. */
    public static final String OPTION = "iris_by_format";
    /** No further look is due. */
    public static final long NEVER = -1;
    static final long SDR_STAYS_MS = 15_000, CHECK_MS = 2_000;
    private static final int TRIES = 2;

    /** The group whose stop was put on last, null before the first look. */
    private Group shown;
    /** The other one, on screen since {@link #since}, null while there is none. */
    private Group coming;
    private long since;
    /** How often the stop of {@link #shown} went out without having been seen since. */
    private int sent;

    /** The option over the family's store (null: it reads off and takes nothing). */
    public FormatIris(PictureHold.Store store) { super(store, OPTION); }

    /** The stop of a group, {@link PictureHold#NONE} without one. No vendor call. */
    public int stop(Group g) { return get(g.key); }

    private static Group now(Iris iris) {
        try {
            return Group.of(iris.hdrType());
        } catch (Exception e) {
            return null;
        }
    }

    private void stands(Group g) {
        shown = g;
        coming = null;
        sent = 0;
    }

    /**
     * The option's row. On takes the stop of now for both groups, so nothing moves. Off leaves the iris where it is. False when the projector did not
     * say what is on screen, or the store did not take it.
     */
    public synchronized boolean option(Iris iris, boolean on) throws Exception {
        if (on && !on()) {
            Group g = now(iris);
            int stop = iris.stop();
            if (g == null || !iris.known(stop) || !put(g.key, stop) || !put(g.other().key, stop)) return false;
            stands(g);
        }
        return option(on);
    }

    /** The user's pick on the row of the iris: what is read back after it. With the option on it is the stop of the group on screen from now on. */
    public synchronized int pick(Iris iris, int stop) throws Exception {
        int back = iris.send(stop);
        if (back == stop && on()) keep(now(iris), stop);
        return back;
    }

    /** A stored lens position has brought its own iris. */
    public synchronized void placed(Iris iris) throws Exception {
        if (!on()) return;
        int stop = iris.stop();
        if (iris.known(stop)) keep(now(iris), stop);
    }

    /** A group that was not read has no stop: a likely one would move the iris in the wrong film. */
    private void keep(Group g, int stop) {
        if (g != null && put(g.key, stop)) stands(g);
    }

    /** Whether the iris still has to move, or to be looked at after a move. */
    public synchronized boolean waits() { return coming != null || sent > 0; }

    /** One look at the picture on screen at the time {@code now}. In how many ms the next one is due, {@link #NEVER} for none. */
    public synchronized long look(Iris iris, long now) throws Exception {
        Group g = on() ? now(iris) : null;
        if (g == null) return NEVER;
        if (g == shown) {
            coming = null;
            if (sent == 0) return NEVER;
        } else {
            if (g != coming) {
                coming = g;
                since = now;
            }
            long left = since + g.staysMs - now;
            if (left > 0) return left;
        }
        int tries = g == shown ? sent : 0, want = stop(g);
        if (tries == TRIES || iris.stop() == want) {
            stands(g);
            return NEVER;
        }
        if (iris.held(want)) return NEVER;
        stands(g);
        sent = tries + 1;                                   // also when the call gets lost: the next look sends once more
        iris.send(want);
        return CHECK_MS;
    }
}
