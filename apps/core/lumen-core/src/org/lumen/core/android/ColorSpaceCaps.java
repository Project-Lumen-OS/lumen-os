// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.os.SystemClock;

import java.util.List;
import java.util.Map;

import org.lumen.core.ColorSpaceCap;
import org.lumen.core.ColorSpaceFacts;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;
import org.lumen.projector.panel.MenuController;
import org.lumen.signal.SignalPanel;
import org.lumen.signal.SignalState;

/**
 * Core's capability "colorspace" (Core API 12, ColorSpaceCap) and the event EV_SIGNAL on the projector app, one for
 * every family: what the source sends is the projector's one signal state's ({@link ColorSpaceFacts}), the colour space is
 * the menu's row {@link #FEATURE} written through the menu engine, so every stock refusal and the read-back of the row
 * hold. It is offered only where the unit has both halves: the row (with the BT.2020 and BT.709 values), or the control a
 * family handed to Core ({@link #family}, whose stock closes the row in the AI picture
 * modes), and a label of the source's colour space. No vendor call of its own.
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
    static void install(Context app) {
        ColorSpaceCap cap = new ColorSpaceCap(new MenuUnit(app, sFamily), SystemClock::uptimeMillis);
        LumenCore.capability(CoreProtocol.CAP_COLOR_SPACE, cap);
        SignalPanel.addEventListener((type, msg) -> LumenCore.event(CoreProtocol.EV_SIGNAL, type + ":" + msg));
        SignalPanel.setAutoSpace(cap::autoToken);           // the panel's "BT.2020 (Auto)"
    }

    /** The menu's colour space row, or the family's own control, beside what the source sends. */
    static final class MenuUnit implements ColorSpaceCap.Unit {
        private final Context app;
        private final ColorSpaceCap.Path family;
        private final MenuRow row = new MenuRow(TAG, FEATURE);
        /** Out of the menu profile of the model at the first question, which is not at the start of the app. */
        private Boolean inGame;

        MenuUnit(Context app, ColorSpaceCap.Path family) {
            this.app = app;
            this.family = family;
        }

        /**
         * The row's tokens when the model has the row (or the family its control), BT.2020 and BT.709 on it, and a label
         * to read.
         */
        @Override public List<String> options() {
            if (!ColorSpaceFacts.labelled(SignalState.running(), family != null)) return List.of();
            List<String> found = family != null ? family.options() : row.options();
            return found.contains("bt2020") && found.contains("bt709") ? found : List.of();
        }

        @Override public ColorSpaceCap.Facts read(boolean withValue) throws Exception {
            ColorSpaceCap.Facts f = ColorSpaceFacts.read(SignalState.running(), family != null);
            if (f.port <= 0) return f;                        // the internal player and the home screen are never read
            if (!withValue) return f;
            if (family != null) {
                String[] now = family.state();
                f.value = now == null ? null : now[0];
                f.mode = now == null || now.length < 2 ? null : now[1];
                f.switchable = family.switchable();
            } else {
                Map<String, String> now = row.values();
                f.value = now.get(FEATURE);
                f.mode = now.get(MODE);
                // the light read says Boost (the 5-segment lens mode) where the stock tree has that step
                String boost = now.get(BOOST);
                f.switchable = boost == null ? null : !"on".equals(boost);
            }
            return f;
        }

        @Override public String write(String token) throws Exception {
            if (family != null) return family.write(token);
            Projector.Outcome o = row.write(token);
            return o.kind == Projector.Outcome.Kind.DONE ? null : MenuRow.reason(o, CoreProtocol.COLORSPACE_VENDOR);
        }

        @Override public long minMs() { return MIN_MS; }

        @Override public boolean inGame() {
            if (inGame == null) inGame = MenuController.profile(app).game().colourSpace();
            return inGame;
        }

        @Override public boolean labels() { return ColorSpaceFacts.labels(SignalState.running()); }

        @Override public ColorSpaceCap.Facts label() throws Exception { return ColorSpaceFacts.label(SignalState.running()); }
    }
}
