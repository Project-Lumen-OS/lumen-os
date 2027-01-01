// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d.mt7920;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.rf3d.Chip.Program;
import org.lumen.rf3d.mt7920.ChipProgram.Word;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;

/** The memory of the chip is written only when it is the one that the program was made for, and nothing is switched on before all of it is there. */
class Mt7920Test {
    private static final int ALIVE = 0x70010200, HOOK = 0x02002ba4, STOCK_HOOK = 0x008121b2, STUB = 0x00966cf8, HEAP = 0x02010878;
    private final Map<Integer, Integer> memory = new HashMap<>();
    /** What was written, in its order. */
    private final List<Word> written = new ArrayList<>();
    private final List<String> said = new ArrayList<>();
    private ChipProgram program;
    /** Addresses that do not take what is written. */
    private IntPredicate deaf = a -> false;
    /** After so many calls the chip is gone. */
    private int lives = Integer.MAX_VALUE, calls, opened, closed;
    private boolean onTheBus = true;
    private Mt7920 chip;

    private final class Memory implements Port {
        @Override public int read(int address) throws IOException {
            if (calls++ >= lives) throw new IOException("gone");
            return memory.getOrDefault(address, 0);
        }

        @Override public void write(int address, int word) {
            if (calls++ >= lives) return;
            written.add(new Word(address, word));
            if (!deaf.test(address)) memory.put(address, word);
        }

        @Override public void close() { closed++; }
    }

    private static ChipProgram shipped() throws IOException {
        return ChipProgram.of(Files.readAllLines(new File(System.getProperty("lumen.root"), "apps/core/lumen-rf3d/assets/lumen_rf3d/mt7920_2034_20240902.txt").toPath()));
    }

    @BeforeEach void stock() throws IOException {
        program = shipped();
        memory.put(ALIVE, 0x7961);
        memory.put(HOOK, STOCK_HOOK);
        for (Word o : program.stock()) memory.put(o.address(), o.value());
        for (Word f : program.proof()) memory.put(f.address(), f.value());
        chip = new Mt7920(() -> {
            if (!onTheBus) return null;
            opened++;
            return new Memory();
        }, () -> program, () -> memory.computeIfPresent(HOOK, (a, hook) -> hook == program.once() ? program.stays() : hook), said::add);
    }

    private void nothingWasWritten() {
        assertThat(written).isEmpty();
        assertThat(closed).isEqualTo(opened);
    }

    @Test void theProgramThatIsShippedIsWhole() {
        assertThat(program.words()).hasSize(684);
        assertThat(program.words().stream().filter(w -> w.address() >= 0x0097e100 && w.address() <= 0x0097eafc)).hasSize(640);
        assertThat(program.words().stream().filter(w -> w.address() >= 0x0097ff00 && w.address() <= 0x0097ffac)).hasSize(44);
        assertThat(program.proof()).hasSize(54);
        assertThat(program.stock().stream().map(Word::address)).containsExactly(STUB, 0x0090071c, 0x00900efc);
        assertThat(program.starts().stream().map(Word::address)).containsExactly(HEAP, STUB, 0x0090071c, 0x00900efc).inOrder();
        assertThat(program.start(STUB)).isEqualTo(0x8bba0048);
        assertThat(program.once()).isEqualTo(0x0097ff00);
        assertThat(program.stays()).isEqualTo(0x0097ea56);
    }

    @Test void aListThatIsNotWholeIsRefused() {
        List<String> whole = List.of("F 0x00000040 0x5", "O 0x00000010 0x1", "W 0x00000020 0x2", "S 0x00000030 0x3", "S 0x00000010 0x4", "H 0x00000020 0x00000022");
        assertThat(ChipProgram.of(whole).start(0x10)).isEqualTo(4);
        for (int i = 0; i < whole.size(); i++) {
            List<String> less = new ArrayList<>(whole);
            less.remove(i);
            assertThrows(IllegalArgumentException.class, () -> ChipProgram.of(less));
        }
        for (String wrong : List.of("X 0x00000010 0x1", "F 0x00000010 0x1", "W 0x00000021 0x1", "W 0x00000020")) {
            List<String> more = new ArrayList<>(whole);
            more.add(wrong);
            assertThrows(IllegalArgumentException.class, () -> ChipProgram.of(more));
        }
    }

    @Test void theProgramGoesInBeforeWhatSwitchesItOn() {
        assertThat(chip.look()).isEqualTo(Program.STOCK);
        nothingWasWritten();
        assertThat(chip.load()).isEqualTo(Program.THERE);
        List<Word> order = new ArrayList<>(program.words());
        order.addAll(program.starts());
        order.add(new Word(HOOK, program.once()));
        assertThat(written).containsExactlyElementsIn(order).inOrder();
        assertThat(chip.look()).isEqualTo(Program.THERE);
        assertThat(closed).isEqualTo(opened);
    }

    @Test void aProgramThatIsThereIsNotWrittenAgain() {
        chip.load();
        written.clear();
        assertThat(chip.load()).isEqualTo(Program.THERE);
        memory.put(HOOK, program.once());                        // it waits for its first command
        assertThat(chip.load()).isEqualTo(Program.THERE);
        nothingWasWritten();
    }

    @Test void anotherFirmwareIsNeverWritten() {
        for (Word o : program.stock()) {
            memory.put(o.address(), o.value() ^ 0x100);
            assertThat(chip.look()).isEqualTo(Program.OTHER_FIRMWARE);
            assertThat(chip.load()).isEqualTo(Program.OTHER_FIRMWARE);
            memory.put(o.address(), o.value());
        }
        nothingWasWritten();
    }

    /** The places that we change can be the same in another firmware, while what the program calls has moved. */
    @Test void aFirmwareWithAnotherWordWhereTheProgramCallsIsNeverWritten() {
        for (boolean half : new boolean[] {false, true}) {
            if (half) for (Word o : program.stock()) memory.put(o.address(), program.start(o.address()));
            for (Word f : program.proof()) {
                memory.put(f.address(), f.value() ^ 1);
                assertThat(chip.load()).isEqualTo(Program.OTHER_FIRMWARE);
                memory.put(f.address(), f.value());
            }
        }
        nothingWasWritten();
        assertThat(said).hasSize(2 * program.proof().size());
    }

    /** One of ours that was not finished is no other firmware. */
    @Test void aHalfProgramIsWrittenAnew() {
        memory.put(STUB, program.start(STUB));
        assertThat(chip.load()).isEqualTo(Program.THERE);
    }

    @Test void anEarlierProgramIsNotReplacedWhileItRuns() {
        memory.put(HOOK, 0x0097ea00);
        assertThat(chip.look()).isEqualTo(Program.OLDER);
        assertThat(chip.load()).isEqualTo(Program.OLDER);
        nothingWasWritten();
    }

    @Test void withoutAChipNothingIsWritten() {
        onTheBus = false;
        assertThat(chip.load()).isEqualTo(Program.NO_CHIP);
        onTheBus = true;
        memory.put(ALIVE, 0);
        assertThat(chip.load()).isEqualTo(Program.NO_CHIP);
        lives = 0;
        assertThat(chip.load()).isEqualTo(Program.NO_CHIP);
        assertThat(chip.sends()).isFalse();
        nothingWasWritten();
    }

    @Test void aWordThatDoesNotReadBackStopsBeforeTheStart() {
        int lost = program.words().get(500).address();
        deaf = a -> a == lost;
        assertThat(chip.load()).isEqualTo(Program.NOT_TAKEN);
        assertThat(written).containsExactlyElementsIn(program.words()).inOrder();
        assertThat(memory.get(HOOK)).isEqualTo(STOCK_HOOK);
    }

    @Test void aStartThatDoesNotReadBackIsTakenBack() {
        deaf = a -> a == HEAP;
        assertThat(chip.load()).isEqualTo(Program.NOT_TAKEN);
        for (Word o : program.stock()) assertThat(memory.get(o.address())).isEqualTo(o.value());
        assertThat(memory.get(HOOK)).isEqualTo(STOCK_HOOK);
        // the same when the hook itself does not take it
        deaf = a -> a == HOOK;
        assertThat(chip.load()).isEqualTo(Program.NOT_TAKEN);
        for (Word o : program.stock()) assertThat(memory.get(o.address())).isEqualTo(o.value());
    }

    /** Each call to a chip that is gone takes a second. */
    @Test void aChipThatGoesWhileItIsWrittenCostsSeconds() {
        for (int at : new int[] {10, 60, 400, 690, 1_000, 1_400}) {
            calls = 0;
            lives = at;
            assertThat(chip.load()).isEqualTo(Program.NO_CHIP);
            assertThat(calls - at).isAtMost(40);
            assertThat(memory.get(HOOK)).isEqualTo(STOCK_HOOK);
        }
    }

    @Test void whatTheChipHasSent() {
        assertThat(chip.sends()).isFalse();
        memory.put(0x0202b83c, 1);
        assertThat(chip.sends()).isFalse();
        memory.put(0x0202b800, 0x43534231);
        assertThat(chip.sends()).isTrue();
        memory.put(0x0202b830, 94);
        memory.put(0x0202b824, 100);
        assertThat(chip.words()).contains("94 packets in 100 intervals");
        memory.put(0x0202b83c, 0);
        assertThat(chip.sends()).isFalse();
    }
}
