// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;

import org.lumen.menu.FocusChart;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.MenuController;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * The picture that the camera of the projector measures: which board or lattice a step shows, and its bitmap. It is drawn on a thread
 * of its own as soon as a run begins, for the step that needs it comes half a second later.
 */
final class AkPattern {
    private static final String TAG = AkScreen.TAG;
    private static final int MAX_CONFIG_BYTES = 256 * 1024;
    /** The pattern mask is never larger than the DLP panel (3840 x 2160 ALPHA_8 = 8.3 MB). */
    private static final int MAX_PATTERN_W = AkPatternSpec.PANEL_W, MAX_PATTERN_H = AkPatternSpec.PANEL_H;

    private final Context app;
    /** the stock draws the measured boards, else the lattice of the vendor's file ({@link AkHost#boards}) */
    private final boolean boards;
    private final SafeHandler gen = SafeHandler.newThread("lumen-akgen");   // config read + bitmap render
    /** the lattice of this device, null until it is read */
    private volatile AkPatternSpec spec;
    private volatile boolean generating;
    // main thread
    private AkWarpView view;
    private Bitmap bitmap;
    /** the layout {@link #bitmap} shows, and the one that the last step asked for (AkLayout.key) */
    private String key, wanted;
    /** the board on screen of a board family */
    private String board;
    private Boolean shortThrowModel;

    /** Cheap: the file of a lattice is read on a thread of its own, the boards are built in. */
    AkPattern(Context app, AkHost host) {
        this.app = app;
        this.boards = host.boards();
        if (!boards) gen.post(() -> loadSpec(host.lattice()));
    }

    /** The view that shows it, once there is a window. */
    void on(AkWarpView v) {
        view = v;
        if (bitmap != null) v.setPattern(bitmap);
    }

    /** "lumen-akgen": reads the vendor's file once; falls back to the stock-derived geometry. */
    private void loadSpec(String file) {
        AkPatternSpec read = null;
        try {
            String yaml = readSmallFile(new File(file));
            read = AkPatternSpec.fromConfig(yaml);
            Log.i(TAG, "pattern from " + file + ": " + read + (read.latticeMatchesStock()
                    ? " (lattice == stock ak4_30w)" : " (lattice DIFFERS from stock ak4_30w)"));
        } catch (Throwable t) {
            Log.w(TAG, "config.yaml not usable (" + t + "), using the built-in stock geometry");
        }
        spec = read != null ? read : AkPatternSpec.builtin();
    }

    private static String readSmallFile(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(32 * 1024);
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_CONFIG_BYTES) throw new IllegalStateException("config.yaml too large");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** A new run starts from its first board. */
    void newRun() { board = null; }

    /**
     * The layout of this step: the vendor's lattice, or the board of {@link AkSteps#board}
     * (the short-throw word read once from the model's menu profile, the short focus chart's: stock isShortFocus).
     */
    AkLayout layout(AkSteps.Action action, String value) {
        if (!boards) {
            AkPatternSpec s = spec;
            return s != null ? s : AkPatternSpec.builtin();
        }
        if (shortThrowModel == null) {
            boolean shortThrow = false;
            try {
                shortThrow = FocusChart.SHORT.equals(FocusChart.style(MenuController.profile(app)));
            } catch (Throwable t) {
                Log.w(TAG, "menu profile: " + t);
            }
            shortThrowModel = shortThrow;
            Log.i(TAG, "boards: " + (shortThrow ? "short throw (LCK1 .. LCK4)" : "four-marker board (AK4)"));
        }
        String key = AkSteps.board(action, value, shortThrowModel, board);
        if (action != AkSteps.Action.ZOOM) board = key;
        return AkBoards.of(key);
    }

    /** Main thread: the bitmap of {@code l} on "lumen-akgen", for the step that comes soon (106 gives ~600 ms before 107 needs it). */
    void prepare(AkLayout l) {
        if (l == null) return;
        wanted = l.key();
        if (has(l) || generating) return;
        generating = true;
        int[] size = size();
        final int w = size[0], h = size[1];
        gen.post(() -> {
            try {
                long t0 = SystemClock.elapsedRealtime();
                // the file of a lattice is read on this thread first: take it now, not the 106 snapshot
                AkLayout use = l instanceof AkPatternSpec && spec != null ? spec : l;
                Bitmap b = AkPatternRenderer.render(use, w, h);
                Log.i(TAG, "pattern " + l.key() + " " + w + "x" + h + " rendered in " + (SystemClock.elapsedRealtime() - t0) + " ms");
                Ui.main().post(() -> {
                    // a step that came meanwhile may have drawn it, or shows another board now: the camera must see that one
                    if (l.key().equals(wanted) && !has(l)) take(b, l);
                });
            } finally {
                generating = false;
            }
        });
    }

    /**
     * Main thread: the view shows {@code l}; it is rendered here when the background render is not ready or another layout is on
     * screen (a board family's next LCK step). False: there is nothing to show.
     */
    boolean show(AkLayout l) {
        if (l == null) {
            Log.e(TAG, "no layout for this step");
            return false;
        }
        wanted = l.key();
        if (!has(l)) {
            try {
                int[] size = size();
                long t0 = SystemClock.elapsedRealtime();
                take(AkPatternRenderer.render(l, size[0], size[1]), l);
                Log.i(TAG, "pattern " + l.key() + " rendered on the main thread in " + (SystemClock.elapsedRealtime() - t0) + " ms");
            } catch (Throwable t) {
                Log.e(TAG, "pattern render failed", t);
                return false;
            }
        }
        if (!view.hasPattern()) view.setPattern(bitmap);
        view.setCaption(l.caption());
        return true;
    }

    private boolean has(AkLayout l) { return bitmap != null && l.key().equals(key); }

    private void take(Bitmap b, AkLayout l) {
        bitmap = b;
        key = l.key();
        if (view != null) view.setPattern(b);
    }

    /** Main thread, some time after the run: the memory goes back. */
    void release() {
        if (view != null) view.setPattern(null);
        bitmap = null;
        key = wanted = null;
        Log.i(TAG, "pattern bitmap released");
    }

    /**
     * Pattern mask size: the real UI size (1080p / 2K / 4K, landscape), capped at the DLP panel size
     * (keeps 16:9), so the pattern is as sharp as the frame and never larger than 8.3 MB.
     */
    private int[] size() {
        DisplayMetrics m = app.getResources().getDisplayMetrics();
        int w = Math.max(m.widthPixels, m.heightPixels), h = Math.min(m.widthPixels, m.heightPixels);
        if (w <= 0 || h <= 0) {
            w = AkPatternSpec.W;
            h = AkPatternSpec.H;
        }
        if (w > MAX_PATTERN_W || h > MAX_PATTERN_H) {
            float f = Math.min(MAX_PATTERN_W / (float) w, MAX_PATTERN_H / (float) h);
            w = Math.max(1, Math.round(w * f));
            h = Math.max(1, Math.round(h * f));
        }
        return new int[]{w, h};
    }
}
