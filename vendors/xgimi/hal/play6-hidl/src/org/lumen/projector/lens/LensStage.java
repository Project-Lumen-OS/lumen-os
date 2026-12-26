// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.lens;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.IOException;

import org.lumen.projector.Ui;
import org.lumen.ui.theme.Theme.Motion;

/** The picture of the lens mode: a still or a video that loops, and how one gives way to the next without the screen below. Main thread. */
final class LensStage {
    private static final String TAG = LensMode.TAG;
    static final long CROSSFADE_MS = 1_500;
    private static final long DIP_MS = Motion.MS350, REVEAL_MS = Motion.MS800;

    private FrameLayout root;
    private SurfaceView surface;
    private boolean surfaceReady, closed;
    private View cover;
    private ImageView front, back;
    private Bitmap frontBitmap;
    private MediaPlayer video;
    private boolean videoShown;

    /**
     * Bottom to top: the video surface, the black cover (opaque whenever no video frame shows, so the empty surface
     * never shows the app below), the two stills (cross-fade). What else stands on it comes above them.
     */
    void build(FrameLayout root) {
        Context c = root.getContext();
        surface = new SurfaceView(c);
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                try {
                    surfaceReady = true;
                    if (video != null) video.setDisplay(h);
                } catch (Throwable t) {
                    Log.w(TAG, "surface: " + t);
                }
            }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
            @Override public void surfaceDestroyed(SurfaceHolder h) {
                surfaceReady = false;
                if (video != null) withoutDisplay(video);
            }
        });
        root.addView(surface, full());
        cover = new View(c);
        cover.setBackgroundColor(org.lumen.ui.theme.Theme.Color.BLACK);
        root.addView(cover, full());
        back = still(c);
        front = still(c);
        root.addView(back, full());
        root.addView(front, full());
        this.root = root;
    }

    private static FrameLayout.LayoutParams full() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static ImageView still(Context c) {
        ImageView v = new ImageView(c);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setAlpha(0f);
        return v;
    }

    /** Something shows. */
    boolean shows() { return videoShown || frontBitmap != null; }

    /** The window is gone. */
    void end() {
        closed = true;
        cancelDip();
        releaseVideo();
        front.setImageDrawable(null);
        back.setImageDrawable(null);
        if (frontBitmap != null) { frontBitmap.recycle(); frontBitmap = null; }
    }

    /** A still fades in over whatever shows; then the video below stops and the older still is freed. */
    void show(Bitmap b) {
        cancelDip();
        ImageView in = back, out = front;
        Bitmap old = frontBitmap;
        in.animate().cancel();
        in.setImageBitmap(b);
        in.setAlpha(0f);
        // above the other still, below what stands on the stage
        root.removeView(in);
        root.addView(in, root.indexOfChild(out) + 1, full());
        front = in;
        back = out;
        frontBitmap = b;
        in.animate().alpha(1f).setDuration(CROSSFADE_MS).withEndAction(() -> {
            try {
                if (closed || front != in) return;
                out.setAlpha(0f);
                out.setImageDrawable(null);
                if (old != null && old != frontBitmap) old.recycle();
                releaseVideo();
                cover.setAlpha(1f);
            } catch (Throwable t) {
                Log.w(TAG, "still: " + t);
            }
        }).start();
    }

    /**
     * A video: from a video the cover first fades to black ({@value #DIP_MS} ms, then the switch); from a still it
     * prepares under the still. Revealed at its first frame ({@link #onVideoShown}).
     */
    void play(AssetFileDescriptor afd, boolean muted) {
        cancelDip();
        if (video != null && videoShown && frontBitmap == null) {
            dipVideo = afd;
            dipMuted = muted;
            LensMode.fade(cover, 1f, DIP_MS);
            Ui.main().postDelayed(dipDone, DIP_MS);
            return;
        }
        startVideo(afd, muted);
    }

    /** The next video while the cover fades to black (main thread; a newer item closes it). */
    private AssetFileDescriptor dipVideo;
    private boolean dipMuted;
    private final Runnable dipDone = () -> {
        AssetFileDescriptor a = dipVideo;
        dipVideo = null;
        if (a == null) return;
        if (closed) close(a); else startVideo(a, dipMuted);
    };

    private void cancelDip() {
        Ui.main().removeCallbacks(dipDone);
        close(dipVideo);
        dipVideo = null;
    }

    private void startVideo(AssetFileDescriptor afd, boolean muted) {
        releaseVideo();
        MediaPlayer mp = new MediaPlayer();
        video = mp;
        videoShown = false;
        try {
            mp.setAudioAttributes(LensSound.media(AudioAttributes.CONTENT_TYPE_MOVIE));
            mp.setDataSource(new LensContent.RangeSource(afd));
            mp.setLooping(true);
            mp.setVolume(muted ? 0f : 1f, muted ? 0f : 1f);
            if (surfaceReady) mp.setDisplay(surface.getHolder());
            mp.setOnPreparedListener(m -> {
                try { if (m == video && !closed) m.start(); } catch (Throwable t) { Log.w(TAG, "video start: " + t); }
            });
            mp.setOnInfoListener((m, what, extra) -> {
                try {
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && m == video && !closed) onVideoShown();
                } catch (Throwable t) {
                    Log.w(TAG, "video info: " + t);
                }
                return false;
            });
            mp.setOnErrorListener((m, what, extra) -> {
                Log.w(TAG, "video error " + what + "/" + extra + " (a hardware decoder may be held by another app)");
                if (m == video) releaseVideo();
                return true;
            });
            mp.prepareAsync();
        } catch (Throwable t) {
            Log.w(TAG, "video: " + t);
            releaseVideo();
            close(afd);
        }
    }

    /** First frame on the surface: the cover goes, the still above (if any) fades out. */
    private void onVideoShown() {
        videoShown = true;
        if (frontBitmap != null) {
            cover.animate().cancel();
            cover.setAlpha(0f);
            final ImageView out = front;
            final Bitmap old = frontBitmap;
            frontBitmap = null;
            out.animate().cancel();
            out.animate().alpha(0f).setDuration(CROSSFADE_MS).withEndAction(() -> {
                try {
                    if (frontBitmap == old) return;
                    out.setImageDrawable(null);
                    if (!old.isRecycled()) old.recycle();
                } catch (Throwable t) {
                    Log.w(TAG, "still out: " + t);
                }
            }).start();
        } else {
            LensMode.fade(cover, 0f, REVEAL_MS);
        }
    }

    private void releaseVideo() {
        MediaPlayer mp = video;
        video = null;
        videoShown = false;
        if (mp == null) return;
        withoutDisplay(mp);
        mp.release();
        if (cover != null && frontBitmap == null) {
            cover.animate().cancel();
            cover.setAlpha(1f);
        }
    }

    private static void withoutDisplay(MediaPlayer mp) {
        try {
            mp.setDisplay(null);
        } catch (IllegalStateException e) {
            // failed or released: it draws nothing any more
        }
    }

    static void close(AssetFileDescriptor a) {
        try {
            if (a != null) a.close();
        } catch (IOException e) {
            // only read from
        }
    }
}
