// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;

import org.lumen.projector.panel.MenuController;
import org.lumen.projector.panel.MenuSignalText;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.remote.keys.KeyHook;
import org.lumen.sensors.DiagPanel;
import org.lumen.sensors.SensorPanel;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalPanel;
import org.lumen.signal.SignalReader;
import org.lumen.signal.SignalValues;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Test harness of the developer overlay key walk (test/ui/overlay_ui_test.py), built only into the test APK by
 * test/ui/build.sh, never into an image: the real signal panel, sensor card and diagnostics sheet (lumen-signal,
 * lumen-sensors) with their real key filter (lumen-remote KeyFilterService), under the real quick menu
 * (MenuController, X50 adapter over a vendor HAL that answers 0). Extra {@code host}: overlay = the menu in an overlay
 * window (OverlayHost, as on Z9X, HB and Play 6), activity = the menu in PanelActivity (as on the X50 family). Extra
 * {@code do}: signal, sensors (one press of the overlay's button each), diag, menu (the quick menu), close.
 * {@code dumpsys activity org.lumen.x50.projector/.OverlayWalkActivity} prints what the walk checks.
 */
public class OverlayWalkActivity extends Activity {
    private static MenuController menu;
    private static boolean installed;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        View v = new View(this);
        v.setBackgroundColor(0xFF404040);
        setContentView(v);
        Context app = getApplicationContext();
        if (menu == null) {
            Object fake = Proxy.newProxyInstance(getClassLoader(), new Class<?>[]{Hal.class, HdmiHal.class},
                    (p, m, args) -> zero(m.getReturnType()));
            boolean activity = "activity".equals(getIntent().getStringExtra("host"));
            ActivityPanelHost host = activity ? ActivityPanelHost.install(app,
                    (c, t) -> android.widget.Toast.makeText(c, t, android.widget.Toast.LENGTH_SHORT).show()) : null;
            X50Menu.AndroidSide side = new X50Menu.AndroidSide(app);
            Mt9681Features f = new Mt9681Features((Hal) fake, (HdmiHal) fake, null, null, null, null, null, (k, val) -> { },
                    "G0111", "1.3.38", Executors.newSingleThreadExecutor(), new Handler(Looper.getMainLooper())::post, side,
                    MenuController.profile(app).options(org.lumen.menu.FeatureId.EYE));
            menu = new MenuController(app, f, null, host);
            side.menu = menu;
        }
        if (!installed) {
            installed = true;
            SignalPanel.install(app, new FakeSignal(), new MenuSignalText());
            SensorPanel.install(app, null);
        }
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handle(i);
    }

    private void handle(Intent i) {
        String what = i == null ? null : i.getStringExtra("do");
        if (what == null) return;
        Context app = getApplicationContext();
        switch (what) {
            case "signal": SignalPanel.press(app); break;
            case "sensors": SensorPanel.press(app); break;
            case "diag": DiagPanel.show(app, "Diagnostics", cb -> cb.accept("line one\nline two\nline three")); break;
            case "menu": menu.show(null); break;
            case "close":
                SignalPanel.hide();
                SensorPanel.hide();
                DiagPanel.hide();
                if (menu.isShowing()) menu.host().dismiss(menu.host().current());
                break;
            default: break;
        }
    }

    /** A signal reader of the input timing only, never read (the panel shows its Android rows). */
    private static final class FakeSignal implements SignalReader {
        @Override public Set<SignalItem> items() { return EnumSet.of(SignalItem.HDMI_INFO); }

        @Override public int hdmiPort() { return 1; }

        @Override public void read(List<SignalItem> items, int port, Consumer<SignalValues> cb) {
            new Handler(Looper.getMainLooper()).post(() -> cb.accept(new SignalValues()));
        }
    }

    private static Object zero(Class<?> t) {
        if (t == boolean.class) return false;
        if (t == int.class) return 0;
        if (t == byte.class) return (byte) 0;
        if (t == float.class) return 0f;
        if (t == long.class) return 0L;
        if (t == double.class) return 0d;
        if (t == short.class) return (short) 0;
        return null;
    }

    @SuppressWarnings("unchecked")
    @Override public void dump(String prefix, FileDescriptor fd, PrintWriter w, String[] args) {
        Runnable r = () -> {
            Object panel = field(menu, "panel");
            boolean showing = menu != null && menu.isShowing();
            Object all = call(panel, "isAllMode");
            Object stack = field(panel, "stack");
            int depth = stack instanceof java.util.Collection ? ((java.util.Collection<?>) stack).size() : 0;
            Object card = field(menu, "card");
            w.println("walk.menu showing=" + showing + " all=" + all + " depth=" + depth
                    + " focus=" + call(card, "focusedKey"));
            Object rows = call(card, "rows");
            if (rows instanceof List) {
                for (Object row : (List<?>) rows) w.println("walk.row " + String.join(",", (List<String>) row));
            }
            w.println("walk.overlay signal=" + mode(SignalPanel.class) + " sensors=" + mode(SensorPanel.class)
                    + " diag=" + call(field(null, DiagPanel.class, "sWindow"), "mode"));
            int hold = Settings.Secure.getInt(getContentResolver(), KeyHook.OK_HOLD, -1);
            w.println("walk.keys app=" + KeyHook.appHasKeys() + " hold=" + hold);
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else {
            CountDownLatch l = new CountDownLatch(1);
            new Handler(Looper.getMainLooper()).post(() -> { try { r.run(); } finally { l.countDown(); } });
            try { l.await(3, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        }
        w.flush();
    }

    private static Object mode(Class<?> panel) {
        return call(field(null, panel, "TOGGLE"), "mode");
    }

    private static Object field(Object o, String name) {
        return o == null ? null : field(o, o.getClass(), name);
    }

    private static Object field(Object o, Class<?> start, String name) {
        for (Class<?> c = start; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
                // the next class up
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private static Object call(Object o, String name) {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(o);
            } catch (NoSuchMethodException ignored) {
                // the next class up
            } catch (Exception e) {
                return "err:" + e.getClass().getSimpleName();
            }
        }
        return null;
    }
}
