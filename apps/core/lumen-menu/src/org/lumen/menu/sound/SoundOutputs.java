// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.sound;

import org.lumen.audio.OutputDevice;
import org.lumen.projector.R;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The sound output page of every projector (in the style of Apple TV and Google TV): a card with the
 * output the sound plays on now, then Auto and the outputs by their real names, the paired Bluetooth devices that are
 * not connected greyed with a Connect action, and the audio format at the bottom. Plain Java, host tested
 * (SoundOutputsTest); the view is OutputSheet, the reads are lumen-audio OutputScan.
 *
 * <p>Model data: {@code model} is the stock output list of the projector (menu.json sound.output options, stock
 * voice_output), so a model never shows an output its stock lacks. {@code offered} is what the device's own output
 * choice lists now (the soundbar while it is known, the stored choice even while its device is missing), null = the
 * outputs connected now. {@code jackSensed} false (the kernel senses no 3.5 mm plug, menu.json "jack": "manual",
 * MenuProfile.jackSensed):
 * the headphones row is always listed, as stock lists it, and says it is chosen by hand. The optical jack (menu.json
 * "optical", only models whose stock audio.ini has spdif_jack_type 1) is always listed like the speaker: the plug cannot
 * be sensed and stock voice_audio_spdif is always on the page.
 *
 * <p>Rows: Auto first, then the model's order. Exactly one choice row is selected (the stored choice, Auto when it
 * is not listed), and none while the choice is not known. The playing mark goes on the one row media is routed to now, never on Auto or an offline row. The
 * card names that row and says whether the system picked it (Auto, or the choice is not reachable) or the user did.
 */
public final class SoundOutputs {
    /** How a row's output is reached (the line under its name). */
    public enum Via {
        ARC(R.string.lumen_m_out_arc), EARC(R.string.lumen_m_out_earc), BT(R.string.lumen_m_out_bt), JACK(R.string.lumen_m_out_jack), USB(R.string.lumen_m_out_usb);

        public final int text;

        Via(int text) { this.text = text; }

        @Override public String toString() { return name().toLowerCase(Locale.ROOT); }
    }

    /** The state on that line: connected now, a paired device that is not connected, headphones chosen by hand. */
    public enum State {
        CONNECTED(R.string.lumen_m_out_connected), OFFLINE(R.string.lumen_m_out_offline), BY_HAND(R.string.lumen_m_out_by_hand);

        public final int text;

        State(int text) { this.text = text; }

        @Override public String toString() { return name().toLowerCase(Locale.ROOT); }
    }

    /**
     * One row of the page. {@code token}: the choice token, null for an offline device (its only action is Connect); {@code name}: the
     * device's own name, null = the module's label of the output; {@code via} and {@code state}: null = nothing to say.
     */
    public record Row(String token, Output kind, String name, String addr, Via via, State state, boolean selected, boolean playing) {
        public boolean offline() { return token == null; }

        @Override public String toString() {
            return (token == null ? "(" + kind.token + ")" : token) + (name == null ? "" : " '" + name + "'")
                    + (via == null ? "" : " " + via) + (state == null ? "" : " " + state)
                    + (selected ? " [x]" : "") + (playing ? " playing" : "");
        }
    }

    /** The outputs that are always listed: the projector cannot sense whether something hears them. */
    private static final Set<Output> ALWAYS = Collections.unmodifiableSet(EnumSet.of(Output.AUTO, Output.SPEAKER, Output.OPTICAL));

    public final List<Row> rows;
    /** Where the sound goes now (the playing row), null when unknown. */
    public final Row now;
    /** True: the system picked {@link #now} (Auto, or the chosen output is not reachable now). Null: the choice is not known. */
    public final Boolean nowAuto;
    /** The audio format token on the card (only while the sound goes to HDMI ARC / eARC or the optical jack), else null. */
    public final String nowFormat;

    private SoundOutputs(List<Row> rows, Row now, Boolean nowAuto, String nowFormat) {
        this.rows = Collections.unmodifiableList(rows);
        this.now = now;
        this.nowAuto = nowAuto;
        this.nowFormat = nowFormat;
    }

    /**
     * The page. model: the stock output tokens of the projector; offered: the choice tokens the device lists now (null
     * = the outputs connected now); chosen: the stored choice token (null = not read yet, one that the model does not have =
     * Auto); format: the audio format token read back (null = none).
     */
    public static SoundOutputs of(List<String> model, List<String> offered, String chosen, OutputDevice.Scan read,
                                  boolean jackSensed, String format) {
        OutputDevice.Scan scan = read != null ? read : OutputDevice.Scan.empty();
        List<Output> all = new ArrayList<>(tokens(model).keySet());
        if (!all.contains(Output.AUTO)) all.add(0, Output.AUTO);
        Output choice = chosen == null ? null : all.contains(Output.of(chosen)) ? Output.of(chosen) : Output.AUTO;
        Map<Output, String> own = tokens(offered);               // the device's own token of each output
        Set<Output> listed = EnumSet.copyOf(ALWAYS);
        listed.addAll(offered != null ? own.keySet() : connected(scan));
        if (!jackSensed) listed.add(Output.WIRED);               // stock lists the jack it cannot sense
        if (choice != null) listed.add(choice);
        Output playing = Output.of(scan.playingKind);

        List<Row> rows = new ArrayList<>();
        Row now = null;
        for (Output o : all) {
            if (listed.contains(o)) {
                boolean plays = o == playing && o != Output.AUTO;
                Row row = row(o, own.getOrDefault(o, o.token), scan, jackSensed, o == choice, plays);
                rows.add(row);
                if (plays) now = row;
            }
            if (o == Output.BT) for (OutputDevice d : scan.offline) {
                if (Output.of(d.kind) == o) rows.add(new Row(null, o, d.name, d.addr, Via.BT, State.OFFLINE, false, false));
            }
        }
        Boolean auto = choice == null ? null : choice == Output.AUTO || now == null || !now.selected;
        boolean formatted = now != null && (now.kind == Output.ARC || now.kind == Output.OPTICAL);
        return new SoundOutputs(rows, now, auto, formatted ? format : null);
    }

    /** The outputs of {@code tokens} in their order, each with its first token. */
    private static Map<Output, String> tokens(Collection<String> tokens) {
        Map<Output, String> out = new LinkedHashMap<>();
        if (tokens == null) return out;
        for (String t : tokens) {
            Output o = Output.of(t);
            if (o != null) out.putIfAbsent(o, t);
        }
        return out;
    }

    private static Set<Output> connected(OutputDevice.Scan scan) {
        Set<Output> out = EnumSet.noneOf(Output.class);
        for (OutputDevice d : scan.connected) if (Output.of(d.kind) != null) out.add(Output.of(d.kind));
        if (scan.soundbarName != null) out.add(Output.ARC);
        return out;
    }

    private static Row row(Output o, String token, OutputDevice.Scan scan, boolean jackSensed, boolean selected, boolean playing) {
        OutputDevice d = scan.find(o.name(), o == Output.BT && playing ? scan.playingAddr : null);
        String name = d == null ? null : d.name, addr = d == null ? "" : d.addr;
        State there = d == null ? null : State.CONNECTED;
        return switch (o) {
            case AUTO, SPEAKER, OPTICAL -> new Row(token, o, null, "", null, null, selected, playing);
            case ARC -> new Row(token, o, scan.soundbarName, addr, d != null && d.earc ? Via.EARC : Via.ARC, there, selected, playing);
            case BT -> new Row(token, o, name, addr, Via.BT, there, selected, playing);
            case WIRED -> new Row(token, o, null, addr, Via.JACK, jackSensed ? null : State.BY_HAND, selected, playing);
            case USB -> new Row(token, o, name, addr, Via.USB, there, selected, playing);
        };
    }

    @Override public String toString() {
        return rows + " now " + now + (nowAuto == null ? "" : nowAuto ? " auto" : " by hand") + (nowFormat == null ? "" : " " + nowFormat);
    }
}
