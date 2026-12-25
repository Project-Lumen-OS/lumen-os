// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;


/**
 * BOOT_COMPLETED: schedule the anonymous statistics (every model of this app); what Android itself needs after a boot (the
 * core's sys.AndroidBoot: recent apps, home screen, Cast receiver); the eye-switch sync of App (62 read, persist.sys.humandetect.enable follows it,
 * sys.lumen.eye for the installer) if the process start did not get through; x50-hdmi: report the sound path to
 * the vendor and apply the sound output, SPDIF off and the audio format.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (org.lumen.core.android.RollbackWatch.quiet()) return;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
        org.lumen.stats.StatsJob.schedule(c);   // anonymous statistics (apps/core/lumen-stats): no updater in this image
        if (!App.isX50()) return;
        org.lumen.projector.sys.AndroidBoot.run(c, "boot completed");
        org.lumen.audio.SoundOutput.onBootCompleted();
        AudioPath.onBootCompleted(c);
        // a plain thread, no goAsync: the sync may wait for the vendor service (up to App.EYE_SYNC_MAX_MS), longer
        // than a broadcast may stay open; the process is persistent
        new Thread(() -> {
            try {
                App.followEyeSwitch("boot completed");
            } catch (RuntimeException e) {
                Log.w(App.TAG, "boot eye sync: " + e);
            }
        }, "lumen-boot-eye").start();
    }
}
