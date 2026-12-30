// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * The size of the picture on one kind of projector and the place where it stands, for {@link ZoomSession} and {@link ZoomSteps}. On the
 * vendor's thread, between {@link #open} and {@link #close}. A projector whose screen only moves the picture leaves the size out.
 *
 * <p>{@link #close}: {@code moved} says that the lens stands elsewhere than at the opening, which is when the stock focuses.
 */
public interface ZoomIo extends CardIo {
    /** The dial as the vendor reported it at one moment. */
    final class Size {
        public final ZoomScale dial;
        /** The place on it, 0 = the biggest picture. */
        public final int at;
        /** The step of the lens, -1 on a projector that has none. */
        public final int lens;
        /** The ratios x 100 that the stock writes on its dial, at the first step of the lens and at the limit position; 0 = unknown. */
        public final int ratio, limitRatio;

        public Size(ZoomScale dial, int at, int lens, int ratio, int limitRatio) {
            this.dial = dial;
            this.at = at;
            this.lens = lens;
            this.ratio = ratio;
            this.limitRatio = limitRatio;
        }

        /** The same dial at another place. */
        public Size at(int place, int step) { return new Size(dial, place, step, ratio, limitRatio); }

        /** The picture uses a part of the panel. */
        public boolean digital() { return dial.isDigital(at); }

        @Override public String toString() { return "size " + dial.sizeNumber(at) + " of " + dial.positions() + (lens < 0 ? "" : ", lens " + lens); }
    }

    enum Answer {
        MOVED,
        /** There is no more that way. */
        END,
        REFUSED,
        /** The lens went elsewhere than one place on: its count is not ours, so nothing more may be sent. */
        LOST
    }

    /** What became of one press. */
    final class Press {
        public final Answer answer;
        public final Size size;

        public Press(Answer answer, Size size) {
            this.answer = answer;
            this.size = size;
        }
    }

    /**
     * Fresh reads. {@code last} is what the ones before said; null = the dial is asked from its beginning, at the opening and after a
     * reset, and then the answer null says that the size cannot be changed now.
     */
    default Size size(Size last) throws Exception { return null; }

    /** One press, {@code dir} +1 = a smaller picture and -1 = a bigger one: fresh reads, the one call of that place, the reads again. */
    default Press press(Size last, int dir) throws Exception { return new Press(Answer.END, last); }

    /** The step of the lens now, -1 = there is none or it was not read. */
    default int lens() { return -1; }

    /** The reset of the stock. After so many ms the dial is asked from its beginning; -1 = it goes on as it was. */
    default long reset() throws Exception { return -1; }

    /** The reset of a screen that only moves the picture: what the stock does on its page for that alone. As {@link #reset}. */
    default long home() throws Exception { return reset(); }

    /** The page that moves the picture, null = none. */
    default ShiftIo shift() { return null; }

    /** The other page came up, {@code position}: the one that moves the picture. The size now, {@code last} when nobody asked. */
    default Size page(boolean position, Size last) throws Exception { return last; }

    /** The first key of a page but OK and BACK. */
    default void key(boolean position) throws Exception { }

    /** The keys rest since a move ({@link ShiftIo.Place#rests}). The size now, {@code last} when it is as before. */
    default Size rested(Size last) throws Exception { return last; }
}
