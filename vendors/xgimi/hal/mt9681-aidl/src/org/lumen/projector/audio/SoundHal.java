// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

/**
 * The X50 family's stock sound page rows next to the sound mode (newsettings v1.1.42 SoundRepository / SoundHelper over
 * gmuiapi GmAudioManager): the strong effect (node sound_strong_effect, its v5 choices Harman Kardon and DTS Virtual:X)
 * and the volume balance (sound_volume_balance), the same nodes on the X50 Ultra, Ultra Max and RS30 Ultra Max trees.
 * One method per vendor call; the values are the stock DtsSoundEnum ones.
 */
public interface SoundHal {
    /** GmAudioManager 39 setSoundProcessType: the two strong effect choices of these trees (DtsSoundEnum *_V5). */
    int PROCESS_HARMAN = 2;
    int PROCESS_DTS_VX = 5;
    /** What stock getSoundProcessTypeFusion reads while GmAudioManager 23 says DTS is on (no node of these trees). */
    int PROCESS_DTS = 100;
    /** Stock setDtsVirtualModeV5 reads the type back 200 ms after the set. */
    long READ_BACK_MS = 200;

    /** GmAudioManager 23 getDtsEffectsEnable. */
    boolean dtsEffects() throws Exception;

    /** GmAudioManager 22 setDtsEffectsEnable(false): stock setSoundProcessTypeFusion sends it before any type but DTS. */
    boolean dtsEffectsOff() throws Exception;

    /** GmAudioManager 40 getSoundProcessType. */
    int soundProcess() throws Exception;

    /** GmAudioManager 39 setSoundProcessType({@link #PROCESS_HARMAN} or {@link #PROCESS_DTS_VX}). */
    boolean soundProcessSet(int type) throws Exception;

    /** GmAudioManager 25 getVolumeBalanceEnable. */
    boolean volumeBalance() throws Exception;

    /** GmAudioManager 24 setVolumeBalanceEnable. */
    boolean volumeBalanceSet(boolean on) throws Exception;
}
