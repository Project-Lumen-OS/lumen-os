// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.lumen.projector.video.VideoFormatRules.Badge;
import org.lumen.projector.video.VideoFormatRules.Format;
import org.lumen.projector.video.VideoFormatRules.Model;

/**
 * The stock video format rules (VideoFormatRules): the screen tip once per format (stock VideoCurtainGuideHelper), the
 * Dolby Vision start (stock DolbyHelper, picture mode version not 0), the Dolby audio logos of the stock HDMI player
 * (InputActivity.updateAudioInfo) and the order of the stock chain (VideoHorizonUI: the tip first, an event it took goes
 * no further). Run: sh test/video/run.sh (from apps/LumenProjector/core).
 */
public final class VideoFormatRulesTest {
    private static int failed;
    private static int passed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    /** The reads and actions, recorded in order; the HAL answers are fields. */
    static final class FakeIo implements VideoFormatRules.Io {
        final List<String> log = new ArrayList<>();
        final Set<Format> shown = EnumSet.noneOf(Format.class);
        int hdrType;
        int dolbyMode;
        int audioOutput;
        int soundProcess;

        @Override public boolean shown(Format f) { return shown.contains(f); }
        @Override public void markShown(Format f) { shown.add(f); log.add("mark " + f); }
        @Override public void showTip(Format f) { log.add("tip " + f); }
        @Override public int hdrType() { log.add("hdrType"); return hdrType; }
        @Override public int dolbyDefaultMode() { log.add("dolbyMode"); return dolbyMode; }
        @Override public void setDolbyDefaultMode(int m) { log.add("setDolbyMode " + m); dolbyMode = m; }
        @Override public int audioOutput() { log.add("audioOutput"); return audioOutput; }
        @Override public int soundProcessType() { log.add("soundProcess"); return soundProcess; }
        @Override public void showBadge(Badge b) { log.add("badge " + b); }
        @Override public void hideBadge() { log.add("badge off"); }
    }

    private static final Model X50 = Model.parse(
            "<feature key=\"display_picture_mode_version\" value=\"3\" />\n"
            + "<feature key=\"support_dolby_vision\" value=\"true\" />\n"
            + "<feature key=\"capacity_hdr_screen\" value=\"63\"/>");
    /** RS 20 G0067: Dolby Vision, picture mode version 2, no screen tip (its system UI has no tip class). */
    private static final Model RS20 = Model.parse(
            "<feature key=\"display_picture_mode_version\" value=\"2\"/><feature key=\"support_dolby_vision\" value=\"true\"/>");
    /** Z9X HB G0130: no support_dolby_vision key. */
    private static final Model HB = Model.parse("<feature key=\"display_picture_mode_version\" value=\"3\"/>");

    private static List<String> run(Model m, FakeIo io, VideoFormatRules r, int type, String msg) throws Exception {
        io.log.clear();
        r.onEvent(m, type, msg, io);
        return new ArrayList<>(io.log);
    }

    private static List<String> l(String... s) { return Arrays.asList(s); }

    public static void main(String[] a) throws Exception {
        // ---- the model facts
        ok("capacity 63 parsed", X50.screens == 63 && X50.dolbyVision && X50.pictureModeVersion == 3);
        ok("RS 20: no tip bits, Dolby Vision, version 2", RS20.screens == 0 && RS20.dolbyVision && RS20.pictureModeVersion == 2);
        ok("HB: no Dolby Vision", !HB.dolbyVision && HB.screens == 0);
        ok("unreadable file = nothing", Model.parse(null).screens == 0 && !Model.parse(null).dolbyVision);
        ok("support_dolby_vision false", !Model.parse("<feature key=\"support_dolby_vision\" value=\"false\"/>").dolbyVision);
        ok("tip bit of HLG", X50.screenTip(Format.HLG) && !Model.parse("<feature key=\"capacity_hdr_screen\" value=\"55\"/>").screenTip(Format.HLG));
        ok("stock bits", Format.HDR10.bit == 1 && Format.IMAX_ENHANCED.bit == 2 && Format.DOLBY_VISION.bit == 4
                && Format.HLG.bit == 8 && Format.HDR10_PLUS.bit == 16 && Format.HDR_VIVID.bit == 32);
        ok("stock flag name", Format.HDR10_PLUS.key().equals("curtain_guide_shown_HDR10_PLUS"));
        ok("tip 10.5 s, badge 3 s", VideoFormatRules.TIP_MS == 10_500 && VideoFormatRules.BADGE_MS == 3_000);
        // ---- the logo slot fits its name (TITAN beta25, X50 Ultra beta34: "Dolby Vision" over the capsule's border)
        ok("logo: a short name keeps the stock slot", VideoFormatRules.logoWidth(120f, 246f, 64f) == 246);
        ok("logo: a long name widens the slot by the round ends", VideoFormatRules.logoWidth(200f, 246f, 64f) == 264);
        ok("logo: a name exactly at the straight part keeps it", VideoFormatRules.logoWidth(182f, 246f, 64f) == 246);
        ok("logo: never narrower than its name plus a height", VideoFormatRules.logoWidth(400.2f, 246f, 64f) == 465);

        // ---- the screen tip: once per format, set when it shows
        FakeIo io = new FakeIo();
        VideoFormatRules r = new VideoFormatRules();
        ok("HLG start: tip", run(X50, io, r, 13, "Hdrtype:4").equals(l("mark HLG", "tip HLG")));
        ok("HLG again: no tip, nothing else either (no Dolby Vision)", run(X50, io, r, 13, "Hdrtype:4").equals(l("dolbyMode")));
        ok("HDR10+ start: tip", run(X50, io, r, 13, "Hdrtype:5").equals(l("mark HDR10_PLUS", "tip HDR10_PLUS")));
        ok("HDR Vivid start: tip", run(X50, io, r, 13, "Hdrtype:6").equals(l("mark HDR_VIVID", "tip HDR_VIVID")));
        ok("IMAX picture mode: tip", run(X50, io, r, 5, "picturemode:2").equals(l("mark IMAX_ENHANCED", "tip IMAX_ENHANCED")));
        ok("IMAX again: nothing", run(X50, io, r, 5, "picturemode:2").isEmpty());
        ok("Hdrtype:1 is no tip (stock: HDR10 comes from a picture mode event)", run(X50, io, r, 13, "Hdrtype:1").equals(l("dolbyMode")));
        io.hdrType = 0;
        ok("picture mode with SDR: one read, no tip", run(X50, io, r, 5, "picturemode:1").equals(l("hdrType")));
        io.hdrType = 2;
        ok("picture mode with Dolby Vision: one read, no HDR10 tip", run(X50, io, r, 5, "picturemode:1").equals(l("hdrType")));
        io.hdrType = 1;
        ok("picture mode with HDR10: tip", run(X50, io, r, 5, "picturemode:1").equals(l("hdrType", "mark HDR10", "tip HDR10")));
        ok("HDR10 shown: no read any more", run(X50, io, r, 5, "picturemode:3").isEmpty());
        ok("no message: nothing", run(X50, io, r, 13, null).isEmpty() && run(X50, io, r, 5, null).isEmpty());
        ok("unknown picture mode event text: nothing past HDR10", run(X50, io, r, 5, "x").isEmpty());

        // ---- Dolby Vision: the tip first, the Dolby mode on the next start (stock chain order)
        ok("first Dolby Vision start: the tip only", run(X50, io, r, 13, "Hdrtype:2").equals(l("mark DOLBY_VISION", "tip DOLBY_VISION")));
        ok("next start: Dolby mode 1 and the logo", run(X50, io, r, 13, "Hdrtype:2").equals(l("setDolbyMode 1", "badge DOLBY_VISION")));
        ok("HDR10 after Dolby Vision: mode 0, logo off", run(X50, io, r, 13, "Hdrtype:1").equals(l("dolbyMode", "setDolbyMode 0", "badge off")));
        ok("SDR with mode 0: one read only", run(X50, io, r, 13, "Hdrtype:0").equals(l("dolbyMode")));
        ok("not an Hdrtype text: nothing", run(X50, io, r, 13, "other").isEmpty());

        FakeIo rs = new FakeIo();
        VideoFormatRules rr = new VideoFormatRules();
        ok("RS 20 Dolby Vision: no tip, mode 1 and logo at once", run(RS20, rs, rr, 13, "Hdrtype:2").equals(l("setDolbyMode 1", "badge DOLBY_VISION")));
        ok("RS 20 HLG: no tip", run(RS20, rs, rr, 13, "Hdrtype:4").equals(l("dolbyMode", "setDolbyMode 0", "badge off")));
        ok("RS 20 picture mode event: no HDR read (no tip bits)", run(RS20, rs, rr, 5, "picturemode:1").isEmpty());
        FakeIo hb = new FakeIo();
        VideoFormatRules hr = new VideoFormatRules();
        ok("HB Dolby Vision: nothing (no support_dolby_vision)", run(HB, hb, hr, 13, "Hdrtype:2").isEmpty() && hb.dolbyMode == 0);
        ok("HB other HDR type: nothing", run(HB, hb, hr, 13, "Hdrtype:1").isEmpty());
        Model v0 = Model.parse("<feature key=\"support_dolby_vision\" value=\"true\"/>");
        ok("picture mode version 0 (no current model): no automatic Dolby mode", run(v0, new FakeIo(), new VideoFormatRules(), 13, "Hdrtype:2").isEmpty());
        Model noDvBit = Model.parse("<feature key=\"display_picture_mode_version\" value=\"3\"/><feature key=\"support_dolby_vision\" value=\"true\"/>"
                + "<feature key=\"capacity_hdr_screen\" value=\"59\"/>");
        ok("capacity without the Dolby bit: Dolby mode at the first start", run(noDvBit, new FakeIo(), new VideoFormatRules(), 13, "Hdrtype:2")
                .equals(l("setDolbyMode 1", "badge DOLBY_VISION")));

        // ---- the Dolby audio logos of the HDMI player
        FakeIo au = new FakeIo();
        VideoFormatRules ar = new VideoFormatRules();
        ok("AC3: Dolby Audio", run(HB, au, ar, 3, "status:5").equals(l("badge DOLBY_AUDIO")));
        ok("AC3 again: not twice in a row", run(HB, au, ar, 3, "status:5").isEmpty());
        ok("E-AC3: Dolby Audio", run(HB, au, ar, 3, "status:6").equals(l("badge DOLBY_AUDIO")));
        ok("PCM: no logo", run(HB, au, ar, 3, "status:1").isEmpty());
        ok("AC3 after PCM: Dolby Audio again", run(HB, au, ar, 3, "status:5").equals(l("badge DOLBY_AUDIO")));
        ok("bad status text: no logo", run(HB, au, ar, 3, "status:x").isEmpty() && run(HB, au, ar, 3, null).isEmpty());
        au.audioOutput = 0;
        au.soundProcess = 3;
        ok("Atmos on the speaker with Dolby sound: Atmos", run(HB, au, ar, 12, "x").equals(l("audioOutput", "soundProcess", "badge DOLBY_ATMOS")));
        ok("Atmos again: not twice", run(HB, au, ar, 12, null).isEmpty());
        FakeIo ext = new FakeIo();
        ext.audioOutput = 2;
        ext.soundProcess = 3;
        ok("Atmos to another output: no logo", run(HB, ext, new VideoFormatRules(), 12, null).equals(l("audioOutput")));
        FakeIo snd = new FakeIo();
        snd.soundProcess = 1;
        ok("Atmos with another sound process: no logo", run(HB, snd, new VideoFormatRules(), 12, null).equals(l("audioOutput", "soundProcess")));
        ok("audio events never touch the tip or the Dolby mode", run(X50, new FakeIo(), new VideoFormatRules(), 3, "status:5").equals(l("badge DOLBY_AUDIO")));

        // ---- which events the rules read at all (the rest is dropped before any thread hop)
        ok("wants 3 5 12 13 only", VideoFormatRules.wants(3) && VideoFormatRules.wants(5) && VideoFormatRules.wants(12)
                && VideoFormatRules.wants(13) && !VideoFormatRules.wants(11) && !VideoFormatRules.wants(18) && !VideoFormatRules.wants(0));

        System.out.println("VideoFormatRulesTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
