// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.AskDialog;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme.Space;

import java.io.File;
import java.util.List;

/**
 * Google services of an installed Lumen OS that keeps them on its data ({@link GoogleKind#LATER}): Settings > About opens it through the projector app
 * (vendors/xgimi/modules/lumen-about). They are off until somebody adds them here. It downloads the package that the list of the image names and asks the root side ({@link GoogleMain}) for the rest,
 * and what it has asked for begins with the next restart.
 */
public final class GoogleActivity extends Activity {
    /** how often the root side is looked at, and for how long it may say nothing at all */
    private static final int TICK_MS = 500, SILENT_TICKS = 40;
    private static final String SERVICE = "init.svc.lumen_gapps_";
    /** what the reader says of files that are not those of the list, which only another download puts right */
    private static final List<String> FILES = List.of("bad:manifest", "bad:zip", "bad:path", "bad:missing", "bad:size", "bad:entry");

    final Handler h = new Handler(Looper.getMainLooper());
    InstallPage page;
    Google.Offer offer;
    /** what the page shows (tests) */
    String screen = "";
    GoogleDownload download;
    private ProgressBar bar;
    private TextView under;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        page = new InstallPage(this);
        offer = InstallActivity.readOffer();
        show();
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        endDownload();
        super.onDestroy();
    }

    private static String said(String property) { return SystemProperties.get(property, ""); }

    /** What is there now, or what the next start brings when somebody has chosen it already. */
    void show() {
        String now = said(GoogleMain.NOW), next = said(GoogleMain.NEXT);
        boolean on = now.startsWith("mounted:");
        if (offer.kind != GoogleKind.LATER || "1".equals(said("ro.gsid.image_running"))) {
            screen("elsewhere", R.string.google_title);
            page.body(getString(offer.kind == GoogleKind.LATER ? R.string.google_later : R.string.google_fixed_off));
            page.buttons(page.button(R.string.btn_close, true, v -> finish()));
        } else if (GoogleMain.WORKING.equals(said(GoogleMain.STATE))) {
            follow();
        } else if (next.equals("off") || next.equals("on") && !on) {
            restart(next.equals("on"));
        } else if (on) {
            screen("on", R.string.google_title);
            page.body(getString(R.string.google_page_on));
            page.buttons(page.button(R.string.btn_close, true, v -> finish()), remove());
        } else if (now.equals("off") || FILES.contains(now)) {
            screen("again", R.string.google_title);
            page.body(getString(now.equals("off") ? R.string.google_page_no_start : R.string.google_page_broken));
            page.buttons(page.button(R.string.google_page_add, true, v -> ask("on")), remove(), close());
        } else if (now.startsWith("bad:")) {
            // the files are right as far as anybody knows, so to add them once more would change nothing
            screen("not now", R.string.google_title);
            page.body(getString(R.string.google_page_not_now));
            page.buttons(restartButton(), remove(), close());
        } else {
            screen("off", R.string.google_title);
            page.body(getString(R.string.google_page_off));
            page.buttons(page.button(R.string.google_page_add, true, v -> ask("on")), close());
        }
    }

    private PillButton remove() { return page.button(R.string.google_page_remove, false, v -> askToRemove()); }

    private PillButton close() { return page.button(R.string.btn_close, false, v -> finish()); }

    /** without a reason, so the boot loader of every projector starts it again. The call comes back when the system is down, so the main thread does not wait for it */
    private PillButton restartButton() {
        PowerManager power = getSystemService(PowerManager.class);
        return page.button(R.string.btn_restart, true, v -> new Thread(() -> power.reboot(null), "restart").start());
    }

    private void askToRemove() {
        Ask card = new Ask(this, LumenTheme.DARK);
        card.confirmLoss(getText(R.string.google_page_remove_title), getString(R.string.google_page_remove_body), getText(R.string.google_page_remove), getText(R.string.btn_cancel), () -> ask("off"));
        AskDialog.show(this, card);
    }

    /** {@code on} asks without a package first: a whole folder may be there still, and then nothing has to be downloaded */
    void ask(String word) {
        SystemProperties.set(GoogleMain.STATE, "");
        SystemProperties.set(GoogleMain.REQUEST, word);
        follow();
    }

    /** The root side at work, until it says how it ended. One that says nothing and does not run any more has failed. */
    private void follow() {
        screen("working", R.string.google_title);
        page.body(getString(R.string.google_page_working));
        bar = page.progress(page.dp(Space.SECTION_GAP_LIVE_DOWNLOAD));
        h.postDelayed(new Runnable() {
            private int silent;

            @Override public void run() {
                if (!screen.equals("working") || isFinishing()) return;
                String state = said(GoogleMain.STATE);
                bar.setProgress(InstallActivity.parse(said(GoogleMain.PCT)) * 10);
                boolean ended = !state.isEmpty() && !state.equals(GoogleMain.WORKING);
                if (ended) ended(state);
                else if (runs()) silent = 0;
                else if (++silent > SILENT_TICKS) failed(GoogleMain.FAILED);
                if (screen.equals("working")) h.postDelayed(this, TICK_MS);
            }
        }, TICK_MS);
    }

    private static boolean runs() { return "running".equals(said(SERVICE + "on")) || "running".equals(said(SERVICE + "off")); }

    private void ended(String state) {
        if (state.equals(GoogleMain.DONE)) show();
        // the root side does not take what this app holds for the package
        else if (state.equals(GoogleMain.MISSING) && Fetch.ready(offer.zip, getFilesDir())) {
            new File(Fetch.folder(getFilesDir()), offer.zip.name).delete();
            failed(Fetch.BAD);
        } else if (state.equals(GoogleMain.MISSING)) load();
        else failed(state);
    }

    void load() {
        screen("download", R.string.dl_title);
        page.body(getString(R.string.dl_body) + " " + getString(R.string.google_page_stay));
        bar = page.progress(page.dp(Space.SECTION_GAP_LIVE_DOWNLOAD));
        under = Look.text(this, "", Look.LINE, Look.TEXT);
        page.add(under, page.margins(0, 0, 0, 0));
        page.buttons(page.button(R.string.btn_cancel, true, v -> { endDownload(); show(); }));
        endDownload();
        download = new GoogleDownload(this, offer.zip, h, new GoogleDownload.Screen() {
            @Override public void at(long done, long total) { InstallActivity.showBytes(bar, under, done, total); }

            @Override public void ended(String why) {
                download = null;
                if (why == null) ask("on");
                else failed(why);
            }
        });
        download.start();
    }

    /** the download of now ends, and what it has is kept for the next one */
    private void endDownload() {
        if (download != null) download.end();
        download = null;
    }

    void failed(String why) {
        SystemProperties.set(GoogleMain.STATE, "");
        screen("failed", R.string.google_title);
        boolean space = why.startsWith(Fetch.SPACE);
        page.body(getString(space ? R.string.google_page_space : Fetch.BAD.equals(why) ? R.string.dl_bad : why.startsWith(Fetch.NET) ? R.string.dl_failed : R.string.google_page_failed));
        String[] room = CheckText.room(why);
        if (room != null) page.body(getString(R.string.chk_need, room[0], room[1]));
        page.buttons(page.button(R.string.btn_retry, true, v -> show()), page.button(R.string.btn_close, false, v -> finish()));
    }

    private void restart(boolean on) {
        screen(on ? "next on" : "next off", R.string.google_title);
        page.body(getString(on ? R.string.google_page_next_on : R.string.google_page_next_off));
        page.buttons(restartButton(), page.button(R.string.btn_not_now, false, v -> finish()));
    }

    /** Another page begins. */
    private void screen(String name, int title) {
        screen = name;
        page.clear();
        page.title(title, false);
    }
}
