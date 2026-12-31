// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What stock does when a video format starts, as plain rules over the vendor's TV events (no Android, no HAL here: the
 * family answers {@link Io} on its HAL thread, {@link VideoFormat} draws). Evidence: the stock system UI and the stock HDMI
 * player:
 * <ul>
 * <li>Screen tip (VideoCurtainGuideHelper.handleEvent): the model's capacity_hdr_screen bit of the format, the format
 * from event 13 "Hdrtype:2/4/5/6" (Dolby Vision, HLG, HDR10+, HDR Vivid) or event 5 "picturemode:2" (IMAX Enhanced),
 * any other event 5 while getHdrType() is 1 (HDR10). Shown once per format for good: the flag
 * curtain_guide_shown_&lt;format&gt; is set when the tip shows, not on OK. A model whose
 * system UI lacks the class has no bit.</li>
 * <li>Chain order (VideoHorizonUI.registerListener): the tip first, then the Dolby helper; an event the tip took goes
 * no further, so the first Dolby Vision start shows the tip and the Dolby mode waits for the next start.</li>
 * <li>Dolby Vision start (DolbyHelper.handleEvent, display_picture_mode_version not 0, which every current model has:
 * 2 or 3): "Hdrtype:2" with support_dolby_vision sets the Dolby default mode 1 and shows the Dolby Vision logo; any
 * other HDR type with the mode at 1 sets it back to 0 and hides the logo. The "switch to Dolby Vision" prompt 6 s later
 * is the version 0 branch only: no current model takes it, so it is not built.</li>
 * <li>HDR10+ start: the stock has no logo for it, only the tip, once for good and with the same words for every format. So a
 * film that begins as HDR10 shows two tips one after the other that look the same, and the next one nothing. The mark HDR10+ is
 * Lumen's own: at every "Hdrtype:5" that the tip did not take, on every family (each vendor sends it, over HDMI once the
 * signal is stable and over the apps with the film).</li>
 * <li>HDR10 and HLG start: a mark of Lumen's own too, for the stock has only the tip of each, once for good. It is not that of the event, whose number can be
 * wrong, but what getHdrType says {@link #SETTLE_MS} later: a film in HDR10+ or Dolby Vision can begin as one of the two. The event itself comes for both: a
 * TITAN Noir Max on 1.3.44 sent it over HDMI at each start (2026-12-31).</li>
 * <li>Dolby audio logos (InputActivity.updateAudioInfo of the HDMI player): event 3 "status:5" (AC3) and "status:6"
 * (E-AC3) Dolby Audio, event 12 Dolby Atmos only with the audio output 0 (speaker) and the sound process type 3; the
 * same type is not shown twice in a row.</li>
 * </ul>
 */
public final class VideoFormatRules {
    public static final int EVENT_AUDIO = 3;
    public static final int EVENT_PICTURE_MODE = 5;
    public static final int EVENT_AUDIO_ATMOS = 12;
    public static final int EVENT_HDR_TYPE = 13;
    /** How the text of {@link #EVENT_HDR_TYPE} begins. */
    private static final String HDR_TYPE = "Hdrtype:";
    /** getHdrType of an HDR10 signal and of an HLG one. */
    static final int HDR_TYPE_HDR10 = 1, HDR_TYPE_HLG = 4;
    /** The audio codes of the player's logo table (TV.SHOW_GMTV_STATUS_*): AC3, E-AC3 and its own Atmos code. */
    static final int AUDIO_AC3 = 5, AUDIO_EAC3 = 6, AUDIO_ATMOS = 12001;
    /** getAudioOutput of the projector's speaker, getSoundProcessType of the Dolby sound. */
    static final int OUTPUT_SPEAKER = 0, SOUND_DOLBY = 3;
    /** GlobalNoticeDialog.show(10500) of the tip; VideoLogoWindow's auto-hide. */
    public static final long TIP_MS = 10_500, BADGE_MS = 3_000;
    /** How long HDR10 or HLG has to stand before it is named. The vendor looks at the signal every 200 ms. */
    public static final long SETTLE_MS = 1_000;

    /** The formats of the screen tip with their capacity_hdr_screen bit. */
    public enum Format {
        HDR10(1), IMAX_ENHANCED(2), DOLBY_VISION(4), HLG(8), HDR10_PLUS(16), HDR_VIVID(32);

        public final int bit;

        Format(int bit) { this.bit = bit; }

        /** Stock's flag name (SystemUtils.setCurtainGuideShown). */
        public String key() { return "curtain_guide_shown_" + name(); }
    }

    /** The marks, each in the slot of the picture or in the one of the sound. */
    public enum Badge {
        DOLBY_VISION(true), HDR10_PLUS(true), HDR10(true), HLG(true), DOLBY_AUDIO(false), DOLBY_ATMOS(false);

        final boolean picture;

        Badge(boolean picture) { this.picture = picture; }
    }

    /**
     * A logo slot's width in px: the stock slot ({@code minW}, VideoLogoWindow 246 design px), wider when its name and
     * the capsule's round ends ({@code h}: a pill, half a height each side) need more. Any language, any screen scale:
     * {@code textW} is the name as drawn.
     */
    public static int logoWidth(float textW, float minW, float h) {
        return (int) Math.ceil(Math.max(minW, textW + h));
    }

    /** The facts these rules read from the model's own stock feature file. */
    public static final class Model {
        private static final Pattern KEY = Pattern.compile("key=\"([a-z_0-9]+)\"\\s+value=\"([^\"]*)\"");

        final int screens;
        final boolean dolbyVision;
        final int pictureModeVersion;

        Model(int screens, boolean dolbyVision, int pictureModeVersion) {
            this.screens = screens;
            this.dolbyVision = dolbyVision;
            this.pictureModeVersion = pictureModeVersion;
        }

        /** The feature file's text (null = unreadable: no tip, no Dolby mode, the audio logos only). */
        public static Model parse(String featureXml) {
            int screens = 0, version = 0;
            boolean dv = false;
            if (featureXml != null) {
                Matcher m = KEY.matcher(featureXml);
                while (m.find()) {
                    String k = m.group(1), v = m.group(2).trim();
                    if (k.equals("capacity_hdr_screen")) screens = number(v);
                    else if (k.equals("display_picture_mode_version")) version = number(v);
                    else if (k.equals("support_dolby_vision")) dv = Boolean.parseBoolean(v);
                }
            }
            return new Model(screens, dv, version);
        }

        private static int number(String v) {
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        public boolean screenTip(Format f) { return (screens & f.bit) != 0; }

        boolean dolbyStart() { return dolbyVision && pictureModeVersion != 0; }

        @Override public String toString() {
            return "screens " + screens + ", dolby vision " + dolbyVision + ", picture mode version " + pictureModeVersion;
        }
    }

    /** The flags, the HAL reads and writes and the screens, on the family's HAL thread. */
    public interface Io {
        boolean shown(Format f);

        void markShown(Format f);

        void showTip(Format f);

        int hdrType() throws Exception;

        int dolbyDefaultMode() throws Exception;

        void setDolbyDefaultMode(int mode) throws Exception;

        int audioOutput() throws Exception;

        int soundProcessType() throws Exception;

        void showBadge(Badge b);

        void hideBadge();

        /** Calls {@link #settled} once, {@link #SETTLE_MS} after the last time that this was asked. */
        void lookLater();
    }

    /** The player's last logo type (mLastLogoType). */
    private int lastAudio = -1;

    /** The events these rules read; the others are dropped before any thread hop. */
    public static boolean wants(int type) {
        return type == EVENT_AUDIO || type == EVENT_PICTURE_MODE || type == EVENT_AUDIO_ATMOS || type == EVENT_HDR_TYPE;
    }

    /** One vendor TV event, in the vendor's order. */
    public void onEvent(Model m, int type, String msg, Io io) throws Exception {
        if (type == EVENT_AUDIO || type == EVENT_AUDIO_ATMOS) {
            audio(type, msg, io);
            return;
        }
        if (tip(m, type, msg, io)) return;
        dolby(m, type, msg, io);
        if (type != EVENT_HDR_TYPE || msg == null || !msg.startsWith(HDR_TYPE)) return;
        Format f = hdrFormat(msg);
        if (f == Format.HDR10_PLUS) io.showBadge(Badge.HDR10_PLUS);
        else if (f == null || f == Format.HLG) io.lookLater();
    }

    /** The format has had its time to settle. */
    public void settled(Io io) throws Exception {
        int type = io.hdrType();
        if (type == HDR_TYPE_HDR10) io.showBadge(Badge.HDR10);
        else if (type == HDR_TYPE_HLG) io.showBadge(Badge.HLG);
    }

    private static Format hdrFormat(String msg) {
        switch (msg) {
            case "Hdrtype:2": return Format.DOLBY_VISION;
            case "Hdrtype:4": return Format.HLG;
            case "Hdrtype:5": return Format.HDR10_PLUS;
            case "Hdrtype:6": return Format.HDR_VIVID;
            default: return null;
        }
    }

    /** The screen tip; true when it showed (the event goes no further). */
    private static boolean tip(Model m, int type, String msg, Io io) throws Exception {
        if (m.screens == 0 || msg == null) return false;
        Format f = null;
        if (type == EVENT_HDR_TYPE) {
            f = hdrFormat(msg);
        } else if (type == EVENT_PICTURE_MODE) {
            if (msg.equals("picturemode:2")) f = Format.IMAX_ENHANCED;
            else if (msg.startsWith("picturemode:") && m.screenTip(Format.HDR10) && !io.shown(Format.HDR10)
                    && io.hdrType() == HDR_TYPE_HDR10) f = Format.HDR10;
        }
        if (f == null || !m.screenTip(f) || io.shown(f)) return false;
        io.markShown(f);
        io.showTip(f);
        return true;
    }

    private static void dolby(Model m, int type, String msg, Io io) throws Exception {
        if (type != EVENT_HDR_TYPE || msg == null || !msg.startsWith(HDR_TYPE) || !m.dolbyStart()) return;
        if (msg.equals("Hdrtype:2")) {
            io.setDolbyDefaultMode(1);
            io.showBadge(Badge.DOLBY_VISION);
        } else if (io.dolbyDefaultMode() == 1) {
            io.setDolbyDefaultMode(0);
            io.hideBadge();
        }
    }

    private void audio(int type, String msg, Io io) throws Exception {
        int code = type == EVENT_AUDIO_ATMOS ? AUDIO_ATMOS : status(msg);
        if (code == lastAudio) return;
        lastAudio = code;
        if (code == AUDIO_AC3 || code == AUDIO_EAC3) {
            io.showBadge(Badge.DOLBY_AUDIO);
        } else if (code == AUDIO_ATMOS && io.audioOutput() == OUTPUT_SPEAKER && io.soundProcessType() == SOUND_DOLBY) {
            io.showBadge(Badge.DOLBY_ATMOS);
        }
    }

    /** "status:N" of event 3, -1 when unreadable. */
    private static int status(String msg) {
        if (msg == null) return -1;
        try {
            return Integer.parseInt(msg.replace("status:", "").trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
