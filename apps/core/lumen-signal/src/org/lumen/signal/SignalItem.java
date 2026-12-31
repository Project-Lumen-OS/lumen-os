// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * One read of the signal, and all that is said about it in one place: its token in signal.tsv, who answers it, the source on
 * screen that it means something for, what makes an old value wrong, how often it is read, and its fields of
 * {@link SignalValues}. A HAL item costs vendor calls (one, or what {@link SignalReader#calls} says; SignalBudget counts
 * them). Which HAL items a model has is data: signal.tsv ({@link SignalItems}). The order is the order of the first reads
 * of a new signal.
 */
public enum SignalItem {
    /** input timing: width, height, interlace, HDMI or DVI, frame rate */
    HDMI_INFO("hdmi_info", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.CARD, (to, v) -> {
        to.width = v.width;
        to.height = v.height;
        to.rate = v.rate;
        to.interlaced = v.interlaced;
        to.dvi = v.dvi;
    }),
    /**
     * HDR kind of the content: SDR, HDR10, HDR10+, HLG, Dolby Vision, HDR Vivid. The one HDMI
     * item that also means something over the apps, a local film's kind, for who asks for it ({@link Need#localHdr})
     */
    HDR("hdr", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.CARD, (to, v) -> to.hdrType = v.hdrType),
    /** VRR on this input; for the small card too: moving reads under VRR are no rate */
    VRR("vrr", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.CARD_SLOW, (to, v) -> to.vrr = v.vrr),
    /** ALLM flag the source sends now */
    ALLM("allm", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.DETAIL, (to, v) -> to.allm = v.allm),
    /** the projector's game mode runs now */
    GAME("game", By.HAL, On.ANY, Owner.PROJECTOR, ReadSpeed.DETAIL, (to, v) -> to.game = v.game),
    /** picture on the chip: size and refresh rate */
    CHIP("chip", By.HAL, On.ANY, Owner.SIGNAL, ReadSpeed.CARD, (to, v) -> {
        to.chipWidth = v.chipWidth;
        to.chipHeight = v.chipHeight;
        if (v.chipRate.known() || v.chipWidth == 0) to.chipRate = v.chipRate;     // a picture keeps its last rate
    }),
    /** refresh rate on the chip alone */
    CHIP_RATE("chip_rate", By.HAL, On.ANY, Owner.SIGNAL, ReadSpeed.CARD, (to, v) -> to.chipRate = v.chipRate),
    /** colour range setting: auto, full, limited */
    RANGE("range", By.HAL, On.HDMI, Owner.PROJECTOR, ReadSpeed.CARD_SLOW, (to, v) -> to.range = v.range),
    /** the aspect ratio setting: 0 4:3, 1 16:9, 2 auto, 4 original, 5 21:9, 6 32:9; the signal's own aspect comes from its size */
    ASPECT("aspect", By.HAL, On.HDMI, Owner.PROJECTOR, ReadSpeed.CARD_SLOW, (to, v) -> to.aspectSetting = v.aspectSetting),
    /** the HDMI mode the input announces */
    EDID("edid", By.HAL, On.HDMI, Owner.PORT, ReadSpeed.ONCE, (to, v) -> to.edid = v.edid),
    /** AMD FreeSync state */
    FREESYNC("freesync", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.DETAIL, (to, v) -> to.freesync = v.freesync),
    /** IMAX Enhanced content */
    IMAX("imax", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.DETAIL, (to, v) -> to.imax = v.imax),
    /** Filmmaker Mode content */
    FILMMAKER("filmmaker", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.DETAIL, (to, v) -> to.filmmaker = v.filmmaker),
    /** the HDMI port's CEC, ARC and physical address */
    PORT_HW("port_hw", By.HAL, On.HDMI, Owner.PORT, ReadSpeed.ONCE, (to, v) -> {
        to.cec = v.cec;
        to.arc = v.arc;
        to.physicalAddress = v.physicalAddress;
    }),
    /** Dolby Vision picture mode: 0 bright, 1 dark */
    DV_MODE("dv_mode", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.DETAIL, (to, v) -> to.dvMode = v.dvMode),
    /** HGiG HDR game mode */
    HGIG("hgig", By.HAL, On.ANY, Owner.PROJECTOR, ReadSpeed.DETAIL, (to, v) -> to.hgig = v.hgig),
    /** HDR dynamic tone mapping switch */
    TONE_MAP("tone_map", By.HAL, On.ANY, Owner.PROJECTOR, ReadSpeed.DETAIL, (to, v) -> to.toneMap = v.toneMap),
    /** light source temperature in degrees C */
    TEMP_LIGHT("temp_light", By.HAL, On.ANY, Owner.PROJECTOR, ReadSpeed.DETAIL, (to, v) -> to.tempLight = v.tempLight),
    /** temperature inside the projector in degrees C */
    TEMP_SYSTEM("temp_system", By.HAL, On.ANY, Owner.PROJECTOR, ReadSpeed.DETAIL, (to, v) -> to.tempSystem = v.tempSystem),
    /**
     * the projector's picture mode as the menu reads it, its menu.json
     * option token; on the small card too, last line (as on the stock card)
     */
    PICTURE_MODE("picture_mode", By.HAL, On.ANY, Owner.PROJECTOR, ReadSpeed.CARD_SLOW, (to, v) -> to.pictureMode = v.pictureMode),
    /** motion smoothing (MEMC) as the menu reads it, its option token */
    MEMC("memc", By.HAL, On.ANY, Owner.PROJECTOR, ReadSpeed.DETAIL, (to, v) -> to.memc = v.memc),
    /**
     * the colour space line of the stock signal OSD, named with the menu's colour space words; one Color space row with the receiver's colorimetry
     * (SignalSheet), before the HDR kind as the stock OSD, on the small card too
     */
    COLOR_SPACE("color_space", By.HAL, On.HDMI, Owner.SIGNAL, ReadSpeed.CARD_SLOW, (to, v) -> {
        to.colorSpace = v.colorSpace;
        to.colorSpaceCode = v.colorSpaceCode;
    }),
    /**
     * colour format and chroma, bit depth, colorimetry and the range the signal asks for, from the HDMI receiver itself
     * (MStar /proc/utopia_mdb/HDMIRX through the image's root bridge lumen_hdmirx, HdmiRxBridge, HdmiRxInfo): no vendor
     * HAL call, its own pace and its own values (ReceiverReport). Only a model whose image ships the bridge lists it.
     */
    HDMI_FORMAT("hdmi_format", By.BRIDGE, On.HDMI, Owner.SIGNAL, ReadSpeed.CARD, (to, v) -> { }),
    /** Android display mode (Display.getMode) */
    SCREEN("screen", By.ANDROID, On.ANY, Owner.PROJECTOR, ReadSpeed.CARD, (to, v) -> {
        to.screenWidth = v.screenWidth;
        to.screenHeight = v.screenHeight;
        to.screenRate = v.screenRate;
    }),
    /**
     * the film a projector app plays: its size and its frame rate in mHz (GmTvManager 122 getVideoInfo: over the apps the
     * field holds mHz, over HDMI 1/100 Hz, see HDMI_INFO), read only where the model's signal.tsv lists it and shown only
     * with fresh playback evidence ({@link LocalVideo})
     */
    VIDEO("video", By.HAL, On.APPS, Owner.SIGNAL, ReadSpeed.CARD, (to, v) -> {
        to.videoWidth = v.videoWidth;
        to.videoHeight = v.videoHeight;
        to.videoRate = v.videoRate;
    }),
    /**
     * the panel's own timing in whole Hz (DisplayManager 57 getOutputTimingInfo verticalFreq: 119 or 120 while a 24p
     * film plays), read only where the model's signal.tsv lists it
     */
    PANEL("panel", By.HAL, On.APPS, Owner.SIGNAL, ReadSpeed.CARD, (to, v) -> to.panelRate = v.panelRate),
    /** where media sound goes (AudioManager) */
    AUDIO_OUT("audio_out", By.ANDROID, On.ANY, Owner.PROJECTOR, ReadSpeed.CARD, (to, v) -> to.audioOut = v.audioOut),
    /** the sound format setting (Settings.Global encoded_surround_output) */
    SOUND_FORMAT("sound_format", By.ANDROID, On.ANY, Owner.PROJECTOR, ReadSpeed.DETAIL, (to, v) -> to.soundFormat = v.soundFormat);

    /** Who answers: the vendor (counted by the budget), the image's root bridge (HdmiRxBridge, at its own pace) or Android. */
    public enum By { HAL, BRIDGE, ANDROID }

    /** The source on screen it is read for. Over the other one the same call shows an old signal, or speaks another unit. */
    public enum On { HDMI, APPS, ANY }

    /** Whose it is. A new signal makes a signal's value wrong, another HDMI port a port's; the projector's own stay. */
    enum Owner { SIGNAL, PORT, PROJECTOR }

    /** What the vendor answers. */
    static final Set<SignalItem> HAL = Collections.unmodifiableSet(EnumSet.copyOf(Arrays.stream(values()).filter(i -> i.by == By.HAL).toList()));

    public final String token;
    public final By by;
    public final On on;
    final Owner owner;
    public final ReadSpeed speed;
    /** Takes this item's fields of the second values into the first. */
    final BiConsumer<SignalValues, SignalValues> copy;

    SignalItem(String token, By by, On on, Owner owner, ReadSpeed speed, BiConsumer<SignalValues, SignalValues> copy) {
        this.token = token;
        this.by = by;
        this.on = on;
        this.owner = owner;
        this.speed = speed;
        this.copy = copy;
    }

    /** true = read for the small card too, false = only while the full panel is open */
    public boolean card() { return speed == ReadSpeed.CARD || speed == ReadSpeed.CARD_SLOW; }

    /** It means something for the source on screen: an HDMI input, or the projector's apps ({@code hdmi} false). */
    boolean suits(boolean hdmi) { return on == On.ANY || on == (hdmi ? On.HDMI : On.APPS); }

    public static SignalItem of(String token) {
        for (SignalItem i : values()) if (i.token.equals(token)) return i;
        return null;
    }
}
