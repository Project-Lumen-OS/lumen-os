// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

    /** The screen's own closes: it hears how many of them did not go out. */
    @Test
    public void aScreenKnowsHowManyOfItsClosesGotLost() {
        OwedCalls own = process();
        for (String key : new String[] {"warp", "keystone", "screen"}) own.owe(key);
        broken = "keystone";
        assertThat(own.pay(closes())).isEqualTo(1);
        assertThat(sent).containsExactly("warp", "keystone", "screen").inOrder();
        assertThat(own.owed("keystone")).isTrue();
        assertThat(own.owed("screen")).isFalse();
    }

    /** Whoever opens a screen or starts a motor has to know that no later process would hear of it. */
    @Test
    public void aFullDiskIsSaid() {
        OwedCalls full = new OwedCalls(new OwedCalls.Store() {
            @Override public boolean get(String key) { return false; }

            @Override public boolean put(String key, boolean on) { return false; }
        }, (key, e) -> lost.add(key));
        assertThat(full.owe("warp")).isFalse();
        assertThat(full.inherit("warp")).isFalse();
        assertThat(full.mark("motor").owe()).isFalse();
        OwedCalls.NotKept e = assertThrows(OwedCalls.NotKept.class, () -> full.mustOwe("warp"));
        assertThat(e).hasMessageThat().contains("warp");
    }

    @Test
    public void aKeyOnTheDiskIsOwedAndNothingIsThrown() throws Exception {
        OwedCalls own = process();
        own.mustOwe("warp");
        assertThat(own.owed("warp")).isTrue();
    }

    /** It was not opened here, so what a dead process left under that key is settled as before. One that is open here stays the screen's. */
    @Test
    public void aKeyThatTheDiskRefusedIsNotOurs() {
        process().owe("screen");
        boolean[] full = {true};
        OwedCalls next = new OwedCalls(new OwedCalls.Store() {
            @Override public boolean get(String key) { return disk.get(key); }

            @Override public boolean put(String key, boolean on) { return !(on && full[0]) && disk.put(key, on); }
        }, (key, e) -> lost.add(key));
        assertThat(next.owe("screen")).isFalse();
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).containsExactly("screen");
        full[0] = false;
        assertThat(next.owe("screen")).isTrue();
        full[0] = true;
        assertThat(next.owe("screen")).isFalse();
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).isEmpty();
        assertThat(next.owed("screen")).isTrue();
    }

    /** What an older version wrote under another name is what a dead process left. */
    @Test
    public void aKeyFromAnOlderVersionIsSettledToo() {
        OwedCalls next = process();
        assertThat(next.inherit("warp")).isTrue();
        assertThat(settle(next)).isEqualTo(0);
        assertThat(sent).containsExactly("warp");
    }
}
