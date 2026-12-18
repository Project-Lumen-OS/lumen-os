// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PagedPanel;
import org.lumen.projector.ui.Panel;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Test harness of the X50 quick menu key walks (test/ui/eye_ui_test.py, dv_ui_test.py), built only into the test APK
 * by test/ui/build.sh, never into the image: the real MenuController with the real X50 adapter (Mt9681Features) and the
 * real Android side (X50Menu.AndroidSide: the stock questions in the menu), over a vendor HAL faked with the stock eye
 * store (61 / 62 the switch, 126 / 127 the mode) and, with the hdr extra, the picture clients too: getHdrType (78)
 * answers it, the picture mode (33 / 34) and the Dolby Vision picture mode (74 / 75) are stores, the user mode calls
 * (195 ..) are there as on Gmpf; every other getter
 * answers 0 or false. Extras: model (G0111), eye (on | off), mode (0 follow | 1 be at ease), bg (a colour for the
 * scrim check, default grey 0xFF808080), hdr (the getHdrType value, e.g. 2 Dolby Vision; none: no picture clients),
 * dv (0 bright | 1 dark). {@code dumpsys activity org.lumen.x50.projector/.MenuWalkActivity} prints the state.
 */
public class MenuWalkActivity extends Activity {
    static volatile boolean eyeOn = true;
    static volatile int eyeMode = 0;
    static volatile int hdr = -1, dvMode = 0, pictureMode = -1;
    static final Map<String, String> PROPS = new ConcurrentHashMap<>();
    static volatile int writes;
    private MenuController menu;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String e = getIntent().getStringExtra("eye"), m = getIntent().getStringExtra("mode");
        String model = getIntent().getStringExtra("model");
        String bg = getIntent().getStringExtra("bg");
        String h = getIntent().getStringExtra("hdr"), dv = getIntent().getStringExtra("dv");
        if (e != null) eyeOn = "on".equals(e);
        if (m != null) eyeMode = Integer.parseInt(m);
        hdr = h == null ? -1 : Integer.parseInt(h);
        if (dv != null) dvMode = Integer.parseInt(dv);
        ModelMenu mm = ModelMenu.of(model == null ? "G0111" : model);
        if (pictureMode < 0) pictureMode = mm.pictureModes()[0];
        View v = new View(this);
        v.setBackgroundColor(bg == null ? 0xFF808080 : (int) Long.parseLong(bg, 16));
        setContentView(v);
        Object fake = Proxy.newProxyInstance(getClassLoader(), new Class<?>[]{Hal.class, HdmiHal.class, ColorHal.class,
                ProPictureHal.class, CustomPictureHal.class}, (p, method, args) -> {
            switch (method.getName()) {
                case "eyeSwitch": return eyeOn;
                case "eyeMode": return eyeMode;
                case "eyeSwitchSet": eyeOn = (Boolean) args[0]; writes++; return true;
                case "eyeModeSet": eyeMode = (Integer) args[0]; writes++; return true;
                case "hdrType": return hdr;
                case "dvMode": return dvMode;
                case "dvModeSet": dvMode = (Integer) args[0]; writes++; return true;
                case "pictureMode": return pictureMode;
                case "pictureModeSet": pictureMode = (Integer) args[0]; writes++; return true;
                default: return zero(method.getReturnType());
            }
        });
        boolean picture = hdr >= 0;
        ActivityPanelHost host = ActivityPanelHost.install(getApplicationContext(),
                (c, t) -> android.widget.Toast.makeText(c, t, android.widget.Toast.LENGTH_SHORT).show());
        X50Menu.AndroidSide side = new X50Menu.AndroidSide(getApplicationContext());
        Mt9681Features f = new Mt9681Features((Hal) fake, (HdmiHal) fake, null, picture ? (ProPictureHal) fake : null,
                picture ? (ColorHal) fake : null, null, null,
                (k, val) -> PROPS.put(k, val), model == null ? "G0111" : model, "1.3.38",
                Executors.newSingleThreadExecutor(), new Handler(Looper.getMainLooper())::post, side,
                MenuController.profile(getApplicationContext()).options(org.lumen.menu.FeatureId.EYE));
        menu = new MenuController(getApplicationContext(), f, null, host);
        side.menu = menu;
        new Handler(Looper.getMainLooper()).postDelayed(() -> menu.show(null), 700);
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

    @Override public void dump(String prefix, FileDescriptor fd, PrintWriter w, String[] args) {
        Runnable r = () -> {
            w.println("walk.hal on=" + eyeOn + " mode=" + eyeMode + " writes=" + writes
                    + " prop=" + PROPS.get("sys.lumen.eye") + " persist=" + PROPS.get("persist.sys.humandetect.enable")
                    + " hdr=" + hdr + " dv=" + dvMode + " pm=" + pictureMode);
            MenuState st = menu == null ? null : menu.state();
            Panel cur = menu == null ? null : menu.host().current();
            int depth = cur instanceof PagedPanel ? ((PagedPanel) cur).depth() : 0;
            Page page = cur instanceof PagedPanel ? ((PagedPanel) cur).currentPage() : null;
            w.println("walk.menu showing=" + (menu != null && menu.isShowing()) + " depth=" + depth
                    + " value=" + (st == null ? null : st.get(FeatureId.EYE))
                    + " picture=" + (st == null ? null : st.get(FeatureId.PICTURE_MODE))
                    + " signal=" + (st == null || st.signal() == null ? null : st.signal().token)
                    + " eyeoff=" + field(menu, "eyeOffShown") + " page=" + (page == null ? null : field(page, "title")));
            View root = (View) field(cur, "root");
            View focus = root == null ? null : root.findFocus();
            w.println("walk.focus " + describe(focus));
            if (page != null) {
                List<View> rows = page.rows();
                for (int i = 0; i < rows.size(); i++) w.println("walk.row i=" + i + " " + describe(rows.get(i)));
            }
            // the theme (theme_ui_test.py): the mode, the line under the clock, the theme button's name, the colour of the
            // All settings rail card against the theme's panel colour now
            Object qcard = cur == null ? null : field(cur, "card");
            Object clock = qcard == null ? null : field(qcard, "clock");
            Object all = cur == null ? null : field(cur, "all");
            Object themeTile = field(menu, "themeTile");
            w.println("walk.theme mode=" + org.lumen.ui.LumenTheme.mode(this) + " allpanel=" + hex(cardColor(field(all, "railCard")))
                    + " stylepanel=" + hex(staticField("org.lumen.projector.panel.QpdStyle", "PANEL"))
                    + " allmode=" + call(cur, "isAllMode") + " clock=" + String.valueOf(field(clock, "focusLine")).replace(' ', '_')
                    + " tile=" + String.valueOf(themeTile == null ? null : field(themeTile, "title")).replace(' ', '_'));
            Object cats = cur == null ? null : field(cur, "cats");
            if (cats instanceof List) {
                StringBuilder k = new StringBuilder();
                for (Object c : (List<?>) cats) k.append(k.length() == 0 ? "" : ",").append(field(c, "key"));
                w.println("walk.cats keys=" + k);
            }
            Object card = field(menu, "card");
            Object tiles = card == null ? null : field(card, "tiles");
            if (tiles instanceof Map) {
                for (Object t : ((Map<?, ?>) tiles).values()) {
                    if ("eye".equals(field(t, "key"))) w.println("walk.tile " + describe((View) t));
                    w.println("walk.tiles " + describe((View) t));
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else {
            java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
            new Handler(Looper.getMainLooper()).post(() -> { try { r.run(); } finally { l.countDown(); } });
            try { l.await(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        }
        w.flush();
    }

    /** The fill of a card's rounded background (QpdAll's rail card), null without one. */
    private static Object cardColor(Object card) {
        if (!(card instanceof View) || !(((View) card).getBackground() instanceof android.graphics.drawable.GradientDrawable)) return null;
        android.content.res.ColorStateList c = ((android.graphics.drawable.GradientDrawable) ((View) card).getBackground()).getColor();
        return c == null ? null : c.getDefaultColor();
    }

    private static String hex(Object o) { return o instanceof Integer ? Integer.toHexString((Integer) o) : String.valueOf(o); }

    private static Object staticField(String cls, String name) {
        try {
            Field f = Class.forName(cls).getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (Exception e) {
            return null;
        }
    }

    private static String describe(View v) {
        if (v == null) return "none";
        StringBuilder s = new StringBuilder("class=" + v.getClass().getSimpleName() + " visible=" + (v.getVisibility() == View.VISIBLE));
        Object on = call(v, "isRowEnabled");
        if (on != null) s.append(" enabled=").append(on);
        for (String n : new String[]{"key", "title", "value", "text", "index", "checked", "state", "focused"}) {
            Object o = "focused".equals(n) ? (Object) v.isFocused() : field(v, n);
            if (o == null) continue;
            s.append(' ').append(n).append('=').append(String.valueOf(o).replace('\n', ' '));
        }
        Object opts = field(v, "options");
        Object idx = field(v, "index");
        if (opts instanceof CharSequence[] && idx instanceof Integer) {
            CharSequence[] o = (CharSequence[]) opts;
            int i = (Integer) idx;
            s.append(" options=").append(String.join("|", o)).append(" shown=").append(i >= 0 && i < o.length ? o[i] : "");
        }
        return s.toString();
    }

    private static Object call(Object o, String name) {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(o);
            } catch (NoSuchMethodException ignored) {
                // the next class up
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private static Object field(Object o, String name) {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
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
}
