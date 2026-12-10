// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.PowerManager;

import org.lumen.projector.cec.EarcLink;
import org.lumen.testkit.Check;

import java.util.List;

/**
 * The eARC link of the MT9681 family (X50 Ultra, Ultra Max, the TITANs, RS30, MIRA, AURA) with the stored audio format
 * sent again on every link change, as the Z9X (hidl-gmpf) and the HB (aidl-gmpf) do. Runs the core cec/EarcLink (the
 * LumenProjector.core list), the adapter's Family and AudioPath as the recipe takes them, over a fake vendor (TV 79 and
 * the GmTv event 11 "eARCstate") and host stubs of the Android classes (this folder: stubs/, doubles/), run by the
 * LumenProjector host suite (apps/LumenProjector/host/activity/test/run.sh, its wire golden).
 *
 * Stock X50 1.3.38 (TITAN 1.3.38 carries the same libraries): XRMService com.xgimi.xrmservice.hdmi.SignalChangeReceiver
 * turns event 11 "eARCstate:1|0" (and getEARCStatus() == 3 at its start) into AudioManager.seteARCStatus; mik.ko resets
 * the audio output caps on that change (bIsEArcConnect[Cur,Pre], _MI_AOUT_RestoreArcDefaultOutputDeviceCapability);
 * system/lib64/libxgimiaudiopolicy.so Egn_getDeviceForMedia calls setXgimiPathForDeviceDelay (0x11260) on the media
 * path change that follows, which sends xgimi_audiopath_switch_start and then digital_output_format=<the
 * vendor.xgimi.system.audio.digital_output_format prop> for HDMI ARC (0x40000) and SPDIF (0x80000). Lumen's AOSP audio
 * server sends no format, so EarcLink asks the family: Family.earcFormatAgain -> AudioPath.earcFormatAgain -> the
 * VendorAudio.formatAgain of every path switch -> AudioOutput.resendFormat.
 *   java org.lumen.x50.projector.EarcFormatTest
 */
public final class EarcFormatTest {
    private static final Check CHECK = new Check("EarcFormatTest");
    private static final String SETTING = "lumen_vendor_earc";

    static void ok(String what, boolean c) {
        CHECK.ok(what, c);
    }

    public static void main(String[] a) {
        Context ctx = new Context();
        AudioManager am = new AudioManager();
        PowerManager pm = new PowerManager();
        ctx.services.put(AudioManager.class, am);
        ctx.services.put(PowerManager.class, pm);
        List<String> why = AudioOutput.WHY;

        // the soundbar is on plain ARC when the app starts (TV 79 reads 1), the user chose Passthrough
        AudioOutput.stored = "bypass";
        HalThread.status = 1;
        am.outputs.add(new AudioDeviceInfo(AudioDeviceInfo.TYPE_HDMI_ARC));
        EarcLink.install(ctx);
        Handler.drain();
        ok("start: one TV 79 read, no format (the boot send covers it)", HalThread.LOG.equals(List.of("79")) && why.isEmpty());
        ok("start: plain ARC is no eARC link", !EarcLink.linked() && Integer.valueOf(0).equals(android.provider.Settings.Global.VALUES.get(SETTING)));

        // the soundbar's eARC link comes up: the vendor reset its audio output, the stored format goes again
        EarcLink.onTvEvent(11, "eARCstate:1");
        Handler.drain();
        ok("link up: the stored format again, once", why.equals(List.of("eARC status 1 -> 3")));
        ok("link up: linked, reported as stock seteARCStatus(true)", EarcLink.linked()
                && Integer.valueOf(1).equals(android.provider.Settings.Global.VALUES.get(SETTING)));
        ok("link up: no TV 79 read, no TV 65", HalThread.LOG.equals(List.of("79")));

        // the same state again (the vendor repeats its event): nothing
        EarcLink.onTvEvent(11, "eARCstate:1");
        EarcLink.onTvEvent(5, "picturemode:3");
        Handler.drain();
        ok("same link again, other events: no format", why.size() == 1);

        // the link ends while the framework removed the ARC output: back to ARC needs the format too
        am.outputs.clear();
        EarcLink.onTvEvent(11, "eARCstate:0");
        Handler.drain();
        ok("link down: the stored format again", why.equals(List.of("eARC status 1 -> 3", "eARC status 3 -> 0")));
        ok("link down: reported as stock seteARCStatus(false)", !EarcLink.linked()
                && Integer.valueOf(0).equals(android.provider.Settings.Global.VALUES.get(SETTING)));

        // the link comes up again with nothing listed: EarcLink connects the plain HDMI ARC output (stock AudioService)
        EarcLink.onTvEvent(11, "eARCstate:1");
        Handler.drain();
        ok("link up again: the format again and the HDMI ARC output connected", why.size() == 3
                && "eARC status 0 -> 3".equals(why.get(2)) && am.wired.equals(List.of(AudioDeviceInfo.TYPE_HDMI_ARC + "=1")));
        ok("every resend sends the stored choice (Passthrough = bypass)",
                AudioRules.formatParameter("bypass").equals("digital_output_format=bypass"));
        CHECK.done();
    }
}
