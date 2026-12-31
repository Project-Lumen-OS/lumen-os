// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.runner.RunWith;
import org.lumen.menu.LampOff;
import org.lumen.projector.R;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** A projector whose way to sleep the test gives, in virtual time: the power module of the app over it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public abstract class Projector {
    /** What the projector did, in order. */
    final List<String> did = new ArrayList<>();
    Application app;
    final Path path = new Path();

    /** A way to sleep that only writes down. */
    final class Path implements SleepPath {
        /** A family with a curtain: it covers the picture, and its fade ends when the test lets time pass. */
        boolean curtain;
        /** The fade ends never (another one took its place). */
        boolean fadeLost;
        boolean lightOn = true;
        String covered, refused;
        TimerStyle timer = new TimerStyle(0, null, TimerStyle.Notice.FIVE_MINUTES, TimerStyle.Notice.COUNTDOWN);
        final LampOff lampOff = new LampOff(new LampOff.Light() {
            @Override public void off(Consumer<Boolean> done) { done.accept(true); }
            @Override public void on(Runnable lit) { did.add("light on"); }
        }, new LampOff.Marker() {
            @Override public boolean thisBoot() { return false; }
            @Override public boolean earlierBoot() { return false; }
            @Override public void keep(Consumer<Boolean> kept) { kept.accept(true); }
            @Override public void clear() { }
        });

        @Override public void sleep(Context app, String why) { did.add("sleep: " + why); }
        @Override public LampOff lampOff(Context app) { return lampOff; }
        @Override public PanelHost host(Context app) { return windows; }
        @Override public TimerStyle timer() { return timer; }
        @Override public void beforeHalt(boolean reboot, String why) { did.add(reboot ? "mark restart" : "mark off"); }
        @Override public void haltFailed() { did.add("mark back"); }
        @Override public boolean curtain() { return curtain; }
        @Override public boolean darken(Context app, boolean halt, Runnable then) {
            if (!curtain) return false;
            did.add(halt ? "black with the mark" : "black");
            if (!fadeLost) org.lumen.projector.Ui.main().postDelayed(then, 400);
            return true;
        }
        @Override public void lighten() { did.add("picture back"); }
        @Override public String uncover() { return covered; }
        @Override public String menuRefused(Context app) { return refused; }
        @Override public void readLight(Context app, Consumer<Boolean> answer) {
            did.add("light?");
            answer.accept(lightOn);
        }
    }

    /** No window can be shown. */
    boolean shut;

    /** The overlay windows; what is said and which windows open is written down. */
    private final PanelHost windows = new PanelHost() {
        private PanelHost real() { return OverlayPanelHost.get(app); }
        @Override public boolean show(Panel p) {
            did.add("window " + p.getClass().getSimpleName());
            return !shut && real().show(p);
        }
        @Override public void dismiss(Panel p) { real().dismiss(p); }
        @Override public void dismissAll() { real().dismissAll(); }
        @Override public Panel current() { return real().current(); }
        @Override public boolean addStatic(View v, WindowManager.LayoutParams lp) { return real().addStatic(v, lp); }
        @Override public void removeStatic(View v) { real().removeStatic(v); }
        @Override public void note(CharSequence text) { did.add("note " + text); }
        @Override public void note(CharSequence title, CharSequence text) { did.add("note " + title + " / " + text); }
        @Override public void toast(int res) { did.add("toast " + app.getString(res)); }
    };

    @Before
    public final void projector() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        ShadowSystemProperties.override("sys.boot_completed", "1");
        ShadowSystemProperties.override("init.svc.bootanim", "stopped");
        ReflectionHelpers.setStaticField(org.lumen.projector.ui.OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(PowerKey.class, "sPress", null);
        ReflectionHelpers.setStaticField(org.lumen.projector.host.PartsStart.class, "sOver", 0L);
        ReflectionHelpers.setStaticField(PowerKey.class, "sMenu", null);
        display(true);
        startApp();
        PowerActions.finished();
    }

    /** The app's process starts, also again within a boot: nothing is left of the one before but what it stored. */
    final void startApp() {
        org.lumen.projector.Ui.main().removeCallbacksAndMessages(null);
        PowerActions.install(app, path);
    }

    static void display(boolean on) { ((ShadowPowerManager) shadowOf(RuntimeEnvironment.getApplication().getSystemService(PowerManager.class))).turnScreenOn(on); }

    /** The display goes off, as Android tells the app. */
    final void screenOff() {
        display(false);
        PowerKey.onScreenOff(app);
    }

    final void screenOn() {
        display(true);
        PowerKey.onScreenOn(app);
    }

    static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    static void minutes(long m) { pass(m * 60_000); }

    /** A press of the remote's power key, let go after {@code heldMs}. */
    final void press(long heldMs) {
        long down = android.os.SystemClock.uptimeMillis();
        PowerKey.on(app, new KeyEvent(down, down, KeyEvent.ACTION_DOWN, PowerKey.KEYCODE, 0), false);
        for (long at = 400, n = 1; at <= heldMs; at += 50, n++) {
            PowerKey.on(app, new KeyEvent(down, down + at, KeyEvent.ACTION_DOWN, PowerKey.KEYCODE, (int) n), false);
        }
        PowerKey.on(app, new KeyEvent(down, down + heldMs, KeyEvent.ACTION_UP, PowerKey.KEYCODE, 0), false);
    }
}
