// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * AutoOutput: the device the choice "Auto" plays on, the stock rule of AutoPick over the outputs AudioManager lists.
 * {@link SoundOutput} reports device changes and the user's choices here and makes the returned device the preferred media
 * device, as for a chosen output. A 3.5 mm jack that senses no plug is never a candidate, as on stock, where it never
 * connects: Lumen keeps its output connected for good (OutputRoles).
 *
 * It lives as long as the process (the projector app is persistent): a restart forgets the device connected last and Auto
 * takes the fallback order, as the stock audio server after its own restart. Log tag LumenAutoOut.
 */
final class AutoOutput {
    private static final String TAG = "LumenAutoOut";
    private final AutoPick pick = new AutoPick();

    /** AudioDeviceCallback.onAudioDevicesAdded. auto: the stored choice is Auto. */
    void added(AudioDeviceInfo[] devices, boolean auto, Jack jack) {
        for (AudioDeviceInfo d : devices) {
            int p = path(d.getType(), jack);
            if (p == MediaPath.NONE) continue;
            pick.added(p, auto);
            if (auto) Log.i(TAG, "connected in Auto: path " + p + " (type " + d.getType() + ")");
        }
    }

    /** AudioDeviceCallback.onAudioDevicesRemoved. */
    void removed(AudioDeviceInfo[] devices) {
        for (AudioDeviceInfo d : devices) pick.removed(pathOf(d.getType()));
    }

    /** The user chose an output (an OutputDevice kind); Auto changes nothing. */
    void chose(String kind) {
        pick.chose(pathOfKind(kind));
    }

    /** The output Auto plays on now, null when AudioManager lists none of the candidates. */
    AudioDeviceInfo device(AudioManager am, Jack jack) {
        AudioDeviceInfo[] all = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        List<Integer> paths = new ArrayList<>();
        for (AudioDeviceInfo d : all) paths.add(path(d.getType(), jack));
        int p = pick.pick(paths);
        if (p == MediaPath.NONE) return null;
        AudioDeviceInfo first = null;
        for (AudioDeviceInfo d : all) {
            if (pathOf(d.getType()) != p) continue;
            if (d.getType() == AudioDeviceInfo.TYPE_HDMI_EARC) return d;             // eARC before ARC
            if (first == null) first = d;
        }
        return first;
    }

    /** The path of a type as an Auto candidate: the wired output only where the plug is sensed. */
    private static int path(int type, Jack jack) {
        int p = pathOf(type);
        return p == MediaPath.WIRED && jack != Jack.SENSED ? MediaPath.NONE : p;
    }

    /** AudioDeviceInfo type to MediaPath (the stock threadInit table), NONE for a type that is no media path. */
    static int pathOf(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return MediaPath.BT;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: return MediaPath.WIRED;
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_HEADSET: return MediaPath.USB;
            case AudioDeviceInfo.TYPE_HDMI_ARC:
            case AudioDeviceInfo.TYPE_HDMI_EARC: return MediaPath.ARC;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return MediaPath.SPEAKER;
            default: return MediaPath.NONE;
        }
    }

    /** An output kind to its path, NONE for Auto and the optical jack (stock Auto never takes SPDIF). */
    private static int pathOfKind(String kind) {
        switch (kind) {
            case OutputDevice.SPEAKER: return MediaPath.SPEAKER;
            case OutputDevice.ARC: return MediaPath.ARC;
            case OutputDevice.BT: return MediaPath.BT;
            case OutputDevice.WIRED: return MediaPath.WIRED;
            case OutputDevice.USB: return MediaPath.USB;
            default: return MediaPath.NONE;
        }
    }
}
