// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import static com.google.common.truth.Truth.assertThat;

import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** From the files of the kernel to the numbers that a user sees. The files are cut from those of a projector with four cores. */
public final class SystemLoadTest {
    private final Map<String, String> files = new HashMap<>();
    private final List<String> reads = new ArrayList<>();
    private long now = 50_000;
    private final SystemLoad load = new SystemLoad(path -> {
        reads.add(path);
        String text = files.get(path);
        if (text == null) throw new NoSuchFileException(path);
        return text;
    }, () -> now);

    /** Ticks of 1/100 s, busy and idle, for each core. */
    private void cores(int... busyIdle) {
        long busy = 0, idle = 0;
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < busyIdle.length; k += 2) {
            b.append("cpu").append(k / 2).append(' ').append(busyIdle[k]).append(" 0 0 ").append(busyIdle[k + 1]).append(" 0 0 0 0 0 0\n");
            busy += busyIdle[k];
            idle += busyIdle[k + 1];
        }
        files.put(SystemLoad.STAT, "cpu  " + busy + " 0 0 " + idle + " 0 0 0 0 0 0\n" + b + "intr 9 8 7\nctxt 5\n");
    }

    private void traffic(String... rows) {
        files.put(SystemLoad.NETWORK, "Inter-|   Receive                                                |  Transmit\n"
                + " face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed\n" + String.join("\n", rows) + "\n");
    }

    private static String row(String name, long down, long up) { return String.format("%6s: %d 1 0 0 0 0 0 0 %d 1 0 0 0 0 0 0", name, down, up); }

    private static String waits(long total) {
        return "some avg10=0.00 avg60=0.00 avg300=0.00 total=" + total + "\nfull avg10=0.00 avg60=0.00 avg300=0.00 total=1\n";
    }

    private SystemLoad.Look after(long ms) {
        now += ms;
        return load.look();
    }

    @Test void theLoadIsTheShareBetweenTwoLooksAndOneCoreCanBeFullInAProjectorThatIsNot() {
        cores(100, 900, 100, 900, 100, 900, 100, 900);
        assertThat(load.look().cpu).isNull();
        cores(300, 900, 120, 1080, 130, 1070, 110, 1090);
        SystemLoad.Look l = after(2_000);
        assertThat(l.cpu).isEqualTo(33);
        assertThat(l.core).isEqualTo(100);
        assertThat(l.cores).isEqualTo(4);
    }

    @Test void waitingForTheStorageIsNoWorkOfTheProcessor() {
        files.put(SystemLoad.STAT, "cpu  100 0 0 100 100 0 0 0 0 0\n");
        load.look();
        files.put(SystemLoad.STAT, "cpu  150 0 0 150 200 0 0 0 0 0\n");
        assertThat(after(2_000).cpu).isEqualTo(25);
    }

    @Test void aCoreThatWasOffHasNoShareUntilTheNextLook() {
        cores(100, 900);
        load.look();
        cores(150, 950, 5_000, 0);
        assertThat(after(1_000).core).isEqualTo(50);
        cores(160, 1040, 5_080, 20);
        assertThat(after(1_000).core).isEqualTo(80);
    }

    @Test void whoAsksWithinASecondSharesOneLook() {
        load.look();
        int once = reads.size();
        now += SystemLoad.MIN_MS - 1;
        load.look();
        assertThat(reads).hasSize(once);
        assertThat(reads).containsNoDuplicates();
        after(1);
        assertThat(reads).hasSize(2 * once);
    }

    @Test void aLoadFromBeforeAPauseIsNotTheLoadOfNow() {
        cores(100, 900);
        files.put(SystemLoad.MEMORY_WAITS, waits(1_000));
        traffic(row("wlan0", 1_000, 1_000));
        load.look();
        cores(900, 1_000);
        files.put(SystemLoad.MEMORY_WAITS, waits(900_000));
        traffic(row("wlan0", 9_000_000, 1_000));
        SystemLoad.Look l = after(SystemLoad.STALE_MS + 1);
        assertThat(l.cpu).isNull();
        assertThat(l.memoryWait).isNull();
        assertThat(l.down).isNull();
        cores(910, 1_090);
        assertThat(after(5_000).cpu).isEqualTo(10);
    }

    @Test void memoryIsInMegabytesAndFreeIsWhatAppsCanStillHave() {
        files.put(SystemLoad.MEMORY, "MemTotal:        3028992 kB\nMemFree:           51200 kB\nMemAvailable:     635904 kB\nSwapTotal:       1514496 kB\nSwapFree:         990208 kB\n");
        SystemLoad.Look l = load.look();
        assertThat(List.of(l.memory, l.memoryFree, l.swap, l.swapFree)).containsExactly(2958, 621, 1479, 967).inOrder();
        assertThat(l.memoryUsed()).isEqualTo(79);
    }

    @Test void whatStoodStillForMemoryAndForTheStorageIsAShareOfTheTime() {
        files.put(SystemLoad.MEMORY_WAITS, waits(5_000_000));
        files.put(SystemLoad.STORAGE_WAITS, waits(0));
        assertThat(load.look().memoryWait).isNull();
        files.put(SystemLoad.MEMORY_WAITS, waits(5_500_000));
        files.put(SystemLoad.STORAGE_WAITS, waits(40_000));
        SystemLoad.Look l = after(2_000);
        assertThat(l.memoryWait).isEqualTo(25);
        assertThat(l.storageWait).isEqualTo(2);
    }

    @Test void theNetworkIsTheBusiestInterfaceSoThatAVpnIsNotCountedTwice() {
        traffic(row("lo", 0, 0), row("tun0", 0, 0), row("wlan0", 1_000_000, 0), row("eth0", 0, 0));
        assertThat(load.look().down).isNull();
        traffic(row("lo", 90_000_000, 90_000_000), row("tun0", 2_400_000, 90_000), row("wlan0", 3_500_000, 100_000), row("eth0", 0, 0));
        SystemLoad.Look l = after(1_000);
        assertThat(l.down).isEqualTo(20_000);
        assertThat(l.up).isEqualTo(800);
    }

    @Test void countersThatBeginAnewAreNoSpeed() {
        traffic(row("wlan0", 5_000_000, 5_000));
        load.look();
        traffic(row("wlan0", 1_000, 1_000));
        assertThat(after(1_000).down).isNull();
    }

    @Test void aFileThatNobodyMayReadTakesOnlyItsOwnNumberAway() {
        files.put(SystemLoad.MEMORY, "MemTotal: 2048000 kB\nMemAvailable: 1024000 kB\n");
        files.put(SystemLoad.ZONE, "71250\n");
        load.look();
        SystemLoad.Look l = after(1_000);
        assertThat(l.memoryFree).isEqualTo(1_000);
        assertThat(l.temp).isEqualTo(71);
        assertThat(l.swap).isNull();
        assertThat(l.cpu).isNull();
        assertThat(l.memoryWait).isNull();
        assertThat(l.down).isNull();
    }
}
