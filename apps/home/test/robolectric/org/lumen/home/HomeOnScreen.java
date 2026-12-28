// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.media.tv.TvContract;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.lumen.home.data.HomeData;
import org.lumen.home.data.SnapshotFile;
import org.lumen.home.data.TvpSource;
import org.lumen.home.model.Lanes;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.home.ui.CalmView;
import org.lumen.home.ui.StatusView;
import org.lumen.home.ui.TileView;
import org.lumen.home.weather.Weather;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.ui.KeySound;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

/**
 * Lumen Home on a projector that the test furnishes, with a remote in front of it: apps, what was watched, films to watch, an update, three
 * HDMI ports. What each key changes on the screen, starts and sounds like is written down as {@link HomeActivity#dump} tells it.
 */
final class HomeOnScreen {
    static final String KINO = "top.rootu.lampa", APP = "org.test.app";
    /** Home's own long press is 600 ms, a reload comes 400 ms after what asks for it. */
    private static final long HOLD = 700, AFTER_A_KEY = 1_000, STEP = 100;

    final App app = (App) RuntimeEnvironment.getApplication();
    private final StringBuilder walk = new StringBuilder();
    private final Map<String, String> shown = new LinkedHashMap<>();
    ActivityController<HomeActivity> home;
    /** Nothing here leaves this computer. */
    private final AskedHosts net = new AskedHosts();

    HomeOnScreen() throws Exception {
        NamedResources.use(R.class);
        File tree = new File(System.getProperty("lumen.root"));
        Map<String, String> texts = AppTexts.names(AppTexts.shown("", new File(tree, "apps/core/lumen-common-strings/res"), new File(tree, "apps/home/res")));
        NamedResources.texts(texts);
        Tv.NEXT.clear();
        Tv.PICKS.clear();
        Tv.keeps = false;
        Updater.state = "";
        ReflectionHelpers.setStaticField(ProjectorBridge.class, "sDevice", null);
        Clicks.HEARD.clear();
        assets();
        shadowOf(app).grantPermissions(TvpSource.PERM_ALL);
        Robolectric.setupContentProvider(Tv.class, TvContract.AUTHORITY);
        Robolectric.setupContentProvider(Updater.class, "org.lumen.updater");
        FakePorts.install(app);
        projector();
        app.prefs().putStr(Prefs.K_CITY, "{\"name\":\"Kazan\",\"lat\":55.79,\"lon\":49.12,\"cc\":\"RU\"}");
        app.getSharedPreferences(Weather.FILE, Context.MODE_PRIVATE).edit().putString("fc", "{\"current\":{\"temperature_2m\":4,\"weather_code\":3}}")
                .putString("fc_units", "c").putLong("fc_time", System.currentTimeMillis()).putString("place_key", "Kazan|55.79|49.12").commit();
    }

    /** Home's own assets: the looks and the table of the apps that play a title. */
    private void assets() throws Exception {
        Path from = Path.of(System.getProperty("lumen.root"), "apps/home/assets");
        File zip = File.createTempFile("home", ".zip", app.getCacheDir());
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip)); Stream<Path> all = Files.walk(from)) {
            for (Path p : (Iterable<Path>) all.filter(Files::isRegularFile).sorted()::iterator) {
                z.putNextEntry(new ZipEntry("assets/" + from.relativize(p)));
                Files.copy(p, z);
                z.closeEntry();
            }
        }
        app.getAssets().addAssetPath(zip.getPath());
    }

    // ------------------------------------------------------------------ what is there

    /** The projector app, which opens its menu for Home. */
    private void projector() {
        ActivityInfo i = component("org.lumen.projector", "org.lumen.projector.Door", "Projector", true);
        shadowOf(app.getPackageManager()).addOrUpdateReceiver(i);
        try {
            shadowOf(app.getPackageManager()).addIntentFilterForReceiver(new ComponentName(i.packageName, i.name),
                    new IntentFilter("org.lumen.projector.action.SHOW_PANEL"));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static ActivityInfo component(String pkg, String name, String label, boolean system) {
        ActivityInfo i = new ActivityInfo();
        i.packageName = pkg;
        i.name = name;
        i.nonLocalizedLabel = label;
        i.exported = true;
        i.enabled = true;
        i.applicationInfo = new ApplicationInfo();
        i.applicationInfo.packageName = pkg;
        i.applicationInfo.nonLocalizedLabel = label;
        i.applicationInfo.enabled = true;
        i.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED | (system ? ApplicationInfo.FLAG_SYSTEM : 0);
        return i;
    }

    HomeOnScreen install(String pkg, String label, boolean system) {
        ActivityInfo i = component(pkg, pkg + ".Main", label, system);
        PackageInfo p = new PackageInfo();
        p.packageName = pkg;
        p.applicationInfo = i.applicationInfo;
        ShadowPackageManager pm = shadowOf(app.getPackageManager());
        pm.installPackage(p);
        pm.addOrUpdateActivity(i);
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        try {
            pm.addIntentFilterForActivity(new ComponentName(pkg, i.name), f);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return this;
    }

    /** {@code n} apps of the user, App 01 and so on, and one of the system. */
    HomeOnScreen apps(int n) {
        for (int i = 1; i <= n; i++) install(APP + (i < 10 ? "0" : "") + i, "App " + (i < 10 ? "0" : "") + i, i == 2);
        return this;
    }

    /** {@code n} series that somebody has begun to watch in the first app. */
    HomeOnScreen watching(int n) {
        for (int i = 1; i <= n; i++) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put(TvContract.PreviewPrograms._ID, (long) i);
            p.put(TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME, APP + "01");
            p.put(TvContract.PreviewPrograms.COLUMN_TITLE, "Series " + i);
            p.put(TvContract.PreviewPrograms.COLUMN_SEASON_DISPLAY_NUMBER, "1");
            p.put(TvContract.PreviewPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, Integer.toString(i));
            p.put(TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION, "What happens in series " + i);
            p.put(TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS, 3_000_000L);
            p.put(TvContract.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, 600_000L * i);
            p.put(TvContract.PreviewPrograms.COLUMN_BROWSABLE, 1);
            p.put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE);
            p.put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, System.currentTimeMillis() - i * 60_000L);
            Tv.NEXT.add(p);
        }
        return this;
    }

    /** App {@code app} recommends {@code n} videos, and one that leads nowhere. */
    HomeOnScreen recommends(String app, int n) {
        for (int i = 0; i <= n; i++) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put(TvContract.PreviewPrograms._ID, 100L * Integer.parseInt(app) + i);
            p.put(TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME, APP + app);
            p.put(TvContract.PreviewPrograms.COLUMN_TITLE, "Pick " + i + " of " + app);
            p.put(TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION, "What pick " + i + " is about");
            if (i > 0) p.put(TvContract.PreviewPrograms.COLUMN_INTENT_URI, "intent:pick:" + i + "#Intent;action=android.intent.action.VIEW;component=" + APP + app + "/.Main;end");
            p.put(TvContract.PreviewPrograms.COLUMN_BROWSABLE, 1);
            Tv.PICKS.add(p);
        }
        return this;
    }

    /** An app that plays films, and {@code n} of them to choose from. */
    HomeOnScreen films(int n) throws Exception {
        install(KINO, "Kino", false);
        StringBuilder items = new StringBuilder();
        for (int i = 1; i <= n; i++) {
            items.append(i == 1 ? "" : ",").append("{\"id\":").append(i).append(",\"type\":\"").append(i % 2 == 0 ? "tv" : "movie").append("\",\"title\":\"Film ").append(i)
                    .append("\",\"date\":\"2020-01-0").append(i).append("\",\"year\":\"2020\",\"overview\":\"What film ").append(i).append(" is about\",\"backdrop\":\"/f").append(i)
                    .append(".jpg\",\"vote\":\"7.").append(i).append("\",\"genres\":[\"Drama\",\"Comedy\"],\"runtime\":95,\"cert\":\"16+\",\"home\":\"2020-06-01\",\"anyProv\":true,\"prov\":[],\"provNames\":[],\"det\":true}");
        }
        Files.write(new File(app.getFilesDir(), "trending.json").toPath(), ("{\"time\":0,\"items\":[" + items + "]}").getBytes(StandardCharsets.UTF_8));
        return this;
    }

    HomeOnScreen update(String state, String version) {
        Updater.state = state;
        Updater.version = version;
        return this;
    }

    /** The projector has a battery of its own, and its app says how full it is. */
    HomeOnScreen battery(int level, boolean adapter) {
        Battery.level = level;
        Battery.adapter = adapter;
        if (app.getPackageManager().resolveContentProvider(ProjectorBridge.DEVICE_AUTHORITY, 0) == null) {
            ProviderInfo p = new ProviderInfo();
            p.authority = ProjectorBridge.DEVICE_AUTHORITY;
            p.name = Battery.class.getName();
            p.packageName = "org.lumen.projector";
            p.applicationInfo = component("org.lumen.projector", p.name, "Projector", true).applicationInfo;
            shadowOf(app.getPackageManager()).addOrUpdateProvider(p);
            Robolectric.setupContentProvider(Battery.class, ProjectorBridge.DEVICE_AUTHORITY);
        }
        app.getContentResolver().notifyChange(ProjectorBridge.DEVICE_BATTERY_URI, null);
        return this;
    }

    /** Android tells everybody {@code action}, about {@code data}. */
    HomeOnScreen send(String action, String data) {
        app.sendBroadcast(new Intent(action).setData(data == null ? null : Uri.parse(data)));
        AppProcess.settle();
        shadowOf(app).clearBroadcastIntents();
        return this;
    }

    /** The network that the projector uses from now on, which reaches the internet. */
    HomeOnScreen network(int... transports) {
        ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
        NetworkCapabilities c = ShadowNetworkCapabilities.newInstance();
        for (int t : transports) shadowOf(c).addTransportType(t);
        shadowOf(c).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        shadowOf(cm).setNetworkCapabilities(cm.getActiveNetwork(), c);
        for (ConnectivityManager.NetworkCallback b : shadowOf(cm).getNetworkCallbacks()) b.onAvailable(cm.getActiveNetwork());
        return this;
    }

    // ------------------------------------------------------------------ the remote

    HomeOnScreen open() {
        home = Robolectric.buildActivity(HomeActivity.class);
        screen().setTheme(android.R.style.Theme_Material_NoActionBar_Fullscreen);     // the whole screen, as in Home's manifest
        home.setup();
        pass(AFTER_A_KEY);
        note("start");
        return this;
    }

    HomeActivity screen() { return home.get(); }

    /**
     * Keys by their names, "hold" is a held OK. "home" is the home key, "away" another app that is opened and left again, "wait" ten seconds in
     * which nobody does anything. A word that begins with @ is an item of the side panel: the focus goes there and OK is pressed.
     */
    HomeOnScreen press(String keys) {
        for (String k : keys.trim().split("\\s+")) {
            if (k.startsWith("@")) pick(k.substring(1));
            else one(k);
            pass(k.equals("wait") ? 10_000 : AFTER_A_KEY);
            note(k);
        }
        return this;
    }

    private void one(String k) {
        switch (k) {
            case "up": key(KeyEvent.KEYCODE_DPAD_UP, 0); break;
            case "down": key(KeyEvent.KEYCODE_DPAD_DOWN, 0); break;
            case "left": key(KeyEvent.KEYCODE_DPAD_LEFT, 0); break;
            case "right": key(KeyEvent.KEYCODE_DPAD_RIGHT, 0); break;
            case "ok": key(KeyEvent.KEYCODE_DPAD_CENTER, 0); break;
            case "hold": key(KeyEvent.KEYCODE_DPAD_CENTER, HOLD); break;
            case "back": key(KeyEvent.KEYCODE_BACK, 0); break;
            case "menu": key(KeyEvent.KEYCODE_MENU, 0); break;
            case "source": key(KeyEvent.KEYCODE_TV_INPUT, 0); break;
            case "home": home.newIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); break;
            case "away": home.pause().stop().restart().resume(); break;
            case "wait": break;
            default: throw new IllegalArgumentException(k);
        }
    }

    void key(int code, long held) {
        long down = SystemClock.uptimeMillis();
        send(code, KeyEvent.ACTION_DOWN, down, 0);
        if (held > 0) {
            pass(held);
            send(code, KeyEvent.ACTION_DOWN, down, 1);
        }
        send(code, KeyEvent.ACTION_UP, down, 0);
    }

    boolean send(int code, int action, long down, int repeat) {
        return screen().dispatchKeyEvent(new KeyEvent(down, SystemClock.uptimeMillis(), action, code, repeat));
    }

    /** The focus of the side panel goes to the item with this tag, and OK. */
    private void pick(String tag) {
        for (int i = 0; i < 60; i++) {
            Map<String, String> now = dump();
            int there = item(now, tag);
            if (there < 0) break;
            int here = Integer.parseInt(now.get("lumen.panel.page").replaceAll(".*focus=(-?\\d+).*", "$1"));
            if (there == here) {
                key(KeyEvent.KEYCODE_DPAD_CENTER, 0);
                return;
            }
            key(there > here ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP, 0);
        }
        throw new AssertionError("no way to " + tag + " after\n" + walk);
    }

    /** The place of the item with this tag, -1 when the panel has none. */
    private static int item(Map<String, String> now, String tag) {
        for (int i = 0; now.containsKey("lumen.item " + i); i++) if (now.get("lumen.item " + i).startsWith("tag=" + tag + " ")) return i;
        return -1;
    }

    /** What the next start has to show at once. */
    HomeData saved() { return new SnapshotFile(app).read(); }

    // ------------------------------------------------------------------ time

    /** {@code ms} go by, and what waits for them is done. */
    void pass(long ms) {
        quiet();
        for (long t = 0; t < ms; t += STEP) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP));
            quiet();
        }
    }

    /** Until none of Home's threads has anything left to do. */
    private void quiet() {
        for (int i = 0; i < 3; i++) {
            lane(Lanes.LOAD);
            lane(Lanes.NET);
            pictures();
            AppProcess.settle();
        }
    }

    private void lane(String name) {
        CountDownLatch end = new CountDownLatch(1);
        app.lanes().post(name, end::countDown);
        try {
            if (!end.await(1, TimeUnit.MINUTES)) throw new AssertionError(name + " hangs");
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private void pictures() {
        Object images = app.images();
        Map<?, ?> jobs = ReflectionHelpers.getField(images, "mJobs");
        for (long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(1); System.nanoTime() < end; ) {
            synchronized (images) { if (jobs.isEmpty()) return; }
            Thread.yield();
        }
        throw new AssertionError("the pictures hang: " + jobs.keySet());
    }

    // ------------------------------------------------------------------ what is seen, started and heard

    /** What Home says of itself, by the names of its lines, without what depends on the letters or on the day. */
    Map<String, String> dump() {
        StringWriter s = new StringWriter();
        screen().dump("", null, new PrintWriter(s, true), null);
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : s.toString().split("\n")) {
            if (!line.startsWith("lumen.") || line.startsWith("lumen.keys")) continue;
            boolean item = line.startsWith("lumen.item ");
            int end = line.indexOf(' ', item ? 11 : 0);
            String text = line.substring(end + 1);
            if (item) text = text.replaceAll(" focused=\\S+ shown=\\S+", "");
            if (text.startsWith("tag=bk:restore")) text = text.replaceAll("value=.* text=", "value=<when> text=");
            out.put(line.substring(0, end), text.replaceAll(" titleBottom=.*", "").stripTrailing());
        }
        out.put("lumen.words", words().toString());
        return out;
    }

    /** The texts of the shelf, of the film card and of the source list. The clock says something else every minute. */
    private List<String> words() {
        List<String> out = new ArrayList<>();
        for (TextView t : Legible.texts(screen().findViewById(android.R.id.content))) {
            if (within(t, StatusView.class) == null && within(t, CalmView.class) == null) out.add(t.getText().toString());
        }
        return out;
    }

    /** The view of this class that holds {@code v}, null for none. */
    static <T extends View> T within(View v, Class<T> type) {
        for (Object p = v; p instanceof View; p = ((View) p).getParent()) if (type.isInstance(p)) return type.cast(p);
        return null;
    }

    /** The view of this class on Home's screen. */
    <T extends View> T part(Class<T> type) { return below(screen().findViewById(android.R.id.content), type); }

    /** The tile with this name. */
    View tile(String name) {
        View root = screen().findViewById(android.R.id.content);
        ArrayList<View> all = new ArrayList<>();
        root.findViewsWithText(all, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View v : all) if (v instanceof TileView && v.isShown()) return v;
        throw new AssertionError("no tile " + name);
    }

    private static <T extends View> T below(View v, Class<T> type) {
        if (type.isInstance(v)) return type.cast(v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            T t = below(((ViewGroup) v).getChildAt(i), type);
            if (t != null) return t;
        }
        return null;
    }

    /** What the test did beside the keys. */
    HomeOnScreen happens(String what) {
        pass(AFTER_A_KEY);
        note("(" + what + ")");
        return this;
    }

    private void note(String key) {
        walk.append(key).append('\n');
        Map<String, String> now = dump();
        now.forEach((line, text) -> {
            if (!text.equals(shown.get(line))) walk.append("    ").append(line.substring(6)).append(": ").append(text).append('\n');
        });
        shown.keySet().retainAll(now.keySet());
        shown.putAll(now);
        for (String s : outside()) walk.append("    > ").append(s).append('\n');
    }

    /** What went out of Home since the last look. */
    List<String> outside() {
        List<String> out = new ArrayList<>();
        for (Intent i = shadowOf(app).getNextStartedActivity(); i != null; i = shadowOf(app).getNextStartedActivity()) out.add("opens " + text(i));
        for (Intent i : shadowOf(app).getBroadcastIntents()) out.add("sends " + text(i));
        shadowOf(app).clearBroadcastIntents();
        Toast t = ShadowToast.getLatestToast();
        if (t != null) out.add("says " + (t.getView() instanceof TextView ? ((TextView) t.getView()).getText() : ShadowToast.getTextOfLatestToast()));
        ShadowToast.reset();
        if (screen().isFinishing()) out.add("ends");
        if (!Clicks.HEARD.isEmpty()) out.add("sounds " + Clicks.HEARD);
        Clicks.HEARD.clear();
        return out;
    }

    private static String text(Intent i) {
        StringBuilder s = new StringBuilder(String.valueOf(i.getAction()));
        if (i.getComponent() != null) s.append(' ').append(i.getComponent().flattenToShortString());
        else if (i.getPackage() != null) s.append(" in ").append(i.getPackage());
        if (i.getData() != null) s.append(' ').append(i.getData());
        Bundle b = i.getExtras();
        if (b != null) for (String k : new java.util.TreeSet<>(b.keySet())) s.append(' ').append(k).append('=').append(b.get(k));
        return s.append(" flags=").append(Integer.toHexString(i.getFlags())).toString();
    }

    /** The walk so far. */
    String walk() { return walk.toString(); }

    /** Home is gone, what it has stored stays. */
    void leave() { home.pause().stop().destroy(); }

    void close() {
        if (home != null && !((Activity) screen()).isDestroyed()) leave();
        net.close();
    }

    // ------------------------------------------------------------------ what other apps answer

    /** Android's list of what was watched. */
    public static final class Tv extends ContentProvider {
        static final List<Map<String, Object>> NEXT = new ArrayList<>(), PICKS = new ArrayList<>();
        /** It says that a card is hidden, and keeps it. */
        static boolean keeps;

        @Override public boolean onCreate() { return true; }

        @Override public Cursor query(Uri u, String[] columns, String s, String[] a, String o) {
            MatrixCursor c = new MatrixCursor(columns);
            List<Map<String, Object>> of = u.getPath().startsWith("/watch_next_program") ? NEXT : u.getPath().startsWith("/preview_program") ? PICKS : List.of();
            synchronized (NEXT) {
                for (Map<String, Object> p : of) {
                    if (a != null && !a[0].equals(p.get(TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME))) continue;
                    Object[] row = new Object[columns.length];
                    for (int i = 0; i < row.length; i++) row[i] = p.get(columns[i]);
                    c.addRow(row);
                }
            }
            return c;
        }

        /** The only thing Home writes: a card that it hides. */
        @Override public int update(Uri u, ContentValues v, String s, String[] a) {
            if (!keeps) synchronized (NEXT) { NEXT.removeIf(p -> p.get(TvContract.PreviewPrograms._ID).toString().equals(u.getLastPathSegment())); }
            getContext().getContentResolver().notifyChange(u, null);
            return 1;
        }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }
    }

    /** The updater, which offers a version or nothing. */
    public static final class Updater extends ContentProvider {
        static String state = "", version = "";

        @Override public boolean onCreate() { return true; }

        @Override public Bundle call(String method, String arg, Bundle extras) {
            Bundle b = new Bundle();
            b.putString("state", state);
            b.putString("version", version);
            return b;
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }

        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    /** The projector app of a projector with a battery. */
    public static final class Battery extends ContentProvider {
        static int level;
        static boolean adapter;

        @Override public boolean onCreate() { return true; }

        @Override public Bundle call(String method, String arg, Bundle extras) {
            Bundle b = new Bundle();
            b.putBoolean("present", level >= 0);
            b.putInt("level", level);
            b.putBoolean("adapter", adapter);
            b.putBoolean("charging", adapter && level < 100);
            return b;
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }

        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    /** The sounds of the keys. */
    @Implements(value = KeySound.class, isInAndroidSdk = false)
    public static final class Clicks {
        static final List<String> HEARD = new ArrayList<>();

        @Implementation protected static void move(View to, int key) {
            if (KeySound.forMove(key) != KeySound.NONE) HEARD.add(new String[] {"up", "down", "left", "right"}[key - KeyEvent.KEYCODE_DPAD_UP]);
        }

        @Implementation protected static void click(View on) { HEARD.add("click"); }
    }
}
