// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.HexFormat;
import java.util.function.Consumer;

/**
 * This projector as the 3D display of the Bluetooth 3D Synchronization Profile. It says who it is to glasses that look for a display, keeps
 * the address 1 for the broadcast, sends the synchronization train by which glasses find the broadcast, and puts a new {@link Beacon} into it.
 * Any number of glasses listen, and none of them is connected. Plain Java.
 */
final class Display {
    // the commands, group and number as the core specification has them
    static final int RESET = 0x0c03, SCAN_ENABLE = 0x0c1a, SCAN_ACTIVITY = 0x0c1e, DEVICE_CLASS = 0x0c24, SCAN_TYPE = 0x0c43, INQUIRY_ANSWER = 0x0c52, ANSWER_POWER = 0x0c58,
            EVENT_MASK_2 = 0x0c63, KEEP_ADDRESS = 0x0c74, BROADCAST_DATA = 0x0c76, TRAIN_SETTINGS = 0x0c78, BROADCAST = 0x0441, TRAIN_START = 0x0443, READ_CLOCK = 0x1407;
    // the events
    static final int TRAIN_DONE = 0x4f, PAGE_TIMEOUT = 0x54, MAP_CHANGED = 0x55, ANSWERED = 0x56;
    /** The address that the profile has for the broadcast. */
    private static final int ADDRESS = 1;
    /** 80 ms, the beat that older glasses expect, in slots of 625 us. */
    private static final int BEAT = 128;
    /** DM1 alone: older glasses drop every other packet. The bits of EDR say what may NOT be used. */
    private static final int DM1 = 0x330e;
    /** Two minutes and more, as the profile asks. It starts again by itself ({@link #TRAIN_DONE}). */
    private static final int TRAIN_SLOTS = 0x0002_ee00;
    /** Audio and video, screen with loudspeaker. Older glasses look at it. */
    private static final byte[] SCREEN = {0x3c, 0x04, 0x08};
    /** Events 14 to 22 of the second mask: the train, the broadcast, a page that was broken off, an answered inquiry. */
    private static final byte[] MASK = {0, (byte) 0xc0, 0x74, 0, 0, 0, 0, 0};

    private final Pipe pipe;
    private final Consumer<String> say;
    private boolean on;
    private byte[] scan = {0}, screen = {0, 0, 0}, answer;
    private int power = 4;
    private int reachDb = 100;

    Display(Pipe pipe, Consumer<String> say) {
        this.pipe = pipe;
        this.say = say;
        pipe.role(this::edit, this::after, this::event);
    }

    // ------------------------------------------------------------------ between Android and the chip

    /** Android's own command, with what the glasses need in it. */
    private synchronized byte[] edit(byte[] c) {
        switch (c.length < 3 ? 0 : Pipe.code16(c, 0)) {
            case EVENT_MASK_2 -> {
                byte[] mine = c.clone();
                for (int i = 0; i < 8 && 3 + i < mine.length; i++) mine[3 + i] |= MASK[i];
                return mine;
            }
            case SCAN_ENABLE -> {
                scan = new byte[] {c[3]};
                say.accept("Android's scan " + c[3] + (on ? ", ours stays" : ""));
                return on ? command(SCAN_ENABLE, new byte[] {3}) : c;
            }
            case DEVICE_CLASS -> {
                screen = new byte[] {c[3], c[4], c[5]};
                say.accept("Android's class " + HexFormat.of().formatHex(screen) + (on ? ", ours stays" : ""));
                return on ? command(DEVICE_CLASS, SCREEN) : c;
            }
            case INQUIRY_ANSWER -> {
                answer = c.clone();
                return on ? inquiryAnswer() : c;
            }
            default -> { return c; }
        }
    }

    /** The address has to be taken after a reset and before anybody connects, so it is taken always, also without 3D. */
    private void after(int code) {
        if (code == RESET) pipe.own(command(KEEP_ADDRESS, new byte[] {ADDRESS}), true, (s, g, e) -> say("address 1 kept for the glasses", e));
    }

    private boolean event(byte[] e) {
        switch (e[0] & 0xff) {
            case TRAIN_DONE -> { if (on()) train(); }
            case PAGE_TIMEOUT -> {                              // glasses that found no train paged and hung up: that is their call for one
                say.accept("glasses ask for the train");
                if (on()) train();
            }
            case MAP_CHANGED -> {                               // the train names the channels, so glasses need a new one
                say.accept("other channels");
                if (on()) train();
            }
            case ANSWERED -> say.accept("somebody looks for a display, " + (e.length > 5 ? e[5] : 0) + " dBm");
            default -> { return false; }
        }
        return true;
    }

    // ------------------------------------------------------------------ the display

    synchronized boolean on() { return on; }

    /** How far away glasses may be when they are introduced, in dB of path loss. */
    synchronized void reach(int db) { reachDb = Math.max(40, Math.min(127, db)); }

    /** The projector becomes a 3D display. {@code beacon} is the first message. */
    void start(byte[] beacon) {
        synchronized (this) {
            if (on) return;
            on = true;
        }
        send(KEEP_ADDRESS, new byte[] {ADDRESS}, "address 1");   // "command disallowed" when it is ours already
        send(EVENT_MASK_2, MASK, "event mask");
        pipe.own(command(ANSWER_POWER, new byte[0]), false, (s, g, e) -> {
            if (e.length >= 7 && e[5] == 0) synchronized (this) { power = Math.max(0, e[6]); }   // older glasses read it without its sign
            say("power " + power + " dBm", e);
            byte[] mine;
            synchronized (this) { mine = inquiryAnswer(); }
            pipe.own(mine, false, (s2, g2, e2) -> say("inquiry answer", e2));
        });
        send(DEVICE_CLASS, SCREEN, "device class");
        send(SCAN_ACTIVITY, new byte[] {0x00, 0x02, 0x24, 0x00}, "scan every 320 ms");
        send(SCAN_TYPE, new byte[] {1}, "scan interlaced");
        send(SCAN_ENABLE, new byte[] {3}, "can be found");
        beacon(beacon);
        send(BROADCAST, new byte[] {1, ADDRESS, 0, (byte) DM1, (byte) (DM1 >> 8), (byte) BEAT, 0, (byte) BEAT, 0, (byte) 0xfe, (byte) 0xff}, "broadcast");
        send(TRAIN_SETTINGS, new byte[] {(byte) BEAT, 0, (byte) BEAT, 0, (byte) TRAIN_SLOTS, (byte) (TRAIN_SLOTS >> 8), (byte) (TRAIN_SLOTS >> 16), 0, 0}, "train settings");
        train();
    }

    /** Android's own settings are back, and the glasses open both eyes when they hear no more. */
    void stop() {
        byte[] s, d, a;
        synchronized (this) {
            if (!on) return;
            on = false;
            s = scan;
            d = screen;
            a = answer;
        }
        send(BROADCAST, new byte[] {0, ADDRESS, 0, (byte) DM1, (byte) (DM1 >> 8), (byte) BEAT, 0, (byte) BEAT, 0, (byte) 0xfe, (byte) 0xff}, "broadcast ends");
        send(SCAN_ENABLE, s, "found as before");
        send(SCAN_TYPE, new byte[] {0}, "scan as before");
        send(SCAN_ACTIVITY, new byte[] {0x00, 0x10, 0x12, 0x00}, "scan as before");
        send(DEVICE_CLASS, d, "device class as before");
        if (a != null) pipe.own(a, false, (x, y, e) -> say("inquiry answer as before", e));
    }

    private void train() { send(TRAIN_START, new byte[0], "train"); }

    void beacon(byte[] message) {
        byte[] p = new byte[3 + message.length];
        p[0] = ADDRESS;
        p[1] = 3;                                                // whole, no fragment
        p[2] = (byte) message.length;
        System.arraycopy(message, 0, p, 3, message.length);
        pipe.own(command(BROADCAST_DATA, p), false, (s, g, e) -> { if (e.length < 6 || e[5] != 0) say("beacon", e); });
    }

    /** Asks the chip for its clock. */
    void clock(ChipClock clock) {
        pipe.own(command(READ_CLOCK, new byte[] {0, 0, 0}), false, (sent, got, e) -> {
            if (e.length >= 12 && e[5] == 0) clock.heard(sent, got, (e[8] & 0xffL) | (e[9] & 0xffL) << 8 | (e[10] & 0xffL) << 16 | (e[11] & 0x0fL) << 24);
            else say("read clock", e);
        });
    }

    /** Any one command, and what the chip says to it. For the trial. */
    void ask(byte[] command) { pipe.own(command, false, (s, g, e) -> say.accept(HexFormat.of().formatHex(command) + " -> " + HexFormat.of().formatHex(e))); }

    // ------------------------------------------------------------------ words

    /**
     * The three parts that glasses look for, and nothing else, not even our name. Glasses of 2012 want a DM packet and answer at a moment that hangs on its length: 10 to 17 bytes are a DM1, and
     * 28 of all lengths are bad (3DSP 12.1.4.3.1). With the name of a Play 6 it had just those.
     */
    private byte[] inquiryAnswer() {
        byte[] p = new byte[241];
        byte r = (byte) reachDb;
        byte[] parts = {6, (byte) 0xff, 0x0f, 0x00, 0x00, 0x01, r, 2, 0x0a, (byte) power, 3, 0x3d, 0x00, r};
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

    private void send(int code, byte[] p, String what) { pipe.own(command(code, p), false, (s, g, e) -> say(what, e)); }

    private void say(String what, byte[] e) {
        int status = e.length < 6 ? -1 : (e[0] & 0xff) == 0x0f ? e[2] & 0xff : e[5] & 0xff;
        say.accept(what + (status == 0 ? ": ok" : ": the chip says 0x" + Integer.toHexString(status)));
    }
}
