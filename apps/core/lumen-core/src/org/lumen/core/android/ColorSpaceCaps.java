// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lumen.core.ColorSpaceCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.netapi.Projector;
import org.lumen.signal.HdmiRxBridge;
import org.lumen.signal.HdmiRxInfo;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalPanel;
import org.lumen.signal.SignalReader;
import org.lumen.signal.SignalValues;

/**
 * Core's capability "colorspace" (Core API 12, ColorSpaceCap) and the event EV_SIGNAL on the projector app, one for
 * every family: the reads are the signal panel's own (its reader: the HDR type, the colour space the vendor reads from
 * the source's AVI InfoFrame, the input's size, the game flag), the colour space is the menu's row {@link #FEATURE}
 * written through the menu engine, so every stock refusal and the read-back of the row hold. It is offered only where
 * the unit has both halves on its stock: the row (with the BT.2020 and BT.709 values) and a label of the source's colour
 * space. No vendor call of its own.
 *
 * <p>The label is the vendor's (reader item COLOR_SPACE, GmTvManager 204) where the stock has the call. A family whose
 * stock has none but whose image carries the HDMI receiver bridge (the model's signal rows have HDMI_FORMAT) and that
 * handed Core its own colour space control ({@link #family}: the Z9X and the HB, whose colour space is the professional
 * picture page, not a menu row) takes it from the receiver's report of the AVI InfoFrame
 * ({@link HdmiRxInfo#colorSpaceLabel}), for the input and the picture size the HAL reports now, never a stale or another
 * input's answer.
 */
final class ColorSpaceCaps {
    static final String TAG = "LumenColorSpace";
    /** The menu's colour space row, picture mode row and the Boost toggle of the light row (lumen-menu FeatureId). */
    static final String FEATURE = "picture.gamut", MODE = "picture.mode", BOOST = "boost";
    /** One fresh read at most every 400 ms: the module's two reads are 500 ms apart. */
    static final long MIN_MS = 400;
    /** The vendor's colour space codes the label carries (stock OSD): 1 BT.2020, 2 DCI-P3, 3 BT.709. */
    private static final Set<SignalItem> READ = EnumSet.of(SignalItem.HDR, SignalItem.COLOR_SPACE, SignalItem.HDMI_INFO,
            SignalItem.GAME);

    private static volatile ColorSpaceCap.Path sFamily;

    private ColorSpaceCaps() {}

    /** A family's own colour space control (LumenCore.colorSpace), before install. */
    static void family(ColorSpaceCap.Path path) {
        sFamily = path;
    }

    /** LumenCore.start: the capability, and the vendor's signal events as EV_SIGNAL for modules. */
    static void install() {
        ColorSpaceCap cap = new ColorSpaceCap(new MenuUnit(sFamily), SystemClock::uptimeMillis);
        LumenCore.capability(CoreProtocol.CAP_COLOR_SPACE, cap);
        SignalPanel.addEventListener((type, msg) -> LumenCore.event(CoreProtocol.EV_SIGNAL, type + ":" + msg));
        SignalPanel.setAutoSpace(cap::autoToken);           // the panel's "BT.2020 (Auto)"
    }

    /** The menu's colour space row, or the family's own control, over the signal panel's reader. */
    static final class MenuUnit implements ColorSpaceCap.Unit {
        private final ColorSpaceCap.Path family;
        private volatile List<String> options;
        private HdmiRxInfo rx;
        private long rxAt = Long.MIN_VALUE;

        MenuUnit(ColorSpaceCap.Path family) {
            this.family = family;
        }

        /**
         * The menu engine on the menu's thread (CoreHolder.engine, MenuThread): getting it builds the menu on its first
         * use, and Core's capabilities are asked on binder threads (a module's first OP_CAPS lists the options of this
         * one). A menu that did not build is no engine now: the row is not there yet, the next ask tries again.
         */
        private static Projector engine() {
            try {
                return CoreHolder.engine();
            } catch (RuntimeException e) {
                Log.w(TAG, "menu engine: " + e);
                return null;
            }
        }

        /**
         * The row's tokens when the model has the row (or the family its control), BT.2020 and BT.709 on it, and a label
         * to read: the reader's colour space item, or the receiver's report for a family control.
         */
        @Override public List<String> options() {
            List<String> o = options;
            if (o != null) return o;
            SignalReader r = SignalPanel.reader();
            if (r == null) return Collections.emptyList();
            boolean vendorLabel = r.items().contains(SignalItem.COLOR_SPACE);
            boolean receiverLabel = family != null && SignalPanel.reader() != null
                    && SignalPanel.reader().items().contains(SignalItem.HDMI_FORMAT);
            if (!vendorLabel && !receiverLabel) return Collections.emptyList();
            List<String> found = new ArrayList<>();
            if (family != null) {
                found.addAll(family.options());
            } else {
                Projector p = engine();
                if (p == null) return Collections.emptyList();
                try {
                    for (Projector.Feature f : p.features()) if (FEATURE.equals(f.id)) found.addAll(f.options);
                } catch (RuntimeException e) {
                    Log.w(TAG, "features: " + e);
                    return Collections.emptyList();
                }
            }
            o = found.contains("bt2020") && found.contains("bt709") ? Collections.unmodifiableList(found)
                    : Collections.<String>emptyList();
            options = o;
            return o;
        }

        @Override public ColorSpaceCap.Facts read(boolean withValue) throws Exception {
            SignalReader r = SignalPanel.reader();
            ColorSpaceCap.Facts f = new ColorSpaceCap.Facts();
            if (r == null) return f;
            List<SignalItem> items = new ArrayList<>();
            for (SignalItem i : r.items()) if (READ.contains(i) && i.hal) items.add(i);
            int port = r.hdmiPort();
            f.port = port;
            if (port <= 0) return f;                          // the internal player and the home screen are never read
            SignalValues v = ReadingCaps.await(cb -> r.read(items, port, cb::accept));
            if (v != null) {
                f.present = v.width > 0 && v.height > 0;
                f.hdrType = v.hdrType;
                f.label = v.colorSpaceCode;
                f.game = Boolean.TRUE.equals(v.game);
                if (f.label == null && family != null && f.present) f.label = receiverLabel(port, v);
            }
            if (withValue) {
                if (family != null) {
                    String[] now = family.state();
                    f.value = now == null ? null : now[0];
                    f.mode = now == null || now.length < 2 ? null : now[1];
                    f.switchable = family.switchable();
                } else {
                    Projector p = engine();
                    if (p != null) {
                        Map<String, String> now = p.read();
                        f.value = now.get(FEATURE);
                        f.mode = now.get(MODE);
                        // the light read says Boost (the 5-segment lens mode) where the stock tree has that step
                        String boost = now.get(BOOST);
                        f.switchable = boost == null ? null : !"on".equals(boost);
                    }
                }
            }
            return f;
        }

        /**
         * The label of the source in the vendor's numbering from the receiver's own report of the AVI InfoFrame (the
         * image's bridge, one read per the family's gap), only when it is the HDMI input on screen and the picture size
         * the HAL reports; null = not told (the module never writes on it).
         */
        private synchronized Integer receiverLabel(int input, SignalValues v) {
            try {
                long now = SystemClock.uptimeMillis();
                if (rx == null || rxAt == Long.MIN_VALUE || now - rxAt >= family.receiverMs()) {
                    rx = HdmiRxBridge.readNow();
                    rxAt = SystemClock.uptimeMillis();
                }
            } catch (Exception e) {
                Log.w(TAG, "receiver: " + e);
                rx = null;
                return null;
            }
            int want = SignalPanel.rxPort(input);
            HdmiRxInfo i = rx;
            if (i == null || !i.usable() || want < 0 || i.port != want || !i.sameSize(v.width, v.height)) return null;
            return i.colorSpaceLabel();
        }

        @Override public String write(String token) throws Exception {
            if (family != null) return family.write(token);
            Projector p = engine();
            if (p == null) return CoreProtocol.COLORSPACE_VENDOR;
            Projector.Outcome o = p.set(FEATURE, token);
            if (o.kind == Projector.Outcome.Kind.DONE) return null;
            return o.kind == Projector.Outcome.Kind.REFUSED && o.reason != null ? o.reason : CoreProtocol.COLORSPACE_VENDOR;
        }

        @Override public long minMs() { return MIN_MS; }
    }
}
