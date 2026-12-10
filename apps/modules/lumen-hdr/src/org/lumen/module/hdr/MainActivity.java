// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.PaneProgress;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.TwoPane;

/**
 * Lumen HDR (beta), a free Lumen Store module: its row on the Picture page opens this one screen, the Lumen two-pane
 * page (lumen-ui TwoPane). The guide: what it does, the state now (updated every second), the version. The pane: the
 * switches, the progress of the once-per-boot root step with the last message, what the user turns on once per
 * power-on. The kernel module, the guard and the table of where it may load come from the APK's assets
 * ({@link Support#ASSET_DIR}); root comes only from the unit's own adbd ({@link Loader}).
 */
public final class MainActivity extends Activity {
    static final String TAG = "LumenHDR";
    private static final int PROMPT_MS = 120000;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private GuardLink link;
    private Support.Table table;
    private TwoPane page;
    private PaneProgress progress;
    private PaneRow on200;
    private CharSequence stepNow = "";
    private float stepDone;
    private volatile boolean busy;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        link = new GuardLink(getFilesDir());
        setContentView(layout());
        note(getString(R.string.version_line, version()));
        try {
            table = Support.load(asset(Support.TABLE));
        } catch (IOException | IllegalArgumentException e) {
            Log.w(TAG, "support table", e);
            note(getString(R.string.e_apk));
        }
        on200.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(poll);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(poll);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    // ---- layout -----------------------------------------------------------------------------------------------------

    private Drawable icon(int id) { return getDrawable(id); }

    private PaneRow action(int icon, int label, Runnable r) {
        PaneRow row = page.row(icon(icon), getString(label), null);
        row.setOnClickListener(v -> r.run());
        return row;
    }

    private TwoPane layout() {
        page = new TwoPane(this, LumenTheme.palette(this));
        page.guide(getString(R.string.hdr_path), getString(R.string.app_name), getString(R.string.info_body));
        page.footer(icon(org.lumen.icons.R.drawable.lumen_ic_info), getString(R.string.version_line, version()));
        page.clear(false);
        on200 = action(org.lumen.icons.R.drawable.lumen_ic_brightness, R.string.btn_200, () -> level("200"));
        action(org.lumen.icons.R.drawable.lumen_ic_contrast, R.string.btn_340, () -> level("340"));
        action(org.lumen.icons.R.drawable.lumen_ic_power, R.string.btn_off, this::off);
        action(org.lumen.icons.R.drawable.lumen_ic_check_circle, R.string.btn_check, this::check);
        progress = page.progress();
        page.section(getString(R.string.info_req_title));
        for (String line : getString(R.string.info_req_body).split("\n")) {
            page.item(icon(org.lumen.icons.R.drawable.lumen_ic_info), line, false);
        }
        return page;
    }

    // ---- state ------------------------------------------------------------------------------------------------------

    private static long bootWallMs() { return System.currentTimeMillis() - SystemClock.elapsedRealtime(); }

    private boolean guardAlive() { return link.read().thisBoot(bootWallMs() - 2000); }

    /** The state now, in the guide: what is in force (label) and what it does with the picture on screen (value). */
    private void refresh() {
        GuardLink.State s = link.read();
        boolean alive = s.thisBoot(bootWallMs() - 2000);
        String status;
        if (busy) {
            status = getString(R.string.st_busy);
        } else if (alive && s.on()) {
            status = getString(R.string.st_on, s.panelNits());
        } else if (alive && s.loaded()) {
            status = getString(R.string.st_loaded_off);
        } else {
            status = getString(R.string.st_off);
        }
        String now;
        if (alive && !s.err().isEmpty()) {
            now = getString(R.string.e_guard, s.err());
        } else if (alive && s.on()) {
            now = getString(!s.hdr10() ? R.string.now_not_hdr10 : s.curveActive() ? R.string.now_hdr10_active
                    : R.string.now_hdr10_wait);
        } else {
            now = getString(R.string.now_works_only);
        }
        page.meta(status, now);
    }

    /** The last message (for the log and the progress line of the pane). */
    private void note(String line) {
        Log.i(TAG, line);
        ui.post(() -> progress.set(stepNow, line, stepDone));
    }

    // ---- actions ----------------------------------------------------------------------------------------------------

    private interface Op {
        void run() throws Exception;
    }

    private void op(Op o) {
        if (busy) return;
        if (table == null) {
            note(getString(R.string.e_apk));
            return;
        }
        busy = true;
        refresh();
        worker.execute(() -> {
            try {
                o.run();
            } catch (Loader.Failure f) {
                note(failure(f));
            } catch (Exception e) {
                Log.w(TAG, "failed", e);
                note(getString(R.string.e_start, String.valueOf(e.getMessage())));
            } finally {
                busy = false;
                ui.post(this::refresh);
            }
        });
    }

    private Loader loader() {
        File files = getFilesDir();
        Loader.Adb adb = () -> {
            AdbKey key;
            try {
                key = AdbKey.loadOrCreate(files);
            } catch (Exception e) {
                throw new IOException("adb key: " + e.getMessage());
            }
            return AdbClient.connect("127.0.0.1", 5555, key, "lumen-hdr@projector",
                    () -> note(getString(R.string.step_prompt)), PROMPT_MS);
        };
        return new Loader(table, adb, Thread::sleep, files.getAbsolutePath(), getDataDir().getAbsolutePath());
    }

    private void progress(Loader.Step s) {
        int id;
        switch (s) {
            case CONNECT: id = R.string.step_connect; break;
            case CHECK: id = R.string.step_check; break;
            case ROOT: id = R.string.step_root; break;
            case STAGE: id = R.string.step_stage; break;
            case GUARD: id = R.string.step_guard; break;
            case UNROOT: id = R.string.step_unroot; break;
            default: id = R.string.step_done; break;
        }
        stepNow = getString(id);
        stepDone = (s.ordinal() + 1) / (float) Loader.Step.values().length;
        note(getString(id));
    }

    private String failure(Loader.Failure f) {
        switch (f.reason) {
            case NO_ADB: return getString(R.string.e_no_adb);
            case AUTH: return getString(R.string.e_auth);
            case UNSUPPORTED: return getString(R.string.unsupported, why(f.detail));
            case ROOT_REFUSED: return getString(R.string.e_root, f.detail);
            case STILL_LOADED: return getString(R.string.e_still);
            default: return getString(R.string.e_start, f.detail);
        }
    }

    private String why(String verdict) {
        switch (verdict) {
            case "MODEL": return getString(R.string.why_model);
            case "KERNEL": return getString(R.string.why_kernel);
            case "DRIVER": return getString(R.string.why_driver);
            case "MODULES_DISABLED": return getString(R.string.why_modules);
            default: return verdict;
        }
    }

    /** Waits for the guard's report of this request. */
    private boolean answered(String token, long ms) throws InterruptedException {
        long end = SystemClock.elapsedRealtime() + ms;
        do {
            if (link.read().answered(token)) return true;
            Thread.sleep(300);
        } while (SystemClock.elapsedRealtime() < end);
        return false;
    }

    private void level(String level) {
        op(() -> {
            String guardSha = stageFiles();
            String token = link.request(level);
            if (!(guardAlive() && answered(token, 6000))) {
                Loader l = loader();
                l.start(guardSha, this::progress);
                if (l.facts != null) note(l.facts.summary());
                if (!answered(token, 20000)) {
                    note(getString(R.string.e_no_answer));
                    return;
                }
            }
            GuardLink.State s = link.read();
            note(s.err().isEmpty() ? getString(R.string.st_on, s.panelNits()) : getString(R.string.e_guard, s.err()));
        });
    }

    private void off() {
        op(() -> {
            String token = link.request(GuardLink.OFF);
            if (guardAlive() && answered(token, 8000)) {
                GuardLink.State s = link.read();
                note(s.loaded() ? getString(R.string.e_still) : getString(R.string.st_off));
                return;
            }
            Loader l = loader();
            l.offDirect(this::progress);
            note(l.facts != null && l.facts.loaded() ? getString(R.string.st_off) : getString(R.string.off_nothing));
        });
    }

    private void check() {
        op(() -> {
            Loader l = loader();
            Support.Match m = l.check(this::progress);
            note(l.facts.summary());
            if (m.verdict == Support.Verdict.OK) note(getString(R.string.check_ok));
            else if (m.verdict == Support.Verdict.NEED_ROOT) note(getString(R.string.check_need_root));
            else note(getString(R.string.unsupported, why(m.verdict.name())));
        });
    }

    // ---- files ------------------------------------------------------------------------------------------------------

    /** Copies the kernel modules and the guard out of the APK, checks the modules' hashes; the guard's sha256. */
    private String stageFiles() throws Exception {
        for (Support.Row r : table.rows) {
            File f = new File(getFilesDir(), r.asset);
            if (!f.isFile() || !r.assetSha.equals(sha256(f))) copyAsset(r.asset, f);
            if (!r.assetSha.equals(sha256(f))) throw new IOException(getString(R.string.e_apk));
        }
        File g = new File(getFilesDir(), Loader.GUARD);
        copyAsset(Loader.GUARD, g);
        return sha256(g);
    }

    /** A text file of the APK's {@link Support#ASSET_DIR}. */
    private String asset(String name) throws IOException {
        try (InputStream in = getAssets().open(Support.ASSET_DIR + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void copyAsset(String name, File to) throws IOException {
        File tmp = new File(to.getPath() + ".tmp");
        try (InputStream in = getAssets().open(Support.ASSET_DIR + name);
             OutputStream out = Files.newOutputStream(tmp.toPath())) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (!tmp.renameTo(to)) throw new IOException("cannot write " + to.getName());
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(f.toPath())) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
