// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What a dead process left open is closed by the next one, once, in the order of the stock. */
public final class OwedCallsTest {
    private final OwedCalls.Memory disk = new OwedCalls.Memory();
    private final List<String> sent = new ArrayList<>();
    private String broken = "";

    private OwedCalls.Close close(String key) {
        return new OwedCalls.Close(key, () -> {
            sent.add(key);
            if (key.equals(broken)) throw new IOException("lost");
        });
    }

    private final List<String> lost = new ArrayList<>();

    /** A process: what is on the disk is all it knows of the ones before. */
    private OwedCalls process() { return new OwedCalls(disk, (key, e) -> lost.add(key)); }

    private List<OwedCalls.Close> closes() { return Arrays.asList(close("warp"), close("keystone"), close("screen")); }

    private int settle(OwedCalls calls) {
        sent.clear();
        return calls.settle(closes());
    }

    @Test
    public void theNextProcessSendsWhatIsOwedInTheGivenOrder() {
        OwedCalls dead = process();
        assertThat(dead.owe("screen")).isTrue();
        dead.owe("warp");
        dead.owe("keystone");
        dead.paid("keystone");
        OwedCalls next = process();
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).containsExactly("warp", "screen").inOrder();
        settle(next);
        assertThat(sent).isEmpty();
    }

    @Test
    public void aCloseThatGotLostStaysOwedAndTheOthersGo() {
        process().owe("warp");
        process().owe("screen");
        OwedCalls next = process();
        broken = "warp";
        assertThat(settle(next)).isEqualTo(1);
        assertThat(sent).containsExactly("warp", "screen").inOrder();
        assertThat(lost).containsExactly("warp");
        broken = "";
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).containsExactly("warp");
    }

    /** Closing a screen that opened in this process would take the picture from under it: it closes itself. */
    @Test
    public void onlyWhatADeadProcessLeftIsSettled() {
        process().owe("warp");
        process().owe("screen");
        OwedCalls next = process();
        next.owe("screen");
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).containsExactly("warp");
        assertThat(next.owed("screen")).isTrue();
        sent.clear();
        assertThat(next.pay(closes())).isEqualTo(0);                    // the screen itself
        assertThat(sent).containsExactly("screen");
        assertThat(next.owed("screen")).isFalse();
    }

    @Test
    public void aScreenThatOpensDuringTheCloseOfADeadOneStaysOwed() {
        process().owe("screen");
        OwedCalls next = process();
        assertThat(next.settle(Arrays.asList(new OwedCalls.Close("screen", () -> next.owe("screen"))))).isEqualTo(0);
        assertThat(next.owed("screen")).isTrue();
    }
}
