// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability cec over a recorded fake framework: what each verb answers, which frames become which framework call (and
 * which are refused, with the reason), the one-read-a-second history and the send rate, through CoreCalls as a
 * provider call. No caller waits for another's slow dump (MainThreadWaits).
 */
class CecCapTest {
    static final class FakeUnit implements CecCap.Unit {
        final List<String> trace = Collections.synchronizedList(new ArrayList<>());
        volatile boolean on = true, ok = true;
        volatile int active = 4;
        final List<CecCap.Device> devices = new ArrayList<>(Arrays.asList(
                new CecCap.Device(4, 0x1000, 1, 4, 0x00A0DE, 0, "Player"),
                new CecCap.Device(5, 0x2000, 2, 5, 0x08001F, 1, "Soundbar")));
        volatile List<String[]> history = new ArrayList<>(Arrays.asList(
                new String[] {"R", "4F:82:10:00"}, new String[] {"S", "04:8F"}, new String[] {"H", "port=1 connected=true"}));
        volatile CountDownLatch inside, release;

        @Override public boolean enabled() { return on; }

        @Override public int physicalAddress() { return 0; }

        @Override public int activeSource() { return active; }

        @Override public List<CecCap.Device> devices() { return devices; }

        @Override public List<String[]> history() throws InterruptedException {
            trace.add("history");
            if (inside != null) {
                inside.countDown();
                if (!release.await(120, TimeUnit.SECONDS)) throw new IllegalStateException("never released");
            }
            return history;
        }

        @Override public boolean vendorCommand(int logical, byte[] params) {
            StringBuilder b = new StringBuilder("vendor " + logical);
            for (byte p : params) b.append(String.format(" %02X", p & 0xFF));
            trace.add(b.toString());
            return ok;
        }

        @Override public boolean standby(int logical) {
            trace.add("standby " + logical);
            return ok;
        }

        @Override public boolean select(int logical) {
            trace.add("select " + logical);
            return ok;
        }

        @Override public boolean key(int keyCode) {
            trace.add("key " + keyCode);
            return ok;
        }
    }

    final FakeUnit unit = new FakeUnit();
    final AtomicLong now = new AtomicLong(10_000);
    final CecCap cap = new CecCap(unit, now::get);
    final CoreCalls calls = new CoreCalls(() -> null, () -> "", () -> 0L, Collections.singletonMap(CoreProtocol.CAP_CEC, cap));
    final CoreCalls.Caller module = new CoreCalls.Caller(true, false, "uid:10100 org.lumen.module.cectools", 10100,
            "org.lumen.module.cectools");

    Map<String, Object> call(String verb, Map<String, Object> args) {
        return calls.call(module, CoreProtocol.CAP_CEC + "." + verb, args);
    }

    Map<String, Object> send(int... frame) {
        now.addAndGet(CecCap.SEND_MS);                          // each send of a test is its own, past the rate
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_FRAME, frame);
        return call(CoreProtocol.CEC_SEND, a);
    }

    static String reason(Map<String, Object> r) {
        return Boolean.TRUE.equals(r.get(CoreProtocol.KEY_REFUSED)) ? (String) r.get(CoreProtocol.KEY_REASON) : null;
    }

    @Test void capsListTheVerbsAndLimits() {
        assertThat(cap.verbs()).asList().containsExactly("info", "devices", "history", "send").inOrder();
        assertThat(cap.limits()).containsEntry("history_ms", "1000");
        assertThat(cap.limits()).containsEntry("send_ms", "200");
        assertThat(cap.limits()).containsEntry("sends", "36,44,45,86,89");
        assertThat(call("write", null)).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_UNKNOWN_OP);
    }

    @Test void untrustedCallerIsDeniedBeforeAnything() {
        Map<String, Object> r = calls.call(new CoreCalls.Caller(false, false, "uid:10200 other"), "cec.history", null);
        assertThat(r).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_DENIED);
        assertThat(unit.trace).isEmpty();
    }

    @Test void infoSaysOnAddressAndWhatItSends() {
        Map<String, Object> r = call(CoreProtocol.CEC_INFO, null);
        assertThat(r).containsEntry(CoreProtocol.KEY_OK, true);
        assertThat(r).containsEntry(CoreProtocol.KEY_ON, true);
        assertThat(r).containsEntry(CoreProtocol.KEY_PHYSICAL, 0);
        assertThat((String[]) r.get(CoreProtocol.KEY_OPTIONS)).asList().containsExactly("36", "44", "45", "86", "89");
        unit.on = false;
        assertThat(call(CoreProtocol.CEC_INFO, null)).containsEntry(CoreProtocol.KEY_ON, false);
    }

    @Test void devicesAreParallelArrays() {
        Map<String, Object> r = call(CoreProtocol.CEC_DEVICES, null);
        assertThat((int[]) r.get(CoreProtocol.KEY_LOGICAL)).asList().containsExactly(4, 5).inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_PHYSICALS)).asList().containsExactly(0x1000, 0x2000).inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_PORTS)).asList().containsExactly(1, 2).inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_TYPES)).asList().containsExactly(4, 5).inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_VENDORS)).asList().containsExactly(0x00A0DE, 0x08001F).inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_POWERS)).asList().containsExactly(0, 1).inOrder();
        assertThat((String[]) r.get(CoreProtocol.KEY_NAMES)).asList().containsExactly("Player", "Soundbar").inOrder();
        unit.devices.clear();
        assertThat((int[]) call(CoreProtocol.CEC_DEVICES, null).get(CoreProtocol.KEY_LOGICAL)).isEmpty();
    }

    @Test void historyIsReadAtMostOnceASecond() {
        Map<String, Object> r = call(CoreProtocol.CEC_HISTORY, null);
        assertThat((String[]) r.get(CoreProtocol.KEY_DIRS)).asList().containsExactly("R", "S", "H").inOrder();
        assertThat((String[]) r.get(CoreProtocol.KEY_FRAMES)).asList()
                .containsExactly("4F:82:10:00", "04:8F", "port=1 connected=true").inOrder();
        assertThat(r).doesNotContainKey(CoreProtocol.KEY_LIMITED);
        now.addAndGet(CecCap.HISTORY_MS - 1);
        Map<String, Object> again = call(CoreProtocol.CEC_HISTORY, null);
        assertThat(again).containsEntry(CoreProtocol.KEY_LIMITED, true);
        assertThat((String[]) again.get(CoreProtocol.KEY_FRAMES)).asList().contains("04:8F");
        assertThat(unit.trace).containsExactly("history");
        now.addAndGet(1);
        call(CoreProtocol.CEC_HISTORY, null);
        assertThat(unit.trace).containsExactly("history", "history");
    }

    @Test void historyNotReadableIsARefusal() {
        unit.history = null;
        assertThat(reason(call(CoreProtocol.CEC_HISTORY, null))).isEqualTo(CoreProtocol.CEC_NO_HISTORY);
        unit.history = new ArrayList<>(Arrays.asList(new String[] {"R"}, null, new String[] {"S", "40:04"}));
        now.addAndGet(CecCap.HISTORY_MS);
        assertThat((String[]) call(CoreProtocol.CEC_HISTORY, null).get(CoreProtocol.KEY_FRAMES)).asList()
                .containsExactly("40:04");
    }

    @Test void historyTimesRunParallelAndOnlyAsNumbers() {
        unit.history = new ArrayList<>(Arrays.asList(new String[] {"R", "4F:82:10:00", "1795688647000"},
                new String[] {"S", "04:8F"}, new String[] {"H", "port=1 connected=true", "10:24"}));
        Map<String, Object> r = call(CoreProtocol.CEC_HISTORY, null);
        assertThat((String[]) r.get(CoreProtocol.KEY_TIMES)).asList().containsExactly("1795688647000", "", "").inOrder();
        assertThat((String[]) r.get(CoreProtocol.KEY_FRAMES)).hasLength(3);
    }

    @Test void vendorCommandGoesWithItsPayload() {
        assertThat(send(0x04, 0x89, 0x01, 0xAB).get(CoreProtocol.KEY_VALUE)).isEqualTo("vendor_command");
        assertThat(send(0x04, 0x89, 0x00, 0xFF).get(CoreProtocol.KEY_VALUE)).isEqualTo("vendor_command");
        assertThat(unit.trace).containsExactly("vendor 4 01 AB", "vendor 4 00 FF").inOrder();
        assertThat(reason(send(0x04, 0x89))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
    }

    @Test void standbyOnlyToAKnownDevice() {
        assertThat(send(0x05, 0x36).get(CoreProtocol.KEY_VALUE)).isEqualTo("standby");
        assertThat(send(0x05, 0x44, 0x6C).get(CoreProtocol.KEY_VALUE)).isEqualTo("standby");
        assertThat(reason(send(0x08, 0x36))).isEqualTo(CoreProtocol.CEC_NO_DEVICE);
        assertThat(reason(send(0x08, 0x44, 0x6C))).isEqualTo(CoreProtocol.CEC_NO_DEVICE);
        assertThat(unit.trace).containsExactly("standby 5", "standby 5").inOrder();
    }

    @Test void powerOnIsNotSomethingATvSends() {
        assertThat(reason(send(0x04, 0x44, 0x40))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);
        assertThat(reason(send(0x04, 0x44, 0x6D))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);
        assertThat(unit.trace).isEmpty();
    }

    @Test void keysGoOnlyToTheActiveSource() {
        assertThat(send(0x04, 0x44, 0x00).get(CoreProtocol.KEY_VALUE)).isEqualTo("key");
        assertThat(send(0x04, 0x44, 0x23).get(CoreProtocol.KEY_VALUE)).isEqualTo("key");
        assertThat(reason(send(0x05, 0x44, 0x01))).isEqualTo(CoreProtocol.CEC_NOT_ACTIVE);
        assertThat(reason(send(0x04, 0x44, 0x7F))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);
        assertThat(reason(send(0x04, 0x44))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
        assertThat(unit.trace).containsExactly("key 23", "key 10").inOrder();
        assertThat(send(0x04, 0x45).get(CoreProtocol.KEY_VALUE)).isEqualTo("released");
        assertThat(unit.trace).hasSize(2);
    }

    @Test void theKeyTableIsTheFrameworks() {
        int[][] table = {{0x00, 23}, {0x01, 19}, {0x02, 20}, {0x03, 21}, {0x04, 22}, {0x09, 82}, {0x0A, 176}, {0x0D, 4},
                {0x20, 7}, {0x29, 16}, {0x30, 166}, {0x31, 167}, {0x44, 126}, {0x45, 86}, {0x46, 127}, {0x48, 89},
                {0x49, 90}, {0x4B, 87}, {0x4C, 88}};
        for (int[] row : table) assertThat(CecCap.androidKey(row[0])).isEqualTo(row[1]);
        for (int ui : new int[] {0x05, 0x1F, 0x2A, 0x40, 0x41, 0x42, 0x43, 0x6C, 0x6D, 0xFF}) {
            assertThat(CecCap.androidKey(ui)).isEqualTo(-1);
        }
    }

    @Test void setStreamPathSelectsTheDeviceOfThatAddress() {
        assertThat(send(0x04, 0x86, 0x20, 0x00).get(CoreProtocol.KEY_VALUE)).isEqualTo("select");
        assertThat(unit.trace).containsExactly("select 5");
        assertThat(reason(send(0x04, 0x86, 0x30, 0x00))).isEqualTo(CoreProtocol.CEC_NO_DEVICE);
        assertThat(reason(send(0x04, 0x86, 0x20))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
    }

    @Test void whatTheFrameworkCannotSendIsRefused() {
        assertThat(reason(send(0x04, 0x8F))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);        // Give Device Power Status
        assertThat(reason(send(0x04, 0x46))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);        // Give OSD Name
        assertThat(reason(send(0x04, 0xA0, 0x00, 0xA0, 0xDE, 0x01))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);
        assertThat(reason(send(0x04))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);              // a poll
        assertThat(reason(send(0x0F, 0x36))).isEqualTo(CoreProtocol.CEC_BROADCAST);
        assertThat(reason(send(0x0F, 0x89, 0x01))).isEqualTo(CoreProtocol.CEC_BROADCAST);
        assertThat(unit.trace).isEmpty();
    }

    @Test void notAFrame() {
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_FRAME, "04:36");
        assertThat(reason(call(CoreProtocol.CEC_SEND, a))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
        assertThat(reason(call(CoreProtocol.CEC_SEND, null))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
        assertThat(reason(send())).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
        assertThat(reason(send(0x04, 0x36, 256))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
        assertThat(reason(send(0x04, -1))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
        int[] seventeen = new int[17];
        seventeen[0] = 0x04;
        seventeen[1] = 0x89;
        assertThat(reason(send(seventeen))).isEqualTo(CoreProtocol.CEC_BAD_FRAME);
        int[] sixteen = Arrays.copyOf(seventeen, 16);
        assertThat(send(sixteen).get(CoreProtocol.KEY_VALUE)).isEqualTo("vendor_command");
    }

    @Test void nothingIsSentWhileCecIsOff() {
        unit.on = false;
        assertThat(reason(send(0x05, 0x36))).isEqualTo(CoreProtocol.CEC_OFF);
        assertThat(unit.trace).isEmpty();
    }

    @Test void atMostOneSendPerInterval() {
        assertThat(send(0x05, 0x36).get(CoreProtocol.KEY_VALUE)).isEqualTo("standby");
        now.addAndGet(CecCap.SEND_MS - 1);                         // the next send comes 1 ms before the interval ends
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_FRAME, new int[] {0x05, 0x36});
        assertThat(reason(call(CoreProtocol.CEC_SEND, a))).isEqualTo(CoreProtocol.CEC_LIMITED);
        now.addAndGet(1);
        assertThat(call(CoreProtocol.CEC_SEND, a).get(CoreProtocol.KEY_VALUE)).isEqualTo("standby");
        assertThat(unit.trace).containsExactly("standby 5", "standby 5");
    }

    @Test void aRefusedFrameDoesNotUseTheInterval() {
        assertThat(reason(send(0x05, 0x8F))).isEqualTo(CoreProtocol.CEC_UNSUPPORTED);
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_FRAME, new int[] {0x05, 0x36});
        assertThat(call(CoreProtocol.CEC_SEND, a).get(CoreProtocol.KEY_VALUE)).isEqualTo("standby");
    }

    @Test void theFrameworkSayingNoIsFailed() {
        unit.ok = false;
        assertThat(reason(send(0x05, 0x36))).isEqualTo(CoreProtocol.CEC_FAILED);
        assertThat(reason(send(0x04, 0x89, 0x01))).isEqualTo(CoreProtocol.CEC_FAILED);
        assertThat(reason(send(0x04, 0x86, 0x20, 0x00))).isEqualTo(CoreProtocol.CEC_FAILED);
        assertThat(reason(send(0x04, 0x44, 0x00))).isEqualTo(CoreProtocol.CEC_FAILED);
    }

    @Test void hexIsTheDumpsOwnWriting() {
        assertThat(CecCap.hex(new int[] {0x4F, 0x82, 0x10, 0x00})).isEqualTo("4F:82:10:00");
        assertThat(CecCap.hex(new int[] {0x04})).isEqualTo("04");
        assertThat(CecCap.hex(new int[0])).isEmpty();
    }

    @Test void noCallerWaitsForAnothersSlowHistory() throws Exception {
        unit.inside = new CountDownLatch(1);
        unit.release = new CountDownLatch(1);
        Map<String, Runnable> main = MainThreadWaits.actions();
        main.put("limits", cap::limits);
        main.put("verbs", cap::verbs);
        main.put("gone", () -> cap.clientGone(module));
        main.put("info", () -> call(CoreProtocol.CEC_INFO, null));
        main.put("devices", () -> call(CoreProtocol.CEC_DEVICES, null));
        main.put("send", () -> send(0x05, 0x36));
        List<String> found = MainThreadWaits.check(() -> call(CoreProtocol.CEC_HISTORY, null), unit.inside, unit.release, main);
        assertThat(found).isEmpty();
    }

    /** Two modules ask at once: the second waits for the read of the first and takes it, the slow side is asked once. */
    @Test void twoAsksAtOnceAreOneRead() throws Exception {
        unit.inside = new CountDownLatch(1);
        unit.release = new CountDownLatch(1);
        List<Map<String, Object>> answers = Collections.synchronizedList(new ArrayList<>());
        Thread first = new Thread(() -> answers.add(call(CoreProtocol.CEC_HISTORY, null))), second = new Thread(() -> answers.add(call(CoreProtocol.CEC_HISTORY, null)));
        first.start();
        assertThat(unit.inside.await(60, TimeUnit.SECONDS)).isTrue();
        second.start();
        while (second.isAlive() && second.getState() != Thread.State.BLOCKED) Thread.onSpinWait();
        unit.release.countDown();
        first.join(60_000);
        second.join(60_000);
        assertThat(unit.trace).containsExactly("history");
        assertThat(answers).hasSize(2);
        for (Map<String, Object> r : answers) assertThat((String[]) r.get(CoreProtocol.KEY_FRAMES)).hasLength(3);
    }
}
