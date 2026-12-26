// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.HdmiTvClient;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.ArrayMap;
import android.util.Log;

import org.lumen.system.FirstSetup;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Lives in the persistent app process and turns HDMI events into "open the HDMI viewer".
 * It only registers passive callbacks with system_server and never calls a HAL itself; the viewer
 * it opens is what acquires the hardware.
 *
 * <ul>
 *   <li><b>Plug</b>: TvInputManager.TvInputCallback.onInputStateChanged() for our port inputs
 *       (state from TvInputHardwareManager: TV HAL cable status and HdmiControlService hotplug).
 *       A change from anything else to INPUT_STATE_CONNECTED that is still CONNECTED after
 *       {@value #PLUG_DEBOUNCE_MS} ms shows the stock switch tip ({@link PlugTip}, {@link PlugTipWindow}: "About to
 *       switch to HDMI 1, press Back to cancel", stock XRMService HDMITipWindowManager); 3 s later, unless Back,
 *       HOME, recent apps or a signal out cancelled it, every rule is checked again and the viewer opens.</li>
 *   <li><b>CEC One Touch Play</b>: HdmiTvClient.InputChangeListener (&lt;Active Source&gt;).</li>
 *   <li><b>Port states</b> (PortState.changed, never a switch): every input state change, and an ARC / eARC audio
 *       device added or removed (AudioDeviceCallback: the soundbar on the ARC port woke or went to standby).</li>
 *   <li><b>Source at power-on</b> (BootSource, the stock choice home / HDMI 1 / HDMI 2, home by default): once
 *       per boot as soon as TvInputManager lists the chosen port (BootWindow: stock opens it at USER_UNLOCKED, the
 *       settle window below does not hold it), and {@value #WAKE_CHECK_DELAY_MS} ms after every wake (screen on after
 *       off, or the lamp-only standby left), as stock XRMService BootControlService
 *       (acon start and xgimi.intent.action.STR_ON); the chosen port even without a signal yet (stock enters it
 *       and shows no signal); an input a CEC source opened or is about to open wins, as stock says
 *       (signal_boot_source_info_tips).</li>
 * </ul>
 * Rules (all paths): nothing during the first {@value #START_SETTLE_MS} ms after process start but the power-on source;
 * nothing while the screen is off; nothing while org.lumen.projector is in its lamp-only standby
 * (lamp off, Android awake: HdmiInputs.isProjectorStandby asks its StandbyStateProvider at decision
 * time, and its STANDBY_CHANGED broadcast cancels pending switches at once), because the viewer and
 * its TIF hardware audio patch would play behind the black standby screen, and an AVR / console
 * re-asserting HPD must never light the projector (a CEC source's &lt;Active Source&gt;
 * may, only through the projector's own decision, see handleCecInputChange); nothing
 * before setup is complete; never re-open the input that is already on screen. Plug only: ignored within {@value #SCREEN_ON_GRACE_MS} ms after SCREEN_ON
 * (HPD bounces on wake) and when the only CEC device on the port is an audio system (soundbar).
 * CEC only: ignored within {@value #OWN_ROUTING_GUARD_MS} ms after our own portSelect().
 * Unplug handling (return to home) is done by {@link PassthroughActivity}.
 *
 * <p>Threading: everything runs on the main thread (callbacks are registered with a main-thread
 * Handler; the CEC listener, which arrives on a binder thread, posts to it), but for the questions to HDMI-CEC
 * ({@link PortState#ask}). Every entry point is crash-shielded.
 */
final class HdmiWatcher {
    private static final String TAG = "LumenHdmiWatcher";

    /** A plug must stay CONNECTED this long before we switch (HPD bounces during EDID/HDCP). */
    static final long PLUG_DEBOUNCE_MS = 2000;
    /** Ignore everything right after the process (= boot) starts: HAL and CEC states settle (BootWindow). */
    static final long START_SETTLE_MS = BootWindow.SETTLE_MS;
    /** HPD may bounce when the projector leaves standby; that is not a user "plug". */
    static final long SCREEN_ON_GRACE_MS = 10000;
    /** CEC &lt;Active Source&gt; bursts are coalesced; the screen may still be waking up. */
    static final long CEC_DEBOUNCE_MS = 2000;
    /** Routing that our own portSelect() triggered comes back through the same listener. */
    static final long OWN_ROUTING_GUARD_MS = 10000;
    /**
     * After a wake the power-on source opens this late: stock waits 2 s plus until the suspend ends; a CEC source
     * that woke the projector sends &lt;Active Source&gt; only after Android is up, and its input wins.
     */
    static final long WAKE_CHECK_DELAY_MS = 5000;

    private static final String REASON_PLUG = "plug";
    /** The plug's switch when the tip's time is up (the viewer still opens with reason {@link #REASON_PLUG}). */
    private static final String REASON_PLUG_TIP = "plug_tip";
    private static final String REASON_CEC = "cec";
    /** The projector left its standby for this CEC source (CecPolicy accepted the wake). */
    private static final String REASON_CEC_WAKE = "cec_wake";
    private static final String REASON_BOOT = "boot";
    private static final String REASON_WAKE = "wake";

    private static HdmiWatcher sInstance;

    private final Context mContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final BootWindow mBootWindow = new BootWindow(SystemClock.uptimeMillis());
    // ---- main-thread state ----
    private final Map<String, Integer> mStates = new ArrayMap<>();
    private final Map<String, Runnable> mPendingPlug = new ArrayMap<>();
    private Runnable mPendingCec;
    private long mScreenOnAt;
    /** The screen went off since the process started (a later SCREEN_ON is a wake, not the boot). */
    private boolean mScreenWasOff;
    /** The last CEC input change (uptime ms), so a wake check yields to a CEC source that woke the projector. */
    private long mCecChangeAt;
    private long mWakeAt;
    private final Runnable mWakeCheck = Safe.wrap(TAG, "wakeCheck", this::wakeCheck);
    private boolean mCecRegistered;
    private TvInputManager mTim;

    /** org.lumen.projector entered / left its lamp-only standby (signature-permission broadcast). */
    private final BroadcastReceiver mStandbyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Safe.run(TAG, "standby broadcast", () -> {
                boolean on = intent != null && intent.getBooleanExtra("standby", false);
                Log.i(TAG, "projector standby " + (on ? "entered" : "left"));
                if (on) {
                    cancelAllPending("projector standby");
                } else {
                    scheduleWakeCheck("projector standby left");
                }
            });
        }
    };

    private final BroadcastReceiver mScreenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Safe.run(TAG, "screen broadcast", () -> {
                String action = intent == null ? null : intent.getAction();
                if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    mScreenOnAt = SystemClock.uptimeMillis();
                    registerCec();                        // for a unit whose HDMI-CEC came up later than the tries at the start
                    if (mScreenWasOff) scheduleWakeCheck("screen on");
                } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    mScreenWasOff = true;
                    cancelAllPending("screen off");
                }
            });
        }
    };

    private final TvInputManager.TvInputCallback mCallback = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputAdded(String inputId) {
            Safe.run(TAG, "onInputAdded", () -> {
                if (!HdmiInputs.isOurPortInput(mContext, inputId)) return;
                // TvInputManager caches CONNECTED for a just-added input; the real state follows via
                // onInputStateChanged (TvInputHardwareManager.addHardwareInput posts it). A source
                // already plugged in at boot therefore does NOT count as a plug.
                mStates.put(inputId, HdmiInputs.stateOf(mContext, inputId));
                Log.i(TAG, "input added " + inputId + " state=" + mStates.get(inputId));
                bootEvent("input added");
            });
        }

        @Override
        public void onInputRemoved(String inputId) {
            Safe.run(TAG, "onInputRemoved", () -> {
                mStates.remove(inputId);
                cancelPlug(inputId);
            });
        }

        @Override
        public void onInputStateChanged(String inputId, int state) {
            Safe.run(TAG, "onInputStateChanged", () -> {
                PortState.changed(mContext, "input state");   // port (+5V) and CEC child (power) states
                handleState(inputId, state);
            });
        }
    };

    /**
     * An ARC / eARC soundbar waking or going to standby adds or removes its audio device. It is on no TV input (the
     * framework gives only sources one), so this is the event of its port's state (PortState: a soundbar on the port
     * makes it connected and names it).
     */
    private final AudioDeviceCallback mArcCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
            Safe.run(TAG, "arc added", () -> arcChanged(added, "added"));
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            Safe.run(TAG, "arc removed", () -> arcChanged(removed, "removed"));
        }
    };

    private void arcChanged(AudioDeviceInfo[] devices, String what) {
        if (devices == null) return;
        for (AudioDeviceInfo d : devices) {
            int type = d == null ? 0 : d.getType();
            if (type == AudioDeviceInfo.TYPE_HDMI_ARC || type == AudioDeviceInfo.TYPE_HDMI_EARC) {
                PortState.changed(mContext, "arc device " + what);
                return;
            }
        }
    }

    /** Invoked by HdmiControlService on a binder thread. */
    private final HdmiTvClient.InputChangeListener mCecListener = info -> {
        try {
            mHandler.post(Safe.wrap(TAG, "CEC input change", () -> handleCecInputChange(info)));
        } catch (Throwable t) {
            Log.w(TAG, "CEC listener post failed: " + t);
        }
    };

    static synchronized void start(Context appContext) {
        if (sInstance != null) return;
        sInstance = new HdmiWatcher(appContext);
        sInstance.init();
    }

    private HdmiWatcher(Context c) {
        mContext = c.getApplicationContext();
    }

    private void init() {
        mTim = HdmiInputs.tim(mContext);
        if (mTim == null) {
            Log.w(TAG, "no TvInputManager (android.software.live_tv missing?)");
            return;
        }
        try {
            mTim.registerCallback(mCallback, mHandler);
        } catch (Throwable t) {
            Log.e(TAG, "registerCallback failed", t);
            return;
        }
        for (TvInputInfo info : HdmiInputs.portInputs(mContext)) {
            mStates.put(info.getId(), HdmiInputs.stateOf(mContext, info.getId()));
        }
        Log.i(TAG, "started, inputs=" + mStates);
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            mContext.registerReceiver(mScreenReceiver, f, null, mHandler, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "screen receiver failed: " + t);
        }
        try {
            // only org.lumen.projector (holder of the signature permission) can send it
            mContext.registerReceiver(mStandbyReceiver, new IntentFilter(HdmiInputs.ACTION_PROJECTOR_STANDBY_CHANGED),
                    HdmiInputs.PERMISSION_PROJECTOR_STANDBY, mHandler, Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "standby receiver failed: " + t);
        }
        try {
            AudioManager am = mContext.getSystemService(AudioManager.class);
            if (am != null) am.registerAudioDeviceCallback(mArcCallback, mHandler);
        } catch (Throwable t) {
            Log.w(TAG, "audio device callback failed: " + t);
        }
        // setInputChangeListener only stores the listener in system_server (no CEC traffic).
        // HdmiControlManager may have no TV client very early; retry a couple of times.
        mHandler.post(Safe.wrap(TAG, "registerCec", this::registerCec));
        mHandler.postDelayed(Safe.wrap(TAG, "registerCec", this::registerCec), 15000);
        mHandler.postDelayed(Safe.wrap(TAG, "registerCec", this::registerCec), 60000);
        bootEvent("start");
    }

    private void registerCec() {
        if (mCecRegistered) return;
        PortState.ask(() -> CecHelper.setInputChangeListener(mContext, mCecListener), done -> {
            mCecRegistered = done;
            Log.i(TAG, "CEC input change listener registered=" + done);
        });
    }

    // ------------------------------------------------------------------ plug

    private void handleState(String inputId, int state) {
        if (!HdmiInputs.isOurPortInput(mContext, inputId)) return;
        Integer prev = mStates.put(inputId, state);
        Log.i(TAG, "state " + inputId + ": " + prev + " -> " + state);
        if (state != TvInputManager.INPUT_STATE_CONNECTED) {
            cancelPlug(inputId);
            // stock SignalChangeReceiver.onSignalOut: a signal out cancels the switch tip
            if (prev != null && prev == TvInputManager.INPUT_STATE_CONNECTED) tip().onSignalOut(inputId);
            return;
        }
        if (prev != null && prev == TvInputManager.INPUT_STATE_CONNECTED) return;
        // Rules are applied at event time (a plug inside a window is dropped, not postponed) and
        // again when the debounce expires.
        String skip = commonSkipReason(true, false);
        if (skip != null) {
            Log.i(TAG, "ignore plug of " + inputId + ": " + skip);
            return;
        }
        if (!Prefs.get(mContext, Prefs.AUTO_SWITCH)) {
            Log.i(TAG, "ignore plug of " + inputId + ": auto-switch is off");
            return;
        }
        cancelPlug(inputId);
        Runnable r = Safe.wrap(TAG, "plug " + inputId, () -> {
            mPendingPlug.remove(inputId);
            tryOpen(inputId, REASON_PLUG);
        });
        mPendingPlug.put(inputId, r);
        mHandler.postDelayed(r, PLUG_DEBOUNCE_MS);
    }

    private void cancelPlug(String inputId) {
        Runnable r = mPendingPlug.remove(inputId);
        if (r != null) mHandler.removeCallbacks(r);
    }

    private void cancelAllPending(String why) {
        if (!mPendingPlug.isEmpty() || mPendingCec != null) {
            Log.i(TAG, "cancel pending switches: " + why);
        }
        List<String> ids = new ArrayList<>(mPendingPlug.keySet());
        for (String id : ids) cancelPlug(id);
        if (mPendingCec != null) {
            mHandler.removeCallbacks(mPendingCec);
            mPendingCec = null;
        }
        mHandler.removeCallbacks(mWakeCheck);
        tip().dismiss(why);
    }

    private PlugTip tip() {
        return PlugTipWindow.get(mContext).tip();
    }

    private static boolean isPlug(String reason) {
        return REASON_PLUG.equals(reason) || REASON_PLUG_TIP.equals(reason);
    }

    /** Null when an automatic switch is allowed right now. */
    private String commonSkipReason(boolean screenOnGrace, boolean powerOnSource) {
        long now = SystemClock.uptimeMillis();
        if (mBootWindow.blocks(now, powerOnSource)) return "first 30 s after process start";
        if (!HdmiInputs.isInteractive(mContext)) return "screen is off";
        if (HdmiInputs.isProjectorStandby(mContext)) return "projector in standby (lamp off)";
        if (screenOnGrace && mScreenOnAt != 0 && now - mScreenOnAt < SCREEN_ON_GRACE_MS) {
            return "within 10 s after screen on";
        }
        if (!FirstSetup.done(mContext)) return "setup not complete";
        return null;
    }

    /** Every rule again, then the viewer. A plug first asks what is on the port, for a soundbar is no source. */
    private void tryOpen(String inputId, String reason) {
        if (!isPlug(reason)) {
            open(inputId, reason);
            return;
        }
        PortState.ask(() -> {
            int port = HdmiInputs.portOf(HdmiInputs.info(mContext, inputId));
            return port > 0 && CecHelper.isAudioSystemOnlyPort(mContext, port);
        }, soundbar -> {
            if (soundbar) Log.i(TAG, "skip plug of " + inputId + ": only a CEC audio system (soundbar/AVR) on its port");
            else open(inputId, reason);
        });
    }

    private void open(String inputId, String reason) {
        int state = HdmiInputs.stateOf(mContext, HdmiInputs.stateInputId(mContext, inputId));
        if (REASON_CEC.equals(reason) || REASON_CEC_WAKE.equals(reason)) {
            // A source that just sent <Active Source> is on; accept STANDBY (HPD-less sources).
            if (state == TvInputManager.INPUT_STATE_DISCONNECTED) {
                Log.i(TAG, "skip " + reason + " " + inputId + ": input disconnected");
                return;
            }
        } else if (REASON_BOOT.equals(reason) || REASON_WAKE.equals(reason)) {
            // the chosen power-on source opens in any state: the viewer shows its own no signal / not connected card
        } else if (state != TvInputManager.INPUT_STATE_CONNECTED) {
            Log.i(TAG, "skip " + reason + " " + inputId + ": not connected any more");
            return;
        }
        String skip = commonSkipReason(isPlug(reason), REASON_BOOT.equals(reason));
        if (skip != null) {
            Log.i(TAG, "skip " + reason + " " + inputId + ": " + skip);
            return;
        }
        String showing = PassthroughActivity.sShowingInputId;
        if (isPlug(reason)) {
            // stock XRMService onSignalIn: no switch while the HDMI player is in front (PlugSwitch)
            String no = PlugSwitch.skipReason(inputId, showing);
            if (no != null) {
                Log.i(TAG, "skip plug of " + inputId + ": " + no);
                return;
            }
        }
        if (inputId.equals(showing)) {
            Log.i(TAG, "skip " + reason + ": already showing " + inputId);
            return;
        }
        if (showing != null && !isPlug(reason)
                && HdmiInputs.stateInputId(mContext, inputId).equals(HdmiInputs.stateInputId(mContext, showing))) {
            // The port input vs. its CEC child input: the same picture, no re-tune
            Log.i(TAG, "skip " + reason + ": already showing that HDMI port (" + showing + ")");
            return;
        }
        if (REASON_PLUG.equals(reason)) {
            // stock XRMService onSignalIn -> HDMITipWindowManager.show: the tip first, the switch 3 s later
            PlugTipWindow.get(mContext).show(inputId, id -> tryOpen(id, REASON_PLUG_TIP));
            return;
        }
        tip().dismiss("switch to " + inputId + " (" + reason + ")");
        HdmiInputs.openViewer(mContext, inputId, isPlug(reason) ? REASON_PLUG : reason);
    }

    // ------------------------------------------------------------------ CEC One Touch Play

    /**
     * HdmiCecLocalDeviceTv.updateActiveInput -> HdmiControlService.invokeInputChangeListener.
     * No input switch before setup is complete (stock XRMService SignalService
     * switches only with tv_user_setup_complete set); own routing ignored; with the projector in its lamp-only
     * standby (STR blocked, Android awake) a CEC SOURCE asks the projector (StandbyStateProvider "cec_wake": the two
     * HDMI-CEC power switches, as stock, during the setup too) and its input opens only when the projector accepted
     * and the setup is complete; otherwise (projector on) the v6.x One Touch Play switch, now to the device's CEC
     * child input. Audio systems and unregistered sources never wake or switch. From STR the projector wakes through
     * PM51 (cec0) and this listener only sees the source's &lt;Active Source&gt;
     * after Android is up.
     */
    private void handleCecInputChange(HdmiDeviceInfo info) {
        Log.i(TAG, "CEC input change: " + info);
        if (info == null) return;
        mCecChangeAt = SystemClock.uptimeMillis();
        // INACTIVE_DEVICE / internal source (port <= 0): we never yank the user away.
        int port = info.getPortId();
        if (port <= 0) return;
        long since = SystemClock.uptimeMillis() - CecHelper.lastPortSelectAt();
        if (CecHelper.lastPortSelectAt() != 0 && since < OWN_ROUTING_GUARD_MS) {
            Log.i(TAG, "ignore CEC input change: caused by our own routing " + since + " ms ago");
            return;
        }
        boolean setup = FirstSetup.done(mContext);
        boolean source = info.isCecDevice() && HdmiInputService.isSourceType(info.getDeviceType())
                && info.getLogicalAddress() > 0 && info.getLogicalAddress() < 15;
        String portInput = HdmiInputs.findInputIdForPort(mContext, port);
        if (portInput == null) return;
        String child = source ? HdmiInputs.findChildInputId(mContext, info.getId()) : null;
        final String inputId = child != null ? child : portInput;
        String reason = REASON_CEC;
        if (HdmiInputs.isProjectorStandby(mContext)) {
            if (!source) {
                Log.i(TAG, "ignore CEC input change during projector standby: not a source device");
                return;
            }
            if (HdmiInputs.stateOf(mContext, portInput) == TvInputManager.INPUT_STATE_DISCONNECTED) {
                Log.i(TAG, "ignore CEC input change during projector standby: HDMI " + port + " disconnected");
                return;
            }
            if (CrashGuard.isSafeMode()) {
                Log.i(TAG, "ignore CEC input change during projector standby: safe mode");
                return;
            }
            if (!HdmiInputs.projectorCecWake(mContext, info)) {
                Log.i(TAG, "CEC wake refused by the projector");
                return;
            }
            if (!setup) {
                // the wake is the two HDMI-CEC switches' alone, as the stock PM wake from STR; the input switch waits
                // for the setup, as stock XRMService SignalService (tv_user_setup_complete)
                Log.i(TAG, "CEC wake accepted by the projector; setup not complete: no input switch");
                return;
            }
            Log.i(TAG, "CEC wake accepted by the projector: opening " + inputId);
            reason = REASON_CEC_WAKE;
        } else if (!setup) {
            Log.i(TAG, "ignore CEC input change: setup not complete");
            return;
        } else if (!Prefs.get(mContext, Prefs.CEC_ONE_TOUCH_PLAY)) {
            return;
        }
        if (mPendingCec != null) mHandler.removeCallbacks(mPendingCec);
        final String why = reason;
        final Runnable r = Safe.wrap(TAG, "cec " + inputId, () -> {
            mPendingCec = null;
            tryOpen(inputId, why);
        });
        mPendingCec = r;
        // the projector's lamp / screen may still be waking up
        mHandler.postDelayed(r, CEC_DEBOUNCE_MS);
    }

    // ------------------------------------------------------------------ open on boot

    /** The start or a port input added: the source chosen for power-on opens as soon as its port input exists. */
    private void bootEvent(String why) {
        int port = BootSource.get(mContext);
        if (port == BootSource.HOME) return;
        boolean listed = HdmiInputs.findInputIdForPort(mContext, port) != null;
        if (!mBootWindow.openNow(SystemClock.uptimeMillis(), listed)) return;
        Log.i(TAG, "boot source HDMI " + port + " (" + why + ")");
        bootCheck();
    }

    /** Once per boot: the source chosen for power-on (BootSource). */
    private void bootCheck() {
        String bootId = CrashGuard.bootId();
        if (!"unknown".equals(bootId)
                && bootId.equals(Prefs.getString(mContext, Prefs.BOOT_OPENED_FOR))) {
            return; // the process restarted within the same boot
        }
        if (!"unknown".equals(bootId)) Prefs.setString(mContext, Prefs.BOOT_OPENED_FOR, bootId);
        openBootSource(REASON_BOOT);
    }

    private void scheduleWakeCheck(String why) {
        if (BootSource.get(mContext) == BootSource.HOME) return;
        Log.i(TAG, "wake (" + why + "): boot source check in " + WAKE_CHECK_DELAY_MS + " ms");
        mWakeAt = SystemClock.uptimeMillis();
        mHandler.removeCallbacks(mWakeCheck);
        mHandler.postDelayed(mWakeCheck, WAKE_CHECK_DELAY_MS);
    }

    /** After a wake: the power-on source again (stock STR_ON), unless a CEC source spoke since the wake. */
    private void wakeCheck() {
        if (mPendingCec != null || (mCecChangeAt != 0 && mCecChangeAt >= mWakeAt)) {
            Log.i(TAG, "boot source on wake skipped: a CEC source asked for its input (CEC first)");
            return;
        }
        openBootSource(REASON_WAKE);
    }

    /** The source chosen for power-on, unless it is home or a CEC source already opened an input. */
    private void openBootSource(String reason) {
        int port = BootSource.get(mContext);
        if (port == BootSource.HOME) return;
        String showing = PassthroughActivity.sShowingInputId;
        if (REASON_BOOT.equals(reason) && showing != null) {
            Log.i(TAG, "boot source HDMI " + port + " skipped: " + showing + " is open (CEC first)");
            return;
        }
        String pick = HdmiInputs.findInputIdForPort(mContext, port);
        if (pick == null) {
            Log.i(TAG, "boot source HDMI " + port + ": no such input");
            return;
        }
        tryOpen(pick, reason);
    }
}
