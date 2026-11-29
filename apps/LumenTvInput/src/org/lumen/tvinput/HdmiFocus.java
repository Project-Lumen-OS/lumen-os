// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * Audio focus of the HDMI viewer, as the stock HDMI player of every XGIMI family takes it (xhplayer InputActivity:
 * onResume requestAudioFocus(AudioFocusRequest GAIN, usage MEDIA, content MOVIE, no listener), onStop
 * abandonAudioFocusRequest(the same request); Z9X V6.15.62 :2331-2341 / :2463-2468, HB G0148 :2601-2611 /
 * :2737-2742, X50 1.3.38 :3465-3475 / :3630-3635, TITAN H0063 the same; live stock Z9X with a PS5 on HDMI 1:
 * the focus stack top is com.xgimi.xhplayer GAIN USAGE_MEDIA CONTENT_TYPE_MOVIE). A music app that was playing
 * gets AUDIOFOCUS_LOSS when the HDMI picture comes to the front and does not play over the HDMI sound.
 *
 * <p>The state machine only (host-tested); PassthroughActivity makes the AudioManager calls it returns.
 */
final class HdmiFocus {
    /** AudioManager.AUDIOFOCUS_GAIN, AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MOVIE (stock values). */
    static final int GAIN = 1, USAGE_MEDIA = 1, CONTENT_MOVIE = 3;

    static final int NONE = 0, REQUEST = 1, ABANDON = 2;

    /** A request is out and not yet abandoned. */
    private boolean held;

    /** Every resume asks again (stock: also when it holds the focus already, the framework keeps one entry). */
    int onResume() {
        held = true;
        return REQUEST;
    }

    /** Stop gives the focus back when it was asked for. */
    int onStop() {
        if (!held) return NONE;
        held = false;
        return ABANDON;
    }

    boolean held() {
        return held;
    }
}
