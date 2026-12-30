// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemProperties;

import org.lumen.projector.R;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * The rows of the system Settings About page (authority org.lumen.about): TvSettings' About page (with the patch
 * lineage/patches/settings-fixes/0002 of the base) calls method "rows" and adds what it gets right after Model. Each row is a Bundle: key, title,
 * summary, and for a row that opens a screen the activity class in this app ("screen"). Read only:
 * no other method, no query, no write.
 */
public final class AboutProvider extends ContentProvider {
    public static final String AUTHORITY = "org.lumen.about", METHOD_ROWS = "rows";
    public static final String ROWS = "rows", KEY = "key", TITLE = "title", SUMMARY = "summary", SCREEN = "screen";
    /** the longest the page waits for the HAL's light engine line, as Lumen Installer does */
    static final long HAL_WAIT_MS = 1500;
    /** the largest controller table the page reads (a line per model code) */
    static final int MAX_TABLE = 16 * 1024;

    /** Before the parts of the app have started nobody asks the vendor. */
    private static volatile AboutHost sHost = new AboutHost() { };

    /** {@code host} answers for the vendor from now on, on a thread of its own. */
    public static void install(AboutHost host) { sHost = host; }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!METHOD_ROWS.equals(method)) return null;
        ArrayList<Bundle> out = new ArrayList<>();
        XgimiFacts unit = UnitFacts.read(() -> ask("lumen-about-dlp", sHost::dlpImageLine, null), dlpParts());
        UsageHours hours = ask("lumen-about-hours", sHost::usageHours, UsageHours.NONE);
        Function<RowText, String> texts = t -> getContext().getString(text(t));
        List<AboutRow> rows = new ArrayList<>(AboutRows.of(unit, hours, texts));
        AboutRow google = AboutRows.google(p -> SystemProperties.get(p, ""), texts);
        if (google != null) rows.add(Math.max(rows.size() - 1, 0), google);   // the way back to the XGIMI system stays the last one
        for (AboutRow r : rows) {
            Bundle b = new Bundle();
            b.putString(KEY, r.key);
            b.putString(TITLE, r.title);
            b.putString(SUMMARY, r.summary);
            if (r.opensScreen) b.putString(SCREEN, (r.key.equals(AboutRows.KEY_GOOGLE) ? GoogleServicesActivity.class : XgimiSystemActivity.class).getName());
            out.add(b);
        }
        Bundle answer = new Bundle();
        answer.putParcelableArrayList(ROWS, out);
        return answer;
    }

    /** the text of the module's DLP controller table (DlpParts.TABLE, model data written from the registry), null when
     *  the app has none */
    private String dlpParts() {
        try (java.io.InputStream in = getContext().getAssets().open(DlpParts.TABLE)) {
            byte[] b = in.readNBytes(MAX_TABLE + 1);
            return b.length > MAX_TABLE ? null : new String(b, java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** What the vendor says, waited for at most HAL_WAIT_MS; {@code without} it. */
    private static <T> T ask(String thread, Callable<T> question, T without) {
        FutureTask<T> ask = new FutureTask<>(question);
        Thread t = new Thread(ask, thread);
        t.setDaemon(true);
        t.start();
        try {
            T said = ask.get(HAL_WAIT_MS, TimeUnit.MILLISECONDS);
            return said == null ? without : said;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            ask.cancel(true);
        }
        return without;
    }

    static int text(RowText t) {
        switch (t) {
            case MODEL_CODE: return R.string.lumen_about_model_code;
            case FIRMWARE: return R.string.lumen_about_firmware;
            case FIRMWARE_DATED: return R.string.lumen_about_firmware_dated;
            case ANDROID: return R.string.lumen_about_android;
            case ANDROID_PATCH: return R.string.lumen_about_android_patch;
            case KERNEL: return R.string.lumen_about_kernel;
            case BOOT_LOADER: return R.string.lumen_about_boot_loader;
            case PROJECTOR_HOURS: return R.string.lumen_about_projector_hours;
            case LIGHT_HOURS: return R.string.lumen_about_light_hours;
            case HOURS: return R.string.lumen_about_hours;
            case GOOGLE: return R.string.lumen_about_google;
            case GOOGLE_ON: return R.string.lumen_about_google_on;
            case GOOGLE_OFF: return R.string.lumen_about_google_off;
            case GMUI: return R.string.lumen_about_gmui;
            case PLATFORM: return R.string.lumen_about_platform;
            case DLP: return R.string.lumen_about_dlp;
            case FPGA: return R.string.lumen_about_fpga;
            case REMOTE: return R.string.lumen_about_remote;
            case WIFI: return R.string.lumen_about_wifi;
            case PART_FIRMWARE: return R.string.lumen_about_part_firmware;
            case BACK: return R.string.lumen_about_back;
            case BACK_SUMMARY_FILE: return R.string.lumen_about_back_summary_file;
            case BACK_SUMMARY: return R.string.lumen_about_back_summary;
            default: throw new IllegalArgumentException(t.name());
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
