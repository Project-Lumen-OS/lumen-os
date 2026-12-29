// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.app.Application;
import android.content.ContextWrapper;

import org.lumen.projector.host.ModuleStep;
import org.robolectric.util.ReflectionHelpers;

/** One part of the app of this family, started as the app does it, without the others. */
public final class AppStep {
    private AppStep() {}

    public static void run(Application context, String name) {
        App app = new App();
        ReflectionHelpers.setField(ContextWrapper.class, app, "mBase", context);     // its own attach would start the family
        for (ModuleStep s : Family.modules().steps(app)) {
            if (!s.name.equals(name)) continue;
            s.run();
            return;
        }
        throw new AssertionError("the app has no part " + name);
    }
}
