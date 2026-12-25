// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.projector.audio.AudioPathReporter;
import org.lumen.projector.audio.Z9xAudioFixer;
import org.lumen.projector.sys.SystemFixes;

/**
 * BOOT_COMPLETED (and LOCKED_BOOT_COMPLETED, harmless): kick the HAL handshake, the audio fixer, the
 * v6.3.1 audio path report and the v6.1 runtime system fixes (module "sys", BOOT_COMPLETED only),
 * and the v6.5 boot-dark check (StandbyController.onBootCompleted).
 * What Android itself needs after a boot is one step of every projector app (sys.AndroidBoot; the runtime
 * USER_UNLOCKED receiver in App starts its Recents boot-clean earlier).
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (org.lumen.core.android.RollbackWatch.quiet()) return;
        String a = intent == null ? null : intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a)) return;
        Log.i("LumenProjector", "boot broadcast " + a);
        try {
            HalController.get(ctx).onBootCompleted();
        } catch (Throwable t) {
            Log.e("LumenProjector", "BootReceiver hal", t);
        }
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a)) return;
        try {
            // v6.5 boot-dark: an unattended reset (0xF1, no wake source) powers off again
            org.lumen.projector.power.StandbyController.onBootCompleted(ctx);
        } catch (Throwable t) {
            Log.e("LumenProjector", "BootReceiver boot-dark", t);
        }
        try {
            org.lumen.projector.source.BootSourceMove.onBootCompleted(ctx);
        } catch (Throwable t) {
            Log.e("LumenProjector", "BootReceiver power-on source", t);
        }
        org.lumen.projector.sys.AndroidBoot.run(ctx, "boot completed");
        try {
            Z9xAudioFixer.onBootCompleted(ctx);
        } catch (Throwable t) {
            Log.e("LumenProjector", "BootReceiver audio", t);
        }
        try {
            AudioPathReporter.onBootCompleted(ctx);
        } catch (Throwable t) {
            Log.e("LumenProjector", "BootReceiver audio path", t);
        }
        org.lumen.audio.SoundOutput.onBootCompleted();
        try {
            org.lumen.projector.audio.AiSoundEngine.onBootCompleted(ctx);   // v6.4 AI sub-mode after the vendor restore
        } catch (Throwable t) {
            Log.e("LumenProjector", "BootReceiver AI sound", t);
        }
        try {
            SystemFixes.onBoot(ctx.getApplicationContext());
        } catch (Throwable t) {
            Log.e("LumenProjector", "SystemFixes.onBoot", t);
        }
    }
}
