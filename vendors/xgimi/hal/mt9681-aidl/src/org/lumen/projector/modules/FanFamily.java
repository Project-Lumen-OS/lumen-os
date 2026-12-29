// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemProperties;

import org.lumen.core.FanCap;
import org.lumen.core.android.LumenCore;
import org.lumen.hal.GmpfFirmware;
import org.lumen.hal.GmpfModel;
import org.lumen.hal.HashRule;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.Marks;
import org.lumen.projector.hal.FanGmpf;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;

/**
 * Lumen Core's fan (Core API 17, lumen-core FanCap) as the settings app of the stock has it on its hidden page (HideViewModel, HideRepository; X50 v1.2.54 to v1.3.38, TITAN
 * v1.3.38): Auto is mode 10 and step N is mode N - 1. The page does not open in the light mode Performance (SettingMutexManager), and the switch between a step and Auto asks for the
 * stand mode first. Auto itself is always sent: with it the vendor cools as it wants. Only on the models and firmwares whose settings app somebody has read.
 */
public final class FanFamily implements FanCap.Unit {
    /** DisplayManager 5 in the picture mode Performance. */
    static final int LIGHT_PERFORMANCE = 15;
    private static final String FILE = "lumen_fan", LOAN = "loan";

    private final PowerManager power;
    private final FanGmpf fan = new FanGmpf();
    private final PictureGmpf picture = new PictureGmpf();

    FanFamily(Context app) { power = app.getSystemService(PowerManager.class); }

    /** Before Lumen Core starts, which binds the module. */
    public static void install(Context app) {
        if (!offered(Unit.model(), SystemProperties.get(HashRule.FIRMWARE_PROP, ""))) return;
        HandlerThread t = new HandlerThread("lumen-fan");
        t.start();
        LumenCore.capability(CoreProtocol.CAP_FAN, new FanCap(new FanFamily(app), mark(app), new Handler(t.getLooper())::postDelayed));
    }

    static boolean offered(String model, String firmware) { return ModelMenu.fanSteps(model) && GmpfFirmware.FAN_STEPS.offered(GmpfModel.ruleOf(model), firmware); }

    static FanCap.Mark mark(Context app) {
        SharedPreferences file = app.createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        return new FanCap.Mark() {
            @Override public String get() { return file.getString(LOAN, ""); }

            @Override public boolean set(String loan) {
                if (!loan.isEmpty()) return Marks.keep(file, e -> e.putString(LOAN, loan), LOAN);
                Marks.paid(file, e -> e.remove(LOAN));
                return true;
            }
        };
    }

    @Override public String read() throws Exception {
        int mode = fan.mode();
        if (mode == FanGmpf.AUTO) return CoreProtocol.FAN_AUTO;
        return mode >= 0 && mode < FanGmpf.AUTO ? String.valueOf(mode + 1) : null;
    }

    @Override public String refuses(String now) throws Exception {
        if (picture.lightMode() == LIGHT_PERFORMANCE) return CoreProtocol.FAN_PERFORMANCE;
        return CoreProtocol.FAN_AUTO.equals(now) && fan.standMode() ? CoreProtocol.FAN_VENDOR : null;
    }

    @Override public void write(String value) throws Exception { fan.modeSet(CoreProtocol.FAN_AUTO.equals(value) ? FanGmpf.AUTO : Integer.parseInt(value) - 1); }

    @Override public boolean awake() { return power.isInteractive(); }
}
