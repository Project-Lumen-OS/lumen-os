// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.EnumSet;
import java.util.Set;

/**
 * What one read told ({@link SignalReader}): a reader fills only what it read and what is plausible, an empty field is
 * "not told". The raw answers of the vendor in one unit (rates as {@link Rate}, temperatures in whole degrees C); what of
 * them may be shown is {@link SignalState}'s decision ({@link Signal}).
 */
public class SignalValues {
    /** HDMI port the read was for (1..n), 0 = apps (no HDMI input on screen) */
    public int port;
    /** input timing (HDMI_INFO): the size, the rate as the receiver measured it, the scan, DVI or HDMI */
    public int width, height;
    public Rate rate = Rate.NONE;
    public Boolean interlaced, dvi;
    /** vendor getHdrType: 0 SDR, 1 HDR10, 2 Dolby Vision, 4 HLG, 5 HDR10+, 6 HDR Vivid */
    public Integer hdrType;
    /** the picture on the chip (CHIP / CHIP_RATE) */
    public int chipWidth, chipHeight;
    public Rate chipRate = Rate.NONE;
    /** tokens: range auto / full / limited, edid 1.4 / 2.0 / 2.1 / auto */
    public String range, edid;
    /** the aspect ratio setting token (ASPECT): SignalFormat.ASPECT_* */
    public String aspectSetting;
    public Boolean allm, vrr, freesync, imax, filmmaker, game, hgig, toneMap;
    /** the HDMI port (PORT_HW): CEC on, ARC there, CEC physical address (0 = none) */
    public Boolean cec, arc;
    public int physicalAddress;
    /** Dolby Vision picture mode: 0 bright, 1 dark (DV_MODE) */
    public Integer dvMode;
    /**
     * the menu's option tokens of the picture mode (PICTURE_MODE, devices/&lt;c&gt;/menu.json "picture.mode") and of
     * motion smoothing (MEMC, "picture.memc"); the panel names them with the menu's own words
     */
    public String pictureMode, memc;
    /** the menu's colour space option token of the stock OSD's colour space read (COLOR_SPACE, "picture.gamut") */
    public String colorSpace;
    /** the vendor's raw colour space code behind {@link #colorSpace} (1 BT.2020, 2 DCI-P3, 3 BT.709, 4 native, 7 Adobe RGB, -1 no label), null = unread */
    public Integer colorSpaceCode;
    /** degrees C (TEMP_LIGHT, TEMP_SYSTEM) */
    public Integer tempLight, tempSystem;
    /** Android display mode (SCREEN) */
    public int screenWidth, screenHeight;
    public Rate screenRate = Rate.NONE;
    /** the frame rate of the film a projector app plays (VIDEO) and the panel's own timing (PANEL), over the apps */
    public Rate videoRate = Rate.NONE, panelRate = Rate.NONE;
    /** media sound output (AUDIO_OUT): SignalFormat.OUT_*; sound format setting (SOUND_FORMAT): SignalFormat.FMT_* */
    public String audioOut, soundFormat;

    private final Set<SignalItem> failed = EnumSet.noneOf(SignalItem.class), also = EnumSet.noneOf(SignalItem.class);

    /** The call of {@code i} threw or was refused: its value is not known, which is not the same as "no signal". */
    public void failed(SignalItem i) { failed.add(i); }

    boolean hasFailed(SignalItem i) { return failed.contains(i); }

    /** The answer of another item told {@code i} too, without a call of its own. */
    public void also(SignalItem i) { also.add(i); }

    Set<SignalItem> also() { return also; }

    /** Takes {@code i} as {@code from} tells it, the rest stays. */
    void take(SignalItem i, SignalValues from) {
        switch (i) {
            case HDMI_INFO:
                width = from.width; height = from.height; rate = from.rate;
                interlaced = from.interlaced; dvi = from.dvi;
                break;
            case HDR: hdrType = from.hdrType; break;
            case CHIP:
                chipWidth = from.chipWidth; chipHeight = from.chipHeight;
                if (from.chipRate.known() || chipWidth == 0) chipRate = from.chipRate;     // a picture keeps its last rate
                break;
            case CHIP_RATE: chipRate = from.chipRate; break;
            case RANGE: range = from.range; break;
            case EDID: edid = from.edid; break;
            case ASPECT: aspectSetting = from.aspectSetting; break;
            case ALLM: allm = from.allm; break;
            case VRR: vrr = from.vrr; break;
            case FREESYNC: freesync = from.freesync; break;
            case IMAX: imax = from.imax; break;
            case FILMMAKER: filmmaker = from.filmmaker; break;
            case PORT_HW: cec = from.cec; arc = from.arc; physicalAddress = from.physicalAddress; break;
            case DV_MODE: dvMode = from.dvMode; break;
            case GAME: game = from.game; break;
            case HGIG: hgig = from.hgig; break;
            case TONE_MAP: toneMap = from.toneMap; break;
            case TEMP_LIGHT: tempLight = from.tempLight; break;
            case TEMP_SYSTEM: tempSystem = from.tempSystem; break;
            case PICTURE_MODE: pictureMode = from.pictureMode; break;
            case MEMC: memc = from.memc; break;
            case COLOR_SPACE: colorSpace = from.colorSpace; colorSpaceCode = from.colorSpaceCode; break;
            case SCREEN: screenWidth = from.screenWidth; screenHeight = from.screenHeight; screenRate = from.screenRate; break;
            case VIDEO: videoRate = from.videoRate; break;
            case PANEL: panelRate = from.panelRate; break;
            case AUDIO_OUT: audioOut = from.audioOut; break;
            case SOUND_FORMAT: soundFormat = from.soundFormat; break;
            default: break;                                     // HDMI_FORMAT is ReceiverReport's
        }
    }
}
