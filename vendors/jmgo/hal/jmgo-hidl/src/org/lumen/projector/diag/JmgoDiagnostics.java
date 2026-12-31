// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.diag;

import android.content.Context;
import android.os.SystemProperties;

import org.lumen.jmgo.heat.DlpHeat;
import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.sensors.DiagPanel;

import java.util.Arrays;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The text of the row Diagnostics on a JMGO projector: which projector and which stock this is, and what the light engine says of itself, its light,
 * the currents of its lasers, how the picture stands, how warm the lasers, the lens and the DMD are, and what else the guard over the heat asks for. Only reads.
 */
public final class JmgoDiagnostics implements DiagPanel.Source {
    private final Context app;
    private final Shark shark;
    private final DlpHeat heat;
    private final Executor thread, main;

    public JmgoDiagnostics(Context app, Shark shark, DlpHeat heat, Executor thread, Executor main) {
        this.app = app;
        this.shark = shark;
        this.heat = heat;
        this.thread = thread;
        this.main = main;
    }

    /** What needs no vendor comes at once, and again with the answers of the vendor. */
    @Override public void read(Consumer<String> cb) {
        String own = new DiagnosticsText().prop("ro.lumen.version")
                .add(DiagnosticsText.appVersion(app))
                .line("Model", SystemProperties.get("ro.product.vendor.model", ""))
                .prop("ro.vendor.build.fingerprint").toString();
        cb.accept(own + "\n\u2026");
        thread.execute(() -> {
            String all = own + "\n" + engine();
            main.execute(() -> cb.accept(all));
        });
    }

    private String engine() {
        return new DiagnosticsText()
                .read("205 light on", () -> shark.get(SharkCall.DISPLAY_IS_ENABLE))
                .read("201 currents of the lasers", () -> shark.getText(SharkCall.DISPLAY_GET_BRIGHTNESS))
                .read("202 picture stands", () -> shark.get(SharkCall.DISPLAY_GET_FLIP))
                .read("212 light engine", () -> shark.getText(SharkCall.DISPLAY_GET_VERSION))
                .read("233 fans", () -> Arrays.toString(shark.getArray(SharkCall.FAN_GET_TACHOMETER, "")))
                .read("1023 iris open", () -> shark.readNode(SharkCall.GPIO_GET_VALUE).trim())
                .read("530 temperatures", this::warm).toString();
    }

    private String warm() {
        StringJoiner out = new StringJoiner(", ");
        if (heat != null) heat.read().forEach((sensor, c) -> out.add(sensor + " " + String.format(Locale.ROOT, "%.1f", c)));
        return out.toString();
    }
}
