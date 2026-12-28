// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.text.SpannableStringBuilder;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.lumen.icons.IconStatus;
import org.lumen.icons.IconText;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.AskDialog;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Space;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * "Install Lumen OS": welcome with the Google services choice -> (the Google download when yes) -> Check (read-only,
 * root side) -> what will happen -> Install -> a second, explicit confirmation (erase everything) -> progress ->
 * Restart. The activity never writes anything on the projector itself: it sets sys.lumen.dsu.google (the choice),
 * sys.lumen.dsu.request (and .confirm = the plan id it showed, .fwcopy = the plan id the user allowed the copy of the
 * XGIMI files for) and follows sys.lumen.dsu.*. The only files it writes
 * are its own (the saved choice, the download) in its files folder and the technical report for help in its external
 * files folder ({@link #saveForHelp}). The "i" of every screen opens About. How a screen is drawn is {@link InstallPage}'s.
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
    private InstallPage page;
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
    /** the Google download of now, null for none: it goes with its screen */
    Download download;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        page = new InstallPage(this);
        offer = readOffer();
        googleOn = Google.shown(offer, Google.load(getFilesDir()));
        statsOn = getSharedPreferences("lumen_dsu", MODE_PRIVATE).getBoolean("stats", org.lumen.stats.Device.statsDefault());
        first();
    }

    /** Nothing of this screen goes on without it: no poll, and no check from a download that ends later. */
    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        endDownload();
        super.onDestroy();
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
        if (code == KeyEvent.KEYCODE_BACK && "download".equals(screen)) { endDownload(); showIntro(); return true; }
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
        screen("notdsu", R.string.app_name);  // the screen says what the app is called
        page.body(getString(R.string.not_dsu));
        page.buttons(page.button(R.string.btn_close, true, v -> finish()));
    }

    void showIntro() {
        screen("intro", R.string.app_name);
        page.body(getString(R.string.intro));
        PillButton go = page.button(R.string.btn_continue, true, v -> next());
        go.setId(View.generateViewId());
        // the Google services switch can be flipped only when this trial lets the user choose
        int google = offer.kind == GoogleKind.BUILT_IN ? R.string.google_fixed_on : offer.kind == GoogleKind.NONE
                ? R.string.google_fixed_off : googleOn ? R.string.google_sub_on : R.string.google_sub_off;
        page.toggle("google", R.string.google_title, google, googleOn, page.dp(Space.ROW_GAP_LIVE_GOOGLE_ROW_A), go.getId(), !offer.canChoose() ? null : () -> {
            googleOn = !googleOn;
            try { Google.save(getFilesDir(), googleOn); } catch (Exception ignored) { /* shown anyway; asked again next time */ }
            showIntro();
        });
        page.toggle("stats", R.string.stats_title, statsOn ? R.string.stats_sub_on : R.string.stats_sub_off, statsOn, 0, go.getId(), () -> {
            statsOn = !statsOn;
            getSharedPreferences("lumen_dsu", MODE_PRIVATE).edit().putBoolean("stats", statsOn).apply();
            showIntro();
        });
        page.buttons(go, page.button(R.string.btn_not_now, false, v -> finish()));
    }

    /** Continue: the Google download first when yes needs it, else the check. */
    void next() {
        if (googleOn && offer.kind == GoogleKind.ADDON && !Fetch.ready(offer.zip, getFilesDir())) showDownload();
        else startCheck();
    }

    void showDownload() {
        screen("download", R.string.dl_title);
        page.body(getString(R.string.dl_body));
        bar = page.progress(page.dp(Space.SECTION_GAP_LIVE_DOWNLOAD));
        stepText = Look.text(this, "", Look.LINE, Look.TEXT);
        page.add(stepText, page.margins(0, 0, 0, 0));
        page.buttons(page.button(R.string.btn_back, true, v -> { endDownload(); showIntro(); }));
        Fetch.noContact = () -> org.lumen.privacy.NoContact.on(getApplicationContext());
        endDownload();
        download = new Download(offer.zip);
        download.start();
    }

    /** The download of now ends at its next step and says nothing more to the screen. */
    private void endDownload() {
        if (download != null) download.cancelled = true;
        download = null;
    }

    /** One download with its own end: another one, or a screen that is gone, never hears of it. */
    final class Download extends Thread implements Fetch.Progress {
        private final Google.Zip zip;
        private volatile boolean cancelled;
        private long last;

        Download(Google.Zip zip) { super("google-download"); this.zip = zip; }

        @Override public void run() {
            String r = Fetch.get(zip, getFilesDir(), this);
            h.post(() -> {
                if (download != this) return;
                download = null;
                if (r == null) startCheck();
                else downloadFailed(r);
            });
        }

        @Override public void at(long done, long total) {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - last < 300) return;
            last = now;
            h.post(() -> {
                if (download != this) return;
                bar.setProgress((int) (done * 1000 / Math.max(total, 1)));
                stepText.setText(getString(R.string.dl_progress, Long.toString(done >> 20), Long.toString(total >> 20)));
            });
        }

        @Override public boolean cancelled() { return cancelled; }
    }

    void downloadFailed(String why) {
        screen("dlfailed", R.string.dl_title);
        page.body(getString(Fetch.BAD.equals(why) ? R.string.dl_bad : why.startsWith(Fetch.SPACE) ? R.string.chk_data : R.string.dl_failed));
        room(why);
        saveForHelp("download", why);
        page.buttons(page.button(R.string.btn_retry, true, v -> showDownload()), page.button(R.string.btn_back, false, v -> showIntro()));
    }

    void startCheck() {
        screen("checking", R.string.app_name);
        page.body(getString(R.string.checking));
        bar = new ProgressBar(this);
        bar.setIndeterminateTintList(ColorStateList.valueOf(Look.ACC));
        page.add(bar, page.margins(0, page.dp(Space.SECTION_GAP_LIVE_DOWNLOAD), 0, 0));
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
        screen("checked", ready ? R.string.ready_title : R.string.blocked_title);
        planId = SystemProperties.get(P + "plan", "");
        boolean live = "1".equals(SystemProperties.get(P + "live", ""));
        String[] rep = report();
        if (ready) whatHappens(live);
        else whyBlocked(rep);
        saveForHelp("check", String.join("\n", rep));
        page.details(plainDetails(rep));
        if (ready && live && planId.length() == 64)
            page.buttons(page.button(R.string.btn_install, false, v -> confirm()), page.button(R.string.btn_cancel, true, v -> finish()));
        else if (Arrays.stream(rep).anyMatch(InstallActivity::fitsWithoutGoogle))       // back to the switch of the Google services
            page.buttons(page.button(R.string.btn_back, true, v -> showIntro()), page.button(R.string.btn_close, false, v -> finish()));
        else page.buttons(page.button(R.string.btn_close, true, v -> finish()));
    }

    /** a projector with one half: nothing takes it back to the XGIMI system by itself */
    private static boolean single() {
        Profile here = Profile.of(SystemProperties.get("sys.lumen.dsu.model", ""));
        return here != null && here.spare != null;
    }

    private void whatHappens(boolean live) {
        page.body(getString(R.string.ready_body));
        String g = SystemProperties.get(Google.PLAN_PROP, "");
        LinearLayout c = Look.card(this);
        c.addView(Look.text(this, getString("on".equals(g) ? R.string.ready_google_on : R.string.ready_google_off), Look.LINE_TITLE,
                Look.TEXT));
        for (int r : new int[] {R.string.what_1, single() ? R.string.what_2_single : R.string.what_2, R.string.what_3, R.string.what_dark})
            c.addView(Look.text(this, IconText.bullet(getString(r), Look.TEXT, page.dp(Radius.ART), page.dp(Space.ITEM_GAP_LIVE_CHECKED)), Look.ITEM,
                    Look.TEXT), page.margins(0, page.dp(Space.SECTION_GAP_LIVE_DOWNLOAD), 0, 0));
        page.add(c, page.full(0, page.dp(Space.ROW_GAP_LIVE_GOOGLE_ROW), 0, page.dp(Space.ROW_GAP_LIVE_GOOGLE_ROW_A)));
        if (!live) page.body(gateText());
    }

    private void whyBlocked(String[] rep) {
        page.body(getString(R.string.blocked_body));
        for (String line : rep) {
            String[] f = CheckText.parse(line);
            if (f == null || !"2".equals(f[0])) continue;
            page.body(reason(f[1], f[2]));
            room(f[2]);
            if (fitsWithoutGoogle(line)) page.body(getString(R.string.chk_super_google));
        }
        if ("refuse".equals(SystemProperties.get(P + "gate", ""))) page.body(gateText());
    }

    /** a refusal for which the Google services are what does not fit */
    private static boolean fitsWithoutGoogle(String line) {
        String[] f = CheckText.parse(line);
        return f != null && "2".equals(f[0]) && f[2].contains(CheckText.WITHOUT_GOOGLE);
    }

    /** How much is needed and how much is free, when a refusal says it. */
    private void room(String text) {
        String[] room = CheckText.room(text);
        if (room != null) page.body(getString(R.string.chk_need, room[0], room[1]));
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
     * The XGIMI files differ between the projector's two copies (the check planned a copy, Engine.FW_CONSENT): the user
     * allows that copy first, in plain words, then confirms the install. The dialog shows unless the check said nothing
     * is copied (FwConsent.ask). The allowance names this check's plan only and goes with the install request itself
     * (startInstall), so every Install press asks again.
     */
    void confirm() {
        fwAllowedFor = "";
        SystemProperties.set(Engine.FW_CONSENT, "");
        if (!FwConsent.ask(SystemProperties.get(Engine.FW_PLAN, ""))) { confirmErase(); return; }
        final String shown = planId;
        ask(R.string.fw_title, getString(R.string.fw_body), R.string.fw_allow, R.string.fw_deny, () -> {
            fwAllowedFor = shown;
            confirmErase();
        });
    }

    void confirmErase() {
        ask(R.string.confirm_title, getString(R.string.confirm_body) + "\n\n" + getString(R.string.what_dark),
                R.string.confirm_yes, R.string.btn_cancel, this::startInstall);
    }

    /** A question before something that cannot be undone: the focus starts on No. */
    private void ask(int title, String text, int yes, int no, Runnable go) {
        Ask card = new Ask(this, LumenTheme.DARK);
        card.confirmLoss(getText(title), text, getText(yes), getText(no), go);
        AskDialog.show(this, card);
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
        screen(InstallLock.SCREEN_PROGRESS, R.string.installing);
        page.body(getString(R.string.installing_body));
        bar = page.progress(page.dp(Space.SECTION_GAP_LIVE_PROGRESS));
        stepText = Look.text(this, "", Look.STEP, Look.TEXT);
        page.add(stepText, page.margins(0, 0, 0, page.dp(Space.TEXT_GAP_LIVE_PROGRESS)));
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
        screen(InstallLock.SCREEN_DONE, R.string.done_title);
        page.body(getString(single() ? R.string.done_body_single : R.string.done_body));
        page.body(getString(R.string.what_dark));                       // after Restart: the wipe and the first start
        page.buttons(page.button(R.string.btn_restart, true, v -> restart()));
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
        screen("failed", R.string.failed_title);
        page.body(getString(safe ? R.string.failed_safe : R.string.failed_unsafe));
        String stepId = SystemProperties.get(P + "step", ""), fail = SystemProperties.get(P + "fail", "");
        page.body(getString(R.string.det_help_code, CheckText.helpCode(Arrays.asList(Engine.STEPS), stepId, fail)));
        saveForHelp("failed", stepId + " (" + fail + "): " + SystemProperties.get(P + "msg", ""));
        String step = stepName(stepId);
        page.details((step.isEmpty() ? "" : getString(R.string.det_stopped_at, step) + "\n") + getString(R.string.det_saved));
        page.buttons(page.button(R.string.btn_close, true, v -> finish()));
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

    /** Another screen begins: its name (InstallLock), an empty page, its title. */
    private void screen(String name, int title) {
        screen = name;
        page.clear();
        page.title(title, !InstallLock.SCREEN_PROGRESS.equals(name));
    }
}
