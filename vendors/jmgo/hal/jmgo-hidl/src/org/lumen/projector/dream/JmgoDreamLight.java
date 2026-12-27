// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.power.DlpLight;
import org.lumen.projector.Marks;
import org.lumen.projector.Ui;
import org.lumen.projector.light.JmgoLight;
import org.lumen.projector.panel.BootMark;

import java.util.concurrent.Executor;

/**
 * The light of a JMGO projector during a screensaver: a level lent from the user and given back at the end. What is owed stands on disk with
 * its boot, so an app that died meanwhile gives it back at its start. After the next boot the vendor begins with its own light, and nothing is owed.
 */
public final class JmgoDreamLight implements ScreensaverLight {
    private static final String PREFS = "jmgo_screensaver", BOOT = "boot", LEVEL = "level";

    private final SharedPreferences prefs;
    private final String boot;
    private final DlpBrightness light;
    private final Executor thread, main;
    /** The level of the user, 0 when nothing is owed. On {@link #thread}, but for the start. */
    private int owed;

    /** Process start. Null for a model whose light Lumen does not touch: then every screensaver leaves it alone. */
    public static JmgoDreamLight of(Context c) {
        DlpBrightness light = JmgoLight.get(c);
        return light == null ? null : new JmgoDreamLight(c, light, BootMark.bootId(), DlpLight.get(c).thread(), r -> Ui.main().post(r));
    }

    JmgoDreamLight(Context c, DlpBrightness light, String boot, Executor thread, Executor main) {
        prefs = c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.boot = boot;
        this.light = light;
        this.thread = thread;
        this.main = main;
        if (!boot.isEmpty() && boot.equals(prefs.getString(BOOT, ""))) owed = prefs.getInt(LEVEL, 0);
        giveBack();
    }

    @Override public void lower(int level, Runnable done) {
        thread.execute(() -> {
            if (Screensaver.running()) lend(level);
            main.execute(done);
        });
    }

    private void lend(int level) {
        DlpBrightness.Level now = light.read();
        if (now == null || level >= now.now) return;
        if (owed == 0 && !owe(now.now)) return;
        light.set(level);
    }

    /** On disk before the light goes down. False: it is not, and the light stays as it is. */
    private boolean owe(int level) {
        if (!Marks.keep(prefs, e -> e.putString(BOOT, boot).putInt(LEVEL, level), BOOT, LEVEL)) return false;
        owed = level;
        return true;
    }

    private void paid() {
        owed = 0;
        Marks.paid(prefs, e -> e.putInt(LEVEL, 0));
    }

    /** A light that does not come back stays owed: the end of the next run asks again. */
    @Override public void giveBack() {
        thread.execute(() -> { if (owed > 0 && light.set(owed)) paid(); });
    }
}
