// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import org.lumen.files.R;
import org.lumen.files.data.LocalFiles;
import org.lumen.files.data.SmbFs;
import org.lumen.files.model.Entry;
import org.lumen.files.model.Fs;
import org.lumen.files.model.Kind;
import org.lumen.files.model.LocalFs;
import org.lumen.files.model.Names;
import org.lumen.files.model.OpenWith;
import org.lumen.files.model.Outcome;
import org.lumen.files.net.NetFilesProvider;
import org.lumen.files.open.ApkInstall;
import org.lumen.files.open.Defaults;
import org.lumen.files.open.LocalProvider;
import org.lumen.files.open.Opener;
import org.lumen.ui.TvFocus;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/**
 * Opens a file: a video, a song or a photo in its player, an app in Android's installer, anything else in an app that the
 * user picks from Files' own "Open with" list, once or for good.
 */
final class OpenFile {
    private final Activity mActivity;
    private final Sheet mSheet;
    private final Jobs mJobs;
    private final BiConsumer<Fs, Entry> mUnpack;
    /** The apps picked with "Always" in the Open with list. */
    private final Defaults mDefaults;

    /** {@code unpack} asks about an archive that can be unpacked where it lies. */
    OpenFile(Activity a, Sheet sheet, Jobs jobs, BiConsumer<Fs, Entry> unpack) {
        mActivity = a;
        mSheet = sheet;
        mJobs = jobs;
        mUnpack = unpack;
        mDefaults = new Defaults(a);
    }

    static String mime(Entry e) {
        return !e.mime.isEmpty() && !e.mime.equals("*") ? e.mime : LocalFiles.mime(e.name);
    }

    /** The address under which another app reads the file, null for none. */
    private static Uri uri(Fs fs, Entry e) {
        if (fs instanceof LocalFs) return LocalProvider.uri(new File(e.path));
        if (fs instanceof SmbFs) {
            String[] sp = e.path.substring(1).split("/", 2);
            return NetFilesProvider.uri(((SmbFs) fs).server().id, sp[0], sp.length > 1 ? sp[1] : "", e.size);
        }
        return e.url.isEmpty() ? null : Uri.parse(e.url);
    }

    /** OK on a file; {@code shown} are the rows around it (the photos that the viewer goes through). */
    void open(Fs fs, Entry e, List<Entry> shown) {
        Uri u = uri(fs, e);
        if (openRemembered(e, u)) return;
        File local = fs instanceof LocalFs ? new File(e.path) : null;
        boolean ok = true;
        switch (e.kind) {
            case VIDEO:
            case MUSIC:
                ok = u != null && Opener.play(mActivity, u, mime(e), local);
                break;
            case PHOTO:
                ArrayList<Uri> all = new ArrayList<>();
                if (local == null) for (Entry r : shown) if (r.kind == Kind.PHOTO) all.add(uri(fs, r));
                ok = u != null && Opener.photo(mActivity, local, u, all);
                break;
            case APK:
                if (local != null) ok = ApkInstall.start(mActivity, local);
                else fetchApp(fs, e);
                break;
            default:
                if (FileChanges.unpacks(fs, e)) mUnpack.accept(fs, e);
                else choose(fs, e);
        }
        if (!ok) failed(e);
    }

    private void failed(Entry e) {
        TvFocus.toast(mActivity, mActivity.getString(R.string.files_open_failed, e.name), true);
    }

    /** An app of a network folder: copied to Files' cache first, then the installer reads it there. */
    private void fetchApp(Fs fs, Entry e) {
        final File out = new File(ApkInstall.cache(mActivity), Names.hidden(e.name) ? "app.apk" : e.name);
        mJobs.run(R.string.files_preparing, stop -> {
            boolean whole = false;
            try {
                copy(fs, e, out, stop);
                whole = !stop.getAsBoolean();
            } finally {
                if (!whole) out.delete();
            }
            if (!whole) return new Jobs.End(Outcome.CANCELLED, null, "");
            mActivity.runOnUiThread(() -> {
                if (!ApkInstall.start(mActivity, out)) failed(e);
            });
            return new Jobs.End(Outcome.DONE, null, "");
        });
    }

    private void copy(Fs fs, Entry e, File out, BooleanSupplier stop) throws IOException {
        long done = 0;
        byte[] buf = new byte[1 << 16];
        try (InputStream in = fs.read(e.path); OutputStream o = new FileOutputStream(out)) {
            for (int n; (n = in.read(buf)) > 0 && !stop.getAsBoolean(); ) {
                o.write(buf, 0, n);
                done += n;
                mJobs.progress(done, e.size, e.name);
            }
        }
    }

    // ------------------------------------------------------------------ open with

    /** The app picked with "Always" for this file's group, while it is installed and still opens the file. */
    private boolean openRemembered(Entry e, Uri u) {
        String group = OpenWith.group(e.kind, mime(e)), id = mDefaults.get(group);
        if (id == null || u == null) return false;
        OpenWith.App app = OpenWith.remembered(Opener.apps(mActivity, u, mime(e)), id, mActivity.getPackageName());
        if (app == null) {
            mDefaults.forget(group);
            return false;
        }
        with(e, u, app);
        return true;
    }

    private void with(Entry e, Uri u, OpenWith.App app) {
        if (u == null || !Opener.withApp(mActivity, u, mime(e), app)) failed(e);
    }

    /**
     * Files' own "Open with" list in the side panel: the remote moves through it like every Files panel (the system
     * chooser of Android 14 QPR3 and later takes no remote focus). The remembered app comes first; picking an app asks
     * "Just once" or "Always".
     */
    void choose(Fs fs, Entry e) {
        Uri u = uri(fs, e);
        String group = OpenWith.group(e.kind, mime(e)), id = mDefaults.get(group);
        List<OpenWith.App> apps = u == null ? new ArrayList<>() : OpenWith.order(Opener.apps(mActivity, u, mime(e)), id, mActivity.getPackageName());
        if (apps.isEmpty()) {
            TvFocus.toast(mActivity, mActivity.getString(R.string.files_open_no_app, e.name), true);
            return;
        }
        List<Sheet.Action> a = new ArrayList<>();
        OpenWith.App kept = null;
        for (OpenWith.App app : apps) {
            boolean always = app.id().equals(id);
            if (always) kept = app;
            a.add(new Sheet.Action(icon(app), app.label, always ? mActivity.getString(R.string.files_open_always_note) : null,
                    () -> askAlways(e, u, app, group)));
        }
        if (kept != null) {
            String name = kept.label;
            a.add(new Sheet.Action(R.drawable.lumen_ic_close, mActivity.getString(R.string.files_open_forget, name), () -> {
                mDefaults.forget(group);
                TvFocus.toast(mActivity, mActivity.getString(R.string.files_open_forgotten, name), true);
            }));
        }
        mSheet.show(mActivity.getString(R.string.files_open_with), e.name, a);
    }

    /** "Just once" (the first row, so OK twice opens it) or "Always" for this file's group. */
    private void askAlways(Entry e, Uri u, OpenWith.App app, String group) {
        List<Sheet.Action> a = new ArrayList<>();
        a.add(new Sheet.Action(R.drawable.lumen_ic_open_with, mActivity.getString(R.string.files_open_once), () -> with(e, u, app)));
        a.add(new Sheet.Action(R.drawable.lumen_ic_check, mActivity.getString(always(group)), () -> {
            mDefaults.put(group, app.id());
            with(e, u, app);
        }));
        mSheet.show(app.label, e.name, a);
    }

    private static int always(String group) {
        switch (group) {
            case "video": return R.string.files_open_always_video;
            case "music": return R.string.files_open_always_music;
            case "photo": return R.string.files_open_always_photo;
            default: return R.string.files_open_always_type;
        }
    }

    private Drawable icon(OpenWith.App app) {
        PackageManager pm = mActivity.getPackageManager();
        try {
            return pm.getActivityIcon(new ComponentName(app.pkg, app.cls));
        } catch (PackageManager.NameNotFoundException ex) {
            return pm.getDefaultActivityIcon();
        }
    }
}
