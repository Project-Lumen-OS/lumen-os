// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.app.DreamManager;
import android.os.PowerManager;

import java.awt.Color;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.lumen.testkit.AppTexts;

/** A projector app: prefs in memory, a fake package list, the module texts of one language. */
final class FakeContext extends Context {
    static { KeyApps.door = Runnable::run; }

    final Map<String, MemPrefs> prefs = new HashMap<>();
    final FakePm pm = new FakePm();
    final ContentResolver resolver = new ContentResolver();
    final List<Intent> started = new ArrayList<>();
    final List<Intent> broadcasts = new ArrayList<>();
    /** the app's assets: no device profile unless a test puts one (assets/lumen_menu/menu.json) */
    final android.content.res.AssetManager assets = new android.content.res.AssetManager();
    final PowerManager power = new PowerManager();
    final DreamManager dreams = new DreamManager();
    final android.hardware.input.InputManager input = new android.hardware.input.InputManager();
    /** two HDMI ports and a device behind the first, like an X50 */
    final android.media.tv.TvInputManager tv = new android.media.tv.TvInputManager();
    private final Map<Integer, String> texts = new HashMap<>();
    private final Map<Integer, File> drawables = new HashMap<>();
    /** every vector icon drawn, by file name (the render test checks which icon a row drew) */
    final List<String> drawn = new ArrayList<>();
    private final Resources res;

    FakeContext(File own, String locale) throws Exception {
        tv.inputs.add(new android.media.tv.TvInputInfo(android.media.tv.TvInputInfo.TYPE_HDMI, null));
        tv.inputs.add(new android.media.tv.TvInputInfo(android.media.tv.TvInputInfo.TYPE_HDMI, null));
        tv.inputs.add(new android.media.tv.TvInputInfo(android.media.tv.TvInputInfo.TYPE_HDMI, "hdmi1"));
        res = new Resources(new Configuration(Locale.forLanguageTag(locale.isEmpty() ? "en" : locale)));
        Map<String, String> byName = AppTexts.shown(locale, new File(System.getProperty("keys.shared")), own);
        for (Field f : org.lumen.projector.R.string.class.getFields()) {
            String t = byName.get(f.getName());
            if (t != null) texts.put(f.getInt(null), t);
        }
        for (Field f : org.lumen.projector.R.drawable.class.getFields()) {
            File icon = new File(own, "drawable/" + f.getName() + ".xml");
            drawables.put(f.getInt(null), icon.isFile() ? icon
                    : new File(System.getProperty("keys.icons"), f.getName() + ".xml"));
        }
    }

    @Override public SharedPreferences getSharedPreferences(String name, int mode) {
        return prefs.computeIfAbsent(name, k -> new MemPrefs());
    }

    @Override public PackageManager getPackageManager() { return pm; }

    @Override public String getPackageName() { return "org.lumen.projector"; }

    @Override public String getString(int id) {
        String t = texts.get(id);
        if (t == null) throw new IllegalStateException("no text for id " + id);
        return t;
    }

    @Override public Resources getResources() { return res; }

    /** The module's vector drawable of that id, drawn by VectorIcon (every call a new one, as mutate() gives). */
    @Override public Drawable getDrawable(int id) {
        File f = drawables.get(id);
        if (f == null) throw new IllegalStateException("no drawable for id " + id);
        try {
            return new VectorIcon(f) {
                @Override public void draw(Canvas c) {
                    drawn.add(name);
                    super.draw(c);
                }
            };
        } catch (Exception e) {
            throw new IllegalStateException(f + ": " + e, e);
        }
    }

    @Override @SuppressWarnings("unchecked") public <T> T getSystemService(Class<T> c) {
        if (c == PowerManager.class) return (T) power;
        if (c == DreamManager.class) return (T) dreams;
        if (c == android.hardware.input.InputManager.class) return (T) input;
        if (c == android.media.tv.TvInputManager.class) return (T) tv;
        return null;
    }

    @Override public ContentResolver getContentResolver() { return resolver; }

    @Override public void startActivity(Intent i) { started.add(i); }

    @Override public void sendBroadcast(Intent i) { broadcasts.add(i); }

    @Override public android.content.res.AssetManager getAssets() { return assets; }

    Intent last() { return started.isEmpty() ? null : started.get(started.size() - 1); }
}

/** SharedPreferences in memory: what a restart keeps is what this map keeps. */
final class MemPrefs implements SharedPreferences {
    final Map<String, Object> map = new LinkedHashMap<>();
    /** The disk takes nothing: a restart keeps none of it. */
    boolean refuses;

    @Override public String getString(String k, String d) { Object v = map.get(k); return v instanceof String ? (String) v : d; }

    @Override public boolean getBoolean(String k, boolean d) { Object v = map.get(k); return v instanceof Boolean ? (Boolean) v : d; }

    @Override public Editor edit() {
        Map<String, Object> pending = new LinkedHashMap<>();
        List<String> removed = new ArrayList<>();
        return new Editor() {
            @Override public Editor putString(String k, String v) { pending.put(k, v); removed.remove(k); return this; }

            @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); removed.remove(k); return this; }

            @Override public Editor remove(String k) { removed.add(k); pending.remove(k); return this; }

            @Override public void apply() { commit(); }

            @Override public boolean commit() {
                if (refuses) return false;
                for (String k : removed) map.remove(k);
                map.putAll(pending);
                return true;
            }
        };
    }
}

/** Installed apps: package -> (label, TV app?, phone launcher?); a home app; icons drawn as coloured tiles. */
final class FakePm extends PackageManager {
    static final class App {
        final String label;
        final boolean leanback, launcher;
        final int color;

        App(String label, boolean leanback, boolean launcher, int color) {
            this.label = label;
            this.leanback = leanback;
            this.launcher = launcher;
            this.color = color;
        }
    }

    final Map<String, App> apps = new LinkedHashMap<>();
    String home = "org.lumen.home";
    /** intent actions an activity of the app answers (resolveActivity) */
    final java.util.Set<String> activityActions = new java.util.HashSet<>();

    void add(String pkg, String label, boolean leanback, boolean launcher, int color) {
        apps.put(pkg, new App(label, leanback, launcher, color));
    }

    @Override public List<ResolveInfo> queryIntentActivities(Intent i, int flags) {
        List<ResolveInfo> out = new ArrayList<>();
        for (Map.Entry<String, App> e : apps.entrySet()) {
            boolean tv = i.categories.contains(Intent.CATEGORY_LEANBACK_LAUNCHER);
            if (tv ? e.getValue().leanback : e.getValue().launcher) out.add(info(e.getKey()));
        }
        return out;
    }

    private ResolveInfo info(String pkg) {
        ResolveInfo r = new ResolveInfo();
        r.activityInfo = new ActivityInfo();
        r.activityInfo.packageName = pkg;
        r.activityInfo.label = apps.containsKey(pkg) ? apps.get(pkg).label : null;
        return r;
    }

    @Override public ActivityInfo getActivityInfo(ComponentName c, int flags) throws NameNotFoundException {
        if (!apps.containsKey(c.getPackageName())) throw new NameNotFoundException(c.getPackageName());
        return info(c.getPackageName()).activityInfo;
    }

    @Override public Intent getLeanbackLaunchIntentForPackage(String pkg) {
        App a = apps.get(pkg);
        return a != null && a.leanback ? new Intent(Intent.ACTION_MAIN).setClassName(pkg, pkg + ".Main").addCategory("tv") : null;
    }

    @Override public Intent getLaunchIntentForPackage(String pkg) {
        App a = apps.get(pkg);
        return a != null && a.launcher ? new Intent(Intent.ACTION_MAIN).setClassName(pkg, pkg + ".Main").addCategory("phone") : null;
    }

    @Override public ApplicationInfo getApplicationInfo(String pkg, int flags) throws NameNotFoundException {
        if (!apps.containsKey(pkg)) throw new NameNotFoundException(pkg);
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = pkg;
        return ai;
    }

    @Override public CharSequence getApplicationLabel(ApplicationInfo ai) { return apps.get(ai.packageName).label; }

    @Override public Drawable getApplicationIcon(String pkg) throws NameNotFoundException {
        App a = apps.get(pkg);
        if (a == null) throw new NameNotFoundException(pkg);
        return new Tile(a.color, a.label.substring(0, 1));
    }

    @Override public ResolveInfo resolveActivity(Intent i, int flags) {
        if (i.action != null && activityActions.contains(i.action)) return info(i.pkg);
        return i.categories.contains(Intent.CATEGORY_HOME) && home != null ? info(home) : null;
    }

    /** An app icon for the renders: a rounded tile with the first letter. */
    static final class Tile extends Drawable {
        final int color;
        final String letter;

        Tile(int color, String letter) {
            this.color = color;
            this.letter = letter;
        }

        @Override public void draw(Canvas c) {
            java.awt.Graphics2D g = c.graphics();
            int w = right - left, h = bottom - top;
            g.setColor(new Color(color, true));
            g.fillRoundRect(left, top, w, h, w / 3, h / 3);
            android.graphics.Paint p = new android.graphics.Paint();
            p.setColor(0xFFFFFFFF);
            p.setTextSize(h / 2f);
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            c.drawText(letter, left + (w - p.measureText(letter)) / 2, top + h * 0.68f, p);
        }
    }
}
