// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.sound;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.audio.OutputDevice;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.Model;

/** SoundOutputs, the page of the sound output: its rows, the output that its card names, Auto, paired devices that are off, a speaker that keeps HDMI ARC, and the list of every model. */
final class SoundOutputsTest {
    /** The models whose kernel reports no headphone plug (the MT9660 line): the jack row is manual. */
    private static final Set<String> JACK_MANUAL = Set.of("g0130");
    /** The models with an optical jack (stock audio.ini spdif_jack_type 1), and their list. */
    private static final Set<String> OPTICAL = Set.of("h0061", "h0062", "h0063", "g0111", "g0100");
    private static final List<String> WITH_OPTICAL = Arrays.asList("auto", "speaker", "optical", "arc", "wired", "bt", "usb");

    private static final List<String> ALL = Arrays.asList("auto", "speaker", "arc", "wired", "bt", "usb");

    private static OutputDevice dev(String kind, String addr, String name) { return new OutputDevice(kind, addr, name, false, true); }

    /** The speaker plays, the soundbar is there. */
    private static final OutputDevice.Scan sp = new OutputDevice.Scan(Collections.singletonList(dev(OutputDevice.ARC, "", null)), null,
            OutputDevice.SPEAKER, "", "LG SOUND BAR");
    /** Headphones in the jack and the soundbar. */
    private static final OutputDevice.Scan hp = new OutputDevice.Scan(Arrays.asList(dev(OutputDevice.ARC, "", null), dev(OutputDevice.WIRED, "", null)),
            Collections.singletonList(paired("AA:BB:CC:00:11:22", "UGREEN Max5s")), OutputDevice.WIRED, "", "LG SOUND BAR");

    private static OutputDevice paired(String addr, String name) { return new OutputDevice(OutputDevice.BT, addr, name, false, false); }

    private static String rows(SoundOutputs o) {
        List<String> l = new ArrayList<>();
        for (SoundOutputs.Row r : o.rows) l.add(r.toString());
        return String.join(" | ", l);
    }

    private static SoundOutputs.Row row(SoundOutputs o, Output kind) {
        for (SoundOutputs.Row r : o.rows) if (kind == r.kind() && !r.offline()) return r;
        return null;
    }

    /** The row of the stored choice, null while it is not known. */
    private static SoundOutputs.Row selected(SoundOutputs o) {
        for (SoundOutputs.Row r : o.rows) if (r.selected()) return r;
        return null;
    }

    @Test void theSoundbarUnderAuto() {
        // the approved picture C1: LG soundbar on ARC under Auto, UGREEN headphones paired but off, HB (jack not sensed)
        OutputDevice.Scan lg = new OutputDevice.Scan(Collections.singletonList(dev(OutputDevice.ARC, "", null)),
                Collections.singletonList(paired("AA:BB:CC:00:11:22", "UGREEN Max5s")), OutputDevice.ARC, "", "LG SOUND BAR");
        SoundOutputs c1 = SoundOutputs.of(ALL, Arrays.asList("auto", "speaker", "arc", "wired"), "auto", lg, false, "pcm");
        assertWithMessage("C1 rows: Auto, Speaker, the soundbar by its CEC name, the jack by hand, the paired headphones offline")
                .that(rows(c1)).isEqualTo("auto [x] | speaker | arc 'LG SOUND BAR' arc connected playing | wired jack by_hand" + " | (bt) 'UGREEN Max5s' bt offline");
        assertWithMessage("C1 card: the soundbar").that(c1.now == null ? null : c1.now.name()).isEqualTo("LG SOUND BAR");
        assertWithMessage("C1 card: picked automatically").that(c1.nowAuto).isTrue();
        assertWithMessage("C1 card: the format while the sound goes to ARC").that(c1.nowFormat).isEqualTo("pcm");
        assertWithMessage("C1 selected: Auto").that(selected(c1).token()).isEqualTo("auto");
        SoundOutputs.Row off = c1.rows.get(c1.rows.size() - 1);
        assertWithMessage("offline row: no choice token, only Connect").that(off.offline() && off.token() == null).isTrue();
        assertWithMessage("offline row: never selected, never playing").that(!off.selected() && !off.playing()).isTrue();
    }

    @Test void theHeadphonesChosenByHand() {
        // C2: headphones on the jack chosen by hand, the soundbar stays connected and listed
        SoundOutputs c2 = SoundOutputs.of(ALL, Arrays.asList("auto", "speaker", "arc", "wired"), "wired", hp, false, "pcm");
        assertWithMessage("C2 card: headphones (the module's label)").that(c2.now == null ? null : c2.now.kind()).isEqualTo(Output.WIRED);
        assertWithMessage("C2 card: picked by hand").that(c2.nowAuto).isFalse();
        assertWithMessage("C2 card: no format off ARC").that(c2.nowFormat).isNull();
        assertWithMessage("C2: the soundbar row stays").that(row(c2, Output.ARC) != null && !row(c2, Output.ARC).playing()).isTrue();
        assertWithMessage("C2: one playing mark").that(count(c2) == 1 && row(c2, Output.WIRED).playing() && row(c2, Output.WIRED).selected()).isTrue();
    }

    @Test void theSpeakerKeepsTheSoundbar() {
        // Speaker keeps ARC (stock: an output choice is only FOR_MEDIA): the soundbar row stays and System Audio is untouched
        SoundOutputs s = SoundOutputs.of(ALL, Arrays.asList("auto", "speaker", "arc", "wired"), "speaker", sp, false, "pcm");
        assertWithMessage("Speaker chosen: the soundbar row stays, connected")
                .that(row(s, Output.ARC) != null && SoundOutputs.State.CONNECTED.equals(row(s, Output.ARC).state())).isTrue();
        assertWithMessage("Speaker chosen: card = speaker by hand, no format")
                .that(s.now != null && s.now.kind() == Output.SPEAKER && !s.nowAuto && s.nowFormat == null).isTrue();
    }

    @Test void autoIsWhatIsChosenWithoutAChoice() {
        for (String ch : new String[]{"", "bogus", "AUTO", "auto"}) {
            assertWithMessage("choice " + ch + " = Auto selected").that(selected(SoundOutputs.of(ALL, null, ch, sp, true, null)).token()).isEqualTo("auto");
        }
        SoundOutputs early = SoundOutputs.of(ALL, null, null, sp, true, null);
        assertWithMessage("a choice that was not read yet is not Auto").that(selected(early)).isNull();
        assertWithMessage("a choice that was not read yet: who picked the speaker is not known").that(early.nowAuto).isNull();
        assertWithMessage("a choice that was not read yet: the speaker plays").that(early.now.kind()).isEqualTo(Output.SPEAKER);
        assertWithMessage("a runtime token with a number is its kind (Z9X bt2)").that(Output.of("bt2")).isEqualTo(Output.BT);
        OutputDevice.Scan bt = new OutputDevice.Scan(Collections.singletonList(dev(OutputDevice.BT, "11:22", "Sony WH")), null,
                OutputDevice.BT, "11:22", null);
        SoundOutputs b = SoundOutputs.of(ALL, Arrays.asList("auto", "speaker", "bt2"), "bt2", bt, true, null);
        assertWithMessage("Bluetooth by its name, selected and playing")
                .that(row(b, Output.BT) != null && "Sony WH".equals(row(b, Output.BT).name()) && row(b, Output.BT).selected() && row(b, Output.BT).playing() && !b.nowAuto).isTrue();
        assertWithMessage("a choice row carries the device's own token (the adapter's set path)").that(row(b, Output.BT).token()).isEqualTo("bt2");
        SoundOutputs ba = SoundOutputs.of(ALL, Arrays.asList("auto", "speaker", "bt"), "auto", bt, true, null);
        assertWithMessage("Auto on Bluetooth: Auto selected, the headphones play, picked automatically")
                .that(selected(ba).token().equals("auto") && row(ba, Output.BT).playing() && ba.nowAuto).isTrue();
    }

    @Test void aChosenOutputThatIsAwayStaysChosen() {
        // the chosen output is not reachable now: its row stays selected, the card says the system picked
        OutputDevice.Scan gone = new OutputDevice.Scan(null, Collections.singletonList(paired("11:22", "Sony WH")),
                OutputDevice.SPEAKER, "", null);
        SoundOutputs g = SoundOutputs.of(ALL, Arrays.asList("auto", "speaker", "bt"), "bt", gone, true, null);
        assertWithMessage("chosen Bluetooth away: its row selected, not connected")
                .that(row(g, Output.BT) != null && row(g, Output.BT).selected() && row(g, Output.BT).state() == null).isTrue();
        assertWithMessage("chosen Bluetooth away: the speaker plays, picked automatically").that(g.now.kind() == Output.SPEAKER && g.nowAuto).isTrue();
    }

    @Test void pairedDevicesThatAreOffAreListed() {
        // offline rules: shown without a connected Bluetooth device, never on a model without Bluetooth
        OutputDevice.Scan only = new OutputDevice.Scan(null, Arrays.asList(paired("01", "A"), paired("02", "B")),
                OutputDevice.SPEAKER, "", null);
        SoundOutputs o1 = SoundOutputs.of(ALL, null, "auto", only, true, null);
        assertWithMessage("two paired devices off: two offline rows, no Bluetooth choice row")
                .that(rows(o1)).isEqualTo("auto [x] | speaker playing | (bt) 'A' bt offline" + " | (bt) 'B' bt offline");
        SoundOutputs o2 = SoundOutputs.of(Arrays.asList("auto", "speaker", "arc"), null, "auto", only, true, null);
        assertWithMessage("a model without Bluetooth: no offline rows").that(rows(o2)).isEqualTo("auto [x] | speaker playing");
        assertWithMessage("never a playing mark on Auto").that(SoundOutputs.of(ALL, null, "auto", only, true, null).rows.get(0).playing()).isFalse();
    }

    @Test void aJackThatIsNotSensedIsAlwaysListed() {
        // the jack: sensed (X50, Z9X) = listed while plugged; not sensed (HB) = always listed, chosen by hand
        OutputDevice.Scan none = new OutputDevice.Scan(null, null, OutputDevice.SPEAKER, "", null);
        assertWithMessage("jack sensed, nothing plugged: no headphones row").that(row(SoundOutputs.of(ALL, null, "auto", none, true, null), Output.WIRED)).isNull();
        SoundOutputs hb = SoundOutputs.of(ALL, null, "auto", none, false, null);
        assertWithMessage("jack not sensed: the headphones row, chosen by hand")
                .that(row(hb, Output.WIRED) != null && SoundOutputs.State.BY_HAND.equals(row(hb, Output.WIRED).state())).isTrue();
        assertWithMessage("jack not sensed: Auto never shows the headphones playing").that(row(hb, Output.WIRED).playing()).isFalse();
        assertWithMessage("jack sensed and plugged: no by hand line").that(row(SoundOutputs.of(ALL, null, "auto", hp, true, null), Output.WIRED).state()).isNull();
        assertWithMessage("a model without a jack: no headphones row even plugged")
                .that(row(SoundOutputs.of(Arrays.asList("auto", "speaker", "arc", "bt", "usb"), null, "wired", hp, false, null), Output.WIRED)).isNull();
    }

    private static int count(SoundOutputs o) {
        int n = 0;
        for (SoundOutputs.Row r : o.rows) if (r.playing()) n++;
        return n;
    }

    /** Every profile: with everything connected, the page lists exactly the model's stock outputs, in its order. */
    @Test void everyModelListsTheOutputsOfItsStock() {
        OutputDevice.Scan full = new OutputDevice.Scan(Arrays.asList(dev(OutputDevice.ARC, "", null), dev(OutputDevice.WIRED, "", null),
                dev(OutputDevice.BT, "11:22", "Sony WH"), dev(OutputDevice.USB, "1", "DAC")),
                Collections.singletonList(paired("33:44", "JBL")), OutputDevice.BT, "11:22", "LG SOUND BAR");
        for (Model d : Model.all()) {
            MenuProfile p = d.menu;
            if (!p.has(FeatureId.SOUND_OUTPUT)) continue;
            List<String> model = p.options(FeatureId.SOUND_OUTPUT);
            SoundOutputs o = SoundOutputs.of(model, null, "auto", full, p.jackSensed(), null);
            List<String> kinds = new ArrayList<>();
            for (SoundOutputs.Row r : o.rows) if (!r.offline()) kinds.add(r.kind().token);
            assertWithMessage(d + ": the stock outputs, in the stock order").that(kinds).isEqualTo(model);
            assertWithMessage(d + ": the paired device offline only where Bluetooth is stock").that(model.contains("bt") == (o.rows.size() > kinds.size())).isTrue();
            assertWithMessage(d + ": Auto and Speaker first").that(model.size() >= 2 && model.get(0).equals("auto") && model.get(1).equals("speaker")).isTrue();
            assertWithMessage(d + ": the jack is manual only on the HB").that(p.jackSensed() == !JACK_MANUAL.contains(d.code)).isTrue();
        }
        for (Model d : Model.all()) {
            List<String> model = d.menu.options(FeatureId.SOUND_OUTPUT);
            if (OPTICAL.contains(d.code)) assertWithMessage(d + ": the optical jack after the speaker").that(model).isEqualTo(WITH_OPTICAL);
            else assertWithMessage(d + ": no optical row, its stock has no such jack").that(model.contains("optical")).isFalse();
        }
        assertWithMessage("Play 6 has no jack (stock dayao tree)").that(Model.of("g0058").menu.options(FeatureId.SOUND_OUTPUT).contains("wired")).isFalse();
        assertWithMessage("Z6X Pro has no jack (an owner of one; its stock does not say so)").that(Model.of("g0147").menu.options(FeatureId.SOUND_OUTPUT).contains("wired")).isFalse();
        assertWithMessage("the Z6X of the 5th generation has no jack (support_wired_headphone=false)").that(Model.of("g0113").menu.options(FeatureId.SOUND_OUTPUT).contains("wired")).isFalse();
        assertWithMessage("Z9X lists ARC, headphones, Bluetooth, USB (stock voice_output)")
                .that(Model.of("g0082").menu.options(FeatureId.SOUND_OUTPUT)).isEqualTo(ALL);
    }

    @Test void theOpticalJackIsChosenByHand() {
        SoundOutputs opt = SoundOutputs.of(WITH_OPTICAL, null, "optical", OutputDevice.Scan.empty(), true, "bypass");
        assertWithMessage("the optical row is listed with nothing connected, selected when chosen")
                .that(selected(opt) != null && selected(opt).kind() == Output.OPTICAL && opt.rows.get(2).kind() == Output.OPTICAL).isTrue();
        OutputDevice.Scan playOpt = new OutputDevice.Scan(Collections.<OutputDevice>emptyList(), Collections.<OutputDevice>emptyList(),
                OutputDevice.OPTICAL, "", null);
        SoundOutputs po = SoundOutputs.of(WITH_OPTICAL, null, "optical", playOpt, true, "bypass");
        assertWithMessage("playing on the optical jack: the card names it, by hand, with the audio format")
                .that(po.now != null && po.now.kind() == Output.OPTICAL && !po.nowAuto && "bypass".equals(po.nowFormat)).isTrue();
    }
}
