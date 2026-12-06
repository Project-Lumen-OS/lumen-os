// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.media;

public final class AudioDeviceInfo {
    public static final int TYPE_HDMI_ARC = 10;
    private final int type;
    public AudioDeviceInfo(int type) { this.type = type; }
    public int getType() { return type; }
}
