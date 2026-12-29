// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.menu.PictureSpot;

/** Where the picture stands on one kind of projector, and the arrows that move it. On the vendor's thread, a page of {@link ZoomIo}. */
public interface ShiftIo {
    /** What moves the picture. */
    enum Kind {
        NONE,
        /** The keystone engine, step by step inside the panel. */
        DIGITAL,
        /** The lens, while an arrow is held. */
        LENS,
        /** As DIGITAL, and past the edge the head turns the projector while the arrow is held. */
        HEAD;

        /** A motor runs from the key down to the key up. */
        public boolean held() { return this == LENS || this == HEAD; }
    }

    /** What the screen says of the picture. */
    enum Says {
        NOTHING, WAIT, BIGGEST, SMALLEST, EDGE, REFUSED,
        /** The lens moves. */
        MOVES,
        /** The vendor does not say where the lens stands. */
        UNKNOWN,
        /** The head turns the projector: it has no position to show. */
        TURNS,
        RESET,
        /** The size cannot be changed now. */
        NO_SIZES
    }

    /** What is known after a key or a read: only the vendor's answers, never what was asked of it. */
    final class Place {
        public static final long NEVER = -1;
        /** Nothing new. */
        public static final Place SAME = new Place(null, null, null, NEVER, NEVER);

        /** In the panel, and the lens in its travel; null = as before. */
        public final PictureSpot picture;
        public final LensSpot lens;
        /** Null = as before. */
        public final Says says;
        /** In so many ms the vendor is asked where the picture stands, 0 = now (after a key, never after a {@link #look}). */
        public final long again;
        /** So long after the last key {@link ZoomIo#rested} is due. */
        public final long rests;

        private Place(PictureSpot picture, LensSpot lens, Says says, long again, long rests) {
            this.picture = picture;
            this.lens = lens;
            this.says = says;
            this.again = again;
            this.rests = rests;
        }

        public static Place of(PictureSpot picture) { return new Place(picture, null, Says.NOTHING, NEVER, NEVER); }

        public static Place of(LensSpot lens) { return new Place(null, lens, Says.NOTHING, NEVER, NEVER); }

        public Place says(Says s) { return new Place(picture, lens, s, again, rests); }

        public Place again(long ms) { return new Place(picture, lens, says, ms, rests); }

        public Place rests(long ms) { return new Place(picture, lens, says, again, ms); }
    }

    /** An arrow went down, or is still held. */
    Place press(Way way, boolean repeat) throws Exception;

    /** One small step of a lens ({@link Kind#LENS}) that counts them: {@link Place#rests} is there when it went out, {@link Place#NEVER} says that nothing was sent. */
    default Place fine(Way way) throws Exception { return press(way, false); }

    /** The arrow is up; null = whatever a key holds has to stop, as no key up comes any more. */
    default Place release(Way way) throws Exception { return Place.SAME; }

    Place look() throws Exception;

    /** The lens cannot go further that way. */
    static boolean atEnd(LensSpot at, Way way) {
        switch (way) {
            case UP: return at.atTop();
            case DOWN: return at.atBottom();
            case LEFT: return at.atLeft();
            default: return at.atRight();
        }
    }
}
