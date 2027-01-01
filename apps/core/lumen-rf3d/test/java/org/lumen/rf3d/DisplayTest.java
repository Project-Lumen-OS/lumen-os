// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Android and the glasses at one chip: nobody hears the answers of the other. */
class DisplayTest {
    private static final int NAME_REQUEST = 0x0419;
    private final List<byte[]> chip = new ArrayList<>(), android = new ArrayList<>();
    private final List<String> said = new ArrayList<>();
    private final Line line = new Line();
    private final Pipe pipe = new Pipe(line, chip::add, android::add);
    private final List<Integer> statuses = new ArrayList<>();
    private final Display display = new Display(pipe, new Display.Ear() {
        @Override public void reset() { statuses.add(-100); }

        @Override public void address(int status) { statuses.add(status); }

        @Override public void broadcast(int status) { statuses.add(100 + status); }
    }, said::add);

    /** Time goes by only when the test says so. */
    private static final class Line implements Pipe.Out {
        private final TreeMap<Long, Runnable> jobs = new TreeMap<>();
        private long ms;

        @Override public long now() { return ms * 1_000_000; }

        @Override public void run(Runnable job) { job.run(); }

        @Override public void later(long in, Runnable job) { jobs.merge(ms + in, job, (a, b) -> () -> { a.run(); b.run(); }); }

        void go(long by) {
            for (long end = ms + by; ; jobs.pollFirstEntry().getValue().run()) {
                if (jobs.isEmpty() || jobs.firstKey() > end) { ms = end; return; }
                ms = jobs.firstKey();
            }
        }
    }

    private byte[] last() { return chip.get(chip.size() - 1); }

    private int code() { return Pipe.code16(last(), 0); }

    private void answer(int code, int... more) { says(0, code, more); }

    private void says(int status, int code, int... more) {
        byte[] e = new byte[6 + more.length];
        e[0] = 0x0e;
        e[1] = (byte) (4 + more.length);
        e[2] = 1;
        e[3] = (byte) code;
        e[4] = (byte) (code >> 8);
        e[5] = (byte) status;
        for (int i = 0; i < more.length; i++) e[6 + i] = (byte) more[i];
        pipe.fromChip(e);
    }

    private List<Integer> answerAll() {
        List<Integer> codes = new ArrayList<>();
        for (int n = 0; n < 40; n++) {
            int before = chip.size();
            codes.add(code());
            answer(code(), code() == Display.ANSWER_POWER ? new int[] {7} : new int[0]);
            if (chip.size() == before) return codes;
        }
        throw new AssertionError("it never ends");
    }

    @BeforeEach
    void androidStarts() { pipe.fromAndroid(Display.command(Pipe.RESET, new byte[0])); }

    @Test
    void theAddressIsTakenRightAfterTheReset() {
        answer(Pipe.RESET);
        assertThat(android).hasSize(1);
        assertThat(code()).isEqualTo(Display.KEEP_ADDRESS);
        pipe.fromAndroid(Display.command(NAME_REQUEST, new byte[10]));
        assertThat(code()).isEqualTo(Display.KEEP_ADDRESS);
        answer(Display.KEEP_ADDRESS);
        assertThat(android).hasSize(1);
        assertThat(code()).isEqualTo(NAME_REQUEST);
        answer(NAME_REQUEST);
        assertThat(android).hasSize(2);
    }

    @Test
    void theBroadcastStartsAndAndroidKeepsItsOwnSettings() {
        answer(Pipe.RESET);
        answer(Display.KEEP_ADDRESS);
        int heard = android.size();
        display.start(Beacon.of(0, 16667, 500));
        assertThat(answerAll()).containsAtLeast(Display.EVENT_MASK_2, Display.BROADCAST_DATA, Display.BROADCAST, Display.TRAIN_SETTINGS, Display.TRAIN_START).inOrder();
        assertThat(android).hasSize(heard);
        pipe.fromAndroid(Display.command(Display.SCAN_ENABLE, new byte[] {2}));
        assertThat(last()[3]).isEqualTo(3);
        answer(Display.SCAN_ENABLE);
        display.stop();
        for (int n = 0; code() != Display.SCAN_ENABLE && n < 9; n++) answer(code());
        assertThat(last()[3]).isEqualTo(2);
    }

    /** Glasses of 2012 take 10 to 17 bytes in a DM packet. */
    @Test
    void theAnswerToAnInquiryIsShort() {
        answer(Pipe.RESET);
        answer(Display.KEEP_ADDRESS);
        display.start(Beacon.of(0, 16667, 500));
        answerAll();
        byte[] c = chip.stream().filter(x -> Pipe.code16(x, 0) == Display.INQUIRY_ANSWER).reduce((a, b) -> b).orElseThrow();
        assertThat(c).hasLength(3 + 241);
        assertThat(c[3]).isEqualTo(1);
        int used = 0;
        for (int at = 4; c[at] != 0; at += c[at] + 1) used += c[at] + 1;
        assertThat(used).isEqualTo(14);
        assertThat(java.util.Arrays.copyOfRange(c, 4, 14)).isEqualTo(new byte[] {6, -1, 0x0f, 0, 0, 1, 100, 2, 0x0a, 7});
    }

    @Test
    void theEventsOfTheGlassesAreNotForAndroid() {
        answer(Pipe.RESET);
        answer(Display.KEEP_ADDRESS);
        display.start(Beacon.of(0, 16667, 500));
        answerAll();
        int heard = android.size(), sent = chip.size();
        pipe.fromChip(new byte[] {Display.PAGE_TIMEOUT, 0});
        assertThat(chip.size()).isEqualTo(sent + 1);
        assertThat(code()).isEqualTo(Display.TRAIN_START);
        pipe.fromChip(new byte[] {Display.ANSWERED, 4, 0, 0, 0, -40});
        assertThat(android).hasSize(heard);
        pipe.fromChip(new byte[] {0x05, 4, 0, 1, 0, 0x13});
        assertThat(android).hasSize(heard + 1);
    }

    @Test
    void theOneThatIsNeverAnsweredHoldsNobodyUp() {
        pipe.fromAndroid(Display.command(0x0c35, new byte[5]));
        assertThat(chip).hasSize(2);
    }

    /** Android's Bluetooth gives up after two seconds, and ends itself over an answer that it did not ask for. */
    @Test
    void aLostCommandOfTheGlassesLetsAndroidsThrough() {
        answer(Pipe.RESET);
        assertThat(code()).isEqualTo(Display.KEEP_ADDRESS);
        int heard = android.size();
        pipe.fromAndroid(Display.command(NAME_REQUEST, new byte[10]));
        line.go(499);
        assertThat(code()).isEqualTo(Display.KEEP_ADDRESS);
        line.go(1);
        assertThat(code()).isEqualTo(NAME_REQUEST);
        assertThat(statuses).containsExactly(-100, Display.SILENT).inOrder();
        answer(Display.KEEP_ADDRESS);
        assertThat(android).hasSize(heard);
        assertThat(pipe.idle()).isTrue();
        answer(NAME_REQUEST);
        assertThat(android).hasSize(heard + 1);
    }

    @Test
    void aCommandOfAndroidHasItsTwoSeconds() {
        line.go(1_999);
        pipe.fromAndroid(Display.command(NAME_REQUEST, new byte[10]));
        assertThat(code()).isEqualTo(Pipe.RESET);
        line.go(1);
        assertThat(code()).isEqualTo(NAME_REQUEST);
        // late, and still his
        answer(Pipe.RESET);
        assertThat(android).hasSize(1);
    }

    /** The vendor's service has nobody to answer, and some end themselves over a command then. */
    @Test
    void withoutAndroidsBluetoothTheGlassesSayNothing() {
        display.keep();
        answer(Pipe.RESET);
        answer(Display.KEEP_ADDRESS);
        assertThat(statuses).containsExactly(Display.SILENT, -100, 0).inOrder();
        assertThat(display.kept()).isTrue();
        int sent = chip.size();
        pipe.clear();
        display.keep();
        display.clock(new ChipClock());
        display.clock(new ChipClock());
        assertThat(chip).hasSize(sent);
        assertThat(display.kept()).isFalse();
    }

    @Test
    void aSilentChipGetsNoQueueOfQuestions() {
        answer(Pipe.RESET);
        answer(Display.KEEP_ADDRESS);
        for (int i = 0; i < 50; i++) {
            display.clock(new ChipClock());
            display.beacon(new byte[Beacon.BYTES]);
        }
        answer(Display.READ_CLOCK);
        assertThat(code()).isEqualTo(Display.BROADCAST_DATA);
        answer(Display.BROADCAST_DATA);
        assertThat(pipe.idle()).isTrue();
    }

    @Test
    void theChipSaysWhetherItBroadcasts() {
        answer(Pipe.RESET);
        answer(Display.KEEP_ADDRESS);
        display.start(Beacon.of(0, 16667, 500));
        while (code() != Display.BROADCAST) answer(code(), 7);
        assertThat(display.sending()).isFalse();
        says(0x0c, Display.BROADCAST);
        assertThat(display.sending()).isFalse();
        assertThat(statuses).contains(100 + 0x0c);
        display.start(Beacon.of(0, 16667, 500));
        while (!display.sending()) answer(code(), 7);
        answerAll();
        // a reset of Android's takes the broadcast down, and the address is asked for at once
        pipe.fromAndroid(Display.command(Pipe.RESET, new byte[0]));
        answer(Pipe.RESET);
        assertThat(display.sending()).isFalse();
        assertThat(display.on()).isFalse();
        assertThat(code()).isEqualTo(Display.KEEP_ADDRESS);
    }

    /** Android has events of its own in the second mask. */
    @Test
    void theMaskOfAndroidStays() {
        answer(Pipe.RESET);
        answer(Display.KEEP_ADDRESS);
        pipe.fromAndroid(Display.command(Display.EVENT_MASK_2, new byte[] {0, 0, (byte) 0x80, 3, 0, 0, 0, 0}));
        byte[] both = Display.command(Display.EVENT_MASK_2, new byte[] {0, (byte) 0xc0, (byte) 0xf4, 3, 0, 0, 0, 0});
        assertThat(last()).isEqualTo(both);
        answer(Display.EVENT_MASK_2);
        display.start(Beacon.of(0, 16667, 500));
        answerAll();
        assertThat(chip.stream().filter(x -> Pipe.code16(x, 0) == Display.EVENT_MASK_2).reduce((a, b) -> b).orElseThrow()).isEqualTo(both);
    }
}
