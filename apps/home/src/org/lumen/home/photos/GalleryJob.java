// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.lumen.home.sky.DreamDefault;

/**
 * The Gallery screensaver's daily refresh ({@link GalleryRefresh}) as a job of Android's JobScheduler: once a day
 * with any network, and once at once while no photo is kept yet. Kept only while Gallery is the chosen screensaver
 * ({@link #keep}, from Home's start and the screensaver's start); chosen away, the jobs are cancelled (the kept
 * photos stay for a return). The photos live in Home's own files (files/gallery), nothing is sent anywhere.
 */
public final class GalleryJob extends JobService {
    static final String TAG = "LumenGallery";
    /** Job ids: "LG" + 1 (daily), + 2 (now). */
    static final int DAILY = 0x4c470001, NOW = 0x4c470002;
    private static final long DAY_MS = 24 * 3600_000L, FLEX_MS = 6 * 3600_000L, BACKOFF_MS = 10 * 60_000L;
    private static final String PREFS = "gallery", K_LAST = "last_done";
    private static final ExecutorService KEEPER = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-home-gallery-keep"));

    private final AtomicBoolean stop = new AtomicBoolean();
    private Thread worker;

    /** The Gallery's photos (at most a day's new ones over KEEP until the refresh lets the oldest go). */
    static PhotoStore store(Context c) {
        return new PhotoStore(new File(c.getFilesDir(), "gallery"), GalleryRefresh.KEEP + GalleryRefresh.DAILY, PhotoStore.MAX_BYTES);
    }

    static ComponentName dream(Context c) {
        return new ComponentName(c.getPackageName(), GalleryDreamService.class.getName());
    }

    /**
     * Gallery is the screensaver Android starts: the first entry of Settings.Secure screensaver_components, or the
     * default component while that is empty (DreamDefault.galleryActive). Before, an empty list read as "not chosen":
     * the Gallery ran from the default and never got its photos (RS30 Ultra Max tester 2026-12-09, online).
     */
    static boolean chosen(Context c) {
        return DreamDefault.galleryActive(Settings.Secure.getString(c.getContentResolver(), "screensaver_components"),
                Settings.Secure.getString(c.getContentResolver(), "screensaver_default_component"));
    }

    /** Schedules the refresh while Gallery is chosen, cancels it while not. Any thread; the work runs on its own. */
    public static void keep(Context c) {
        final Context app = c.getApplicationContext();
        KEEPER.execute(() -> {
            try {
                keepNow(app);
            } catch (Throwable t) {
                Log.w(TAG, "keep: " + t);
            }
        });
    }

    private static void keepNow(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (!chosen(c)) {
            if (js.getPendingJob(DAILY) != null || js.getPendingJob(NOW) != null) {
                js.cancel(DAILY);
                js.cancel(NOW);
                Log.i(TAG, "gallery not chosen: refresh off");
            }
            return;
        }
        ComponentName me = new ComponentName(c, GalleryJob.class);
        if (js.getPendingJob(DAILY) == null) {
            js.schedule(new JobInfo.Builder(DAILY, me).setPeriodic(DAY_MS, FLEX_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
            Log.i(TAG, "daily refresh scheduled");
        }
        if (store(c).count() == 0 && js.getPendingJob(NOW) == null) {
            js.schedule(new JobInfo.Builder(NOW, me).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
            Log.i(TAG, "first photos asked for");
        }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        stop.set(false);
        worker = new Thread(() -> {
            GalleryRefresh.Result r = GalleryRefresh.Result.FAILED;
            try {
                r = refresh(this, stop);
            } catch (Throwable t) {
                Log.w(TAG, "refresh: " + t);
            }
            jobFinished(params, params.getJobId() == NOW && r == GalleryRefresh.Result.NETWORK);
        }, "lumen-home-gallery");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        stop.set(true);
        return true;                                          // ask again later (the network went, the system needs it)
    }

    static GalleryRefresh.Result refresh(Context c, AtomicBoolean stop) {
        if (!chosen(c)) {
            keepNow(c);
            return GalleryRefresh.Result.FRESH;
        }
        final SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        PhotoStore store = store(c);
        GalleryRefresh g = new GalleryRefresh(new UrlHttp(u -> org.lumen.privacy.NoContact.allows(c, u)), GalleryConfig.parse(asset(c)), store, new GalleryRefresh.Memory() {
            @Override
            public long lastDone() {
                return p.getLong(K_LAST, 0);
            }

            @Override
            public void done(long when) {
                p.edit().putLong(K_LAST, when).apply();
            }
        }, System::currentTimeMillis, new Random(), Math.max(dm.widthPixels, dm.heightPixels),
                Math.min(dm.widthPixels, dm.heightPixels), Locale.getDefault().getLanguage());
        GalleryRefresh.Result r = g.run(stop::get);
        Log.i(TAG, "refresh: " + r + " from " + g.source() + ", saved " + g.saved() + ", downloads counted " + g.tracked()
                + ", kept " + store.count());
        return r;
    }

    private static String asset(Context c) {
        try (InputStream in = c.getAssets().open(GalleryConfig.ASSET)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;                                      // a build without Unsplash access: Wikimedia Commons
        }
    }
}
