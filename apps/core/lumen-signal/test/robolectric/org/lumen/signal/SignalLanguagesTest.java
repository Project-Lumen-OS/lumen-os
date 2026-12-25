// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** The small card and the full panel in every language: all of it can be read, each label beside its value. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SignalLanguagesTest {
    private static final File RES = new File(System.getProperty("signal.res"));
    private static final OverlayWindow.Keys NO_KEYS = new OverlayWindow.Keys() {
        @Override public void back() {}

        @Override public void ok() {}

        @Override public void collapse() {}
    };

    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void theFaceOfTheApp() throws Exception {
        Legible.inter(new File(System.getProperty("inter")));
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;          // as its manifest says
    }

    /** From now on the app is in {@code language}, the menu's words of the shared rows too. */
    private Map<String, String> speak(String language) throws Exception {
        RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-w1920dp-h1080dp-mdpi");
        Map<String, String> t = SignalTextsTest.texts(language);
        NamedResources.use(R.class);
        NamedResources.texts(t);
        ReflectionHelpers.setStaticField(SignalPanel.class, "sMenu", new MenuWords() {
            @Override public String title(Context c, String feature) {
                return t.get(SignalSheet.MENU_MEMC.equals(feature) ? "lumen_motion_smoothing" : "lumen_picture_mode");
            }

            @Override public String option(Context c, String feature, String token) {
                return SignalSheet.MENU_GAMUT.equals(feature) ? "DCI-P3" : t.get(token);
            }
        });
        return t;
    }

    /** A console over HDMI with everything that a receiver can tell, at a rate that the projector does not show. */
    private static Signal console() {
        SignalValues v = new SignalValues();
        v.port = 2;
        v.width = v.chipWidth = 3840;
        v.height = v.chipHeight = 2160;
        v.rate = Rate.centi(2397, Rate.TENTH_HZ);
        v.chipRate = Rate.centi(6000, 0);
        v.interlaced = v.dvi = false;
        v.hdrType = 1;
        v.range = "auto";
        v.edid = "2.1";
        v.aspectSetting = SignalFormat.ASPECT_ORIGINAL;
        v.allm = v.vrr = v.freesync = v.imax = v.filmmaker = v.game = v.hgig = v.toneMap = v.cec = v.arc = true;
        v.physicalAddress = 0x1000;
        v.tempLight = 52;
        v.tempSystem = 41;
        v.pictureMode = "lumen_standard";
        v.memc = "lumen_medium";
        v.audioOut = SignalFormat.OUT_WIRED;
        v.soundFormat = SignalFormat.FMT_PASS;
        HdmiRxInfo rx = new HdmiRxInfo();
        rx.format = HdmiRxInfo.YUV422;
        rx.depth = 12;
        rx.colorimetry = HdmiRxInfo.BT2020;
        rx.quant = HdmiRxInfo.LIMITED;
        rx.eotf = InfoFrames.EOTF_PQ;
        rx.masterPrimaries = HdmiRxInfo.P3;
        rx.masterMax = 1000;
        rx.masterMin = 50;
        rx.maxCll = 1000;
        rx.maxFall = 400;
        rx.sourceVendor = "SCEI";
        rx.sourceProduct = "PS5";
        rx.sourceKind = 8;
        rx.link = HdmiRxInfo.LINK_FRL;
        rx.frlGbps = 8;
        rx.frlLanes = 4;
        return signal(v, Rate.NONE, Rate.NONE, rx);
    }

    /** A film of an app of the projector. */
    private static Signal film() {
        SignalValues v = new SignalValues();
        v.screenWidth = 1920;
        v.screenHeight = 1080;
        v.screenRate = Rate.centi(5994, 0);
        v.pictureMode = "lumen_standard";
        v.audioOut = SignalFormat.OUT_SPEAKER;
        v.soundFormat = SignalFormat.FMT_MANUAL;
        return signal(v, Rate.milli(23976), Rate.NONE, null);
    }

    private static Signal signal(SignalValues v, Rate video, Rate panel, HdmiRxInfo rx) {
        Map<SignalItem, Long> answered = new EnumMap<>(SignalItem.class);
        for (SignalItem i : SignalItem.values()) answered.put(i, 0L);
        return new Signal(1, v, v.rate, false, video, panel, rx, answered);
    }

    /** {@code s} on screen in the look of {@code mode}, looked at by {@code see}. */
    private void show(PanelMode mode, SignalSheet s, java.util.function.Consumer<ViewGroup> see) {
        SignalWindow w = new SignalWindow(app, NO_KEYS);
        w.show(mode, s, true, true, false);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        see.accept(ReflectionHelpers.getField(ReflectionHelpers.getField(w, "w"), "root"));
        w.hide();
    }

    @Test
    public void nothingIsCutAndNoRowNeedsMoreThanTwoLines() throws Exception {
        List<String> faults = new ArrayList<>();
        List<String> languages = AppTexts.languages(RES, SignalTextsTest.FILE);
        assertThat(languages).hasSize(18);
        for (String language : languages) {
            speak(language);
            for (Signal signal : new Signal[] {console(), film()}) {
                SignalSheet s = SignalSheet.build(signal, signal.port > 0 ? "lumen_gamut" : null, EnumSet.allOf(SignalItem.class), SignalPanel.words(app));
                assertThat(s.cardRows.size()).isAtLeast(4);
                for (PanelMode mode : new PanelMode[] {PanelMode.COMPACT, PanelMode.DETAIL}) {
                    show(mode, s, root -> {
                        String where = (language.isEmpty() ? "en" : language) + " " + mode + ": ";
                        for (String f : Legible.faults(root)) faults.add(where + f);
                        for (TextView t : Legible.texts(root)) {
                            if (t.getLineCount() > 2 && !t.getText().toString().equals(s.verdict)) faults.add(where + "\"" + t.getText() + "\" takes " + t.getLineCount() + " lines");
                        }
                    });
                }
            }
        }
        assertWithMessage(String.join("\n", faults)).that(faults).isEmpty();
    }

    /** In Arabic the label is on the right of its value, a rate still reads from left to right, and no icon touches its word. */
    @Test
    public void arabicReadsFromTheRight() throws Exception {
        Map<String, String> t = speak("ar");
        SignalSheet s = SignalSheet.build(console(), null, EnumSet.allOf(SignalItem.class), SignalPanel.words(app));
        assertThat(s.big).isEqualTo("3840\u00d72160 @ 23.976 Hz");
        show(PanelMode.COMPACT, s, root -> {
            assertThat(root.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
            assertThat(Legible.place(root, text(root, t.get("lumen_signal_r_aspect"))).left).isGreaterThan(Legible.place(root, text(root, "16:9")).right);
            TextView hdr = text(root, "HDR");
            assertWithMessage("a label in Latin letters is on the right too").that(hdr.getLayout().getLineRight(0)).isWithin(1f).of(hdr.getWidth());
            TextView gone = text(root, t.get("lumen_signal_hint_gone"));
            ViewGroup line = (ViewGroup) gone.getParent();
            assertThat(Legible.place(root, line.getChildAt(line.indexOfChild(gone) - 1)).left).isGreaterThan(Legible.place(root, gone).right);
        });
    }

    private static TextView text(ViewGroup root, String text) {
        for (TextView t : Legible.texts(root)) if (text.contentEquals(t.getText())) return t;
        throw new AssertionError("no " + text);
    }
}
