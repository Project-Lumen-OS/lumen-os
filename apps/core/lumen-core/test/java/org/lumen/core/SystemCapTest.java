// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.sensors.SystemLoad;

/**
 * How busy the projector is and who takes the most, over the files of the kernel and the list of Android 14 as a projector writes them. The faults: a number that is
 * blamed on the wrong app, a look for each who asks, and a player that is stopped only because somebody wants to know its size.
 */
final class SystemCapTest {
    private static final int PLAYER = 10_123, BROWSER = 10_045, HOME = 10_000, REMOVED = 10_088, PAGE = 99_007, NEW_PAGE = 90_000, IDLE_PAGE = 99_006;

    private final Map<String, String> files = new HashMap<>();
    private final Map<Integer, String> names = new HashMap<>(Map.of(PLAYER, "Lumen Play", BROWSER, "Browser", HOME, "Lumen Home", 10_070, "Weather"));
    private long now = 100_000, waited;
    private int looks, lists, sums, closesAppsAt = 7;
    private boolean low = true;
    private String processes;
    private Runnable during = () -> { };
    private final SystemLoad.Files kernel = path -> {
        if (path.equals(SystemCap.TIMES)) sums++;
        String text = files.get(path);
        if (text == null) throw new NoSuchFileException(path);
        return text;
    };
    private final SystemCap cap = new SystemCap(new SystemLoad(kernel, () -> now), kernel, new SystemCap.Unit() {
        @Override public boolean lowMemory() {
            looks++;
            return low;
        }

        @Override public int closesAppsAt() { return closesAppsAt; }

        @Override public String processes() {
            lists++;
            during.run();
            return processes;
        }

        @Override public String name(int uid) { return names.get(uid); }
    }, () -> now);

    /** Two cores, and how long each user id has had them, in ms. */
    private void ran(int... uidMs) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < uidMs.length; k += 2) b.append(uidMs[k]).append(": ").append(uidMs[k + 1] * 900L).append(' ').append(uidMs[k + 1] * 100L).append('\n');
        files.put(SystemCap.TIMES, b.toString());
    }

    private static String process(String who, String size) {
        return "    Proc # 3: fg     T/A/TOP  LCMNFUA  t: 0 4321:" + who + " (top-activity)\n        com.app/.Main<=Proc{1200:system/1000}\n"
                + "        oom: max=1001 curRaw=0 setRaw=0 cur=0 set=0\n        state: cur=TOP  set=TOP  lastPss=" + size + " lastSwapPss=900MB lastCachedPss=0.00\n";
    }

    @BeforeEach void aProjector() {
        files.put("/proc/stat", "cpu  10 0 0 90 0 0 0 0 0 0\ncpu0 5 0 0 45 0 0 0 0 0 0\ncpu1 5 0 0 45 0 0 0 0 0 0\n");
        files.put("/proc/meminfo", "MemTotal: 2048000 kB\nMemAvailable: 512000 kB\nSwapTotal: 1024000 kB\nSwapFree: 102400 kB\n");
        ran(0, 0);
    }

    private Map<String, Object> ask(String verb) { return cap.call(verb, Map.of(), CoreApiTest.A); }

    private Map<String, Object> appsAfter(long ms) {
        now += ms;
        return ask(CoreProtocol.SYSTEM_APPS);
    }

    private static List<String> names(Map<String, Object> r, String key) { return Arrays.asList((String[]) r.get(key)); }

    @Test void theAnswerHasWhatTheProjectorTellsAndNoWordOfTheRest() {
        assertThat(ask(CoreProtocol.SYSTEM_LOAD)).containsExactly(CoreProtocol.KEY_MEM_TOTAL, 2000, CoreProtocol.KEY_MEM_FREE, 500,
                CoreProtocol.KEY_SWAP_TOTAL, 1000, CoreProtocol.KEY_SWAP_FREE, 100, CoreProtocol.KEY_MEM_LOW, true);
        files.put("/proc/stat", "cpu  85 0 0 115 0 0 0 0 0 0\ncpu0 55 0 0 45 0 0 0 0 0 0\ncpu1 30 0 0 70 0 0 0 0 0 0\n");
        files.put("/sys/class/thermal/thermal_zone0/temp", "68000\n");
        now += 1_000;
        Map<String, Object> r = ask(CoreProtocol.SYSTEM_LOAD);
        assertThat(r).containsEntry(CoreProtocol.KEY_CPU, 75);
        assertThat(r).containsEntry(CoreProtocol.KEY_CORE, 100);
        assertThat(r).containsEntry(CoreProtocol.KEY_TEMP_SOC, 68);
    }

    /** Whether the memory is short after a second in which something has waited for it for {@code ms}. */
    private Object shortAfter(int ms) {
        waited += ms * 1_000L;
        files.put("/proc/pressure/memory", "some avg10=0.00 avg60=0.00 avg300=0.00 total=" + waited + "\nfull avg10=0.00 avg60=0.00 avg300=0.00 total=0\n");
        now += 1_000;
        return ask(CoreProtocol.SYSTEM_LOAD).get(CoreProtocol.KEY_MEM_LOW);
    }

    /** A projector with little memory lets everything wait three times as long before it closes an app: what is a shortage on one is nothing on the other. */
    @Test void memoryIsShortFromTheWaitingAtWhichThisProjectorClosesApps() {
        low = false;
        assertWithMessage("a kernel that does not say it").that(ask(CoreProtocol.SYSTEM_LOAD).get(CoreProtocol.KEY_MEM_LOW)).isEqualTo(false);
        shortAfter(0);
        assertThat(shortAfter(60)).isEqualTo(false);
        assertThat(shortAfter(70)).isEqualTo(true);
        closesAppsAt = 20;
        assertThat(shortAfter(190)).isEqualTo(false);
        assertThat(shortAfter(200)).isEqualTo(true);
        low = true;
        assertWithMessage("Android says it").that(shortAfter(0)).isEqualTo(true);
    }

    @Test void allWhoAskShareOneLook() {
        Map<String, Object> first = ask(CoreProtocol.SYSTEM_LOAD);
        now += SystemLoad.MIN_MS - 1;
        assertThat(cap.call(CoreProtocol.SYSTEM_LOAD, Map.of(), CoreApiTest.B)).isEqualTo(first);
        assertThat(looks).isEqualTo(1);
        ask(CoreProtocol.SYSTEM_APPS);
        appsAfter(SystemCap.APPS_MS - 1);
        assertThat(sums).isEqualTo(1);
        appsAfter(1);
        assertThat(sums).isEqualTo(2);
    }

    @Test void aModuleLearnsFromTheCapsWhatItMayAskAndHowOften() {
        CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, Map.of(CoreProtocol.CAP_SYSTEM, cap));
        Map<String, Object> caps = core.call(CoreApiTest.A, CoreProtocol.OP_CAPS, new HashMap<>());
        assertThat(CorePort.has(caps, CoreProtocol.CAP_SYSTEM, CoreProtocol.SYSTEM_LOAD)).isTrue();
        assertThat(CorePort.has(caps, CoreProtocol.CAP_SYSTEM, CoreProtocol.SYSTEM_APPS)).isTrue();
        assertThat(CorePort.limit(caps, CoreProtocol.CAP_SYSTEM, "min_ms")).isEqualTo("1000");
        assertThat(CorePort.limit(caps, CoreProtocol.CAP_SYSTEM, "apps_ms")).isEqualTo("5000");
    }

    @Test void theProcessorGoesToTheAppsByTheirTimeAndEverythingBelowThemIsTheSystem() {
        ran(0, 1_000, 1000, 1_000, 1046, 1_000, PLAYER, 50_000, BROWSER, 700, HOME, 10);
        assertThat(names(ask(CoreProtocol.SYSTEM_APPS), CoreProtocol.KEY_CPU_APPS)).isEmpty();
        ran(0, 1_500, 1000, 2_000, 1046, 1_500, PLAYER, 54_000, BROWSER, 700, HOME, 510, 10_070, 300);
        Map<String, Object> r = appsAfter(5_000);
        assertThat(names(r, CoreProtocol.KEY_CPU_APPS)).containsExactly("Lumen Play", "", "Lumen Home").inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_CPU_SHARES)).asList().containsExactly(40, 20, 5).inOrder();
    }

    @Test void aPageOfTheBrowserCountsToTheBrowser() {
        processes = process("com.browser/u0a45", "200MB") + process("com.browser:sandboxed_process0:org.Renderer:0/u0a45i7", "310MB");
        ran(BROWSER, 100, PAGE, 100, HOME, 50);
        assertThat((int[]) ask(CoreProtocol.SYSTEM_APPS).get(CoreProtocol.KEY_MEM_SIZES)).asList().containsExactly(510);
        ran(BROWSER, 1_100, PAGE, 3_100, HOME, 50);
        Map<String, Object> r = appsAfter(5_000);
        assertWithMessage("who did nothing is not among them").that(names(r, CoreProtocol.KEY_CPU_APPS)).containsExactly("Browser");
        assertThat((int[]) r.get(CoreProtocol.KEY_CPU_SHARES)).asList().containsExactly(40);
    }

    /** The page starts between two lists of Android, and loads: just then it is the one that takes the most. */
    @Test void aPageThatHasJustStartedCountsToItsBrowserToo() {
        processes = process("com.browser/u0a45", "200MB");
        ran(BROWSER, 100);
        ask(CoreProtocol.SYSTEM_APPS);
        processes += process("com.browser:sandboxed_process0:org.Renderer:1/u0a45i-9000", "150MB");
        ran(BROWSER, 600, NEW_PAGE, 3_500);
        Map<String, Object> r = appsAfter(5_000);
        assertThat(names(r, CoreProtocol.KEY_CPU_APPS)).containsExactly("Browser");
        assertThat((int[]) r.get(CoreProtocol.KEY_CPU_SHARES)).asList().containsExactly(40);
        assertThat((int[]) r.get(CoreProtocol.KEY_MEM_SIZES)).asList().containsExactly(350);
        ran(BROWSER, 1_100, NEW_PAGE, 7_000, IDLE_PAGE, 0);
        assertThat(names(appsAfter(5_000), CoreProtocol.KEY_CPU_APPS)).containsExactly("Browser");
        assertWithMessage("one list for the new page, none for one that does nothing").that(lists).isEqualTo(2);
    }

    @Test void aPageThatAndroidDoesNotKnowIsAskedForOnce() {
        ask(CoreProtocol.SYSTEM_APPS);
        for (int k = 1; k <= 4; k++) {
            ran(NEW_PAGE, k * 2_000);
            assertThat(names(appsAfter(5_000), CoreProtocol.KEY_CPU_APPS)).containsExactly("");
        }
        assertThat(lists).isEqualTo(2);
    }

    @Test void theSizesAreReadInTheLanguageOfTheProjector() {
        processes = process("org.lumen.play/u0a123", "1,2GB") + process("org.lumen.home/u0a0", "\u0662\u0661\u0660MB") + process("com.weather/u0a70", "900KB")
                + process("com.new/u0a71", "0.00");
        Map<String, Object> r = ask(CoreProtocol.SYSTEM_APPS);
        assertThat(names(r, CoreProtocol.KEY_MEM_APPS)).containsExactly("Lumen Play", "Lumen Home", "Weather").inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_MEM_SIZES)).asList().containsExactly(1229, 210, 1).inOrder();
    }

    /** Android's list lacks most of what the system has in memory: a number for it would leave the player with the blame. */
    @Test void theSystemHasNoSizeForNobodyKnowsIt() {
        processes = process("system/1000", "412MB") + process("com.removed/u0a88", "300MB") + process("org.lumen.play/u0a123", "210MB");
        ran(REMOVED, 0, 1000, 0);
        Map<String, Object> r = ask(CoreProtocol.SYSTEM_APPS);
        assertThat(names(r, CoreProtocol.KEY_MEM_APPS)).containsExactly("Lumen Play");
        assertThat((int[]) r.get(CoreProtocol.KEY_MEM_SIZES)).asList().containsExactly(210);
        ran(REMOVED, 1_000, 1000, 1_000);
        r = appsAfter(5_000);
        assertThat(names(r, CoreProtocol.KEY_CPU_APPS)).containsExactly("");
        assertThat((int[]) r.get(CoreProtocol.KEY_CPU_SHARES)).asList().containsExactly(20);
    }

    @Test void theSizesStayWhenAndroidIsTooBusyToAnswer() {
        processes = process("org.lumen.play/u0a123", "300MB");
        ask(CoreProtocol.SYSTEM_APPS);
        processes = null;
        for (int k = 0; k < 7; k++) assertThat((int[]) appsAfter(5_000).get(CoreProtocol.KEY_MEM_SIZES)).asList().containsExactly(300);
        assertWithMessage("and it is left in peace").that(lists).isEqualTo(2);
    }

    @Test void androidIsAskedForItsListSeldom() {
        processes = process("org.lumen.play/u0a123", "300MB");
        ask(CoreProtocol.SYSTEM_APPS);
        for (int k = 0; k < 5; k++) appsAfter(5_000);
        assertThat(lists).isEqualTo(1);
        processes = process("org.lumen.play/u0a123", "400MB");
        assertThat((int[]) appsAfter(5_000).get(CoreProtocol.KEY_MEM_SIZES)).asList().containsExactly(400);
        assertThat(lists).isEqualTo(2);
    }

    @Test void theTimeOfAPauseIsBlamedOnNobody() {
        ran(PLAYER, 1_000);
        ask(CoreProtocol.SYSTEM_APPS);
        ran(PLAYER, 90_000);
        assertThat(names(appsAfter(SystemLoad.STALE_MS + 1), CoreProtocol.KEY_CPU_APPS)).isEmpty();
        ran(PLAYER, 105_000);
        assertThat((int[]) appsAfter(SystemLoad.STALE_MS).get(CoreProtocol.KEY_CPU_SHARES)).asList().containsExactly(50);
    }

    @Test void aProjectorThatDoesNotSayWhoHasTwoEmptyLists() {
        files.remove(SystemCap.TIMES);
        ask(CoreProtocol.SYSTEM_APPS);
        Map<String, Object> r = appsAfter(5_000);
        assertThat(names(r, CoreProtocol.KEY_CPU_APPS)).isEmpty();
        assertThat(names(r, CoreProtocol.KEY_MEM_APPS)).isEmpty();
    }

    @Test void theNumbersDoNotWaitForTheListOfAndroid() {
        during = () -> {
            try {
                assertThat(CompletableFuture.supplyAsync(() -> ask(CoreProtocol.SYSTEM_LOAD)).get(10, TimeUnit.SECONDS)).isNotEmpty();
            } catch (Exception e) {
                throw new AssertionError("the look at the load waits", e);
            }
        };
        ask(CoreProtocol.SYSTEM_APPS);
        assertThat(lists).isEqualTo(1);
    }

    @Test void anotherWordIsNoOperation() { assertThat(ask("kill")).isNull(); }
}
