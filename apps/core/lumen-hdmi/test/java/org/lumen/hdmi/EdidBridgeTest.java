// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

/**
 * EdidBridge (the app's side of the image's root EDID bridge, lumen_edid.sh) in virtual time against the stand-ins of
 * test/stubs: an image without the bridge is never asked and never waited for, a bridge init never started is
 * given up after START_MS (a user report: the projector app's binder thread slept the full 8 s twice while it held Core's
 * hdmi_audio, and the main thread waited for it), a started bridge gets TIMEOUT_MS, the bridge's log line counts as
 * started when init's state cannot be read, the main thread is refused at once, the answers decode as before, and what goes to
 * the bridge and comes from it are the files of that request only.
 */
public final class EdidBridgeTest {
    private static final String RC = "system/etc/init/lumen_edid.rc";
    private static File root;
    private final Map<String, byte[]> one = new LinkedHashMap<>();

    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    /** A fresh unit: clock 0, no properties, no log lines, the bridge silent. */
    private static void reset() {
        SystemClock.now = 0;
        EdidBridge.sToldAbsent = false;
        SystemClock.onSleep = null;
        SystemProperties.P.clear();
        Log.LINES.clear();
        new File(root, "dev/lumen_edid/log.txt").delete();
    }

    /** The bridge: init starts it at {@code startAt} (its state), it answers {@code status} at {@code answerAt}. */
    private static void bridge(long startAt, long answerAt, String status) {
        SystemClock.onSleep = () -> {
            String req = SystemProperties.get(EdidBridge.PROP_REQ, "");
            if (req.isEmpty()) return;
            if (startAt >= 0 && SystemClock.now >= startAt) SystemProperties.set(EdidBridge.PROP_SVC, "running");
            if (answerAt >= 0 && SystemClock.now >= answerAt) {
                SystemProperties.set(EdidBridge.PROP_DONE, req + " " + status);
                SystemProperties.set(EdidBridge.PROP_SVC, "stopped");
            }
        };
    }

    private static void write(String path, String text) throws Exception {
        File f = new File(root, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    /** The image has the bridge, its folders are there, nothing was asked yet. */
    @BeforeEach
    void image(@TempDir File dir) throws Exception {
        root = dir;
        EdidBridge.sRoot = root.getPath();
        new File(root, "dev/lumen_edid/new").mkdirs();
        new File(root, "dev/lumen_edid/stock").mkdirs();
        write(RC, "service lumen_edid /system/bin/sh /system/etc/lumen/lumen_edid.sh\n");
        one.put("edid14_1.bin", new byte[256]);
        reset();
    }

    @AfterEach
    void quiet() {
        SystemClock.onSleep = null;
        Looper.main = null;
    }

    @Test
    void noBridge() throws Exception {
        // an image without the bridge (no lumen_edid.rc): nothing asked, nothing written, no wait at all
        new File(root, RC).delete();
        bridge(0, 0, "ok");
        check(EdidBridge.stock().isEmpty() && !EdidBridge.unbind() && !EdidBridge.bind(one), "no bridge: every call says no");
        check(SystemClock.now == 0 && !SystemProperties.P.containsKey(EdidBridge.PROP_REQ), "no bridge: never asked, never waited");
        check(!new File(root, "dev/lumen_edid/new/edid14_1.bin").exists(), "no bridge: nothing written to the inbox");
        check(!EdidBridge.present(), "no bridge: not present");
        assertThat(Log.LINES).containsExactly("I no EDID bridge in this image (/system/etc/init/lumen_edid.rc)");   // once
    }

    /** Whether a copy can still lie over a file of the vendor: the caller asks again until it cannot. */
    @Test
    void aReleaseSaysWhetherTheCopiesAreGone() {
        bridge(0, 0, "ok");
        check(EdidBridge.release(), "the bridge has taken them away");
        reset();
        bridge(0, 0, "failed");
        check(!EdidBridge.release(), "the bridge could not");
        reset();
        check(!EdidBridge.release(), "the bridge does not answer");
        reset();
        check(EdidBridge.unbind() == null, "and nobody knows whether an earlier run has left a copy");
        reset();
        new File(root, RC).delete();
        check(EdidBridge.release(), "an image without the bridge has no copies");
        check(SystemClock.now == 0, "and nobody waits for it");
    }

    @Test
    void imageWithTheBridge() {
        check(EdidBridge.present(), "the image's lumen_edid.rc: present");
    }

    @Test
    void bridgeThatNeverStarts() throws Exception {
        // init never starts the bridge (its state stays empty, its log names nothing): given up after START_MS
        SystemClock.now = 100_000;                              // the projector has been on for a while
        check(EdidBridge.ask("unbind") == null, "a bridge that never starts: no answer");
        check(SystemClock.now == 100_000 + EdidBridge.START_MS, "a bridge that never starts: given up after START_MS, not TIMEOUT_MS");
        check(Log.LINES.toString().contains("unbind: the bridge did not start"), "a bridge that never starts: said so");
    }

    @Test
    void startedBridgeWithoutAnswer() throws Exception {
        // the bridge ran earlier in this boot but does not answer now: the full TIMEOUT_MS
        SystemProperties.set(EdidBridge.PROP_SVC, "stopped");
        check(EdidBridge.ask("stock") == null, "a started bridge that does not answer: no answer");
        check(SystemClock.now == EdidBridge.TIMEOUT_MS, "a started bridge that does not answer: waited TIMEOUT_MS");
        check(Log.LINES.toString().contains("stock: no answer (init.svc.lumen_edid stopped)"), "no answer: said with init's state");
    }

    /** Init loses every request while {@code state} is its word about the bridge, but for the {@code taken}-th; how many came is the answer. */
    private static int[] deaf(String state, int taken) {
        int[] came = {0};
        SystemProperties.set(EdidBridge.PROP_SVC, state);
        SystemClock.onSleep = () -> {
            String req = SystemProperties.P.remove(EdidBridge.PROP_REQ);
            if (req != null && ++came[0] == taken) SystemProperties.set(EdidBridge.PROP_DONE, req + " ok");
        };
        return came;
    }

    /** The bridge of the request before was just ending: init starts no second one, and nobody has heard this one. */
    @Test
    void aRequestThatNoBridgeTookIsSentAgain() {
        int[] came = deaf("stopped", 2);
        assertThat(EdidBridge.ask("stock")).isEqualTo("ok");
        assertThat(SystemClock.now).isEqualTo(EdidBridge.AGAIN_MS + EdidBridge.POLL_MS);
        assertThat(came[0]).isEqualTo(2);
    }

    @Test
    void itIsSentOnceASecondAndNotToABridgeThatRuns() {
        int[] came = deaf("stopped", 0);
        assertThat(EdidBridge.ask("stock")).isNull();
        assertThat(came[0]).isEqualTo(8);
        reset();
        came = deaf("running", 0);
        assertThat(EdidBridge.ask("stock")).isNull();
        assertThat(came[0]).isEqualTo(1);
    }

    @Test
    void answerAfterFourSeconds() throws Exception {
        // init starts it at 100 ms, it answers at 4 s (25 copies checked and bound): the answer
        bridge(100, 4_000, "ok 25");
        check("ok 25".equals(EdidBridge.ask("bind")), "a bridge that answers in 4 s: its answer");
        check(SystemClock.now >= 4_000 && SystemClock.now < 4_000 + 2 * EdidBridge.POLL_MS, "a bridge that answers: no longer wait");
    }

    @Test
    void logLineCountsAsStarted() throws Exception {
        // init's state unreadable (empty) but the bridge's own log names the request: waited on, answered
        SystemClock.onSleep = () -> {
            String req = SystemProperties.get(EdidBridge.PROP_REQ, "");
            try {
                if (SystemClock.now == 200) write("dev/lumen_edid/log.txt", "12-13 08:48:10 " + req + ": request (model G0111)\n");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            if (SystemClock.now >= 3_000) SystemProperties.set(EdidBridge.PROP_DONE, req + " ok was");
        };
        check(EdidBridge.unbind(), "the bridge's log line counts as started: unbind answered, was");
        check(SystemClock.now >= 3_000, "the bridge's log line counts as started: waited past START_MS");
        reset();
        SystemClock.onSleep = () -> {
            try {
                if (SystemClock.now == 200) write("dev/lumen_edid/log.txt", "12-13 08:48:10 unbind-older1: request (model G0111)\n");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        check(EdidBridge.ask("unbind") == null && SystemClock.now < EdidBridge.START_MS + 2 * EdidBridge.POLL_MS,
                "a log line of another request does not count");
    }

    /** The log is read as long as it is no larger than the bridge lets it grow. */
    @Test
    void logOfTheFullSizeIsRead() {
        for (int more : new int[] {0, 1}) {
            reset();
            SystemClock.onSleep = () -> {
                String line = " " + SystemProperties.get(EdidBridge.PROP_REQ, "") + ": request\n";
                try {
                    if (SystemClock.now == 200) write("dev/lumen_edid/log.txt", "x".repeat(EdidBridge.MAX_LOG_BYTES + more - line.length()) + line);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            check(EdidBridge.ask("unbind") == null, "no answer");
            check(SystemClock.now == (more == 0 ? EdidBridge.TIMEOUT_MS : EdidBridge.START_MS), more + " bytes more: " + SystemClock.now);
        }
    }

    /** The bridge tells two requests of the same moment apart by the number behind it. */
    @Test
    void everyRequestHasItsOwnNumber() {
        long[] number = new long[2];
        for (int i = 0; i < 2; i++) {
            SystemClock.now = 0;
            bridge(0, 120, "ok");
            check(EdidBridge.ask("stock") != null, "answered");
            number[i] = Long.parseLong(SystemProperties.get(EdidBridge.PROP_REQ, "").substring("stock-0".length()));
        }
        assertThat(number[1]).isEqualTo(number[0] + 1);
    }

    @Test
    void answers() throws Exception {
        // the answers
        bridge(0, 120, "ok");
        check(!EdidBridge.unbind(), "unbind with nothing bound: false");
        reset();
        bridge(0, 120, "ok was");
        check(EdidBridge.unbind(), "unbind of an earlier bind: true");
        for (String no : new String[] {"failed", "refused", "none", "okay"}) {
            reset();
            bridge(0, 120, no);
            check(EdidBridge.ask("bind") == null, "the answer '" + no + "' is no");
        }
        reset();
        write("dev/lumen_edid/new/edid20_3.bin", "of a request before");
        bridge(0, 120, "ok 1");
        check(EdidBridge.bind(one) && new File(root, "dev/lumen_edid/new/edid14_1.bin").length() == 256, "bind writes the inbox");
        assertThat(new File(root, "dev/lumen_edid/new").list()).asList().containsExactly("edid14_1.bin");
        reset();
        bridge(0, 120, "refused");
        check(!EdidBridge.bind(one), "a bind that the bridge refuses: false");
        reset();
        write("dev/lumen_edid/stock/edid14_1.bin", "x".repeat(256));
        write("dev/lumen_edid/stock/edid20_1.bin", "z".repeat(EdidBridge.MAX_BYTES));
        write("dev/lumen_edid/stock/edid21_2.bin", "y".repeat(EdidBridge.MAX_BYTES + 1));
        write("dev/lumen_edid/stock/folder/edid14_2.bin", "");
        check(EdidBridge.stock().isEmpty(), "a bridge that does not answer: no files, whatever lies there");
        reset();
        bridge(0, 120, "ok 2");
        Map<String, byte[]> s = EdidBridge.stock();
        check(s.size() == 2 && s.get("edid14_1.bin").length == 256 && s.get("edid20_1.bin").length == EdidBridge.MAX_BYTES,
                "stock reads the copies, never an oversized file");
        String token = SystemProperties.get(EdidBridge.PROP_REQ, "");
        check(token.matches("stock-[0-9a-z]+") && token.length() <= 32, "the token is in the bridge's alphabet: " + token);
    }

    /** The Dolby Vision files: what the vendor has, the layer over it, what it holds now, and the new bytes that close it. */
    @Test
    void dolbyVisionLayer() throws Exception {
        write("dev/lumen_edid/dv/stock/dv_user.txt", "s".repeat(EdidBridge.DV_MAX_BYTES));
        write("dev/lumen_edid/dv/stock/large.txt", "s".repeat(EdidBridge.DV_MAX_BYTES + 1));
        write("dev/lumen_edid/dv/top/dv_user.txt", "Tmin = 0.0050");
        write("dev/lumen_edid/dv/new/older.txt", "of a request before");
        bridge(0, 120, "ok 1");
        assertThat(EdidBridge.dvStock().keySet()).containsExactly("dv_user.txt");
        assertThat(EdidBridge.dvStock().get("dv_user.txt")).hasLength(EdidBridge.DV_MAX_BYTES);
        assertThat(new String(EdidBridge.dvTop().get("dv_user.txt"), StandardCharsets.UTF_8)).isEqualTo("Tmin = 0.0050");
        assertThat(EdidBridge.dvOpen()).isEqualTo(1);
        byte[] sealed = "Tmin = 0.0001".getBytes(StandardCharsets.UTF_8);
        assertThat(EdidBridge.dvSeal(Map.of("dv_user.txt", sealed))).isTrue();
        assertThat(new File(root, "dev/lumen_edid/dv/new").list()).asList().containsExactly("dv_user.txt");
        assertThat(Files.readAllBytes(new File(root, "dev/lumen_edid/dv/new/dv_user.txt").toPath())).isEqualTo(sealed);
        assertThat(SystemProperties.get(EdidBridge.PROP_REQ, "")).startsWith("dvseal-");

        // no layer, an answer that is no number, a refusal, an older bridge that does not know the verbs
        bridge(0, 120, "ok");
        assertThat(EdidBridge.dvOpen()).isEqualTo(0);
        bridge(0, 120, "ok many");
        assertThat(EdidBridge.dvOpen()).isEqualTo(-1);
        for (String no : List.of("failed mount", "unknown verb")) {
            bridge(0, 120, no);
            assertThat(EdidBridge.dvOpen()).isEqualTo(-1);
            assertThat(EdidBridge.dvStock()).isEmpty();
            assertThat(EdidBridge.dvTop()).isEmpty();
            assertThat(EdidBridge.dvSeal(Map.of("dv_user.txt", sealed))).isFalse();
            assertThat(EdidBridge.dvState()).isNull();
        }
        bridge(0, 120, "ok 3 ro");
        assertThat(EdidBridge.dvState()).isEqualTo("3 ro");
        bridge(0, 120, "ok 0");
        assertThat(EdidBridge.dvState()).isEqualTo("0");
    }

    @Test
    void mainThreadIsRefused() throws Exception {
        // the main thread: refused at once, nothing asked
        bridge(0, 0, "ok was");
        Looper.main = Thread.currentThread();
        check(EdidBridge.unbind() == null && EdidBridge.stock().isEmpty() && !EdidBridge.bind(one) && !EdidBridge.dvSeal(one),
                "on the main thread: every call says no");
        check(EdidBridge.ask("stock") == null, "on the main thread: no answer");
        check(new File(root, "dev/lumen_edid/new").list().length == 0, "on the main thread: nothing written to the inbox");
        check(SystemClock.now == 0 && !SystemProperties.P.containsKey(EdidBridge.PROP_REQ),
                "on the main thread: never asked, never waited");
        check(Log.LINES.toString().contains("refused on the main thread"), "on the main thread: said so");
    }
}
