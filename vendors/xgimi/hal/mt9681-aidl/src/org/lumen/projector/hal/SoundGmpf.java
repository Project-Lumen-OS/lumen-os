// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.audio.SoundSequences;

/** The sound modes, the strong effect, the volume balance and the path of the output. */
public final class SoundGmpf extends Gmpf {
    /** GmAudioManager 39 setSoundProcessType: the two strong effect choices of these trees (DtsSoundEnum *_V5). */
    public static final int PROCESS_HARMAN = 2;
    public static final int PROCESS_DTS_VX = 5;
    /** What stock getSoundProcessTypeFusion reads while GmAudioManager 23 says DTS is on (no node of these trees). */
    public static final int PROCESS_DTS = 100;
    /** Stock setDtsVirtualModeV5 reads the type back 200 ms after the set. */
    public static final long READ_BACK_MS = 200;

    /** GmAudioManager 7 getSoundeffect. */
    public int soundEffect() throws RemoteException {
        return call(GmpfCall.GET_SOUNDEFFECT, null, Parcel::readByte);
    }

    /** GmAudioManager 6 setSoundeffect(stock SoundEnum value). */
    public void soundEffectSet(int mode) throws RemoteException {
        if (SoundSequences.MODES.word(mode) == null) {
            throw new IllegalArgumentException("setSoundeffect " + mode + " is not a sound mode of the stock");
        }
        call(GmpfCall.SET_SOUNDEFFECT, p -> p.writeByte((byte) mode), p -> null);
    }

    /** GmAudioManager 23 getDtsEffectsEnable. */
    public boolean dtsEffects() throws RemoteException {
        return call(GmpfCall.GET_DTS_EFFECTS_ENABLE, null, Parcel::readBoolean);
    }

    /** GmAudioManager 22 setDtsEffectsEnable(false): stock setSoundProcessTypeFusion sends it before any type but DTS. */
    public boolean dtsEffectsOff() throws RemoteException {
        return call(GmpfCall.SET_DTS_EFFECTS_ENABLE, p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    /** GmAudioManager 40 getSoundProcessType. */
    public int soundProcess() throws RemoteException {
        return call(GmpfCall.GET_SOUND_PROCESS_TYPE, null, Parcel::readInt);
    }

    /** GmAudioManager 39 setSoundProcessType({@link #PROCESS_HARMAN} or {@link #PROCESS_DTS_VX}). */
    public boolean soundProcessSet(int type) throws RemoteException {
        if (!SoundSequences.isChoice(type)) throw new IllegalArgumentException("setSoundProcessType " + type + " is not a strong effect choice");
        return call(GmpfCall.SET_SOUND_PROCESS_TYPE, p -> p.writeInt(type), Parcel::readBoolean);
    }

    /** GmAudioManager 16 SetPEQ: one of the 13 filters of the built-in speaker; 1 when the vendor took it. */
    public int peqBand(int band, int gainTenthDb, int hz, int qTenth) throws RemoteException {
        return call(GmpfCall.SET_PEQ, p -> { p.writeInt(band); p.writeInt(gainTenthDb); p.writeInt(hz); p.writeInt(qTenth); }, Parcel::readInt);
    }

    /** GmAudioManager 15 SetPEQEnable: the filters on with what was set, or off; 1 when the vendor took it. */
    public int peqEnable(boolean on) throws RemoteException {
        return call(GmpfCall.SET_PEQ_ENABLE, p -> p.writeBoolean(on), Parcel::readInt);
    }

    /** GmAudioManager 25 getVolumeBalanceEnable. */
    public boolean volumeBalance() throws RemoteException {
        return call(GmpfCall.GET_VOLUME_BALANCE_ENABLE, null, Parcel::readBoolean);
    }

    /** GmAudioManager 24 setVolumeBalanceEnable. */
    public boolean volumeBalanceSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_VOLUME_BALANCE_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    /** GmAudioManager 2 setAudioOutput with a path of MediaPath, or its start of a switch. */
    public void audioOutput(int path) throws RemoteException {
        if (!SoundSequences.isStockPath(path)) {
            throw new IllegalArgumentException("setAudioOutput " + path + " is not a stock path (0, 1, 2, 3, 4, 6, 100)");
        }
        call(GmpfCall.SET_AUDIO_OUTPUT, p -> p.writeByte((byte) path), p -> null);
    }

    /** GmAudioManager 3 getAudioOutput. */
    public int audioOutputRead() throws RemoteException {
        return call(GmpfCall.GET_AUDIO_OUTPUT, null, Parcel::readByte) & 0xff;
    }
}
