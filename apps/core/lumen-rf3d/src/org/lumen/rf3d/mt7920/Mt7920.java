// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d.mt7920;

import android.content.Context;
import android.os.SystemClock;

import org.lumen.rf3d.Chip;
import org.lumen.rf3d.mt7920.ChipProgram.Word;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/**
 * The MediaTek MT7920, which USB calls 0e8d:7961. Its firmware answers the commands of the broadcast and does nothing, for the part that sends has been left out. Our program brings it, in the
 * memory of the chip alone: nothing is written for good, and the next start of the chip has the stock again. Nothing is written either unless the words of the firmware that we change, and those at each
 * place that the program calls, are the ones that it was made for.
 */
public final class Mt7920 implements Chip {
    private static final String WORDS = "lumen_rf3d/mt7920_2034_20240902.txt";
    /** The chip says what it is. */
    private static final int ALIVE = 0x70010200, ID = 0x00007961;
    /** Each command that the chip gets goes through here. */
    private static final int HOOK = 0x02002ba4;
    /** The stub of the commands that keep an address, where a jump of ours stands. */
    private static final int STUB = 0x00966cf8;
    /** Where the firmware has nothing, and our programs are. */
    private static final int OURS = 0x0097e000, OURS_END = 0x00980000;
    /** The data of the program: the word by which it knows that it is awake, whether it broadcasts, and what it has counted. */
    private static final int AWAKE = 0x0202b800, MAGIC = 0x43534231, SENDS = 0x0202b83c, INTERVALS = 0x0202b824, PACKETS = 0x0202b830, MISSED = 0x0202b834, TRAIN = 0x0202b840;
    /** So many words go out before one is read, for a chip that is gone takes a second for each. */
    private static final int BLIND = 32;
    private static final long SETTLE_MS = 1_000;

    /** Takes the words out of the package. */
    interface Source { ChipProgram program() throws IOException; }

    private final Port.Bus bus;
    private final Source source;
    private final Runnable settle;
    private final Consumer<String> say;
    private ChipProgram program;
    /** The last one that the log has: a chip that is away is asked every few seconds. */
    private String trouble = "";

    /** {@code settle}: waits until the chip has come by the hook. */
    Mt7920(Port.Bus bus, Source source, Runnable settle, Consumer<String> say) {
        this.bus = bus;
        this.source = source;
        this.settle = settle;
        this.say = say;
    }

    public static Chip on(Context app, Consumer<String> say) {
        return new Mt7920(new UsbPort.Usb(app), () -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(app.getAssets().open(WORDS), StandardCharsets.UTF_8))) {
                return ChipProgram.of(r.lines().toList());
            }
        }, () -> SystemClock.sleep(SETTLE_MS), say);
    }

    private interface Job<T> { T with(Port port) throws IOException; }

    /** The chip for one job. {@code none}: it is not there, or does not answer. */
    private synchronized <T> T ask(T none, Job<T> job) {
        try {
            if (program == null) program = source.program();
            try (Port port = bus.open()) {
                return port == null ? none : job.with(port);
            }
        } catch (IOException | RuntimeException e) {
            if (!e.toString().equals(trouble)) say.accept("the chip: " + e);
            trouble = e.toString();
            return none;
        }
    }

    @Override public Program look() { return ask(Program.NO_CHIP, this::look); }

    @Override public Program load() {
        return ask(Program.NO_CHIP, port -> {
            Program is = look(port);
            return is == Program.STOCK ? write(port) : is;
        });
    }

    private Program look(Port port) throws IOException {
        if (port.read(ALIVE) != ID) return Program.NO_CHIP;
        int hook = port.read(HOOK);
        if (ours(hook) && port.read(STUB) == program.start(STUB)) return Program.THERE;
        if (hook >= OURS && hook < OURS_END) return Program.OLDER;
        for (Word o : program.stock()) {
            int is = port.read(o.address());
            if (is != o.value() && is != program.start(o.address())) return other(o, is);
        }
        for (Word f : program.proof()) {
            int is = port.read(f.address());
            if (is != f.value()) return other(f, is);
        }
        return Program.STOCK;
    }

    private Program other(Word wanted, int is) {
        say.accept(String.format("another firmware, 0x%08x has 0x%08x", wanted.address(), is));
        return Program.OTHER_FIRMWARE;
    }

    private boolean ours(int hook) { return hook == program.once() || hook == program.stays(); }

    /** The program first, and only when every word of it reads back what switches it on. */
    private Program write(Port port) throws IOException {
        int n = 0;
        for (Word w : program.words()) {
            port.write(w.address(), w.value());
            if (n++ % BLIND == 0) port.read(w.address());        // throws when the chip is gone
        }
        int lost = lost(port, program.words());
        if (lost != 0) {
            say.accept(lost + " words of the program did not read back, it was not started");
            return Program.NOT_TAKEN;
        }
        boolean on = false;
        try {
            for (Word s : program.starts()) port.write(s.address(), s.value());
            on = lost(port, program.starts()) == 0;
        } finally {
            if (!on) off(port);
        }
        if (on) {
            port.write(HOOK, program.once());
            settle.run();
            on = ours(port.read(HOOK));
            if (!on) off(port);
        }
        say.accept(on ? "the program is written" : "the program was not switched on");
        return on ? Program.THERE : Program.NOT_TAKEN;
    }

    /** The firmware has its own words again, and nothing leads to the program. */
    private void off(Port port) { for (Word o : program.stock()) port.write(o.address(), o.value()); }

    private static int lost(Port port, List<Word> words) throws IOException {
        int lost = 0;
        for (Word w : words) if (port.read(w.address()) != w.value()) lost++;
        return lost;
    }

    @Override public boolean sends() { return ask(false, port -> port.read(AWAKE) == MAGIC && port.read(SENDS) != 0); }

    @Override public String words() {
        return ask("the chip says nothing", port -> {
            if (port.read(AWAKE) != MAGIC) return "the program sleeps";
            int intervals = port.read(INTERVALS), packets = port.read(PACKETS);
            return String.format("%d packets in %d intervals, %d missed, %d of the train", packets, intervals, port.read(MISSED), port.read(TRAIN));
        });
    }
}
