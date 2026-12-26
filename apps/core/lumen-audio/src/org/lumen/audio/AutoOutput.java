// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * AutoOutput: the device the choice "Auto" plays on, the rule of {@link AutoPick} over the outputs AudioManager lists.
 * {@link SoundOutput} reports device changes and the user's choices here and makes the returned device the preferred media
 * device, as for a chosen output. A 3.5 mm jack that senses no plug is never a candidate: Lumen keeps its output connected for
 * good ({@link OutputRoles}).
 *
 * It lives as long as the process (the projector app is persistent): a restart forgets the device connected last and Auto
 * takes the fallback order. Log tag LumenAutoOut.
 */
final class AutoOutput {
    private static final String TAG = "LumenAutoOut";
    private final AutoPick pick = new AutoPick();

    /** AudioDeviceCallback.onAudioDevicesAdded. auto: the stored choice is Auto. */
    void added(AudioDeviceInfo[] devices, boolean auto, Jack jack) {
        for (AudioDeviceInfo d : devices) {
            String k = kind(d, jack);
            if (k == null) continue;
            pick.added(k, auto);
            if (auto) Log.i(TAG, "connected in Auto: " + k + " (type " + d.getType() + ")");
        }
    }

    /** AudioDeviceCallback.onAudioDevicesRemoved. */
    void removed(AudioDeviceInfo[] devices) {
        for (AudioDeviceInfo d : devices) pick.removed(OutputScan.kindOf(d.getType()));
    }

    /** The user chose an output (an OutputDevice kind); Auto changes nothing. */
    void chose(String kind) {
        pick.chose(kind);
    }

    /** The output Auto plays on now, null when AudioManager lists none of the candidates. */
    AudioDeviceInfo device(AudioManager am, Jack jack) {
        AudioDeviceInfo[] all = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        List<String> kinds = new ArrayList<>();
        for (AudioDeviceInfo d : all) kinds.add(kind(d, jack));
        String k = pick.pick(kinds);
        if (k == null) return null;
        AudioDeviceInfo first = null;
        for (AudioDeviceInfo d : all) {
            if (!k.equals(OutputScan.kindOf(d.getType()))) continue;
            if (d.getType() == AudioDeviceInfo.TYPE_HDMI_EARC) return d;             // eARC before ARC
            if (first == null) first = d;
        }
        return first;
    }

    /** The kind of a device as a candidate of Auto: the wired output only where the plug is sensed. */
    private static String kind(AudioDeviceInfo d, Jack jack) {
        String k = OutputScan.kindOf(d.getType());
        return OutputDevice.WIRED.equals(k) && jack != Jack.SENSED ? null : k;
    }
}
