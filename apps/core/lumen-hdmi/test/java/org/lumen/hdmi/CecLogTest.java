// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import static com.google.common.truth.Truth.assertThat;

/** CecLog: the lines of the framework's CEC history, and which of them are new since the last read. */
public final class CecLogTest {
    private static final String TIME = "2026-11-26 11:32:34";

    private static String line(char dir, String rest) { return "    [" + dir + "] time=" + TIME + " " + rest; }

    @Test
    void message() {
        CecLog.Entry e = CecLog.parse(line('R', "message=<Report Physical Address> 45:84:10:20:05"));
        assertThat(e.dir).isEqualTo('R');
        assertThat(e.initiator).isEqualTo(4);
        assertThat(e.destination).isEqualTo(5);
        assertThat(e.opcode).isEqualTo(0x84);
        assertThat(e.params).isEqualTo(new int[] {0x10, 0x20, 0x05});
        assertThat(e.time).isEqualTo(TIME);
        CecLog.Entry sent = CecLog.parse(line('S', "message=<Standby> 0F:36 (ACK)"));
        assertThat(sent.dir).isEqualTo('S');
        assertThat(sent.destination).isEqualTo(0xF);
        assertThat(sent.opcode).isEqualTo(0x36);
        assertThat(sent.params).isEmpty();
        CecLog.Entry poll = CecLog.parse(line('S', "message=<Poll> 04 (NACK)"));
        assertThat(poll.destination).isEqualTo(4);
        assertThat(poll.opcode).isEqualTo(-1);
        assertThat(poll.params).isEmpty();
    }

    @Test
    void cable() {
        CecLog.Entry in = CecLog.parse(line('H', "hotplug port=3 connected=true"));
        assertThat(in.port).isEqualTo(3);
        assertThat(in.connected).isTrue();
        assertThat(in.opcode).isEqualTo(-1);
        assertThat(CecLog.parse(line('H', "hotplug port=3 connected=false")).connected).isFalse();
    }

    @Test
    void everythingElseIsNoLineOfTheHistory() {
        for (String s : new String[] {"", "[R]", "mMessageHistory:", "[R] message=<Standby> 0F:36", "(R] time=" + TIME + " message=<Standby> 0F:36",
                "[R) time=" + TIME + " message=<Standby> 0F:36", line('X', "message=<Standby> 0F:36"), line('R', "hotplug port=1 connected=true"),
                line('R', "message=<Standby>"), line('R', "message=<Standby>  0F:36"), line('R', "message=<Standby> 0F:zz"), line('H', "port=1"),
                line('H', "connected=true hotplug port=1"), line('H', "hotplug port=one connected=true")}) {
            assertThat(CecLog.parse(s)).isNull();
        }
    }

    @Test
    void aDayThatIsNoneHasNoTime() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        assertThat(CecLog.parse("[R] time=2026-02-28 10:00:00 message=<Standby> 0F:36").millis(utc)).isEqualTo(1772272800000L);
        assertThat(CecLog.parse("[R] time=2026-02-30 10:00:00 message=<Standby> 0F:36").millis(utc)).isEqualTo(-1);
    }

    /** Oldest first, and only the lines of the history out of the whole dump. */
    @Test
    void entriesOfADump() {
        List<Integer> opcodes = new ArrayList<>();
        for (CecLog.Entry e : CecLog.entries("HDMI Control Service:\n" + message(0x82) + "\n  mCecController:\n" + message(0x36))) opcodes.add(e.opcode);
        assertThat(opcodes).containsExactly(0x82, 0x36).inOrder();
    }

    private static String message(int opcode) { return line('R', String.format("message=<x> 4F:%02X", opcode)); }

    private static String dump(int... opcodes) {
        StringBuilder b = new StringBuilder("CEC message history:\n");
        for (int o : opcodes) b.append(message(o)).append('\n');
        return b.toString();
    }

    private static List<Integer> fresh(CecLog log, String dump) {
        List<Integer> out = new ArrayList<>();
        for (CecLog.Entry e : log.fresh(dump)) out.add(e.opcode);
        return out;
    }

    /** The history keeps its last lines only: the oldest go as new ones come. */
    @Test
    void onlyWhatCameSinceTheLastRead() {
        CecLog log = new CecLog();
        assertThat(fresh(log, dump(1, 2, 3))).isEmpty();                       // where the viewing began
        assertThat(fresh(log, dump(1, 2, 3))).isEmpty();
        assertThat(fresh(log, dump(1, 2, 3, 4))).containsExactly(4);
        assertThat(fresh(log, dump(3, 4, 5, 6))).containsExactly(5, 6).inOrder();
        assertThat(fresh(log, dump(6, 6, 6))).containsExactly(6, 6).inOrder(); // the same message once more is a new one
        assertThat(fresh(log, null)).isEmpty();                               // not read: the next read goes on from the last one
        assertThat(fresh(log, dump(6, 6, 6, 7))).containsExactly(7);
        assertThat(fresh(log, dump(8, 9))).containsExactly(8, 9).inOrder();    // nothing left of it
        assertThat(fresh(log, dump())).isEmpty();
        assertThat(fresh(log, dump(1))).containsExactly(1);
        log.reset();
        assertThat(fresh(log, dump(1, 2))).isEmpty();
    }
}
