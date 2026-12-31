// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.diag;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;

import org.lumen.hal.HashRule;
import org.lumen.hdmi.InputWindow;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.Unit;
import org.lumen.projector.power.HeatEvents;
import org.lumen.projector.power.SleepSequences;
import org.lumen.sensors.DiagPanel;

import java.util.function.Consumer;

/**
 * The text of the row Diagnostics on the MT9681 family: which projector and which stock this is, whether the vendor's service and the
 * eye protection work, and what the vendor said last. Only reads that the app makes anyway: the light, the switch that puts the
 * projector into the stock's light standby, the video format. A model that lacks one says so in its line.
 */
public final class Mt9681Diagnostics implements DiagPanel.Source {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context app;
    private final FocusLog focus;

    public Mt9681Diagnostics(Context app, FocusLog focus) {
        this.app = app;
        this.focus = focus;
    }

    /** What needs no vendor comes at once, and again with the answers of the vendor. */
    @Override public void read(Consumer<String> cb) {
        String own = local();
        cb.accept(own + "\n\u2026");
        HalThread.post("diagnostics", g -> {
            String all = own + "\n" + vendor(g) + "\n" + focus;
            MAIN.post(() -> cb.accept(all));
        });
    }

    private String local() {
        int port = InputWindow.get().port();
        return new DiagnosticsText().prop("ro.lumen.version")
                .add(DiagnosticsText.appVersion(app))
                .line("Model", Unit.model())
                .line("Stock", SystemProperties.get(HashRule.FIRMWARE_PROP, ""))
                .line("xgimi_middle", SystemProperties.get("init.svc.xgimi_middle", ""))
                .line("Heat callback", HeatEvents.describe())
                .line("Eye protection drawer", SystemProperties.get("sys.lumen.nui", "") + " " + SystemProperties.get("sys.lumen.nui_fifo", ""))
                .line("Eye cover", EyeCover.front(app) == EyeCover.Front.COVER ? "in front" : "no")
                .line("HDMI port on screen", port == InputWindow.NONE ? "none" : String.valueOf(port)).toString();
    }

    private static String vendor(Clients g) {
        return new DiagnosticsText()
                .read("DM 28 light on", g.power::screenOn)
                .read("DM 67 light on for the eye protection", g.power::eyeScreenOn)
                .read("DM 7 light level", g.picture::lightLevel)
                .read("Light standby in place of the deep sleep", () -> {
                    String why = SleepSequences.lightStandby(g.power, false);
                    return why == null ? "no" : why;
                })
                .read("HDR type", g.picture::hdrType)
                .read("Dynamic black", g.picture::dynamicBlack).toString();
    }
}
