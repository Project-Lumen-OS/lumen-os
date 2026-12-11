// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.service.dreams.DreamService;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.home.R;
import org.lumen.home.sky.DreamClock;
import org.lumen.home.weather.Weather;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Alpha;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Space;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.List;

/**
 * The photo screensavers' one show ({@link PhotoDreamService} Photos, {@link GalleryDreamService} Gallery): the photos
 * of a {@link PhotoStore} full screen in a shuffled order, each drifting slowly for {@code PHOTO_SLOT} and changing
 * with one plain cross fade ({@link PhotoShowView}), the screensavers' clock with date and temperature ({@link
 * DreamClock}) in one bottom corner and the photo's caption (a title line and a small line) in the other. The photos
 * are read from Home's own folder (and, for the Gallery, from a plugged-in stick: {@link #photos}); no network here; the
 * list is read again after every round and, while empty,
 * every minute. Without photos it shows the clock and a line of the screensaver's own. After 5 minutes it dims like
 * the living sky. Not interactive: any key wakes the projector (DreamService default).
 */
public abstract class PhotoShowDream extends DreamService {
    private static final int BG = Color.NIGHT_BG;
    private static final int CAPTION = Palette.alpha(Color.NIGHT_TEXT, Alpha.MUTED_SKY);
    private static final long DIM_AFTER_MS = 5 * 60_000L, DIM_MS = 4000;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    /** The saved photos this screensaver shows. */
    protected abstract PhotoStore store();

    /** The clock bottom right (the caption bottom left, as Google TV's ambient mode), else the other way round. */
    protected abstract boolean clockAtEnd();

    /** The line shown without photos. */
    protected abstract int emptyText();

    /** The caption of a photo: {title, small line}; an empty one is hidden. */
    protected abstract String[] caption(PhotoIndex.Entry e);

    /** The screensaver starts (a subclass may look after its photos). */
    protected void started() {}

    /**
     * The photos of one round, each with its file (loader thread): the saved photos of {@link #store()}; the Gallery
     * mixes more in ({@link PhotoMix}).
     */
    protected List<PhotoMix.Item> photos() {
        return PhotoMix.of(store());
    }

    /** Month and year a photo was taken, in the locale's words; nothing when unknown (the Photos caption). */
    protected static String taken(PhotoIndex.Entry e) {
        String s = "";
        if (e.taken > 0) {
            java.util.Locale loc = java.util.Locale.getDefault();
            s = new java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(loc, "MMMMy"), loc)
                    .format(new java.util.Date(e.taken));
            if (!s.isEmpty()) s = s.substring(0, 1).toUpperCase(loc) + s.substring(1);
        }
        return s;
    }

    private final Handler mH = new Handler(Looper.getMainLooper());
    private HandlerThread mLoaderThread;
    private Handler mLoader;
    private PhotoShowView mShow;
    private DreamClock mClock;
    private TextView mTitle, mCaption, mEmpty;
    private View mDim;
    private int mW, mH2;
    private List<PhotoMix.Item> mOrder;
    private volatile int mNext, mShown;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        mW = Math.max(dm.widthPixels, dm.heightPixels);
        mH2 = Math.min(dm.widthPixels, dm.heightPixels);
        float scale = mW / 1920f;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        mShow = new PhotoShowView(this);
        root.addView(mShow, new FrameLayout.LayoutParams(MATCH, MATCH));

        mClock = new DreamClock(this, scale);
        root.addView(mClock.bottomScrim(BG), new FrameLayout.LayoutParams(MATCH, MATCH));   // the sky's band
        boolean end = clockAtEnd();
        mClock.addTo(root, end);

        LinearLayout cap = new LinearLayout(this);
        cap.setOrientation(LinearLayout.VERTICAL);
        cap.setGravity(end ? Gravity.START : Gravity.END);
        mTitle = new TextView(this);
        mClock.style(mTitle, Theme.Text.BODY, true, Color.NIGHT_TEXT);
        mCaption = new TextView(this);
        mClock.style(mCaption, Theme.Text.CAPTION, true, CAPTION);
        for (TextView t : new TextView[] {mTitle, mCaption}) {
            t.setMaxWidth(mClock.px(Theme.Size.DREAM_CAPTION_W));
            t.setEllipsize(TextUtils.TruncateAt.END);
        }
        cap.addView(mTitle, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(WRAP, WRAP);
        sl.topMargin = mClock.px(Space.TEXT_GAP);
        cap.addView(mCaption, sl);
        FrameLayout.LayoutParams capl = new FrameLayout.LayoutParams(WRAP, WRAP,
                Gravity.BOTTOM | (end ? Gravity.START : Gravity.END));
        if (end) capl.setMarginStart(mClock.px(Space.EDGE_SKY_CAPL_A));
        else capl.setMarginEnd(mClock.px(Space.EDGE_SKY_CAPL_A));
        capl.bottomMargin = mClock.px(end ? Space.EDGE : Space.EDGE_SKY_CAPL);
        root.addView(cap, capl);

        mEmpty = new TextView(this);
        mClock.style(mEmpty, Theme.Text.BODY, true, Color.NIGHT_BODY);
        mEmpty.setSingleLine(false);                      // a long language wraps, centred
        mEmpty.setGravity(Gravity.CENTER);
        mEmpty.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        mEmpty.setMaxWidth(mClock.px(Theme.Size.DREAM_TEXT_W));
        mEmpty.setText(emptyText());
        mEmpty.setVisibility(View.GONE);
        root.addView(mEmpty, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));

        mDim = new View(this);
        mDim.setBackgroundColor(BG);
        mDim.setAlpha(0f);
        root.addView(mDim, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (mShow == null) return;
        mLoaderThread = new HandlerThread("lumen-home-photodream", Process.THREAD_PRIORITY_BACKGROUND);
        mLoaderThread.start();
        mLoader = new Handler(mLoaderThread.getLooper());
        mDim.animate().cancel();
        mDim.setAlpha(0f);
        mShow.setRunning(true);
        try {
            started();
        } catch (Throwable t) {
            Log.w(PhotoJob.TAG, "screensaver start: " + t);
        }
        load(true);
        mMinute.run();
        mH.postDelayed(mDimRun, DIM_AFTER_MS);
    }

    @Override
    public void onDreamingStopped() {
        stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void stop() {
        mH.removeCallbacksAndMessages(null);
        if (mShow != null) mShow.setRunning(false);
        if (mLoaderThread != null) {
            mLoaderThread.quitSafely();
            mLoaderThread = null;
            mLoader = null;
        }
    }

    /**
     * Reads the saved photos on the loader thread and starts the show with a new order ({@code start}: the screensaver
     * starts; else a round ended or the minute found none yet, and the show goes on with the new list).
     */
    private void load(boolean start) {
        final Handler loader = mLoader;
        if (loader == null) return;
        loader.post(() -> {
            List<PhotoMix.Item> order = PhotoIndex.order(photos(), System.currentTimeMillis());
            mH.post(() -> {
                if (mLoader == null) return;
                boolean was = mOrder != null && !mOrder.isEmpty();
                mOrder = order;
                mNext = 0;
                mEmpty.setVisibility(order.isEmpty() ? View.VISIBLE : View.GONE);
                if (start || !was) Log.i(PhotoJob.TAG, getClass().getSimpleName() + ": " + order.size() + " photos");
                if (!order.isEmpty()) nextPhoto();
            });
        });
    }

    /** Decodes the next photo on the loader thread, shows it, and asks for the one after in PHOTO_SLOT. */
    private void nextPhoto() {
        final Handler loader = mLoader;
        final List<PhotoMix.Item> order = mOrder;
        if (loader == null || order == null || order.isEmpty()) return;
        if (mNext >= order.size()) {                          // a round is over: the next one with the list as it is now
            load(false);
            return;
        }
        final int tries = order.size();
        loader.post(() -> {
            for (int i = 0; i < tries; i++) {
                final PhotoMix.Item e = order.get(mNext % order.size());
                final int slot = mShown + i;
                mNext++;
                Bitmap b = decode(e);
                if (b == null) continue;                      // a broken copy is skipped
                mH.post(() -> {
                    if (mShow == null) return;
                    mShow.show(b, slot);
                    mShown++;
                    showCaption(caption(e.entry));
                    mH.postDelayed(this::nextPhoto, KenBurns.SLOT_MS);
                });
                return;
            }
        });
    }

    private Bitmap decode(PhotoMix.Item e) {
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(e.file), (dec, info, src) -> {
                int[] sz = PhotoSize.cover(info.getSize().getWidth(), info.getSize().getHeight(), mW, mH2, KenBurns.ZOOM);
                dec.setTargetSize(sz[0], sz[1]);
            });
        } catch (Throwable t) {
            Log.w(PhotoJob.TAG, "screensaver: " + e.entry.file + ": " + t);
            return null;
        }
    }

    private void showCaption(String[] lines) {
        TextView[] views = {mTitle, mCaption};
        for (int i = 0; i < views.length; i++) {
            String s = lines != null && i < lines.length && lines[i] != null ? lines[i] : "";
            views[i].setText(s);
            views[i].setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
            views[i].setAlpha(0f);
            views[i].animate().alpha(1f).setDuration(KenBurns.FADE_MS).start();
        }
    }

    private final Runnable mDimRun = () -> {
        if (mDim != null) mDim.animate().alpha(Alpha.DIM_SKY).setDuration(DIM_MS).start();
    };

    /** Every minute, on the minute: the date line with the temperature. */
    private final Runnable mMinute = new Runnable() {
        @Override
        public void run() {
            Weather.Now n;
            try {
                n = Weather.current(PhotoShowDream.this);
            } catch (Throwable t) {
                n = null;
            }
            if (mClock != null) mClock.update(n);
            if (mOrder != null && mOrder.isEmpty()) load(false);     // none yet: the refresh may have brought some
            long now = System.currentTimeMillis();
            mH.postDelayed(this, 60_000L - now % 60_000L + 200);
        }
    };

    /** `dumpsys dreams` (the running dream): the emulator walk reads this line. */
    @Override
    protected void dump(FileDescriptor fd, PrintWriter w, String[] args) {
        w.println("lumen.photodream photos=" + (mOrder == null ? -1 : mOrder.size()) + " shown=" + mShown
                + " empty=" + (mEmpty != null && mEmpty.getVisibility() == View.VISIBLE)
                + " clock=" + (clockAtEnd() ? "end" : "start")
                + " title=" + (mTitle == null ? "" : mTitle.getText())
                + " caption=" + (mCaption == null ? "" : mCaption.getText()));
    }
}
