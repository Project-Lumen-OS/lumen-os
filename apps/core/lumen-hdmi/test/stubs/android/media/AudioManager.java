// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.media;

import org.lumen.hdmi.sim.Sim;

/** Stand-in: the keys for the audio HAL go to {@link Sim#KEYS} with their virtual time. */
public class AudioManager {
    public void setParameters(String keyValuePairs) { Sim.key(keyValuePairs); }
}
