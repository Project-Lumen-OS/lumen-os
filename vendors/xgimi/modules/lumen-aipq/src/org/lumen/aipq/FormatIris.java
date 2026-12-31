// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The user's option "Separate iris for SDR and HDR". Off (the default) = stock: the vendor has one iris for everything, and nothing is read or
 * sent here.
 *
 * <p>On: one stop for SDR, to which the home screen and the menus belong, and one for HDR of every kind. What the user picks ({@link #pick}) or a
 * stored lens position brings ({@link #placed}) belongs to the picture on screen. When a picture of the other group comes, the iris is compared with
 * its stop, which goes out once and only if the iris stands elsewhere. The iris is a motor, so SDR has to stay for {@link #SDR_STAYS_MS} first: the
 * menu of an app between two films in HDR moves nothing. HDR moves it at once, but behind a picture in HDR that was shorter than
 * {@link #PREVIEW_MS} the next one has to stay for that long: an app that shows previews in HDR moves it there and back once and not with each of
 * them. A stop that the vendor does not take, or takes back, goes out once more, and after that the iris stays as it is until the next change.
 *
 * <p>Which of the two stands is not kept on the disk: after a start of the app the first look compares the iris with the stop of its group. Plain
 * Java. Every call that has an {@link Iris} is on a thread for the vendor; {@link #on} and {@link #stop} are for any thread.
 */
public final class FormatIris extends LentValue {
    /** What shares one stop of the iris. */
    public enum Group {
        SDR("iris_sdr"), HDR("iris_hdr");

        final String key;

        Group(String key) { this.key = key; }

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

        /** Something else has the picture, or the vendor does not take {@code stop} in it. The end of that has to bring another {@link #look}. */
        boolean held(int stop) throws Exception;

        /**
         * The stock closes the row of the iris in this picture mode. The stop of HDR does not come there, but it does not stay there either: the user
         * could not put it right.
         */
        boolean closed() throws Exception;
    }

    /** The option's key in the store: 1 on, anything else off. */
    public static final String OPTION = "iris_by_format";
    /** No further look is due. */
    public static final long NEVER = -1;
    static final long SDR_STAYS_MS = 15_000, PREVIEW_MS = 30_000, CHECK_MS = 2_000;
    private static final int TRIES = 2;

    /** The group on screen at the last look, null before the first one, and since when. */
    private Group here;
    private long since;
    /** The iris has not been compared with the stop of {@link #here} since that came. */
    private boolean due;
    /** The last picture in HDR was a short one. */
    private boolean previews;
    /** The group whose stop was sent last, and how often since the other one was there for longer than a pause. */
    private Group sentFor;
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

    /** The iris stands where the user has just put it. */
    private void stands() {
        due = false;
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
            stands();
        }
        return option(on);
    }

    /** The user's pick on the row of the iris: what is read back after it. With the option on it is the stop of the group on screen from now on. */
    public synchronized int pick(Iris iris, int stop) throws Exception {
        int back = iris.send(stop);
        if (back == stop && on()) keep(now(iris), stop);
        return back;
    }

    /**
     * The lens has come to a stored position. {@code brought}: the iris of that position, which counts if the vendor took it, null where nobody knows
     * it. Then the stop of now counts, unless it can be that of the picture mode or of the picture before.
     */
    public synchronized void placed(Iris iris, Integer brought) throws Exception {
        if (!on()) return;
        int stop = iris.stop();
        Group g = now(iris);
        if (g == null || !iris.known(stop)) return;
        boolean old = brought != null ? stop != brought : iris.closed() || (due || g != here) && stop == stop(g.other());
        if (!old) keep(g, stop);
    }

    /** A group that was not read has no stop: a likely one would move the iris in the wrong film. */
    private void keep(Group g, int stop) {
        if (g != null && put(g.key, stop)) stands();
    }

    /** Whether the iris still has to move, or to be looked at after a move. */
    public synchronized boolean waits() { return due; }

    /**
     * One look at the picture on screen at the time {@code now}. In how many ms the next one is due, {@link #NEVER} for none. It throws when the
     * projector does not answer: then nobody knows, and the same look is still due.
     */
    public synchronized long look(Iris iris, long now) throws Exception {
        if (!on()) return NEVER;
        Group g = Group.of(iris.hdrType());
        if (g == null) throw new IllegalStateException("no format");
        if (g != here) {
            long stayed = now - since;
            if (here == Group.HDR) previews = stayed < PREVIEW_MS;
            if (here != sentFor && stayed >= SDR_STAYS_MS) sent = 0;            // no pause any more: the vendor may take it now
            here = g;
            since = now;
            due = true;
        }
        if (!due) return NEVER;
        int want = stop(g), tries = g == sentFor ? sent : 0;
        if (iris.stop() == want || tries == TRIES) {
            due = false;
            return NEVER;
        }
        long left = since + (g == Group.SDR ? SDR_STAYS_MS : previews ? PREVIEW_MS : 0) - now;
        if (left > 0) return left;
        if (iris.held(want) || g == Group.HDR && iris.closed()) return NEVER;
        sentFor = g;
        sent = tries + 1;                                   // also when the call gets lost: the next look sends once more
        iris.send(want);
        return CHECK_MS;
    }
}
