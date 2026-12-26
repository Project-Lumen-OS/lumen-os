// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What has to be over the picture for the eyes of somebody near the lens: what the vendor asks for, and whether the user has
 * taken the picture back from it. The vendor says it twice, with a focus event and with a command that the reader of its pipe
 * (vendors/xgimi/image/nui_fifo.sh) puts into {@link #HEARD_PROP}. Plain Java, main thread; {@link EyeGuard} draws it.
 *
 * A detector is one of two kinds (HumanDetect.ini SOURCE_MODE):
 * - 4: the vendor turns its light down by itself, 500 until 601. The window only says why it is dark.
 *   Where its camera has seen the person (the event names it), the same camera looks whether somebody is still there, 15 pictures
 *   in a row without anybody and the light is back. In the dark it sees nobody, so the stock has a second card, grey instead of
 *   black (NATIVEUI_LIGHT_PATH). Here the window of a camera is grey from the start.
 * - 5 and 6: the light stays on, and the vendor asks its own program for a black silhouette, again with every move. First goes
 *   the command, then 502, then 501 with the number of people, and at the end an empty command, then 602. It does not look whether
 *   anything was drawn, so here the window is the protection: each of the two ways brings it, and so does a reader that is dead.
 */
final class EyeRequest {
    /** What the reader of the pipe heard last: {@link #SOMEBODY}, {@link #NOBODY}, or the words of the other kind. */
    static final String HEARD_PROP = "sys.lumen.eyecard", SOMEBODY = "mask", NOBODY = "clear";
    /** The state of the reader (Family.NUI_READY_PROP): init found it dead, or this image draws nothing for the vendor. */
    static final String DEAD = "down", REFUSES = "refused";
    /** The camera in the text of 500: the vendor names the function that turned the light down (setHumanDetectScreenOnOffCamera, ResultByCamera). */
    private static final String CAMERA = "Camera";

    private static final Pattern PEOPLE = Pattern.compile("\"detect_num_ppl\"\\s*,\\s*\"value\"\\s*:\\s*\"?(\\d+)");

    enum Cover {
        NONE,
        /** The vendor holds its light down. The user's key asks it for the light. */
        LIGHT_DOWN,
        /** The same, and a camera of the vendor has to see whether somebody is still there. */
        LIGHT_DOWN_SEEN,
        /** The light is on and the vendor wants a silhouette: the whole picture is covered. The user's key only takes the cover away. */
        SILHOUETTE,
        /** The vendor has switched the light off by itself (the other mode of the same detectors): only the keys are taken. */
        LIGHT_OFF,
        /** The vendor may be asking for a silhouette, and its reader is dead. */
        UNHEARD;

        /** The vendor holds its light down, and only the vendor can give it back. */
        boolean lightDown() { return this == LIGHT_DOWN || this == LIGHT_DOWN_SEEN; }
    }

    private Cover asked = Cover.NONE;
    private boolean takenBack;
    /** How many people the vendor saw last. */
    private int people;

    private boolean unheard, unheardTakenBack;
    /** How often in a row the reader was found dead. */
    private int dead;

    Cover cover() {
        if (asked != Cover.NONE && !takenBack) return asked;
        return unheard && !unheardTakenBack ? Cover.UNHEARD : Cover.NONE;
    }

    /** A focus event of the vendor. */
    void event(int type, String value) {
        switch (type) {
            case 500: ask(value != null && value.contains(CAMERA) ? Cover.LIGHT_DOWN_SEEN : Cover.LIGHT_DOWN); break;
            case 502: ask(Cover.SILHOUETTE); break;
            case 503: ask(Cover.LIGHT_OFF); break;
            case 601: endLightDown(); break;
            case 602:
                end(Cover.SILHOUETTE);
                end(Cover.LIGHT_OFF);
                break;
            case 603: end(Cover.LIGHT_OFF); break;
            case 501: {
                Matcher m = PEOPLE.matcher(value == null ? "" : value);
                if (!m.find() || m.group(1).length() > 4) break;
                int now = Integer.parseInt(m.group(1));
                if (now > people) takenBack = false;                    // the picture was given back to those who were there
                people = now;
                break;
            }
            default: break;
        }
    }

    private void ask(Cover what) {
        asked = what;
        takenBack = false;
        people = 0;
    }

    private void end(Cover what) { if (asked == what) asked = Cover.NONE; }

    private void endLightDown() { if (asked.lightDown()) asked = Cover.NONE; }

    /**
     * One look per second at what the reader says ({@code reader}: its state, {@code heard}: {@link #HEARD_PROP}); {@code on}: the
     * switch of the eye protection, null as long as the vendor has not told it. The reader writes the word of a silhouette before it
     * answers the vendor, and the event follows the answer: so the word is never older than the last event.
     */
    void look(String reader, String heard, Boolean on) {
        boolean silhouettes = SOMEBODY.equals(heard) || NOBODY.equals(heard);
        if (silhouettes && DEAD.equals(reader)) {
            dead++;
            unheard = on == null ? dead > 1 : on;
            return;
        }
        if (dead > 0) {                                                 // back, and maybe still with a command to read
            dead = 0;
            return;
        }
        unheard = unheardTakenBack = false;
        if (NOBODY.equals(heard)) end(Cover.SILHOUETTE);
        else if (SOMEBODY.equals(heard) && asked == Cover.NONE) ask(Cover.SILHOUETTE);
    }

    /** A key of the user: the picture comes back until the vendor asks anew. */
    void takeBack() {
        takenBack = asked != Cover.NONE;
        unheardTakenBack = unheard;
    }

    /**
     * The picture is off. What the vendor does with its own light is over for this window, the light comes back when the lamp is
     * lit again; a silhouette is needed again as soon as there is a picture, also one that the user took away.
     */
    void pictureOff() {
        takenBack = false;
        endLightDown();
        end(Cover.LIGHT_OFF);
    }
}
