// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.HalTrace;

import java.util.ArrayList;
import java.util.List;

/**
 * Double of the host's AudioOutput.resendFormat: what its sendFormat puts on the wire, the stored format (or PCM) to
 * the audio HAL (am.setParameters(AudioRules.formatParameter(f)), held by HdmiAudioTest statics), with the reason.
 */
final class AudioOutput {
    static String stored = AudioRules.FORMAT_DEFAULT;
    static final List<String> WHY = new ArrayList<>();
    private static final List<String> WIRE = HalTrace.list();

    private AudioOutput() {}

    static void resendFormat(String why) {
        WHY.add(why);
        WIRE.add("setParameters(" + AudioRules.formatParameter(stored) + ")");
    }
}
