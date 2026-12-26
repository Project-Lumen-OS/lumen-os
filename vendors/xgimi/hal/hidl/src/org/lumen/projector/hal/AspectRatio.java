// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/** The aspect ratios of HDMI that the clients of this interface send. The Z9X HB has more of them (aidl-gmpf). */
public enum AspectRatio {
    R4_3(0), R16_9(1), AUTO(2), ORIGINAL(4);
    public final int wire;
    AspectRatio(int v) { wire = v; }
}
