// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.audio.StockMelody;
import org.lumen.projector.battery.Battery;
import org.lumen.projector.battery.BatteryNotices;
import org.lumen.projector.diag.DiagnosticsText;
import org.lumen.projector.diag.Probe;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.sensors.DiagPanel;

import java.util.function.Consumer;

/**
 * What the shared settings ask of the Play 6: the stock's power-on music, IGmpf 420 / 419 through its HIDL facade, and the
 * diagnostics of test builds only (ro.lumen.version play6-t..., stock analysis 6.4): the start gate,
 * IGmpf / IGmpf2 and the guard, the hash chains, 588, 402, 438, the battery raw values, the vendor power listener,
 * standby, HDMI and the 404 feature list on p6-long.
 */
public final class Play6SettingsDevice implements StockMelody.Vendor, DiagPanel.Source {
    private static final String TAG = "LumenSettings";
    private final Context app;

    public Play6SettingsDevice(Context c) { app = c.getApplicationContext(); }

    @Override public void music(Consumer<Boolean> cb) {
        Hal.query((g, g2) -> {
            try {
                return g.getPowerOnMusic();                                    // 420
            } catch (Throwable t) {
                Log.w(TAG, "get music: " + t);
                return null;
            }
        }, cb::accept);
    }

    @Override public void setMusic(boolean on, Consumer<Boolean> cb) {
        Hal.query((g, g2) -> {
            try {
                g.setPowerOnMusic(on);                                         // 419
                return g.getPowerOnMusic();
            } catch (Throwable t) {
                Log.w(TAG, "set music: " + t);
                return null;
            }
        }, cb::accept);
    }

    /** One read of every diagnostic value on p6-hal, then the 404 feature list on p6-long (a second, longer text). */
    @Override public void read(Consumer<String> cb) {
        final String head = localLines();
        if (!Hal.isGateOpen()) {
            cb.accept(head + "\nHAL: start gate closed (nothing read)");
            return;
        }
        Hal.query(Play6SettingsDevice::readOnHal, text -> {
            final String first = head + "\n" + (text != null ? text : "HAL: not connected (nothing read)");
            cb.accept(first);
            if (text == null) return;
            boolean queued = Hal.runLong((g, g2) -> {
                String f;
                try {
                    f = Probe.featureSummary(g.getAllFeatureList());                  // 404
                } catch (Throwable t) {
                    f = "error: " + t;
                }
                final String line = "404 getAllFeatureList: " + f;
                Ui.main().post(() -> cb.accept(first + "\n" + line));
            });
            if (!queued) cb.accept(first + "\n404 getAllFeatureList: not read (p6-long busy)");
        });
    }

    /** Lines without a HAL call (main thread). */
    private String localLines() {
        String gm = SystemProperties.get("init.svc.gmpf_main", "");
        MotorController m = Play6Motor.peek();
        return new DiagnosticsText().prop("ro.lumen.version").prop("ro.product.model")
                .line("gmpf_main", "running".equals(gm) ? "running" : "NOT running (" + gm + ")")
                .line("gmpfHw", SystemProperties.get("init.svc.gmpfHw", ""))
                .line("Device.isPlay6 / hasBattery", Device.isPlay6() + " / " + Device.hasBattery())
                .line("Start gate", Hal.isGateOpen() ? "open" : "closed")
                .line("IGmpf", Hal.isReady() ? "connected" : "not connected")
                .line("IGmpf2 guard", Hal.hasGmpf2() ? "open" : "closed")
                .line("Focus motor", m == null ? "not used" : m.describe())
                .line("Auto keystone", Hal.isKeystoneRunning() ? "running" : "idle")
                .line("Battery", Battery.describe())
                .line("Battery cards", BatteryNotices.describe())
                .line("Vendor power listener", Hal.describePowerListener())
                .line("Standby", org.lumen.projector.power.LampStandby.describe())
                .line("HDMI source", org.lumen.projector.source.Play6Hdmi.describe())
                .line("IGmpf hash (recorded)", Probe.IGMPF_RECORDED + " (live chain not read)")
                .add(DiagnosticsText.appVersion(app)).toString();
    }

    /** p6-hal: the read-only values of plan 1.1 and 3.4. */
    private static String readOnHal(Play6Gmpf g, Play6Gmpf2 g2) {
        DiagnosticsText t = new DiagnosticsText()
                .read("390 / 394 systemUIState / bootAnimState", () -> g.getSystemUiState() + " / " + g.getBootAnimState())
                .read("588 autofocus after moving", g::getMoveAf)
                .read("402 vendor HDMI auto switch", g::getHdmiAutoSwitch)
                .read("438 system temperature", g::getSystemTemperature)
                .read("240 battery level", g::getBatteryLevel)
                .read("238 adapter powered", g::isAdapterPowered)
                .read("239 battery full", g::isBatteryFull)
                .read("327 power saving", g::getEcoState);
        if (g2.isIdentityOpen()) {
            Integer src = null;
            try {
                src = g2.getPowerSourceType();
                t.line("IGmpf2 52 power source", src);
            } catch (Throwable e) {
                t.line("IGmpf2 52 power source", "error: " + e);
            }
            if (src != null && (src == 1 || src == 4)) t.read("IGmpf2 51 stand battery", g2::getStandBatteryLevel);
            else t.line("IGmpf2 51 stand battery", "not read (no stand)");
            t.read("IGmpf2 46 supply voltage (unit unverified)", g2::getPowerSupplyVoltage)
                    .read("IGmpf2 47 auto eco", g2::getAutoEcoMode)
                    .read("IGmpf2 212 ALLM status (HDMI)", g2::getAllmStatus);
        } else {
            t.line("IGmpf2 values", "not read (guard closed)");
        }
        return t.read("IGmpf2 hash (live)", () -> {
            String[] c = g2.liveHashChain();
            String first = c.length > 0 ? c[0] : "-", v = Play6Gmpf2.recordedVendor(first);
            return first + (v != null ? " = recorded " + v : " != recorded");
        }).line("IGmpf2 hash (recorded)", Play6Gmpf2.RECORDED_HASH + " (v1.7.116), " + Play6Gmpf2.RECORDED_HASH_V1_1_67 + " (v1.1.67)").toString();
    }
}
