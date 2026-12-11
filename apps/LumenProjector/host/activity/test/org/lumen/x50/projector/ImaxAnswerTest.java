// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

/**
 * IMAX Enhanced on the MT9681 families against a model of the vendor's TV library (X50 1.3.38, Ghidra, imax-1211
 * the design notes): 33(0, 2) on HDR10 content only arms ImaxScene; its thread sends TV event 18 IMAX_LOGO_OFF about 0.7 s
 * later and sets mode 2 only after the answer 124 switchDisplayImax(true) (stock SystemUI IMaxHelper.handleEvent).
 * Leaving IMAX, the thread closes it after 200 ms and restores the asked mode. The trace of every call is the wire
 * golden test/golden/imax_answer_hal.txt.
 */
public final class ImaxAnswerTest {
    private static final Check CHECK = new Check("ImaxAnswerTest");

    static void ok(String what, boolean c) { CHECK.ok(what, c); }

    /** The vendor's TV library as seen by one picture mode pick: reads 34, takes 33, emits event 18, takes 124. */
    static final class Vendor {
        final List<String> log = HalTrace.list();
        int mode;
        int armedReads = -1;       // reads left before the IMAX thread sends event 18 (-1: not armed)
        int closeReads = -1;       // reads left before the IMAX thread restores the asked mode out of IMAX
        int closeAfter = 2;        // the reads the IMAX close takes (200 ms of gm_imax_thread at 150 ms a read)
        int asked = -1;
        boolean hdr10 = true;      // the content: HDR10 (ImaxScene armed by the playing event) or not
        boolean answer = true;     // does the Lumen side answer event 18 (ImaxAnswer via Sequences.imaxEventAnswered)
        int applyReads = -1;       // reads left until mode 2 shows after the answer

        Vendor(int mode) { this.mode = mode; }

        int read() {
            log.add("getPictureMode(0)");
            if (armedReads > 0 && --armedReads == 0) event("IMAX_LOGO_OFF");
            if (applyReads > 0 && --applyReads == 0) mode = Sequences.IMAX_MODE;
            if (closeReads > 0 && --closeReads == 0) mode = asked;
            return mode;
        }

        boolean set(int id) {
            log.add("setPictureMode(0," + id + ")");
            if (id == Sequences.IMAX_MODE) {
                if (hdr10) armedReads = 5;                 // 200 ms + 500 ms of gm_imax_thread at 150 ms a read
                return true;                               // Gmhal_TvCtrl::setPictureMode: handled by ImaxScene
            }
            if (mode == Sequences.IMAX_MODE) { asked = id; closeReads = closeAfter; return true; }
            mode = id;
            return true;
        }

        void event(String msg) {
            log.add("event(18," + msg + ")");
            if (answer && Sequences.imaxEventAnswered(Sequences.TV_EVENT_IMAX, msg)) {
                log.add("switchDisplayImax(true)");
                applyReads = 5;                            // the IMAX cube load and setImaxPictureMode (modelled)
            }
        }

        Hal hal() {
            return (Hal) Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {Hal.class}, (p, m, a) -> {
                switch (m.getName()) {
                    case "pictureMode": return read();
                    case "pictureModeSet": return set((Integer) a[0]);
                    case "pictureModeWritten": log.add("aiPq(" + a[0] + ")"); return null;
                    default: throw new UnsupportedOperationException(m.getName());
                }
            });
        }
    }

    public static void main(String[] args) throws Exception {
        String src = args.length > 0 ? args[0] : ".";
        List<Long> pauses = new ArrayList<>();
        Sequences.Pause rec = pauses::add;

        ok("event 18 IMAX_LOGO_OFF and IMAX_LOGO_ON get stock's switchDisplayImax(true)",
                Sequences.imaxEventAnswered(18, "IMAX_LOGO_OFF") && Sequences.imaxEventAnswered(18, "IMAX_LOGO_ON"));
        ok("IMAX_SWITCH_WINDOW (stock opt-in prompt), other text or other types get no answer",
                !Sequences.imaxEventAnswered(18, "IMAX_SWITCH_WINDOW") && !Sequences.imaxEventAnswered(18, null)
                && !Sequences.imaxEventAnswered(18, "") && !Sequences.imaxEventAnswered(13, "IMAX_LOGO_OFF")
                && !Sequences.imaxEventAnswered(5, "picturemode:2") && !Sequences.imaxEventAnswered(22, "IMAX_LOGO_ON"));

        for (ModelMenu mm : ModelMenu.values()) {
            if (!mm.offered(Sequences.IMAX_MODE)) continue;
            Vendor v = new Vendor(10);
            v.log.add("# " + mm + ": IMAX Enhanced picked on HDR10 content");
            pauses.clear();
            int got = Sequences.pictureModeChoose(v.hal(), mm, Sequences.IMAX_MODE, rec);
            ok(mm + ": IMAX Enhanced on HDR10 reads back 2 (33, event 18, 124, then 2)", got == Sequences.IMAX_MODE
                    && v.log.indexOf("setPictureMode(0,2)") < v.log.indexOf("event(18,IMAX_LOGO_OFF)")
                    && v.log.indexOf("event(18,IMAX_LOGO_OFF)") + 1 == v.log.indexOf("switchDisplayImax(true)"));
            ok(mm + ": the read back waits for the vendor's IMAX thread (modelled: past the 8 reads of other modes, bounded)",
                    pauses.size() > Sequences.PICTURE_READ_TRIES - 1 && pauses.size() < Sequences.IMAX_READ_TRIES);

            int back = mm.pictureModes()[0] != Sequences.IMAX_MODE ? mm.pictureModes()[0] : mm.pictureModes()[1];
            v.log.add("# " + mm + ": back to its first mode " + back + " from IMAX Enhanced");
            pauses.clear();
            got = Sequences.pictureModeChoose(v.hal(), mm, back, rec);
            ok(mm + ": leaving IMAX reads back the asked mode after the vendor's IMAX close", got == back
                    && v.log.lastIndexOf("setPictureMode(0," + back + ")") > v.log.lastIndexOf("switchDisplayImax(true)"));

            Vendor busy = new Vendor(Sequences.IMAX_MODE);
            busy.closeAfter = Sequences.PICTURE_READ_TRIES + 4;
            busy.log.add("# " + mm + ": out of IMAX Enhanced while the vendor's IMAX thread is slow (its close after "
                    + busy.closeAfter + " reads)");
            pauses.clear();
            got = Sequences.pictureModeChoose(busy.hal(), mm, back, rec);
            ok(mm + ": leaving IMAX keeps the IMAX read window too (a slow close past 8 reads still reads back)",
                    got == back && pauses.size() == busy.closeAfter - 1);

            Vendor sdr = new Vendor(10);
            sdr.hdr10 = false;
            sdr.log.add("# " + mm + ": IMAX Enhanced sent without HDR10 content (the menu greys it; the vendor ignores it)");
            got = Sequences.pictureModeChoose(sdr.hal(), mm, Sequences.IMAX_MODE, rec);
            ok(mm + ": without HDR10 the vendor never switches, no event, no 124, a bounded read back",
                    got == 10 && !sdr.log.contains("switchDisplayImax(true)")
                    && sdr.log.stream().filter("getPictureMode(0)"::equals).count() == Sequences.IMAX_READ_TRIES + 1);

            Vendor mute = new Vendor(10);
            mute.answer = false;
            mute.log.add("# " + mm + ": the vendor's event 18 unanswered (Lumen before imax-1211)");
            got = Sequences.pictureModeChoose(mute.hal(), mm, Sequences.IMAX_MODE, rec);
            ok(mm + ": unanswered event 18 leaves the old mode (the 'operation not performed' of BUGS_RU item 6)", got == 10);
        }

        Vendor plain = new Vendor(10);
        plain.log.add("# X50: sport, no IMAX on either side: the 8 reads as before");
        pauses.clear();
        ok("a mode change without IMAX keeps the old read back", Sequences.pictureModeChoose(plain.hal(), ModelMenu.X50, 9, rec) == 9
                && pauses.isEmpty());

        String sink = new String(Files.readAllBytes(Paths.get(src, "src/org/lumen/x50/projector/X50AiPq.java")), StandardCharsets.UTF_8);
        ok("every GmTvManager event reaches ImaxAnswer (the IMAX answer)", sink.contains("ImaxAnswer.onTvEvent(type, msg);"));
        String imax = new String(Files.readAllBytes(Paths.get(src, "src/org/lumen/x50/projector/ImaxAnswer.java")), StandardCharsets.UTF_8);
        ok("ImaxAnswer answers on the HAL thread with 124(true) only for the answered events",
                imax.contains("if (!Sequences.imaxEventAnswered(type, msg))")
                && imax.contains("HalThread.post(\"imax display\", g -> ") && imax.contains("g.imaxDisplayOn()"));
        // the 124 call itself (true only, one sender) is ProjectorTest's: the transport class is the vendor layer's
        CHECK.done();
    }
}
