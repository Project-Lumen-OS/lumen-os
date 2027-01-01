// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * One chip, two that give it commands: Android's Bluetooth and the glasses. The chip takes one command at a time and answers it by its
 * number, so both go through one queue. An answer to a command of the glasses never reaches Android, and Android's own commands and
 * answers pass untouched, but for the few that {@link Display} has to have a word in. Plain Java, any thread.
 */
final class Pipe {
    /** An answer: {@code sentNs} and {@code gotNs} of the command, and the event as the chip gave it. It is empty when the chip said nothing, or was not asked at all. */
    interface Answer { void got(long sentNs, long gotNs, byte[] event); }

    /** The one thread that the commands go out on. */
    interface Out {
        long now();

        void run(Runnable job);

        void later(long ms, Runnable job);
    }

    static final int RESET = 0x0c03;
    private static final int COMPLETE = 0x0e, STATUS = 0x0f, PACKETS_DONE = 0x0c35;
    private static final byte[] NOTHING = {};
    /** A command that nobody answers does not stop the others for ever. One of the glasses gives way long before Android's Bluetooth, which waits for 2 s, gives up. */
    private static final long LOST_MS = 2_000, OWN_LOST_MS = 500;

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

    private final Out line;
    private final Consumer<byte[]> chip;
    private final Consumer<byte[]> android;
    private final Deque<Item> waiting = new ArrayDeque<>();
    /** Commands of the glasses that were given up. If the chip answers one after all, Android must not hear it: it ends itself over an answer that it did not ask for. */
    private final Set<Integer> lost = new HashSet<>();
    private Item out;
    /** Android's Bluetooth has reset the chip and is there. Before that and after it the glasses have nothing to say. */
    private boolean up;
    private UnaryOperator<byte[]> edit = c -> c;
    private IntConsumer afterAndroid = c -> {};
    private Predicate<byte[]> ownEvent = e -> false;

    Pipe(Out line, Consumer<byte[]> chip, Consumer<byte[]> android) {
        this.line = line;
        this.chip = chip;
        this.android = android;
    }

    /**
     * @param edit     what goes to the chip in place of a command of Android
     * @param after    hears the number of each command of Android that was answered, before Android does
     * @param ownEvent true: this event is about the glasses, and Android does not get it
     */
    void role(UnaryOperator<byte[]> edit, IntConsumer after, Predicate<byte[]> ownEvent) {
        this.edit = edit;
        this.afterAndroid = after;
        this.ownEvent = ownEvent;
    }

    static int code16(byte[] b, int at) { return (b[at] & 0xff) | (b[at + 1] & 0xff) << 8; }

    /** A command of Android. */
    void fromAndroid(byte[] command) {
        if (command.length >= 2 && code16(command, 0) == PACKETS_DONE) line.run(() -> chip.accept(command));     // the one that the chip never answers
        else {
            add(new Item(edit.apply(command), null), false);
            pump();
        }
    }

    /** A command of the glasses. {@code first}: before all that wait. */
    void own(byte[] command, boolean first, Answer answer) {
        boolean goes;
        synchronized (this) {
            goes = up;
            if (goes) add(new Item(command, answer), first);
        }
        if (goes) pump();
        else answer.got(0, 0, NOTHING);
    }

    private synchronized void add(Item i, boolean first) {
        if (first) waiting.addFirst(i);
        else waiting.addLast(i);
    }

    private void pump() {
        Item next;
        synchronized (this) {
            if (out != null) return;
            next = out = waiting.pollFirst();
            if (next == null) return;
            next.sentNs = line.now();
        }
        line.run(() -> chip.accept(next.command));
        line.later(next.own == null ? LOST_MS : OWN_LOST_MS, () -> late(next));
    }

    /** The chip has had its time for this one. */
    private void late(Item i) {
        synchronized (this) {
            if (out != i) return;
            out = null;
            if (i.own != null) lost.add(i.code());
        }
        if (i.own != null) i.own.got(i.sentNs, line.now(), NOTHING);
        pump();
    }

    /** Everything that the chip says. */
    void fromChip(byte[] event) {
        long now = line.now();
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
            } else if (lost.remove(code)) return;
            if (code == RESET) up = true;
        }
        if (done != null && done.own != null) done.own.got(done.sentNs, now, event);
        else {
            afterAndroid.accept(code);
            android.accept(event);
        }
        pump();
    }

    /** All that the glasses have asked is answered. */
    synchronized boolean idle() { return (out == null || out.own == null) && waiting.stream().allMatch(i -> i.own == null); }

    /** Android's Bluetooth has gone. */
    void clear() {
        List<Item> gone = new ArrayList<>();
        synchronized (this) {
            up = false;
            if (out != null) gone.add(out);
            gone.addAll(waiting);
            waiting.clear();
            lost.clear();
            out = null;
        }
        for (Item i : gone) if (i.own != null) i.own.got(0, 0, NOTHING);
    }
}
