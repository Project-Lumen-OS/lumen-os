// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability edid: the inputs' stock files through the bridge's read, kept and read again at most every READ_MS, only
 * stock names and whole blocks; READ ONLY (edid_guard): no verb writes, and Core's Android side of it never asks the
 * bridge for anything but its read. No caller waits for another's slow bridge read (MainThreadWaits).
 */
class EdidCapTest {
    static byte[] blocks(int n, int fill) {
        byte[] b = new byte[n * EdidCap.BLOCK];
        java.util.Arrays.fill(b, (byte) fill);
        return b;
    }

    static final class FakeBridge implements EdidCap.Unit {
        final List<String> trace = Collections.synchronizedList(new ArrayList<>());
        final Map<String, byte[]> files = new LinkedHashMap<>();
        volatile CountDownLatch inside, release;

        FakeBridge() {
            files.put("edid20_1.bin", blocks(2, 0x11));
            files.put("edid14_2.bin", blocks(2, 0x22));
            files.put("edid21_3.bin", blocks(4, 0x33));
        }

        @Override public Map<String, byte[]> stock() throws InterruptedException {
            trace.add("stock");
            if (inside != null) {
                inside.countDown();
                if (!release.await(120, TimeUnit.SECONDS)) throw new IllegalStateException("never released");
            }
            return files;
        }
    }

    final FakeBridge bridge = new FakeBridge();
    final AtomicLong now = new AtomicLong(50_000);
    final EdidCap cap = new EdidCap(bridge, now::get);
    final CoreCalls calls = new CoreCalls(() -> null, () -> "", () -> 0L, Collections.singletonMap(CoreProtocol.CAP_EDID, cap));
    final CoreCalls.Caller module = new CoreCalls.Caller(true, false, "uid:10101 org.lumen.module.edidinfo", 10101,
            "org.lumen.module.edidinfo");

    Map<String, Object> call(String verb) {
        return calls.call(module, CoreProtocol.CAP_EDID + "." + verb, null);
    }

    @Test void infoNamesEveryInputFile() {
        Map<String, Object> r = call(CoreProtocol.EDID_INFO);
        assertThat(r).containsEntry(CoreProtocol.KEY_OK, true);
        assertThat((String[]) r.get(CoreProtocol.KEY_NAMES)).asList()
                .containsExactly("edid14_2.bin", "edid20_1.bin", "edid21_3.bin").inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_PORTS)).asList().containsExactly(2, 1, 3).inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_SIZES)).asList().containsExactly(256, 256, 512).inOrder();
        assertThat(r).doesNotContainKey(CoreProtocol.KEY_DATA);
    }

    @Test void readGivesTheBytesAsHex() {
        Map<String, Object> r = call(CoreProtocol.EDID_READ);
        String[] data = (String[]) r.get(CoreProtocol.KEY_DATA);
        assertThat(data).hasLength(3);
        assertThat(data[0]).hasLength(512);
        assertThat(data[0]).startsWith("2222");
        assertThat(data[2]).hasLength(1024);

    }

    @Test void onlyStockNamesAndWholeBlocks() {
        bridge.files.put("edid20_5.bin", blocks(2, 1));                 // no fifth input
        bridge.files.put("other_1.bin", blocks(2, 1));
        bridge.files.put("edid20_2.txt", blocks(2, 1));
        bridge.files.put("edid14_4.bin", new byte[200]);               // not whole blocks
        bridge.files.put("edid14_3.bin", blocks(1, 1));                // one block: no extension
        bridge.files.put("edid14_1.bin", blocks(5, 1));                // more than the inputs hold
        bridge.files.put("edid14_0.bin", blocks(2, 1));
        assertThat((String[]) call(CoreProtocol.EDID_INFO).get(CoreProtocol.KEY_NAMES)).asList()
                .containsExactly("edid14_2.bin", "edid20_1.bin", "edid21_3.bin").inOrder();
        assertThat(EdidCap.port("edid20_non_hrr_4.bin")).isEqualTo(4);
        assertThat(EdidCap.port("edid20hrr_4.bin")).isEqualTo(4);
        assertThat(EdidCap.port("edid20_4.bin.bak")).isEqualTo(-1);
        assertThat(EdidCap.port("edid21_freesync_120hz_3.bin")).isEqualTo(3);
        for (String n : new String[] {"../edid20_4.bin", "edid14_5.bin", "edid14_0.bin", "hdcp_key.bin", "edid_cfg.ini", "EDID14_1.bin", "edid14_12.bin"}) {
            assertThat(EdidCap.port(n)).isEqualTo(-1);
        }
        assertThat(EdidCap.port(null)).isEqualTo(-1);
        assertThat(EdidCap.file(null, blocks(2, 0))).isFalse();
        assertThat(EdidCap.file("edid20_1.bin", null)).isFalse();
    }

    @Test void oneBridgeReadPerInterval() {
        call(CoreProtocol.EDID_INFO);
        call(CoreProtocol.EDID_READ);
        now.addAndGet(EdidCap.READ_MS - 1);
        call(CoreProtocol.EDID_READ);
        assertThat(bridge.trace).containsExactly("stock");
        now.addAndGet(1);
        call(CoreProtocol.EDID_INFO);
        assertThat(bridge.trace).containsExactly("stock", "stock");
    }

    @Test void aChangeOfTheBridgesAnswerIsNotTheKeptCopy() {
        Map<String, Object> first = call(CoreProtocol.EDID_READ);
        bridge.files.get("edid20_1.bin")[0] = 0x7F;                     // the bridge's array changes afterwards
        assertThat(((String[]) call(CoreProtocol.EDID_READ).get(CoreProtocol.KEY_DATA))[1])
                .isEqualTo(((String[]) first.get(CoreProtocol.KEY_DATA))[1]);
    }

    @Test void noBridgeFilesIsEmpty() {
        bridge.files.clear();
        Map<String, Object> r = call(CoreProtocol.EDID_READ);
        assertThat((String[]) r.get(CoreProtocol.KEY_NAMES)).isEmpty();
        assertThat((String[]) r.get(CoreProtocol.KEY_DATA)).isEmpty();
    }

    @Test void readOnlyNoVerbWrites() {
        assertThat(cap.verbs()).asList().containsExactly(CoreProtocol.EDID_INFO, CoreProtocol.EDID_READ).inOrder();
        assertThat(cap.limits()).containsEntry("write", "none");
        for (String v : new String[] {"write", "bind", "unbind", "set", "put", "apply", "pcm"}) {
            assertThat(call(v)).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_UNKNOWN_OP);
        }
        assertThat(bridge.trace).isEmpty();
    }

    @Test void noCallerWaitsForAnothersSlowBridge() throws Exception {
        bridge.inside = new CountDownLatch(1);
        bridge.release = new CountDownLatch(1);
        Map<String, Runnable> main = MainThreadWaits.actions();
        main.put("limits", cap::limits);
        main.put("verbs", cap::verbs);
        main.put("gone", () -> cap.clientGone(module));
        List<String> found = MainThreadWaits.check(() -> call(CoreProtocol.EDID_READ), bridge.inside, bridge.release, main);
        assertThat(found).isEmpty();
    }

    /** Two modules ask at once: the second waits for the read of the first and takes it, the slow side is asked once. */
    @Test void twoAsksAtOnceAreOneRead() throws Exception {
        bridge.inside = new CountDownLatch(1);
        bridge.release = new CountDownLatch(1);
        List<Map<String, Object>> answers = Collections.synchronizedList(new ArrayList<>());
        Thread first = new Thread(() -> answers.add(call(CoreProtocol.EDID_READ))), second = new Thread(() -> answers.add(call(CoreProtocol.EDID_READ)));
        first.start();
        assertThat(bridge.inside.await(60, TimeUnit.SECONDS)).isTrue();
        second.start();
        while (second.isAlive() && second.getState() != Thread.State.BLOCKED) Thread.onSpinWait();
        bridge.release.countDown();
        first.join(60_000);
        second.join(60_000);
        assertThat(bridge.trace).containsExactly("stock");
        assertThat(answers).hasSize(2);
        for (Map<String, Object> r : answers) assertThat((String[]) r.get(CoreProtocol.KEY_DATA)).hasLength(3);
    }
}
