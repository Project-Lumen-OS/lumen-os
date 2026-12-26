// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

/**
 * The vendor's audio events passed on to the audio HAL, as the stock XgimiServices does on every XGIMI family
 * (XgimiServices.registerAudioEvent, GmAudioManager listener; Z9X V6.15.62, HB G0148 :628-725, X50 v1.2.64 :639-647,
 * RS30 G0155 :647-655):
 * <ul>
 *   <li>event 1 (the vendor's output source changed, value N) -&gt; {@code xgimi_audio_source_change=N};</li>
 *   <li>event 6 (the vendor's EQ changed, value N) -&gt; {@code xgimi_audio_EQ_change=N}.</li>
 * </ul>
 * Both keys are read only by the audio HAL (audio.primary.mt5877 / mt5873 strings) and written only by XgimiService on
 * stock; nothing else in Lumen sends them. Not passed on, each with its reason: event 1's first
 * {@code xgimi_pcm_volume} (owned by xgimi-audio StockVolume, the stock AudioService path), event 5 / 9 RESUME_INIT
 * (stock setAudioDeviceOn = the XGIMI force-use output choice, which Lumen's AOSP audio policy does not take; the
 * output rules re-evaluate on device changes), event 13 (the background volume separation, off by default:
 * isSupportBackGroundAudioSeparation), events 2 / 3 / 4 (logged only on stock). Plain Java (host-tested).
 */
public final class VendorAudioEvents {
    public static final int EVENT_SOURCE_CHANGE = 1;
    public static final int EVENT_EQ_CHANGE = 6;
    public static final String KEY_SOURCE_CHANGE = "xgimi_audio_source_change";
    public static final String KEY_EQ_CHANGE = "xgimi_audio_EQ_change";

    private VendorAudioEvents() {}

    /**
     * The audio HAL key=value for one vendor event, null for an event stock does not pass on. As stock: the value must
     * parse as an int (Integer.parseInt; stock drops an empty value and throws on a bad one, nothing is sent then).
     */
    public static String keyFor(int type, String msg) {
        if (msg == null) return null;
        int n;
        try {
            n = Integer.parseInt(msg);
        } catch (NumberFormatException e) {
            return null;
        }
        if (type == EVENT_SOURCE_CHANGE) return KEY_SOURCE_CHANGE + "=" + n;
        if (type == EVENT_EQ_CHANGE) return KEY_EQ_CHANGE + "=" + n;
        return null;
    }
}
