// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.text.SpannableStringBuilder;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.icons.IconStatus;
import org.lumen.icons.IconText;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import org.lumen.ui.theme.Theme.Size;

/**
 * "Install Lumen OS": welcome with the Google services choice -> (the Google download when yes) -> Check (read-only,
 * root side) -> what will happen -> Install -> a second, explicit confirmation (erase everything) -> progress ->
 * Restart. The activity never writes anything on the projector itself: it sets sys.lumen.dsu.google (the choice),
 * sys.lumen.dsu.request (and .confirm = the plan id it showed, .fwcopy = the plan id the user allowed the copy of the
 * XGIMI files for) and follows sys.lumen.dsu.*. The only files it writes
 * are its own (the saved choice, the download) in its files folder and the technical report for help in its external
 * files folder ({@link #saveForHelp}). The "i" of every screen opens About.
 *
 * Details on screen are plain words only (CheckText): the engine's technical lines go to the saved report for help
 * (adb pull /sdcard/Android/data/org.lumen.dsuinstall/files/), never onto the screen.
 *
 * From the confirmed Install on, the install and its end run on WriteActivity (its own task in lock task mode), and
 * the remote can no longer leave or close that screen by accident (InstallLock): Back and every other key that
 * could close or cover it are eaten here, Home and the other apps are refused by the system's lock task mode, and the
 * Z9X projector app and Lumen Home ignore their keys while the state is the writing state. The error screen gives
 * the keys back; the success screen keeps the lock and offers only Restart. The install itself runs as root in the
 * image's init service and goes on whether this screen is shown or not.
 */
public class InstallActivity extends Activity {
    static final String TAG = "LumenDsuInstall";
    static final String P = "sys.lumen.dsu.";
    final Handler h = new Handler(Looper.getMainLooper());
    LinearLayout col;
    String screen = "intro", planId = "";
    /** the plan id the user allowed the copy of the XGIMI files for in the dialog ("" = not asked or not allowed) */
    String fwAllowedFor = "";
    TextView stepText;
    ProgressBar bar;
    Google.Offer offer;
    boolean googleOn;
    /**
     * The statistics switch of this screen (2026-12-15): starts with the choice made in the app on the XGIMI
     * system (persist.lumen.choice.stats, lumen_carry.sh choice), goes with the install to the installed system's first
     * start (Engine.STATS_CHOICE, misc) and decides the one ping of this app, at Restart after the install.
     */
    boolean statsOn;
    /** Restart was pressed: the ping and the restart request are on their way */
    boolean restarting;
    volatile boolean cancelDownload;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setDefaultFocusHighlightEnabled(false);   // a screen without buttons (progress) focuses the scroller itself
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(dp(Space.PAGE_PAD_H_LIVE), dp(Space.PAGE_PAD_V_LIVE_COL_A), dp(Space.PAGE_PAD_H_LIVE), dp(Space.PAGE_PAD_V_LIVE_COL));
        sv.addView(col);
        sv.setBackgroundColor(Look.BG);
        setContentView(sv);
        offer = readOffer();
        googleOn = Google.shown(offer, Google.load(getFilesDir()));
        statsOn = getSharedPreferences("lumen_dsu", MODE_PRIVATE).getBoolean("stats", org.lumen.stats.Device.statsDefault());
        first();
    }

    /** The Google services offer of this trial, from the same properties and allow-list the root side reads. */
    static Google.Offer readOffer() {
        String allow = null;
        try {
            File f = new File(Google.ALLOW);
            if (f.isFile()) allow = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            allow = null;
        }
        return Google.offer(SystemProperties.get("ro.lumen.gms", ""), SystemProperties.get("sys.lumen.gapps_addon", ""), allow,
                new File(Google.BOOT_SCRIPT).exists());
    }

    /** The first screen (WriteActivity shows its own). */
    void first() {
        String st = SystemProperties.get(P + "state", "");
        if (!"1".equals(SystemProperties.get("ro.gsid.image_running", ""))) showNotDsu();
        else if (InstallLock.WRITING.equals(st) || InstallLock.DONE.equals(st)) toWriteScreen();
        else showIntro();
    }

    /** The install and its end are shown by WriteActivity (its own task, locked); this screen closes. */
    void toWriteScreen() {
        try {
            startActivity(new Intent(this, WriteActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        } catch (RuntimeException e) {
            // never without a progress screen: shown here without the system lock (the keys are still eaten)
            Log.w(TAG, "WriteActivity: " + e);
            if (InstallLock.DONE.equals(SystemProperties.get(P + "state", ""))) showDone();
            else showProgress();
        }
    }

    /** The lock's key rule (InstallLock.eats): on the progress and success screens no key closes or covers them. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (InstallLock.eats(screen, e.getKeyCode())) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) Log.i(TAG, "install screen: key " + e.getKeyCode() + " ignored");
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onBackPressed() {
        if (InstallLock.lockedScreen(screen)) return;   // also a Back that does not come from a key
        super.onBackPressed();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK && "download".equals(screen)) { cancelDownload = true; showIntro(); return true; }
        return super.onKeyDown(code, e);
    }

    /** The error screen gives the keys back: lock task mode ends (no effect when this task is not locked). */
    void unlock() {
        try {
            stopLockTask();
        } catch (RuntimeException e) {
            Log.w(TAG, "stopLockTask: " + e);
        }
    }

    // ------------------------------------------------------------------------------------------- screens
    void showNotDsu() {
        reset("notdsu");
        title(R.string.app_name);             // the screen says what the app is called (X50 live audit 2026-11-24)
        body(getString(R.string.not_dsu));
        buttons(button(R.string.btn_close, true, v -> finish()));
    }

    void showIntro() {
        reset("intro");
        title(R.string.app_name);
        body(getString(R.string.intro));
        Button go = button(R.string.btn_continue, true, v -> next());
        go.setId(View.generateViewId());
        googleRow(go.getId());
        statsRow(go.getId());
        buttons(go, button(R.string.btn_not_now, false, v -> finish()));
    }

    /** The statistics switch: a focusable card row like the Google one, OK flips yes / no. */
    void statsRow(int downId) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(Space.ROW_PAD_H_LIVE_ROW), dp(Space.ROW_PAD_V_LIVE), dp(Space.ROW_PAD_H_LIVE_GOOGLE_ROW), dp(Space.ROW_PAD_V_LIVE));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Look.text(this, getString(R.string.stats_title), Look.CARD_TITLE, Look.TEXT));
        TextView s = Look.text(this, getString(statsOn ? R.string.stats_sub_on : R.string.stats_sub_off), Look.SUB, Look.DIM);
        txt.addView(s, margins(0, dp(Space.TEXT_GAP_LIVE_GOOGLE_ROW), 0, 0));
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Look.pill(this, getString(statsOn ? R.string.google_yes : R.string.google_no), statsOn));
        Look.focusRow(row);
        row.setOnClickListener(v -> {
            statsOn = !statsOn;
            getSharedPreferences("lumen_dsu", MODE_PRIVATE).edit().putBoolean("stats", statsOn).apply();
            showIntro();
            col.post(() -> { View r = col.findViewWithTag("stats"); if (r != null) r.requestFocus(); });
        });
        row.setTag("stats");
        row.setNextFocusDownId(downId);
        col.addView(row, full(0, 0, 0, dp(Space.ROW_GAP_LIVE_GOOGLE_ROW)));
    }

    /** The Google services switch: a focusable card row, OK flips yes / no (only when this trial lets the user choose). */
    void googleRow(int downId) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(Space.ROW_PAD_H_LIVE_ROW), dp(Space.ROW_PAD_V_LIVE), dp(Space.ROW_PAD_H_LIVE_GOOGLE_ROW), dp(Space.ROW_PAD_V_LIVE));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Look.text(this, getString(R.string.google_title), Look.CARD_TITLE, Look.TEXT));
        int sub = offer.kind == GoogleKind.BUILT_IN ? R.string.google_fixed_on : offer.kind == GoogleKind.NONE
                ? R.string.google_fixed_off : googleOn ? R.string.google_sub_on : R.string.google_sub_off;
        TextView s = Look.text(this, getString(sub), Look.SUB, Look.DIM);
        txt.addView(s, margins(0, dp(Space.TEXT_GAP_LIVE_GOOGLE_ROW), 0, 0));
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Look.pill(this, getString(googleOn ? R.string.google_yes : R.string.google_no), googleOn));
        if (offer.canChoose()) {
            Look.focusRow(row);
            row.setOnClickListener(v -> {
                googleOn = !googleOn;
                try { Google.save(getFilesDir(), googleOn); } catch (Exception ignored) { /* shown anyway; asked again next time */ }
                showIntro();
                col.post(() -> { View r = col.findViewWithTag("google"); if (r != null) r.requestFocus(); });
            });
            row.setTag("google");
            row.setNextFocusDownId(downId);   // DOWN from the wide row lands on Continue, never on Not now
        } else row.setBackground(Look.round(Look.CARD, dp(Radius.CARD_LIVE_FOCUS_ROW), 0, 0));
        col.addView(row, full(0, dp(Space.ROW_GAP_LIVE_GOOGLE_ROW_A), 0, dp(Space.ROW_GAP_LIVE_GOOGLE_ROW)));
    }

    /** Continue: the Google download first when yes needs it, else the check. */
    void next() {
        if (googleOn && offer.kind == GoogleKind.ADDON && !Fetch.ready(offer.zip, getFilesDir())) showDownload();
        else startCheck();
    }

    void showDownload() {
        reset("download");
        title(R.string.dl_title);
        body(getString(R.string.dl_body));
        bar = progressBar();
        col.addView(bar, full(0, dp(Space.SECTION_GAP_LIVE_DOWNLOAD_TOP), 0, dp(Space.SECTION_GAP_LIVE_DOWNLOAD)));
        stepText = Look.text(this, "", Look.LINE, Look.TEXT);
        col.addView(stepText, margins(0, 0, 0, 0));
        buttons(button(R.string.btn_back, true, v -> { cancelDownload = true; showIntro(); }));
        cancelDownload = false;
        final Google.Zip z = offer.zip;
        final String at = screen;
        Fetch.noContact = () -> org.lumen.privacy.NoContact.on(getApplicationContext());
        new Thread(() -> {
            String r = Fetch.get(z, getFilesDir(), new Fetch.Progress() {
                long last;

                @Override public void at(long done, long total) {
                    long now = System.currentTimeMillis();
                    if (now - last < 300) return;
                    last = now;
                    h.post(() -> {
                        if (!at.equals(screen)) return;
                        bar.setProgress((int) (done * 1000 / Math.max(total, 1)));
                        stepText.setText(getString(R.string.dl_progress, Long.toString(done >> 20), Long.toString(total >> 20)));
                    });
                }

                @Override public boolean cancelled() { return cancelDownload; }
            });
            h.post(() -> {
                if (!at.equals(screen) || Fetch.CANCELLED.equals(r)) return;
                if (r == null) startCheck();
                else downloadFailed(Fetch.BAD.equals(r), r);
            });
        }, "google-download").start();
    }

    void downloadFailed(boolean damaged, String why) {
        reset("dlfailed");
        title(R.string.dl_title);
        body(getString(damaged ? R.string.dl_bad : R.string.dl_failed));
        saveForHelp("download", why);
        buttons(button(R.string.btn_retry, true, v -> showDownload()), button(R.string.btn_back, false, v -> showIntro()));
    }

    void startCheck() {
        reset("checking");
        title(R.string.app_name);
        body(getString(R.string.checking));
        bar = new ProgressBar(this);
        bar.setIndeterminateTintList(ColorStateList.valueOf(Look.ACC));
        col.addView(bar, margins(0, dp(Space.SECTION_GAP_LIVE_DOWNLOAD), 0, 0));
        SystemProperties.set(P + "state", "");
        SystemProperties.set(Google.PROP, googleOn ? "on" : "off");
        SystemProperties.set(P + "request", "check");
        poll(() -> {
            String st = SystemProperties.get(P + "state", "");
            if ("ready".equals(st) || "blocked".equals(st)) { showChecked("ready".equals(st)); return false; }
            return true;
        });
    }

    void showChecked(boolean ready) {
        reset("checked");
        planId = SystemProperties.get(P + "plan", "");
        boolean live = "1".equals(SystemProperties.get(P + "live", ""));
        title(ready ? R.string.ready_title : R.string.blocked_title);
        String[] rep = report();
        if (ready) {
            body(getString(R.string.ready_body));
            String g = SystemProperties.get(Google.PLAN_PROP, "");
            LinearLayout c = Look.card(this);
            c.addView(Look.text(this, getString("on".equals(g) ? R.string.ready_google_on : R.string.ready_google_off), Look.LINE_TITLE,
                    Look.TEXT));
            for (int r : new int[] {R.string.what_1, R.string.what_2, R.string.what_3, R.string.what_dark})
                c.addView(Look.text(this, IconText.bullet(getString(r), Look.TEXT, dp(Radius.ART_LIVE), dp(Space.ITEM_GAP_LIVE_CHECKED)), Look.ITEM,
                        Look.TEXT), margins(0, dp(Space.SECTION_GAP_LIVE_DOWNLOAD), 0, 0));
            col.addView(c, full(0, dp(Space.ROW_GAP_LIVE_GOOGLE_ROW), 0, dp(Space.ROW_GAP_LIVE_GOOGLE_ROW_A)));
            if (!live) body(gateText());
        } else {
            body(getString(R.string.blocked_body));
            for (String line : rep) {
                String[] f = CheckText.parse(line);
                if (f != null && "2".equals(f[0])) body(reason(f[1], f[2]));
            }
            String gate = SystemProperties.get(P + "gate", "");
            if ("refuse".equals(gate)) body(gateText());
        }
        saveForHelp("check", String.join("\n", rep));
        details(plainDetails(rep));
        if (ready && live && planId.length() == 64)
            buttons(button(R.string.btn_install, false, v -> confirm()), button(R.string.btn_cancel, true, v -> finish()));
        else buttons(button(R.string.btn_close, true, v -> finish()));
    }

    /** One refusal of the check in plain words (CheckText.failKey: chk_<id>, the Google ones by their cause). */
    String reason(String id, String text) {
        return text(CheckText.failKey(id, text), CheckText.FAIL_OTHER);
    }

    /** The check on screen: one plain line per report line (CheckText), then where the full report is kept. */
    CharSequence plainDetails(String[] rep) {
        SpannableStringBuilder all = new SpannableStringBuilder();
        for (String[] f : CheckText.screen(rep)) {                       // one line per text (CheckText.screen)
            String other = "2".equals(f[0]) ? CheckText.FAIL_OTHER : CheckText.OTHER;
            IconStatus m = CheckText.mark(f[0]);
            all.append(IconText.mark(this, m, markColor(m), text(f[1], other))).append('\n');
        }
        return all.append(getString(R.string.det_saved));
    }

    /** The colour of a check mark: passed green, unusual yellow, failed red, a note grey. */
    static int markColor(IconStatus m) {
        switch (m) {
            case DONE: return Look.OK;
            case WARN: return Look.WARN;
            case FAILED: return Look.BAD;
            default: return Look.DIM;
        }
    }

    /** A string resource by name, {@code other} when this app has none of that name. */
    String text(String name, String other) {
        int r = getResources().getIdentifier(name, "string", getPackageName());
        if (r == 0) r = getResources().getIdentifier(other, "string", getPackageName());
        return getString(r);
    }

    /**
     * The technical text of a screen for help, never shown: the external files folder of this app, which a computer
     * reads over adb without root (adb pull /sdcard/Android/data/org.lumen.dsuinstall/files/), and the log.
     */
    void saveForHelp(String what, String technical) {
        if (technical == null || technical.isEmpty()) return;
        Log.i(TAG, what + " report for help:\n" + technical);
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) return;
            Files.write(new File(dir, "lumen-install-" + what + ".txt").toPath(), technical.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "report for help not saved: " + e);
        }
    }

    /**
     * The XGIMI files differ between the projector's two copies (the check planned a copy, Engine.design notes): the user
     * allows that copy first, in plain words, then confirms the install. The dialog shows unless the check said nothing
     * is copied (FwConsent.ask). The allowance names this check's plan only and goes with the install request itself
     * (startInstall), so every Install press asks again.
     */
    void confirm() {
        fwAllowedFor = "";
        SystemProperties.set(Engine.FW_CONSENT, "");
        if (!FwConsent.ask(SystemProperties.get(Engine.FW_PLAN, ""))) { confirmErase(); return; }
        final String shown = planId;
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(R.string.fw_title)
                .setMessage(getString(R.string.fw_body))
                .setNegativeButton(R.string.fw_deny, null)
                .setPositiveButton(R.string.fw_allow, (x, w) -> {
                    fwAllowedFor = shown;
                    confirmErase();
                })
                .create();
        d.setOnShowListener(x -> {
            TvFocus.dialog(d);
            d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // Not now has the focus
        });
        d.show();
    }

    void confirmErase() {
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(R.string.confirm_title)
                .setMessage(getString(R.string.confirm_body) + "\n\n" + getString(R.string.what_dark))
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.confirm_yes, (x, w) -> startInstall())
                .create();
        d.setOnShowListener(x -> {
            TvFocus.dialog(d);
            d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // Cancel has the focus
        });
        d.show();
    }

    /** The install request: the consent to the copy (FwConsent.request), the plan id, then the request itself. */
    void startInstall() {
        SystemProperties.set(Engine.FW_CONSENT, FwConsent.request(planId, fwAllowedFor));
        SystemProperties.set(Engine.STATS_CHOICE, statsOn ? "1" : "0");
        SystemProperties.set(P + "confirm", planId);
        SystemProperties.set(P + "state", InstallLock.WRITING);
        SystemProperties.set(P + "request", "install");
        toWriteScreen();
    }

    void showProgress() {
        reset(InstallLock.SCREEN_PROGRESS);
        title(R.string.installing);
        body(getString(R.string.installing_body));
        bar = progressBar();
        col.addView(bar, full(0, dp(Space.SECTION_GAP_LIVE_DOWNLOAD_TOP), 0, dp(Space.SECTION_GAP_LIVE_PROGRESS)));
        stepText = Look.text(this, "", Look.STEP, Look.TEXT);
        col.addView(stepText, margins(0, 0, 0, dp(Space.TEXT_GAP_LIVE_PROGRESS)));
        final InstallLock.Watch watch = new InstallLock.Watch();
        poll(() -> {
            bar.setProgress(parse(SystemProperties.get(P + "pct", "0")) * 10);
            stepText.setText(stepName(SystemProperties.get(P + "step", "")));
            String st = SystemProperties.get(P + "state", "");
            if (InstallLock.DONE.equals(st)) { showDone(); return false; }
            if (st.startsWith("failed") || "blocked".equals(st)) { showFailed("failed_stock_safe".equals(st) || "blocked".equals(st)); return false; }
            if (watch.stale(SystemProperties.get(InstallLock.BEAT_PROP, ""), SystemClock.uptimeMillis())) {
                // the root side is gone (no heartbeat): nobody ends the writing state, so it ends here
                Log.w(TAG, "no heartbeat from the installer for " + InstallLock.STALE_MS + " ms");
                SystemProperties.set(P + "msg", InstallLock.STALE_MSG);
                SystemProperties.set(P + "fail", "stale");
                SystemProperties.set(InstallLock.STATE_PROP, "failed");
                showFailed(false);
                return false;
            }
            return true;
        });
    }

    void showDone() {
        reset(InstallLock.SCREEN_DONE);
        title(R.string.done_title);
        body(getString(R.string.done_body));
        body(getString(R.string.what_dark));                       // after Restart: the wipe and the first start
        buttons(button(R.string.btn_restart, true, v -> restart()));
    }

    /**
     * Restart: the one statistics ping of Lumen OS Live (lumen-stats Ping.EVENT_LIVE_INSTALL, only with the switch of
     * this screen on and "No contact with Lumen servers" off; the unit, never the serial), waited for at most
     * PING_WAIT_MS, then the restart request. A ping that fails or hangs never holds the restart.
     */
    void restart() {
        if (restarting) return;
        restarting = true;
        final boolean on = statsOn;
        new Thread(() -> {
            Thread ping = new Thread(() -> org.lumen.stats.StatsClient.sendEvent(getApplicationContext(),
                    org.lumen.stats.Ping.EVENT_LIVE_INSTALL, org.lumen.stats.Device.release(), on), "lumen-live-ping");
            ping.setDaemon(true);
            ping.start();
            try {
                ping.join(PING_WAIT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            SystemProperties.set(P + "request", "reboot");
        }, "lumen-restart").start();
    }

    static final long PING_WAIT_MS = 8000;

    void showFailed(boolean safe) {
        unlock();
        reset("failed");
        title(R.string.failed_title);
        body(getString(safe ? R.string.failed_safe : R.string.failed_unsafe));
        String stepId = SystemProperties.get(P + "step", ""), fail = SystemProperties.get(P + "fail", "");
        body(getString(R.string.det_help_code, CheckText.helpCode(Arrays.asList(Engine.STEPS), stepId, fail)));
        saveForHelp("failed", stepId + " (" + fail + "): " + SystemProperties.get(P + "msg", ""));
        String step = stepName(stepId);
        details((step.isEmpty() ? "" : getString(R.string.det_stopped_at, step) + "\n") + getString(R.string.det_saved));
        buttons(button(R.string.btn_close, true, v -> finish()));
    }

    // ------------------------------------------------------------------------------------------- helpers
    interface Tick { boolean again(); }

    void poll(Tick t) {
        final String at = screen;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!at.equals(screen) || isFinishing()) return;
                if (t.again()) h.postDelayed(this, 500);
            }
        }, 500);
    }

    String[] report() {
        try {
            return new String(Files.readAllBytes(new File(RootMain.WORK, "report.txt").toPath()), StandardCharsets.UTF_8).split("\n");
        } catch (Exception e) {
            return new String[] {"2\treport\t" + e.getMessage()};
        }
    }

    /**
     * Why this projector may not install (yet), naming its model code and stock version (sys.lumen.dsu.model /
     * .stock / .gate from the check, Revisions): the stock versions this model installs on (update first), a trial only
     * when there are none, not supported at all (CheckText.gateKey).
     */
    String gateText() {
        String gate = SystemProperties.get(P + "gate", "");
        String model = SystemProperties.get(P + "model", "");
        String stock = SystemProperties.get(P + "stock", "");
        String ver = stock.isEmpty() ? getString(R.string.stock_unknown) : stock;
        List<String> live = Revisions.liveVersions(model);
        String text = text(CheckText.gateKey(gate, live), "plan_only");
        return String.format(text, model, ver, String.join(", ", live));
    }

    String stepName(String id) {
        int r = getResources().getIdentifier("step_" + id, "string", getPackageName());
        return r == 0 ? "" : getString(r);
    }

    static int parse(String s) {
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    void reset(String s) {
        screen = s;
        col.removeAllViews();
    }

    /** The header: the screen title and, at its end, the round "i" for About. */
    void title(int res) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        TextView t = Look.text(this, getString(res), Look.TITLE, Look.TEXT);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!"progress".equals(screen)) {
            TextView i = Look.infoButton(this);
            i.setContentDescription(getString(R.string.about_title));
            i.setOnClickListener(v -> startActivity(new Intent(this, AboutActivity.class)));
            head.addView(i, new LinearLayout.LayoutParams(dp(Size.PAGE_ICON), dp(Size.PAGE_ICON)));
        }
        col.addView(head, full(0, 0, 0, dp(Space.ROW_GAP_LIVE_TITLE)));
    }

    void body(String s) {
        if (s == null || s.isEmpty()) return;
        col.addView(Look.text(this, s, Look.BODY, Look.TEXT), full(0, 0, 0, dp(Space.TEXT_GAP_LIVE_BODY)));
    }

    /** The plain details of a screen, folded away behind "Details" (never engine text: saveForHelp keeps that). */
    void details(CharSequence s) {
        if (s == null || s.toString().trim().isEmpty()) return;
        TextView d = Look.text(this, s, Look.NOTE, Look.DIM);
        d.setVisibility(View.GONE);
        d.setPadding(dp(Space.CARD_PAD_H_LIVE_DETAILS), dp(Space.CARD_PAD_V), dp(Space.CARD_PAD_H_LIVE_DETAILS), dp(Space.CARD_PAD_V));
        d.setBackground(Look.round(Look.CARD, dp(Radius.CARD_LIVE_DETAILS), 0, 0));
        Button b = button(R.string.btn_details, false, null);
        b.setOnClickListener(v -> {
            boolean show = d.getVisibility() != View.VISIBLE;
            d.setVisibility(show ? View.VISIBLE : View.GONE);
            b.setText(show ? R.string.btn_hide_details : R.string.btn_details);
        });
        b.setTag("details");
        col.addView(d, full(0, dp(Space.SECTION_GAP), 0, dp(Space.SECTION_GAP)));
        detailsButton = b;
    }

    Button detailsButton;

    ProgressBar progressBar() {
        ProgressBar p = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(1000);
        p.setProgressTintList(ColorStateList.valueOf(Look.ACC));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(Look.CARD2));
        return p;
    }

    Button button(int res, boolean focus, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(res);
        TvFocus.button(b);   // accent fill + white outline + scale when focused, muted otherwise
        Look.size(b, Look.BUTTON_TEXT);
        b.setPadding(dp(Space.BUTTON_PAD_H_LIVE_CARD), dp(Space.BUTTON_PAD_V), dp(Space.BUTTON_PAD_H_LIVE_CARD), dp(Space.BUTTON_PAD_V));
        b.setMinWidth(dp(Size.PAGE_BUTTON_MIN_W_LIVE));
        b.setMinimumWidth(dp(Size.PAGE_BUTTON_MIN_W_LIVE));
        b.setMinHeight(dp(Size.PAGE_BUTTON_H_LIVE));
        b.setMinimumHeight(dp(Size.PAGE_BUTTON_H_LIVE));
        if (l != null) b.setOnClickListener(l);
        b.setTag(focus);
        return b;
    }

    void buttons(Button... bs) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setPadding(dp(Space.LIST_PAD), dp(Space.LIST_PAD), dp(Space.LIST_PAD), dp(Space.LIST_PAD));   // room for the focused button's scale
        for (Button b : bs) row.addView(b, margins(0, 0, dp(Space.ITEM_GAP_LIVE_BUTTONS), 0));
        if (detailsButton != null) { row.addView(detailsButton, margins(0, 0, dp(Space.ITEM_GAP_LIVE_BUTTONS), 0)); detailsButton = null; }
        col.addView(row, margins(0, dp(Space.ROW_GAP), 0, 0));
        for (Button b : bs) if (Boolean.TRUE.equals(b.getTag())) b.post(b::requestFocus);
    }

    /** A theme size (design px) in real px. */
    int dp(@ThemeDimen float design) { return Ui.px(this, design); }

    LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(l, t, r, b);
        return p;
    }

    LinearLayout.LayoutParams full(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(l, t, r, b);
        return p;
    }
}
