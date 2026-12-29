// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.IOException;
import java.util.function.Consumer;

/**
 * The picture of the built-in player, and behind it Android's MediaPlayer on a thread of its own. Every call of that player, even the
 * question where it is, waits for the sound service of the projector, and when that one hangs it never comes back. Android's VideoView
 * makes them on the main thread, and Android closed Files over it. Here only the thread of the player waits. The screen has what the player
 * said last, and is told when it has not answered for {@link #ANSWER_MS} and when it does again. Why it does not, nobody here knows: a server
 * that is gone or a drive that wakes up can hold it too.
 *
 * <p>Main thread only, but for the part at the end.
 */
final class FilmView extends SurfaceView {
    interface Listener {
        /** The film can begin. It does not by itself. */
        void ready();
        /** {@link #isPlaying}, {@link #getCurrentPosition} and {@link #getDuration} are new. */
        void changed();
        void ended();
        void failed(int what, int extra);
        /** Whether the player answers, whenever that changes. */
        void answers(boolean yes);
    }

    static final long ANSWER_MS = 5_000;
    private static final String TAG = "LumenFiles";
    private static final AudioAttributes FILM = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final HandlerThread mThread = new HandlerThread("lumen-files-film");
    private final Handler mWork;
    private final Listener mListener;
    private Uri mUri;
    private boolean mSurface, mReady, mPlaying, mSilent, mClosed;
    private int mAt, mLength = -1, mWidth, mHeight;
    /** The film that counts. What comes from one before it is late. */
    private int mFilm;
    /** The calls that were asked for, and those that have come back. */
    private int mAsked, mAnswered;
    private final Runnable mLate = this::late;

    FilmView(Context c, Listener listener) {
        super(c);
        mListener = listener;
        mSound = c.getSystemService(AudioManager.class);
        mThread.start();
        mWork = new Handler(mThread.getLooper());
        getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                mSurface = true;
                open();
            }

            @Override public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {}

            /** The player lets go of the picture a moment later: the film is paused by then, and to wait for it here is what must not be. */
            @Override public void surfaceDestroyed(SurfaceHolder h) {
                mSurface = false;
                forget();
                ask(FilmView.this::release);
            }
        });
        setFocusable(true);
        setFocusableInTouchMode(true);
        requestFocus();
    }

    /** Plays nothing yet: {@link Listener#ready} comes when it can. Whenever the picture comes back the file is opened anew. */
    void open(Uri film) {
        mUri = film;
        open();
    }

    private void open() {
        if (mUri == null || !mSurface) return;
        forget();
        int film = mFilm;
        Uri uri = mUri;
        Surface to = getHolder().getSurface();
        ask(() -> {
            release();
            prepare(film, uri, to);
        });
    }

    void start() {
        if (!mReady) return;
        mPlaying = true;
        tell(MediaPlayer::start);
    }

    void pause() {
        if (!mReady) return;
        mPlaying = false;
        tell(p -> {
            if (p.isPlaying()) p.pause();
        });
    }

    void seekTo(int ms) {
        if (!mReady) return;
        mAt = ms;
        tell(p -> p.seekTo(ms));
    }

    /** Asks the player where it is, for {@link Listener#changed}, and before the film is ready whether it answers at all. */
    void look() {
        if (mAnswered == mAsked) tell(p -> {});
    }

    /** The screen goes away. The thread ends when the player has let go of the file, whenever that is. */
    void close() {
        forget();
        ask(this::release);
        mClosed = true;
        mMain.removeCallbacksAndMessages(null);
        mThread.quitSafely();
    }

    boolean isReady() { return mReady; }
    boolean isPlaying() { return mPlaying; }
    int getCurrentPosition() { return mAt; }
    /** -1: not known. */
    int getDuration() { return mLength; }

    private void forget() {
        mFilm++;
        mReady = mPlaying = false;
        mAt = 0;
        mLength = -1;
    }

    private void tell(Consumer<MediaPlayer> call) {
        ask(() -> {
            if (mPrepared) call.accept(mPlayer);
        });
    }

    private void ask(Runnable call) {
        if (mClosed) return;
        if (mAnswered == mAsked) mMain.postDelayed(mLate, ANSWER_MS);
        int number = ++mAsked;
        mWork.post(() -> {
            try {
                call.run();
            } catch (IllegalStateException e) {
                Log.w(TAG, "player: " + e);                      // it failed meanwhile, and says so itself
            }
            State now = state();
            mMain.post(() -> answered(number, now));
        });
    }

    private void answered(int number, State now) {
        if (mClosed) return;
        mAnswered = number;
        mMain.removeCallbacks(mLate);
        if (mAnswered != mAsked) mMain.postDelayed(mLate, ANSWER_MS);
        if (mSilent) {
            mSilent = false;
            mListener.answers(true);
        }
        if (mAnswered == mAsked && mReady && now != null) take(now);    // else it does not know yet what was asked since
    }

    private void take(State now) {
        mPlaying = now.playing;
        mAt = now.at;
        mLength = now.length;
        mListener.changed();
    }

    private void late() {
        Log.w(TAG, "the player has not answered for " + ANSWER_MS + " ms");
        mSilent = true;
        mListener.answers(false);
    }

    private void size(int width, int height) {
        if (width <= 0 || height <= 0) return;
        mWidth = width;
        mHeight = height;
        getHolder().setFixedSize(width, height);
        requestLayout();
    }

    /** As large as the screen lets a picture of this shape be. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
        if (mWidth > 0 && mHeight > 0) {
            if (mWidth * h < w * mHeight) w = h * mWidth / mHeight;
            else h = w * mHeight / mWidth;
        }
        setMeasuredDimension(w, h);
    }

    // ------------------------------------------------------------------ the thread of the player

    private static final class State {
        final boolean playing;
        final int at, length;

        State(MediaPlayer p) {
            playing = p.isPlaying();
            at = p.getCurrentPosition();
            length = p.getDuration();
        }
    }

    private final AudioManager mSound;
    private final AudioFocusRequest mFocus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(FILM).build();
    private MediaPlayer mPlayer;
    private boolean mPrepared;

    private void prepare(int film, Uri uri, Surface to) {
        mSound.requestAudioFocus(mFocus);
        MediaPlayer p = mPlayer = new MediaPlayer();
        p.setOnPreparedListener(mp -> {
            mPrepared = true;
            State now = state();
            int width = mp.getVideoWidth(), height = mp.getVideoHeight();
            say(film, () -> {
                size(width, height);
                mReady = true;
                if (now != null) take(now);
                mListener.ready();
            });
        });
        p.setOnVideoSizeChangedListener((mp, width, height) -> say(film, () -> size(width, height)));
        p.setOnCompletionListener(mp -> {
            mSound.abandonAudioFocusRequest(mFocus);
            say(film, mListener::ended);
        });
        p.setOnErrorListener((mp, what, extra) -> {
            fail(film, what, extra);
            return true;
        });
        try {
            p.setDataSource(getContext(), uri);
            p.setSurface(to);
            p.setAudioAttributes(FILM);
            p.prepareAsync();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "cannot open " + uri + ": " + e);
            fail(film, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0);
        }
    }

    private void fail(int film, int what, int extra) {
        mPrepared = false;
        say(film, () -> {
            forget();
            mListener.failed(what, extra);
        });
    }

    /** For the main thread, if this film still counts there. */
    private void say(int film, Runnable what) {
        mMain.post(() -> {
            if (film == mFilm) what.run();
        });
    }

    /** null: there is no film, or it failed meanwhile. */
    private State state() {
        try {
            return mPrepared ? new State(mPlayer) : null;
        } catch (IllegalStateException e) {
            return null;
        }
    }

    private void release() {
        if (mPlayer == null) return;
        mPrepared = false;
        mPlayer.reset();
        mPlayer.release();
        mPlayer = null;
        mSound.abandonAudioFocusRequest(mFocus);
    }
}
