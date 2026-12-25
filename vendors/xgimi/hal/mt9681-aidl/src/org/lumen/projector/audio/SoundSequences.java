// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

/**
 * The stock strong effect sequences over {@link SoundHal}: gmuiapi GmAudioManager.getSoundProcessTypeFusion and
 * setSoundProcessTypeFusion as newsettings SoundHelper.setDtsModeV5 sends them for the two v5 choices of the X50 family
 * trees. Plain Java, host-tested.
 */
public final class SoundSequences {
    private SoundSequences() {}

    /** Stock getSoundProcessTypeFusion: {@link SoundHal#PROCESS_DTS} while DTS is on, else the process type. */
    public static int process(SoundHal s) throws Exception {
        return s.dtsEffects() ? SoundHal.PROCESS_DTS : s.soundProcess();
    }

    /** Only the two strong effect choices of these trees go out (setSoundProcessType with any other value is refused). */
    public static boolean isChoice(int type) {
        return type == SoundHal.PROCESS_HARMAN || type == SoundHal.PROCESS_DTS_VX;
    }

    /**
     * Stock setDtsModeV5 for Harman Kardon or DTS Virtual:X: nothing when that type is on already, else DTS off
     * (setDtsEffectsEnable(false)) then the type; read back after {@code wait} (stock: 200 ms). True when it reads back.
     */
    public static boolean processSet(SoundHal s, int type, Runnable wait) throws Exception {
        if (!isChoice(type)) throw new IllegalArgumentException("sound process " + type + " is not a strong effect choice");
        if (process(s) == type) return true;
        s.dtsEffectsOff();
        s.soundProcessSet(type);
        wait.run();
        return process(s) == type;
    }
}
