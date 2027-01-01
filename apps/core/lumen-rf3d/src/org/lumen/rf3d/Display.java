// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * This projector as the 3D display of the Bluetooth 3D Synchronization Profile. It says who it is to glasses that look for a display, keeps
 * the address 1 for the broadcast, sends the synchronization train by which glasses find the broadcast, and puts a new {@link Beacon} into it.
 * Any number of glasses listen, and none of them is connected. Plain Java.
 */
final class Display {
    /** What the chip says about it, on a thread of the vendor's service: nobody may wait there. A status is 0 when the chip has done it, and {@link #SILENT} when it did not say. */
    interface Ear {
        /** Android has reset the chip. The broadcast is down, its clock counts anew, and the address is asked for once more. */
        void reset();

        void address(int status);

        void broadcast(int status);
    }

    // the commands, group and number as the core specification has them
    static final int SCAN_ENABLE = 0x0c1a, SCAN_ACTIVITY = 0x0c1e, DEVICE_CLASS = 0x0c24, SCAN_TYPE = 0x0c43, INQUIRY_ANSWER = 0x0c52, ANSWER_POWER = 0x0c58, EVENT_MASK_2 = 0x0c63,
            KEEP_ADDRESS = 0x0c74, BROADCAST_DATA = 0x0c76, TRAIN_SETTINGS = 0x0c78, BROADCAST = 0x0441, TRAIN_START = 0x0443, READ_CLOCK = 0x1407;
    // the events
    static final int TRAIN_DONE = 0x4f, PAGE_TIMEOUT = 0x54, MAP_CHANGED = 0x55, ANSWERED = 0x56;
    static final int SILENT = -1;
    /** The address that the profile has for the broadcast. */
    private static final int ADDRESS = 1;
    /** 80 ms, the beat that older glasses expect, in slots of 625 us. */
    private static final int BEAT = 128;
    /** DM1 alone: older glasses drop every other packet. The bits of EDR say what may NOT be used. */
    private static final int DM1 = 0x330e;
    /** Two minutes and more, as the profile asks. It starts again by itself ({@link #TRAIN_DONE}). */
    private static final int TRAIN_SLOTS = 0x0002_ee00;
    /** How far away glasses may be when they are introduced, in dB of path loss. */
    private static final int REACH_DB = 100;
    /** Events 14 to 22 of the second mask: the train, the broadcast, a page that was broken off, an answered inquiry. */
    private static final byte[] MASK = {0, (byte) 0xc0, 0x74, 0, 0, 0, 0, 0};
    private static final long ASKED_NS = 60_000_000_000L;

    /** What we set while the glasses are told: always found, every 320 ms, and a screen with loudspeakers, for older glasses look at the class. */
    private static final Map<Integer, byte[]> OURS = Map.of(SCAN_ENABLE, new byte[] {3}, SCAN_ACTIVITY, new byte[] {0x00, 0x02, 0x24, 0x00}, SCAN_TYPE, new byte[] {1}, DEVICE_CLASS, new byte[] {0x3c, 0x04, 0x08});
    /** What a chip has after a reset, if Android never said anything else. */
    private static final Map<Integer, byte[]> USUAL = Map.of(SCAN_ENABLE, new byte[] {0}, SCAN_ACTIVITY, new byte[] {0x00, 0x10, 0x12, 0x00}, SCAN_TYPE, new byte[] {0}, DEVICE_CLASS, new byte[3], EVENT_MASK_2, new byte[8]);

    private final Pipe pipe;
    private final Ear ear;
    private final Consumer<String> say;
    /** What Android itself wants of the settings that we change. */
    private final Map<Integer, byte[]> androids = new HashMap<>();
    /** One at a time, or a chip that says nothing would have a queue before Android's commands. */
    private final AtomicBoolean asking = new AtomicBoolean(), telling = new AtomicBoolean();
    /** The last refusal of each command: one line tells it, not one for each time. */
    private final Map<Integer, Integer> said = new ConcurrentHashMap<>();
    private boolean on, sending, kept;
    private int power = 4;
    private long asked;

    Display(Pipe pipe, Ear ear, Consumer<String> say) {
        this.pipe = pipe;
        this.ear = ear;
        this.say = say;
        pipe.role(this::edit, this::after, this::event);
    }

    // ------------------------------------------------------------------ between Android and the chip

    /** Android's own command, with what the glasses need in it. */
    private synchronized byte[] edit(byte[] c) {
        if (c.length < 3) return c;
        int code = Pipe.code16(c, 0);
        if (!USUAL.containsKey(code) && code != INQUIRY_ANSWER) return c;
        androids.put(code, Arrays.copyOfRange(c, 3, c.length));
        if (code == EVENT_MASK_2) return command(code, mask());
        if (!on) return c;
        return code == INQUIRY_ANSWER ? inquiryAnswer() : command(code, OURS.get(code));
    }

    private byte[] wanted(int code) { return androids.getOrDefault(code, USUAL.get(code)); }

    private synchronized byte[] mask() {
        byte[] m = wanted(EVENT_MASK_2).clone();
        for (int i = 0; i < Math.min(8, m.length); i++) m[i] |= MASK[i];
        return m;
    }

    /** The address has to be taken after a reset and before anybody connects, so it is taken always, also without 3D. */
    private void after(int code) {
        if (code != Pipe.RESET) return;
        synchronized (this) {
            on = sending = false;
            androids.clear();
        }
        ear.reset();
        keep();
    }

    private boolean event(byte[] e) {
        switch (e.length == 0 ? 0 : e[0] & 0xff) {
            // the train is over, glasses that found none have paged us for one, or it names channels that are not used any more
            case TRAIN_DONE, PAGE_TIMEOUT, MAP_CHANGED -> { if (on()) train(); }
            case ANSWERED -> asked();
            default -> { return false; }
        }
        return true;
    }

    private void asked() {
        long now = System.nanoTime();
        synchronized (this) {
            if (asked != 0 && now - asked < ASKED_NS) return;
            asked = now;
        }
        say.accept("somebody looks for a display");
    }

    // ------------------------------------------------------------------ the display

    /** The chip has been told to broadcast. */
    synchronized boolean on() { return on; }

    /** The chip has said that it does. */
    synchronized boolean sending() { return sending; }

    /** The chip broadcasts, as its memory shows: its answer came too late to be heard. */
    synchronized void sends() { sending = on; }

    /** The chip has the address for the broadcast. */
    synchronized boolean kept() { return kept; }

    /** Asks the chip to keep the address, before all that waits. Its program wakes with it, and may be asked again at any time. */
    void keep() {
        synchronized (this) { kept = false; }
        pipe.own(command(KEEP_ADDRESS, new byte[] {ADDRESS}), true, (s, g, e) -> {
            int status = status(e);
            synchronized (this) { kept = status == 0; }
            ear.address(status);
        });
    }

    /** The projector becomes a 3D display, or the chip hears all of it once more. {@code beacon} is the first message. */
    void start(byte[] beacon) {
        synchronized (this) {
            on = true;
            sending = false;
        }
        send(KEEP_ADDRESS, new byte[] {ADDRESS});
        send(EVENT_MASK_2, mask());
        pipe.own(command(ANSWER_POWER, new byte[0]), false, (s, g, e) -> {
            byte[] mine;
            synchronized (this) {
                if (e.length >= 7 && e[5] == 0) power = Math.max(0, e[6]);      // older glasses read it without its sign
                if (!on) return;
                mine = inquiryAnswer();
            }
            pipe.own(mine, false, (s2, g2, e2) -> refused(INQUIRY_ANSWER, e2));
        });
        for (int code : new int[] {DEVICE_CLASS, SCAN_ACTIVITY, SCAN_TYPE, SCAN_ENABLE}) send(code, OURS.get(code));
        send(BROADCAST_DATA, data(beacon));
        pipe.own(broadcast(1), false, (s, g, e) -> {
            int status = refused(BROADCAST, e);
            synchronized (this) {
                if (!on) return;
                sending = status == 0;
            }
            ear.broadcast(status);
        });
        send(TRAIN_SETTINGS, new byte[] {(byte) BEAT, 0, (byte) BEAT, 0, (byte) TRAIN_SLOTS, (byte) (TRAIN_SLOTS >> 8), (byte) (TRAIN_SLOTS >> 16), 0, 0});
        train();
    }

    /** Android's own settings are back, and the glasses open both eyes when they hear no more. */
    void stop() {
        Map<Integer, byte[]> back = new HashMap<>();
        synchronized (this) {
            if (!on) return;
            on = sending = false;
            for (int code : OURS.keySet()) back.put(code, wanted(code));
            if (androids.containsKey(INQUIRY_ANSWER)) back.put(INQUIRY_ANSWER, androids.get(INQUIRY_ANSWER));
        }
        pipe.own(broadcast(0), false, (s, g, e) -> refused(BROADCAST, e));
        back.forEach(this::send);
    }

    private static byte[] broadcast(int on) {
        return command(BROADCAST, new byte[] {(byte) on, ADDRESS, 0, (byte) DM1, (byte) (DM1 >> 8), (byte) BEAT, 0, (byte) BEAT, 0, (byte) 0xfe, (byte) 0xff});
    }

    private void train() { send(TRAIN_START, new byte[0]); }

    private static byte[] data(byte[] message) {
        byte[] p = new byte[3 + message.length];
        p[0] = ADDRESS;
        p[1] = 3;                                                // whole, no fragment
        p[2] = (byte) message.length;
        System.arraycopy(message, 0, p, 3, message.length);
        return p;
    }

    /** The next message. One that the chip has not taken yet is not overtaken. */
    void beacon(byte[] message) {
        if (telling.getAndSet(true)) return;
        pipe.own(command(BROADCAST_DATA, data(message)), false, (s, g, e) -> {
            telling.set(false);
            refused(BROADCAST_DATA, e);
        });
    }

    /** Asks the chip for its clock. */
    void clock(ChipClock clock) {
        if (asking.getAndSet(true)) return;
        pipe.own(command(READ_CLOCK, new byte[] {0, 0, 0}), false, (sent, got, e) -> {
            asking.set(false);
            if (e.length >= 12 && e[5] == 0) clock.heard(sent, got, (e[8] & 0xffL) | (e[9] & 0xffL) << 8 | (e[10] & 0xffL) << 16 | (e[11] & 0x0fL) << 24);
            else refused(READ_CLOCK, e);
        });
    }

    // ------------------------------------------------------------------ words

    /**
     * The three parts that glasses look for, and nothing else, not even our name. Glasses of 2012 want a DM packet and answer at a moment that hangs on its length: 10 to 17 bytes are a DM1, and
     * 28 of all lengths are bad (3DSP 12.1.4.3.1). With the name of a projector it had just those.
     */
    private byte[] inquiryAnswer() {
        byte[] p = new byte[241];
        byte[] parts = {6, (byte) 0xff, 0x0f, 0x00, 0x00, 0x01, REACH_DB, 2, 0x0a, (byte) power, 3, 0x3d, 0x00, REACH_DB};
        p[0] = 1;                                                // with error correction: DM
        System.arraycopy(parts, 0, p, 1, parts.length);
        return command(INQUIRY_ANSWER, p);
    }

    static byte[] command(int code, byte[] p) {
        byte[] c = new byte[3 + p.length];
        c[0] = (byte) code;
        c[1] = (byte) (code >> 8);
        c[2] = (byte) p.length;
        System.arraycopy(p, 0, c, 3, p.length);
        return c;
    }

    private void send(int code, byte[] p) { pipe.own(command(code, p), false, (s, g, e) -> refused(code, e)); }

    private static int status(byte[] e) { return e.length < 6 ? SILENT : (e[0] & 0xff) == 0x0f ? e[2] & 0xff : e[5] & 0xff; }

    /** The status of the answer. A refusal is worth a line, silence is not: the chip or Android's Bluetooth has just gone, and others tell that. */
    private int refused(int code, byte[] e) {
        int status = status(e);
        Integer before = status == SILENT ? null : said.put(code, status);
        if (status > 0 && (before == null || before != status)) say.accept("command " + Integer.toHexString(code) + ": the chip says 0x" + Integer.toHexString(status));
        return status;
    }
}
