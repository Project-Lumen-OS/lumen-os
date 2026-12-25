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
import java.util.Map;

import static com.google.common.truth.Truth.assertWithMessage;

/**
 * EdidBridge (the app's side of the image's root EDID bridge, lumen_edid.sh) in virtual time against the stand-ins of
 * test/stubs: an image without the bridge is never asked and never waited for, a bridge init never started is
 * given up after START_MS (a user report: the projector app's binder thread slept the full 8 s twice while it held Core's
 * hdmi_audio, and the main thread waited for it), a started bridge gets TIMEOUT_MS, the bridge's log line counts as
 * started when init's state cannot be read, the main thread is refused at once, and the answers decode as before.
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
    }

    @Test
    void imageWithTheBridge() {
        check(EdidBridge.present(), "the image's lumen_edid.rc: present");
    }

    @Test
    void bridgeThatNeverStarts() throws Exception {
        // init never starts the bridge (its state stays empty, its log names nothing): given up after START_MS
        check(EdidBridge.ask("unbind") == null, "a bridge that never starts: no answer");
        check(SystemClock.now >= EdidBridge.START_MS && SystemClock.now < EdidBridge.START_MS + 2 * EdidBridge.POLL_MS,
                "a bridge that never starts: given up after START_MS, not TIMEOUT_MS");
        check(Log.LINES.toString().contains("unbind: the bridge did not start"), "a bridge that never starts: said so");
    }

    @Test
    void startedBridgeWithoutAnswer() throws Exception {
        // the bridge ran earlier in this boot but does not answer now: the full TIMEOUT_MS
        SystemProperties.set(EdidBridge.PROP_SVC, "stopped");
        check(EdidBridge.ask("stock") == null, "a started bridge that does not answer: no answer");
        check(SystemClock.now >= EdidBridge.TIMEOUT_MS && SystemClock.now < EdidBridge.TIMEOUT_MS + 2 * EdidBridge.POLL_MS,
                "a started bridge that does not answer: waited TIMEOUT_MS");
        check(Log.LINES.toString().contains("stock: no answer (init.svc.lumen_edid stopped)"), "no answer: said with init's state");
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
        bridge(0, 120, "ok 1");
        check(EdidBridge.bind(one) && new File(root, "dev/lumen_edid/new/edid14_1.bin").length() == 256, "bind writes the inbox");
        reset();
        write("dev/lumen_edid/stock/edid14_1.bin", "x".repeat(256));
        write("dev/lumen_edid/stock/edid21_2.bin", "y".repeat(EdidBridge.MAX_BYTES + 1));
        bridge(0, 120, "ok 2");
        Map<String, byte[]> s = EdidBridge.stock();
        check(s.size() == 1 && s.get("edid14_1.bin").length == 256, "stock reads the copies, never an oversized file");
        String token = SystemProperties.get(EdidBridge.PROP_REQ, "");
        check(token.matches("stock-[0-9a-z]+") && token.length() <= 32, "the token is in the bridge's alphabet: " + token);
    }

    @Test
    void mainThreadIsRefused() throws Exception {
        // the main thread: refused at once, nothing asked
        bridge(0, 0, "ok was");
        Looper.main = Thread.currentThread();
        check(!EdidBridge.unbind() && EdidBridge.stock().isEmpty() && !EdidBridge.bind(one),
                "on the main thread: every call says no");
        check(SystemClock.now == 0 && !SystemProperties.P.containsKey(EdidBridge.PROP_REQ),
                "on the main thread: never asked, never waited");
        check(Log.LINES.toString().contains("refused on the main thread"), "on the main thread: said so");
    }
}
