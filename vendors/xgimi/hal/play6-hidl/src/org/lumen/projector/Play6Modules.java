// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;

import org.lumen.audio.SoundOutput;
import org.lumen.hdmi.TvEvents;
import org.lumen.play6.VendorStart;
import org.lumen.projector.ambient.AmbientLight;
import org.lumen.projector.audio.Play6AudioPath;
import org.lumen.projector.audio.Play6Peq;
import org.lumen.projector.battery.Battery;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.cec.CecVendorWake;
import org.lumen.projector.cec.Play6CecWake;
import org.lumen.projector.diag.Probe;
import org.lumen.projector.dream.LoanedLight;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.host.CommonSteps;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.lens.LensWatcher;
import org.lumen.projector.panel.GmpfSensorReader;
import org.lumen.projector.panel.MenuSignalText;
import org.lumen.projector.panel.Play6AdjustSession;
import org.lumen.projector.panel.Play6SignalReader;
import org.lumen.projector.panel.ProfileSound;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.XgimiSystemPage;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.power.LampStandby;
import org.lumen.projector.power.Play6Sleep;
import org.lumen.projector.power.UiReady17;
import org.lumen.projector.remote.ProjectorRemoteHost;
import org.lumen.projector.setup.SetupBridgeProvider;
import org.lumen.projector.setup.SetupEvents;
import org.lumen.projector.source.GmpfTvEvents;
import org.lumen.projector.source.Play6Hdmi;
import org.lumen.projector.speaker.Lid;
import org.lumen.projector.speaker.SpeakerMode;
import org.lumen.projector.sys.AndroidBoot;
import org.lumen.projector.voice.AssistantHost;
import org.lumen.remote.RemotePairing;
import org.lumen.sensors.SensorPanel;
import org.lumen.signal.SignalPanel;
import org.lumen.stats.StatsJob;
import org.lumen.voice.Assistant;
import org.lumen.xgimi.audio.PathSwitch;
import org.lumen.xgimi.phone.PhoneRemote;

import java.util.ArrayList;
import java.util.List;

/**
 * The parts of the projector app on the Play 6. The vendor turns the projector off a few seconds after its logo unless the stock
 * boot handshake runs ({@link VendorStart}), so that one comes first of all and before the unlock.
 *
 * <p>Everything else that talks to the vendor waits for a gate, looked at every 500 ms on p6-hal (no wake lock): the boot is
 * complete, the boot animation is over, the user has unlocked the projector, and the handshake's thread "lumen-boot" has ended;
 * then 2 s more. There is no limit: a handshake that never ends keeps the gate closed, and the log says so every 30 s. Until
 * then the Hal facade refuses every call.
 *
 * <p>Before the gate only what needs no vendor: the power key, the microphone key, the screensaver, the phone's remote, Lumen Core. Behind it the
 * parts that hook into the connection, then the connection itself (the focus listener 298 / 306 and the power listener 235 / 242
 * first, power/UiReady17 with 307(17) last, so that the events of the autofocus that 17 starts are heard), then what needs
 * Android: the step after a boot, the remote, the end of an interrupted first setup, names and volume, once.
 *
 * <p>The setup flags are Lumen Setup's: {@link #provisionIfNoSetup} sets them only when no setup app can do it, and
 * {@link #resumeSetupIfNotHome} starts the Setup when they are still 0 and HOME leads elsewhere. The one-shot flags of this class
 * are in device protected preferences ({@link #PREFS}); what keeps its own in the user's storage starts behind the gate.
 */
public final class Play6Modules implements ProjectorModules {
    private static final String TAG = "LumenHal";
    private static final long GATE_POLL_MS = 500;
    private static final long GATE_EXTRA_MS = 2_000;
    private static final long GATE_LOG_EVERY_MS = 30_000;
    private static final String HANDSHAKE_THREAD = "lumen-boot";
    /** Device-protected prefs of the Play 6 one-shot flags (here, power/UiReady17, game/GameMode, the focus motor). */
    static final String PREFS = "p6";
    private static final String K_NAME_DONE = "device_name_init";
    /** The stock default device and Bluetooth names were replaced (fixStockNamesOnce). */
    private static final String K_NAMES_STOCK_DONE = "stock_names_fixed";
    private static final String K_SPEAKER_DONE = "spk_init";
    /** STREAM_MUSIC index of 100, see fixSpeakerVolumeOnce. */
    private static final int SPEAKER_INIT_INDEX = 8;
    /** Lumen Setup's one activity: HOME priority 10, no SETUP_WIZARD category, disabled by itself at its end. */
    private static final ComponentName LUMEN_SETUP =
            new ComponentName("org.lumen.setup", "org.lumen.setup.SetupActivity");
    /** Disabled components too, and direct-boot aware or not, so a locked user's lookup still finds it. */
    private static final int MATCH_ANY = PackageManager.MATCH_DISABLED_COMPONENTS
            | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
            | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;

    // p6-hal thread state
    private long waitSince = -1;
    private long lastGateLog = -GATE_LOG_EVERY_MS;

    @Override public void vendorStart(Context app) { VendorStart.run(app); }

    @Override public boolean ours(Context app) {
        return Device.isPlay6();
    }

    /** This app never moved them on the Play 6, so an old file here is older than the one of today and must not replace it. */
    @Override public void oldPreferences(Context app) {}

    /** Posts only: no call to the vendor, no file, no wait. */
    @Override public void processStart(App app) {
        Hal.init(app);
        CommonSteps.menuKeys(app).run();
        // wiped data: the setup flags are Lumen Setup's; only without a setup app are they set here
        Hal.worker().post(() -> ModuleStep.run("provisioning", () -> provisionIfNoSetup(app)));
        // the power key, the sleep timer, the wake curtain and the display
        Ui.main().post(() -> Play6Sleep.install(app));
        // the idle time is ours, so it needs no vendor; the light waits for the connection
        ModuleStep.run("Screensaver", () -> Screensaver.install(app, new LoanedLight(app)));
        app.listenToScreen();
        // the microphone key opens the search before the gate too
        ModuleStep.run("Assistant", () -> Assistant.install(app, new AssistantHost(true)));
        ModuleStep.run("PhoneRemote", () -> PhoneRemote.start(app));
        ModuleStep.run("About", XgimiSystemPage::install);
        CommonSteps.lumenCore(app).run();
    }

    /** The power key and the microphone key are set up in {@link #processStart}. */
    @Override public boolean keysBeforeParts() { return true; }

    @Override public void whenReady(App app, Runnable start) { Hal.worker().post(() -> gateTick(app, start)); }

    /** p6-hal: one look at the gate conditions. */
    private void gateTick(Context app, Runnable open) {
        long now = SystemClock.elapsedRealtime();
        if (waitSince < 0) waitSince = now;
        String why = gateBlocker(app);
        if (why != null) {
            if (now - lastGateLog >= GATE_LOG_EVERY_MS) {
                lastGateLog = now;
                Log.i(TAG, "gate closed: " + why + " (waiting " + (now - waitSince) / 1000 + " s)");
            }
            Hal.worker().postDelayed(() -> gateTick(app, open), GATE_POLL_MS);
            return;
        }
        Hal.worker().postDelayed(open, GATE_EXTRA_MS);
    }

    /** The first gate condition that does not hold yet, or null. p6-hal. */
    private static String gateBlocker(Context app) {
        if (!"1".equals(SystemProperties.get("sys.boot_completed", ""))) return "sys.boot_completed";
        if ("running".equals(SystemProperties.get("init.svc.bootanim", ""))) return "boot animation";
        UserManager um = app.getSystemService(UserManager.class);
        if (um == null || !um.isUserUnlocked()) return "user locked";
        if (handshakeRunning()) return "boot handshake (" + HANDSHAKE_THREAD + ") running";
        return null;
    }

    /** A live thread "lumen-boot" in this process (BootHandshake). Read only. */
    private static boolean handshakeRunning() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (HANDSHAKE_THREAD.equals(t.getName()) && t.isAlive()) return true;
        }
        return false;
    }

    /** p6-hal, behind the gate. A hook of a connection calls nobody before {@link Hal#openGate}. */
    @Override public List<ModuleStep> steps(App app) {
        List<ModuleStep> s = new ArrayList<>();
        s.add(ModuleStep.of("gate", () -> logGate(app)));
        // test builds only: a connected hook for once, so it reads after 307(17)
        s.add(ModuleStep.of("Probe", () -> Probe.install(app)));
        // connected hooks: what a card that adjusts the picture and a lowered light still owe
        s.add(ModuleStep.of("Play6AdjustSession", () -> Play6AdjustSession.install(app)));
        s.add(ModuleStep.of("AmbientLight", () -> AmbientLight.install(app)));
        // connected hook, and a speaker Bluetooth role left set goes back to normal
        s.add(ModuleStep.of("SpeakerMode", () -> SpeakerMode.install(app)));
        // connected and SCREEN_ON hooks: the equalizer of the built-in speaker
        s.add(ModuleStep.of("Play6Peq", () -> Play6Peq.install(app)));
        // as stock: closing / opening the projector (IGmpf 227 event type 4) starts / ends the ambient speaker
        s.add(ModuleStep.of("SpeakerMode lid", () -> Lid.install(app)));
        // connected and screen hooks: the magnetic lens mode, IGmpf2 84 / 75 polled while lit
        s.add(ModuleStep.of("LensWatcher", () -> LensWatcher.install(app)));
        // connected, power event and screen hooks
        s.add(ModuleStep.of("Battery", () -> Battery.install(app)));
        // the vendor path switch and the chip levels, the A2DP force-use fix; behind the gate sys.boot_completed is 1, so
        // PathSwitch.install runs its boot step itself
        s.add(ModuleStep.of("Play6AudioPath", () -> Play6AudioPath.install(app)));
        // after the path switch
        s.add(ModuleStep.of("SoundOutput", () -> SoundOutput.install(app, new ProfileSound(app) {
            @Override public boolean formatOnArc() { return PathSwitch.onArc(); }

            @Override public long reapplyAfterMs() { return 30_000; }
        })));
        s.add(CommonSteps.bootSound(app));
        s.add(ModuleStep.of("EyeGuard", () -> EyeGuard.install(app)));
        // connected and SCREEN_ON hooks: IGmpf 698 follows the HDMI sessions of tvinput
        s.add(ModuleStep.of("Play6Hdmi", () -> Play6Hdmi.install(app)));
        s.add(ModuleStep.of("picture modes", () -> PictureModes.load(() -> app.getAssets().open(PictureModes.ASSET))));
        s.add(ModuleStep.of("SignalPanel", () -> SignalPanel.install(app, new Play6SignalReader(), new MenuSignalText())));
        s.add(ModuleStep.of("SensorPanel", () -> SensorPanel.install(app, new GmpfSensorReader())));
        // connected hook and focus listener: the "hal" and "af" events for Lumen Setup
        s.add(ModuleStep.of("SetupEvents", () -> SetupEvents.install(app)));
        // HDMI-CEC power, on its own thread: the vendor's wake flag, tried again at every connection until it went through, the
        // standby and the devices. No stock defaults here: before the page came only the user could store a switch
        s.add(ModuleStep.of("CecVendorWake", () -> {
            CecVendorWake.install(app, Play6CecWake.INSTANCE, CecVendorWake.Writer.SWITCHES, 0, null);
            Hal.addConnectedListener(CecVendorWake::again);
        }));
        s.add(ModuleStep.of("CecPolicy", () -> CecPolicy.install(app, why -> LampStandby.exitForCec(app, why))));
        // the picture values of every input: a stable signal or a picture mode event lets the input on screen take what a copy left for it
        s.add(ModuleStep.of("ProjectorMenu.installInputs", () -> {
            ProjectorMenu.installInputs(app);
            TvEvents.add(ProjectorMenu::onTvEvent);
        }));
        // connected hooks: the vendor's TV events, then the stock AI picture quality (scene 16 over AI)
        s.add(ModuleStep.of("GmpfTvEvents", GmpfTvEvents::install));
        s.add(ModuleStep.of("menu values", () -> Hal.addConnectedListener(ProjectorMenu::moved)));      // an open page has those of the vendor before
        s.add(ModuleStep.of("AiScenePolicy", () -> AiScenePolicy.install(app)));
        s.add(ModuleStep.of("Hal", () -> Hal.openGate(() -> UiReady17.sendOnce(app))));
        // the Setup's recorded launcher choice counts here when its set_launcher failed
        s.add(ModuleStep.of("AndroidBoot", () -> AndroidBoot.run(app, "start gate")));
        // the SetupBridge answers remote_state from RemotePairing only once it is installed here, in gate order
        s.add(ModuleStep.of("RemotePairing", () -> Ui.main().post(() -> {
            RemotePairing.install(app, new ProjectorRemoteHost());
            SetupBridgeProvider.remoteStarted();
        })));
        // flags still 0, Lumen Setup enabled, HOME resolves elsewhere: an interrupted finish, the Setup goes on
        s.add(ModuleStep.of("setup hand-off", () -> resumeSetupIfNotHome(app)));
        s.add(ModuleStep.of("device name", () -> fixDeviceNameOnce(app)));
        s.add(ModuleStep.of("stock names", () -> fixStockNamesOnce(app)));
        s.add(ModuleStep.of("speaker volume", () -> fixSpeakerVolumeOnce(app)));
        s.add(ModuleStep.of("Play6Sleep gate", () -> Play6Sleep.onGateOpen(app)));
        return s;
    }

    private void logGate(Context app) {
        String boot = Hal.bootId();
        String late = app.createDeviceProtectedStorageContext().getSharedPreferences("boot", Context.MODE_PRIVATE)
                .getString("boot_id_late", null);
        Log.i(TAG, "gate open " + SystemClock.elapsedRealtime() / 1000.0 + " s after boot (waited "
                + (SystemClock.elapsedRealtime() - waitSince) / 1000 + " s), handshake late stage "
                + (boot != null && boot.equals(late) ? "delivered this boot" : "not recorded for this boot"));
    }

    /** The handshake again, should the process not have been started as the persistent one it is; it runs once. */
    @Override public void bootHeard(Context c) { VendorStart.run(c); }

    /** What Android needs after a boot runs behind the gate. */
    @Override public void bootCompleted(Context c) { StatsJob.schedule(c); }

    @Override public void screenOff(Context c) { Play6Sleep.onScreenOff(c.getApplicationContext()); }

    @Override public void screenOn(Context c) { Play6Sleep.onScreenOn(); }

    /** The device-protected prefs {@link #PREFS}. */
    public static SharedPreferences prefs(Context app) {
        return app.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * The setup flags of wiped data. Lumen Setup (org.lumen.setup)
     * is the first-run flow of this image; it has no SETUP_WIZARD category (a plain HOME activity, priority
     * 10) and sets the three flags itself at its end, then disables its activity. While its activity is
     * installed and enabled the flags are left to it. Otherwise (an image without it, or the activity
     * disabled by hand with the flags still 0) and with no SETUP_WIZARD activity either (the LineageOS
     * wizard and TvProvision are removed), nothing would mark the device and the user as set up, and the
     * framework keeps HOME and the remote's app keys blocked: then the three flags a finished setup sets
     * are set here. It never clears a flag.
     */
    private static void provisionIfNoSetup(Context app) {
        ContentResolver cr = app.getContentResolver();
        boolean device = Settings.Global.getInt(cr, Settings.Global.DEVICE_PROVISIONED, 0) == 1;
        boolean user = Settings.Secure.getInt(cr, "user_setup_complete", 0) == 1;
        boolean tv = Settings.Secure.getInt(cr, "tv_user_setup_complete", 0) == 1;
        if (device && user && tv) return;
        if (componentEnabled(app, LUMEN_SETUP)) {
            Log.i(TAG, "provisioning: Lumen Setup is installed and enabled, left to it (device " + device
                    + ", user " + user + ", tv " + tv + ")");
            return;
        }
        Intent setup = new Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.SETUP_WIZARD");
        // enabled ones only, direct-boot aware or not (the user may still be locked here)
        if (!app.getPackageManager().queryIntentActivities(setup,
                PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE).isEmpty()) {
            Log.i(TAG, "provisioning: a setup app is installed, left to it");
            return;
        }
        if (!device) Settings.Global.putInt(cr, Settings.Global.DEVICE_PROVISIONED, 1);
        if (!user) Settings.Secure.putInt(cr, "user_setup_complete", 1);
        if (!tv) Settings.Secure.putInt(cr, "tv_user_setup_complete", 1);
        Log.i(TAG, "provisioning: no setup app, marked set up (device " + device + ", user " + user + ", tv " + tv
                + " before)");
    }

    /**
     * The setup hand-off at the start gate, p6-hal, once per boot.
     * Lumen Setup's finish saves the HOME role (set_launcher, its step 2) before it writes the three flags
     * (step 3). A power cut or a crash between the two leaves the flags at 0 and the Setup enabled in state
     * "finishing", while HOME may resolve to Lumen Home: then nothing starts the Setup, its headless re-finish
     * never runs, and {@link #provisionIfNoSetup} leaves the flags to it, so Lumen Home would stay with the app
     * keys, Source, the mic and HOME blocked. So when the flags are not all 1, the Setup's activity is enabled
     * and the HOME intent does not resolve to it, the Setup is started here; its own re-entry rules decide
     * (state finishing: the finish again, headless; otherwise its UI at the stored step). Nothing happens on
     * a wiped first boot (HOME is the Setup) or once the flags are 1. The Z9X Setup and its Finisher are
     * unchanged; this is the Play 6's net only.
     */
    private static void resumeSetupIfNotHome(Context app) {
        ContentResolver cr = app.getContentResolver();
        boolean device = Settings.Global.getInt(cr, Settings.Global.DEVICE_PROVISIONED, 0) == 1;
        boolean user = Settings.Secure.getInt(cr, "user_setup_complete", 0) == 1;
        boolean tv = Settings.Secure.getInt(cr, "tv_user_setup_complete", 0) == 1;
        if (device && user && tv) return;
        if (!componentEnabled(app, LUMEN_SETUP)) return;
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = app.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        ActivityInfo ai = ri == null ? null : ri.activityInfo;
        if (ai != null && LUMEN_SETUP.getPackageName().equals(ai.packageName)) return;   // HOME starts it itself
        String resolved = ai == null ? "nothing" : ai.packageName + "/" + ai.name;
        Log.w(TAG, "setup hand-off: setup flags not all set (device " + device + ", user " + user + ", tv " + tv
                + "), Lumen Setup enabled, HOME resolves to " + resolved + ": starting Lumen Setup");
        Ui.main().post(() -> {
            try {
                app.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(LUMEN_SETUP)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable t) {
                Log.w(TAG, "setup hand-off: start Lumen Setup: " + t);    // disabled meanwhile: its finish ran
            }
        });
    }

    /**
     * Effective enabled state of an activity: an explicit setting wins, DEFAULT means the manifest value and
     * the application's; false when it is not installed. A Play 6 copy of the package-private
     * LauncherSwitcher.componentEnabled (shared file, not edited for one device), plus the two direct-boot
     * match flags: this runs at process start, possibly before the user is unlocked, and a locked user's
     * lookup would otherwise not find an activity that is not direct-boot aware (Lumen Setup's is not), which
     * would read as "not installed" and set the flags under the Setup.
     */
    private static boolean componentEnabled(Context app, ComponentName cn) {
        PackageManager pm = app.getPackageManager();
        try {
            int st = pm.getComponentEnabledSetting(cn);
            if (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return true;
            if (st != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) return false;
            ActivityInfo ai = pm.getActivityInfo(cn, MATCH_ANY);
            return ai.enabled && ai.applicationInfo != null && ai.applicationInfo.enabled;
        } catch (Throwable t) {
            return false;                                   // not installed
        }
    }

    /**
     * Once per data: Settings.Global device_name becomes ro.product.model, only while it is empty or names
     * a Z9X, so Lumen Home's Z9X fallback name is never reached and no Z9X name is advertised over
     * Cast, AirPlay or Bluetooth. A name the user chose is kept.
     */
    private static void fixDeviceNameOnce(Context app) {
        SharedPreferences p = prefs(app);
        if (p.getBoolean(K_NAME_DONE, false)) return;
        ContentResolver cr = app.getContentResolver();
        String model = SystemProperties.get("ro.product.model", "").trim();
        String cur = Settings.Global.getString(cr, Settings.Global.DEVICE_NAME);
        boolean replace = cur == null || cur.trim().isEmpty() || cur.contains("Z9X");
        if (replace && !model.isEmpty() && !model.contains("Z9X")) {
            Settings.Global.putString(cr, Settings.Global.DEVICE_NAME, model);
            Log.i(TAG, "device_name '" + cur + "' -> '" + model + "'");
        } else {
            Log.i(TAG, "device_name kept: '" + cur + "' (model '" + model + "')");
        }
        p.edit().putBoolean(K_NAME_DONE, true).apply();
    }

    /**
     * After the stock firmware device_name is the stock TV name and the Bluetooth name "我的Play 6": once per data, a device name that is a stock or base default becomes ro.product.model (stock
     * system.ini DeviceShowName / BluetoothDeviceName, the model name), and a Bluetooth name that is a stock default
     * becomes the device name. A name the user typed is never touched (only the listed defaults). Nothing of
     * factory data is read or written: only Settings.Global device_name and BluetoothAdapter.setName. The flag is
     * set only when both are settled (Bluetooth off: tried again at the next start).
     */
    private static void fixStockNamesOnce(Context app) {
        SharedPreferences p = prefs(app);
        if (p.getBoolean(K_NAMES_STOCK_DONE, false)) return;
        ContentResolver cr = app.getContentResolver();
        String model = SystemProperties.get("ro.product.model", "").trim();
        if (model.isEmpty() || model.contains("Z9X")) return;
        String dev = Settings.Global.getString(cr, Settings.Global.DEVICE_NAME);
        if (dev == null || STOCK_DEVICE_NAMES.contains(dev.trim())) {
            Settings.Global.putString(cr, Settings.Global.DEVICE_NAME, model);
            Log.i(TAG, "device_name '" + dev + "' (stock default) -> '" + model + "'");
            dev = model;
        }
        try {
            android.bluetooth.BluetoothManager bm = app.getSystemService(android.bluetooth.BluetoothManager.class);
            android.bluetooth.BluetoothAdapter a = bm == null ? null : bm.getAdapter();
            if (a == null || a.getState() != android.bluetooth.BluetoothAdapter.STATE_ON) {
                Log.i(TAG, "bluetooth name: adapter not on, next start");
                return;
            }
            String bt = a.getName();
            if (bt != null && STOCK_BT_NAMES.contains(bt.trim())) {
                Log.i(TAG, "bluetooth name '" + bt + "' (stock default) -> '" + dev + "': " + a.setName(dev));
            } else {
                Log.i(TAG, "bluetooth name kept: '" + bt + "'");
            }
        } catch (Throwable t) {
            Log.w(TAG, "bluetooth name: " + t);
            return;
        }
        p.edit().putBoolean(K_NAMES_STOCK_DONE, true).apply();
    }

    /** Device names of the stock firmware and the base image (never a user's own name): stock data of the family. */
    private static final java.util.Set<String> STOCK_DEVICE_NAMES =
            Family.STOCK_DEVICE_NAMES;
    /** Bluetooth names of the stock firmware (its "my device" default and the other stock defaults). */
    private static final java.util.Set<String> STOCK_BT_NAMES =
            Family.STOCK_BT_NAMES;

    /**
     * Once per data, after the audio-jack fix of LumenFrameworkOverlay (without it Android routed
     * all media to a phantom wired headphone and left the speaker index at 0), because the first boot with the
     * fix would be silent. When media plays on the built-in speaker and its STREAM_MUSIC index is 0, set
     * {@link #SPEAKER_INIT_INDEX}. Decided only once the speaker is the active device (a boot that still
     * plays on the headphone checks again next boot).
     */
    private static void fixSpeakerVolumeOnce(Context app) {
        SharedPreferences p = prefs(app);
        if (p.getBoolean(K_SPEAKER_DONE, false)) return;
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am == null) return;
        AudioAttributes media = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
        List<AudioDeviceAttributes> devs = am.getDevicesForAttributes(media);
        int type = devs == null || devs.isEmpty() ? -1 : devs.get(0).getType();
        if (type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
            Log.i(TAG, "speaker volume: media plays on device type " + type + ", checked again next boot");
            return;
        }
        int idx = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (idx == 0) {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, SPEAKER_INIT_INDEX, 0);
            Log.i(TAG, "speaker volume: index 0 -> " + SPEAKER_INIT_INDEX + " (once)");
        } else {
            Log.i(TAG, "speaker volume: index " + idx + " kept");
        }
        p.edit().putBoolean(K_SPEAKER_DONE, true).apply();
    }
}
