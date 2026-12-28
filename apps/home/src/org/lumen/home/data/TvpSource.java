// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.R;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Continue watching: Android's list Watch Next, into which the installed apps put what somebody has begun.
 *
 * Full mode: we hold ACCESS_ALL_EPG_DATA (priv-app), so selection and sort are allowed and we see every
 * app's rows. Limited mode (privileged permission missing): no selection, client-side filtering, only
 * searchable rows (READ_TV_LISTINGS) or nothing. Runs on the data lane only.
 */
public final class TvpSource {
    private TvpSource() {}

    public static final String PERM_ALL = "com.android.providers.tv.permission.ACCESS_ALL_EPG_DATA";
    public static final int MAX_WATCH_NEXT = 30;
    public static final long WN_MAX_AGE_MS = 60L * 86_400_000L;
    private static final int MAX_TEXT = 200;

    public static boolean fullAccess(Context c) {
        return c.checkSelfPermission(PERM_ALL) == PackageManager.PERMISSION_GRANTED;
    }

    /** The begun films and series, the latest first; {@code labels} are the names of the apps by their packages. */
    public static List<Card> load(Context c, Map<String, String> labels) {
        boolean full = fullAccess(c);
        List<Card> out = new ArrayList<>();
        long t0 = SystemClock.uptimeMillis();
        try {
            loadWatchNext(c.getResources(), c.getContentResolver(), full, out, labels);
        } catch (Throwable t) {
            Log.w(App.TAG, "tvp load failed full=" + full + ": " + t);
        }
        Log.i(App.TAG, "tvp mode=" + (full ? "full" : "limited") + " wn=" + out.size() + " ms=" + (SystemClock.uptimeMillis() - t0));
        return out;
    }

    private static final String[] PG_COLS = {
            TvContract.PreviewPrograms._ID, TvContract.PreviewPrograms.COLUMN_CHANNEL_ID,
            TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME, TvContract.PreviewPrograms.COLUMN_TITLE,
            TvContract.PreviewPrograms.COLUMN_EPISODE_TITLE, TvContract.PreviewPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
            TvContract.PreviewPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            TvContract.PreviewPrograms.COLUMN_THUMBNAIL_URI, TvContract.PreviewPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO,
            TvContract.PreviewPrograms.COLUMN_INTENT_URI, TvContract.PreviewPrograms.COLUMN_PREVIEW_VIDEO_URI,
            TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS, TvContract.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContract.PreviewPrograms.COLUMN_LIVE, TvContract.PreviewPrograms.COLUMN_RELEASE_DATE,
            TvContract.PreviewPrograms.COLUMN_CONTENT_ID, TvContract.PreviewPrograms.COLUMN_WEIGHT,
            TvContract.PreviewPrograms.COLUMN_BROWSABLE};

    private static final String[] WN_EXTRA = {
            TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS};

    private static void loadWatchNext(Resources res, ContentResolver cr, boolean full, List<Card> out, Map<String, String> labels) {
        String[] cols = new String[PG_COLS.length + 2];
        System.arraycopy(PG_COLS, 0, cols, 0, PG_COLS.length);
        cols[1] = TvContract.PreviewPrograms._ID; // watch next has no channel_id; keep the index layout
        cols[PG_COLS.length] = WN_EXTRA[0];
        cols[PG_COLS.length + 1] = WN_EXTRA[1];
        String sel = full ? TvContract.WatchNextPrograms.COLUMN_BROWSABLE + "=1" : null;
        String sort = full ? TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS + " DESC" : null;
        long now = System.currentTimeMillis();
        try (Cursor cu = cr.query(TvContract.WatchNextPrograms.CONTENT_URI, cols, sel, null, sort)) {
            if (cu == null) return;
            while (cu.moveToNext()) {
                if (cu.getInt(20) != 1) continue;
                long eng = cu.getLong(PG_COLS.length + 1);
                if (eng > 0 && now - eng > WN_MAX_AGE_MS) continue;
                Card k = program(res, cu, labels, Card.T_WATCH_NEXT);
                k.wnType = cu.isNull(PG_COLS.length) ? -1 : cu.getInt(PG_COLS.length);
                k.engaged = eng;
                out.add(k);
            }
        }
        if (!full) Collections.sort(out, (a, b) -> Long.compare(b.engaged, a.engaged));
        while (out.size() > MAX_WATCH_NEXT) out.remove(out.size() - 1);
    }

    /** So many programs of one app are read. The hero shows fewer. */
    static final int MAX_PREVIEW = 20;

    /**
     * What each of {@code apps} recommends on the start page of a television: its preview programs, the heaviest first, as every launcher of Android TV
     * reads them. The user has chosen the app, so its channels are not asked whether they are shown somewhere. One without an intent leads nowhere and is left
     * out. A list per app, also an empty one; none without the permission.
     */
    public static List<List<Card>> recommended(Context c, Collection<String> apps, Map<String, String> labels) {
        List<List<Card>> out = new ArrayList<>();
        if (!fullAccess(c)) return out;
        for (String pkg : apps) {
            List<Card> of = new ArrayList<>();
            try (Cursor cu = c.getContentResolver().query(TvContract.PreviewPrograms.CONTENT_URI, PG_COLS, OF_APP, new String[] {pkg},
                    TvContract.PreviewPrograms.COLUMN_WEIGHT + " DESC")) {
                while (cu != null && of.size() < MAX_PREVIEW && cu.moveToNext()) {
                    Card k = program(c.getResources(), cu, labels, Card.T_PREVIEW);
                    if (!k.title.isEmpty() && k.intent != null && !k.intent.isEmpty()) of.add(k);
                }
            } catch (RuntimeException e) {
                Log.w(App.TAG, "recommendations of " + pkg + ": " + e);
            }
            out.add(of);
        }
        return out;
    }

    /** The packages of the apps that recommend something now. */
    public static Set<String> recommending(Context c) {
        Set<String> out = new TreeSet<>();
        if (!fullAccess(c)) return out;
        try (Cursor cu = c.getContentResolver().query(TvContract.PreviewPrograms.CONTENT_URI, new String[] {TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME},
                TvContract.PreviewPrograms.COLUMN_BROWSABLE + "=1", null, null)) {
            while (cu != null && cu.moveToNext()) out.add(nn(cu.getString(0)));
        } catch (RuntimeException e) {
            Log.w(App.TAG, "who recommends: " + e);
        }
        return out;
    }

    private static final String OF_APP = TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME + "=? AND " + TvContract.PreviewPrograms.COLUMN_BROWSABLE + "=1";

    private static Card program(Resources res, Cursor cu, Map<String, String> labels, int table) {
        Card k = new Card();
        k.kind = Card.PROGRAM;
        k.table = table;
        k.programId = cu.getLong(0);
        k.id = (table == Card.T_PREVIEW ? "pp:" : "wn:") + k.programId;
        k.pkg = nn(cu.getString(2));
        String lab = labels.get(k.pkg);
        k.appLabel = lab != null ? lab : k.pkg;
        k.title = clip(cu.getString(3));
        String episode = clip(cu.getString(4));
        String season = cu.getString(5);
        String ep = cu.getString(6);
        k.desc = clip(cu.getString(7));
        String poster = cu.getString(8);
        String thumb = cu.getString(10);
        if (poster != null && !poster.isEmpty()) {
            k.image = poster;
            k.aspect = aspect(cu, 9);
            // the hero decides by real pixels which of the two to show (model/ArtRule)
            if (thumb != null && !thumb.isEmpty() && !thumb.equals(poster)) {
                k.image2 = thumb;
                k.aspect2 = aspect(cu, 11);
            }
        } else if (thumb != null && !thumb.isEmpty()) {
            k.image = thumb;
            k.aspect = aspect(cu, 11);
        }
        k.intent = cu.getString(12);
        k.video = cu.getString(13);
        long dur = cu.getLong(14);
        long pos = cu.getLong(15);
        k.live = cu.getInt(16) == 1;
        String release = cu.getString(17);
        k.contentId = nn(cu.getString(18));
        if (dur > 0 && pos > 0 && pos < dur) {
            k.progress = (int) Math.max(1, Math.min(1000, pos * 1000 / dur));
            if (!k.live) k.left = res.getString(R.string.meta_left, duration(res, dur - pos));
        }
        if (k.title.isEmpty() && !episode.isEmpty()) k.title = episode;
        k.episodic = (season != null && !season.isEmpty()) || (ep != null && !ep.isEmpty());
        k.season = nn(season);
        k.episode = nn(ep);
        k.episodeTitle = episode;
        k.durationMs = dur;
        k.positionMs = pos;
        k.year = release != null && release.length() >= 4 && release.substring(0, 4).matches("\\d{4}") ? release.substring(0, 4) : "";
        k.meta = meta(res, season, ep, episode.equals(k.title) ? "" : episode, dur, k.live, release);
        k.color = placeholder(k.title + k.pkg);
        return k;
    }

    private static int aspect(Cursor cu, int col) {
        if (cu.isNull(col)) return Card.A_16_9;
        switch (cu.getInt(col)) {
            case TvContract.PreviewPrograms.ASPECT_RATIO_3_2:
                return Card.A_3_2;
            case TvContract.PreviewPrograms.ASPECT_RATIO_4_3:
                return Card.A_4_3;
            case TvContract.PreviewPrograms.ASPECT_RATIO_1_1:
                return Card.A_1_1;
            case TvContract.PreviewPrograms.ASPECT_RATIO_2_3:
            case 5: // ASPECT_RATIO_MOVIE_POSTER (1:1.441)
                return Card.A_2_3;
            default:
                return Card.A_16_9;
        }
    }

    /** "S1 · E2 · episode · 1 h 30 min" (the time left of a started program is {@link Card#left}). */
    static String meta(Resources res, String season, String ep, String episodeTitle, long dur, boolean live,
                       String release) {
        ArrayList<String> parts = new ArrayList<>(4);
        if (live) parts.add(res.getString(R.string.meta_live_now));
        if (season != null && !season.isEmpty() && ep != null && !ep.isEmpty()) {
            parts.add(res.getString(R.string.meta_season_episode, season, ep));
        } else if (ep != null && !ep.isEmpty()) {
            parts.add(res.getString(R.string.meta_episode, ep));
        }
        if (!episodeTitle.isEmpty() && parts.size() < 2) parts.add(episodeTitle);
        if (!live && release != null && release.length() >= 4 && parts.size() < 2 && release.substring(0, 4).matches("\\d{4}")) {
            parts.add(0, release.substring(0, 4));
        }
        if (!live && dur > 0) parts.add(duration(res, dur));
        return String.join(" · ", parts);
    }

    /** "45 min", "1 h 30 min". */
    public static String duration(Resources res, long ms) {
        long min = Math.max(1, Math.round(ms / 60_000.0));
        if (min < 60) return res.getString(R.string.dur_min, (int) min);
        return res.getString(R.string.dur_h_min, (int) (min / 60), (int) (min % 60));
    }

    /** Pleasant muted placeholder colours (dark enough for white text, never pure grey). */
    private static final int[] PALETTE = {0xFF22324A, 0xFF2D2A4A, 0xFF1F3B3A, 0xFF3A2A2A, 0xFF2A3A24, 0xFF3A2F1F,
            0xFF1E3046, 0xFF35243F};

    public static int placeholder(String s) {
        return PALETTE[(s.hashCode() & 0x7fffffff) % PALETTE.length];
    }

    // ------------------------------------------------------------------ writes (io thread)

    /**
     * Delete of a card: the row's browsable flag goes to 0 (Home holds ACCESS_ALL_EPG_DATA), so no launcher shows it.
     * Home sends no ACTION_*_PROGRAM_BROWSABLE_DISABLED itself: those are protected broadcasts only the system may send,
     * and the send threw a SecurityException on the io lane, which killed Home (it restarted
     * on Delete while the card went). Without the permission nothing can be changed; Home keeps the card out itself
     * while it runs (screen/HomeContent). Never throws.
     */
    public static void hideProgram(Context c, Card k) {
        if (k.programId < 0 || k.pkg.isEmpty() || !fullAccess(c)) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put(TvContract.WatchNextPrograms.COLUMN_BROWSABLE, 0);
            c.getContentResolver().update(TvContract.buildWatchNextProgramUri(k.programId), cv, null, null);
            Log.i(App.TAG, "wn-disabled pkg=" + k.pkg + " id=" + k.programId);
        } catch (Throwable t) {
            Log.w(App.TAG, "program browsable: " + t);
        }
    }

    private static String nn(String s) {
        return s == null ? "" : s;
    }

    static String clip(String s) {
        if (s == null) return "";
        s = s.replace('\n', ' ').trim();
        return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT - 1) + "…" : s;
    }
}
