// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * HdmiFocus against the stock HDMI player: every resume requests the focus (GAIN, usage MEDIA, content MOVIE, the
 * values of xhplayer InputActivity's AudioFocusRequest), a stop abandons it once, a stop without a resume does
 * nothing.
 */
public final class HdmiFocusTest {
    private static int fails, checks;

    private static void eq(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) {
        // stock values: AudioFocusRequest.Builder(1), AudioAttributes usage 1, content type 3
        eq("focus gain", 1, HdmiFocus.GAIN);
        eq("usage media", 1, HdmiFocus.USAGE_MEDIA);
        eq("content movie", 3, HdmiFocus.CONTENT_MOVIE);

        HdmiFocus f = new HdmiFocus();
        eq("stop before any resume", HdmiFocus.NONE, f.onStop());
        eq("first resume requests", HdmiFocus.REQUEST, f.onResume());
        eq("held after the request", true, f.held());
        eq("a second resume requests again (stock asks on every resume)", HdmiFocus.REQUEST, f.onResume());
        eq("stop abandons", HdmiFocus.ABANDON, f.onStop());
        eq("not held after the stop", false, f.held());
        eq("a second stop does nothing", HdmiFocus.NONE, f.onStop());
        // the viewer comes back (HOME, then the input again): resume, stop, resume
        eq("back to the front requests again", HdmiFocus.REQUEST, f.onResume());
        eq("leaving again abandons", HdmiFocus.ABANDON, f.onStop());

        System.out.println("HdmiFocusTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
