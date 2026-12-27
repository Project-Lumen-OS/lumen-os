// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.RowNote;

/** The line that a user types into his app: a code and an address that both work, whichever of them has changed, and also when both change at once. */
class PairingLineTest {
    private volatile String ip = "a1";
    private volatile boolean refuses;
    /** What happens while the address is looked up, and while a line is on its way to Core; once. */
    private volatile Runnable atLook, atWrite;
    private final List<String> written = Collections.synchronizedList(new ArrayList<>());
    private final PairingLine line = new PairingLine(() -> {
        String now = ip;
        Runnable r = atLook;
        atLook = null;
        if (r != null) r.run();
        return now;
    }, (code, address) -> code + " " + address, new RowNote((op, args) -> {
        Runnable r = atWrite;
        atWrite = null;
        if (r != null) r.run();
        if (!refuses) written.add(String.valueOf(args.get(CoreProtocol.KEY_VALUE)));
        return Map.of(CoreProtocol.KEY_OK, !refuses);
    }, "web"));

    private String last() { return written.get(written.size() - 1); }

    /** {@code job} on a thread of its own, until it is through or waits for its turn. */
    private static Thread beside(Runnable job) {
        Thread t = new Thread(job);
        t.start();
        while (t.isAlive() && t.getState() != Thread.State.BLOCKED) Thread.onSpinWait();
        return t;
    }

    @Test void theLineFollowsTheCodeAndTheAddress() {
        line.look();
        assertThat(written).isEmpty();                                 // no code yet
        line.code("1111");
        line.look();
        line.look();
        ip = "";
        line.look();
        ip = "a2";
        line.look();
        assertThat(written).containsExactly("1111 a1", "1111 -", "1111 a2").inOrder();
    }

    @Test void bothChangeAtOnceInEitherOrder() {
        line.code("1111");
        ip = "a2";
        line.look();
        line.code("2222");
        assertThat(last()).isEqualTo("2222 a2");
        ip = "a3";
        line.code("3333");
        line.look();
        assertThat(last()).isEqualTo("3333 a3");
        assertThat(written).hasSize(4);
    }

    /** The code changes just when the look at the address is about to write the old one: the new one is there at the end. */
    @Test void aNewCodeInTheMiddleOfALookIsNotLost() throws Exception {
        for (boolean writes : new boolean[] {false, true}) {
            line.code("1111");
            ip = writes ? "a2" : "a3";
            Thread[] pairing = {null};
            Runnable changes = () -> pairing[0] = beside(() -> line.code("2222"));
            if (writes) atWrite = changes;
            else atLook = changes;
            line.look();
            pairing[0].join(60_000);
            assertThat(last()).isEqualTo("2222 " + ip);
        }
    }

    /** And the network changes while a new code is on its way to Core: the next look brings its address, with the new code. */
    @Test void aNewAddressInTheMiddleOfANewCodeIsNotLost() throws Exception {
        line.code("1111");
        Thread[] looks = {null};
        atWrite = () -> {
            ip = "a2";
            looks[0] = beside(line::look);
        };
        line.code("2222");
        looks[0].join(60_000);
        assertThat(last()).isEqualTo("2222 a2");
    }

    @Test void aLineThatCoreDidNotTakeIsWrittenAgain() {
        refuses = true;
        line.code("1111");
        line.look();
        refuses = false;
        line.look();
        line.look();
        assertThat(written).containsExactly("1111 a1");
    }

    /** The row goes off while a look is at work: its line does not come back under a row that is off. */
    @Test void nothingIsWrittenAfterTheEnd() throws Exception {
        line.code("1111");
        ip = "a2";
        Thread[] end = {null};
        atWrite = () -> end[0] = beside(line::end);
        line.look();
        end[0].join(60_000);
        line.code("2222");
        line.look();
        assertThat(last()).isEqualTo("null");
    }
}
