// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import static com.google.common.truth.Truth.assertThat;

/** CecLog: the lines of the framework's CEC history. */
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
}
