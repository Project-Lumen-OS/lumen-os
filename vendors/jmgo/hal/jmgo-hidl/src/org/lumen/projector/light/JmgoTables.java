// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** The tables of the model in the app: what its recipe took from the hal folders of the model and of its line. */
final class JmgoTables {
    private JmgoTables() {}

    static String text(Context c, String name) throws IOException {
        try (InputStream in = c.getApplicationContext().getAssets().open("lumen_jmgo/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
