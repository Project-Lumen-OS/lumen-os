// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

/**
 * What the vendor's service adds to the About rows beyond properties and files. The adapter gives it to {@link
 * AboutProvider#install}. dlpImageLine is the projector HAL's light engine line (DisplayManager getDlpImageVersion,
 * \"CRISubType:255,ext-fpga version:1.3.5.8 flash version:9.4.128\" on the X50 Ultra G0111), null when it cannot be read.
 * It is asked only when the model's own config names a TI controller or an FPGA (XgimiFacts.read); without it About
 * shows the controller firmware of the image info file and the FPGA type alone.
 */
public interface AboutHost {
    default String dlpImageLine() {
        return null;
    }

    /**
     * The projector hours and the light source hours of the family's HAL (UsageHours: the stock About page's
     * getMachineUsageTime(1) minutes and getLightUsageInfo light_id 0 seconds), NONE when the family has no such read.
     */
    default UsageHours usageHours() {
        return UsageHours.NONE;
    }
}
