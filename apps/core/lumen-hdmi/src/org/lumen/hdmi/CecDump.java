// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

/**
 * The text of {@code dumpsys hdmi_control} (needs DUMP): the framework's CEC state and its message history, the one
 * place a received CEC message is visible to an app on Android 14 (CecLog parses it). Read by SourceFollow (the
 * {@code <Inactive Source>} rule, off everywhere) and by Lumen Core's capability cec when a module asks; never on a
 * timer of its own. Blocks up to {@link #WAIT_MS}: call it off the main thread.
 */
public final class CecDump {
    private static final String TAG = "LumenHdmi";
    /** The dump of a busy system_server can stall: the read gives up after this long. */
    static final long WAIT_MS = 2_000L;
    /** More than the framework ever writes (250 history lines and the device list). */
    static final int MAX_CHARS = 512 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CecDump() {}

    /** The dump's text, null when it fails or takes over {@link #WAIT_MS}. */
    public static String read() {
        ParcelFileDescriptor[] pipe = null;
        try {
            pipe = ParcelFileDescriptor.createPipe();
            final ParcelFileDescriptor write = pipe[1];
            // the public dump call (no binder of our own): it blocks until the service wrote everything, so it runs on
            // its own thread while this one reads, and the pipe closes behind it
            Thread dump = new Thread(() -> {
                try {
                    Debug.dumpService("hdmi_control", write.getFileDescriptor(), new String[0]);
                } finally {
                    try {
                        write.close();
                    } catch (IOException ignored) {
                        // the reader has gone, there is nobody to write for
                    }
                }
            }, "lumen-hdmi-dump");
            dump.setDaemon(true);
            dump.start();
            final ParcelFileDescriptor read = pipe[0];
            Runnable stop = () -> {
                try {
                    read.close();
                } catch (IOException ignored) {
                    // closed already
                }
            };
            MAIN.postDelayed(stop, WAIT_MS);
            StringBuilder sb = new StringBuilder();
            try (Reader r = new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(read),
                    StandardCharsets.UTF_8)) {
                char[] buf = new char[8192];
                int n;
                while ((n = r.read(buf)) > 0 && sb.length() < MAX_CHARS) sb.append(buf, 0, n);
            } finally {
                MAIN.removeCallbacks(stop);
            }
            return sb.toString();
        } catch (Throwable t) {
            Log.w(TAG, "hdmi_control dump: " + t);
            return null;
        } finally {
            if (pipe != null) {
                try {
                    pipe[0].close();                                  // the write end is the dump thread's
                } catch (IOException ignored) {
                    // closed already
                }
            }
        }
    }
}
