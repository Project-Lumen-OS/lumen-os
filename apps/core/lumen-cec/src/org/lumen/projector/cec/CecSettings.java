// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.os.Bundle;
import android.util.Log;

import org.lumen.cec.CecRow;
import org.lumen.hdmiports.CecBus;
import org.lumen.hdmiports.HdmiPorts;

import java.util.function.ObjIntConsumer;
import java.util.function.ToIntFunction;

/**
 * MODULE "cec" (Lumen OS 1.0, cec spec 3.2 CecSettings, adapted to real STR): every HDMI-CEC setting
 * the projector shows in one place, each read from and written to its single owner.
 *
 * <ul>
 *   <li><b>Framework</b> (HdmiControlManager @SystemApi, HDMI_CEC; system_server's HdmiCecConfig, also
 *       shown by TvSettings): master switch hdmi_cec_enabled; "Turn on with an HDMI device" =
 *       tv_wake_on_one_touch_play; "Turn off HDMI devices with the projector" =
 *       tv_send_standby_on_sleep; soundbar = system_audio_control + volume_control_enabled. Their defaults are
 *       the stock ones of vendors/xgimi/cec_defaults.tsv (the image's framework RRO, CecStockDefaults).</li>
 *   <li><b>org.lumen.tvinput</b> (its HdmiStateProvider call get_cec_prefs / set_cec_pref, HDMI_STATE):
 *       switch to a device when it turns on, remote controls the device, internal source on exit.</li>
 *   <li><b>Ours</b> (prefs {@value #PREFS}): soundbar on with the projector. The
 *       projector following the watched device when it turns off is tv_send_standby_on_sleep too (the stock
 *       switch couples them), read by lumen-hdmi SourceFollow.</li>
 *   <li><b>The vendor's own wake flag</b> is {@link CecVendorWake}'s: it hears of every write of the two power switches here.</li>
 * </ul>
 * Getters return null when the value cannot be read (CEC service missing, binder error). Every method
 * that does binder or provider work must run off the main thread ({@link CecVendorWake#worker}). Never throws.
 */
public final class CecSettings {
    private static final String TAG = "LumenCec";

    static final String PREFS = "lumen_cec";
    static final String K_AVR_ON = "cec_avr_on";
    /** Marks of removed features a unit may still have stored: dropped at the start ({@link #forgetRemoved}). */
    static final String[] K_REMOVED = {"cec_night_choice", "cec_vendor_wake_synced_v1"};
    /** + a CecRow name: the user switched that row of the page (CecStockDefaults keeps the value then). */
    static final String K_USER_ROW = "cec_user_";

    /** The switches of org.lumen.tvinput. */
    static final String TV_OTP = "cec_one_touch_play";
    static final String TV_CONTROL = "cec_control";
    static final String TV_INTERNAL_ON_EXIT = "cec_internal_on_exit";

    private CecSettings() {}

    static HdmiControlManager hm(Context c) { return CecBus.service(c.getApplicationContext()); }

    // =================================================================== framework values

    private static final int ON = 1, OFF = 0;

    /** The switches of the framework with their words in the log. Every one of them says {@value #ON} for on and {@value #OFF} for off. */
    private enum Switch {
        MASTER("HDMI-CEC", HdmiControlManager::getHdmiCecEnabled, HdmiControlManager::setHdmiCecEnabled),
        WAKE("turn on with an HDMI device", HdmiControlManager::getTvWakeOnOneTouchPlay, HdmiControlManager::setTvWakeOnOneTouchPlay),
        SEND_STANDBY("turn off devices with the projector", HdmiControlManager::getTvSendStandbyOnSleep, HdmiControlManager::setTvSendStandbyOnSleep),
        SOUNDBAR("soundbar / AV receiver", HdmiControlManager::getSystemAudioControl, HdmiControlManager::setSystemAudioControl),
        SOUNDBAR_VOLUME("volume keys to the soundbar", HdmiControlManager::getHdmiCecVolumeControlEnabled, HdmiControlManager::setHdmiCecVolumeControlEnabled);

        final String words;
        final ToIntFunction<HdmiControlManager> get;
        final ObjIntConsumer<HdmiControlManager> set;

        Switch(String words, ToIntFunction<HdmiControlManager> get, ObjIntConsumer<HdmiControlManager> set) {
            this.words = words;
            this.get = get;
            this.set = set;
        }
    }

    /** Null = unknown, or no CEC service. */
    private static Boolean read(Context c, Switch s) {
        HdmiControlManager m = hm(c);
        if (m == null) return null;
        try {
            return s.get.applyAsInt(m) == ON;
        } catch (Throwable t) {
            Log.w(TAG, s.words + " not read: " + t);
            return null;
        }
    }

    private static boolean write(Context c, Switch s, boolean on) {
        HdmiControlManager m = hm(c);
        if (m == null) return false;
        try {
            s.set.accept(m, on ? ON : OFF);
            Log.i(TAG, "setting: " + s.words + (on ? " on" : " off"));
            return true;
        } catch (Throwable t) {
            // IllegalArgumentException "prohibited" = an image without the Lumen OS 1.0 RRO value
            Log.w(TAG, s.words + " not set: " + t);
            return false;
        }
    }

    /** A power switch: the vendor's own flag follows it. */
    private static boolean writePower(Context c, Switch s, boolean on) {
        if (!write(c, s, on)) return false;
        CecVendorWake.follow(c, s.words + (on ? " on" : " off"));
        return true;
    }

    /** HDMI-CEC master switch, null = unknown / no CEC service. */
    public static Boolean masterOn(Context c) { return read(c, Switch.MASTER); }

    public static boolean setMaster(Context c, boolean on) {
        synchronized (CecVendorWake.CHANGE) {                      // the listener of the switch waits for the write
            return writePower(c, Switch.MASTER, on);
        }
    }

    /** "Turn on with an HDMI device" (framework tv_wake_on_one_touch_play). */
    public static Boolean wakeOn(Context c) { return read(c, Switch.WAKE); }

    public static boolean setWake(Context c, boolean on) {
        if (!writeWake(c, on)) return false;
        CecVendorWake.holdSwitch(c, false);                        // whoever sets it has the last word, a power off gives nothing back
        return true;
    }

    /** The write alone: a power off that switches it off for a while keeps its mark. */
    static boolean writeWake(Context c, boolean on) { return writePower(c, Switch.WAKE, on); }

    /** "Turn off HDMI devices with the projector" (framework tv_send_standby_on_sleep). */
    public static Boolean sendStandbyOn(Context c) { return read(c, Switch.SEND_STANDBY); }

    public static boolean setSendStandby(Context c, boolean on) { return write(c, Switch.SEND_STANDBY, on); }

    /** Soundbar / AV receiver: System Audio Control (sound over ARC + volume keys over CEC). */
    static Boolean soundbarOn(Context c) { return read(c, Switch.SOUNDBAR); }

    static boolean setSoundbar(Context c, boolean on) {
        if (!write(c, Switch.SOUNDBAR, on)) return false;
        write(c, Switch.SOUNDBAR_VOLUME, on);
        return true;
    }

    // =================================================================== our values

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The user switched this row of the page in the Lumen menu (recorded since the stock CEC defaults). */
    static boolean userChose(Context c, CecRow row) {
        try { return prefs(c).getBoolean(K_USER_ROW + row.name(), false); } catch (Throwable t) { return false; }
    }

    static void setUserChose(Context c, CecRow row) {
        try {
            if (!userChose(c, row)) prefs(c).edit().putBoolean(K_USER_ROW + row.name(), true).apply();
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
        }
    }

    static boolean avrOn(Context c) {
        try { return prefs(c).getBoolean(K_AVR_ON, true); } catch (Throwable t) { return true; }
    }

    static boolean setAvrOn(Context c, boolean on) {
        boolean stored = prefs(c).edit().putBoolean(K_AVR_ON, on).commit();
        Log.i(TAG, "setting: soundbar on with the projector " + (on ? "on" : "off") + (stored ? "" : " NOT STORED"));
        return stored;
    }

    /**
     * The values a unit may still have stored for removed features (the night guard hours, the old one-time sync mark):
     * dropped, nothing reads them. Once per start, off the main thread.
     */
    static void forgetRemoved(Context c) {
        try {
            SharedPreferences p = prefs(c);
            SharedPreferences.Editor e = null;
            for (String k : K_REMOVED) {
                if (!p.contains(k)) continue;
                if (e == null) e = p.edit();
                e.remove(k);
            }
            if (e != null) {
                e.apply();
                Log.i(TAG, "removed settings dropped (night guard hours, the old sync mark)");
            }
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
        }
    }

    // =================================================================== org.lumen.tvinput prefs

    /** {cec_one_touch_play, cec_control, cec_internal_on_exit} from tvinput, null = not available. */
    static Bundle tvinputPrefs(Context c) { return HdmiPorts.cecPrefs(c); }

    static boolean setTvinputPref(Context c, String key, boolean value) {
        boolean ok = HdmiPorts.setCecPref(c, key, value);
        Log.i(TAG, "setting: tvinput " + key + " = " + value + (ok ? "" : " FAILED"));
        return ok;
    }
}
