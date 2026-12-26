// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import org.lumen.projector.SafeHandler;

import java.io.IOException;
import java.io.InputStream;

/**
 * The controller of a console as a strip of pictures: 30 frames of a turn, then 24 that sway (assets/gamemenu/&lt;theme&gt;/, 600 x 360 WebP
 * with alpha, decoded at half size: 300 x 180 fills the 250 x 150 slot of the card). Loaded on lumen-gm-frames, the hero frame first, and
 * freed when the menu closes. Main thread.
 */
final class GmFrames {
    /** One loader thread for every menu shown (a menu is a new view each time). */
    private static SafeHandler sLoader;

    private final View owner;
    private final Bitmap[] turn = new Bitmap[GmModel.TURN_FRAMES], idle = new Bitmap[GmModel.IDLE_FRAMES];
    private long t0;
    private int gen;

    GmFrames(View owner) { this.owner = owner; }

    private static synchronized SafeHandler loader() {
        if (sLoader == null) sLoader = SafeHandler.newThread("lumen-gm-frames");
        return sLoader;
    }

    /** One frame, null when the decoder cannot read it. Any thread. */
    private static Bitmap decode(AssetManager am, String theme, int f) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 2;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream in = am.open(GmModel.framePath(theme, f))) {
            return BitmapFactory.decodeStream(in, null, o);
        }
    }

    /** The whole strip, from the start of the turn. */
    void start(String theme) {
        release();
        t0 = SystemClock.uptimeMillis();
        if (!GmModel.isConsole(theme)) return;
        final int g = ++gen;
        final AssetManager am = owner.getContext().getAssets();
        loader().post(() -> {
            int[] order = new int[GmModel.TURN_FRAMES + GmModel.IDLE_FRAMES];
            for (int i = 0; i < GmModel.TURN_FRAMES; i++) order[i] = i;
            for (int i = 0; i < GmModel.IDLE_FRAMES; i++) order[GmModel.TURN_FRAMES + i] = GmModel.IDLE_BASE + i;
            long t = SystemClock.uptimeMillis();
            int good = 0;
            for (int f : order) {
                if (g != gen) return;
                try {
                    Bitmap b = decode(am, theme, f);
                    if (b == null) { Log.w(GameMenu.TAG, "frame " + theme + " " + f + " not decoded"); continue; }
                    good++;
                    final int ff = f;
                    owner.post(() -> {
                        if (g != gen) { b.recycle(); return; }
                        if (ff >= GmModel.IDLE_BASE) idle[ff - GmModel.IDLE_BASE] = b; else turn[ff] = b;
                    });
                } catch (Throwable e) {
                    Log.w(GameMenu.TAG, "frame " + theme + " " + f + ": " + e);
                }
            }
            Log.i(GameMenu.TAG, "frames " + theme + ": " + good + "/" + order.length + " in "
                    + (SystemClock.uptimeMillis() - t) + " ms");
        });
    }

    /** The turn is not over: the next frame is due sooner than in the sway. */
    boolean turning(long now) { return now - t0 < GmModel.TURN_MS; }

    Bitmap frame(long now) {
        int f = GmModel.frameAt(now - t0);
        Bitmap b = f >= GmModel.IDLE_BASE ? idle[f - GmModel.IDLE_BASE] : turn[f];
        return b != null ? b : turn[0];
    }

    /** Only the hero frame (turn_00): the card's picture while the real-time model loads. */
    void startHero(String theme) {
        release();
        t0 = SystemClock.uptimeMillis();
        final int g = gen;
        final AssetManager am = owner.getContext().getAssets();
        loader().post(() -> {
            try {
                Bitmap b = decode(am, theme, 0);
                if (b != null) owner.post(() -> {
                    if (g != gen) { b.recycle(); return; }
                    turn[0] = b;
                    owner.invalidate();
                });
            } catch (Throwable e) {
                Log.w(GameMenu.TAG, "hero frame " + theme + ": " + e);
            }
        });
    }

    void release() {
        gen++;
        for (int i = 0; i < turn.length; i++) { if (turn[i] != null) turn[i].recycle(); turn[i] = null; }
        for (int i = 0; i < idle.length; i++) { if (idle[i] != null) idle[i].recycle(); idle[i] = null; }
    }
}
