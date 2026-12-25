// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import org.lumen.testkit.HalTrace;

import java.util.ArrayList;
import java.util.List;

/** Double of lumen-audio's SoundOutput.resendFormat: the stored format goes to the audio HAL, with the reason (its own tests: :lumen-audio). */
public final class SoundOutput {
    public static final List<String> WHY = new ArrayList<>();
    private static final List<String> WIRE = HalTrace.list();

    private SoundOutput() {}

    public static void resendFormat(String why) {
        WHY.add(why);
        WIRE.add("setParameters(digital_output_format=bypass)");
    }
}
