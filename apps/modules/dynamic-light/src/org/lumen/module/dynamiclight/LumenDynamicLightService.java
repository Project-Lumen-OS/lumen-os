// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.dynamiclight;

import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

import org.lumen.aipq.BlackFrameRun;
import org.lumen.aipq.DynamicLight;
import org.lumen.aipq.DynamicLightRun;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleService;

/**
 * Dynamic laser (org.lumen.module.dynamiclight): Lumen Core binds this service while a preset is chosen and Android is
 * awake (the row and the choice stay the projector's, off by default). It runs the rule (org.lumen.aipq.DynamicLight
 * with this module's dynamic_light.tsv) on Core's frame stats and dims through Core (CoreDynamicLight). Another preset:
 * the rule retunes; a source change: Core already gave the light back, the rule starts over from the user's light.
 * Unbound or dead: Core gives the light back.
 */
public final class LumenDynamicLightService extends ModuleService {
    private static final String TAG = "LumenDynamicLight";
    /** The menu row this module serves (its rows asset). */
    static final String FEATURE = "picture.dynamic_light";
    private DynamicLightRun run;
    private DynamicLight.Tuning tuning;

    @Override protected String tag() { return TAG; }

    @Override protected void begin() {
        List<String> bad = new ArrayList<>();
        tuning = DynamicLight.Tuning.parse(rows("lumen_aipq/dynamic_light.tsv"), bad);
        for (String b : bad) Log.w(TAG, b);
        DynamicLight rule = new DynamicLight(tuning, null);
        DynamicLight.Preset p = CoreDynamicLight.preset(link, tuning, FEATURE);
        if (p != null) rule.preset(p);
        run = new DynamicLightRun(rule, new CoreDynamicLight.Frames(link, tuning), new CoreDynamicLight.Light(link),
                new CoreDynamicLight.Journal(), new BlackFrameRun.Clock() {
                    @Override public long now() { return android.os.SystemClock.uptimeMillis(); }

                    @Override public void sleep(long ms) { LockSupport.parkNanos(ms * 1_000_000L); }
                }, line -> Log.i(TAG, line));
        if (p != null) run.start();
    }

    @Override protected void onEvent(String name, String value) {
        DynamicLightRun r = run;
        if (r == null) return;
        if (CoreProtocol.EV_FEATURE.equals(name) && value.startsWith(FEATURE + "=")) {
            DynamicLight.Preset p = CoreDynamicLight.byName(tuning, value.substring(FEATURE.length() + 1));
            if (p == null) {
                r.stop(true);
            } else {
                r.rule().preset(p);
                r.start();
            }
        } else if (CoreProtocol.EV_SOURCE.equals(name) && r.running()) {
            r.stop(true);                                      // the rule anew from the user's light
            r.start();
        }
    }

    @Override protected void end() {
        DynamicLightRun r = run;
        if (r != null) r.stop(true);
    }

    private List<String> rows(String asset) {
        List<String> rows = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getAssets().open(asset), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) rows.add(l);
        } catch (IOException e) {
            Log.w(TAG, asset + ": " + e + ", the defaults");
        }
        return rows;
    }
}
