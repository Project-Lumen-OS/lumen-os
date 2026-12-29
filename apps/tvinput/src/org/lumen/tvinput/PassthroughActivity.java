// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.text.TextUtils;
import android.util.Log;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.parental.Door;
import org.lumen.system.ProjectorApp;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme;

import java.util.List;

/**
 * Full-screen HDMI viewer. Handles ACTION_VIEW content://android.media.tv/passthrough/&lt;inputId&gt;
 * (what the Google TV launcher Inputs panel fires) and our own explicit intents.
 *
 * <p>The TvView session is created in onStart and released in onStop (TvView.reset ->
 * HdmiSession.onRelease -> setSurface(null) + releaseTvInputHardware), so the HAL stream and the
 * HDMI audio patch only exist while the viewer is visible.
 *
 * <p>No input is tuned, shown or heard before the child lock lets it ({@link HdmiDoor}): without a lock that is known at once. Else the viewer is black
 * for the moment of the question, closes behind the password screen, and stays with the input that it shows when another one was asked for.
 *
 * <p>Keys: BACK goes to the source while a CEC source on the port gives the picture (stock xhplayer
 * InputActivity.dispatchKeyEvent: hasSignal and isCEC; the hint "HOME leaves" once per
 * visit where stock shows it, {@link #PROP_BACK_HINT}: stock gates it with ro.vendor.xgimi.system.isatv), else BACK
 * leaves at the UP of a press the viewer saw, also when the source did not take it, unless the HDMI option "Back leaves
 * the input" is off (BackKey, Prefs.BACK_LEAVES: then only HOME leaves); MENU opens the source list; INFO (or OK
 * when no CEC device consumes it) shows the banner; OK on an asleep CEC source wakes it (deviceSelect, CEC control
 * on); everything else goes to TvView -> HdmiSession (forwarded over CEC when a CEC source is present). The SOURCE key
 * never reaches us: it is a global key (GlobalKeyReceiver).
 *
 * <p>Banner (top start, BrandCard): the CEC device's brand (Brands) or name large, with our glyph for its kind on
 * an accent tile, and its port small ("HDMI 1"); without a device the port and its state. Shown on tune, on
 * INFO / OK, when the picture first arrives after a tune or after the source was gone, and when the device's
 * name or brand becomes known while it is on screen (its child input is published again:
 * onTvInputInfoUpdated). It stays 3 s, then one short fade ({@link ViewerCards}).
 *
 * <p>State card (middle, BrandCard) while there is no picture, from PortState: asleep ("PlayStation is asleep",
 * "Press OK to turn it on"; no return to the home screen), no signal, device not connected (the return to the
 * home screen after {@value #UNPLUG_HOME_DELAY_MS} ms when that setting is on), else connecting. Refreshed on
 * every PortState change (port and child input states, CEC device updates, session video), on the TvView's
 * video callbacks and on tune. The port is read on another thread (PortState), so a card comes when the answer does. Plain views: no blur, no shadow, no animation while shown.
 *
 * <p>Audio focus as the stock HDMI player (HdmiFocus): asked for on every resume, given back on stop.
 *
 * <p>Every lifecycle method and callback is crash-shielded (persistent process).
 */
public class PassthroughActivity extends Activity {
    private static final String TAG = "LumenHdmiViewer";

    /** Input currently on screen (read by HdmiWatcher / picker). Main thread writes. */
    static volatile String sShowingInputId;

    private static final long UNPLUG_HOME_DELAY_MS = 4000;
    /** After (re)start, e.g. wake from standby, HPD may still be low for a few seconds. */
    private static final long START_GRACE_MS = 10000;
    /**
     * A switch made by the remote's Source key (org.lumen.source SourceKey, reason {@value #REASON_SOURCE_KEY}) already
     * shows the projector's own small card naming the input: the banner keeps quiet this long after it, so one card
     * shows, not two. INFO and OK still show it.
     */
    static final String REASON_SOURCE_KEY = "source_key";
    private static final long SOURCE_KEY_QUIET_MS = 3500;
    /** "Turning on…" after OK woke a device, while there is no picture, for this long. */
    private static final long WAKE_MS = 15000;
    private static final int MAX_RETRIES = 3;
    /** The image says whether BACK, which goes to a CEC source, first shows its one-time hint (README.md). */
    private static final String PROP_BACK_HINT = "ro.lumen.tvinput.back_hint";

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    /** Uptime until which the automatic banner keeps quiet (a Source key switch), 0 = never. Main thread. */
    private long mQuietUntil;
    private TvInputManager mTim;
    private final HdmiFocus mFocus = new HdmiFocus();
    private AudioFocusRequest mFocusRequest;
    private TvView mTvView;
    private ViewerCards mCards;
    /** Show the banner again when the picture arrives (set by a tune and when the source was gone). */
    private boolean mBannerOnSignal;
    private ShownInput mInput;
    private HdmiDoor mDoor;
    /** The input that the child lock is asked about, null while there is no question out. */
    private String mWanted;
    private boolean mStarted, mResumed;
    private long mStartedAt;
    private boolean mVideoAvailable;
    /** The "BACK controls the device, HOME leaves" hint was shown since the viewer came to the front. */
    private boolean mBackHintShown;
    /** The viewer's own BACK press (BackKey: leaves at its UP unless Back is set not to leave the input). */
    private final BackKey mBack = new BackKey();
    /** Session error to show instead of the port state (string id; 0 = none): failed, busy, unknown input. */
    private int mError;
    /** A "source unplugged -> home" countdown is running. */
    private boolean mUnplugPending;
    /** uptimeMillis of the last OK wake; 0 = none. */
    private long mWakeAt;
    private int mRetries;
    private int mDensityDpi;

    private final Runnable mUnpluggedGoHome = Safe.wrap(TAG, "unpluggedGoHome", () -> {
        mUnplugPending = false;
        if (mInput.id() == null || isFinishing() || !mStarted) return;
        mInput.readGone(s -> {
            if (s.state != PortState.DISCONNECTED || !Prefs.get(this, Prefs.RETURN_HOME)) return;
            Log.i(TAG, "source unplugged -> home");
            HdmiInputs.goHome(this);
            finish();
        });
    });

    private final Runnable mRetune = Safe.wrap(TAG, "retune", () -> {
        if (mStarted && mInput.id() != null) tune(false);
    });

    /** PortState changed (also the end of the "Turning on…" time). */
    private final Runnable mRefresh = Safe.wrap(TAG, "refresh", this::refreshState);

    private final TvInputManager.TvInputCallback mStateCallback = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputStateChanged(String inputId, int state) {
            Safe.run(TAG, "onInputStateChanged", () -> {
                if (mStarted && inputId != null && inputId.equals(mInput.portInput())) refreshState();
            });
        }

        @Override
        public void onInputRemoved(String inputId) {
            Safe.run(TAG, "onInputRemoved", () -> {
                if (mInput.is(inputId)) {
                    String port = mInput.portInput();
                    if (mStarted && !port.equals(inputId) && HdmiInputs.isOurPortInput(PassthroughActivity.this, port)) {
                        // The CEC device of this child input left the bus: keep the picture
                        // on its HDMI port input
                        Log.i(TAG, "CEC child input " + inputId + " removed: showing " + port);
                        mInput.set(port);
                        tune(false);
                        return;
                    }
                    mError = R.string.status_bad_input;
                    refreshState();
                }
            });
        }

        @Override
        public void onInputAdded(String inputId) {
            Safe.run(TAG, "onInputAdded", () -> onInputInfo(HdmiInputs.info(PassthroughActivity.this, inputId)));
        }

        @Override
        public void onTvInputInfoUpdated(TvInputInfo info) {
            Safe.run(TAG, "onTvInputInfoUpdated", () -> onInputInfo(info));
        }
    };

    private final TvView.TvInputCallback mViewCallback = new TvView.TvInputCallback() {
        @Override
        public void onConnectionFailed(String inputId) {
            Safe.run(TAG, "onConnectionFailed", () -> {
                Log.w(TAG, "onConnectionFailed " + inputId);
                if (mInput.is(inputId) && mInput.toPort()) {
                    tune(false);
                    return;
                }
                mError = R.string.status_failed;
                refreshState();
                scheduleRetry();
            });
        }

        @Override
        public void onDisconnected(String inputId) {
            Safe.run(TAG, "onDisconnected", () -> {
                Log.w(TAG, "onDisconnected " + inputId);
                mVideoAvailable = false;
                mError = 0;
                refreshState();
                scheduleRetry();
            });
        }

        @Override
        public void onVideoAvailable(String inputId) {
            Safe.run(TAG, "onVideoAvailable", () -> {
                mRetries = 0;
                mVideoAvailable = true;
                mError = 0;                                // mWakeAt stays: the stream is open before the woken device sends anything
                refreshState();
                if (mBannerOnSignal) {
                    mBannerOnSignal = false;
                    if (!quiet()) showBanner(true);
                }
            });
        }

        @Override
        public void onVideoUnavailable(String inputId, int reason) {
            Safe.run(TAG, "onVideoUnavailable", () -> {
                mVideoAvailable = false;
                mError = reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_INSUFFICIENT_RESOURCE
                        ? R.string.status_busy : 0;
                refreshState();
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String id;
        mDoor = new HdmiDoor(this);
        try {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            mInput = new ShownInput(this);
            mTim = HdmiInputs.tim(this);
            buildUi();
            id = parseInputId(getIntent());
            quietAfter(getIntent());
            if (id != null) enter(id);
        } catch (Throwable t) {
            Log.e(TAG, "onCreate failed", t);
            mInput = new ShownInput(this);
            id = null;
        }
        if (id == null || mTvView == null) {
            Log.w(TAG, "no usable input in " + getIntent());
            try {
                HdmiInputs.notify(this, getString(R.string.status_bad_input));
            } catch (Throwable ignored) {
                // the viewer closes with or without a word
            }
            finish();
        }
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.Color.BLACK);

        TvView tv = new TvView(this);
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setCallback(mViewCallback);
        tv.setOnUnhandledInputEventListener(this::onUnhandledInput);
        root.addView(tv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mCards = new ViewerCards(root, mHandler);
        mDensityDpi = getResources().getConfiguration().densityDpi;

        setContentView(root);
        tv.requestFocus();
        mTvView = tv;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Lumen OS 1.0.1: the UI resolution (1080p / 2K / 4K) changed under the viewer (configChanges
        // keeps it and its stream; the TvView fills the window at any size): size the overlays again.
        Safe.run(TAG, "onConfigurationChanged", () -> {
            if (mCards == null || newConfig.densityDpi == mDensityDpi) return;
            mDensityDpi = newConfig.densityDpi;
            mCards.size();
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Safe.run(TAG, "onNewIntent", () -> {
            setIntent(intent);
            String id = parseInputId(intent);
            if (id == null) return;
            quietAfter(intent);
            if (!onScreen() || !mInput.is(id)) {
                enter(id);
                return;
            }
            mDoor.forget();                                        // another input that was asked for meanwhile
            mWanted = null;
            if (!quiet()) showBanner();
        });
    }

    /** {@code id} comes to the screen once the child lock lets it. Until then nothing of it is seen or heard, and an input that is on screen stays. */
    private void enter(String id) {
        mWanted = null;
        if (mDoor.open(id)) {
            show(id);
            return;
        }
        if (!onScreen()) mInput.set(null);
        mWanted = id;
        mDoor.ask(id, answer -> {
            mWanted = null;
            if (isFinishing() || isDestroyed()) return;
            if (answer == Door.OPEN) {
                show(id);
                return;
            }
            Log.i(TAG, id + " is not opened: " + answer);
            if (answer == Door.UNKNOWN) HdmiInputs.notify(this, getString(R.string.lumen_try_again));
            if (mInput.id() == null) finish();                     // under the password screen, which opens it again
            else if (mStarted && !onScreen()) enter(mInput.id());  // back from under that screen before the answer
        });
    }

    private void show(String id) {
        mInput.set(id);
        if (!mStarted) return;                                     // onStart tunes it
        tune(true);
        if (mResumed) focus(mFocus.onResume());
    }

    /** The input of this viewer is tuned now. */
    private boolean onScreen() { return mStarted && mInput.id() != null && mInput.is(sShowingInputId); }

    @Override
    protected void onStart() {
        super.onStart();
        Safe.run(TAG, "onStart", () -> {
            mStarted = true;
            mStartedAt = SystemClock.uptimeMillis();
            // the hint once per visit: stock arms it in InputActivity.onCreate, and its viewer is gone after HOME,
            // ours stays (singleTask) and comes back here
            mBackHintShown = false;
            if (mTvView == null) return;
            if (mTim != null) {
                try {
                    mTim.registerCallback(mStateCallback, mHandler);
                } catch (Throwable t) {
                    Log.w(TAG, "registerCallback failed: " + t);
                }
            }
            PortState.addListener(mRefresh);
            if (mInput.toPort()) Log.i(TAG, "the CEC device has left meanwhile: showing " + mInput.id());
            if (mInput.id() != null && mWanted == null) enter(mInput.id());      // back again: it may have to ask once more
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        Safe.run(TAG, "onResume", () -> {
            mResumed = true;
            if (onScreen()) focus(mFocus.onResume());              // else show() asks for it: the app before goes on until then
        });
    }

    @Override
    protected void onPause() {
        mResumed = false;
        super.onPause();
    }

    /** The AudioManager call HdmiFocus asks for: the stock request (GAIN, usage media, content movie, no listener). */
    private void focus(int action) {
        if (action == HdmiFocus.NONE) return;
        AudioManager am = getSystemService(AudioManager.class);
        if (am == null) return;
        if (mFocusRequest == null) {
            mFocusRequest = new AudioFocusRequest.Builder(HdmiFocus.GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(HdmiFocus.USAGE_MEDIA)
                            .setContentType(HdmiFocus.CONTENT_MOVIE)
                            .build())
                    .build();
        }
        int r = action == HdmiFocus.REQUEST ? am.requestAudioFocus(mFocusRequest)
                : am.abandonAudioFocusRequest(mFocusRequest);
        Log.i(TAG, (action == HdmiFocus.REQUEST ? "audio focus request: " : "audio focus abandon: ") + r);
    }

    @Override
    protected void onStop() {
        Safe.run(TAG, "onStop", () -> focus(mFocus.onStop()));
        Safe.run(TAG, "onStop", () -> {
            mStarted = false;
            mUnplugPending = false;
            mWakeAt = 0;                                     // its end is one of the callbacks that go now
            mHandler.removeCallbacksAndMessages(null);
            mInput.forget();
            PortState.removeListener(mRefresh);
            if (mCards != null) mCards.hideBanner();
            if (mTim != null) {
                try {
                    mTim.unregisterCallback(mStateCallback);
                } catch (Throwable ignored) {
                    // the TV service has died and has forgotten it
                }
            }
            // Releases our TIS session -> HdmiSession.onRelease -> setSurface(null) +
            // releaseTvInputHardware (closes the HAL stream and the HDMI-in audio patch).
            if (mTvView != null) {
                try {
                    mTvView.reset();
                } catch (Throwable t) {
                    Log.w(TAG, "reset failed: " + t);
                }
            }
            if (mInput.is(sShowingInputId)) sShowingInputId = null;
            mDoor.stopped();
        });
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        Safe.run(TAG, "onDestroy", mDoor::gone);
        super.onDestroy();
    }

    private void tune(boolean userVisibleSwitch) {
        String id = mInput.id();
        if (id == null || mTvView == null) return;
        sShowingInputId = id;
        mDoor.shows(id);
        mInput.forget();
        cancelGoHome();
        mHandler.removeCallbacks(mRetune);
        if (userVisibleSwitch) mRetries = 0;
        mVideoAvailable = false;
        mError = 0;
        mBannerOnSignal = true;
        Uri uri = TvContract.buildChannelUriForPassthroughInput(id);
        Log.i(TAG, "tune " + id);
        try {
            mTvView.tune(id, uri);
        } catch (Throwable t) {
            Log.e(TAG, "tune failed", t);
            mError = R.string.status_failed;
            refreshState();
            return;
        }
        Prefs.setString(this, Prefs.LAST_INPUT, mInput.portInput());         // a CEC device may sleep at the next start, its port is there
        if (!quiet()) showBanner();
        refreshState();
    }

    private void scheduleRetry() {
        if (!mStarted || mRetries >= MAX_RETRIES) return;
        mRetries++;
        mHandler.removeCallbacks(mRetune);
        mHandler.postDelayed(mRetune, 1500L * mRetries);
    }

    /** The state card from the picture, a session error and PortState. */
    private void refreshState() {
        if (!mStarted || mInput.id() == null || mCards == null) return;
        if (mVideoAvailable) {
            mInput.picture();
            cancelGoHome();
            mCards.picture();
            return;
        }
        mInput.readState(this::showState);
    }

    private void showState(PortState.Snapshot s) {
        boolean gone = s.state == PortState.DISCONNECTED;
        if (!gone) cancelGoHome();
        if (gone || s.state == PortState.ASLEEP) mBannerOnSignal = true;
        boolean waking = mWakeAt != 0 && SystemClock.uptimeMillis() - mWakeAt < WAKE_MS;
        mCards.state(s, mInput.name(s), mError, waking, canWake(), gone && mError == 0 && scheduleGoHome());
    }

    /** Starts the "unplugged -> home" countdown once (setting on); true while it runs. */
    private boolean scheduleGoHome() {
        if (!Prefs.get(this, Prefs.RETURN_HOME)) return false;
        if (!mUnplugPending) {
            mUnplugPending = true;
            long sinceStart = SystemClock.uptimeMillis() - mStartedAt;
            mHandler.postDelayed(mUnpluggedGoHome, UNPLUG_HOME_DELAY_MS + Math.max(0, START_GRACE_MS - sinceStart));
        }
        return true;
    }

    private void cancelGoHome() {
        mInput.stays();
        mHandler.removeCallbacks(mUnpluggedGoHome);
        mUnplugPending = false;
    }

    /** OK may wake the asleep source: one is listed and CEC control is on. */
    private boolean canWake() {
        PortState.Snapshot s = mInput.last();
        return s != null && s.device != null && Prefs.get(this, Prefs.CEC_CONTROL);
    }

    /**
     * OK on an asleep source: HdmiTvClient.deviceSelect (the framework asks its power status, wakes it if it is in
     * standby and routes to it; falls back to portSelect), as a tune of its CEC child input does.
     */
    private void wake() {
        final PortState.Snapshot s = mInput.last();
        if (s == null || s.device == null) return;
        final int deviceId = s.device.getId();
        final int port = s.port;
        final Context app = getApplicationContext();
        Log.i(TAG, "OK: wake CEC device " + deviceId + " on HDMI " + port);
        HdmiInputService.hwHandler().post(Safe.wrap(TAG, "wake",
                () -> CecHelper.deviceSelect(app, deviceId, port)));
        mWakeAt = SystemClock.uptimeMillis();
        mHandler.removeCallbacks(mRefresh);
        mHandler.postDelayed(mRefresh, WAKE_MS);
        refreshState();
    }

    private void showBanner() {
        showBanner(true);
    }

    /** The intent came from the Source key: no banner for {@link #SOURCE_KEY_QUIET_MS}. */
    private void quietAfter(Intent intent) {
        String why = intent == null ? null : intent.getStringExtra(HdmiInputs.EXTRA_REASON);
        mQuietUntil = REASON_SOURCE_KEY.equals(why) ? SystemClock.uptimeMillis() + SOURCE_KEY_QUIET_MS : 0;
    }

    private boolean quiet() {
        return SystemClock.uptimeMillis() < mQuietUntil;
    }

    /** The banner for the input on screen; {@code always} false: a device or input info has changed ({@link ViewerCards#banner}). */
    private void showBanner(boolean always) {
        if (mInput.id() == null || mCards == null) return;
        mInput.readBanner(always, (s, asked) -> mCards.banner(s, mInput.name(s), asked));
    }

    /** An input was added or its TvInputInfo republished: the input on screen, or a CEC child of its port. */
    private void onInputInfo(TvInputInfo info) {
        if (mStarted && mInput.concerns(info) && !quiet()) showBanner(false);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        try {
            if (ownKey(event)) return true;
        } catch (Throwable t) {
            Log.w(TAG, "dispatchKeyEvent failed: " + t);
        }
        return super.dispatchKeyEvent(event);
    }

    /** True for a key of the viewer itself; every other one goes to the session. */
    private boolean ownKey(KeyEvent event) {
        boolean up = event.getAction() == KeyEvent.ACTION_UP, released = up && !event.isCanceled();
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK -> {
                if (backGoesToSource()) {                      // to TvView -> HdmiSession; not taken there -> onUnhandledInput (BackKey)
                    if (event.getAction() == KeyEvent.ACTION_DOWN) backToSource(event);
                    return false;
                }
                back(event);
            }
            case KeyEvent.KEYCODE_ESCAPE -> back(event);
            case KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_TV_INPUT -> {
                if (released) ProjectorApp.source(this);       // the same Source card as the Source key (the projector app's lumen-source)
            }
            case KeyEvent.KEYCODE_INFO -> {
                if (up) showBanner();
            }
            case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                // the state card says "Press OK to turn it on": OK is ours, not the session's
                if (mVideoAvailable || mError != 0 || !canWake() || mInput.last().state != PortState.ASLEEP) return false;
                if (released) wake();
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** BACK goes down for the source: noted, and the first time said how to leave, where the projector asks for that. */
    private void backToSource(KeyEvent down) {
        mBack.down(down.getDownTime(), down.getRepeatCount());
        if (down.getRepeatCount() != 0 || mBackHintShown || !SystemProperties.getBoolean(PROP_BACK_HINT, false)) return;
        mBackHintShown = true;
        TvFocus.toast(this, R.string.back_key_guide, true);
    }

    /**
     * The viewer's own BACK (and ESCAPE): its DOWN is noted, its UP leaves the input unless the HDMI option "Back
     * leaves the input" is off (BackKey); HOME always leaves.
     */
    private void back(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            mBack.down(e.getDownTime(), e.getRepeatCount());
        } else if (e.getAction() == KeyEvent.ACTION_UP
                && mBack.leaves(e.getDownTime(), e.isCanceled(), Prefs.get(this, Prefs.BACK_LEAVES))) {
            finish();
        }
    }

    /** BACK is the source's key: a picture, CEC control on and a CEC source on the port (as HdmiSession forwards). */
    private boolean backGoesToSource() {
        if (!mVideoAvailable || !Prefs.get(this, Prefs.CEC_CONTROL)) return false;
        return CecHelper.sourceKnown(this, mInput.port());
    }

    /** Keys the session did not consume (no CEC device / CEC control off). */
    private boolean onUnhandledInput(InputEvent e) {
        try {
            if (e instanceof KeyEvent) {
                KeyEvent k = (KeyEvent) e;
                if (k.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    // the source did not take BACK: the viewer's BACK, as without a CEC source
                    if (k.getAction() == KeyEvent.ACTION_UP) back(k);
                    return true;
                }
                if (k.getAction() == KeyEvent.ACTION_UP
                        && (k.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                        || k.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    showBanner();
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "onUnhandledInput failed: " + t);
        }
        return false;
    }

    /** content://android.media.tv/passthrough/&lt;inputId&gt; -> inputId (only inputs the framework knows). */
    private String parseInputId(Intent intent) {
        if (intent == null) return null;
        Uri uri = intent.getData();
        String id = null;
        if (uri != null) {
            try {
                List<String> seg = TvContract.isChannelUriForPassthroughInput(uri) ? uri.getPathSegments() : null;
                if (seg != null && seg.size() >= 2) id = seg.get(1);
            } catch (Throwable ignored) {
                // an address of another form names no input of ours
            }
        }
        if (TextUtils.isEmpty(id)) return null;
        // any passthrough input the framework knows (also a CEC child input), never an unknown id
        return HdmiInputs.isOurPortInput(this, id) || HdmiInputs.info(this, id) != null ? id : null;
    }
}
