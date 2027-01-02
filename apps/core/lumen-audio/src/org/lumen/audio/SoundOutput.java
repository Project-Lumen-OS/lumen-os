// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiopolicy.AudioProductStrategy;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.List;

/**
 * SoundOutput: the owner of the sound output on every projector. It holds the user's choice (stock Sound > Output,
 * voice_output) and the audio format, makes the chosen device the preferred media device, and says what is offered and where the
 * sound plays ({@link #state}). No vendor call: a projector differs only in its {@link Adapter}.
 *
 * Stock switched in the XGIMI service (GimiAudioService.setAudioDeviceOn: AudioSystem.setForceUse(FOR_MEDIA, c) with
 * XGIMI-only values for ARC, SPDIF and USB, which only XGIMI's patched audioserver accepts). Lumen uses the way of AOSP 14,
 * AudioManager.setPreferredDeviceForStrategy(media strategy, device) (MODIFY_AUDIO_ROUTING). An available preferred device
 * wins over every other rule of the engine, so the media route changes, and what the adapter tells the vendor's audio follows
 * it: the HDMI input plays there too.
 *
 * Auto is the stock rule of the output connected last ({@link AutoOutput}), made the preferred device like a choice. Bluetooth
 * and USB are kinds, as on stock: the chosen address first, else the first connected device. A chosen output that is away leaves
 * no preferred device, the choice stays stored. What must stay out of the route is {@link OutputRoles}, HDMI-CEC follows with
 * {@link SoundbarLink}, what the rows say is {@link OutputRules}.
 *
 * The preferred device lives only in AudioService's memory, so it is set at the start of the process, at BOOT_COMPLETED, on
 * every added or removed device and on every change of the media route. The device set now is read first.
 *
 * Audio format (stock voice_arc_format: digital_output_format=pcm|bypass|auto): sent at BOOT_COMPLETED, when ARC appears, on a
 * choice, and again whenever the vendor resets its output ({@link #resendFormat}). Never chosen = PCM, as stock
 * XgimiAudio.init: a soundbar without DD and DTS still plays such films.
 *
 * Every AudioManager and HdmiControlManager write runs on the thread "lumen-audioout", and so does every look at the outputs for the main
 * thread: while a Bluetooth output connects, Android answered one only after 5.4 s, and a menu that waited for it was ended by the system.
 * Log tag LumenAudioOut.
 */
public final class SoundOutput {
    private static final String TAG = "LumenAudioOut";
    static final String PREFS = "audio_output", KEY_KIND = "kind", KEY_ADDR = "addr", KEY_FORMAT = "digital_format";
    private static final AudioAttributes MEDIA = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();

    /** What differs between projectors. Any thread. */
    public interface Adapter {
        /** Registers {@code cb} on {@code h}, now or as soon as the audio policy answers. */
        default void registerDevices(Context app, AudioDeviceCallback cb, Handler h) {
            app.getSystemService(AudioManager.class).registerAudioDeviceCallback(cb, h);
        }

        default Jack jack() { return Jack.SENSED; }

        /** The projector has an optical jack. It senses no plug, so its row is always there. */
        default boolean optical() { return false; }

        /**
         * ARC came and has not got the format yet: it goes out now. An adapter that tells the vendor about every new output sends
         * it there ({@link SoundOutput#resendFormat}) and says true only while the sound is on ARC already.
         */
        default boolean formatOnArc() { return true; }

        /** The vendor reports the eARC link now. */
        default boolean earcLinked() { return false; }

        /** One more evaluation so long after the start, where the app hears no BOOT_COMPLETED; 0 = none. */
        default long reapplyAfterMs() { return 0; }
    }

    private static SoundOutput sOne;
    private static boolean sBooted;
    private static volatile Runnable sWatch;

    private final Context app;
    private final Adapter unit;
    private final Handler h;
    private final AutoOutput auto = new AutoOutput();
    private final OutputRoles roles = new OutputRoles();
    private final SoundbarLink soundbar;
    /** When the user chose last (uptimeMillis), 0 = not in this process. */
    private volatile long choseAt;
    /** An ARC output or a CEC audio system was there since the start of the process. */
    private volatile boolean soundbarSeen;
    /** What the last look found, and the state that the main thread got last; null before the first. */
    private volatile OutputDevice.Scan seen;
    private volatile OutputState shown;
    private final Runnable look = this::look;
    /** lumen-audioout: ARC was there at the last look, and the format went to the HAL since it came. */
    private boolean arcSeen, formatSinceArc;

    SoundOutput(Context app, Adapter unit, Handler h) {
        this.app = app;
        this.unit = unit;
        this.h = h;
        this.soundbar = new SoundbarLink(app, h, this::chosen);
    }

    // ------------------------------------------------------------------ the process
    /** The start of the projector app's process, after the adapter can answer {@link Adapter#optical}. Idempotent, never throws. */
    public static synchronized void install(Context ctx, Adapter unit) {
        if (sOne != null) return;
        try {
            HandlerThread t = new HandlerThread("lumen-audioout");
            t.start();
            sOne = new SoundOutput(ctx.getApplicationContext(), unit, new Handler(t.getLooper()));
            sOne.start();
            if (sBooted) sOne.booted();
        } catch (Throwable t) {
            Log.e(TAG, "install", t);
        }
    }

    /** BOOT_COMPLETED, before or after {@link #install}. */
    public static synchronized void onBootCompleted() {
        sBooted = true;
        if (sOne != null) sOne.booted();
    }

    private static synchronized SoundOutput one() { return sOne; }

    /**
     * The output now, null before {@link #install}. Framework reads only, and they can take seconds. So the main thread gets what the last look
     * found, null before the first, with the choice of now, and a new look begins: {@link #watch} hears if it finds something else.
     */
    public static OutputState state() {
        SoundOutput o = one();
        return o == null ? null : Looper.getMainLooper().isCurrentThread() ? o.known() : o.read();
    }

    /** {@code changed} runs, on any thread, when {@link #state} would tell the main thread something else than it did. One at a time, null ends it. */
    public static void watch(Runnable changed) { sWatch = changed; }

    /** The user chose an output (an {@link OutputDevice} kind). False when it is not offered now: nothing is stored. Any thread. */
    public static boolean choose(String kind) {
        SoundOutput o = one();
        return o != null && o.chose(kind);
    }

    /** The user chose an audio format (an {@link OutputRules#FORMATS} value). */
    public static boolean chooseFormat(String format) {
        SoundOutput o = one();
        return o != null && o.choseFormat(format);
    }

    /** The vendor reports the eARC link of the soundbar now. */
    static boolean earcLinked() {
        SoundOutput o = one();
        return o != null && o.unit.earcLinked();
    }

    /** The projector has an optical jack. */
    static boolean opticalJack() {
        SoundOutput o = one();
        return o != null && o.unit.optical();
    }

    /** The vendor reset its digital output (a path switch, the eARC link): the format goes to the HAL again. */
    public static void resendFormat(String why) {
        SoundOutput o = one();
        if (o != null) o.h.post(() -> o.sendFormat(why));
    }

    // ------------------------------------------------------------------ the projector's one
    void start() {
        unit.registerDevices(app, new AudioDeviceCallback() {
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) {
                auto.added(d, OutputDevice.AUTO.equals(chosen()), unit.jack());
                apply("devices added");
                arcFormat();
            }
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) {
                auto.removed(d);
                apply("devices removed");
                arcFormat();
            }
        }, h);
        try {
            app.getSystemService(AudioManager.class).addOnDevicesForAttributesChangedListener(MEDIA, h::post,
                    (attrs, devices) -> apply("media routing " + devices));
        } catch (Throwable t) {
            Log.w(TAG, "no routing listener: " + t);
        }
        // a connected A2DP device that is not active is offered too, and made active when Bluetooth is the choice
        BtA2dp.install(app, () -> h.post(() -> apply("bluetooth")));
        auto.chose(chosen());                                        // a stored manual choice, as stock's force use
        h.post(() -> {
            apply("process start");
            read();                                                  // a soundbar that HDMI-CEC lists can be chosen from now on
        });
        if (unit.reapplyAfterMs() > 0) h.postDelayed(() -> apply("after boot"), unit.reapplyAfterMs());
        soundbar.start();
        Log.i(TAG, "installed, choice " + chosen());
    }

    void booted() {
        h.post(() -> {
            apply("boot completed");
            sendFormat("boot completed");
            read();
        });
    }

    OutputState read() {
        OutputDevice.Scan scan = OutputScan.now(app);
        seen = scan;
        return read(scan);
    }

    /** Main thread: nothing here asks Android. */
    OutputState known() {
        h.removeCallbacks(look);
        h.post(look);
        OutputDevice.Scan scan = seen;
        return shown = scan == null ? null : read(scan);
    }

    private void look() {
        OutputState now = read(), told = shown;
        Runnable changed = sWatch;
        if (changed != null && (told == null || !told.toString().equals(now.toString()))) changed.run();
    }

    private OutputState read(OutputDevice.Scan scan) {
        if (scan.soundbar || scan.find(OutputDevice.ARC, null) != null) soundbarSeen = true;
        boolean settling = choseAt > 0 && SystemClock.uptimeMillis() - choseAt < OutputRules.SETTLE_MS;
        return OutputRules.state(scan, chosen(), prefs().getString(KEY_ADDR, ""), settling, soundbarSeen, unit.jack(), unit.optical(),
                format());
    }

    boolean chose(String kind) {
        OutputDevice.Scan last = Looper.getMainLooper().isCurrentThread() ? seen : null;
        OutputDevice row = read(last != null ? last : OutputScan.outputs(app)).row(kind);     // a soundbar that was offered is known: soundbarSeen
        if (row == null) return false;
        prefs().edit().putString(KEY_KIND, kind).putString(KEY_ADDR, row.addr).apply();
        choseAt = SystemClock.uptimeMillis();
        Log.i(TAG, "user chose " + row);
        auto.chose(kind);
        h.post(() -> {
            apply("user");
            soundbar.chosen(kind);
        });
        return true;
    }

    boolean choseFormat(String format) {
        if (format == null || !format.equals(OutputRules.format(format))) return false;
        prefs().edit().putString(KEY_FORMAT, format).apply();
        h.post(() -> sendFormat("user"));
        return true;
    }

    /** The stored choice, Auto when there is none. */
    private String chosen() {
        return OutputRules.kind(prefs().getString(KEY_KIND, null), unit.jack(), unit.optical());
    }

    private String format() {
        String f = OutputRules.format(prefs().getString(KEY_FORMAT, null));
        return f == null ? OutputRules.PCM : f;
    }

    private SharedPreferences prefs() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ lumen-audioout
    private void apply(String why) {
        reroute(why);
        h.removeCallbacks(look);
        h.post(look);                                   // what changed the route may have changed the rows
    }

    private void reroute(String why) {
        try {
            AudioManager am = app.getSystemService(AudioManager.class);
            AudioProductStrategy media = mediaStrategy();
            if (media == null) {
                Log.w(TAG, why + ": no product strategy for USAGE_MEDIA");
                return;
            }
            String kind = chosen();
            boolean manual = unit.jack() == Jack.MANUAL, jack = OutputDevice.WIRED.equals(kind), optical = OutputDevice.OPTICAL.equals(kind);
            if (manual && roles.connectJack(am, media, jack, why)) return;      // "devices added" evaluates again with it listed
            if (optical) roles.spdif(am, media, false, why);
            boolean routed = route(am, media, kind, why);
            if (routed && manual) roles.settleJack(am, media, jack, why);
            if (!optical) roles.spdif(am, media, true, why);                    // after the new preferred device
        } catch (Throwable t) {
            Log.w(TAG, why + ": " + t);
        }
    }

    /** The preferred media device for the choice. False while the Bluetooth stack is asked to make its device active first. */
    private boolean route(AudioManager am, AudioProductStrategy media, String kind, String why) {
        String addr = prefs().getString(KEY_ADDR, "");
        if (OutputDevice.BT.equals(kind)) {
            String pick = BtA2dp.pick(addr);                      // a stale stored address: the connected device
            if (pick != null) {
                if (BtA2dp.activateIfNeeded(pick, why)) return false;   // the stack adds its output, "devices added" applies again
                addr = pick;
            }
        }
        AudioDeviceInfo d = OutputDevice.AUTO.equals(kind) ? auto.device(am, unit.jack()) : find(am, kind, addr);
        List<AudioDeviceAttributes> now = am.getPreferredDevicesForStrategy(media);
        if (d == null) {
            if (ours(now)) {
                boolean ok = am.removePreferredDeviceForStrategy(media);
                Log.i(TAG, why + ": " + (OutputDevice.AUTO.equals(kind) ? "auto, no output" : kind + " not connected, auto until it is back")
                        + ", preferred " + now + " removed" + (ok ? "" : " (REFUSED)"));
            }
            return true;
        }
        AudioDeviceAttributes want = new AudioDeviceAttributes(d);
        if (now.size() == 1 && same(now.get(0), want)) return true;             // already set
        boolean ok = am.setPreferredDeviceForStrategy(media, want);
        Log.i(TAG, why + ": media -> " + kind + " (type " + want.getType() + " '" + want.getAddress() + "')" + (ok ? "" : " REFUSED"));
        return true;
    }

    /** ARC appeared: the HAL may have reset the format. */
    private void arcFormat() {
        boolean arc = find(app.getSystemService(AudioManager.class), OutputDevice.ARC, "") != null;
        if (arc) soundbarSeen = true;
        if (arc && !arcSeen && !formatSinceArc && unit.formatOnArc()) sendFormat("ARC connected");
        if (!arc) formatSinceArc = false;
        arcSeen = arc;
    }

    private void sendFormat(String why) {
        String f = format();
        try {
            app.getSystemService(AudioManager.class).setParameters("digital_output_format=" + f);
            formatSinceArc = true;
            Log.i(TAG, "digital_output_format=" + f + " (" + why + ")");
        } catch (Throwable t) {
            Log.w(TAG, "digital_output_format=" + f + ": " + t);
        }
    }

    // ------------------------------------------------------------------ helpers
    private static AudioProductStrategy mediaStrategy() {
        for (AudioProductStrategy s : AudioManager.getAudioProductStrategies()) {
            if (s.supportsAudioAttributes(MEDIA)) return s;
        }
        return null;
    }

    /** A connected output of this kind: eARC before ARC, the given address, else the first one. */
    private static AudioDeviceInfo find(AudioManager am, String kind, String addr) {
        AudioDeviceInfo first = null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (!kind.equals(kindOf(d.getType()))) continue;
            if (d.getType() == AudioDeviceInfo.TYPE_HDMI_EARC) return d;
            if (!addr.isEmpty() && addr.equals(d.getAddress())) return d;
            if (first == null) first = d;
        }
        return first;
    }

    private static String kindOf(int type) {
        return type == AudioDeviceInfo.TYPE_LINE_DIGITAL ? OutputDevice.OPTICAL : OutputScan.kindOf(type);
    }

    /** Only a preferred device of a kind this class sets is removed, never the internal role of another output. */
    private static boolean ours(List<AudioDeviceAttributes> now) {
        for (AudioDeviceAttributes a : now) if (kindOf(a.getType()) != null) return true;
        return false;
    }

    private static boolean same(AudioDeviceAttributes a, AudioDeviceAttributes b) {
        return a.getType() == b.getType() && a.getAddress().equals(b.getAddress());
    }
}
