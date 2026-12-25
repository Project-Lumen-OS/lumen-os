// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.lumen.core.ColorSpaceCap;
import org.lumen.core.ColorSpaceFacts;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.netapi.Projector;
import org.lumen.signal.SignalPanel;
import org.lumen.signal.SignalState;

/**
 * Core's capability "colorspace" (Core API 12, ColorSpaceCap) and the event EV_SIGNAL on the projector app, one for
 * every family: what the source sends is the projector's one signal state's ({@link ColorSpaceFacts}), the colour space is
 * the menu's row {@link #FEATURE} written through the menu engine, so every stock refusal and the read-back of the row
 * hold. It is offered only where the unit has both halves: the row (with the BT.2020 and BT.709 values), or the control a
 * family handed to Core ({@link #family}: the Z9X, the RS 20 and the HB, whose colour space is the professional picture
 * page, not a menu row), and a label of the source's colour space. No vendor call of its own.
 */
final class ColorSpaceCaps {
    static final String TAG = "LumenColorSpace";
    /** The menu's colour space row, picture mode row and the Boost toggle of the light row (lumen-menu FeatureId). */
    static final String FEATURE = "picture.gamut", MODE = "picture.mode", BOOST = "boost";
    /** One fresh read at most every 400 ms: the module's two reads are 500 ms apart. */
    static final long MIN_MS = 400;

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

    /** The menu's colour space row, or the family's own control, beside what the source sends. */
    static final class MenuUnit implements ColorSpaceCap.Unit {
        private final ColorSpaceCap.Path family;
        private volatile List<String> options;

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
         * to read.
         */
        @Override public List<String> options() {
            List<String> o = options;
            if (o != null) return o;
            if (!ColorSpaceFacts.labelled(SignalState.running(), family != null)) return Collections.emptyList();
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
            ColorSpaceCap.Facts f = ColorSpaceFacts.read(SignalState.running(), family != null);
            if (f.port <= 0) return f;                        // the internal player and the home screen are never read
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
