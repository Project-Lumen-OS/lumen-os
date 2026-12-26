// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.os.storage.StorageManager;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.lumen.files.R;
import org.lumen.files.data.DlnaFinder;
import org.lumen.files.model.Upnp;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowStatFs;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.shadows.StorageVolumeBuilder;

/**
 * Files on a projector with files in its storage and on a USB drive, with a remote in front of it. What each key changes on the screen, opens
 * and says is written down: the texts of every part of the screen, and where the focus is.
 */
final class FilesOnScreen {
    private static final String[] PARTS = {"head", "strip", "path", "list", "bar"};
    private static final long HOLD = 900, AFTER_A_KEY = 400, STEP = 50;
    /** The first file is as old as this, each next one a day younger. */
    private static final long NOON = 1_700_049_600_000L, DAY = 86_400_000L;

    final Application app = RuntimeEnvironment.getApplication();
    final File home = Environment.getExternalStorageDirectory(), usb;
    private final StringBuilder walk = new StringBuilder();
    private final Map<String, String> shown = new LinkedHashMap<>();
    private int files;
    /** The date of what a walk itself makes. */
    private final String today = DateFormat.getMediumDateFormat(app).format(new Date());
    ActivityController<FilesActivity> screen;

    FilesOnScreen() throws Exception {
        NamedResources.use(R.class);
        File tree = new File(System.getProperty("lumen.root"));
        Map<String, String> texts = AppTexts.names(AppTexts.shown("", new File(tree, "apps/core/lumen-common-strings/res"), new File(tree, "apps/files/res")));
        texts.put("files_units", "KB|MB|GB|TB");
        NamedResources.texts(texts);
        Servers.FOUND.clear();
        home.mkdirs();
        usb = Files.createTempDirectory("usb").toFile();
        ShadowStatFs.registerStats(home, 25_000_000, 10_000_000, 10_000_000);
        ShadowStatFs.registerStats(usb, 8_000_000, 2_000_000, 2_000_000);
        app("org.test.player", "Player", "video/*");
        app("org.test.reader", "Reader", "text/plain");
        app("org.test.editor", "Editor", "text/plain");
        app("org.test.installer", "Installer", "application/vnd.android.package-archive");
    }

    // ------------------------------------------------------------------ what is there

    /** An app that opens files of this type, and packages if that is what it is for. */
    private void app(String pkg, String label, String type) throws Exception {
        ActivityInfo i = new ActivityInfo();
        i.packageName = pkg;
        i.name = pkg + ".Main";
        i.nonLocalizedLabel = label;
        i.exported = true;
        i.applicationInfo = new ApplicationInfo();
        i.applicationInfo.packageName = pkg;
        PackageInfo p = new PackageInfo();
        p.packageName = pkg;
        p.applicationInfo = i.applicationInfo;
        ShadowPackageManager pm = shadowOf(app.getPackageManager());
        pm.installPackage(p);
        pm.addOrUpdateActivity(i);
        IntentFilter f = new IntentFilter(type.contains("package") ? Intent.ACTION_INSTALL_PACKAGE : Intent.ACTION_VIEW);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        f.addDataScheme("content");
        f.addDataType(type);
        pm.addIntentFilterForActivity(new ComponentName(pkg, i.name), f);
    }

    FilesOnScreen file(File drive, String path, int size) throws IOException {
        return file(drive, path, new byte[size]);
    }

    FilesOnScreen file(File drive, String path, byte[] what) throws IOException {
        File f = new File(drive, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), what);
        f.setLastModified(NOON + files++ * DAY);
        return this;
    }

    /** Every folder below {@code dir} is as old as the first file. */
    private static void old(File dir) {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) if (f.isDirectory()) old(f);
        dir.setLastModified(NOON);
    }

    /** What an archive with these files is made of. */
    static byte[] zip(String... names) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (String n : names) {
                z.putNextEntry(new ZipEntry(n));
                z.write(n.getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    /** What Android reads out of the file of an app. */
    FilesOnScreen apk(File file, String pkg, String label, String version) {
        PackageInfo p = new PackageInfo();
        p.packageName = pkg;
        p.versionName = version;
        p.applicationInfo = new ApplicationInfo();
        p.applicationInfo.packageName = pkg;
        p.applicationInfo.nonLocalizedLabel = label;
        shadowOf(app.getPackageManager()).setPackageArchiveInfo(file.getPath(), p);
        return this;
    }

    /** The USB drive is plugged in, or pulled out. */
    FilesOnScreen usb(boolean there) {
        StorageManager sm = app.getSystemService(StorageManager.class);
        shadowOf(sm).resetStorageVolumeList();
        if (there) {
            UserHandle me = Process.myUserHandle();
            shadowOf(sm).addStorageVolume(new StorageVolumeBuilder("usb", usb, "USB stick", me, Environment.MEDIA_MOUNTED).setIsRemovable(true).build());
        }
        if (screen != null) app.sendBroadcast(new Intent(there ? Intent.ACTION_MEDIA_MOUNTED : Intent.ACTION_MEDIA_REMOVED, Uri.fromFile(usb)));
        return this;
    }

    // ------------------------------------------------------------------ the remote

    FilesOnScreen open(Intent i) {
        old(home);
        old(usb);
        screen = Robolectric.buildActivity(FilesActivity.class, i);
        get().setTheme(android.R.style.Theme_Material_NoActionBar_Fullscreen);
        screen.create();
        screen.start().postCreate(null).resume().visible().topActivityResumed(true);
        return happens("start");
    }

    FilesActivity get() { return screen.get(); }

    /** Keys by their names, "hold" is a held OK. A word that begins with @ is something in the part that has the focus: the focus goes there and OK is pressed, one that begins with # only leads there. */
    FilesOnScreen press(String keys) {
        for (String k : keys.trim().split("\\s+")) {
            if (k.startsWith("@") || k.startsWith("#")) go(k.substring(1));
            switch (k.startsWith("@") ? "ok" : k.startsWith("#") ? "#" : k) {
                case "#": break;
                case "up": key(KeyEvent.KEYCODE_DPAD_UP, 0); break;
                case "down": key(KeyEvent.KEYCODE_DPAD_DOWN, 0); break;
                case "left": key(KeyEvent.KEYCODE_DPAD_LEFT, 0); break;
                case "right": key(KeyEvent.KEYCODE_DPAD_RIGHT, 0); break;
                case "ok": key(KeyEvent.KEYCODE_DPAD_CENTER, 0); break;
                case "hold": key(KeyEvent.KEYCODE_DPAD_CENTER, HOLD); break;
                case "back": key(KeyEvent.KEYCODE_BACK, 0); break;
                case "menu": key(KeyEvent.KEYCODE_MENU, 0); break;
                default: throw new IllegalArgumentException(k);
            }
            pass(AFTER_A_KEY);
            note(k);
        }
        return this;
    }

    /** The focus goes to what begins with {@code name}: down to the end, there to both sides, then up. */
    private void go(String name) {
        for (int key : new int[] {0, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP}) {
            for (View before = null; before != get().getCurrentFocus(); ) {
                if (focus().startsWith(name)) return;
                before = get().getCurrentFocus();
                if (key == 0) break;
                key(key, 0);
                pass(STEP);
                boolean side = key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_LEFT;
                if (side && before != null && get().getCurrentFocus().getParent() != before.getParent()) before.requestFocus();      // the end of the line
            }
        }
        throw new AssertionError("no way to " + name + " after\n" + walk);
    }

    private String focus() {
        View f = get().getCurrentFocus();
        return f == null ? "none" : f instanceof EditText ? "field " + ((EditText) f).getText() : words(f).isEmpty() ? f.getClass().getSimpleName() : words(f).replace(today, "<today>");
    }

    /** Somebody types {@code text} in place of what stands in the field with the focus, or over the buttons with it. */
    FilesOnScreen type(String text) {
        if (!(get().getCurrentFocus() instanceof EditText)) go("field");
        ((EditText) get().getCurrentFocus()).setText(text);
        return happens("type " + text);
    }

    /** What the test did beside the keys. */
    FilesOnScreen happens(String what) {
        pass(AFTER_A_KEY);
        note("(" + what + ")");
        return this;
    }

    private void key(int code, long held) {
        long down = android.os.SystemClock.uptimeMillis();
        send(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0));
        for (long t = 0; t < held; t += 100) {
            pass(100);
            send(new KeyEvent(down, android.os.SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, code, 1 + (int) (t / 100)));
        }
        send(new KeyEvent(down, android.os.SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0));
    }

    /** A key as a window gets it: an arrow that nobody takes moves the focus. */
    private void send(KeyEvent e) {
        if (get().dispatchKeyEvent(e) || e.getAction() != KeyEvent.ACTION_DOWN) return;
        int to = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                : e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT : 0;
        View now = get().getCurrentFocus();
        View next = to == 0 || now == null ? null : now.focusSearch(to);
        if (next != null && next != now) next.requestFocus(to);
    }

    // ------------------------------------------------------------------ time

    /** {@code ms} go by, and the threads of Files are through with what they have. */
    void pass(long ms) {
        quiet();
        for (long t = 0; t < ms; t += STEP) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP));
            quiet();
        }
    }

    private void quiet() {
        for (int i = 0; i < 3; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            for (ExecutorService t : threads()) {
                try {
                    t.submit(() -> { }).get(1, TimeUnit.MINUTES);           // it works in the order in which it was asked
                } catch (RejectedExecutionException e) {
                    // the screen is gone, and its threads with it
                } catch (InterruptedException | ExecutionException | TimeoutException e) {
                    throw new AssertionError("a thread of Files hangs", e);
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** The threads that the screen has now: those of the activity, of the parts that it is made of, and of their errands. */
    private Set<ExecutorService> threads() {
        Set<ExecutorService> out = new LinkedHashSet<>();
        if (screen != null) threads(get(), 0, out);
        return out;
    }

    private static void threads(Object of, int depth, Set<ExecutorService> out) {
        for (Field f : of.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            f.setAccessible(true);
            Object v;
            try {
                v = f.get(of);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
            if (v instanceof ExecutorService) out.add((ExecutorService) v);
            else if (v != null && !(v instanceof FilesActivity) && depth < 2 && v.getClass().getName().startsWith("org.lumen.files.ui.")) threads(v, depth + 1, out);
        }
    }

    // ------------------------------------------------------------------ what is seen and started

    private ViewGroup root() { return (ViewGroup) ((ViewGroup) get().findViewById(android.R.id.content)).getChildAt(0); }

    private void note(String key) {
        walk.append(key).append('\n');
        Map<String, String> now = seen();
        now.forEach((part, text) -> {
            if (!text.equals(shown.get(part))) walk.append("    ").append(part).append(": ").append(text).append('\n');
        });
        shown.clear();
        shown.putAll(now);
        for (Intent i = shadowOf(app).getNextStartedActivity(); i != null; i = shadowOf(app).getNextStartedActivity()) walk.append("    > opens ").append(text(i)).append('\n');
        Toast t = ShadowToast.getLatestToast();
        if (t != null) walk.append("    > says ").append(t.getView() instanceof TextView ? ((TextView) t.getView()).getText() : ShadowToast.getTextOfLatestToast()).append('\n');
        ShadowToast.reset();
        if (get().isFinishing()) walk.append("    > ends\n");
    }

    /** The texts of each part of the screen, a line for each row of the list. */
    private Map<String, String> seen() {
        Map<String, String> out = new LinkedHashMap<>();
        ViewGroup page = (ViewGroup) root().getChildAt(0);
        for (int i = 0; i < PARTS.length; i++) out.put(PARTS[i], boxes(page.getChildAt(i)));
        out.put("panel", boxes(root().getChildAt(1)));
        out.put("card", words(root().getChildAt(2)));
        out.put("focus", focus());
        return out;
    }

    /** Each {@link Box} below {@code v} by its texts, a picked one with a star; a text that stands alone as it is. */
    private String boxes(View v) {
        List<String> out = new ArrayList<>();
        boxes(v, out);
        return String.join(" | ", out).replace(home.getPath(), "<home>").replace(usb.getPath(), "<usb>").replace(today, "<today>");
    }

    private static void boxes(View v, List<String> out) {
        if (!v.isShown()) return;
        if (v instanceof Box) out.add((((Box) v).picked ? "*" : "") + words(v));
        else if (v instanceof TextView && ((TextView) v).length() > 0) out.add(((TextView) v).getText().toString());
        else for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) boxes(((ViewGroup) v).getChildAt(i), out);
    }

    private static String words(View v) {
        List<String> out = new ArrayList<>();
        for (TextView t : Legible.texts(v)) out.add(t.getText().toString().replace("\n", " / "));
        return String.join(", ", out);
    }

    private String text(Intent i) {
        StringBuilder s = new StringBuilder(String.valueOf(i.getAction()));
        if (i.getComponent() != null) s.append(' ').append(i.getComponent().flattenToShortString());
        if (i.getPackage() != null) s.append(" in ").append(i.getPackage());
        if (i.getData() != null) s.append(' ').append(i.getData()).append(' ').append(i.getType());
        Bundle b = i.getExtras();
        if (b != null) for (String k : new TreeSet<>(b.keySet())) s.append(' ').append(k).append('=').append(b.get(k));
        return s.append(" flags=").append(Integer.toHexString(i.getFlags())).toString().replace(home.getPath(), "<home>").replace(usb.getPath(), "<usb>")
                .replace(Uri.encode(home.getPath(), "/"), "<home>").replace(Uri.encode(usb.getPath(), "/"), "<usb>");
    }

    /** Every file below {@code dir} with its size, sorted. */
    static String tree(File dir) {
        TreeSet<String> out = new TreeSet<>();
        tree(dir, "", out);
        return String.join(" ", out);
    }

    private static void tree(File dir, String at, TreeSet<String> out) {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) {
            if (f.isDirectory()) {
                out.add(at + f.getName() + "/");
                tree(f, at + f.getName() + "/", out);
            } else {
                out.add(at + f.getName() + ":" + f.length());
            }
        }
    }

    /** What lies on both drives now. */
    FilesOnScreen drives() {
        walk.append("    home has ").append(tree(home)).append("\n    usb has ").append(tree(usb)).append('\n');
        return this;
    }

    String walk() { return walk.toString(); }

    void close() {
        if (screen != null && !get().isDestroyed()) screen.pause().stop().destroy();
        screen = null;
        delete(usb);
    }

    private static void delete(File f) {
        File[] all = f.listFiles();
        if (all != null) for (File c : all) delete(c);
        f.delete();
    }

    /** The media servers of the network. */
    @Implements(value = DlnaFinder.class, isInAndroidSdk = false)
    public static final class Servers {
        static final List<Upnp.Device> FOUND = new ArrayList<>();

        @Implementation protected static List<Upnp.Device> find(Context c, int ms) { return new ArrayList<>(FOUND); }
    }
}
