// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import org.lumen.xgimi.audio.MediaPath;

/**
 * The stock strong effect sequences over {@link SoundHal}: gmuiapi GmAudioManager.getSoundProcessTypeFusion and
 * setSoundProcessTypeFusion as newsettings SoundHelper.setDtsModeV5 sends them for the two v5 choices of the MT9681 family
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

    /**
     * The sound modes the stock of the family offers, in its order: the settings tree of the X50 Ultra (newsettings res raw
     * settings_tree_product_dianapro) node sound_effect lists sound_mode_ai, _music, _movie, _karaoke,
     * _sports, _standard, i.e. the stock SoundEnum values AI 3 (MODE_AUTO, text sound_mode_ai), music 2, movie 1,
     * karaoke 4, sports 12, standard 20 (SoundHelper.setSoundMode -> GmAudioManager.setSoundEffect(mode) -> gmuiapi V3
     * setSoundEffect((byte) mode) = GmAudioManager 6 setSoundeffect). The other SoundEnum values (news 5, vocal 21,
     * game 22) have no node and are never sent: the vendor keeps the mode in the store stock shares.
     */
    public static final int[] SOUND_MODES = {3, 2, 1, 4, 12, 20};

    public static boolean isStockSoundMode(int m) {
        for (int s : SOUND_MODES) if (s == m) return true;
        return false;
    }

    /** The values AUDIO 2 setAudioOutput may carry (Gmpf refuses every other byte). */
    public static boolean isStockPath(int p) {
        return p == MediaPath.SPEAKER || p == MediaPath.OPTICAL || p == MediaPath.ARC || p == MediaPath.BT || p == MediaPath.WIRED
                || p == MediaPath.USB || p == MediaPath.SWITCHING;
    }
}
