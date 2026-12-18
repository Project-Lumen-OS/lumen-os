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
        // the gmpf families' module list (ONE_PROJECTOR step 5: App asks Family.startModules, they run GmpfModules)
        String core = file(g, "vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfModules.java");
        C.ok("gmpf modules install the relay", core.contains("org.lumen.audio.VendorAudioRelay.install(app);"));
        C.ok("gmpf modules register on every HAL connection",
                core.contains("g.setAudioListener(org.lumen.audio.VendorAudioRelay::onAudioEvent);")
                        && core.contains("if (!g.hasAudioListener()) return;"));
        String x50 = file(g, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java");
        C.ok("X50 app installs the relay", x50.contains("org.lumen.audio.VendorAudioRelay.install(this);"));
        String xa = file(g, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50AiPq.java");
        C.eq("X50 registers at start and on a new vendor binder", 2, Check.countCode(xa, "audioCallback(g);"));
        C.ok("X50 registration goes to the relay", xa.contains("g.audioCallbackSet(org.lumen.audio.VendorAudioRelay::onAudioEvent)"));
        String gm = file(g, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Gmpf.java");
        C.ok("X50 stock interface name", gm.contains("AUDIO_CALLBACK = \"xgimi.hardware.gmpf.IAudioCallback\""));
        String base = file(g, "vendors/xgimi/modules/lumen-gmpf/src/org/lumen/projector/hal/GmpfBase.java");
        C.ok("gmpf families: the AIDL op before the HIDL one",
                base.contains("key(has(SET_AUDIO_CALLBACK) ? SET_AUDIO_CALLBACK : SET_AUDIO_LISTENER)"));
        C.ok("HB maps the op", file(g, "vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/hal/HbCodes.java")
                .contains(".put(SET_AUDIO_CALLBACK, GmpfCall.SET_AUDIO_CALLBACK)"));
        for (String z : new String[] {"vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/hal/OpCodes.java",
                "vendors/xgimi/hal-tables/gmpf-hidl-312/hal/app/src/org/lumen/projector/hal/OpCodes.java",
                "vendors/xgimi/hal-tables/gmpf-hidl-330/hal/app/src/org/lumen/projector/hal/OpCodes.java",
                "vendors/xgimi/hal-tables/gmpf-hidl-352/hal/app/src/org/lumen/projector/hal/OpCodes.java"}) {
            C.ok(z + " maps IGmpf 67", file(g, z).contains(".put(SET_AUDIO_LISTENER, HalCodes.GMPF_SET_AUDIO_LISTENER)"));
        }
        C.ok("Z9X code 67 (BpHwGmpf)", file(g, "devices/g0082/hal/codes.tsv")
                .contains("IGmpf\tGMPF_SET_AUDIO_LISTENER\t67\tsetAudioListener"));
        C.ok("HB code 1", file(g, "devices/g0130/hal/codes.tsv")
                .contains("GmAudioManager\tAM_SET_AUDIO_CALLBACK\t1\tsetAudioCallback"));
        C.ok("X50 code 1", file(g, "devices/g0111/hal/codes.tsv")
                .contains("GmAudioManager\tAM_SET_AUDIO_CALLBACK\t1\tsetAudioCallback"));
        String hw = file(g, "vendors/xgimi/hal/hidl/src/org/lumen/projector/hal/HidlWire.java");
        C.ok("HIDL registration: pid then the callback", hw.contains("q.writeInt32(Process.myPid());\n        q.writeStrongBinder(HidlAudioCallback.get());"));
        String cb = file(g, "vendors/xgimi/hal/hidl/src/org/lumen/projector/hal/HidlAudioCallback.java");
        C.ok("HIDL callback descriptor", cb.contains("DESCRIPTOR = \"xgimi.hardware.gmpf@1.0::IAudioCallback\""));
        C.ok("HIDL callback hash of the stock library",
                cb.contains("4506973a2c3e3232cfdf9f398a16a5f1dae3fdbb94706f2f7e33a33c1f95a448"));
        C.ok("HIDL audioEvent: int32 then string", cb.contains("type = req.readInt32();\n            msg = req.readString();"));
        C.ok("HIDL audioEvent reply before the sink",
                cb.indexOf("reply.send();") > 0 && cb.indexOf("reply.send();") < cb.indexOf("s.onAudioEvent(type, msg);"));
        String relay = file(g, "apps/core/lumen-audio/src/org/lumen/audio/VendorAudioRelay.java");
        C.ok("relay sends through the audio HAL", relay.contains("am.setParameters(kv);"));
        C.ok("relay posts off the binder thread", relay.contains("lane.post(() -> {"));
    }
}
