// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.media;

public final class AudioDeviceAttributes {
    public static final int ROLE_OUTPUT = 2;
    private final int type;
    public AudioDeviceAttributes(int role, int type, String address) { this.type = type; }
    public int getType() { return type; }
}
