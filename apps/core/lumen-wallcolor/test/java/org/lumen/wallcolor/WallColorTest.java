// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.wallcolor;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The wall colour adaptation: the vendor's messages, the flow of the stock and the order of its calls, the pattern, the data of a model, the log. */
final class WallColorTest {
    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(String.valueOf(got)).isEqualTo(String.valueOf(want));
    }

    private static void near(String what, double want, double got) {
        assertWithMessage(what).that(got).isWithin(0.011).of(want);
    }

    /** Records every view and HAL call in order; the HAL answers with the next scripted value (true by default). */
    static final class Rec implements WallColorView, WallColorHal, WallColorFlow.Delay {
        final List<String> log = new ArrayList<>();
        final List<Boolean> answers = new ArrayList<>();
        final List<Runnable> later = new ArrayList<>();
        @Override public void call(WallColorStep c, Done d) { log.add("hal " + c); d.done(answers.isEmpty() || answers.remove(0)); }
        @Override public void post(Runnable r, long ms) { log.add("later " + ms); later.add(r); }
        @Override public void closeSystemDialogs() { log.add("closeDialogs"); }
        @Override public void showIntro() { log.add("intro"); }
        @Override public void hideIntro() { log.add("-intro"); }
        @Override public void showWaiting() { log.add("waiting"); }
        @Override public void hideWaiting() { log.add("-waiting"); }
        @Override public void showPattern(float a) { log.add("pattern " + a); }
        @Override public void patternAlpha(float a) { log.add("alpha " + a); }
        @Override public void closePattern(boolean fade) { log.add("-pattern " + (fade ? "fade" : "now")); }
        @Override public void showResult() { log.add("result"); }
        @Override public void hideResult() { log.add("-result"); }
        @Override public void showSaveAsk() { log.add("ask"); }
        @Override public void hideSaveAsk() { log.add("-ask"); }
        @Override public void toast(WallColorMessage m) { log.add("toast " + m); }
        /** The way back into the menu, as the flow gets it. */
        void menu() { log.add("menu"); }
        String take() { String s = String.join(", ", log); log.clear(); return s; }
    }

    private static WallColorEvent ev(String json) { return WallColorEvent.parse(json); }

    // the vendor's own formats (libxgimi AC_Process strings), filled as the vendor prints them
    static final String SHOW = "{\"cmd\":\"show\",\"x\":0,\"y\":0,\"w\":1920,\"h\":1080,\"trans\":100,\"points\":[]}";
    static final String SHOW_HALF = "{\"cmd\":\"show\",\"x\":0,\"y\":0,\"w\":1920,\"h\":1080,\"trans\":50,\"points\":[]}";
    static final String SHOW_PTS = "{\"cmd\":\"show_detect\",\"x\":10,\"y\":20,\"w\":1800,\"h\":1000,\"trans\":140,\"points\":[[10,20],[1810,20],[10,1020],[1810,1020]]}";
    static final String CLOSE = "{\"cmd\":\"close\"}";
    static final String OK0 = "{\"cmd\":\"result\",\"status\":true,\"code\":0}";
    static final String OK1 = "{\"cmd\":\"result\",\"status\":true,\"code\":1}";
    static final String OK100 = "{\"cmd\":\"result\",\"status\":true,\"code\":100}";

    static String fail(int code) { return "{\"cmd\":\"result\",\"status\":false,\"code\":" + code + "}"; }

    @Test void theMessagesOfTheVendor() {
        WallColorEvent e = ev(SHOW);
        eq("show cmd", "show", e.cmd); near("show alpha", 1.0, e.alpha()); eq("show points", false, e.points);
        e = ev(SHOW_PTS);
        eq("detect cmd", "show_detect", e.cmd); near("trans clamped", 1.0, e.alpha()); eq("detect points", true, e.points);
        eq("half", "0.5", ev(SHOW_HALF).alpha());
        eq("close", "close", ev(CLOSE).cmd);
        e = ev(OK0); eq("ok status", true, e.status); eq("ok code", 0, e.code);
        e = ev(fail(3)); eq("fail status", false, e.status); eq("fail code", 3, e.code);
        eq("spaces", 4, ev("{ \"cmd\" : \"result\" , \"status\" : false , \"code\" : 4 }").code);
        eq("no cmd", null, ev("{\"status\":true}"));
        eq("garbage", null, ev("not json"));
        eq("null", null, ev(null));
        near("negative trans", 0.0, ev("{\"cmd\":\"show\",\"trans\":-5}").alpha());
    }

    @Test void theFlowOfTheStock() {
        Rec r = new Rec();
        WallColorFlow f = new WallColorFlow(r, r, r);
        f.open(r::menu); eq("open", "intro", r.take());
        f.start(); eq("start order", "-intro, waiting, hal AE_OFF, later 3000, hal START", r.take());
        f.onEvent(ev(SHOW)); eq("show", "-waiting, closeDialogs, pattern 1.0", r.take());
        r.later.remove(0).run(); eq("the vendor was heard in time", "", r.take());
        f.onEvent(ev(SHOW_HALF)); eq("show again", "closeDialogs, alpha 0.5", r.take());
        f.onEvent(ev(CLOSE)); eq("close", "-pattern fade", r.take());
        f.onEvent(ev(CLOSE)); eq("close twice", "", r.take());
        f.onEvent(ev(OK0)); eq("result", "closeDialogs, result", r.take());
        f.focusMatched(); f.focusOriginal(); f.focusMatched();
        eq("focus applies", "hal USE_MATCHED, hal USE_ORIGINAL, hal USE_MATCHED", r.take());
        f.choose(); eq("ok closes", "-result", r.take());
        f.focusOriginal(); eq("no bar no call", "", r.take());
        f.onEvent(ev(OK0)); r.take();
        f.backOnResult(); eq("back asks", "ask", r.take());
        f.backOnResult(); eq("ask once", "", r.take());
        f.backOnSaveAsk(); eq("back on ask", "-ask", r.take());
        f.backOnResult(); f.save(false); eq("save original", "ask, -ask, -result, hal USE_ORIGINAL", r.take());
        f.onEvent(ev(OK0)); f.backOnResult(); r.take();
        f.save(true); eq("save matched", "-ask, -result, hal USE_MATCHED", r.take());
        f.onEvent(ev(OK0)); r.take(); f.home(); eq("home keeps matched", "-result, hal USE_MATCHED", r.take());
        f.home(); eq("home idle", "", r.take());
        // close while the bar is up waits 100 ms (stock)
        f.onEvent(ev(SHOW)); f.onEvent(ev(OK0)); r.take();
        f.onEvent(ev(CLOSE)); eq("close after result", "later 100", r.take());
        r.later.remove(0).run(); eq("delayed close", "-pattern fade", r.take());
        f.choose(); r.take();
        // screen off / on: everything closes, an open question keeps the matched colour, no bar while off
        f.onEvent(ev(SHOW)); f.onEvent(ev(OK0)); f.backOnResult(); r.take();
        f.screenOff(); eq("screen off", "-pattern now, -ask, -result, hal USE_MATCHED", r.take());
        f.onEvent(ev(OK0)); eq("no bar while off", "closeDialogs", r.take());
        f.screenOn(); eq("screen on idle", "", r.take());
    }

    @Test void aFailureHasTheTextOfTheStockForItsCode() {
        Rec r = new Rec();
        WallColorFlow f = new WallColorFlow(r, r, r);
        int[] codes = {1, 2, 3, 4, 5, 6, 7, 8, 12, 9, 0, 55};
        String[] want = {"CAMERA", "START_FAILED", "DISTANCE", "LIGHT_CHANGED", "CUSTOM_COLOUR", "PERFORMANCE",
                "AUTO_BRIGHTNESS", "MODE_3D", "BIG_SCREEN", "OUT_OF_RANGE", "OUT_OF_RANGE", "OUT_OF_RANGE"};
        for (int i = 0; i < codes.length; i++) {
            f.onEvent(ev(fail(codes[i])));
            eq("fail " + codes[i], "toast " + want[i], r.take());
        }
        f.onEvent(ev(SHOW)); r.take(); f.onEvent(ev(fail(100))); eq("mutex closes", "-pattern now", r.take());
        f.onEvent(ev(OK1)); f.onEvent(ev(OK100)); eq("true 1 / 100 quiet", "", r.take());
        f.onEvent(ev("{\"cmd\":\"result\",\"status\":true,\"code\":7}")); eq("true other", "toast OUT_OF_RANGE", r.take());
    }

    @Test void theCardLeadsBackToItsRow() {
        Rec r = new Rec();
        WallColorFlow f = new WallColorFlow(r, r, r);
        f.open(r::menu); f.reset(); eq("reset", "intro, -intro, hal USE_ORIGINAL, menu", r.take());
        f.open(r::menu); f.back(); eq("back on card", "intro, -intro, menu", r.take());
        f.open(null); f.back(); eq("from a key of the remote", "intro, -intro", r.take());
        f.open(r::menu); f.home(); eq("home closes the card and opens nothing", "intro, -intro", r.take());
        // the feature makes exactly the four stock calls
        eq("calls", "[AE_OFF, START, USE_MATCHED, USE_ORIGINAL]", Arrays.toString(WallColorStep.values()));
    }

    /** A user pressed Start and saw his home screen, and nothing else: the card and the menu were gone, and the vendor had dropped the start without a word. */
    @Test void aStartThatComesToNothingIsNoEmptyScreen() {
        String begun = "intro, -intro, waiting, hal AE_OFF, later 3000, hal START";
        Rec r = new Rec();
        WallColorFlow f = new WallColorFlow(r, r, r);
        r.answers.add(true); r.answers.add(false);
        f.open(r::menu); f.start(); eq("refused", begun + ", -waiting, menu, toast NOT_STARTED", r.take());
        r.later.remove(0).run(); eq("said once", "", r.take());
        // what the stock swallows too, but over its settings
        for (String end : new String[] {fail(100), OK1, OK100}) {
            f.open(r::menu); f.start(); r.take();
            f.onEvent(ev(end)); eq(end, "-waiting, menu, toast NOT_STARTED", r.take());
            r.later.remove(0).run(); eq("said once after " + end, "", r.take());
        }
        f.open(r::menu); f.start(); r.take();
        f.onEvent(ev(fail(5))); eq("a reason of the vendor", "-waiting, menu, toast CUSTOM_COLOUR", r.take());
        r.later.clear();
        f.open(r::menu); f.start(); r.take();
        f.screenOff(); eq("asleep", "-waiting", r.take());
        r.later.forEach(Runnable::run); eq("nobody waits any more", "", r.take());
    }

    /** The vendor drops a start while it focuses. That ends after some seconds, so the next one is taken. */
    @Test void aDroppedStartIsSentAgain() {
        Rec r = new Rec();
        WallColorFlow f = new WallColorFlow(r, r, r);
        r.answers.add(false);
        f.open(r::menu); f.start(); eq("the answer for the exposure is not judged", "intro, -intro, waiting, hal AE_OFF, later 3000, hal START", r.take());
        r.later.remove(0).run(); eq("dropped", "later 3000, hal START", r.take());
        f.onEvent(ev(SHOW)); eq("taken", "-waiting, closeDialogs, pattern 1.0", r.take());
        r.later.remove(0).run(); eq("no third one", "", r.take());
        f.onEvent(ev(CLOSE)); r.take();

        f.open(r::menu); f.start(); r.take();
        for (int n = 2; n <= WallColorFlow.STARTS; n++) { r.later.remove(0).run(); eq("start " + n, "later 3000, hal START", r.take()); }
        r.later.remove(0).run(); eq("all of them dropped", "-waiting, menu, toast NO_ANSWER", r.take());
        eq("and nothing waits", 0, r.later.size());

        // the silence of a press that was over long ago sends nothing for the next one
        f.open(r::menu); f.start(); f.onEvent(ev(fail(3))); f.open(r::menu); f.start(); r.take();
        r.later.remove(0).run(); eq("an old wait", "", r.take());
        f.onEvent(ev(SHOW)); eq("the next one goes on", "-waiting, closeDialogs, pattern 1.0", r.take());
    }

    /** A start that runs makes the vendor refuse the next one. That is no failure. */
    @Test void aRefusalOfALaterStartSaysThatTheFirstOneRuns() {
        Rec r = new Rec();
        WallColorFlow f = new WallColorFlow(r, r, r);
        r.answers.addAll(Arrays.asList(true, true, false));
        f.open(r::menu); f.start(); r.take();
        r.later.remove(0).run(); eq("refused, and nobody hears of it", "later 3000, hal START", r.take());
        f.onEvent(ev(SHOW)); eq("it ran", "-waiting, closeDialogs, pattern 1.0", r.take());
        f.screenOff(); f.screenOn(); r.later.clear(); r.take();
        r.answers.addAll(Arrays.asList(true, true, false, false, false, false));
        f.open(r::menu); f.start();
        while (!r.later.isEmpty()) r.later.remove(0).run();
        String all = r.take();
        eq("one message at the end: " + all, true, all.endsWith("-waiting, menu, toast NO_ANSWER") && !all.contains("NOT_STARTED"));
    }

    /** Whoever goes away or opens the card again is not followed by the pattern of the start before. */
    @Test void homeAndANewCardEndTheWait() {
        Rec r = new Rec();
        WallColorFlow f = new WallColorFlow(r, r, r);
        f.open(r::menu); f.start(); r.take();
        f.home(); eq("home", "-waiting", r.take());
        while (!r.later.isEmpty()) r.later.remove(0).run();
        eq("nothing more is sent or said", "", r.take());
        f.open(r::menu); f.start(); r.take();
        f.open(r::menu); eq("the card again", "-waiting, intro", r.take());
        while (!r.later.isEmpty()) r.later.remove(0).run();
        eq("no start behind it", "", r.take());
    }

    @Test void thePattern() {
        near("disc 0", 0.1, WallColorPattern.discScale(0));
        near("disc 250", 1.1, WallColorPattern.discScale(250));
        near("disc 500", 2.1, WallColorPattern.discScale(500));
        eq("disc shown 699", true, WallColorPattern.discShown(699));
        eq("disc gone 700", false, WallColorPattern.discShown(700));
        eq("loop at 500", true, WallColorPattern.loopShown(500));
        eq("no loop 499", false, WallColorPattern.loopShown(499));
        near("frame start", 81, WallColorPattern.frame(500));
        near("frame wraps", 81, WallColorPattern.frame(500 + WallColorPattern.LOOP_MS));
        eq("loop ms", 1033, WallColorPattern.LOOP_MS);
        near("corner 81", 1.0, WallColorPattern.cornerAlpha(81));
        near("corner 92", 0.5, WallColorPattern.cornerAlpha(92));
        near("corner 103", 0.0, WallColorPattern.cornerAlpha(103));
        near("corner 113", 0.0, WallColorPattern.cornerAlpha(113));
        near("corner 133", 0.49, WallColorPattern.cornerAlpha(133));
        near("corner 143", 0.98, WallColorPattern.cornerAlpha(143));
        eq("swatches", 6, WallColorPattern.SWATCH.length);
        eq("swatch places", 6, WallColorPattern.SWATCH_AT.length);
        eq("dark disc", Integer.toHexString(0xFF343434), Integer.toHexString(WallColorPattern.disc(3)));
        eq("light disc", Integer.toHexString(0xFFFFFFFF), Integer.toHexString(WallColorPattern.disc(5)));
        // the corner marks frame the swatches, the pill stays below them
        float top = 228 - 42, bottom = 852 + 42;
        for (float[] s : WallColorPattern.SWATCH_AT) {
            eq("swatch inside x " + s[0], true, s[0] - WallColorPattern.SWATCH_W / 2 > 240 - 42 && s[0] + WallColorPattern.SWATCH_W / 2 < 1680 + 42);
            eq("swatch inside y " + s[1], true, s[1] - WallColorPattern.SWATCH_H / 2 > top && s[1] + WallColorPattern.SWATCH_H / 2 < bottom);
        }
        eq("pill below", true, WallColorPattern.PILL_Y - WallColorPattern.PILL_H / 2 > bottom);
        for (float[] c : WallColorPattern.CORNER_AT) eq("mirror " + c[0] + "," + c[1], true,
                (c[0] < 960) == (c[2] > 0) && (c[1] < 540) == (c[3] > 0));
    }

    /** The text that the app gets out of [wallcolor] of its model (image-plan asks the tables against the stock). */
    @Test void theDataOfAModel() throws Exception {
        WallColorModel m = WallColorModel.read(new java.io.StringReader("ambient_light=true\ncamera=CameraType 6, 1280x720\nmodel=G0155\ntype=5\n"));
        eq("model", "G0155", m.model); eq("ambient light", true, m.ambientLight); eq("type", 5, m.type);
        WallColorModel d = WallColorModel.read(new java.io.StringReader("# x\ntype=oops\n"));
        eq("bad type", 3, d.type); eq("default ambient", false, d.ambientLight);
    }

    /** The lines of a Lumen problem report. */
    @Test void theLog() {
        eq("log call", "call START", WallColorLog.call(WallColorStep.START));
        eq("log answer", "AE_OFF ok=true", WallColorLog.answer(WallColorStep.AE_OFF, true));
        eq("log answer refused", "START ok=false", WallColorLog.answer(WallColorStep.START, false));
        eq("log failed result", "event result status=false code=3 raw=" + fail(3), WallColorLog.event(fail(3), ev(fail(3))));
        eq("log matched result", "event result status=true code=0 raw=" + OK0, WallColorLog.event(OK0, ev(OK0)));
        eq("log close", "event close trans=0 raw=" + CLOSE, WallColorLog.event(CLOSE, ev(CLOSE)));
        eq("log show", "event show trans=100 raw=" + SHOW, WallColorLog.event(SHOW, ev(SHOW)));
        eq("log not read", "event not read raw=not json", WallColorLog.event("not json", ev("not json")));
        eq("log null", "event not read raw=null", WallColorLog.event(null, null));
        StringBuilder big = new StringBuilder("{\"cmd\":\"show_detect\",\"trans\":80,\"points\":[");
        while (big.length() < 260) big.append("[1810,1020],");
        big.append("[0,0]]}");
        String line = WallColorLog.event(big.toString(), ev(big.toString()));
        eq("log long message cut at 200", "event show_detect trans=80 raw=" + big.substring(0, WallColorLog.RAW_MAX)
                + "... (" + big.length() + " chars)", line);
        eq("log 200 kept whole", 200, WallColorLog.raw(big.substring(0, 200)).length());
        eq("log one line", "{\"cmd\":\"close\"} x", WallColorLog.raw("{\"cmd\":\"close\"}\nx"));
        eq("log message", "shown message DISTANCE (code 3)", WallColorLog.message(WallColorMessage.failure(3)));
        eq("log range", "shown message OUT_OF_RANGE (code -1)", WallColorLog.message(WallColorMessage.OUT_OF_RANGE));
        eq("log shown", "shown result bar", WallColorLog.shown("result bar"));
    }
}
