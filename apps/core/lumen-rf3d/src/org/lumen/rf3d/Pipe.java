// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * One chip, two that give it commands: Android's Bluetooth and the glasses. The chip takes one command at a time and answers it by its
 * number, so both go through one queue. An answer to a command of the glasses never reaches Android, and Android's own commands and
 * answers pass untouched, but for the few that {@link Display} has to have a word in. Plain Java, any thread.
 */
final class Pipe {
    /** An answer: {@code sentNs} and {@code gotNs} of the command, and the event as the chip gave it. */
    interface Answer { void got(long sentNs, long gotNs, byte[] event); }

    private static final int COMPLETE = 0x0e, STATUS = 0x0f, PACKETS_DONE = 0x0c35;
    /** A command that nobody answers does not stop the others for ever. */
    private static final long LOST_NS = 2_000_000_000L;

    private static final class Item {
        final byte[] command;
        final Answer own;
        long sentNs;

        Item(byte[] command, Answer own) {
            this.command = command;
            this.own = own;
        }

        int code() { return code16(command, 0); }
    }

    private final Consumer<byte[]> chip;
    private final Consumer<byte[]> android;
    private final Deque<Item> waiting = new ArrayDeque<>();
    private Item out;
    private UnaryOperator<byte[]> edit = c -> c;
    private Consumer<Integer> afterAndroid = c -> {};
    private java.util.function.Predicate<byte[]> ownEvent = e -> false;

    Pipe(Consumer<byte[]> chip, Consumer<byte[]> android) {
        this.chip = chip;
        this.android = android;
    }

    /**
     * @param edit     what goes to the chip in place of a command of Android
     * @param after    hears the number of each command of Android that was answered, before Android does
     * @param ownEvent true: this event is about the glasses, and Android does not get it
     */
    void role(UnaryOperator<byte[]> edit, Consumer<Integer> after, java.util.function.Predicate<byte[]> ownEvent) {
        this.edit = edit;
        this.afterAndroid = after;
        this.ownEvent = ownEvent;
    }

    static int code16(byte[] b, int at) { return (b[at] & 0xff) | (b[at + 1] & 0xff) << 8; }

    /** A command of Android. */
    void fromAndroid(byte[] command) {
        if (command.length >= 2 && code16(command, 0) == PACKETS_DONE) chip.accept(command);    // the one that the chip never answers
        else put(new Item(edit.apply(command), null), false);
    }

    /** A command of the glasses. {@code first}: before all that wait. */
    void own(byte[] command, boolean first, Answer answer) { put(new Item(command, answer == null ? (s, g, e) -> {} : answer), first); }

    private void put(Item i, boolean first) {
        synchronized (this) {
            if (first) waiting.addFirst(i);
            else waiting.addLast(i);
        }
        pump();
    }

    private void pump() {
        while (true) {
            Item next;
            synchronized (this) {
                if (out != null && System.nanoTime() - out.sentNs < LOST_NS) return;
                next = waiting.pollFirst();
                out = next;
                if (next == null) return;
                next.sentNs = System.nanoTime();
            }
            chip.accept(next.command);
            return;
        }
    }

    /** Everything that the chip says. */
    void fromChip(byte[] event) {
        long now = System.nanoTime();
        int kind = event.length == 0 ? -1 : event[0] & 0xff;
        int code = kind == COMPLETE && event.length >= 5 ? code16(event, 3) : kind == STATUS && event.length >= 6 ? code16(event, 4) : 0;
        if (code == 0) {
            if (!ownEvent.test(event)) android.accept(event);
            return;
        }
        Item done = null;
        synchronized (this) {
            if (out != null && out.code() == code) {
                done = out;
                out = null;
            }
        }
        if (done != null && done.own != null) done.own.got(done.sentNs, now, event);
        else {
            afterAndroid.accept(code);
            android.accept(event);
        }
        pump();
    }

    synchronized void clear() {
        waiting.clear();
        out = null;
    }
}
