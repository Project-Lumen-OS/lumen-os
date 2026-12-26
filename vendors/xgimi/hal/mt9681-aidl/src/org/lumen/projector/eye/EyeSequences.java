// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

/** What the stock sends for the row of the eye protection, in its order, and the two copies of the switch that others read. Plain Java, never on the main thread. */
public final class EyeSequences {
    private EyeSequences() {}

    /** The one Android write of the eye-protection switch (SystemProperties.set on the device, a map in the tests). */
    public interface Props { void set(String key, String value); }

    /** Stock newsettings MoreRepository.setHumandetect writes this property after 61 (GmSystemManager.setProp). */
    public static final String EYE_PROP = "persist.sys.humandetect.enable";
    /**
     * The switch as the last 62 read found it, for the in-trial installer (LumenDsuInstall Engine.EYE_PROP): "1" on (any
     * mode), "0" off, absent = never read this boot. Written only by {@link #eyeSwitch}.
     */
    static final String EYE_STATE_PROP = "sys.lumen.eye";

    /**
     * The stock eye-protection switch, newsettings MoreRepository.setHumandetect(z) on the X50
     * (feature support_human_detect_mode = true): 61 setHumanDetectOnOff(z), then
     * GmSystemManager.setProp("persist.sys.humandetect.enable", String.valueOf(z)), then the mode read 127 for the
     * row; the switch is read back with 62.
     */
    public static boolean eyeSet(EyeHal h, Props p, boolean on) throws Exception {
        h.eyeSwitchSet(on);
        p.set(EYE_PROP, String.valueOf(on));
        h.eyeMode();
        return eyeSwitch(h, p);
    }

    /**
     * The one read of the stock switch in this app (62 getHumanDetectOnOff, Env HumanDetect_OnOff, shared by every
     * system on the unit): every reader goes through here and publishes what it read in {@link #EYE_STATE_PROP}, so the
     * installer's copy is never older than the menu's last read (beta13: switched on in the quick menu, the copy still
     * said off from the boot and the installer refused).
     */
    public static boolean eyeSwitch(EyeHal h, Props p) throws Exception {
        boolean on = h.eyeSwitch();
        try {
            p.set(EYE_STATE_PROP, on ? "1" : "0");
        } catch (RuntimeException e) {
            // a refused copy never fails the read: the installer then says the state is not known
        }
        return on;
    }

    /**
     * At boot (EyeSwitch): read 62 and make persist.sys.humandetect.enable ({@code prop} now) follow it, when it does not. The vendor's switch
     * is shared by every system on the unit (Env HumanDetect_OnOff), the property lives in each system's own /data and goes stale (switched on
     * again in the stock, the other system still said false); the stock SystemUI HumanDetectUtils reads it with default "true". Read only
     * towards the vendor: 61 / 126 are never sent here, the property is the only write. Returns the 62 value.
     */
    public static boolean eyePropFollow(EyeHal h, Props p, String prop) throws Exception {
        boolean on = eyeSwitch(h, p);
        String want = String.valueOf(on);
        if (prop == null || !want.equals(prop.trim())) p.set(EYE_PROP, want);
        return on;
    }

    /** Stock MoreViewModel ACTION_EYE_PROJECT_FOLLOW (0) / _BE_AT_EASE (1): 126 setHumanDetectMode, read back 127. */
    public static int eyeMode(EyeHal h, int mode) throws Exception {
        h.eyeModeSet(mode);
        return h.eyeMode();
    }
}
