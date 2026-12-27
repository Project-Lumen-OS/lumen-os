// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.List;

/**
 * The parts of the maker's firmware that an update leaves as they are: update_engine copies them from the running half into the other one.
 * Which they are is known per model by the maker's side. The recipe of the updater brings it as {@code Firmware.PARTS}, as it brings the
 * target ({@code Target.SPEC}).
 */
interface CopiedParts {
    /** The names that update_engine copies on this model, in their order; null: the model is not known. */
    List<String> names(String model);

    /** {@code list} (a line of a build.prop) is exactly what update_engine copies on this model. */
    boolean isList(String model, String list);

    /** {@code list} is exactly what is copied last on this model, by the boot gate (Finish). */
    boolean isLastList(String model, String list);
}
