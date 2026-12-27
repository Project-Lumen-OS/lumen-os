// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiTvClient;
import android.os.Handler;
import android.util.Log;

import org.lumen.hdmiports.CecBus;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * SoundbarLink: the one runner of {@link SoundbarMode}. HDMI-CEC follows the chosen output:
 * <ul>
 *   <li>System Audio is asked for when the user chooses the soundbar or Auto, so a soundbar that listens to another input comes
 *       back. The persistent setting (the soundbar switch of the HDMI-CEC page) stays the user's.</li>
 *   <li>CEC volume control follows the choice: with it on AudioService sends the volume keys over CEC to the soundbar
 *       although the speaker plays (AudioService.adjustStreamVolume). It is applied on a choice, once
 *       {@link #START_CHECK_MS} after the start, and when anybody changes it. Not at SCREEN_ON and not when an ARC output
 *       appears: those calls landed in the wake window where the framework initiates ARC again (a user's report, inside
 *       the 5 s CEC stall), and found nothing that the listener had not seen.</li>
 * </ul>
 * A Lumen addition over stock, which never touches either. Framework calls only, on the thread of {@link SoundOutput}. Log
 * tag LumenSoundbar.
 */
final class SoundbarLink {
    private static final String TAG = "LumenSoundbar";
    static final long START_CHECK_MS = 10_000L;
    private final Context app;
    private final Handler h;
    private final Supplier<String> chosen;

    SoundbarLink(Context app, Handler h, Supplier<String> chosen) {
        this.app = app;
        this.h = h;
        this.chosen = chosen;
    }

    void start() {
        h.post(() -> run("listener", m -> m.addHdmiCecVolumeControlFeatureListener(h::post, v -> volume(chosen.get(), "volume control " + v))));
        h.postDelayed(() -> volume(chosen.get(), "start"), START_CHECK_MS);
    }

    /** The user chose {@code kind}. */
    void chosen(String kind) {
        volume(kind, "choice");
        run("choice " + kind, m -> {
            boolean cecOn = m.getHdmiCecEnabled() == HdmiControlManager.HDMI_CEC_CONTROL_ENABLED;
            boolean switchOn = switchOn(m), known = CecBus.audioSystem(app) != null, modeOn = m.getSystemAudioMode();
            if (!SoundbarMode.requestOnChoice(kind, cecOn, switchOn, known, modeOn)) {
                Log.i(TAG, "choice " + kind + ": system audio stays " + (modeOn ? "on" : "off") + " (cec " + cecOn + ", switch "
                        + switchOn + ", audio system " + known + ")");
                return;
            }
            HdmiTvClient tv = m.getTvClient();
            if (tv == null) return;
            Log.i(TAG, "choice " + kind + ": system audio on" + (modeOn ? " (asked again: the soundbar may listen to another input)" : ""));
            tv.setSystemAudioMode(true, r -> Log.i(TAG, "system audio on -> " + r));
        });
    }

    private void volume(String kind, String why) {
        run(why, m -> {
            boolean on = SoundbarMode.soundbar(kind) && switchOn(m);
            int want = on ? HdmiControlManager.VOLUME_CONTROL_ENABLED : HdmiControlManager.VOLUME_CONTROL_DISABLED;
            int now = m.getHdmiCecVolumeControlEnabled();
            if (now == want || now != HdmiControlManager.VOLUME_CONTROL_ENABLED && now != HdmiControlManager.VOLUME_CONTROL_DISABLED) return;
            Log.i(TAG, why + ": " + kind + " chosen, CEC volume control -> " + (on ? "on" : "off"));
            m.setHdmiCecVolumeControlEnabled(want);
        });
    }

    /** The soundbar switch of the HDMI-CEC page. */
    private static boolean switchOn(HdmiControlManager m) {
        return m.getSystemAudioControl() == HdmiControlManager.SYSTEM_AUDIO_CONTROL_ENABLED;
    }

    /** No CEC service, or one that throws: the output choice goes on without it. */
    private void run(String why, Consumer<HdmiControlManager> c) {
        try {
            HdmiControlManager m = CecBus.service(app);
            if (m != null) c.accept(m);
        } catch (Throwable t) {
            Log.w(TAG, why + ": " + t);
        }
    }
}
