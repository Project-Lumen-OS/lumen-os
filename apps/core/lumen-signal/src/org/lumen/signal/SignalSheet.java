// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What the panel draws, built from the values alone (no Android): the small card's lines and the full panel's
 * sections, each a list of rows. Every row is described once, with its label, its value and its condition: one whose item
 * this model does not read, that the source on screen does not have, or whose value did not come is null, and
 * {@link #present} leaves it out. Sizes and rates read "3840×2160 @ 23.976 Hz" everywhere. Pure, host tested.
 */
public final class SignalSheet {
    /** One line of the full panel: a section header (label only, section = true) or label and value. */
    public record Row(boolean section, String key, String label, String value, String small, RowTone tone) {
        /** The same without its note. */
        private Row bare() { return new Row(section, key, label, value, null, tone); }

        @Override public String toString() {
            return section ? "[" + label + "]" : label + " = " + value + (small == null ? "" : " (" + small + ")")
                    + (tone == RowTone.PLAIN ? "" : " " + tone);
        }
    }

    /** A badge of the full panel (HDR kind, HDMI mode, ALLM, VRR, FreeSync, IMAX, Filmmaker); accent = HDR. */
    public record Chip(String text, boolean accent) {
        @Override public String toString() { return accent ? "*" + text : text; }
    }

    /** The menu feature ids of the rows the panel shares with the menu (named with the menu's own words). */
    static final String MENU_PICTURE_MODE = "picture.mode", MENU_MEMC = "picture.memc", MENU_GAMUT = "picture.gamut";

    /** Fixed badge names (brands, not translated). */
    static final String ALLM = "ALLM", VRR = "VRR", FREESYNC = "FreeSync", IMAX = "IMAX Enhanced",
            FILMMAKER = "Filmmaker Mode";

    /** "HDMI 1" or "Projector apps"; the big line of the card, "3840×2160 @ 23.976 Hz" (null when nothing to say). */
    public final String port, big;
    public final List<Chip> chips;
    public final Judder judder;
    /** the warning of {@link Judder#JUDDER} in words, else null */
    public final String verdict;
    /** The full panel: each section's header and its rows. */
    public final List<Row> rows = new ArrayList<>();
    /**
     * The small card's lines under the input line, in this order: aspect, colour format and chroma,
     * range, colorimetry, bit depth, HDR kind, then the picture mode (last, as on the stock card). A line this model
     * cannot read is not there (colour format, colorimetry and bit depth only where the image has the HDMI receiver
     * bridge, HDMI_FORMAT).
     */
    public final List<Row> cardRows;

    private final Signal v;
    private final Set<SignalItem> items;
    private final SignalText.Words w;
    /** an HDMI input is on screen; it has a picture */
    private final boolean hdmi, input;
    /** the receiver's own report, only of the signal on screen now (ReceiverReport drops old or foreign answers), else one that tells nothing */
    private final HdmiRxInfo rx;
    /** the HDR kind: the vendor's, or the HDR packet's where the vendor says SDR (SignalFormat.hdrType) */
    private final Integer hdrType;

    /**
     * The sheet for {@code v}: {@code items} = what this model reads (HAL items of its items.tsv and the reader,
     * plus the Android items); {@code autoSpace}: the colour space Auto colour space stands for now (Lumen Core's
     * colorspace capability: a menu option token of "picture.gamut"), null = Auto does not steer it.
     */
    SignalSheet(Signal v, String autoSpace, Set<SignalItem> items, SignalText.Words w) {
        this.v = v;
        this.items = items;
        this.w = w;
        hdmi = v.port > 0;
        input = reads(SignalItem.HDMI_INFO) && v.hasInput();
        rx = input && v.receiver != null && reads(SignalItem.HDMI_FORMAT) ? v.receiver : new HdmiRxInfo();
        hdrType = read(SignalItem.HDR, SignalFormat.hdrType(v.vendorHdr, rx));

        port = hdmi ? w.get(SignalText.PORT_HDMI, v.port) : w.get(SignalText.PORT_APPS);
        big = big();
        judder = input && readsChip() ? Judder.of(v.rate, v.chipRate) : Judder.UNKNOWN;
        verdict = judder == Judder.JUDDER ? w.get(SignalText.VERDICT_JUDDER, number(v.chipRate), number(v.rate)) : null;

        String mode = SignalFormat.edidKey(hdmiMode());
        Boolean allm = read(SignalItem.ALLM, v.allm), vrr = read(SignalItem.VRR, v.vrr),
                freesync = read(SignalItem.FREESYNC, v.freesync), imax = read(SignalItem.IMAX, v.imax),
                filmmaker = read(SignalItem.FILMMAKER, v.filmmaker);
        chips = present(chip(word(SignalFormat.hdrKey(hdrType)), SignalFormat.isHdr(hdrType)),
                chip(SignalText.EDID_AUTO.equals(mode) ? null : word(mode), false),
                badge(IMAX, imax), badge(FILMMAKER, filmmaker), badge(ALLM, allm), badge(VRR, vrr), badge(FREESYNC, freesync));

        Row aspect = aspect();
        Row format = row(SignalText.R_COLOR_FORMAT, SignalFormat.colorFormat(rx.format));
        Row range = row(SignalText.R_RANGE, word(read(SignalItem.RANGE, SignalFormat.rangeKey(v.range, rx.quant))));
        Row space = colorSpace(hdmi ? option(MENU_GAMUT, autoSpace) : null, autoSpace);
        Row depth = row(SignalText.R_DEPTH, rx.depth > 0 ? w.get(SignalText.DEPTH_BITS, rx.depth) : null);
        Row hdr = hdr();
        // the picture mode and motion smoothing as the menu reads and names them (over apps too)
        Row picture = menuRow(SignalItem.PICTURE_MODE, MENU_PICTURE_MODE, v.pictureMode);
        Row memc = menuRow(SignalItem.MEMC, MENU_MEMC, v.memc);
        // Over the apps, the film (only where the model reads it, and "unknown" until it is trustworthy: LocalVideo),
        // Android's screen and the panel's own timing, each on its own labelled row. The card has no big mode line there:
        // Android's display mode (1920x1080 at 60 Hz) is the screen's, not the film's, and where no film can stand beside
        // it, it is left to the full panel. Testers took it for the size of their 4K files.
        Row video = row(SignalText.R_VIDEO, read(SignalItem.VIDEO, film()));
        Row screen = row(SignalText.R_SCREEN, hdmi || v.screenWidth <= 0 ? null
                : read(SignalItem.SCREEN, mode(v.screenWidth, v.screenHeight, v.screenRate)));
        Row panel = row(SignalText.R_PANEL, read(SignalItem.PANEL, orUnknown(SignalText.HZ, v.panelRate)));

        cardRows = present(aspect, format, range, bare(space), depth, bare(hdr), video, reads(SignalItem.VIDEO) ? screen : null, panel, picture);

        section(SignalText.SEC_INPUT,
                row(SignalText.R_SOURCE, hdmi ? null : w.get(SignalText.SOURCE_APPS)),
                input(), link(),
                row(SignalText.R_DEVICE, SignalFormat.device(rx.sourceVendor, rx.sourceProduct), word(kindKey(rx.sourceKind))),
                aspect, format, range, space, depth, hdr, mastering(), light(),
                flag(SignalText.R_IMAX, imax, SignalText.YES, SignalText.NO),
                flag(SignalText.R_FILMMAKER, filmmaker, SignalText.YES, SignalText.NO),
                row(SignalText.R_EDID, word(mode)), hdmiPort(),
                flag(SignalText.R_ALLM, allm, SignalText.YES, SignalText.NO),
                onOff(SignalText.R_VRR, vrr), onOff(SignalText.R_FREESYNC, freesync),
                video, screen);
        section(SignalText.SEC_PROJECTOR, picture, memc,
                panel != null ? panel : onChip(),              // the model's own panel timing replaces the chip read over the apps
                cadence(),
                onOff(SignalText.R_GAME_MODE, read(SignalItem.GAME, v.game)),
                onOff(SignalText.R_HGIG, read(SignalItem.HGIG, v.hgig)),
                onOff(SignalText.R_TONE_MAP, read(SignalItem.TONE_MAP, v.toneMap)),
                row(SignalText.R_DV_MODE, SignalFormat.isDolby(v.vendorHdr) ? word(SignalFormat.dvKey(read(SignalItem.DV_MODE, v.dvMode))) : null),
                degrees(SignalText.R_TEMP_LIGHT, read(SignalItem.TEMP_LIGHT, v.tempLight)),
                degrees(SignalText.R_TEMP_SYSTEM, read(SignalItem.TEMP_SYSTEM, v.tempSystem)));
        section(SignalText.SEC_SOUND,
                row(SignalText.R_OUT, word(SignalFormat.outKey(read(SignalItem.AUDIO_OUT, v.audioOut)))),
                row(SignalText.R_SOUND_FORMAT, word(SignalFormat.soundFormatKey(read(SignalItem.SOUND_FORMAT, v.soundFormat)))));
    }

    /** The rows of the full panel without the section headers (tests, logs). */
    public List<Row> valueRows() { return rows.stream().filter(r -> !r.section).toList(); }

    // ------------------------------------------------------------------ what may be said

    /** This model reads {@code i}, and the source on screen has it. */
    private boolean reads(SignalItem i) { return items.contains(i) && i.suits(hdmi); }

    private <T> T read(SignalItem i, T value) { return reads(i) ? value : null; }

    private boolean readsChip() { return (reads(SignalItem.CHIP) || reads(SignalItem.CHIP_RATE)) && v.chipRate.known(); }

    // ------------------------------------------------------------------ the rows that take more than a word

    /** The input's size and rate; nothing there is an answer, a vendor that did not answer (yet) says nothing about the signal. */
    private String big() {
        if (input) {
            String size = SignalFormat.size(v.width, v.height) + (Boolean.TRUE.equals(v.interlaced) ? "i" : "");
            return SignalFormat.mode(size, v.rate.known() ? hz(v.rate) : v.vrrMoving ? VRR : null);
        }
        return read(SignalItem.HDMI_INFO, w.get(v.answered(SignalItem.HDMI_INFO) ? SignalText.NO_SIGNAL : SignalText.UNKNOWN));
    }

    private Row input() {
        String scan = !input || v.interlaced == null ? null : w.get(v.interlaced ? SignalText.INTERLACED : SignalText.PROGRESSIVE);
        return row(SignalText.R_INPUT, big, scan, input ? RowTone.PLAIN : RowTone.WARN);
    }

    /** "HDMI (FRL 8 Gbit/s × 4)", "HDMI (TMDS, HDMI 2.0)", "DVI"; the note is the receiver's. */
    private Row link() {
        if (!input || v.dvi == null) return null;
        if (v.dvi) return row(SignalText.R_LINK, w.get(SignalText.LINK_DVI));
        String how = rx.link == null ? null : switch (rx.link) {
            case HdmiRxInfo.LINK_FRL -> w.get(SignalText.LINK_FRL, rx.frlGbps, rx.frlLanes);
            case HdmiRxInfo.LINK_TMDS20 -> w.get(SignalText.LINK_TMDS20);
            default -> w.get(SignalText.LINK_TMDS);
        };
        return row(SignalText.R_LINK, w.get(SignalText.LINK_HDMI), how);
    }

    /**
     * The signal's aspect from its size ("16:9"), the setting beside it when read ("setting Auto"); only the setting
     * when the size does not tell the aspect (standard definition, where the AVI InfoFrame may).
     */
    private Row aspect() {
        if (!input) return null;
        String own = SignalFormat.aspectOf(v.width, v.height), set = read(SignalItem.ASPECT, v.aspectSetting);
        if (own == null) own = rx.aspect;
        if (SignalFormat.ASPECT_AUTO.equals(set)) set = w.get(SignalText.ASPECT_AUTO);
        else if (SignalFormat.ASPECT_ORIGINAL.equals(set)) set = w.get(SignalText.ASPECT_ORIGINAL);
        if (own == null) return row(SignalText.R_ASPECT, set);
        return row(SignalText.R_ASPECT, own, set == null ? null : w.get(SignalText.ASPECT_SETTING, set));
    }

    /**
     * One row for what the receiver and the vendor read. The stock OSD's colour space (a vendor read, HDMI only, the menu's
     * gamut words) is the vendor's reading of the same AVI colorimetry: alone where the receiver did not tell, and a note
     * where it names another standard. {@code auto}: Auto colour space (a Store module) stands for this one now, "BT.2020
     * (Auto)" like Auto range, and what the source says stays as a note when it is another one.
     */
    private Row colorSpace(String auto, String autoSpace) {
        String seen = SignalFormat.colorimetry(rx.colorimetry), vendor = read(SignalItem.COLOR_SPACE, option(MENU_GAMUT, v.colorSpace)),
                source = seen != null ? seen : vendor;
        List<String> notes = new ArrayList<>();
        if (auto != null && source != null && !auto.equals(source) && !SignalFormat.sameSpace(rx.colorimetry, autoSpace)) {
            notes.add(w.get(SignalText.COLOR_SOURCE, source));
        }
        if (seen != null && rx.colorimetryDefault) notes.add(w.get(SignalText.COLOR_DEFAULT));
        if (seen != null && vendor != null && !SignalFormat.sameSpace(rx.colorimetry, v.colorSpace)) {
            notes.add(w.get(SignalText.COLOR_PROJECTOR, vendor));
        }
        return row(SignalText.R_COLORIMETRY, auto != null ? w.get(SignalText.COLOR_AUTO, auto) : source,
                notes.isEmpty() ? null : String.join(", ", notes));
    }

    /** The HDR kind; where the packet names another one than the vendor, the vendor's word is the note. */
    private Row hdr() {
        String shown = word(SignalFormat.hdrKey(hdrType)), vendor = word(SignalFormat.hdrKey(v.vendorHdr));
        return row(SignalText.R_HDR, shown, vendor == null || vendor.equals(shown) ? null : w.get(SignalText.COLOR_PROJECTOR, vendor));
    }

    /** The HDR packet's static metadata counts only beside an HDR kind and a PQ packet. */
    private boolean pq() { return SignalFormat.isHdr(hdrType) && rx.eotf == InfoFrames.EOTF_PQ; }

    private Row mastering() {
        if (!pq() || rx.masterMax <= 0) return null;
        String max = w.get(SignalText.NITS, rx.masterMax), primaries = SignalFormat.colorimetry(rx.masterPrimaries);
        return row(SignalText.R_MASTERING, primaries == null ? max : max + ", " + primaries,
                rx.masterMin > 0 ? w.get(SignalText.MASTER_MIN, SignalFormat.minNits(rx.masterMin, w.decimal())) : null);
    }

    /** MaxCLL and MaxFALL, the ones the source told. */
    private Row light() {
        if (!pq()) return null;
        return row(SignalText.R_LIGHT, rx.maxCll > 0 && rx.maxFall > 0 ? w.get(SignalText.LIGHT_BOTH, rx.maxCll, rx.maxFall)
                : rx.maxCll > 0 ? w.get(SignalText.LIGHT_CLL, rx.maxCll)
                : rx.maxFall > 0 ? w.get(SignalText.LIGHT_FALL, rx.maxFall) : null);
    }

    /** The HDMI mode's token: the stock setting, but an FRL link is HDMI 2.1, also where the setting is not read (SignalFormat.hdmiMode). */
    private String hdmiMode() { return SignalFormat.hdmiMode(read(SignalItem.EDID, v.edid), rx.link); }

    /** "CEC, ARC" / "CEC" / "ARC" / "without CEC and ARC", with the CEC address. */
    private Row hdmiPort() {
        if (!reads(SignalItem.PORT_HW) || v.cec == null || v.arc == null) return null;
        List<String> has = present(v.cec ? w.get(SignalText.PORT_CEC) : null, v.arc ? w.get(SignalText.PORT_ARC) : null);
        String address = SignalFormat.physical(v.physicalAddress);
        return row(SignalText.R_PORT, has.isEmpty() ? w.get(SignalText.PORT_PLAIN) : String.join(", ", has),
                address == null ? null : w.get(SignalText.PORT_ADDRESS, address));
    }

    private Row onChip() {
        if (!readsChip()) return null;
        return row(SignalText.R_CHIP, v.chipWidth > 0 && v.chipHeight > 0 ? mode(v.chipWidth, v.chipHeight, v.chipRate) : hz(v.chipRate));
    }

    /** What is proven of the film: its size and rate, or one of them. */
    private String film() {
        String size = v.videoSize == null ? null : SignalFormat.size(v.videoSize.width(), v.videoSize.height());
        return size == null ? orUnknown(SignalText.FPS, v.videoRate)
                : SignalFormat.mode(size, v.videoRate.known() ? w.get(SignalText.FPS, number(v.videoRate)) : null);
    }

    private Row cadence() {
        return switch (judder) {
            case SMOOTH -> row(SignalText.R_CADENCE, w.get(SignalText.CADENCE_SMOOTH), null, RowTone.OK);
            case JUDDER -> row(SignalText.R_CADENCE, w.get(SignalText.CADENCE_JUDDER), null, RowTone.WARN);
            case UNKNOWN -> null;
        };
    }

    /** CTA-861 source information of the SPD InfoFrame: the kinds a projector meets, null for the rest. */
    private static String kindKey(int kind) {
        return switch (kind) {
            case 1 -> SignalText.KIND_STB;
            case 2 -> SignalText.KIND_DVD;
            case 8 -> SignalText.KIND_GAME;
            case 9 -> SignalText.KIND_PC;
            case 10 -> SignalText.KIND_BLURAY;
            case 13 -> SignalText.KIND_PLAYER;
            default -> null;
        };
    }

    // ------------------------------------------------------------------ words

    private String word(String key) { return key == null ? null : w.get(key); }

    private String option(String feature, String token) { return token == null ? null : w.menuOption(feature, token); }

    private String number(Rate r) { return r.text(w.decimal()); }

    private String hz(Rate r) { return w.get(SignalText.HZ, number(r)); }

    private String orUnknown(String unit, Rate r) { return r.known() ? w.get(unit, number(r)) : w.get(SignalText.UNKNOWN); }

    private String mode(int width, int height, Rate r) { return SignalFormat.mode(SignalFormat.size(width, height), r.known() ? hz(r) : null); }

    // ------------------------------------------------------------------ rows

    /** What there is of {@code all}, in this order. */
    @SafeVarargs
    private static <T> List<T> present(T... all) {
        List<T> out = new ArrayList<>(Arrays.asList(all));
        out.removeIf(Objects::isNull);
        return out;
    }

    private void section(String key, Row... all) {
        List<Row> there = present(all);
        if (there.isEmpty()) return;
        rows.add(new Row(true, key, w.get(key), null, null, RowTone.PLAIN));
        rows.addAll(there);
    }

    private Row row(String key, String value) { return row(key, value, null); }

    private Row row(String key, String value, String small) { return row(key, value, small, RowTone.PLAIN); }

    private Row row(String key, String value, String small, RowTone tone) {
        return value == null ? null : new Row(false, key, w.get(key), value, small, tone);
    }

    private static Row bare(Row r) { return r == null ? null : r.bare(); }

    /** A row named and valued with the menu's own words; none when not read or the menu has no word for it. */
    private Row menuRow(SignalItem i, String feature, String token) {
        String label = w.menuTitle(feature), value = read(i, option(feature, token));
        return label == null || value == null ? null : new Row(false, i.token, label, value, null, RowTone.PLAIN);
    }

    private Row flag(String key, Boolean on, String yes, String no) {
        return on == null ? null : row(key, w.get(on ? yes : no), null, on ? RowTone.OK : RowTone.PLAIN);
    }

    private Row onOff(String key, Boolean on) { return flag(key, on, SignalText.ON, SignalText.OFF); }

    private Row degrees(String key, Integer c) { return row(key, c == null ? null : w.get(SignalText.DEGREES, c)); }

    private static Chip chip(String text, boolean accent) { return text == null ? null : new Chip(text, accent); }

    private static Chip badge(String name, Boolean on) { return chip(Boolean.TRUE.equals(on) ? name : null, false); }
}
