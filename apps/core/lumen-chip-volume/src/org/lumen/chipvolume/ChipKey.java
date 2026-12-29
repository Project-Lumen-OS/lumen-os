// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.chipvolume;

/**
 * One output of a model's chip volume table (ChipTable): the AudioDeviceInfo type, the key that the vendor's audio HAL takes the level of that output with, the HAL device id that a
 * key names (A2DP on the Android 14 stocks), and the number of the vendor's path that the output plays on, where the maker has such paths. Plain Java, host tested.
 */
public final class ChipKey {
    /** No HAL device id in the key. */
    public static final int NO_DEVICE = -1;
    /** An output that is never a path of the vendor, and the path of the speaker. */
    public static final int NO_PATH = -1, SPEAKER_PATH = 0;

    public final int type;
    /** The HAL key ("spk_volume", ...); null for an output the chip keeps no level of (HDMI ARC / eARC). */
    public final String key;
    public final int device;
    /** The vendor's number of its path (MediaPath of xgimi-audio), or NO_PATH. */
    public final int path;

    ChipKey(int type, String key, int device, int path) {
        this.type = type;
        this.key = key;
        this.device = device;
        this.path = path;
    }

    /** The audio HAL parameter of a level ("bluetooth_volume=15;device=128"). */
    public String param(int level) {
        return device == NO_DEVICE ? key + "=" + level : key + "=" + level + ";device=" + device;
    }

    /** The HAL level slot this row writes: the key and its device. Rows of one slot share one level. */
    public String slot() {
        return device == NO_DEVICE ? key : key + ";device=" + device;
    }

    public boolean hasKey() {
        return key != null;
    }
}
