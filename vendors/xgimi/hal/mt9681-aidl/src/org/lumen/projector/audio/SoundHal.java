// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

/**
 * The family's stock sound page rows next to the sound mode (newsettings v1.1.42 SoundRepository / SoundHelper over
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

    /** GmAudioManager 7 getSoundeffect. */
    int soundEffect() throws Exception;

    /** GmAudioManager 6 setSoundeffect(stock SoundEnum value). */
    void soundEffectSet(int mode) throws Exception;

    /**
     * GmAudioManager 2 setAudioOutput, EN_XGIMI_AUDIO_PATH as the stock libxgimiaudiopolicy.so sends it (stock
     * newsettings VoiceEnum: INTERNAL_SPEAKER 0, ARC 2, BLUETOOTH 3, HEADSET 4, USB 6) and 100 = the switch start.
     * Never 1 (SPDIF: the X50 has no optical jack, feature support_spdif=false).
     */
    int PATH_SPEAKER = 0;
    /** The optical jack (stock threadInit for a SPDIF sink; only models whose audio.ini has spdif_jack_type 1). */
    int PATH_SPDIF = 1;
    int PATH_ARC = 2;
    int PATH_BT = 3;
    int PATH_WIRED = 4;
    int PATH_USB = 6;
    int PATH_SWITCHING = 100;

    void audioOutput(int path) throws Exception;

    int audioOutputRead() throws Exception;

    /** GmAudioManager 16 SetPEQ: one of the 13 filters of the built-in speaker; 1 when the vendor took it. */
    int peqBand(int band, int gainTenthDb, int hz, int qTenth) throws Exception;

    /** GmAudioManager 15 SetPEQEnable: the filters on with what was set, or off; 1 when the vendor took it. */
    int peqEnable(boolean on) throws Exception;
}
