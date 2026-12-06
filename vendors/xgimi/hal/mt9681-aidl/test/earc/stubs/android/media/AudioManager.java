// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.media;

import java.util.ArrayList;
import java.util.List;

/** Host stub: the outputs Android lists, and every output EarcLink connects or removes. */
public class AudioManager {
    public static final int GET_DEVICES_OUTPUTS = 2;
    public final List<AudioDeviceInfo> outputs = new ArrayList<>();
    public final List<String> wired = new ArrayList<>();

    public void registerAudioDeviceCallback(AudioDeviceCallback cb, android.os.Handler h) {}
    public AudioDeviceInfo[] getDevices(int flags) { return outputs.toArray(new AudioDeviceInfo[0]); }
    public void setWiredDeviceConnectionState(AudioDeviceAttributes a, int state) {
        wired.add(a.getType() + "=" + state);
        if (state == 1) outputs.add(new AudioDeviceInfo(a.getType()));
        else outputs.removeIf(d -> d.getType() == a.getType());
    }
}
