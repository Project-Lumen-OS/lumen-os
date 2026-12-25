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

    private int settle(OwedCalls calls) {
        sent.clear();
        return calls.settle(calls.opened(), Arrays.asList(close("warp"), close("keystone"), close("screen")));
    }

    @Test
    public void theNextProcessSendsWhatIsOwedInTheGivenOrder() {
        OwedCalls dead = new OwedCalls(disk);
        assertThat(dead.owe("screen")).isTrue();
        dead.owe("warp");
        dead.owe("keystone");
        dead.paid("keystone");
        OwedCalls next = new OwedCalls(disk);
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).containsExactly("warp", "screen").inOrder();
        settle(next);
        assertThat(sent).isEmpty();
    }

    @Test
    public void aCloseThatGotLostStaysOwedAndTheOthersGo() {
        new OwedCalls(disk).owe("warp");
        new OwedCalls(disk).owe("screen");
        OwedCalls next = new OwedCalls(disk);
        broken = "warp";
        assertThat(settle(next)).isEqualTo(1);
        assertThat(sent).containsExactly("warp", "screen").inOrder();
        broken = "";
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).containsExactly("warp");
    }

    /** A screen that opened meanwhile closes itself; closing it from here would take the picture from under it. */
    @Test
    public void nothingIsSentUnderAScreenThatOpenedMeanwhile() {
        new OwedCalls(disk).owe("warp");
        OwedCalls next = new OwedCalls(disk);
        int queued = next.opened();
        next.owe("screen");
        assertThat(next.settle(queued, Arrays.asList(close("warp"), close("screen")))).isEqualTo(0);
        assertThat(sent).isEmpty();
        assertThat(next.owed("warp")).isTrue();
    }
}
