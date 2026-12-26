// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

/** A model's vendor audio path call, on its HAL thread. */
public interface VendorOutput {
    /** setAudioOutput(path): MediaPath values and MediaPath.SWITCHING. */
    void select(int path) throws Exception;

    /** getAudioOutput: the path the vendor holds. */
    int read() throws Exception;

    /** Runs before a path report on the HAL thread (a valid sound table, which the report applies again). */
    default void beforeReport() {}
}
