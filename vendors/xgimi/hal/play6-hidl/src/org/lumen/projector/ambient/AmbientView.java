// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ambient;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.media.AudioManager;
import android.media.audiofx.Visualizer;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import org.lumen.projector.Ui;
import org.lumen.ui.theme.Theme;

/**
 * The coloured light itself: two full-screen glows (the back one takes a new colour, then they cross-fade) and the
 * effect, re-planned every MUSIC_POLL_MS: media playing with standard / rhythm = a pulse on a fixed beat; rhythm
 * without media = breath (stock MixBreathCell 2.5 s / 4 s / 2.5 s); otherwise steady. Colourful moves on every
 * CYCLE_MS. Only view alpha animates (GPU layers): cheap on the Mali-G52. Also used inside the speaker mode.
 */
public final class AmbientView extends FrameLayout {
    private static final String TAG = AmbientLight.TAG;
    /** Stock doubanfm colors.xml: main and mask (second) colour per colour name, in COLORS order (without colorful). */
    private static final int[] MAIN = {0xFFFC7900, 0xFF006CFF, 0xFFF4DD00, // theme: stock data
            0xFF20FF00, 0xFFF57EB8, 0xFF7C00FF}; // theme: stock data
    private static final int[] MASK = {0xFFEEED00, 0xFF20FF3A, 0xFFF07300, 0xFF0C79EB, 0xFFFF597B, 0xFF00DFFF};

    private static final long BREATH_IN_MS = 2_500, BREATH_HOLD_MS = 4_000, BREATH_OUT_MS = 2_500;
    private static final long PULSE_MS = Theme.Motion.MS250, PULSE_BACK_MS = PULSE_MS * 3;
    private static final long CYCLE_MS = 6_000, CROSSFADE_MS = 1_500;
    private static final long MUSIC_POLL_MS = 1_000;
    /** The shortest time between two updates by the music. */
    private static final long VISUAL_MS = 50;
    private static final long COLOR_KEY_GAP_MS = 600;               // stock AmbientUtils debounce
    private static final float BREATH_LOW = 0.15f, PULSE_LOW = 0.6f;

    private final Context app;
    private int color, mode, cycle, phase;
    private long lastColorKey, phaseStart, nextCycle;
    private Glow front, back;
    private boolean running;
    private final Runnable tick = this::tick;

    public AmbientView(Context c, int color, int mode) {
        super(c);
        this.app = c.getApplicationContext();
        this.color = Math.max(0, Math.min(AmbientChoice.COLORS.length - 1, color));
        this.mode = Math.max(0, Math.min(AmbientChoice.MODES.length - 1, mode));
        setBackgroundColor(Theme.Color.BLACK);
        back = new Glow(c);
        front = new Glow(c);
        addView(back);
        addView(front);
        front.set(shownColor());
    }

    public void start() {
        if (running) return;
        running = true;
        Ui.main().post(tick);
    }

    public void stop() {
        running = false;
        Ui.main().removeCallbacks(tick);
        front.animate().cancel();
        back.animate().cancel();
        stopVisualizer();
    }

    // ---- the music rhythm, as stock doubanfm AtmosphereLightViewModel.startVisual: Visualizer on the output
    // mix (session 0, RECORD_AUDIO and MODIFY_AUDIO_SETTINGS as stock), FFT at 3/4 of the maximum rate, the
    // magnitudes of bins 2..4 summed (fftDataAnalyze), stock MixRotateLightCell: min(sum / 310, 1) ^ 1.2,
    // updates at most every 50 ms. Without the permission or a Visualizer the pulse falls back to a fixed beat.
    private Visualizer visualizer;
    private volatile float level = -1f;                              // 0..1 from the FFT, -1 = no data
    private long lastVisual;

    private void startVisualizer() {
        if (visualizer != null) return;
        try {
            grantRecordAudio(app);
            Visualizer v = new Visualizer(0);
            v.setEnabled(false);
            int[] range = Visualizer.getCaptureSizeRange();
            if (range != null && range.length > 1) v.setCaptureSize(range[1]);
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer vv, byte[] b, int rate) { }
                @Override public void onFftDataCapture(Visualizer vv, byte[] fft, int rate) {
                    level = rhythm(fft);
                }
            }, Visualizer.getMaxCaptureRate() * 3 / 4, false, true);
            v.setEnabled(true);
            visualizer = v;
            Log.i(TAG, "visualizer on (capture " + v.getCaptureSize() + ")");
        } catch (Throwable t) {
            Log.w(TAG, "visualizer not available, fixed beat: " + t);
            visualizer = null;
        }
    }

    private void stopVisualizer() {
        if (visualizer == null) return;
        visualizer.release();                                    // stops it too, in every state
        visualizer = null;
        level = -1f;
        Log.i(TAG, "visualizer off");
    }

    /** Stock fftDataAnalyze + bins 2..4 + MixRotateLightCell scaling. */
    private static float rhythm(byte[] fft) {
        if (fft == null || fft.length < 12) return -1f;
        float sum = 0f;
        for (int bin = 2; bin <= 4; bin++) sum += (float) Math.hypot(fft[2 * bin], fft[2 * bin + 1]);
        float f = Math.min(1f, sum / 310f);
        return (float) Math.pow(f, 1.2d);
    }

    /** UP / DOWN: next / previous colour (stored as stock does); LEFT / RIGHT / OK: media keys. */
    public boolean onKey(KeyEvent ev) {
        int code = ev.getKeyCode();
        int media = code == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_MEDIA_PREVIOUS
                : code == KeyEvent.KEYCODE_DPAD_RIGHT ? KeyEvent.KEYCODE_MEDIA_NEXT
                : code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ? KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE : 0;
        if (media != 0) {
            if (ev.getAction() == KeyEvent.ACTION_UP) sendMedia(app, media);
            return true;
        }
        if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN) return false;
        if (ev.getAction() != KeyEvent.ACTION_DOWN) return true;
        long now = SystemClock.uptimeMillis();
        if (now - lastColorKey < COLOR_KEY_GAP_MS) return true;
        lastColorKey = now;
        int n = AmbientChoice.COLORS.length - 1;                                  // the lit colours; "None" is chosen in the page
        int from = color == AmbientChoice.NONE ? 0 : color;
        color = (from + (code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : n - 1)) % n;
        cycle = 0;
        AmbientChoice.setColor(app, color);
        Log.i(TAG, "color " + AmbientChoice.COLORS[color]);
        crossfade(shownColor());
        return true;
    }

    /** The remote's shortcut key: the next lit colour, as DOWN. */
    public void nextColor() {
        long t = SystemClock.uptimeMillis();
        onKey(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0));
    }

    public int color() { return color; }

    private int shownColor() { return color == AmbientChoice.COLORFUL ? cycle : color == AmbientChoice.NONE ? -1 : color; }

    private boolean isMusic() {
        try { return app.getSystemService(AudioManager.class).isMusicActive(); } catch (Throwable t) { return false; }
    }

    private void tick() {
        if (running) Ui.main().postDelayed(tick, step(SystemClock.uptimeMillis()));
    }

    /** One step of the light; the milliseconds to the next one. */
    private long step(long now) {
        boolean music = isMusic();
        if (color == AmbientChoice.COLORFUL) turnColors(now);
        if (color == AmbientChoice.NONE) {                          // no light: nothing animates
            front.setAlpha(0f);
            return MUSIC_POLL_MS;
        }
        if (music && mode != AmbientChoice.ALWAYS) {
            startVisualizer();
            phase = 0;
            float heard = level;
            return visualizer != null && heard >= 0f ? follow(now, heard) : beat();
        }
        stopVisualizer();
        if (!music && mode == AmbientChoice.RHYTHM) return breathe(now);
        if (front.getAlpha() < 1f) {
            front.animate().alpha(1f).setDuration(Theme.Motion.MS400).start();
            phase = 0;
        }
        return MUSIC_POLL_MS;
    }

    private void turnColors(long now) {
        if (nextCycle != 0 && now < nextCycle) return;
        if (nextCycle != 0) {
            cycle = (cycle + 1) % MAIN.length;
            crossfade(cycle);
        }
        nextCycle = now + CYCLE_MS;
    }

    /** As loud as the music is. */
    private long follow(long now, float heard) {
        if (now - lastVisual >= VISUAL_MS) {
            lastVisual = now;
            front.animate().cancel();
            front.setAlpha(PULSE_LOW + (1f - PULSE_LOW) * heard);
        }
        return VISUAL_MS;
    }

    /** A fixed beat, about 120 per minute. */
    private long beat() {
        final Glow f = front;
        f.animate().cancel();
        f.animate().alpha(PULSE_LOW).setDuration(PULSE_MS).setInterpolator(new LinearInterpolator())
                .withEndAction(() -> { if (running) f.animate().alpha(1f).setDuration(PULSE_BACK_MS).start(); })
                .start();
        return PULSE_MS * 4;
    }

    private long breathe(long now) {
        if (now - phaseStart >= phaseLength()) {
            phase = (phase + 1) % 3;
            phaseStart = now;
            float to = phase == 2 ? BREATH_LOW : 1f;
            if (phase != 1) front.animate().alpha(to).setDuration(phaseLength()).start();
        }
        return Math.min(MUSIC_POLL_MS, Math.max(50, phaseLength() - (now - phaseStart)));
    }

    private long phaseLength() {
        return phase == 0 ? BREATH_IN_MS : phase == 1 ? BREATH_HOLD_MS : BREATH_OUT_MS;
    }

    /** The back layer takes the new colour and fades in on top, the old one fades out; then they swap. */
    private void crossfade(int idx) {
        final Glow oldFront = front;
        back.set(idx);
        back.setAlpha(0f);
        back.bringToFront();
        front = back;
        back = oldFront;
        front.animate().alpha(1f).setDuration(CROSSFADE_MS).start();
        oldFront.animate().alpha(0f).setDuration(CROSSFADE_MS).start();
    }

    /**
     * RECORD_AUDIO for the Visualizer (stock doubanfm declares it for the same rhythm): granted to ourselves once
     * with GRANT_RUNTIME_PERMISSIONS (signature, the platform key), as RemoteAutoPair grants its Bluetooth ones.
     */
    private static void grantRecordAudio(Context app) {
        String perm = android.Manifest.permission.RECORD_AUDIO;
        if (app.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) return;
        try {
            app.getPackageManager().grantRuntimePermission(app.getPackageName(), perm, Process.myUserHandle());
            Log.i(TAG, "RECORD_AUDIO granted (for the Visualizer)");
        } catch (Throwable t) {
            Log.w(TAG, "RECORD_AUDIO not granted: " + t);
        }
    }

    /** Media key to the active media session (the stock 88 / 87 / 85). */
    public static void sendMedia(Context app, int code) {
        try {
            AudioManager am = app.getSystemService(AudioManager.class);
            long t = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
            Log.i(TAG, "media key " + code);
        } catch (Throwable e) {
            Log.w(TAG, "media key: " + e);
        }
    }

    /** One full-screen glow: the main colour with a soft radial light of the mask colour (stock two colours). */
    private static final class Glow extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int idx = -1;

        Glow(Context c) {
            super(c);
            setLayerType(LAYER_TYPE_HARDWARE, null);                     // alpha animates on the GPU layer
        }

        void set(int i) {
            idx = i < 0 ? -1 : Math.min(MAIN.length - 1, i);
            shader();
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            shader();
        }

        private void shader() {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || idx < 0) return;
            paint.setShader(new RadialGradient(w * 0.5f, h * 0.55f, Math.max(w, h) * 0.6f,
                    new int[] {MASK[idx], MAIN[idx], darker(MAIN[idx])}, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        }

        private static int darker(int c) {
            return Color.argb(255, // theme: a third of the stock colour, opaque
                    Color.red(c) / 3, Color.green(c) / 3, Color.blue(c) / 3);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (idx < 0) return;
            c.drawRect(0, 0, getWidth(), getHeight(), paint);
        }
    }
}
