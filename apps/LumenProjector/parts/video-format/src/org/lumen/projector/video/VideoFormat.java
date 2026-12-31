// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.Executor;

import org.lumen.projector.video.VideoFormatRules.Badge;
import org.lumen.projector.video.VideoFormatRules.Format;

/**
 * The stock video format behaviour on every family whose stock has it ({@link VideoFormatRules}: the screen tip once
 * per format, the Dolby Vision start, the Dolby logos) and Lumen's own marks of HDR10+, HDR10 and HLG, fed by the
 * vendor's TV events. A family installs it at app start
 * with the unit's own stock feature facts, its HAL thread and its HAL calls, and hands it every TV event
 * ({@link #onTvEvent}); the rules run on that HAL thread one event after the other, the cards on the main thread
 * ({@link VideoCards}). The shown flags of the tip live in this app's preferences under stock's names
 * (curtain_guide_shown_&lt;format&gt;), set when the tip shows, as stock.
 */
public final class VideoFormat {
    private static final String TAG = "LumenVideoFormat";
    static final String PREFS = "lumen_video_format";

    /** The family's HAL calls the rules make, on its HAL thread. */
    public interface Hal {
        /** getHdrType (1 = HDR10). */
        int hdrType() throws Exception;

        int dolbyDefaultMode() throws Exception;

        void setDolbyDefaultMode(int mode) throws Exception;

        /** getAudioOutput (0 = the projector's speaker). */
        int audioOutput() throws Exception;

        int soundProcessType() throws Exception;
    }

    private static volatile VideoFormat sOn;

    private final Context app;
    private final VideoFormatRules.Model model;
    private final Executor lane;
    private final Hal hal;
    private final VideoFormatRules rules = new VideoFormatRules();
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());

    private VideoFormat(Context app, VideoFormatRules.Model model, Executor lane, Hal hal) {
        this.app = app;
        this.model = model;
        this.lane = lane;
        this.hal = hal;
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** App start, once. {@code model}: the unit's stock feature facts; {@code lane}: the family's HAL thread. */
    public static synchronized void install(Context c, VideoFormatRules.Model model, Executor lane, Hal hal) {
        if (sOn != null) return;
        sOn = new VideoFormat(c.getApplicationContext(), model, lane, hal);
        Log.i(TAG, "installed: " + model);
    }

    /** Every vendor TV event, on the vendor's binder thread: only posts. */
    public static void onTvEvent(int type, String msg) {
        VideoFormat v = sOn;
        if (v == null || !VideoFormatRules.wants(type)) return;
        v.lane.execute(() -> v.handle(type, msg));
    }

    private void handle(int type, String msg) {
        try {
            rules.onEvent(model, type, msg, io);
        } catch (Throwable t) {
            Log.w(TAG, "event " + type + " " + msg + ": " + t);
        }
    }

    /** The one look that waits ({@link VideoFormatRules.Io#lookLater}). */
    private final Runnable look = this::look;

    private void look() {
        lane.execute(() -> {
            try {
                rules.settled(io);
            } catch (Throwable t) {
                Log.w(TAG, "the settled format: " + t);
            }
        });
    }

    private final VideoFormatRules.Io io = new VideoFormatRules.Io() {
        @Override public boolean shown(Format f) { return prefs.getBoolean(f.key(), false); }

        @Override public void markShown(Format f) { prefs.edit().putBoolean(f.key(), true).apply(); }

        @Override public void showTip(Format f) {
            Log.i(TAG, "screen tip " + f);
            main.post(() -> VideoCards.tip(app, f));
        }

        @Override public int hdrType() throws Exception { return hal.hdrType(); }

        @Override public int dolbyDefaultMode() throws Exception { return hal.dolbyDefaultMode(); }

        @Override public void setDolbyDefaultMode(int mode) throws Exception {
            Log.i(TAG, "Dolby default mode " + mode);
            hal.setDolbyDefaultMode(mode);
        }

        @Override public int audioOutput() throws Exception { return hal.audioOutput(); }

        @Override public int soundProcessType() throws Exception { return hal.soundProcessType(); }

        @Override public void showBadge(Badge b) { main.post(() -> VideoCards.badge(app, b)); }

        @Override public void hideBadge() { main.post(() -> VideoCards.hideBadges(app)); }

        @Override public void lookLater() {
            main.removeCallbacks(look);
            main.postDelayed(look, VideoFormatRules.SETTLE_MS);
        }
    };
}
