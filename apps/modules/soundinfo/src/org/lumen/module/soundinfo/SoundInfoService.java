// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.lumen.moduleapi.ModuleService;

/**
 * SoundInfo's run service: Lumen Core binds it while the module's row is on and Android is awake (ModuleService: the
 * session and the events), and the rule ({@link SoundInfo}) ticks every SoundInfo.TICK_MS on one thread, reading files
 * on another. Without Core API level 9 (no overlay host) it does nothing and says so in the log.
 */
public final class SoundInfoService extends ModuleService {
    private static final String TAG = "LumenSoundInfo";
    private SoundInfo rule;
    private KodiSocket kodi;
    private ExecutorService files;
    private volatile Thread loop;

    /** The first Core API level with the overlay host (CoreProtocol level 9; level 8 is cec and edid). */
    static final int OVERLAY_API = 9;

    @Override protected String tag() { return TAG; }

    @Override protected void begin() {
        int api = org.lumen.moduleapi.CorePort.i(link.call(org.lumen.moduleapi.CoreProtocol.OP_INFO),
                org.lumen.moduleapi.CoreProtocol.KEY_API, 0);
        if (api < OVERLAY_API) {
            Log.w(TAG, "Lumen Core API " + api + " has no overlay host (needs " + OVERLAY_API + "): nothing shown");
            return;
        }
        kodi = new KodiSocket();
        files = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "lumen-soundinfo-read");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        rule = new SoundInfo(link::call, new Kodi(kodi), FileSource::new, this::text, files, System::currentTimeMillis);
        Thread t = new Thread(this::run, "lumen-soundinfo");
        t.setDaemon(true);
        loop = t;
        t.start();
    }

    private String text(String name, Object... args) {
        int id = getResources().getIdentifier(name, "string", getPackageName());
        return id == 0 ? name : getString(id, args);
    }

    private void run() {
        try {
            while (loop == Thread.currentThread()) {
                try {
                    rule.tick();
                } catch (RuntimeException e) {
                    Log.w(TAG, "tick: " + e);
                }
                Thread.sleep(SoundInfo.TICK_MS);
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }

    @Override protected void end() {
        Thread t = loop;
        loop = null;
        if (t != null) t.interrupt();
        if (rule != null) rule.end();
        if (kodi != null) kodi.close();
        if (files != null) files.shutdownNow();
    }
}
