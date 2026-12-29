// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemProperties;

import org.lumen.core.FanCap;
import org.lumen.core.android.LumenCore;
import org.lumen.hal.HashRule;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.Marks;
import org.lumen.projector.hal.FanGmpf;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.system.FinalInstall;
import org.lumen.system.Reboot;

/**
 * Lumen Core's fan (Core API 17, lumen-core FanCap) as the settings app of the stock has it on its hidden page (HideViewModel, HideRepository): Auto is mode 10 and step N is mode N - 1.
 * The page does not open in the light mode Performance (SettingMutexManager), and the switch between a step and Auto asks for the stand mode first. Auto itself is always sent: with it the
 * vendor cools as it wants. Only on the models and firmwares whose files somebody has read ({@link ModelMenu#fanSteps}).
 *
 * <p>The vendor keeps the step on a partition of its own (xgimicri), which the system of XGIMI, Lumen OS Live and an installed Lumen OS share. So Auto goes there before Live ends, while
 * the final install writes (its restart tells no app anything), and before a factory reset.
 */
public final class FanFamily implements FanCap.Unit {
    /** DisplayManager 5 in the picture mode Performance. */
    static final int LIGHT_PERFORMANCE = 15;
    private static final String FILE = "lumen_fan", LOAN = "loan";

    private final PowerManager power;
    private final FanGmpf fan = new FanGmpf();
    private final PictureGmpf picture = new PictureGmpf();
    /** The projector goes down, and not to come back to this system as it is. */
    private volatile boolean ends;

    FanFamily(Context app) { power = app.getSystemService(PowerManager.class); }

    /** Before Lumen Core starts, which binds the module. */
    public static void install(Context app) {
        if (!ModelMenu.fanSteps(Unit.model(), SystemProperties.get(HashRule.FIRMWARE_PROP, ""))) return;
        HandlerThread t = new HandlerThread("lumen-fan");
        t.start();
        Handler worker = new Handler(t.getLooper());
        FanFamily unit = new FanFamily(app);
        FanCap cap = new FanCap(unit, mark(app), worker::postDelayed);
        LumenCore.capability(CoreProtocol.CAP_FAN, cap);
        // before VendorHalt, which is the last one to hear it
        app.registerReceiver(unit.end(cap), new IntentFilter(Intent.ACTION_SHUTDOWN), null, worker, Context.RECEIVER_EXPORTED);
    }

    /** What hears a power off and a restart. Android waits for it. */
    BroadcastReceiver end(FanCap cap) {
        return new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (i == null || !Intent.ACTION_SHUTDOWN.equals(i.getAction())) return;
                // Live is over with every restart. RecoverySystem asks for a factory reset with the reason "recovery"
                if (!"1".equals(SystemProperties.get("ro.gsid.image_running", "")) && !Reboot.requested().startsWith("1recovery")) return;
                ends = true;
                cap.leave();
            }
        };
    }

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

    @Override public boolean leaves() { return ends || FinalInstall.writes(key -> SystemProperties.get(key, "")); }
}
