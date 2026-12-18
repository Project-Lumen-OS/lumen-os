// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;

final class HdmiInputs {
    static Integer legacy;
    static int reads;
    static Runnable duringRead;
    static Integer projectorLegacyBootSource(Context c) {
        reads++;
        if (duringRead != null) duringRead.run();
        return legacy;
    }
    static String info(Context c, String input) { return input; }
    static int portOf(String input) { return input == null ? 0 : Integer.parseInt(input); }
}
