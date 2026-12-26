// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * The one dial of the zoom screens: positions 0 (the biggest picture) to {@link #last} (the smallest) over three parts,
 * as the stock dial (newsettings ZoomStateView initZoom, setZoom):
 * <ul>
 * <li>the limit positions beyond the biggest optical picture, read as -1..-limit beside the optical step 0;</li>
 * <li>the optical steps 0..max of the lens;</li>
 * <li>the digital steps after the smallest optical picture: they use only a part of the panel.</li>
 * </ul>
 * It only maps: {@link #progress} from fresh reads to a position, {@link #move} from a press to the one call and its
 * argument. The projector app counts sizes from the small end: 1 is the smallest picture, {@link #positions} the biggest.
 *
 * An end that the lens refuses (the move answered no and the fresh read did not change) is no position:
 * {@link #refusedAtEnd} drops it for the session. Some units report one position more than they let the lens reach, and
 * the stock dial, which moves before the answer, shows that position all the same.
 */
public final class ZoomScale {
    /** What the reads of a family may say at most; anything beyond is no dial. */
    public static final class Bounds {
        public final int optical, limit, digital;

        public Bounds(int optical, int limit, int digital) {
            this.optical = optical;
            this.limit = limit;
            this.digital = digital;
        }
    }

    /** The part of the dial that a press moves: each has its own vendor call. */
    public enum Part { LIMIT, OPTICAL, DIGITAL }

    /** One press: the part and the value its call takes. */
    public static final class Step {
        public final Part part;
        public final int value;

        Step(Part part, int value) {
            this.part = part;
            this.value = value;
        }

        @Override public String toString() { return part + "(" + value + ")"; }
    }

    private final int digitalMin;
    private int limit;
    private int max;
    private int digital;

    /**
     * @param opticalMax the last optical step (the first is 0)
     * @param limit      the count of limit positions; outside the bounds = none, as stock
     * @param digitalMin the digital value of the full picture
     * @param digitalMax the digital value of the smallest one; before {@code digitalMin} or outside the bounds = no digital steps
     */
    public ZoomScale(Bounds bounds, int opticalMax, int limit, int digitalMin, int digitalMax) {
        if (opticalMax < 0 || opticalMax > bounds.optical) throw new IllegalArgumentException("optical max " + opticalMax);
        int count = digitalMax - digitalMin;
        this.max = opticalMax;
        this.limit = limit >= 0 && limit <= bounds.limit ? limit : 0;
        this.digitalMin = digitalMin;
        this.digital = count >= 0 && count <= bounds.digital ? count : 0;
    }

    public int limit() { return limit; }

    public int max() { return max; }

    /** Digital steps after the last optical one (0 = none). */
    public int digital() { return digital; }

    /** The last lossless position (the smallest optical picture). */
    public int opticalLast() { return limit + max; }

    /** The last position (the smallest picture). */
    public int last() { return limit + max + digital; }

    public int positions() { return last() + 1; }

    /** The picture uses a part of the panel at this position. */
    public boolean isDigital(int progress) { return progress > opticalLast() && progress <= last(); }

    /** The size of a position: 1 = the smallest picture, {@link #positions} = the biggest. */
    public int sizeNumber(int progress) { return last() - progress + 1; }

    /** The position of three fresh reads that agree with each other and with this dial, else -1. */
    public int progress(int opticalRead, int limitRead, int digitalRead) {
        int d = digital == 0 ? 0 : digitalRead - digitalMin;
        if (opticalRead < 0 || opticalRead > max || limitRead > 0 || limitRead < -limit || d < 0 || d > digital) return -1;
        if (d != 0) return opticalRead == max && limitRead == 0 ? opticalLast() + d : -1;
        if (opticalRead != 0 && limitRead != 0) return -1;
        return limit + opticalRead + limitRead;
    }

    /**
     * The position that the stock dial gives reads which do not agree: a digital step away from the optical end counts
     * from that end, or not at all while the two together stay on the lens; a limit read beside an optical step does
     * not count. For a family whose vendor makes such steps itself.
     */
    public int stockProgress(int opticalRead, int limitRead, int digitalRead) {
        int d = digital == 0 ? 0 : digitalRead - digitalMin;
        if (d + opticalRead > max) return opticalLast() + d;
        return limit + (opticalRead == 0 && -limitRead <= limit ? limitRead : opticalRead);
    }

    /** One press from a position, or null at the end (dir +1 = smaller, -1 = bigger). */
    public Step move(int progress, int dir) {
        if (dir != 1 && dir != -1) throw new IllegalArgumentException("dir " + dir);
        int to = progress + dir;
        if (progress < 0 || progress > last() || to < 0 || to > last()) return null;
        if (Math.min(progress, to) < limit) return new Step(Part.LIMIT, to - limit);
        if (Math.max(progress, to) > opticalLast()) return new Step(Part.DIGITAL, digitalMin + to - opticalLast());
        return new Step(Part.OPTICAL, to - limit);
    }

    /**
     * A move that the vendor refused and that changed nothing. Onto an end position, of the digital steps or of the lens: this unit has no
     * such position, the dial drops it, and the digital steps begin behind the place that the lens has reached. True when the dial changed.
     */
    public boolean refusedAtEnd(int progress, int dir) {
        if (dir > 0 && progress == last() - 1 && digital > 0) { digital--; return true; }
        if (dir > 0 && progress == opticalLast() - 1 && max > 1) { max--; return true; }
        if (dir < 0 && progress == 1 && limit > 0) { limit--; return true; }
        return false;
    }
}
