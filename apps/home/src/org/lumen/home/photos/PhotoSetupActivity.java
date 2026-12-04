// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import org.lumen.home.R;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.page.PaneProgress;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.TwoPane;
import org.lumen.ui.theme.Theme;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.EnumMap;
import java.util.Map;

/**
 * "Photos for the screensaver", in the shared two-pane page (lumen-ui TwoPane): on the left what the screensaver does
 * with the photos, that the copies stay on this projector and how many there are; on the right where to take them
 * from (a USB stick or the projector's own storage) and Remove all photos. Opened from the screensaver
 * settings of the quick menu (Choose photos) and from Android's screen saver list (the dream's settings). Which
 * screen, actions and focus is {@link PhotoView}; the job runs in the process ({@link PhotoJob}), so HOME does not
 * lose it. Follows the light / dark theme live.
 */
public final class PhotoSetupActivity extends Activity implements PhotoJob.Listener {
    private static final String SEP = "  \u00b7  ";

    private PhotoJob job;
    private ThemeFade theme;
    private Palette pal;
    private TwoPane page;
    private PhotoView shown;
    private boolean confirm;
    private PhotoView.Action refocus;
    private PaneProgress progress;
    private final EnumMap<PhotoView.Action, PaneRow> rows = new EnumMap<>(PhotoView.Action.class);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        job = PhotoJob.get(this);
        pal = LumenTheme.palette(this);
        theme = ThemeFade.activity(this, p -> {
            pal = p;
            if (shown != null) build(focused());
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        job.addListener(this);
        theme.start();
        shown = null;
        render();
    }

    @Override
    protected void onStop() {
        job.removeListener(this);
        theme.stop();
        super.onStop();
    }

    @Override
    public void onPhotosChanged() {
        if (!isFinishing() && !isDestroyed()) render();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (shown == null) {
            super.onBackPressed();
            return;
        }
        switch (shown.back()) {
            case CANCEL:
                job.cancel();
                return;
            case START:
                confirm = false;
                refocus = shown.screen == PhotoView.Screen.CONFIRM_REMOVE ? PhotoView.Action.REMOVE : null;
                job.reset();
                render();
                return;
            default:
                super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ screens
    private PhotoView.State state() {
        PhotoView.State s = job.state();
        if (s != PhotoView.State.IDLE) confirm = false;
        return confirm ? PhotoView.State.CONFIRM_REMOVE : s;
    }

    private void render() {
        PhotoView v = PhotoView.of(state(), job.count());
        if (shown != null && v.screen == shown.screen && v.actions.equals(shown.actions)) {
            updateProgress();
            return;
        }
        shown = v;
        PhotoView.Action f = refocus != null && v.actions.contains(refocus) ? refocus : v.focus;
        refocus = null;
        build(f);
    }

    private PhotoView.Action focused() {
        PhotoView.Action a = rowWithFocus();
        return a != null ? a : shown.focus;
    }

    /** The row that has the focus now; null while none has it (the page is still coming up). */
    private PhotoView.Action rowWithFocus() {
        for (Map.Entry<PhotoView.Action, PaneRow> e : rows.entrySet()) if (e.getValue().isFocused()) return e.getKey();
        return null;
    }

    private Drawable icon(int res) {
        return getDrawable(res);
    }

    private void build(PhotoView.Action focus) {
        page = new TwoPane(this, pal);
        rows.clear();
        progress = null;
        CharSequence crumb = getString(R.string.photos_crumb) + SEP + getString(R.string.photos_dream_label);
        page.footer(icon(R.drawable.lumen_ic_info), getString(R.string.photos_footer));
        switch (shown.screen) {
            case SAVING:
                guideStart(crumb);
                progress = page.progress();
                updateProgress();
                row(PhotoView.Action.CANCEL, R.drawable.lumen_ic_close, R.string.photos_cancel, 0);
                break;
            case DONE:
                page.guide(crumb, getString(R.string.photos_done_title), getString(R.string.photos_done_text));
                count();
                row(PhotoView.Action.DONE, R.drawable.lumen_ic_check, R.string.photos_done, 0);
                break;
            case FAILED:
                page.guide(crumb, getString(R.string.photos_failed_title), getString(failureText(job.failure())));
                row(PhotoView.Action.RETRY, R.drawable.lumen_ic_refresh, R.string.photos_retry, 0);
                row(PhotoView.Action.CLOSE, R.drawable.lumen_ic_close, R.string.photos_close, 0);
                break;
            case CONFIRM_REMOVE:
                page.guide(crumb, getString(R.string.photos_remove_title), getString(R.string.photos_remove_text));
                count();
                row(PhotoView.Action.REMOVE_YES, R.drawable.lumen_ic_delete, R.string.photos_remove_yes, 0);
                row(PhotoView.Action.CANCEL, R.drawable.lumen_ic_close, R.string.photos_cancel, 0);
                break;
            case START:
            default:
                guideStart(crumb);
                row(PhotoView.Action.USB, R.drawable.lumen_ic_usb, R.string.photos_usb, R.string.photos_usb_sub);
                if (shown.actions.contains(PhotoView.Action.REMOVE)) {
                    row(PhotoView.Action.REMOVE, R.drawable.lumen_ic_delete, R.string.photos_remove, 0);
                }
                row(PhotoView.Action.CLOSE, R.drawable.lumen_ic_close, R.string.photos_close, 0);
                break;
        }
        setContentView(page);
        PaneRow f = rows.get(focus);
        if (f == null) f = rows.get(shown.focus);
        if (f != null) {
            final View v = f;
            v.post(v::requestFocus);
        }
    }

    /** The left side of START and SAVING: what the screensaver does with the photos (the disclosure) and how many. */
    private void guideStart(CharSequence crumb) {
        page.guide(crumb, getString(R.string.photos_title), getString(R.string.photos_intro));
        count();
    }

    private void count() {
        int n = job.count();
        page.meta(getString(R.string.photos_count), n > 0 ? String.valueOf(n) : getString(R.string.photos_none));
    }

    private PaneRow row(PhotoView.Action a, int icon, int label, int sub) {
        PaneRow r = page.row(icon(icon), getString(label), sub == 0 ? null : getString(sub));
        r.setOnClickListener(v -> safe(() -> act(a)));
        rows.put(a, r);
        return r;
    }

    private void act(PhotoView.Action a) {
        switch (a) {
            case USB:
                job.startUsb();
                break;
            case REMOVE:
                confirm = true;
                render();
                break;
            case REMOVE_YES:
                confirm = false;
                job.removeAll();
                render();
                break;
            case CANCEL:
                if (confirm) {
                    confirm = false;
                    refocus = PhotoView.Action.REMOVE;
                    render();
                } else {
                    job.cancel();
                }
                break;
            case RETRY:
                job.startUsb();
                break;
            case DONE:
                job.reset();
                break;
            case CLOSE:
            default:
                job.reset();
                finish();
                break;
        }
    }

    private void updateProgress() {
        if (progress == null) return;
        progress.set(getString(R.string.photos_saving), job.total() > 0
                ? getString(R.string.photos_saving_step, job.done(), job.total()) : "",
                PhotoView.progress(job.done(), job.total()));
    }

    private static void safe(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.w(PhotoJob.TAG, "click: " + t);
        }
    }

    private static int failureText(PhotoView.Failure f) {
        if (f == null) return R.string.photos_err_failed;
        switch (f) {
            case FULL: return R.string.photos_err_full;
            case NO_USB_PHOTOS: return R.string.photos_err_usb;
            case FAILED:
            default: return R.string.photos_err_failed;
        }
    }

    /** `dumpsys activity org.lumen.home/.photos.PhotoSetupActivity`: the emulator walk reads this line. */
    @Override
    public void dump(String prefix, FileDescriptor fd, PrintWriter w, String[] args) {
        super.dump(prefix, fd, w, args);
        StringBuilder r = new StringBuilder();
        for (PhotoView.Action a : rows.keySet()) r.append(r.length() == 0 ? "" : ",").append(a);
        PhotoView.Action f = rowWithFocus();
        w.println("lumen.photos screen=" + (shown == null ? "-" : shown.screen) + " focus=" + (f == null ? "-" : f)
                + " rows=" + r + " count=" + job.count()
                + " done=" + job.done() + " total=" + job.total() + " failure=" + job.failure());
    }
}
