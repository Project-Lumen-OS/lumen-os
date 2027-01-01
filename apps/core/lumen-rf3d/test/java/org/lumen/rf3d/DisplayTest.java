// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** Android and the glasses at one chip: nobody hears the answers of the other. */
class DisplayTest {
    private static final int NAME_REQUEST = 0x0419;
    private final List<byte[]> chip = new ArrayList<>(), android = new ArrayList<>();
    private final List<String> said = new ArrayList<>();
    private final Pipe pipe = new Pipe(chip::add, android::add);
    private final Display display = new Display(pipe, said::add);

    private byte[] last() { return chip.get(chip.size() - 1); }

    private int code() { return Pipe.code16(last(), 0); }

    private void answer(int code, int... more) {
        byte[] e = new byte[6 + more.length];
        e[0] = 0x0e;
        e[1] = (byte) (4 + more.length);
        e[2] = 1;
        e[3] = (byte) code;
        e[4] = (byte) (code >> 8);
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
    void androidStarts() { pipe.fromAndroid(Display.command(Display.RESET, new byte[0])); }

    @Test
    void theAddressIsTakenRightAfterTheReset() {
        answer(Display.RESET);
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
        answer(Display.RESET);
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
        answer(Display.RESET);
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
        answer(Display.RESET);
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
}
