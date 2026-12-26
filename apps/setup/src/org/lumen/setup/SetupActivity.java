// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.LocaleList;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.android.internal.app.LocalePicker;

import org.lumen.setup.net.NetMon;
import org.lumen.setup.net.TimeZones;
import org.lumen.setup.net.TzLookup;
import org.lumen.setup.steps.AliceStep;
import org.lumen.setup.steps.DoneStep;
import org.lumen.setup.steps.GoogleStep;
import org.lumen.setup.steps.LauncherStep;
import org.lumen.setup.steps.NetworkStep;
import org.lumen.setup.steps.PictureStep;
import org.lumen.setup.steps.RemoteStep;
import org.lumen.setup.steps.Step;
import org.lumen.setup.steps.ThemeStep;
import org.lumen.setup.steps.WelcomeStep;
import org.lumen.setup.ui.Ui;
import org.lumen.system.FirstSetup;
import org.lumen.system.HomeApp;
import org.lumen.system.HomeChoice;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.page.Ask;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Lumen OS first-run setup: the single HOME activity (priority 10, priv-app) that hosts every step
 * as a View. Re-entry rules, crash guard, the hidden
 * "hold BACK 8 s" skip, language switching without a relaunch and the finish.
 * Which step comes next is {@link StepPath}, what is drawn around it {@link SetupFrame}.
 */
public class SetupActivity extends Activity implements NetMon.Listener {
    public static final String EXTRA_SAFE_FINISH = "safe_finish";
    private static final long CRASH_WINDOW_MS = 180_000;
    private static final int CRASH_LIMIT = 3;
    private static final long SKIP_HOLD_MS = 8_000;
    private static final long REMOTE_PREFETCH_MS = 3_000;

    public SetupState state;
    public NetMon net;
    public final Handler main = new Handler(Looper.getMainLooper());
    public final ExecutorService bg = worker();

    // cached async state (main thread)
    /** null = not known yet, then the SetupBridge answered ping or not. */
    public Boolean bridgeOk;
    public boolean remoteConnected;
    public Bundle aliceInfo;
    private boolean mGeoStarted;

    // views
    /** The window's content: holds the skeleton, two of them for a moment while a new theme fades in. */
    private FrameLayout mHolder;
    /** What stands around the steps, null before the wizard or its end shows. */
    private SetupFrame mFrame;

    private final List<Step> mSteps = new ArrayList<>();
    /** Where the user is among them, null before they are there. */
    private StepPath mPath;
    private long mStepEnter;
    private boolean mLauncherOnly;
    private boolean mFinishing;
    /** The end is there and the home screen comes: this process goes. */
    private boolean mLeaving;
    /** The wizard has crashed again and again: its end asks nothing and goes on as far as it can. */
    private boolean mNoQuestions;
    /** Between onResume and onPause: the steps built late (first-start locale switch) start what onResume would. */
    private boolean mResumed;
    /** Follows the shared theme live (lumen-ui ThemeFade): Home, the quick menu and the wizard switch together. */
    private ThemeFade mTheme;
    private boolean mUiBuilt;
    private boolean mStarted;
    private boolean mBackFired;
    private final Runnable mBackHold = () -> {
        mBackFired = true;
        showSkipDialog();
    };
    private LocaleList mLocales;
    private Runnable mLocaleThen;
    private long mInputBlockedUntil;
    private boolean mReceiverOn;

    private final Runnable mLocaleTimeout = () -> {
        Runnable r = mLocaleThen;
        mLocaleThen = null;
        if (r != null) r.run();
    };

    private final Runnable mRemotePrefetch = new Runnable() {
        @Override
        public void run() {
            Step s = current();
            if (s == null || mFinishing || isDestroyed() || !Boolean.TRUE.equals(bridgeOk)) return;
            String id = s.id();
            if (!WelcomeStep.ID.equals(id) && !ThemeStep.ID.equals(id) && !NetworkStep.ID.equals(id)) return;
            Bridge.remoteState(SetupActivity.this, r -> {
                if (Bridge.ok(r)) setRemoteConnected(r.getBoolean("connected", false));
            });
            main.postDelayed(this, REMOTE_PREFETCH_MS);
        }
    };

    private final Runnable mKill = () -> {
        L.i("finish kill");
        Process.killProcess(Process.myPid());
    };

    private final BroadcastReceiver mBridgeRcv = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Bundle ex = i.getExtras();
            if (ex == null) return;
            if ("remote".equals(ex.getString("what")) && ex.containsKey("connected")) {
                setRemoteConnected(ex.getBoolean("connected"));
            }
            Step s = current();
            if (s != null) s.onBridgeEvent(ex);
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(null);
        Ui.init(this);
        mTheme = ThemeFade.activity(this, this::restyle);
        state = new SetupState(this);
        mLocales = getResources().getConfiguration().getLocales();
        L.i("create t=" + L.sinceStart() + " state=" + state.state() + " step=" + state.step());

        Intent in = getIntent();
        if (in != null && in.getBooleanExtra(EXTRA_SAFE_FINISH, false)) {
            int uid = getLaunchedFromUid();
            if (uid == Process.ROOT_UID || uid == Process.SHELL_UID) {
                safeFinish("adb");
                return;
            }
            L.w("safe_finish ignored from uid " + uid);
        }

        final int boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        installCrashRecorder(boot);
        int crashes = state.recentCrashes(boot, SystemClock.elapsedRealtime(), CRASH_WINDOW_MS);
        mNoQuestions = crashes >= CRASH_LIMIT;

        String st = state.state();
        if (SetupState.STATE_FINISHING.equals(st)) {
            runFinish("it was cut short");
            return;
        }
        if (FirstSetup.done(this)) {
            if (state.launcherApplied() || SetupState.STATE_DONE.equals(st) || !HomeChoice.read(this).nobody()) {
                runFinish("the setup is over");
                return;
            }
            // upgrade over existing data (or a finish interrupted between flags and launcher):
            // a one-time launcher choice, no full setup
            if (HomeApp.choice(this)) {
                L.i("re-entry: flags set, launcher not applied -> launcher step only");
                mLauncherOnly = true;
                mSteps.add(new LauncherStep(this));
                buildUi();
                next(null);
                return;
            }
            runFinish("one home screen, nothing to choose");
            return;
        }
        if (SetupState.STATE_DONE.equals(st)) {              // somebody took the flags back
            state.setLauncherApplied(false);
            state.setState(SetupState.STATE_UI);
        }
        if (mNoQuestions) {
            L.w("!!! safe-finish crashloop crashes=" + crashes);
            safeFinish("crashloop");
            return;
        }
        if (Sys.debuggable() && "1".equals(Sys.prop("debug.lumen.setup.crash", "0"))) {
            throw new RuntimeException("debug.lumen.setup.crash=1 (test T13)");
        }

        // The first screen in the image's first-start language (devices/_image/first_start_prop.txt):
        // a run that has shown no step yet does not start in a language /data carries from
        // before. The steps are built only after the switch (or its 1.5 s timeout), so no screen shows the old one.
        String first = FirstLocale.toApply(state.step(), mLocales.isEmpty() ? "" : mLocales.get(0).toLanguageTag(),
                Sys.prop("ro.product.locale", ""));
        if (first != null) {
            L.i("first start: locale " + mLocales.toLanguageTags() + " -> " + first + " before the first screen");
            setLocale(Locale.forLanguageTag(first), this::startSteps);
            return;
        }
        startSteps();
    }

    /** The full setup: every step in order, the UI, the stored step (once per instance). */
    private void startSteps() {
        if (mUiBuilt || mFinishing || isFinishing() || isDestroyed()) return;
        // the remote comes first: the XGIMI remote is Bluetooth only,
        // so nothing else can be done with it before it is paired. Always shown, never skipped silently.
        // The stock XGIMI wizard has the same order (vendor bootwizard_release_848 of the HB and the Z9X:
        // the welcome animation, then pair_remote_page in every config with a remote, no language page in
        // any) and the remote step is drawn in the first-start language (FirstLocale above).
        mSteps.add(new RemoteStep(this));
        mSteps.add(new WelcomeStep(this));
        // the theme right after the language: Светлая by default, Тёмная, Авто, with a live preview
        mSteps.add(new ThemeStep(this));
        mSteps.add(new NetworkStep(this));
        mSteps.add(new GoogleStep(this));
        mSteps.add(new PictureStep(this));
        mSteps.add(new LauncherStep(this));
        mSteps.add(new AliceStep(this));
        mSteps.add(new DoneStep(this));
        buildUi();
        resume(state.step());
        if (mResumed) {
            startAfterFirstFrame();
            Step s = current();
            if (s != null) s.onResume();
        }
    }

    /** One thread for what may take long. It ends when it has had nothing to do for a while, also in an activity that is gone. */
    private static ExecutorService worker() {
        ThreadPoolExecutor x = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "lumen-setup-bg");
            t.setDaemon(true);
            return t;
        });
        x.allowCoreThreadTimeOut(true);
        return x;
    }

    private static boolean sCrashRecorder;

    /** Records every uncaught exception of this process (crash guard), then lets it crash. */
    private void installCrashRecorder(int boot) {
        if (sCrashRecorder) return;
        sCrashRecorder = true;
        final SetupState st = state;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                st.recordCrash(boot, SystemClock.elapsedRealtime());
                L.e("crash recorded", e);
            } catch (Throwable ignored) {
                // the process ends now in any case: the crash goes on to Android, only its count is missing
            }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getBooleanExtra(EXTRA_SAFE_FINISH, false)) {
            // the launching uid of a running singleTask instance is the original one: use am start -S
            L.w("safe_finish on a running instance ignored; use: am start -S -n org.lumen.setup/.SetupActivity --ez safe_finish true");
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mTheme.start();
    }

    @Override
    protected void onStop() {
        mTheme.stop();
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mFinishing) return;
        mResumed = true;
        if (!mReceiverOn) {
            try {
                registerReceiver(mBridgeRcv, new IntentFilter(Bridge.ACTION_STATE), Bridge.PERMISSION, main,
                        Context.RECEIVER_EXPORTED);
                mReceiverOn = true;
            } catch (RuntimeException e) {
                L.w("bridge receiver", e);
            }
        }
        startAfterFirstFrame();
        if (mFrame != null) mFrame.poke();
        Step s = current();
        if (s != null) s.onResume();
    }

    /** Background work once the UI is built and shown (onResume, or startSteps after a first-start locale switch). */
    private void startAfterFirstFrame() {
        if (!mStarted && mUiBuilt) {
            mStarted = true;
            // nothing heavy before the first frame: start background work after it
            Choreographer.getInstance().postFrameCallback(t -> main.post(this::startBackgroundWork));
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mResumed = false;
        main.removeCallbacks(mBackHold);                     // the key goes up somewhere else
        if (mReceiverOn) {
            try {
                unregisterReceiver(mBridgeRcv);
            } catch (RuntimeException ignored) {
                // Android has taken it away already
            }
            mReceiverOn = false;
        }
        Step s = current();
        if (s != null && !mFinishing) s.onPause();
    }

    @Override
    protected void onDestroy() {
        if (net != null) net.stop();
        Step s = current();
        if (s != null && !mFinishing) s.onExit();
        if (!mFinishing) main.removeCallbacksAndMessages(null);   // the end still has to come back, and the process to go (mKill)
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (mLeaving && !hasFocus) {
            // HOME is drawing over us: leave no cached process behind
            main.removeCallbacks(mKill);
            main.postDelayed(mKill, 1500);
        }
    }

    private void startBackgroundWork() {
        if (isDestroyed() || mFinishing) return;             // nobody would stop the network watch
        L.i("first frame t=" + L.sinceStart());
        net = new NetMon(this, this);
        net.start();
        bg.execute(() -> {
            try {
                WifiManager wm = getSystemService(WifiManager.class);
                if (wm != null) {
                    if (!wm.isWifiEnabled()) {
                        L.i("wifi off -> on");
                        wm.setWifiEnabled(true);
                    } else {
                        wm.startScan();
                    }
                }
            } catch (RuntimeException e) {
                L.w("wifi kick", e);
            }
        });
        Bridge.ping(this, r -> {
            bridgeOk = Bridge.ok(r) && r.getInt("version", 0) >= Bridge.API;
            if (isDestroyed()) return;
            L.i("bridge ping ok=" + bridgeOk + " projector=" + (r == null ? "?" : r.get("projectorVersion")));
            refreshDots();
            if (!bridgeOk) return;
            Bridge.remoteState(this, rs -> {
                if (Bridge.ok(rs)) setRemoteConnected(rs.getBoolean("connected", false));
            });
            Bridge.feature(this, "alice", fr -> {
                aliceInfo = Bridge.ok(fr) && fr.getBoolean("enabled", false) ? fr : null;
                refreshDots();
            });
            main.postDelayed(mRemotePrefetch, REMOTE_PREFETCH_MS);
        });
    }

    /** Bridge / remote step: the XGIMI remote is connected (its keys work) or not. Main thread. */
    public void setRemoteConnected(boolean c) {
        if (c && !remoteConnected) L.i("remote connected (bridge)");
        remoteConnected = c;
        if (c) state.setRemoteSeen(true);
    }

    /** Availability of later steps changed (bridge, network): recount the progress dots. */
    private void refreshDots() {
        if (current() != null && !mFinishing) updateDots();
    }

    @Override
    public void onNetChanged() {
        if (net != null && net.online() && !mGeoStarted) startGeo();
        refreshDots();
        Step s = current();
        if (s != null) s.onNetChanged();
    }

    /** IP time zone, once per process, in the background; never blocks the UI. */
    private void startGeo() {
        mGeoStarted = true;
        if (state.tzManual()) return;
        Thread t = new Thread(() -> {
            TzLookup.Result r = TzLookup.lookup(getApplicationContext());
            main.post(() -> {
                if (r != null) state.setGeo(r.json, r.country, System.currentTimeMillis());
                if (state.tzManual()) return;
                if (r == null || r.tz == null) {
                    L.i("tz source=none id=" + java.util.TimeZone.getDefault().getID());
                    return;
                }
                if (TimeZones.apply(this, r.tz)) {
                    state.setTzSource(r.src);
                    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(r.tz));
                    L.i("tz source=" + r.src + " id=" + r.tz);
                    Step s = current();
                    if (s != null) s.onNetChanged(); // lets the summary re-read the zone
                }
            });
        }, "lumen-setup-geo");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ the views around the steps

    private void buildUi() {
        mUiBuilt = true;
        if (mPath == null) mPath = new StepPath(mSteps.size(), i -> mSteps.get(i).available(), i -> mSteps.get(i).autoSkip(), i -> mSteps.get(i).revisitable());
        mFrame = new SetupFrame(this).wizard();
        if (mHolder == null) {
            mHolder = new FrameLayout(this);
            setContentView(mHolder);
        }
        mHolder.addView(mFrame.root, SetupFrame.match());
    }

    /** The cover of the end; a finish without a wizard has nothing under it. */
    private void showWorking() {
        if (mFrame == null) {
            mFrame = new SetupFrame(this);
            setContentView(mFrame.root);
        }
        mFrame.working();
    }

    // ------------------------------------------------------------------ navigation

    public Step current() { return mPath == null || mPath.at() < 0 ? null : mSteps.get(mPath.at()); }

    private void resume(String id) {
        int stored = -1;
        for (int i = 0; i < mSteps.size(); i++) if (mSteps.get(i).id().equals(id)) stored = i;
        if (!mPath.resume(stored)) { next(null); return; }
        L.i("resume at step=" + id);
        show(null, true);
    }

    /** Leave the current step forward. result = next | skip | auto (null for the first show). */
    public void next(String result) {
        if (mFinishing) return;
        Step cur = current();
        if (cur != null) {
            logExit(cur, result == null ? "next" : result);
            state.clearCrashes();
        }
        if (mPath.next(i -> L.i("step=" + mSteps.get(i).id() + " exit result=auto dur=0"))) show(cur, true);
        else runFinish("the last step");
    }

    /** Previous visible step (none on the first one); steps with nothing left to do are passed over. */
    public void back() {
        Step old = current();
        if (!mPath.back()) return;
        logExit(old, "back");
        show(old, false);
    }

    /** Jump to a step from the summary (e.g. the home-screen row on Done); BACK returns. */
    public void goTo(String id) {
        for (int i = 0; i < mSteps.size(); i++) {
            if (mSteps.get(i).id().equals(id) && mSteps.get(i).available()) {
                Step old = current();
                logExit(old, "goto");
                mPath.jump(i);
                show(old, true);
                return;
            }
        }
    }

    private void logExit(Step s, String result) {
        if (s == null) return;
        L.i("step=" + s.id() + " exit result=" + result + " dur=" + (SystemClock.elapsedRealtime() - mStepEnter));
    }

    /** The step that the path is at now comes after {@code old} (null: it is the first one of this run). */
    private void show(Step old, boolean forward) {
        if (old != null) old.onExit();
        mFrame.hideAsk();
        Step s = current();
        mStepEnter = SystemClock.elapsedRealtime();
        state.setStep(s.id());
        L.i("step=" + s.id() + " enter t=" + L.sinceStart());
        mInputBlockedUntil = SystemClock.uptimeMillis() + 220;

        View content = s.createContent();
        mFrame.show(s, content, forward, old != null);
        updateDots();
        s.onEnter();
        mFrame.focus(s, content, null);
        if (old == null && mPath.at() == 0) mFrame.intro();
    }

    /** The current step's left column again (a step whose page names something there, the Wi-Fi password). */
    public void refreshTitles() {
        Step s = current();
        if (s != null && mUiBuilt && !mFinishing) mFrame.titles(s, true);
    }

    /** "Шаг N из M": steps this unit lacks are not counted, a step that skipped itself counts as passed (Progress). */
    private void updateDots() {
        boolean[] av = new boolean[mSteps.size()];
        for (int i = 0; i < av.length; i++) av[i] = mSteps.get(i).available();
        mFrame.progress(mLauncherOnly ? null : Progress.of(av, mPath.at()));
    }

    // ------------------------------------------------------------------ questions

    /** The card for the next question. While it is up the step below takes no focus, whatever comes in from the network. */
    public Ask ask() { return mFrame.ask(); }

    private void showSkipDialog() {
        if (mFinishing || mLauncherOnly) return;
        L.i("skip dialog (BACK held " + SKIP_HOLD_MS / 1000 + " s)");
        ask().confirmLoss(getText(R.string.skip_setup_title), getText(R.string.skip_setup_text), getText(R.string.skip_setup_confirm),
                getText(R.string.action_cancel), () -> safeFinish("user"));
    }

    // ------------------------------------------------------------------ keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (mFrame != null) mFrame.poke();
        int code = e.getKeyCode();
        Ask asked = mFrame == null ? null : mFrame.asked();
        if (mFinishing && asked == null) return true;
        if (asked != null) return code == KeyEvent.KEYCODE_BACK ? asked.dispatchKeyEvent(e) : super.dispatchKeyEvent(e);
        Step cur = current();
        if (cur != null && cur.onKey(e)) return true;
        if (code == KeyEvent.KEYCODE_BACK) {
            // hidden skip: BACK held 8 s. A timer from the first DOWN works for IR repeats,
            // HID repeats and remotes that send no repeats at all.
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() == 0) {
                    mBackFired = false;
                    main.removeCallbacks(mBackHold);
                    main.postDelayed(mBackHold, SKIP_HOLD_MS);
                }
                return true;
            }
            if (e.getAction() == KeyEvent.ACTION_UP) {
                main.removeCallbacks(mBackHold);
                if (mBackFired) {
                    mBackFired = false;
                    return true;
                }
                if (!e.isCanceled()) handleBack();
                return true;
            }
            return true;
        }
        if (SystemClock.uptimeMillis() < mInputBlockedUntil
                && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void handleBack() {
        if (SystemClock.uptimeMillis() < mInputBlockedUntil) return;
        Step s = current();
        if (s != null && s.onBack()) return;
        back();
    }

    // ------------------------------------------------------------------ language

    /** LocalePicker.updateLocales off the main thread; then the config change re-binds the strings. */
    public void setLocale(Locale l, Runnable then) {
        L.i("locale -> " + l.toLanguageTag());
        mLocaleThen = then;
        main.removeCallbacks(mLocaleTimeout);
        bg.execute(() -> {
            try {
                LocalePicker.updateLocales(new LocaleList(l));
            } catch (Throwable t) {
                L.w("updateLocales", t);
            }
            main.postDelayed(mLocaleTimeout, 1500);
        });
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (Ui.displayChanged(this)) {
            // Lumen OS 1.0.1: the UI resolution (1080p / 2K / 4K) changed while setup is shown. configChanges
            // keeps this activity, but the skeleton and every step are sized in px of the old scale: build
            // everything again at the stored step, the same path as after a power cut.
            android.util.DisplayMetrics m = getResources().getDisplayMetrics();
            L.i("display changed -> " + m.widthPixels + "x" + m.heightPixels + " " + m.densityDpi + " dpi");
            Ui.init(this);
            if (mUiBuilt && !mFinishing) {
                mLocaleThen = null;                      // the new instance starts at the stored step
                main.removeCallbacksAndMessages(null);   // nothing of this instance runs after it
                recreate();
                return;
            }
        }
        LocaleList ll = c.getLocales();
        if (ll.equals(mLocales)) return;
        mLocales = ll;
        L.i("locale changed -> " + ll.toLanguageTags() + " (re-bind, no relaunch)");
        Ui.init(this);
        rebindCurrent();
        if (mLocaleThen != null) {
            main.removeCallbacks(mLocaleTimeout);
            Runnable r = mLocaleThen;
            mLocaleThen = null;
            main.postDelayed(r, 280);
        }
    }

    /**
     * The theme step stored a choice: the wizard takes it at once through the shared cross fade, then {@code then}
     * runs (the next step comes in the new colours). Home and the quick menu follow the same setting.
     */
    public void retheme(Runnable then) {
        mTheme.apply(LumenTheme.palette(this));
        then.run();
    }

    /**
     * The theme changed (lumen-ui ThemeFade, under the frozen old picture while shown): the palette is read again and
     * the skeleton and the current step are built anew in it, without their entry animations. The focus goes back to
     * the view at the same place, else to the step's first one.
     */
    private void restyle(Palette p) {
        Ui.init(this);
        if (!mUiBuilt || mFinishing) return;
        Step s = current();
        if (s == null) return;
        int[] focus = ThemeFade.focusPath(mFrame.root);
        mFrame.hideAsk();
        s.onExit();
        FrameLayout old = mFrame.root;
        buildUi();
        mHolder.removeView(old);
        L.i("theme on screen -> " + (Ui.P.dark ? "dark" : "light"));
        View content = s.createContent();
        mFrame.show(s, content, true, false);
        updateDots();
        s.onEnter();
        mFrame.focus(s, content, focus);
    }

    /** Rebuild the current step's views in the new language with a 200 ms cross-fade. */
    private void rebindCurrent() {
        Step s = current();
        if (s == null) return;
        mFrame.hideAsk();
        s.onExit();
        View content = s.createContent();
        mFrame.rebind(s, content);
        s.onEnter();
        mFrame.focus(s, content, null);
    }

    // ------------------------------------------------------------------ finish

    /** [Start] on the Done screen. */
    public void finishSetup() {
        runFinish("Start");
    }

    /**
     * Safe finish (crash loop, hidden BACK combo, adb rescue): the same end state with defaults:
     * the current locale, no Google, the home screen chosen so far, else Lumen Home, else the classic one.
     */
    public void safeFinish(String reason) {
        L.w("safe-finish reason=" + reason);
        runFinish("safe, " + reason);
    }

    private void runFinish(String why) {
        if (mFinishing) return;
        mFinishing = true;
        L.i("finish: " + why);
        Step s = current();
        if (s != null) s.onExit();
        if (mFrame != null) mFrame.hideAsk();
        main.removeCallbacks(mRemotePrefetch);
        end(mNoQuestions);
    }

    /** The end under its cover, and what comes of it. {@code withoutHome}: the home screen may stay behind. */
    private void end(boolean withoutHome) {
        showWorking();
        final Context app = getApplicationContext();
        bg.execute(() -> {
            Finisher.Missing missing;
            try {
                missing = Finisher.run(app, state, withoutHome);
            } catch (Throwable e) {
                L.e("finish failed", e);
                missing = Finisher.Missing.END;                // the wizard stays on
            }
            final Finisher.Missing m = missing;
            main.post(() -> {
                if (m == Finisher.Missing.NOTHING || mNoQuestions) leave();
                else if (!isDestroyed()) askAboutTheEnd(m, withoutHome);        // else the next instance runs the end again
            });
        });
    }

    /** Something is missing: once more, or on without it, and what that means. BACK is once more. */
    private void askAboutTheEnd(Finisher.Missing missing, boolean withoutHome) {
        boolean home = missing == Finisher.Missing.HOME_SCREEN;
        mFrame.waiting();
        ask().question(getText(R.string.finish_failed_title), getText(home ? R.string.finish_failed_home : R.string.finish_failed_end),
                getText(R.string.action_continue), getText(R.string.net_try_again), true, goOn -> {
                    if (!goOn) end(withoutHome);
                    else if (home) end(true);
                    else leave();
                });
    }

    /** To the home screen. When the setup could not end, the wizard is still on and goes on at the next start. */
    private void leave() {
        mLeaving = true;
        try {
            startActivity(Finisher.homeIntent(this, state));
        } catch (RuntimeException e) {
            L.w("start HOME", e);
        }
        finishAndRemoveTask();
        overridePendingTransition(0, android.R.anim.fade_out);
        main.postDelayed(mKill, 5000);
    }
}
