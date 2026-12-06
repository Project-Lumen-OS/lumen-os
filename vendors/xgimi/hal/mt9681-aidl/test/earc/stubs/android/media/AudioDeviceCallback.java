// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.media;

public abstract class AudioDeviceCallback {
    public void onAudioDevicesAdded(AudioDeviceInfo[] d) {}
    public void onAudioDevicesRemoved(AudioDeviceInfo[] d) {}
}
