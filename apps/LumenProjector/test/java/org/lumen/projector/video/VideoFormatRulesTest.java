// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.projector.video.VideoFormatRules.Badge;
import org.lumen.projector.video.VideoFormatRules.Format;
import org.lumen.projector.video.VideoFormatRules.Model;

/** What the stock shows of a video format, once for each: the tip over the whole screen, the mode of Dolby Vision, the logos of Dolby Audio. */
public final class VideoFormatRulesTest {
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
        @Override public void lookLater() { log.add("look later"); }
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

    @Test void theFeatureListOfTheUnit() {
        assertWithMessage("capacity 63 parsed").that(X50.screens == 63 && X50.dolbyVision && X50.pictureModeVersion == 3).isTrue();
        assertWithMessage("RS 20: no tip bits, Dolby Vision, version 2").that(RS20.screens == 0 && RS20.dolbyVision && RS20.pictureModeVersion == 2).isTrue();
        assertWithMessage("HB: no Dolby Vision").that(!HB.dolbyVision && HB.screens == 0).isTrue();
        assertWithMessage("unreadable file = nothing").that(Model.parse(null).screens == 0 && !Model.parse(null).dolbyVision).isTrue();
        assertWithMessage("support_dolby_vision false").that(!Model.parse("<feature key=\"support_dolby_vision\" value=\"false\"/>").dolbyVision).isTrue();
        assertWithMessage("tip bit of HLG")
                .that(X50.screenTip(Format.HLG) && !Model.parse("<feature key=\"capacity_hdr_screen\" value=\"55\"/>").screenTip(Format.HLG))
                .isTrue();
        assertWithMessage("stock bits")
                .that(Format.HDR10.bit == 1 && Format.IMAX_ENHANCED.bit == 2 && Format.DOLBY_VISION.bit == 4
                && Format.HLG.bit == 8 && Format.HDR10_PLUS.bit == 16 && Format.HDR_VIVID.bit == 32).isTrue();
        assertWithMessage("stock flag name").that(Format.HDR10_PLUS.key()).isEqualTo("curtain_guide_shown_HDR10_PLUS");
        assertWithMessage("tip 10.5 s, badge 3 s").that(VideoFormatRules.TIP_MS == 10_500 && VideoFormatRules.BADGE_MS == 3_000).isTrue();
    }

    /** How it is drawn: VideoCardsTest. */
    @Test void theLogoFitsItsName() {
        assertWithMessage("logo: a short name keeps the stock slot").that(VideoFormatRules.logoWidth(120f, 246f, 64f)).isEqualTo(246);
        assertWithMessage("logo: a long name widens the slot by the round ends").that(VideoFormatRules.logoWidth(200f, 246f, 64f)).isEqualTo(264);
        assertWithMessage("logo: a name exactly at the straight part keeps it").that(VideoFormatRules.logoWidth(182f, 246f, 64f)).isEqualTo(246);
        assertWithMessage("logo: never narrower than its name plus a height").that(VideoFormatRules.logoWidth(400.2f, 246f, 64f)).isEqualTo(465);
    }

    @Test void theTipComesOnceForEachFormat() throws Exception {
        FakeIo io = new FakeIo();
        VideoFormatRules r = new VideoFormatRules();
        assertWithMessage("HLG start: tip").that(run(X50, io, r, 13, "Hdrtype:4")).containsExactly("mark HLG", "tip HLG").inOrder();
        assertWithMessage("HLG again: no tip, only its mark").that(run(X50, io, r, 13, "Hdrtype:4")).containsExactly("dolbyMode", "look later").inOrder();
        assertWithMessage("HDR10+ start: tip").that(run(X50, io, r, 13, "Hdrtype:5")).containsExactly("mark HDR10_PLUS", "tip HDR10_PLUS").inOrder();
        assertWithMessage("HDR Vivid start: tip").that(run(X50, io, r, 13, "Hdrtype:6")).containsExactly("mark HDR_VIVID", "tip HDR_VIVID").inOrder();
        assertWithMessage("IMAX picture mode: tip")
                .that(run(X50, io, r, 5, "picturemode:2")).containsExactly("mark IMAX_ENHANCED", "tip IMAX_ENHANCED").inOrder();
        assertWithMessage("IMAX again: nothing").that(run(X50, io, r, 5, "picturemode:2")).isEmpty();
        assertWithMessage("Hdrtype:1 is no tip (stock: HDR10 comes from a picture mode event)").that(run(X50, io, r, 13, "Hdrtype:1")).containsExactly("dolbyMode", "look later").inOrder();
        io.hdrType = 0;
        assertWithMessage("picture mode with SDR: one read, no tip").that(run(X50, io, r, 5, "picturemode:1")).containsExactly("hdrType").inOrder();
        io.hdrType = 2;
        assertWithMessage("picture mode with Dolby Vision: one read, no HDR10 tip").that(run(X50, io, r, 5, "picturemode:1")).containsExactly("hdrType").inOrder();
        io.hdrType = 1;
        assertWithMessage("picture mode with HDR10: tip").that(run(X50, io, r, 5, "picturemode:1")).containsExactly("hdrType", "mark HDR10", "tip HDR10").inOrder();
        assertWithMessage("HDR10 shown: no read any more").that(run(X50, io, r, 5, "picturemode:3")).isEmpty();
        assertWithMessage("no message: nothing").that(run(X50, io, r, 13, null)).isEmpty();
        assertWithMessage("no message of a picture mode: nothing").that(run(X50, io, r, 5, null)).isEmpty();
        assertWithMessage("unknown picture mode event text: nothing past HDR10").that(run(X50, io, r, 5, "x")).isEmpty();
    }

    /**
     * The stock has only the tip for it, once for good. The mark comes with every start after it, and with every start at all where the stock
     * has no tip, after the mode of Dolby Vision was taken back as for any other format.
     */
    @Test void hdr10PlusHasAMarkOfItsOwn() throws Exception {
        FakeIo io = new FakeIo();
        VideoFormatRules r = new VideoFormatRules();
        assertWithMessage("first film: the tip").that(run(X50, io, r, 13, "Hdrtype:5")).containsExactly("mark HDR10_PLUS", "tip HDR10_PLUS").inOrder();
        assertWithMessage("next film: the mark").that(run(X50, io, r, 13, "Hdrtype:5")).containsExactly("dolbyMode", "badge HDR10_PLUS").inOrder();
        io.dolbyMode = 1;
        assertWithMessage("after Dolby Vision").that(run(X50, io, r, 13, "Hdrtype:5"))
                .containsExactly("dolbyMode", "setDolbyMode 0", "badge off", "badge HDR10_PLUS").inOrder();
        Model ofTheGmpfFamilies = Model.parse(null);
        for (Model m : new Model[] {HB, ofTheGmpfFamilies}) {
            assertWithMessage("no tip: the mark at once").that(run(m, new FakeIo(), new VideoFormatRules(), 13, "Hdrtype:5")).containsExactly("badge HDR10_PLUS");
            for (int other : new int[] {0, 1, 3, 4}) {
                assertWithMessage("not by the word of the event: " + other).that(run(m, new FakeIo(), new VideoFormatRules(), 13, "Hdrtype:" + other)).containsExactly("look later");
            }
            for (int other : new int[] {2, 6}) {
                assertWithMessage("no mark for " + other).that(run(m, new FakeIo(), new VideoFormatRules(), 13, "Hdrtype:" + other)).isEmpty();
            }
            assertWithMessage("another event").that(run(m, new FakeIo(), new VideoFormatRules(), 5, "Hdrtype:5")).isEmpty();
        }
    }

    /** The event can come before HDR10+ or Dolby Vision is recognised, and its number can be wrong. */
    @Test void hdr10AndHlgHaveTheMarkOfWhatIsThereInTheEnd() throws Exception {
        List<String> marks = new ArrayList<>();
        for (int type = -1; type < 8; type++) {
            FakeIo io = new FakeIo();
            io.hdrType = type;
            new VideoFormatRules().settled(io);
            marks.add(type + String.join("", io.log).replace("hdrType", " "));
        }
        assertThat(marks).containsExactly("-1 ", "0 ", "1 badge HDR10", "2 ", "3 ", "4 badge HLG", "5 ", "6 ", "7 ").inOrder();
    }

    /** The tip comes first, the mode with the next start. */
    @Test void dolbyVisionSetsItsModeOnce() throws Exception {
        FakeIo io = new FakeIo();
        VideoFormatRules r = new VideoFormatRules();
        assertWithMessage("first Dolby Vision start: the tip only").that(run(X50, io, r, 13, "Hdrtype:2")).containsExactly("mark DOLBY_VISION", "tip DOLBY_VISION").inOrder();
        assertWithMessage("next start: Dolby mode 1 and the logo").that(run(X50, io, r, 13, "Hdrtype:2")).containsExactly("setDolbyMode 1", "badge DOLBY_VISION").inOrder();
        assertWithMessage("HDR10 after Dolby Vision: mode 0, logo off").that(run(X50, io, r, 13, "Hdrtype:1")).containsExactly("dolbyMode", "setDolbyMode 0", "badge off", "look later").inOrder();
        assertWithMessage("SDR with mode 0: one read only").that(run(X50, io, r, 13, "Hdrtype:0")).containsExactly("dolbyMode", "look later").inOrder();
        assertWithMessage("not an Hdrtype text: nothing").that(run(X50, io, r, 13, "other")).isEmpty();
        FakeIo rs = new FakeIo();
        VideoFormatRules rr = new VideoFormatRules();
        assertWithMessage("RS 20 Dolby Vision: no tip, mode 1 and logo at once")
                .that(run(RS20, rs, rr, 13, "Hdrtype:2")).containsExactly("setDolbyMode 1", "badge DOLBY_VISION").inOrder();
        assertWithMessage("RS 20 HLG: no tip")
                .that(run(RS20, rs, rr, 13, "Hdrtype:4")).containsExactly("dolbyMode", "setDolbyMode 0", "badge off", "look later").inOrder();
        assertWithMessage("RS 20 picture mode event: no HDR read (no tip bits)").that(run(RS20, rs, rr, 5, "picturemode:1")).isEmpty();
        FakeIo hb = new FakeIo();
        VideoFormatRules hr = new VideoFormatRules();
        assertWithMessage("HB Dolby Vision: nothing (no support_dolby_vision)").that(run(HB, hb, hr, 13, "Hdrtype:2").isEmpty() && hb.dolbyMode == 0).isTrue();
        assertWithMessage("HB other HDR type: no Dolby mode").that(run(HB, hb, hr, 13, "Hdrtype:1")).containsExactly("look later");
        Model v0 = Model.parse("<feature key=\"support_dolby_vision\" value=\"true\"/>");
        assertWithMessage("picture mode version 0 (no current model): no automatic Dolby mode")
                .that(run(v0, new FakeIo(), new VideoFormatRules(), 13, "Hdrtype:2")).isEmpty();
        Model noDvBit = Model.parse("<feature key=\"display_picture_mode_version\" value=\"3\"/><feature key=\"support_dolby_vision\" value=\"true\"/>"
                + "<feature key=\"capacity_hdr_screen\" value=\"59\"/>");
        assertWithMessage("capacity without the Dolby bit: Dolby mode at the first start")
                .that(run(noDvBit, new FakeIo(), new VideoFormatRules(), 13, "Hdrtype:2")).containsExactly("setDolbyMode 1", "badge DOLBY_VISION").inOrder();
    }

    /** Of the HDMI player. */
    @Test void theLogosOfDolbyAudio() throws Exception {
        FakeIo au = new FakeIo();
        VideoFormatRules ar = new VideoFormatRules();
        assertWithMessage("AC3: Dolby Audio").that(run(HB, au, ar, 3, "status:5")).containsExactly("badge DOLBY_AUDIO").inOrder();
        assertWithMessage("AC3 again: not twice in a row").that(run(HB, au, ar, 3, "status:5")).isEmpty();
        assertWithMessage("E-AC3: Dolby Audio").that(run(HB, au, ar, 3, "status:6")).containsExactly("badge DOLBY_AUDIO").inOrder();
        assertWithMessage("PCM: no logo").that(run(HB, au, ar, 3, "status:1")).isEmpty();
        assertWithMessage("AC3 after PCM: Dolby Audio again").that(run(HB, au, ar, 3, "status:5")).containsExactly("badge DOLBY_AUDIO").inOrder();
        assertWithMessage("bad status text: no logo").that(run(HB, au, ar, 3, "status:x")).isEmpty();
        assertWithMessage("no status text: no logo").that(run(HB, au, ar, 3, null)).isEmpty();
        au.audioOutput = 0;
        au.soundProcess = 3;
        assertWithMessage("Atmos on the speaker with Dolby sound: Atmos").that(run(HB, au, ar, 12, "x")).containsExactly("audioOutput", "soundProcess", "badge DOLBY_ATMOS").inOrder();
        assertWithMessage("Atmos again: not twice").that(run(HB, au, ar, 12, null)).isEmpty();
        FakeIo ext = new FakeIo();
        ext.audioOutput = 2;
        ext.soundProcess = 3;
        assertWithMessage("Atmos to another output: no logo").that(run(HB, ext, new VideoFormatRules(), 12, null)).containsExactly("audioOutput").inOrder();
        FakeIo snd = new FakeIo();
        snd.soundProcess = 1;
        assertWithMessage("Atmos with another sound process: no logo").that(run(HB, snd, new VideoFormatRules(), 12, null)).containsExactly("audioOutput", "soundProcess").inOrder();
        assertWithMessage("audio events never touch the tip or the Dolby mode")
                .that(run(X50, new FakeIo(), new VideoFormatRules(), 3, "status:5")).containsExactly("badge DOLBY_AUDIO").inOrder();
    }

    /** The others do not even change the thread. */
    @Test void whichEventsAreReadAtAll() {
        assertWithMessage("wants 3 5 12 13 only")
                .that(VideoFormatRules.wants(3) && VideoFormatRules.wants(5) && VideoFormatRules.wants(12)
                && VideoFormatRules.wants(13) && !VideoFormatRules.wants(11) && !VideoFormatRules.wants(18) && !VideoFormatRules.wants(0)).isTrue();
    }
}
