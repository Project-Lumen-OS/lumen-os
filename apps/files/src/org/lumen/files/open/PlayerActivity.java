// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.lumen.files.R;
import org.lumen.files.data.LocalFiles;
import org.lumen.files.model.Kind;
import org.lumen.files.model.Kinds;
import org.lumen.files.ui.Ui;
import org.lumen.icons.Icons;
import org.lumen.ui.theme.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The built-in player of Files (Lumen OS 1.0.4), used only when no installed app plays the type (Кино, VLC
 * and other players take the file first): Android's own MediaPlayer ({@link FilmView}), so it plays what the
 * projector's decoders play (H.264, HEVC, VP9, AV1, AAC, AC-3 / E-AC-3 ... in MP4, MKV, TS, WebM).
 * OK / play-pause: pause or play, LEFT / RIGHT: 10 s back / forward (30 s while held), UP / DOWN: the time
 * bar, BACK: back to Files. A song is followed by the next song of the same folder.
 * 1.0.6: also a file of a network folder, as the intent's data (a NetFilesProvider content:// URI, played
 * through its seekable descriptor); a network song is not followed by the next one.
 */
public class PlayerActivity extends Activity {
    static final String EXTRA_PATH = "path";
    private static final String TAG = "LumenFiles";
    private static final long BAR_MS = 3500;
    private static final int STEP_MS = 10_000, STEP_HELD_MS = 30_000;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ExecutorService mIo = Executors.newSingleThreadExecutor();
    private FilmView mVideo;
    private ImageView mMusic;
    private LinearLayout mBar;
    private TextView mTitle, mTime;
    private ImageView mPaused;
    private ProgressBar mProgress;
    private File mFile;
    private Uri mUri;
    private boolean mAudio, mFailed;
    /** The player does not answer, as when the sound service of the projector hangs. The keys do nothing then but BACK and STOP. */
    private boolean mSilent;
    /** On screen; and whether the user wants it to play then. Android takes the picture of a hidden player away and prepares the file anew. */
    private boolean mShown, mPlays;
    /** Where it was when it was hidden. */
    private int mAt;
    private final Runnable mHideBar = () -> {
        if (mVideo != null && mVideo.isPlaying() && !mAudio && !mSilent) mBar.animate().alpha(0f).setDuration(Theme.Motion.MS250).start();
    };
    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            mVideo.look();
            mMain.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.Color.BLACK);
        mVideo = new FilmView(this, new Film());
        root.addView(mVideo, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        mMusic = new ImageView(this);
        mMusic.setImageResource(R.drawable.lumen_ic_music);
        mMusic.setColorFilter(Ui.TEXT2);
        mMusic.setVisibility(View.GONE);
        root.addView(mMusic, new FrameLayout.LayoutParams(Ui.px(160), Ui.px(160), Gravity.CENTER));
        mBar = new LinearLayout(this);
        mBar.setOrientation(LinearLayout.VERTICAL);
        mBar.setPadding(Ui.px(Ui.SAFE), Ui.px(Theme.Space.PAGE_PAD_V_FILES_BAR), Ui.px(Ui.SAFE), Ui.px(Ui.SAFE));
        mBar.setBackgroundColor(Theme.Color.BLACK_SCRIM_FILES_BAR);
        mTitle = new TextView(this);
        Ui.text(mTitle, Theme.Text.TITLE, Ui.TEXT1);
        mTitle.setSingleLine(true);
        mBar.addView(mTitle);
        mProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        mProgress.setMax(1000);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, Ui.px(8));
        pl.topMargin = Ui.px(Theme.Space.SECTION_GAP_FILES_TOP);
        mBar.addView(mProgress, pl);
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        mTime = new TextView(this);
        Ui.text(mTime, Theme.Text.CAPTION, Ui.TEXT2);
        timeRow.addView(mTime);
        // paused: the pause icon after the time (apps/core/lumen-icons)
        mPaused = Icons.view(this, R.drawable.lumen_ic_pause, 24, ColorStateList.valueOf(Ui.TEXT2));
        mPaused.setVisibility(View.GONE);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(Ui.px(30), Ui.px(30));
        pp.setMarginStart(Ui.px(Theme.Space.ICON_GAP));
        timeRow.addView(mPaused, pp);
        mBar.addView(timeRow);
        root.addView(mBar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);

        Uri data = getIntent().getData();
        String path = getIntent().getStringExtra(EXTRA_PATH);
        File f = path == null ? null : new File(path);
        if (data != null ? !Opener.readable(data) : f == null || !LocalFiles.inPlaces(this, f)) {
            finish();
            return;
        }
        if (data != null) play(data);
        else play(f);
    }

    /** What the player says. */
    private final class Film implements FilmView.Listener {
        @Override public void ready() {
            if (mFailed) {                                   // the picture came back, and the file could be opened this time
                mFailed = false;
                mTime.setText("");
            }
            if (mAt > 0) mVideo.seekTo(mAt);
            if (mShown && mPlays) mVideo.start();
            showBar();
        }

        @Override public void changed() {
            if (!mShown) keepPlace();
            updateTime();
        }

        @Override public void ended() {
            if (mAudio && mFile != null) nextSong();
            else finish();
        }

        @Override public void failed(int what, int extra) {
            Log.w(TAG, "player " + (mFile != null ? mFile : mUri) + ": error " + what + " / " + extra);
            mFailed = true;
            say(R.string.files_play_failed);
        }

        @Override public void answers(boolean yes) {
            mSilent = !yes;
            if (mFailed) return;
            if (mSilent) {
                say(R.string.files_play_silent);
            } else {
                mTime.setText("");
                showBar();
            }
        }
    }

    /** In place of the time, and it stays. */
    private void say(int text) {
        mTime.setText(getString(text));
        mPaused.setVisibility(View.GONE);
        mBar.animate().cancel();
        mBar.setAlpha(1f);
    }

    /** A network file: its name is the URI's last segment. */
    private void play(Uri u) {
        mUri = u;
        mFile = null;
        fromTheStart();
        String name = Opener.name(u);
        mAudio = Kinds.of(name) == Kind.MUSIC;
        mMusic.setVisibility(mAudio ? View.VISIBLE : View.GONE);
        mTitle.setText(name);
        mTime.setText("");
        mPaused.setVisibility(View.GONE);
        mProgress.setProgress(0);
        mVideo.open(u);
        showBar();
    }

    private void play(File f) {
        mFile = f;
        fromTheStart();
        mAudio = Kinds.of(f.getName()) == Kind.MUSIC;
        mMusic.setVisibility(mAudio ? View.VISIBLE : View.GONE);
        mTitle.setText(f.getName());
        mTime.setText("");
        mPaused.setVisibility(View.GONE);
        mProgress.setProgress(0);
        mVideo.open(Uri.fromFile(f));
        showBar();
    }

    private void fromTheStart() {
        mFailed = false;
        mPlays = true;
        mAt = 0;
    }

    private void nextSong() {
        final File cur = mFile;
        mIo.execute(() -> {
            List<File> songs = new ArrayList<>();
            songs.addAll(LocalFiles.same(cur.getParentFile(), Kind.MUSIC));
            int i = songs.indexOf(cur);
            File next = i >= 0 && i + 1 < songs.size() ? songs.get(i + 1) : null;
            mMain.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (next == null) finish();
                else play(next);
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        mShown = true;
        if (mPlays && !mFailed) mVideo.start();              // as soon as it is ready, if it is not yet
        mMain.post(mTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        mShown = false;
        mMain.removeCallbacks(mTick);
        keepPlace();
        mVideo.pause();
    }

    private void keepPlace() {
        if (mVideo.getCurrentPosition() > 0) mAt = mVideo.getCurrentPosition();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mMain.removeCallbacksAndMessages(null);
        mIo.shutdownNow();
        mVideo.close();
    }

    @Override
    public boolean onKeyDown(int k, KeyEvent e) {
        boolean rtl = getWindow().getDecorView().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int step = e.getRepeatCount() > 0 ? STEP_HELD_MS : STEP_MS;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (e.getRepeatCount() == 0) togglePause();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (!mVideo.isPlaying()) togglePause();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (mVideo.isPlaying()) togglePause();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                seek(rtl && k == KeyEvent.KEYCODE_DPAD_RIGHT ? -step : step);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                seek(rtl && k == KeyEvent.KEYCODE_DPAD_LEFT ? step : -step);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_INFO:
                showBar();
                return true;
            case KeyEvent.KEYCODE_MEDIA_STOP:
                finish();
                return true;
            default:
                return super.onKeyDown(k, e);
        }
    }

    private void togglePause() {
        if (mFailed || mSilent) return;
        mPlays = !mVideo.isPlaying();
        if (mPlays) mVideo.start();
        else mVideo.pause();
        showBar();
    }

    private void seek(int deltaMs) {
        if (mFailed || mSilent || !mVideo.isReady()) return;
        int d = mVideo.getDuration();
        int to = Math.max(0, mVideo.getCurrentPosition() + deltaMs);
        if (d > 0) to = Math.min(to, Math.max(0, d - 1000));
        mVideo.seekTo(to);
        showBar();
    }

    private void showBar() {
        updateTime();
        mBar.animate().cancel();
        mBar.setAlpha(1f);
        mMain.removeCallbacks(mHideBar);
        mMain.postDelayed(mHideBar, BAR_MS);
    }

    private void updateTime() {
        if (mFailed || mSilent) return;
        int d = mVideo.getDuration(), p = mVideo.getCurrentPosition();
        if (d <= 0) return;
        mProgress.setProgress((int) (1000L * p / d));
        mTime.setText(time(p) + " / " + time(d));
        mPaused.setVisibility(mVideo.isPlaying() ? View.GONE : View.VISIBLE);
    }

    private static String time(int ms) {
        int s = ms / 1000, h = s / 3600, m = s / 60 % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", m, s % 60);
    }
}
