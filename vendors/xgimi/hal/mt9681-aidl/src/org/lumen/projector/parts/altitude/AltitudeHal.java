// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.altitude;

/**
 * The high altitude mode (SystemManager 226 / 227), of the part high-altitude.
 */
public interface AltitudeHal {
    /** SystemManager 227 getHighAltitudeMode: the stock General page high altitude switch (faster fans). */
    boolean highAltitude() throws Exception;

    /** SystemManager 226 setHighAltitudeMode (stock MoreRepository.setHighAltitudeMode, nothing else sent). */
    boolean highAltitudeSet(boolean on) throws Exception;
}
