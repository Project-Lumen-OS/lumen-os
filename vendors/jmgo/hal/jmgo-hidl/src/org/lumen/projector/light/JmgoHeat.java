// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.util.Log;

import org.lumen.jmgo.heat.DlpHeat;
import org.lumen.jmgo.heat.HeatTable;
import org.lumen.jmgo.shark.Shark;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** The temperatures of the model by its table, devices/&lt;code&gt;/hal/heat.tsv. */
public final class JmgoHeat {
    private static final String TABLE = "lumen_jmgo/heat.tsv";

    private JmgoHeat() {}

    /** Null when the model has no table. The calls of it belong on DlpLight.thread. */
    public static DlpHeat of(Context c, Shark shark) {
        try (InputStream in = c.getApplicationContext().getAssets().open(TABLE)) {
            return new DlpHeat(shark, HeatTable.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (Exception e) {
            Log.e("LumenJmgoHeat", "no temperatures: " + e);
            return null;
        }
    }
}
