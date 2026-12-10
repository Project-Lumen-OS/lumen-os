// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.cec.CecRow;
import org.lumen.cec.CecWakeFlag;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * MODULE "cec" (Lumen OS 1.0, cec spec 3.2 CecSettings, adapted to real STR): every HDMI-CEC setting
 * the projector shows in one place, each read from and written to its single owner.
 *
 * <ul>
 *   <li><b>Framework</b> (HdmiControlManager @SystemApi, HDMI_CEC; system_server's HdmiCecConfig, also
 *       shown by TvSettings): master switch hdmi_cec_enabled; "Turn on with an HDMI device" =
 *       tv_wake_on_one_touch_play (the Z9X power policy keeps the PM51 wake source cec0 that init writes from
 *       {@value #PROP_WAKE} in line with it); "Turn off HDMI devices with the projector" =
 *       tv_send_standby_on_sleep; soundbar = system_audio_control + volume_control_enabled. Their defaults are
 *       the stock XGIMI ones of devices/_image/cec_defaults.tsv (the image's framework RRO, CecStockDefaults).</li>
 *   <li><b>org.lumen.tvinput</b> (its HdmiStateProvider call get_cec_prefs / set_cec_pref, HDMI_STATE):
 *       switch to a device when it turns on, remote controls the device, internal source on exit.</li>
 *   <li><b>Ours</b> (prefs {@value #PREFS}): soundbar on with the projector, night guard hours. The
 *       projector following the watched device when it turns off is tv_send_standby_on_sleep too (the stock
 *       switch couples them), read by lumen-hdmi SourceFollow.</li>
 *   <li><b>The vendor's own wake flag</b> (org.lumen.cec.CecWakeFlag, the family's HAL through
 *       {@link #useVendorWake}): follows the two power switches after every write of either here, as the stock
 *       settings rows write it; once per unit it is synced to them, a power off holds it off until the next
 *       start. A projector whose page driver writes it itself (the X50 family's stock sequences) registers it with
 *       {@link #usePageVendorWake}: only the power-off hold, which keeps its value for the next start.</li>
 * </ul>
 * Getters return null when the value cannot be read (CEC service missing, binder error). Every method
 * that does binder or provider work must run off the main thread (CecPolicy's worker). Never throws.
 */
public final class CecSettings {
    private static final String TAG = "LumenCec";

    static final String PREFS = "z9x_cec";
    static final String K_AVR_ON = "cec_avr_on";
    static final String K_NIGHT = "cec_night_choice";
    /** The framework OTP wake was switched off for a real power-off and is restored at the next start. */
    static final String K_RESTORE_OTP = "cec_restore_otp_after_poweroff";
    /** + a CecRow name: the user switched that row of the page (CecStockDefaults keeps the value then). */
    static final String K_USER_ROW = "cec_user_";
    /** The vendor wake flag got the rows' value once (CecWakeFlag.syncOnce). */
    static final String K_VENDOR_SYNCED = "cec_vendor_wake_synced_v1";
    /** A power off wrote the vendor wake flag off; the next start puts it back (CecWakeFlag.holdOff / release). */
    static final String K_VENDOR_HELD = "cec_vendor_wake_held";
    /** The vendor wake flag before that power off, 1 / 0 (CecWakeFlag.holdOffKeeping); -1 or absent = unknown. */
    static final String K_VENDOR_KEPT = "cec_vendor_wake_kept";

    /** The family's vendor wake flag (null = none). */
    private static volatile CecWakeFlag.Vendor sVendor;
    /** The family's HDMI-CEC page driver writes the flag itself (usePageVendorWake): only the power-off hold here. */
    private static volatile boolean sVendorByPage;

    /** Night guard choices (NightGuard): {from hour, to hour} local time, {-1,-1} = off; off unless the user picks hours. */
    static final int[][] NIGHT_CHOICES = NightGuard.CHOICES;

    /** Boot default of PM51 cec0 (overlay/v1/lumen_power.rc block 2): 1 = CEC master on AND wake on. */
    static final String PROP_WAKE = "persist.z9x.cec_wake";
    /** Per-sleep arm decision (overlay/v1/lumen_power_cec.rc writes cec0 from it). */
    static final String PROP_ARM = "sys.z9x.cec_arm";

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
            m.setHdmiCecEnabled(on ? HdmiControlManager.HDMI_CEC_CONTROL_ENABLED
                    : HdmiControlManager.HDMI_CEC_CONTROL_DISABLED);
            Log.i(TAG, "setting: HDMI-CEC " + (on ? "on" : "off"));
            followVendor(c, "HDMI-CEC " + (on ? "on" : "off"));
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
        HdmiControlManager m = hm(c);
        if (m == null) return false;
        try {
            m.setTvWakeOnOneTouchPlay(on ? HdmiControlManager.TV_WAKE_ON_ONE_TOUCH_PLAY_ENABLED
                    : HdmiControlManager.TV_WAKE_ON_ONE_TOUCH_PLAY_DISABLED);
            Log.i(TAG, "setting: turn on with an HDMI device " + (on ? "on" : "off"));
            followVendor(c, "turn on with an HDMI device " + (on ? "on" : "off"));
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

    // =================================================================== the vendor wake flag (CecWakeFlag)

    /** The family's vendor wake flag, once at the start of the projector app (null = none): it follows the switches. */
    public static void useVendorWake(CecWakeFlag.Vendor v) {
        sVendorByPage = false;
        sVendor = v;
    }

    /**
     * The flag of a family whose HDMI-CEC page driver reads and writes it itself (the X50 line: stock
     * isDeviceAutoStart / setDeviceAutoStart): the switches here never write it, a power off keeps its value and holds
     * it off, the next start writes that value back.
     */
    public static void usePageVendorWake(CecWakeFlag.Vendor v) {
        sVendorByPage = true;
        sVendor = v;
    }

    /**
     * After a write of either power switch: the vendor flag follows them (stock setCEC / setDeviceAutoStart). True when
     * written.
     */
    static boolean followVendor(Context c, String why) {
        CecWakeFlag.Vendor v = sVendor;
        if (v == null || sVendorByPage) return false;
        List<String> log = new ArrayList<>();
        boolean done = CecWakeFlag.follow(v, masterOn(c), wakeOn(c), why, log);
        log(log);
        return done;
    }

    /** Once per unit, retried by every call until it went through (CecWakeFlag.syncOnce). Off the main thread. */
    public static void syncVendorWakeOnce(Context c) {
        CecWakeFlag.Vendor v = sVendor;
        if (v == null || sVendorByPage) return;
        List<String> log = new ArrayList<>();
        try {
            CecWakeFlag.syncOnce(v, marks(c), masterOn(c), wakeOn(c), log);
        } catch (Throwable t) {
            Log.w(TAG, "vendor wake sync: " + t);
        }
        log(log);
    }

    /** A real power off (ACTION_SHUTDOWN): the vendor flag off until the next start (CecWakeFlag.holdOff). */
    public static void holdVendorWakeOff(Context c) {
        CecWakeFlag.Vendor v = sVendor;
        if (v == null) return;
        List<String> log = new ArrayList<>();
        try {
            if (sVendorByPage) CecWakeFlag.holdOffKeeping(v, marks(c), log);
            else CecWakeFlag.holdOff(v, marks(c), log);
        } catch (Throwable t) {
            Log.w(TAG, "vendor wake hold: " + t);
        }
        log(log);
    }

    /**
     * The start after a power off: the vendor flag follows the switches again (CecWakeFlag.release), or gets its kept
     * value back where the page owns it (CecWakeFlag.releaseKept). True when written.
     */
    public static boolean releaseVendorWake(Context c) {
        CecWakeFlag.Vendor v = sVendor;
        if (v == null) return false;
        List<String> log = new ArrayList<>();
        boolean done = false;
        try {
            done = sVendorByPage ? CecWakeFlag.releaseKept(v, marks(c), masterOn(c), wakeOn(c), log)
                    : CecWakeFlag.release(v, marks(c), masterOn(c), wakeOn(c), log);
        } catch (Throwable t) {
            Log.w(TAG, "vendor wake release: " + t);
        }
        log(log);
        return done;
    }

    /** A power off holds the vendor flag off and the release did not go through yet. */
    public static boolean vendorWakeHeld(Context c) {
        try {
            return sVendor != null && marks(c).held();
        } catch (Throwable t) {
            return false;
        }
    }

    private static void log(List<String> lines) {
        for (String l : lines) Log.i(TAG, l);
    }

    private static CecWakeFlag.Marks marks(Context c) {
        final SharedPreferences p = prefs(c);
        return new CecWakeFlag.Marks() {
            @Override public boolean synced() { return p.getBoolean(K_VENDOR_SYNCED, false); }
            @Override public void setSynced() { p.edit().putBoolean(K_VENDOR_SYNCED, true).commit(); }
            @Override public boolean held() { return p.getBoolean(K_VENDOR_HELD, false); }
            @Override public void setHeld(boolean held) { p.edit().putBoolean(K_VENDOR_HELD, held).commit(); }
            @Override public Boolean kept() {
                int k = p.getInt(K_VENDOR_KEPT, -1);
                return k < 0 ? null : k == 1;
            }
            @Override public void setKept(Boolean on) {
                p.edit().putInt(K_VENDOR_KEPT, on == null ? -1 : on ? 1 : 0).commit();
            }
        };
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

    static void setAvrOn(Context c, boolean on) {
        try { prefs(c).edit().putBoolean(K_AVR_ON, on).apply(); } catch (Throwable t) { Log.w(TAG, "prefs: " + t); }
        Log.i(TAG, "setting: soundbar on with the projector " + (on ? "on" : "off"));
    }

    static int nightChoice(Context c) {
        Integer i;
        try { i = prefs(c).getInt(K_NIGHT, -1); } catch (Throwable t) { i = null; }   // -1: none stored
        return NightGuard.choice(i);
    }

    static void setNightChoice(Context c, int i) {
        if (i < 0 || i >= NIGHT_CHOICES.length) return;
        try { prefs(c).edit().putInt(K_NIGHT, i).apply(); } catch (Throwable t) { Log.w(TAG, "prefs: " + t); }
        Log.i(TAG, "setting: night guard " + describeNight(i));
    }

    static String describeNight(int i) {
        return NightGuard.describe(i);
    }

    /** Inside the night guard hours right now (local time)? */
    static boolean inNight(Context c, long wallMs) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(wallMs);
        return NightGuard.blocks(nightChoice(c), cal.get(Calendar.HOUR_OF_DAY));
    }

    static boolean restoreOtpPending(Context c) {
        try { return prefs(c).getBoolean(K_RESTORE_OTP, false); } catch (Throwable t) { return false; }
    }

    static void setRestoreOtpPending(Context c, boolean v) {
        try { prefs(c).edit().putBoolean(K_RESTORE_OTP, v).commit(); } catch (Throwable t) { Log.w(TAG, "prefs: " + t); }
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

    /** HDMI ports with an open, streaming tvinput session (a picture), null = unknown. */
    static int[] tvinputStreams(Context c) {
        try {
            if (c.getPackageManager().resolveContentProvider(TVINPUT_URI.getAuthority(), 0) == null) return null;
            Bundle b = c.getContentResolver().call(TVINPUT_URI, "hdmi_state", null, null);
            return b == null ? null : b.getIntArray("streams");
        } catch (Throwable t) {
            Log.w(TAG, "tvinput hdmi_state: " + t);
            return null;
        }
    }

    // =================================================================== PM51 cec0 (init properties)

    /** Boot default of cec0 = master && wake (persist, so init applies it at the next boot_completed). */
    static void syncWakeProp(Context c) {
        Boolean m = masterOn(c), w = wakeOn(c);
        if (m == null || w == null) return;
        String want = m && w ? "1" : "0";
        try {
            if (!want.equals(SystemProperties.get(PROP_WAKE, ""))) {
                SystemProperties.set(PROP_WAKE, want);
                Log.i(TAG, PROP_WAKE + " = " + want);
            }
        } catch (Throwable t) {
            Log.w(TAG, "set " + PROP_WAKE + ": " + t);
        }
    }

    /**
     * Arms or disarms the PM51 CEC wake source for the coming sleep. The property is cleared first so
     * init's trigger always fires, also after lumen_power.rc wrote cec0 from {@value #PROP_WAKE} meanwhile.
     */
    static void arm(boolean on, String why) {
        try {
            SystemProperties.set(PROP_ARM, "");
            SystemProperties.set(PROP_ARM, on ? "1" : "0");
            Log.i(TAG, "PM51 CEC wake " + (on ? "armed" : "off") + " (" + why + ")");
        } catch (Throwable t) {
            Log.w(TAG, "set " + PROP_ARM + ": " + t);
        }
    }
}
