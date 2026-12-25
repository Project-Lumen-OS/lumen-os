// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.EnumMap;
import java.util.Map;

/**
 * What is known of the picture on screen at one moment ({@link SignalState#now}). Immutable, so every thread may keep one.
 * Everything in it belongs to one signal ({@link #generation}); an empty field is not known, {@link #answered} tells "the
 * vendor says nothing is there" from "not read yet, or it did not answer".
 *
 * <p>Three rates, three fields, never one for the other: {@link #rate} is the HDMI input's (the nominal one),
 * {@link #videoRate} the film's of an app, {@link #panelRate} the panel's own; beside them the chip's and Android's.
 */
public final class Signal {
    /** HDMI port on screen (1..n), 0 = apps */
    public final int port;
    /** one number per signal: a new input, a new format or a new session of the clients is another one */
    public final long generation;
    /** the HDMI input: size, scan, HDMI or DVI; 0 / null over the apps and without a signal */
    public final int width, height;
    public final Boolean interlaced, dvi;
    /** the input's rate that may be shown (the table rate the reads agree on), unknown while a new one waits; the last read */
    public final Rate rate, measuredRate;
    /** VRR runs and the reads move: there is no one rate */
    public final boolean vrrMoving;
    /** the HDR kind as the vendor reads it (SignalFormat.hdrKey) */
    public final Integer vendorHdr;
    public final int chipWidth, chipHeight;
    public final Rate chipRate;
    public final String range, edid, aspectSetting;
    public final Boolean allm, vrr, freesync, imax, filmmaker, game, hgig, toneMap, cec, arc;
    public final int physicalAddress;
    public final Integer dvMode;
    public final String pictureMode, memc, colorSpace;
    public final Integer colorSpaceCode;
    public final Integer tempLight, tempSystem;
    public final int screenWidth, screenHeight;
    /** Android's display mode, never the content's rate */
    public final Rate screenRate;
    /** over the apps: the film's frame rate, only while it is proven (LocalVideo), and the panel's own timing */
    public final Rate videoRate, panelRate;
    public final String audioOut, soundFormat;
    /** the HDMI receiver's own report of this very signal, null = none (ReceiverReport) */
    public final HdmiRxInfo receiver;
    /** when each item was answered (uptime ms) */
    private final Map<SignalItem, Long> answered;

    /** What {@code v} tells, with the rates that may be shown in place of the raw ones. */
    Signal(long generation, SignalValues v, Rate rate, boolean vrrMoving, Rate videoRate, Rate panelRate, HdmiRxInfo receiver,
            Map<SignalItem, Long> answered) {
        this.generation = generation;
        this.port = v.port;
        this.width = v.width;
        this.height = v.height;
        this.interlaced = v.interlaced;
        this.dvi = v.dvi;
        this.rate = rate;
        this.measuredRate = v.rate;
        this.vrrMoving = vrrMoving;
        this.vendorHdr = v.hdrType;
        this.chipWidth = v.chipWidth;
        this.chipHeight = v.chipHeight;
        this.chipRate = v.chipRate;
        this.range = v.range;
        this.edid = v.edid;
        this.aspectSetting = v.aspectSetting;
        this.allm = v.allm;
        this.vrr = v.vrr;
        this.freesync = v.freesync;
        this.imax = v.imax;
        this.filmmaker = v.filmmaker;
        this.game = v.game;
        this.hgig = v.hgig;
        this.toneMap = v.toneMap;
        this.cec = v.cec;
        this.arc = v.arc;
        this.physicalAddress = v.physicalAddress;
        this.dvMode = v.dvMode;
        this.pictureMode = v.pictureMode;
        this.memc = v.memc;
        this.colorSpace = v.colorSpace;
        this.colorSpaceCode = v.colorSpaceCode;
        this.tempLight = v.tempLight;
        this.tempSystem = v.tempSystem;
        this.screenWidth = v.screenWidth;
        this.screenHeight = v.screenHeight;
        this.screenRate = v.screenRate;
        this.videoRate = videoRate;
        this.panelRate = panelRate;
        this.audioOut = v.audioOut;
        this.soundFormat = v.soundFormat;
        this.receiver = receiver;
        this.answered = new EnumMap<>(SignalItem.class);
        this.answered.putAll(answered);
    }

    /** An input with a picture. */
    public boolean hasInput() { return width > 0 && height > 0 && (rate.known() || measuredRate.known()); }

    /** The HDR kind to name: the vendor's, or the receiver's HDR packet where the vendor missed it (SignalFormat.hdrType). */
    public Integer hdrType() { return SignalFormat.hdrType(vendorHdr, receiver); }

    /** The vendor answered {@code i} for this signal, be it "nothing there". */
    public boolean answered(SignalItem i) { return answered.containsKey(i); }

    /** When {@code i} was answered (uptime ms), -1 = not for this signal. */
    public long answeredAt(SignalItem i) {
        Long t = answered.get(i);
        return t == null ? -1 : t;
    }
}
