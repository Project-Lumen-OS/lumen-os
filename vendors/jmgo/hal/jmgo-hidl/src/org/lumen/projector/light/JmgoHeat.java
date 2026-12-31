// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.util.Log;

import org.lumen.jmgo.heat.DlpHeat;
import org.lumen.jmgo.heat.HeatTable;
import org.lumen.jmgo.shark.Shark;

/** The temperatures of the model by its table, devices/&lt;code&gt;/hal/heat.tsv. */
public final class JmgoHeat {
    private JmgoHeat() {}

    /** Null when the model has no table. The calls of it belong on DlpLight.thread. */
    public static DlpHeat of(Context c, Shark shark) {
        try {
            return new DlpHeat(shark, HeatTable.parse(JmgoTables.text(c, "heat.tsv")));
        } catch (Exception e) {
            Log.e("LumenJmgoHeat", "no temperatures: " + e);
            return null;
        }
    }
}
