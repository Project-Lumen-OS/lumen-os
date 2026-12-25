// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

/**
 * SoundbarMode: CEC System Audio and CEC volume control for a sound output choice (an {@link OutputDevice} kind), one rule on
 * every projector. Plain Java; {@link SoundbarLink} runs it.
 *
 * System Audio: the soundbar and Auto on, every other choice unchanged. CEC volume control: off for an output of the
 * projector itself, the switch of the HDMI-CEC page for the soundbar and Auto. Nothing is sent without CEC on, that switch on
 * and an audio system known.
 *
 * Speaker leaves System Audio and ARC alone, as stock (GimiAudioService.setAudioDeviceOn only sets FOR_MEDIA; no app of
 * the stock image calls setSystemAudioMode). Lumen once turned System Audio off for Speaker, which ends ARC; the soundbar or
 * Auto chosen later initiated ARC again while media played, and the LG SK8 stayed silent until the stream restarted (HB rig
 * 2026-11-15). The volume keys that once reached the soundbar while Speaker was chosen (hb-t12) stay local through CEC
 * volume control off, which needs no System Audio change.
 *
 * The soundbar choice always asks (HB rig 2026-11-14, LG SK8 on ARC: no ARC sound after the soundbar was chosen again, back
 * only after a reboot). An LG soundbar switched to its Bluetooth input leaves ARC and comes back only on a &lt;System Audio
 * Mode Request&gt; from the TV: SK8 18:41:53 &lt;Set System Audio Mode&gt; off and &lt;Terminate ARC&gt; on its BT key,
 * 18:45:58 back on our request; SQ80R on the X50 rig 23:17:22 off on its BT input, 23:17:51 back on a request. The
 * framework's System Audio flag is only what the soundbar broadcast last, not the input it listens to.
 * HdmiTvClient.setSystemAudioMode always starts SystemAudioActionFromTv, which sends the request whatever the flag says
 * (Lumen HB 1.0.10-beta14 and stock G0130 services.jar), the soundbar answers &lt;Set System Audio Mode&gt; on and ARC is
 * initiated again when it is down.
 */
final class SoundbarMode {
    private SoundbarMode() {}

    /**
     * The soundbar may be what plays: System Audio on, and CEC volume control as the switch of the HDMI-CEC page says. Every
     * other choice leaves System Audio as it is and turns CEC volume control off, the optical jack too (stock's force use 17 is
     * FOR_MEDIA only).
     */
    static boolean soundbar(String kind) {
        return OutputDevice.ARC.equals(kind) || OutputDevice.AUTO.equals(kind);
    }

    /**
     * The user chose {@code kind}: ask for System Audio now. When it is off, and for the soundbar also while it is on: the
     * request brings the soundbar back to its TV input.
     */
    static boolean requestOnChoice(String kind, boolean cecOn, boolean switchOn, boolean avrKnown, boolean modeOn) {
        return soundbar(kind) && cecOn && switchOn && avrKnown && (!modeOn || OutputDevice.ARC.equals(kind));
    }
}
