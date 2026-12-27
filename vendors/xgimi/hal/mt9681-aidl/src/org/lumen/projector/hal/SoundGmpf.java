// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.audio.SoundHal;
import org.lumen.projector.audio.SoundSequences;

/** The sound modes, the strong effect, the volume balance and the path of the output. */
public final class SoundGmpf extends Gmpf implements SoundHal {
    @Override public int soundEffect() throws RemoteException {
        return call(GmpfCall.GET_SOUNDEFFECT, null, Parcel::readByte);
    }

    @Override public void soundEffectSet(int mode) throws RemoteException {
        if (SoundSequences.MODES.word(mode) == null) {
            throw new IllegalArgumentException("setSoundeffect " + mode + " is not a sound mode of the stock");
        }
        call(GmpfCall.SET_SOUNDEFFECT, p -> p.writeByte((byte) mode), p -> null);
    }

    @Override public boolean dtsEffects() throws RemoteException {
        return call(GmpfCall.GET_DTS_EFFECTS_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean dtsEffectsOff() throws RemoteException {
        return call(GmpfCall.SET_DTS_EFFECTS_ENABLE, p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    @Override public int soundProcess() throws RemoteException {
        return call(GmpfCall.GET_SOUND_PROCESS_TYPE, null, Parcel::readInt);
    }

    @Override public boolean soundProcessSet(int type) throws RemoteException {
        if (!SoundSequences.isChoice(type)) throw new IllegalArgumentException("setSoundProcessType " + type + " is not a strong effect choice");
        return call(GmpfCall.SET_SOUND_PROCESS_TYPE, p -> p.writeInt(type), Parcel::readBoolean);
    }

    @Override public int peqBand(int band, int gainTenthDb, int hz, int qTenth) throws RemoteException {
        return call(GmpfCall.SET_PEQ, p -> { p.writeInt(band); p.writeInt(gainTenthDb); p.writeInt(hz); p.writeInt(qTenth); }, Parcel::readInt);
    }

    @Override public int peqEnable(boolean on) throws RemoteException {
        return call(GmpfCall.SET_PEQ_ENABLE, p -> p.writeBoolean(on), Parcel::readInt);
    }

    @Override public boolean volumeBalance() throws RemoteException {
        return call(GmpfCall.GET_VOLUME_BALANCE_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean volumeBalanceSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_VOLUME_BALANCE_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public void audioOutput(int path) throws RemoteException {
        if (!SoundSequences.isStockPath(path)) {
            throw new IllegalArgumentException("setAudioOutput " + path + " is not a stock path (0, 1, 2, 3, 4, 6, 100)");
        }
        call(GmpfCall.SET_AUDIO_OUTPUT, p -> p.writeByte((byte) path), p -> null);
    }

    @Override public int audioOutputRead() throws RemoteException {
        return call(GmpfCall.GET_AUDIO_OUTPUT, null, Parcel::readByte) & 0xff;
    }
}
