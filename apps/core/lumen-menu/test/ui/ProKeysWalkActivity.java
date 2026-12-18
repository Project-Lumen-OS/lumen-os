// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.walk;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.remote.keys.KeyApp;
import org.lumen.remote.keys.KeyBind;
import org.lumen.remote.keys.KeyBinds;

import java.io.FileDescriptor;
import java.io.InputStream;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Test harness of the remote keys given a professional picture setting (test/ui/prokeys_walk.py), built only into a
 * test APK by test/ui/build.sh (WALK=ProKeysWalkActivity) from a model's real assembled app, never into the image. The
 * menu is the real MenuController over a stand-in adapter that keeps the values set; lumen-menu ProKeys is installed as
 * the projector app installs it, its keys reach KeyBind.onGlobalKey as the app's key receiver passes a global key on
 * (broadcast org.lumen.menu.walk.GLOBAL_KEY --ei code N). Settings.Global: lumen_walk_hide / lumen_walk_grey /
 * lumen_walk_lock list features the adapter hides, greys or locks now (a stock lock); lumen_walk_look picks the bar's
 * look (BAR, PILL). The picture behind is assets/walk_bg.jpg (a film frame) when the tree has it.
 * Settings.Global lumen_walk_pages: family (Z9X, HB: ProjectorMenu, the gmpf ProPicture page) or play6
 * (Play6Menu) takes the app's own menu, with the model's own professional page, over {@link WalkHal}, a
 * stand-in of the vendor HAL that answers every read and records every write (lumen_walk_hal_down=1: it answers
 * nothing, as a HAL that is not up); unset: the profile's page over the stand-in adapter (the X50 family).
 * {@code dumpsys activity <pkg>/org.lumen.menu.walk.ProKeysWalkActivity} prints the bar, the actions, the values set.
 */
public class ProKeysWalkActivity extends Activity {
    private static final Map<String, String> VALUES = new TreeMap<>();
    private static final List<String> SETS = new ArrayList<>();
    private static final List<String> NOTES = new ArrayList<>();
    private MenuController menu;
    private MenuProfile profile;
    private Object proKeys;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ImageView bg = new ImageView(this);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bg.setBackgroundColor(0xFF202428);
        try (InputStream in = getAssets().open("walk_bg.jpg")) {
            bg.setImageBitmap(BitmapFactory.decodeStream(in));
        } catch (Exception ignored) {
            // no film frame in this tree: the plain colour
        }
        setContentView(bg);
        bg.setFocusable(true);
        Context app = getApplicationContext();
        profile = MenuProfile.parse(asset(MenuController.PROFILE_ASSET));
        ProjectorFeatures dev = (ProjectorFeatures) Proxy.newProxyInstance(getClassLoader(),
                new Class<?>[]{ProjectorFeatures.class}, (p, m, a) -> {
                    switch (m.getName()) {
                        case "implemented": return EnumSet.allOf(FeatureId.class);
                        case "ready": case "available": case "setupDone": return true;
                        case "read": ((Consumer<MenuState>) a[0]).accept(state()); return null;
                        case "set": case "setConfirmed":
                            VALUES.put(((FeatureId) a[0]).id, (String) a[1]);
                            SETS.add(((FeatureId) a[0]).id + "=" + a[1]);
                            ((Consumer<ProjectorFeatures.Result>) a[2]).accept(ProjectorFeatures.Result.done(state())); return null;
                        case "run": case "runConfirmed":
                            ((Consumer<ProjectorFeatures.Result>) a[1]).accept(ProjectorFeatures.Result.done(state())); return null;
                        case "readFormat": ((Consumer<Object>) a[0]).accept(null); return null;
                        case "locked":
                            if (!global("lumen_walk_lock").contains(((FeatureId) a[0]).id)) return null;
                            NOTES.add(((FeatureId) a[0]).id);
                            return ProjectorFeatures.Note.text("locked by the stand-in (a stock lock)", false);
                        case "open": return false;
                        case "hashCode": return 1;
                        case "equals": return p == a[0];
                        case "toString": return "pro keys walk adapter";
                        default: return null;
                    }
                });
        menu = build(app, dev, Settings.Global.getString(getContentResolver(), "lumen_walk_pages"));
        installProKeys(app);
        IntentFilter f = new IntentFilter();
        f.addAction("org.lumen.menu.walk.GLOBAL_KEY");
        f.addAction("org.lumen.menu.walk.BIND");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                int code = i.getIntExtra("code", 0);
                if ("org.lumen.menu.walk.BIND".equals(i.getAction())) {
                    KeyBinds.of(c).set(code, i.getStringExtra("value"));
                    return;
                }
                look();
                WalkHal.down = "1".equals(Settings.Global.getString(c.getContentResolver(), "lumen_walk_hal_down"));
                long t = SystemClock.uptimeMillis();          // a short press, as the app's key receiver gets it
                KeyBind.onGlobalKey(c, new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0), true);
                KeyBind.onGlobalKey(c, new KeyEvent(t, t + 80, KeyEvent.ACTION_UP, code, 0), true);
            }
        }, f, Context.RECEIVER_EXPORTED);
    }

    /**
     * The menu as the model's app builds it: the profile's page over the stand-in adapter in an ActivityPanelHost (the
     * X50 family), or the app's own menu (ProjectorMenu.get, Play6Menu.get: its adapter, device pages and window host)
     * over {@link WalkHal}.
     */
    private MenuController build(Context app, ProjectorFeatures dev, String pages) {
        try {
            if ("family".equals(pages) || "play6".equals(pages)) {
                // the app's own menu (adapter, device pages, window host), as ProjectorMenu.get / Play6Menu.get build it
                if ("family".equals(pages)) WalkHal.family(app);
                else WalkHal.play6(app);
                Method get = Class.forName("family".equals(pages) ? "org.lumen.projector.panel.ProjectorMenu"
                        : "org.lumen.projector.panel.Play6Menu").getDeclaredMethod("get", Context.class);
                get.setAccessible(true);
                return (MenuController) get.invoke(null, app);
            }
        } catch (Exception e) {
            throw new IllegalStateException("device pages " + pages, e);
        }
        ActivityPanelHost host = ActivityPanelHost.install(app,
                (c, t) -> android.widget.Toast.makeText(c, t, android.widget.Toast.LENGTH_SHORT).show());
        return new MenuController(app, dev, null, host);
    }

    /** The look of the next bar (the maintainer's two variants): Settings.Global lumen_walk_look, BAR or PILL. */
    private void look() {
        String look = Settings.Global.getString(getContentResolver(), "lumen_walk_look");
        if (look == null || look.isEmpty()) return;
        try {
            Class<?> bar = Class.forName("org.lumen.projector.panel.ProBar");
            Class<?> looks = Class.forName("org.lumen.projector.panel.ProBar$Look");
            Field lf = bar.getDeclaredField("look");
            lf.setAccessible(true);
            for (Object o : looks.getEnumConstants()) if (o.toString().equals(look)) lf.set(null, o);
        } catch (Exception e) {
            throw new IllegalStateException("ProBar.look", e);
        }
    }

    /** lumen-menu ProKeys.install(app, c -> menu), as the projector app does at its start (package-private: reflection). */
    private void installProKeys(Context app) {
        try {
            Class<?> pk = Class.forName("org.lumen.projector.panel.ProKeys");
            Class<?> menus = Class.forName("org.lumen.projector.panel.ProKeys$Menus");
            Object m = Proxy.newProxyInstance(menus.getClassLoader(), new Class<?>[]{menus},
                    (p, meth, a) -> "get".equals(meth.getName()) ? menu : null);
            Method inst = pk.getDeclaredMethod("install", Context.class, menus);
            inst.setAccessible(true);
            inst.invoke(null, app, m);
        } catch (Exception e) {
            throw new IllegalStateException("ProKeys.install", e);
        }
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "{}";
        }
    }

    private Set<String> global(String key) {
        String v = Settings.Global.getString(getContentResolver(), key);
        return v == null || v.trim().isEmpty() ? new HashSet<>() : new HashSet<>(Arrays.asList(v.trim().split(",")));
    }

    /** What the stand-in projector reads now: the values set so far, the rest at its start value. */
    private MenuState state() {
        MenuState.Builder s = MenuState.builder();
        Set<String> hide = global("lumen_walk_hide"), grey = global("lumen_walk_grey");
        for (FeatureId f : FeatureId.values()) {
            if (f.parent != null || !profile.has(f)) continue;
            if (f == FeatureId.PICTURE_PQ) {
                for (String item : profile.items(f)) {
                    FeatureId id = FeatureId.pq(item);
                    number(s, id, 50);
                    if (grey.contains(id.id)) s.disable(id);
                    if (hide.contains(id.id)) s.hide(id);
                }
                continue;
            }
            if (f.kind == FeatureKind.SLIDER) {
                number(s, f, (profile.number(f, "min", 0) + profile.number(f, "max", 100)) / 2);
            } else if (f.kind == FeatureKind.CHOICE) {
                List<String> o = profile.options(f);
                String v = VALUES.get(f.id);
                s.put(f, v != null ? v : o.isEmpty() ? null : o.get(0));
            } else if (f.kind == FeatureKind.TOGGLE) {
                String v = VALUES.get(f.id);
                s.put(f, v != null ? v : "off");
            }
            if (grey.contains(f.id)) s.disable(f);
            if (hide.contains(f.id)) s.hide(f);
        }
        for (FeatureId f : FeatureId.values()) {             // the rows of the pages (white balance, dynamic black page)
            if (f.parent != null || profile.has(f) || f.kind != FeatureKind.TOGGLE && f.kind != FeatureKind.SLIDER) continue;
            if (f.kind == FeatureKind.TOGGLE) s.put(f, VALUES.getOrDefault(f.id, "off"));
            else number(s, f, 0);
        }
        return s.build();
    }

    private static void number(MenuState.Builder s, FeatureId f, int start) {
        String v = VALUES.get(f.id);
        s.number(f, v != null ? Integer.valueOf(v) : start);
    }

    @Override public void dump(String prefix, FileDescriptor fd, PrintWriter w, String[] args) {
        Runnable r = () -> {
            try {
                dumpNow(w);
            } catch (Throwable t) {
                w.println("walk.error " + t);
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

    private void dumpNow(PrintWriter w) throws Exception {
        Panel cur = menu == null ? null : menu.host().current();
        w.println("walk.panel " + (cur == null ? null : cur.getClass().getSimpleName()) + " showing=" + (menu != null && menu.isShowing()));
        Object page = cur == null ? null : call(cur, "currentPage");
        w.println("walk.page " + (page == null ? null : call(page, "getTitle")));
        Object keys = call(menu, "proKeys");
        Object bar = keys == null ? null : call(keys, "bar");
        w.println("walk.bar " + (bar == null ? "none" : "key=" + field(bar, "key") + " look=" + call(bar, "look")
                + " text=" + call(bar, "shownText")));
        List<String> items = new ArrayList<>();
        if (keys != null) for (Object i : (List<?>) call(keys, "items")) items.add(field(i, "key") + ":" + field(i, "kind"));
        w.println("walk.items " + String.join(" ", items));
        List<String> shown = new ArrayList<>();                 // the rows open now (after the last read): key:row class
        if (keys != null) for (Object i : (List<?>) call(keys, "items")) {
            View row = (View) field(i, "row");
            if (row.getVisibility() == View.VISIBLE && Boolean.TRUE.equals(call(row, "isRowEnabled"))) {
                shown.add(field(i, "key") + ":" + row.getClass().getSimpleName());
            }
        }
        w.println("walk.shown " + String.join(" ", shown));
        Object pro = call(menu, "proPage");
        w.println("walk.protitle " + (pro == null ? null : call(pro, "getTitle")));
        List<String> acts = new ArrayList<>();
        Method av = Class.forName("org.lumen.remote.keys.KeyActions").getDeclaredMethod("available", Context.class);
        av.setAccessible(true);
        for (Object a : (List<?>) av.invoke(null, getApplicationContext())) {
            KeyApp k = (KeyApp) a;
            acts.add(field(k, "pkg") + "~" + field(k, "label"));
        }
        w.println("walk.actions " + String.join(" | ", acts));
        w.println("walk.sets " + SETS);
        w.println("walk.locked " + NOTES);
        w.println("walk.values " + VALUES);
        synchronized (WalkHal.WRITES) {
            w.println("walk.writes " + WalkHal.WRITES.size() + " " + String.join(" | ", WalkHal.WRITES));
        }
    }

    private static Object call(Object o, String name, Object... args) throws Exception {
        if (o == null) return null;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                    m.setAccessible(true);
                    return m.invoke(o, args);
                }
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

    /**
     * A stand-in of the vendor HAL for the device pages (never a projector): the gmpf clients' wire (lumen-gmpf GmpfWire)
     * is swapped for one that answers every read with a plain value (Settings.Global lumen_walk_hal "code=value,..."
     * for an int read, else true, 0, zero arrays) and records every write (a call that is not a get or is: its HalCodes
     * name or the AIDL method, and the arguments), and the family's HAL front says it is connected.
     */
    static final class WalkHal {
        static final List<String> WRITES = Collections.synchronizedList(new ArrayList<>());
        static volatile boolean down;
        /** "IGmpf 666" (the HIDL wire's name of a call) -> its HalCodes name, GMPF_GET_PICTURE_MODE. */
        private static final Map<String, String> CODES = new TreeMap<>();
        private static final Map<Integer, Integer> VALUES = new TreeMap<>();

        /** The HalCodes names of the app (HIDL) and the int answers the walk asks for (lumen_walk_hal). */
        private static void prepare(Context app) throws Exception {
            try {
                for (Field f : Class.forName("org.lumen.projector.hal.HalCodes").getDeclaredFields()) {
                    if (f.getType() != int.class || !f.getName().startsWith("GMPF")) continue;
                    f.setAccessible(true);
                    CODES.put((f.getName().startsWith("GMPF2_") ? "IGmpf2 " : "IGmpf ") + f.getInt(null), f.getName());
                }
            } catch (ClassNotFoundException none) {
                // no HIDL codes table: the AIDL wire names the method itself
            }
            String v = Settings.Global.getString(app.getContentResolver(), "lumen_walk_hal");
            if (v != null) for (String kv : v.split(",")) {
                String[] p = kv.trim().split("=");
                if (p.length == 2) VALUES.put(Integer.valueOf(p[0]), Integer.valueOf(p[1]));
            }
        }

        /** A get or is call: HalCodes GMPF_GET_* / GMPF_IS_* (HIDL), or an AIDL method named get* / is* (any case). */
        private static boolean read(String what) {
            String c = CODES.get(what);
            if (c != null) {
                String verb = c.split("_")[1];
                return verb.equals("GET") || verb.equals("IS");
            }
            String m = what.substring(what.lastIndexOf(' ') + 1).toLowerCase(java.util.Locale.ROOT);
            return m.startsWith("get") || m.startsWith("is");
        }

        private WalkHal() {}

        /** Z9X, HB: HalController.get(app) connected, both clients over the stand-in wire. */
        static void family(Context app) throws Exception {
            prepare(app);
            Class<?> hc = Class.forName("org.lumen.projector.HalController");
            Method get = hc.getDeclaredMethod("get", Context.class);
            get.setAccessible(true);
            Object c = get.invoke(null, app);
            set(c, "connected", true);
            swap(get(c, "client"));
            swap(get(c, "client2"));
        }

        /** Play 6: the static Hal front connected with its gate open, on a Play 6, both clients over the stand-in. */
        static void play6(Context app) throws Exception {
            prepare(app);
            Class<?> h = Class.forName("org.lumen.projector.Hal");
            swap(get(h, "GMPF"));
            swap(get(h, "GMPF2"));
            set(h, "sApp", app);
            set(h, "sConnected", true);
            set(h, "sGateOpen", true);
            set(Class.forName("org.lumen.projector.Device"), "sPlay6", Boolean.TRUE);
        }

        private static void swap(Object client) throws Exception {
            Class<?> wi = Class.forName("org.lumen.hal.gmpf.GmpfWire");
            for (Class<?> c = client.getClass(); c != null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() != wi) continue;
                    f.setAccessible(true);
                    f.set(client, wire(wi, f.get(client)));
                    return;
                }
            }
            throw new IllegalStateException("no gmpf wire in " + client.getClass());
        }

        private static Object wire(Class<?> wi, Object real) {
            return Proxy.newProxyInstance(wi.getClassLoader(), new Class<?>[]{wi}, (p, m, a) -> {
                String n = m.getName();
                switch (n) {
                    case "code": case "name": return m.invoke(real, a);
                    case "connected": return true;
                    case "hashCode": return System.identityHashCode(p);
                    case "equals": return p == a[0];
                    case "toString": return "walk HAL";
                    default: break;
                }
                if (a == null || a.length == 0) return null;                  // ready(), drop()
                if (down) throw new android.os.RemoteException("walk: the HAL does not answer");
                String what = String.valueOf(wi.getMethod("name", Object.class).invoke(real, a[0]));
                if (!read(what)) {
                    WRITES.add(CODES.getOrDefault(what, what).replace(" ", "_")
                            + Arrays.toString(Arrays.copyOfRange(a, 1, a.length)).replace(" ", ""));
                }
                Integer v = VALUES.get((Integer) wi.getMethod("code", Object.class).invoke(real, a[0]));
                Class<?> r = m.getReturnType();
                if (r == boolean.class) return v == null || v != 0;
                if (r == int.class) return v == null ? 0 : v;
                if (r == byte.class) return (byte) (v == null ? 0 : v);
                if (r == float.class) return 0f;
                if (r == int[].class) return new int[size(n, a)];
                if (r == float[].class) return new float[size(n, a)];
                return null;
            });
        }

        /** The length a struct read asks for (its count argument). */
        private static int size(String n, Object[] a) {
            int i = n.equals("i32BoolStruct") || n.equals("i32RetObject") ? 2 : n.equals("i32I32BoolBytes") ? 3 : 1;
            return i < a.length && a[i] instanceof Integer ? (Integer) a[i] : 8;
        }

        private static Object get(Object o, String name) throws Exception {
            Class<?> c = o instanceof Class ? (Class<?>) o : o.getClass();
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o instanceof Class ? null : o);
        }

        private static void set(Object o, String name, Object v) throws Exception {
            Class<?> c = o instanceof Class ? (Class<?>) o : o.getClass();
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            f.set(o instanceof Class ? null : o, v);
        }
    }
}
