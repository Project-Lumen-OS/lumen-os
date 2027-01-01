// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.Objects;

/**
 * The Bluetooth 3D glasses of this projector, as an app drives them. Who has them says what he wants ({@link #want}), as often as he likes, and the engine goes there by itself, on
 * threads of its own. Its listener hears each {@link Look} that is another one, on a thread of the engine. Nothing here waits for the chip, the vendor or Android's Bluetooth, but for
 * {@link #quiet}.
 */
public interface Glasses {
    enum State {
        /** Nothing is taken: the vendor's service has its place, and the chip sends nothing of ours. */
        OFF,
        /** On the way to {@link #READY} or {@link #ON}, or back there after the chip, the vendor or Android's Bluetooth has started anew. */
        STARTING,
        /** All is taken, and nothing is sent. */
        READY,
        /** The chip tells the glasses. Whether any pair listens nobody knows: it says nothing about it. */
        ON,
        /** The chip has a firmware that our program was not made for. Nothing was written and nothing taken. */
        OTHER_FIRMWARE,
        /** It did not work, {@link Look#fault} says why. */
        FAILED
    }

    /** Why it did not work. */
    enum Fault {
        /** The chip is not on the USB bus, or does not answer. The engine looks again by itself. */
        NO_CHIP,
        /** The chip still has a program of an earlier Lumen, which nobody replaces while it runs. A restart of the projector takes it out. */
        RESTART,
        /** The chip did not keep the program, or refused a command of the glasses. */
        CHIP,
        /** No Bluetooth service of the vendor that we know, or no certain way back to it. */
        SERVICE,
        /** Android's Bluetooth is off, or did not come back. The engine goes on by itself when it is on. */
        BLUETOOTH
    }

    /** @param fault only with {@link State#FAILED}, else null */
    record Look(State state, Fault fault) {
        public static final Look OFF = new Look(State.OFF, null);

        public Look {
            Objects.requireNonNull(state);
            if ((fault != null) != (state == State.FAILED)) throw new IllegalArgumentException(state + " with " + fault);
        }
    }

    /**
     * What is wanted.
     *
     * @param place     the place between Android's Bluetooth and the vendor's service, and the program in the chip. To take it and to give it back starts Android's Bluetooth anew
     * @param broadcast the glasses hear the beat of the screen. It needs the place, and starts and stops without a restart of Bluetooth
     * @param shiftUs   microseconds from a vsync to the first picture of a pair
     * @param swap      the other eye comes first
     * @param guardUs   so long both eyes stay shut at each edge of a picture
     */
    record Wish(boolean place, boolean broadcast, int shiftUs, boolean swap, int guardUs) {
        public static final Wish NOTHING = new Wish(false, false, 0, false, 0);

        public Wish {
            if (broadcast && !place) throw new IllegalArgumentException("a broadcast without the place");
        }
    }

    /**
     * From now on this is wanted, and the one before is not. Returns at once. The same wish once more changes nothing, so a failure stays one. {@link Wish#NOTHING} forgets it, also when another
     * wish follows at once: then the engine tries anew, and what it has stays taken meanwhile.
     */
    void want(Wish wish);

    /** What the glasses have now. Returns at once. */
    Look look();

    /**
     * Once, when the app starts: if an earlier process of it ended while it had the place, the vendor's service gets it back, and Android's Bluetooth with it the remote. Without such a mark
     * nothing is asked and nothing is touched. Returns at once.
     */
    void repair();

    /** Android goes down. The broadcast ends, and nothing starts any more; the place stays, for the restart gives it back. Waits until the chip has confirmed it, {@code ms} at the most. */
    void quiet(long ms);
}
