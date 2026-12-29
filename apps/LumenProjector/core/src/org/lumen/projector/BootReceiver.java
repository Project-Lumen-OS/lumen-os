// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.core.android.RollbackWatch;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.PartsStart;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.stats.StatsJob;

/** Android's boot broadcasts, for the family's parts ({@link ProjectorModules#bootHeard}, {@link ProjectorModules#bootCompleted}). */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || RollbackWatch.quiet()) return;
        boolean completed = Intent.ACTION_BOOT_COMPLETED.equals(i.getAction());
        if (!completed && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(i.getAction())) return;
        Log.i("LumenProjector", "boot broadcast " + i.getAction());
        ProjectorModules modules = Family.modules();
        ModuleStep.run("boot heard", () -> modules.bootHeard(c));
        if (!completed || !modules.ours(c)) return;
        Context app = c.getApplicationContext();
        PartsStart.then(() -> {
            ModuleStep.run("boot completed", () -> modules.bootCompleted(app));
            ModuleStep.run("statistics", () -> StatsJob.schedule(app));             // where no updater does it, whoever made the projector
        });
    }
}
