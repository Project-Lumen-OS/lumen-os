// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.media.tv;

public final class TvInputInfo {
    public static final int TYPE_TUNER = 0, TYPE_HDMI = 1007;
    private final int type;
    private final String parent;

    /** Not Android: a TV input of this type, child of parent (null = a port). */
    public TvInputInfo(int type, String parent) {
        this.type = type;
        this.parent = parent;
    }

    public int getType() { return type; }

    public String getParentId() { return parent; }
}
