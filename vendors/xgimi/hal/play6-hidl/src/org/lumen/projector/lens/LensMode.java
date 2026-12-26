// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.lens;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.media.MediaMetadataRetriever;
import android.os.PowerManager;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.power.LampLevel;
import org.lumen.projector.power.StandbyState;
import org.lumen.projector.power.LevelLoan;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.projector.ui.Stay;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Elevation;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Space;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.lumen.ui.theme.Theme.Text;

/**
 * The magnetic lens mode of the Play 6 ("Creative optical filter", the stock star mirror app): with a lens
 * on the projector the picture becomes the lens's own content, full screen, as stock XRMService +
 * PlayMaterialActivity do (stock analysis: the stock sources of both, starmirror 1.0.0.13 of v1.7.116).
 *
 * Stock on a lens insert: XRMService MachineStateService gets the vendor system event 26 "1", plays its lens-in
 * chime, ends the ambient speaker (atmosphere) mode and starts PlayMaterialActivity, which resets the keystone to
 * the full frame (GmDisplayManager.setIChipReset), loops the lens's category full screen with each item's
 * soundtrack and remembers the item per lens; LEFT / RIGHT previous / next item, UP / DOWN the brightness 1..10
 * (IGmpf 176, not restored by stock); the event 26 "0" (lens removed) sends HOME, and XRM goes back to the
 * ambient mode if the projector is closed.
 *
 * Lumen (started by {@link LensWatcher}, which polls IGmpf2 84 / 75):
 *  - window: a full-screen focusable overlay (ui/OverlayHost, one panel at a time, like the ambient light and the
 *    speaker mode, so showing it ends either of them), screen kept on; it closes on BACK, HOME (close system
 *    dialogs), another panel taking over, a focus loss, screen off, and the lens leaving;
 *  - on start: IGmpf 207 keystone reset through Play6Gmpf.resetKeystone (207(0), 130, 129(0, 0) when 130 says 6;
 *    181 stays banned, Note A), as the quick panel's "Reset keystone", once per start; the user's keystone is not
 *    put back afterwards (stock neither); media audio focus (other players pause, as stock's activity stops them);
 *  - content (lens/LensContent, read from the stock APK at runtime): a still (a clip of at most
 *    {@value #STILL_MAX_MS} ms) is shown as its first frame (MediaMetadataRetriever) and changes with a slow
 *    cross-fade ({@value LensStage#CROSSFADE_MS} ms), so nothing decodes while it shows; a video loops in a MediaPlayer on a
 *    SurfaceView (a dip to black between two videos, a cross-fade from and to a still); the soundtrack loops in a
 *    second MediaPlayer (the video's own track muted then, as stock), fading in and out; the item per lens is
 *    remembered (device-protected prefs, as stock "memory");
 *  - keys: LEFT / RIGHT previous / next item (wraps, as stock); UP / DOWN brightness 1..10 through IGmpf 177 / 176
 *    (the level before the first press is restored at the end while 177 still reads ours; a marker covers a
 *    process death, restored after the next IGmpf connect); OK shows the name and the key hint again; BACK leaves;
 *    media keys go to the media session (OverlayHost);
 *  - no IGmpf / IGmpf2 code beyond the existing methods 84, 75 (watcher), 207 / 130 / 129, 177, 176.
 * The picture is {@link LensStage}'s, the soundtrack {@link LensSound}'s; this class decides which item is on and hears the keys.
 * The ambient speaker and the speaker mode hook in through {@link #isActive()} and {@link #addOnLensRemoved}
 * (their files call these; this class does not reach into them).
 */
public final class LensMode extends Panel {
    public static final String TAG = "LumenLens";
    private static final String PREFS = "p6_lens";
    /** Last item per lens (+ lens id), as stock DevicesUtils.setClickedMirror. */
    private static final String K_ITEM = "item_";
    private static final LevelLoan LOAN = new LevelLoan(TAG);
    static final long STILL_MAX_MS = 1_500;
    private static final long SHOW_MS = Motion.MS600, HIDE_MS = Motion.MS300;
    private static final long CAPTION_MS = 5_000, LEVEL_MS = 2_000;
    private static final long RECOVER_DELAY_MS = 7_000;

    private static volatile LensMode sActive;
    /** Content is being read for an open (main thread). */
    private static boolean sOpening;
    private static SafeHandler sWorker;
    private static final CopyOnWriteArrayList<Runnable> REMOVED = new CopyOnWriteArrayList<>();

    private final Context app;
    private final int lens;
    private final LensContent content;
    private final List<LensContent.Item> items;
    // main thread state
    private int index = -1, pending = -1;
    private boolean loading, closed, removed;
    private final LensStage stage = new LensStage();
    private final LensSound sound;
    private FrameLayout root;
    private LinearLayout caption;
    private TextView level;
    private final Runnable hideCaption = () -> fade(caption, 0f, HIDE_MS);
    private final Runnable hideLevel = () -> fade(level, 0f, HIDE_MS);

    private LensMode(Context app, int lens, LensContent content, List<LensContent.Item> items) {
        this.app = app;
        this.lens = lens;
        this.content = content;
        this.items = items;
        this.sound = new LensSound(app);
    }

    // ================================================================== static API
    /** The lens mode window exists (main thread writes). Any thread. */
    public static boolean isActive() { return sActive != null; }

    /**
     * {@code r} runs on the main thread every time the lens leaves the projector, after a running lens mode has
     * ended (stock XRM: back to the ambient mode if the projector is closed). Cheap; set once.
     */
    public static void addOnLensRemoved(Runnable r) { REMOVED.addIfAbsent(r); }

    /** The lens content thread (file I/O, frame extraction), created on first use. */
    private static synchronized SafeHandler worker() {
        if (sWorker == null) sWorker = SafeHandler.newThread("p6-lens");
        return sWorker;
    }

    private static SharedPreferences prefs(Context c) {
        try {
            return c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        }
    }

    /** LensWatcher.install (start gate): after every IGmpf (re)connect, a brightness a dead lens mode left is restored. */
    static void install(Context ctx) {
        final Context app = ctx.getApplicationContext();
        Hal.addConnectedListener(() -> {
            if (!LevelLoan.owed(prefs(app))) return;
            Hal.runDelayed((g, g2) -> { if (sActive == null) LOAN.giveBack(prefs(app), Hal.lampLevel(g), "connect"); }, RECOVER_DELAY_MS);
        });
    }

    /** The name of a lens for the caption (stock covers: Lunar, Dreamscape, Ripple, Sunset Filter). */
    static int nameRes(int lens) {
        switch (lens) {
            case 1: return R.string.p6_lens_lunar;
            case 2: return R.string.p6_lens_dreamscape;
            case 3: return R.string.p6_lens_ripple;
            case 4: return R.string.p6_lens_sunset;
            default: return R.string.p6_lens_other;
        }
    }

    /**
     * Main thread (LensWatcher): reads the content on p6-lens, then shows the window when the lens is still in and
     * the mode may start. Nothing found: one card and LensWatcher.onOpenFailed (no retry until the next insert).
     */
    static void open(Context ctx, int lens) {
        final Context app = ctx.getApplicationContext();
        if (sActive != null || sOpening) return;
        sOpening = true;
        worker().post(() -> {
            LensContent c = null;
            List<LensContent.Item> list = null;
            try {
                c = LensContent.get(app);
                list = c == null ? null : c.items(lens);
            } catch (Throwable t) {
                Log.w(TAG, "content: " + t);
            }
            final LensContent fc = c;
            final List<LensContent.Item> fl = list;
            Ui.main().post(() -> {
                sOpening = false;
                if (fc == null || fl == null || fl.isEmpty()) {
                    Log.w(TAG, "lens " + lens + ": nothing to show (" + (fc == null ? LensContent.lastFailure() : "no items") + ")");
                    Notify.show(app, R.string.p6_lens_missing);
                    LensWatcher.onOpenFailed();
                    return;
                }
                if (sActive != null || !LensWatcher.mayEnter(lens)) {
                    Log.i(TAG, "lens " + lens + ": not started (state changed while the content was read)");
                    return;
                }
                Screensaver.end("lens mode");                       // its light steps begin at the level of the user
                Ui.wakeFromDream(app);
                LensMode p = new LensMode(app, lens, fc, fl);
                if (!OverlayHost.get(app).show(p)) {
                    Log.w(TAG, "window could not be added");
                    LensWatcher.onOpenFailed();
                    return;
                }
                sActive = p;
                Log.i(TAG, "lens mode on: lens " + lens + ", " + fl.size() + " items from " + fc.apk);
                p.begin();
            });
        });
    }

    /** Main thread (LensWatcher): the lens left the projector. Ends the mode, then the removal hooks. */
    static void lensRemoved() {
        LensMode p = sActive;
        if (p != null && !p.closed) {
            Log.i(TAG, "lens removed: lens mode ends");
            p.removed = true;
            p.dismiss();                                   // hooks from onDismissed, after the brightness restore
            return;
        }
        fireRemoved();
    }

    private static void fireRemoved() {
        for (Runnable r : REMOVED) {
            try { r.run(); } catch (Throwable t) { Log.w(TAG, "lens removed hook: " + t); }
        }
    }

    // ================================================================== brightness (p6-hal)
    /** p6-hal: one UP / DOWN step, shown as the projector took it. */
    private static void stepLevel(Context app, LampLevel g, int delta) throws android.os.RemoteException {
        final int shown = LOAN.step(prefs(app), g, delta);
        if (shown == 0) return;
        Ui.main().post(() -> {
            LensMode p = sActive;
            if (p != null) p.showLevel(shown);
        });
    }

    // ================================================================== window
    @Override
    protected WindowManager.LayoutParams onCreateLayoutParams(Context c) {
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        try {
            Point real = new Point();
            c.getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(real);
            if (real.x > 0 && real.y > 0) { lp.width = real.x; lp.height = real.y; }
        } catch (Throwable t) {
            Log.w(TAG, "real display size: " + t);
        }
        lp.x = 0;
        lp.y = 0;
        lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        return lp;
    }

    @Override
    protected Stay stay() { return Stay.OPEN; }                             // until BACK, HOME or the lens leaves

    /** The picture, and above it the caption and the brightness level. */
    @Override
    protected View onCreateView(Context c) {
        root = new FrameLayout(c);
        root.setBackgroundColor(org.lumen.ui.theme.Theme.Color.BLACK);
        stage.build(root);

        caption = new LinearLayout(c);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(PanelTheme.px(c, Space.PAGE_PAD_H), 0, PanelTheme.px(c, Space.PAGE_PAD_H), PanelTheme.px(c, Space.PAGE_PAD_V_PANEL_CAPTION));
        TextView title = text(c, Text.HEADLINE.size, PanelTheme.TEXT);
        title.setText(nameRes(lens));
        caption.addView(title);
        TextView hint = text(c, Text.HINT.size, PanelTheme.TEXT_DIM);
        hint.setText(R.string.p6_lens_hint);
        hint.setPadding(0, PanelTheme.px(c, Space.CARD_PAD_V_PANEL), 0, 0);
        caption.addView(hint);
        caption.setAlpha(0f);
        root.addView(caption, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));

        level = text(c, Text.BODY_STRONG.size, PanelTheme.TEXT);
        level.setPadding(PanelTheme.px(c, Space.INSET_PANEL), PanelTheme.px(c, Space.TEXT_GAP), PanelTheme.px(c, Space.INSET_PANEL),
                PanelTheme.px(c, Space.TEXT_GAP));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(PanelTheme.NOTIFY_BG);
        bg.setCornerRadius(PanelTheme.pxf(c, PanelTheme.NOTIFY_RADIUS));
        level.setBackground(bg);
        level.setAlpha(0f);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        llp.setMargins(0, PanelTheme.px(c, Space.EDGE_PANEL), PanelTheme.px(c, Space.EDGE_PANEL), 0);
        root.addView(level, llp);
        return root;
    }

    private static TextView text(Context c, float designSize, int color) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, PanelTheme.pxf(c, designSize));
        t.setTextColor(color);
        t.setShadowLayer(PanelTheme.pxf(c, Elevation.E6), 0, 0, Color.BLACK_SHADOW_PANEL);
        return t;
    }

    @Override
    protected void onShown(View r) {
        r.setAlpha(0f);
        r.animate().alpha(1f).setDuration(SHOW_MS).start();
        int saved = prefs(app).getInt(K_ITEM + lens, 0);
        show(saved >= 0 && saved < items.size() ? saved : 0);
        showCaption();
    }

    @Override
    protected void animateOut(View r, Runnable end) {
        r.animate().cancel();
        r.animate().alpha(0f).setDuration(HIDE_MS).withEndAction(end).start();
    }

    /** Main thread, once the window is added: keystone, audio focus, the brightness session. */
    private void begin() {
        Hal.run((g, g2) -> {
            LOAN.begin();
            Log.i(TAG, "keystone reset (full frame, as stock): 207(0), 130 -> " + Hal.keystoneReset(g));
        });
        sound.begin();
    }

    @Override
    protected void onDismissed() {
        closed = true;
        if (sActive == this) sActive = null;
        Ui.main().removeCallbacks(hideCaption);
        Ui.main().removeCallbacks(hideLevel);
        stage.end();
        sound.end();
        if (!Hal.run((g, g2) -> LOAN.giveBack(prefs(app), Hal.lampLevel(g), "off"))) Log.w(TAG, "brightness restore not queued: left to the connect hook");
        boolean interactive = true;
        try { interactive = app.getSystemService(PowerManager.class).isInteractive(); } catch (Throwable ignored) { }
        boolean standby = StandbyState.isActive();
        Log.i(TAG, "lens mode off (" + (removed ? "lens removed" : !interactive ? "screen off" : standby ? "standby"
                : "left by the user") + ")");
        LensWatcher.onModeEnded(removed, interactive && !standby);
        if (removed) fireRemoved();
    }

    // ================================================================== keys
    @Override
    protected boolean onKeyEvent(KeyEvent ev) {
        int code = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down && ev.getRepeatCount() == 0) step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down && ev.getRepeatCount() == 0) step(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) {
                    final int delta = code == KeyEvent.KEYCODE_DPAD_UP ? 1 : -1;
                    Hal.run((g, g2) -> stepLevel(app, Hal.lampLevel(g), delta));
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (down && ev.getRepeatCount() == 0) showCaption();
                return true;
            default:
                return false;                                             // BACK leaves (Panel), HOME closes
        }
    }

    private void step(int delta) {
        int n = items.size();
        int from = pending >= 0 ? pending : Math.max(index, 0);
        show(((from + delta) % n + n) % n);
    }

    // ================================================================== items (main thread)
    /** Shows item {@code i}: prepared on p6-lens, applied on main; a key during a load queues the newest one. */
    private void show(int i) {
        if (closed) return;
        if (loading) { pending = i; return; }
        if (i == index && stage.shows()) return;
        loading = true;
        pending = -1;
        final LensContent.Item it = items.get(i);
        final String haveAudio = sound.track();
        worker().post(() -> {
            Prepared p = prepare(it, haveAudio);
            Ui.main().post(() -> applyPrepared(i, it, p));
        });
    }

    /** What p6-lens read for an item. */
    private static final class Prepared {
        Bitmap still;                       // a still: its picture
        AssetFileDescriptor video;          // a video: its stored range (the player takes it)
        AssetFileDescriptor audio;          // a new soundtrack, or null
        boolean keepAudio;                  // the same soundtrack goes on

        void discard() {
            if (still != null) still.recycle();
            LensStage.close(video);
            LensStage.close(audio);
        }
    }

    /** p6-lens: a clip of at most STILL_MAX_MS is a still (its first frame), anything longer a video. */
    private Prepared prepare(LensContent.Item it, String haveAudio) {
        Prepared p = new Prepared();
        MediaMetadataRetriever r = null;
        LensContent.RangeSource src = null;
        try {
            src = new LensContent.RangeSource(content.open(it.video));
            r = new MediaMetadataRetriever();
            r.setDataSource(src);
            long ms = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (ms >= 0 && ms <= STILL_MAX_MS) {
                MediaMetadataRetriever.BitmapParams bp = new MediaMetadataRetriever.BitmapParams();
                bp.setPreferredConfig(Bitmap.Config.ARGB_8888);
                p.still = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, bp);
                if (p.still == null) Log.w(TAG, it.video + ": no frame, played as a video");
            }
            if (p.still == null) p.video = content.open(it.video);
        } catch (Throwable t) {
            Log.w(TAG, it.video + ": " + t);
        } finally {
            if (r != null) try { r.release(); } catch (Throwable ignored) { }
            if (src != null) src.close();
        }
        if (it.audio != null && it.audio.equals(haveAudio)) {
            p.keepAudio = true;
        } else if (it.audio != null) {
            try { p.audio = content.open(it.audio); } catch (Throwable t) { Log.w(TAG, it.audio + ": " + t); }
        }
        return p;
    }

    private static long parse(String s) {
        try { return s == null ? -1 : Long.parseLong(s.trim()); } catch (NumberFormatException e) { return -1; }
    }

    private void applyPrepared(int i, LensContent.Item it, Prepared p) {
        loading = false;
        if (closed) { p.discard(); return; }
        if (p.still == null && p.video == null) {
            p.discard();
            Log.w(TAG, "item " + i + " (" + it + ") could not be read");
        } else {
            index = i;
            try { prefs(app).edit().putInt(K_ITEM + lens, i).apply(); } catch (Throwable ignored) { }
            Log.i(TAG, "lens " + lens + " item " + (i + 1) + "/" + items.size() + ": " + it
                    + (p.still != null ? " (still)" : " (video)"));
            if (p.still != null) stage.show(p.still);
            else stage.play(p.video, it.audio != null);
            if (!p.keepAudio) sound.play(p.audio, it.audio);
        }
        if (pending >= 0 && pending != index) {
            int n = pending;
            pending = -1;
            show(n);
        }
    }

    // ================================================================== caption, level
    private void showCaption() {
        Ui.main().removeCallbacks(hideCaption);
        fade(caption, 1f, SHOW_MS);
        Ui.main().postDelayed(hideCaption, CAPTION_MS);
    }

    private void showLevel(int v) {
        if (closed) return;
        level.setText(app.getString(R.string.panel_lamp) + "  " + v);
        Ui.main().removeCallbacks(hideLevel);
        fade(level, 1f, 150);
        Ui.main().postDelayed(hideLevel, LEVEL_MS);
    }

    static void fade(View v, float to, long ms) {
        if (v == null) return;
        v.animate().cancel();
        v.animate().alpha(to).setDuration(ms).start();
    }
}
