// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.HdmiTvClient;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiopolicy.AudioProductStrategy;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.audio.PathSwitch;
import org.lumen.audio.MediaPath;
import org.lumen.audio.AutoOutput;
import org.lumen.audio.BtA2dp;
import org.lumen.audio.SoundbarMode;

import java.util.ArrayList;
import java.util.List;

/**
 * The sound output of the X50 (stock newsettings Sound > Output, voice_output), the audio format of the soundbar and the
 * CEC System Audio that goes with the choice. Port of the HB AudioOutputChoice + HbOutputOptions + SpdifOff +
 * HbSystemAudio (rules in {@link AudioRules}). No HAL call.
 *
 * Stock X50: VoiceHelper.setAudioDeviceV5 -> GimiAudioService.setAudioDeviceOn = AudioSystem.setForceUse(FOR_MEDIA,
 * 1 / 16 / 17 / 4 / 2 / 18): XGIMI-only force-use values that only XGIMI's patched audio server accepts. Lumen uses the
 * AOSP 14 way, AudioManager.setPreferredDeviceForStrategy(media strategy, device) (MODIFY_AUDIO_ROUTING, held as system
 * uid). Rows: Auto, Speaker, Soundbar (ARC / eARC on HDMI 1) while known, Bluetooth / wired / USB while connected, the
 * stored choice always. Optical (stock voice_audio_spdif, VoiceHelper.setAudioDeviceV5 -> force use 17) only on a model
 * whose chip table maps SPDIF to path 1 (stock audio.ini spdif_jack_type 1: X50 Ultra, Ultra Max, TITAN Noir, Pro, Max),
 * always listed (stock lists it always, the plug is not sensed), never picked by Auto (stock Egn_getDeviceForMedia).
 * The AOSP policy lists "Spdif" as attached and duplicates media to it (t7: media -> {hdmi_arc, spdif}), so unless the
 * optical jack is the choice SPDIF is marked non-default for media (setDeviceAsNonDefaultForStrategy, as HB / Z9X
 * SpdifOff) and the volume keys move the real output; chosen, that role goes first and SPDIF is the preferred device
 * (AOSP keeps the two roles apart: retire one before setting the other).
 *
 * Audio format (stock voice_arc_format: PCM, Passthrough, Auto = spdif_mode 0 / 1 / 2; MtkAudio sends
 * "digital_output_format=pcm|bypass|auto"): sent at boot, when ARC connects and on a choice; never chosen = PCM as stock.
 *
 * CEC (HbSystemAudio, hb-t12): with System Audio on AOSP forwards the volume keys to the soundbar even when the speaker
 * plays. Speaker / BT / wired / USB chosen = CEC volume control off, System Audio unchanged (stock: an output choice is
 * only FOR_MEDIA; turning it off for Speaker ended ARC, and the soundbar chosen later stayed silent under a running stream,
 * HB rig 2026-11-15); Soundbar / Auto = System Audio on (the framework's System Audio Control setting decides). CEC
 * volume control is applied on a choice, 10 s and 40 s after the start, 10 s after SCREEN_ON and when an ARC output
 * appears.
 *
 * Thread "lumen-audioout" for every AudioManager / HdmiControlManager write. Log tag X50AudioOut.
 */
final class AudioOutput {
    private static final String TAG = "LumenAudioOut";
    /** A plug of the 3.5 mm jack is reported by the kernel: the wired output is an Auto candidate (lumen-audio AutoOutput). */
    private static final boolean JACK_SENSED = true;
    static final String PREFS = "audio_output";
    static final String KEY_KIND = "kind";
    static final String KEY_ADDR = "addr";
    static final String KEY_FORMAT = "digital_format";
    private static final long START_CHECK_MS = 10_000L;
    private static final long START_RECHECK_MS = 40_000L;
    private static final long SCREEN_ON_CHECK_MS = 10_000L;
    private static final long ARC_CHECK_MS = 1_500L;
    private static final AudioAttributes MEDIA = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
    private static final Object CEC_TOKEN = new Object();

    private static Handler sH;
    private static Context sApp;
    private static boolean sArcSeen;
    /** A digital output format went to the HAL since ARC was last absent (MediaPath.formatOnArc). */
    private static volatile boolean sFormatSinceArc;
    private static volatile boolean sSoundbarSeen;

    private AudioOutput() {}

    /** App.onCreate (X50 only). */
    static synchronized void install(Context ctx) {
        if (sApp != null) return;
        try {
            sApp = ctx.getApplicationContext();
            HandlerThread t = new HandlerThread("lumen-audioout");
            t.start();
            sH = new Handler(t.getLooper());
            AudioManager am = sApp.getSystemService(AudioManager.class);
            if (am != null) {
                am.registerAudioDeviceCallback(new AudioDeviceCallback() {
                    @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) {
                        AutoOutput.added(d, AudioRules.AUTO.equals(kind(sApp)), JACK_SENSED);
                        apply("devices added");
                        arcFormat();
                        if (hasArc(d)) {
                            sSoundbarSeen = true;
                            cecCheck("ARC output added", ARC_CHECK_MS);
                        }
                    }
                    @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) {
                        AutoOutput.removed(d);
                        apply("devices removed");
                        arcFormat();
                    }
                }, sH);
                try {
                    am.addOnDevicesForAttributesChangedListener(MEDIA, sH::post, (attrs, devices) -> apply("media routing " + devices));
                } catch (Throwable e) {
                    Log.w(TAG, "routing listener not available: " + e);
                }
            }
            sH.post(() -> spdifOff("process start"));
            // a connected A2DP device that is not active is listed and made active on a Bluetooth choice (lumen-audio)
            BtA2dp.install(sApp, () -> { Handler h = sH; if (h != null) h.post(() -> apply("bluetooth")); });
            AutoOutput.chose(kind(sApp));                          // a stored manual choice, as stock's force use
            sH.post(() -> apply("process start"));
            sH.post(() -> {
                try {
                    HdmiControlManager m = hm(sApp);
                    if (m != null) m.addHdmiCecVolumeControlFeatureListener(r -> sH.post(r), v -> cecEnforce("volume control " + v));
                } catch (Throwable e) {
                    Log.w(TAG, "volume control listener: " + e);
                }
            });
            cecCheck("start", START_CHECK_MS);
            sH.postDelayed(() -> cecEnforce("start recheck"), START_RECHECK_MS);
            Log.i(TAG, "installed, choice " + kind(sApp) + ", format " + format(sApp));
        } catch (Throwable t) {
            Log.e(TAG, "install", t);
        }
    }

    /** BootReceiver. */
    static void onBootCompleted(Context ctx) {
        install(ctx);
        Handler h = sH;
        if (h == null) return;
        h.post(() -> spdifOff("boot completed"));
        h.post(() -> apply("boot completed"));
        h.post(() -> sendFormat("boot completed"));
    }

    /** App SCREEN_ON. */
    static void onScreenOn() {
        cecCheck("screen on", SCREEN_ON_CHECK_MS);
    }

    // ------------------------------------------------------------------ the menu's rows
    /** The stored choice (AudioRules kind), AUTO when none. */
    static String kind(Context ctx) {
        String k = prefs(ctx).getString(KEY_KIND, AudioRules.AUTO);
        for (String x : AudioRules.KINDS) if (x.equals(k)) return x;
        return AudioRules.AUTO;
    }

    /** The format sent now: the stored one, or PCM (stock default). */
    static String format(Context ctx) {
        String f = prefs(ctx).getString(KEY_FORMAT, null);
        return AudioRules.isFormat(f) ? f : AudioRules.FORMAT_DEFAULT;
    }

    /** The rows of the output choice now (AudioRules.kinds over AudioManager and the CEC device list). Any thread. */
    static List<String> rows(Context ctx) {
        List<String> connected = connectedKinds(ctx);
        boolean arcNow = connected.contains(AudioRules.ARC);
        boolean avr = audioSystem(ctx) != null;
        if (arcNow || avr) sSoundbarSeen = true;
        return AudioRules.kinds(connected, AudioRules.soundbarKnown(arcNow, avr, sSoundbarSeen), kind(ctx), optical());
    }

    /** This model has the optical jack: its chip table maps SPDIF to the stock path 1 (lumen-audio PathSwitch). */
    static boolean optical() {
        return PathSwitch.pathOf(AudioDeviceInfo.TYPE_LINE_DIGITAL) == MediaPath.OPTICAL;
    }

    /** The audio format row is shown (ARC now, or the soundbar chosen and known). Any thread. */
    static boolean formatRowVisible(Context ctx) {
        List<String> connected = connectedKinds(ctx);
        boolean arcNow = connected.contains(AudioRules.ARC);
        return AudioRules.formatRowVisible(arcNow, AudioRules.soundbarKnown(arcNow, false, sSoundbarSeen), kind(ctx));
    }

    /** The user chose an output (one CHOICE step). Main thread; the writes run on lumen-audioout. */
    static void choose(Context ctx, String k) {
        boolean known = false;
        for (String x : AudioRules.KINDS) known |= x.equals(k);
        if (!known) return;
        install(ctx);
        String addr = "";
        AudioManager am = ctx.getSystemService(AudioManager.class);
        AudioDeviceInfo d = am == null ? null : find(am, k, "");
        if (d != null && d.getAddress() != null) addr = d.getAddress();
        if (AudioRules.BT.equals(k)) {                                  // the connected device, also while not active
            String pick = BtA2dp.pick(prefs(ctx).getString(KEY_ADDR, ""));
            if (pick != null) addr = pick;
        }
        prefs(ctx).edit().putString(KEY_KIND, k).putString(KEY_ADDR, addr).apply();
        Log.i(TAG, "user chose " + k + (addr.isEmpty() ? "" : " " + addr));
        AutoOutput.chose(k);
        Handler h = sH;
        if (h == null) return;
        h.post(() -> apply("user"));
        h.post(() -> cecChoice(k));
    }

    static void chooseFormat(Context ctx, String wire) {
        if (!AudioRules.isFormat(wire)) return;
        install(ctx);
        prefs(ctx).edit().putString(KEY_FORMAT, wire).apply();
        Handler h = sH;
        if (h != null) h.post(() -> sendFormat("user"));
    }

    // ------------------------------------------------------------------ lumen-audioout
    private static void apply(String why) {
        boolean opticalNow = false;
        try {
            Context app = sApp;
            AudioManager am = app == null ? null : app.getSystemService(AudioManager.class);
            if (am == null) return;
            AudioProductStrategy media = mediaStrategy();
            if (media == null) {
                Log.w(TAG, why + ": no product strategy for USAGE_MEDIA");
                return;
            }
            String k = kind(app);
            String addr = prefs(app).getString(KEY_ADDR, "");
            if (AudioRules.BT.equals(k)) {
                String pick = BtA2dp.pick(addr);                      // a stale stored address: the connected device
                if (pick != null) {
                    if (BtA2dp.activateIfNeeded(pick, why)) return;     // the stack adds its output, "devices added" applies again
                    addr = pick;
                }
            }
            // Auto: the stock last accessed output (lumen-audio AutoOutput), preferred like a chosen one
            AudioDeviceInfo d = AudioRules.AUTO.equals(k) ? AutoOutput.device(am, JACK_SENSED) : find(am, k, addr);
            List<AudioDeviceAttributes> cur = am.getPreferredDevicesForStrategy(media);
            if (d == null) {
                if (cur != null && !cur.isEmpty() && ours(cur)) {
                    boolean ok = am.removePreferredDeviceForStrategy(media);
                    Log.i(TAG, why + ": " + (AudioRules.AUTO.equals(k) ? "auto, no output" : k + " not connected, auto until it is back")
                            + ", preferred " + cur + " removed" + (ok ? "" : " (REFUSED)"));
                }
                return;
            }
            opticalNow = AudioRules.OPTICAL.equals(k);
            if (opticalNow) spdifOn(am, media, why);
            AudioDeviceAttributes want = new AudioDeviceAttributes(d);
            if (cur != null && cur.size() == 1 && same(cur.get(0), want)) return;
            boolean ok = am.setPreferredDeviceForStrategy(media, want);
            Log.i(TAG, why + ": media -> " + k + " (type " + want.getType() + " '" + want.getAddress() + "')" + (ok ? "" : " REFUSED"));
        } catch (Throwable t) {
            Log.w(TAG, why + ": " + t);
        } finally {
            if (!opticalNow) spdifOff(why);                       // after the new preferred device (lumen-audio JackOutput)
        }
    }

    /** The optical jack chosen: SPDIF leaves the non-default role before it becomes the preferred device. */
    private static void spdifOn(AudioManager am, AudioProductStrategy media, String why) {
        List<AudioDeviceAttributes> off = am.getNonDefaultDevicesForStrategy(media);
        if (off == null) return;
        for (AudioDeviceAttributes d : off) {
            if (d.getType() != AudioDeviceInfo.TYPE_LINE_DIGITAL) continue;
            boolean ok = am.removeDeviceAsNonDefaultForStrategy(media, d);
            Log.i(TAG, "SPDIF is a media output again (" + why + "): " + ok);
            return;
        }
    }

    private static void spdifOff(String why) {
        try {
            AudioManager am = sApp.getSystemService(AudioManager.class);
            AudioProductStrategy media = mediaStrategy();
            if (am == null || media == null) return;
            if (AudioRules.OPTICAL.equals(kind(sApp)) && optical()) return;      // the optical jack is the choice
            List<AudioDeviceAttributes> already = am.getNonDefaultDevicesForStrategy(media);
            if (already != null) for (AudioDeviceAttributes d : already) if (d.getType() == AudioDeviceInfo.TYPE_LINE_DIGITAL) return;
            boolean ok = am.setDeviceAsNonDefaultForStrategy(media,
                    new AudioDeviceAttributes(AudioDeviceAttributes.ROLE_OUTPUT, AudioDeviceInfo.TYPE_LINE_DIGITAL, ""));
            Log.i(TAG, "SPDIF is not a media output any more (" + why + "): " + ok);
        } catch (Throwable t) {
            Log.w(TAG, "SPDIF off (" + why + "): " + t);
        }
    }

    private static void arcFormat() {
        Context app = sApp;
        if (app == null) return;
        boolean arc = connectedKinds(app).contains(AudioRules.ARC);
        if (arc && !sArcSeen && MediaPath.formatOnArc(PathSwitch.confirmed(), sFormatSinceArc)) sendFormat("ARC connected");
        if (!arc) sFormatSinceArc = false;
        sArcSeen = arc;
    }

    /** The stored format again after a media path switch (AudioPath, stock sends it with every switch start). Any thread. */
    static void resendFormat(String why) {
        Handler h = sH;
        if (h != null) h.post(() -> sendFormat(why));
    }

    private static void sendFormat(String why) {
        Context app = sApp;
        if (app == null) return;
        String f = format(app);
        try {
            AudioManager am = app.getSystemService(AudioManager.class);
            if (am == null) return;
            am.setParameters(AudioRules.formatParameter(f));
            sFormatSinceArc = true;
            Log.i(TAG, "digital_output_format=" + f + (prefs(app).contains(KEY_FORMAT) ? "" : " (default)") + " (" + why + ")");
        } catch (Throwable t) {
            Log.w(TAG, "digital_output_format: " + t);
        }
    }

    // ------------------------------------------------------------------ CEC System Audio / volume control
    private static void cecCheck(final String why, long delayMs) {
        Handler h = sH;
        if (h == null) return;
        h.removeCallbacksAndMessages(CEC_TOKEN);
        h.postAtTime(() -> cecEnforce(why), CEC_TOKEN, SystemClock.uptimeMillis() + Math.max(0, delayMs));
    }

    private static void cecChoice(String chosen) {
        String kind = cecKind(chosen);
        try {
            HdmiControlManager m = hm(sApp);
            if (m == null) return;
            volumeControl(m, kind, "choice");
            Boolean want = AudioRules.systemAudioFor(kind);
            boolean modeOn = m.getSystemAudioMode();
            // the soundbar is asked also while System Audio is on: it may listen to another input (lumen-audio SoundbarMode)
            if (!SoundbarMode.requestOnChoice(kind, Boolean.TRUE.equals(cecOn(m)), Boolean.TRUE.equals(controlOn(m)),
                    audioSystem(sApp) != null, modeOn)) return;
            HdmiTvClient tv = m.getTvClient();
            if (tv == null) return;
            Log.i(TAG, "choice " + kind + ": system audio -> " + want + (want == modeOn ? " (asked again)" : ""));
            tv.setSystemAudioMode(want, r -> Log.i(TAG, "system audio " + want + " -> " + r));
        } catch (Throwable t) {
            Log.w(TAG, "CEC choice " + kind + ": " + t);
        }
    }

    private static void cecEnforce(String why) {
        try {
            HdmiControlManager m = hm(sApp);
            if (m != null) volumeControl(m, kind(sApp), why);
        } catch (Throwable t) {
            Log.w(TAG, "CEC enforce (" + why + "): " + t);
        }
    }

    private static void volumeControl(HdmiControlManager m, String kind, String why) {
        try {
            Boolean want = AudioRules.cecVolumeFor(cecKind(kind), controlOn(m));
            int v = m.getHdmiCecVolumeControlEnabled();
            Boolean cur = v == HdmiControlManager.VOLUME_CONTROL_ENABLED ? Boolean.TRUE
                    : v == HdmiControlManager.VOLUME_CONTROL_DISABLED ? Boolean.FALSE : null;
            if (!AudioRules.cecVolumeChange(want, cur)) return;
            Log.i(TAG, why + ": " + kind + " chosen, CEC volume control -> " + (want ? "on" : "off"));
            m.setHdmiCecVolumeControlEnabled(want ? HdmiControlManager.VOLUME_CONTROL_ENABLED : HdmiControlManager.VOLUME_CONTROL_DISABLED);
        } catch (Throwable t) {
            Log.w(TAG, "volume control (" + why + "): " + t);
        }
    }

    /** CEC treats the optical jack as the projector's own output (stock force use 17 is FOR_MEDIA only). */
    private static String cecKind(String kind) {
        return AudioRules.OPTICAL.equals(kind) ? AudioRules.SPEAKER : kind;
    }

    private static Boolean cecOn(HdmiControlManager m) {
        try {
            return m.getHdmiCecEnabled() == HdmiControlManager.HDMI_CEC_CONTROL_ENABLED;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Boolean controlOn(HdmiControlManager m) {
        try {
            return m.getSystemAudioControl() == HdmiControlManager.SYSTEM_AUDIO_CONTROL_ENABLED;
        } catch (Throwable t) {
            return null;
        }
    }

    private static HdmiControlManager hm(Context c) {
        try {
            return c == null ? null : c.getApplicationContext().getSystemService(HdmiControlManager.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The CEC audio system (soundbar, AVR) in the framework's device list, or null. */
    static HdmiDeviceInfo audioSystem(Context c) {
        try {
            HdmiControlManager m = hm(c);
            List<HdmiDeviceInfo> list = m == null ? null : m.getConnectedDevices();
            if (list == null) return null;
            for (HdmiDeviceInfo d : list) {
                if (d != null && d.isCecDevice() && d.getDeviceType() == HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM) return d;
            }
        } catch (Throwable t) {
            Log.w(TAG, "getConnectedDevices: " + t);
        }
        return null;
    }

    // ------------------------------------------------------------------ helpers
    private static boolean hasArc(AudioDeviceInfo[] d) {
        if (d == null) return false;
        for (AudioDeviceInfo i : d) if (i != null && AudioRules.ARC.equals(AudioRules.kindOf(i.getType()))) return true;
        return false;
    }

    private static List<String> connectedKinds(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            AudioManager am = ctx.getSystemService(AudioManager.class);
            if (am == null) return out;
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                String k = AudioRules.kindOf(d.getType());
                if (k != null && !out.contains(k)) out.add(k);
            }
            // an A2DP device the stack keeps connected but not active (a wired output dropped it) is a row too
            if (!out.contains(AudioRules.BT) && !BtA2dp.connected().isEmpty()) out.add(AudioRules.BT);
        } catch (Throwable t) {
            Log.w(TAG, "getDevices: " + t);
        }
        return out;
    }

    private static AudioProductStrategy mediaStrategy() {
        for (AudioProductStrategy s : AudioManager.getAudioProductStrategies()) {
            if (s.supportsAudioAttributes(MEDIA)) return s;
        }
        return null;
    }

    private static AudioDeviceInfo find(AudioManager am, String k, String addr) {
        AudioDeviceInfo first = null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (!is(k, d.getType())) continue;
            if (AudioRules.ARC.equals(k) && d.getType() == AudioDeviceInfo.TYPE_HDMI_EARC) return d;   // eARC before ARC
            if (addr != null && !addr.isEmpty() && addr.equals(d.getAddress())) return d;
            if (first == null) first = d;
        }
        return first;
    }

    private static boolean is(String k, int type) {
        if (AudioRules.SPEAKER.equals(k)) return type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
        if (AudioRules.OPTICAL.equals(k)) return type == AudioDeviceInfo.TYPE_LINE_DIGITAL && optical();
        return k != null && k.equals(AudioRules.kindOf(type));
    }

    private static boolean ours(List<AudioDeviceAttributes> cur) {
        for (AudioDeviceAttributes a : cur) {
            if (a.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || a.getType() == AudioDeviceInfo.TYPE_LINE_DIGITAL
                    || AudioRules.kindOf(a.getType()) != null) return true;
        }
        return false;
    }

    private static boolean same(AudioDeviceAttributes a, AudioDeviceAttributes b) {
        return a.getType() == b.getType() && String.valueOf(a.getAddress()).equals(String.valueOf(b.getAddress()));
    }

    private static SharedPreferences prefs(Context ctx) {
        Context c = ctx.getApplicationContext();
        try {
            return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        }
    }
}
