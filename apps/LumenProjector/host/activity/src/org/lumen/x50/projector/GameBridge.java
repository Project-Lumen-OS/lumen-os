// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.Handler;
import android.os.Looper;

import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.SwitchBlank;

import java.util.function.Consumer;

/**
 * X50 ONLY: the door from the shared game menu's adapter (org.lumen.projector.panel.X50GameIo, the module's package) to
 * the X50 vendor HAL: jobs run on the lumen-hal thread ({@link HalThread}, the one Gmpf of the HDMI / sound modules) with
 * the game calls ({@link GameHal}) and the stock keystone reset of top speed (Sequences.cornerReset); the answer comes
 * back on the main thread. Nothing here sends a call of its own.
 */
public final class GameBridge {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private GameBridge() {}

    /** One job on lumen-hal: the game calls and the corner reset. */
    public interface Job<T> {
        T run(GameHal h, GameSequences.CornerReset reset) throws Exception;
    }

    /** Runs {@code j} on lumen-hal; {@code cb} gets its result on the main thread (null when it failed). */
    public static <T> void query(String what, Job<T> j, Consumer<T> cb) {
        HalThread.post(what, g -> {
            T v = null;
            try {
                v = j.run(g, () -> Sequences.cornerReset(g));
            } finally {
                final T r = v;
                MAIN.post(() -> cb.accept(r));
            }
        });
    }

    /** Runs {@code j} on lumen-hal after {@code ms}; its result is dropped. */
    public static void later(String what, Job<?> j, long ms) {
        HalThread.postDelayed(what, g -> j.run(g, () -> Sequences.cornerReset(g)), ms);
    }

    /** The HDMI port on the video window, -1 for none. No HAL call. */
    public static int activePort() {
        int port = InputWindow.get().port();
        return port == InputWindow.NONE ? -1 : port;
    }

    /** The stock feature.xml key of the rule "VRR only at top speed" (xhplayer Feature, the vendor's game mode). */
    static final String VRR_TOP_SPEED = "support_vrr_only_at_top_speed";

    /**
     * This unit's stock rule "VRR only at top speed": the key of the boot model's own feature.xml (RealCinema.featureXml,
     * the file stock reads at run time: xhplayer Feature.vrrRequiresTopSpeed = Boolean.parseBoolean of the value, absent =
     * false; every stock file writes true or false in lower case), null when the file cannot be read. No HAL call.
     */
    public static Boolean vrrTopSpeed() {
        String xml = RealCinema.featureXml(App.bootModel());
        return xml == null ? null : SwitchBlank.featureOn(xml, VRR_TOP_SPEED, false);
    }
}
