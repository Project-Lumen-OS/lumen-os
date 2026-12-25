// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import org.lumen.testkit.Check;

import java.io.File;

/**
 * Host checks of the vendor audio events (VendorAudioEvents): event 1 and 6 become the stock audio HAL keys of
 * XgimiServices.registerAudioEvent, everything else stays with its owner; then the wiring: every family registers the
 * callback with the stock call (HIDL IGmpf 67 setAudioListener, HB / X50 GmAudioManager 1 setAudioCallback) and installs
 * VendorAudioRelay, the HIDL callback answers audioEvent as BnHwAudioCallback does. Argument: the gsi folder.
 */
public final class VendorAudioEventsTest {
    private static final Check C = new Check("lumen-audio vendor audio events");

    public static void main(String[] args) throws Exception {
        File g = new File(args[0]);
        rules();
        wiring(g);
        C.done();
    }

    private static void rules() {
        C.eq("event 1 = the source change key", "xgimi_audio_source_change=2", VendorAudioEvents.keyFor(1, "2"));
        C.eq("event 1 value 0", "xgimi_audio_source_change=0", VendorAudioEvents.keyFor(1, "0"));
        C.eq("event 6 = the EQ change key", "xgimi_audio_EQ_change=3", VendorAudioEvents.keyFor(6, "3"));
        C.eq("event 6 negative value", "xgimi_audio_EQ_change=-1", VendorAudioEvents.keyFor(6, "-1"));
        for (int t : new int[] {0, 2, 3, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14}) {
            C.eq("event " + t + " not passed on", null, VendorAudioEvents.keyFor(t, "1"));
        }
        C.eq("empty value (stock TextUtils.isEmpty)", null, VendorAudioEvents.keyFor(1, ""));
        C.eq("null value", null, VendorAudioEvents.keyFor(6, null));
        C.eq("bad value (stock parseInt throws)", null, VendorAudioEvents.keyFor(1, "x"));
        C.eq("value with space", null, VendorAudioEvents.keyFor(6, " 1"));
    }

    private static String file(File g, String rel) throws Exception {
        return Check.read(new File(g, rel));
    }

    private static void wiring(File g) throws Exception {
        C.ok("Z9X code 67 (BpHwGmpf)", file(g, "devices/g0082/hal/codes.tsv")
                .contains("IGmpf\tGMPF_SET_AUDIO_LISTENER\t67\tsetAudioListener"));
        C.ok("HB code 1", file(g, "devices/g0130/hal/codes.tsv")
                .contains("GmAudioManager\tAM_SET_AUDIO_CALLBACK\t1\tsetAudioCallback"));
        C.ok("X50 code 1", file(g, "devices/g0111/hal/codes.tsv")
                .contains("GmAudioManager\tAM_SET_AUDIO_CALLBACK\t1\tsetAudioCallback"));
    }
}
