// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import org.lumen.cec.CecRow;

/**
 * MODULE "cec" (Lumen OS 1.0, cec spec 3.2 CecSettings, adapted to real STR): every HDMI-CEC setting
 * the projector shows in one place, each read from and written to its single owner.
 *
 * <ul>
 *   <li><b>Framework</b> (HdmiControlManager @SystemApi, HDMI_CEC; system_server's HdmiCecConfig, also
 *       shown by TvSettings): master switch hdmi_cec_enabled; "Turn on with an HDMI device" =
 *       tv_wake_on_one_touch_play; "Turn off HDMI devices with the projector" =
 *       tv_send_standby_on_sleep; soundbar = system_audio_control + volume_control_enabled. Their defaults are
 *       the stock ones of devices/_image/cec_defaults.tsv (the image's framework RRO, CecStockDefaults).</li>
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

    /** org.lumen.tvinput's HdmiStateProvider. */
    static final Uri TVINPUT_URI = Uri.parse("content://org.lumen.tvinput.hdmistate");
    static final String TV_OTP = "cec_one_touch_play";
    static final String TV_CONTROL = "cec_control";
    static final String TV_INTERNAL_ON_EXIT = "cec_internal_on_exit";

    private CecSettings() {}

    static HdmiControlManager hm(Context c) {
        try {
            return c.getApplicationContext().getSystemService(HdmiControlManager.class);
        } catch (Throwable t) {
            return null;
        }
    }

    // =================================================================== framework values

    /** HDMI-CEC master switch, null = unknown / no CEC service. */
    public static Boolean masterOn(Context c) {
        HdmiControlManager m = hm(c);
        if (m == null) return null;
        try {
            return m.getHdmiCecEnabled() == HdmiControlManager.HDMI_CEC_CONTROL_ENABLED;
        } catch (Throwable t) {
            Log.w(TAG, "getHdmiCecEnabled: " + t);
            return null;
        }
    }

    public static boolean setMaster(Context c, boolean on) {
        HdmiControlManager m = hm(c);
        if (m == null) return false;
        try {
            synchronized (CecVendorWake.CHANGE) {                  // the listener of the switch waits for the write
                m.setHdmiCecEnabled(on ? HdmiControlManager.HDMI_CEC_CONTROL_ENABLED
                        : HdmiControlManager.HDMI_CEC_CONTROL_DISABLED);
                Log.i(TAG, "setting: HDMI-CEC " + (on ? "on" : "off"));
                CecVendorWake.follow(c, "HDMI-CEC " + (on ? "on" : "off"));
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "setHdmiCecEnabled: " + t);
            return false;
        }
    }

    /** "Turn on with an HDMI device" (framework tv_wake_on_one_touch_play). */
    public static Boolean wakeOn(Context c) {
        HdmiControlManager m = hm(c);
        if (m == null) return null;
        try {
            return m.getTvWakeOnOneTouchPlay() == HdmiControlManager.TV_WAKE_ON_ONE_TOUCH_PLAY_ENABLED;
        } catch (Throwable t) {
            Log.w(TAG, "getTvWakeOnOneTouchPlay: " + t);
            return null;
        }
    }

    public static boolean setWake(Context c, boolean on) {
        if (!writeWake(c, on)) return false;
        CecVendorWake.holdSwitch(c, false);                        // whoever sets it has the last word, a power off gives nothing back
        return true;
    }

    /** The write alone: a power off that switches it off for a while keeps its mark. */
    static boolean writeWake(Context c, boolean on) {
        HdmiControlManager m = hm(c);
        if (m == null) return false;
        try {
            m.setTvWakeOnOneTouchPlay(on ? HdmiControlManager.TV_WAKE_ON_ONE_TOUCH_PLAY_ENABLED
                    : HdmiControlManager.TV_WAKE_ON_ONE_TOUCH_PLAY_DISABLED);
            Log.i(TAG, "setting: turn on with an HDMI device " + (on ? "on" : "off"));
            CecVendorWake.follow(c, "turn on with an HDMI device " + (on ? "on" : "off"));
            return true;
        } catch (Throwable t) {
            // IllegalArgumentException "prohibited" = an image without the Lumen OS 1.0 RRO value
            Log.w(TAG, "setTvWakeOnOneTouchPlay: " + t);
            return false;
        }
    }

    /** "Turn off HDMI devices with the projector" (framework tv_send_standby_on_sleep). */
    public static Boolean sendStandbyOn(Context c) {
        HdmiControlManager m = hm(c);
        if (m == null) return null;
        try {
            return m.getTvSendStandbyOnSleep() == HdmiControlManager.TV_SEND_STANDBY_ON_SLEEP_ENABLED;
        } catch (Throwable t) {
            Log.w(TAG, "getTvSendStandbyOnSleep: " + t);
            return null;
        }
    }

    public static boolean setSendStandby(Context c, boolean on) {
        HdmiControlManager m = hm(c);
        if (m == null) return false;
        try {
            m.setTvSendStandbyOnSleep(on ? HdmiControlManager.TV_SEND_STANDBY_ON_SLEEP_ENABLED
                    : HdmiControlManager.TV_SEND_STANDBY_ON_SLEEP_DISABLED);
            Log.i(TAG, "setting: turn off devices with the projector " + (on ? "on" : "off"));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "setTvSendStandbyOnSleep: " + t);
            return false;
        }
    }

    /** Soundbar / AV receiver: System Audio Control (sound over ARC + volume keys over CEC). */
    static Boolean soundbarOn(Context c) {
        HdmiControlManager m = hm(c);
        if (m == null) return null;
        try {
            return m.getSystemAudioControl() == HdmiControlManager.SYSTEM_AUDIO_CONTROL_ENABLED;
        } catch (Throwable t) {
            Log.w(TAG, "getSystemAudioControl: " + t);
            return null;
        }
    }

    static boolean setSoundbar(Context c, boolean on) {
        HdmiControlManager m = hm(c);
        if (m == null) return false;
        try {
            m.setSystemAudioControl(on ? HdmiControlManager.SYSTEM_AUDIO_CONTROL_ENABLED
                    : HdmiControlManager.SYSTEM_AUDIO_CONTROL_DISABLED);
            try {
                m.setHdmiCecVolumeControlEnabled(on ? HdmiControlManager.VOLUME_CONTROL_ENABLED
                        : HdmiControlManager.VOLUME_CONTROL_DISABLED);
            } catch (Throwable t) {
                Log.w(TAG, "setHdmiCecVolumeControlEnabled: " + t);
            }
            Log.i(TAG, "setting: soundbar / AV receiver " + (on ? "on" : "off"));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "setSystemAudioControl: " + t);
            return false;
        }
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
    static Bundle tvinputPrefs(Context c) {
        try {
            if (c.getPackageManager().resolveContentProvider(TVINPUT_URI.getAuthority(), 0) == null) return null;
            return c.getContentResolver().call(TVINPUT_URI, "get_cec_prefs", null, null);
        } catch (Throwable t) {
            Log.w(TAG, "tvinput get_cec_prefs: " + t);
            return null;
        }
    }

    static boolean setTvinputPref(Context c, String key, boolean value) {
        try {
            Bundle b = new Bundle();
            b.putBoolean("value", value);
            Bundle r = c.getContentResolver().call(TVINPUT_URI, "set_cec_pref", key, b);
            boolean ok = r != null && r.getBoolean("ok", false);
            Log.i(TAG, "setting: tvinput " + key + " = " + value + (ok ? "" : " FAILED"));
            return ok;
        } catch (Throwable t) {
            Log.w(TAG, "tvinput set_cec_pref " + key + ": " + t);
            return false;
        }
    }
}
