// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.notReady;
import static org.lumen.netapi.Answers.notSupported;
import static org.lumen.netapi.Http.fields;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.lumen.control.Projector;
import org.lumen.control.RemoteKey;

/** What the projector has and how it stands: its capabilities, the state, the signal. */
final class StatePaths {
    private final Projector projector;
    private final ControlPaths control;
    private final SettingPaths settings;
    private final Supplier<List<String>> commands;

    /** @param commands every one-call command of this unit now */
    StatePaths(Projector projector, ControlPaths control, SettingPaths settings, Supplier<List<String>> commands) {
        this.projector = projector;
        this.control = control;
        this.settings = settings;
        this.commands = commands;
    }

    /** A projector that does not answer now has not nothing: that it is not ready is the answer then. */
    Map<String, Object> capabilities(List<String> addresses) throws Http.Bad {
        if (!projector.ready()) throw notReady("the projector");
        List<Object> features = new ArrayList<>();
        for (Projector.Feature f : projector.features()) features.add(SettingPaths.feature(f));
        List<Object> keys = new ArrayList<>();
        for (RemoteKey k : RemoteKey.values()) keys.add(k.name().toLowerCase(Locale.ROOT));
        return fields("features", features, "endpoints", addresses, "keys", keys,
                "inputs", projector.inputs(), "commands", commands(),
                "motors", motors());
    }

    /** The lens motors this unit steps by command, in {@link Router#MOVES} order. */
    private List<String> motors() {
        Set<String> here = projector.lensMotors();
        return Router.MOVES.values().stream().map(Router.Move::motor).distinct().filter(here::contains).toList();
    }

    private List<String> commands() { return commands.get(); }

    Map<String, Object> state() throws Http.Bad { return settings.into(status()); }

    /**
     * The quick part of the state for a client that asks often (Home Assistant every few seconds): power, picture
     * off, input and volume, each one cheap Core call; no device read of every menu setting (that is
     * {@code GET /v1/state}, as the menu reads when it opens).
     */
    Map<String, Object> status() throws Http.Bad {
        return fields("power", control.power(), "picture_mute", projector.pictureOff(), "input", projector.input(), "volume", control.volume());
    }

    /** The prefix of lumen-signal's HDR tokens (hdr_sdr ...): the API names the kind without it (sdr, hdr10 ...). */
    static final String HDR_PREFIX = "hdr_";

    /**
     * GET signal: the signal on screen as the projector's signal panel reads it: {@code active} (an HDMI input shows a
     * picture), the input, the resolution, its nominal refresh rate in Hz (23.976, 59.94) and the HDR kind; 501 where the unit has no signal
     * reader.
     */
    Map<String, Object> signal() throws Http.Bad {
        Map<String, Object> s = projector.signal();
        if (s == null) throw notSupported("the signal");
        int port = num(s.get("port")), width = num(s.get("width")), height = num(s.get("height"));
        Map<String, Object> o = fields("active", port > 0 && width > 0 && height > 0, "input", projector.input());
        if (width > 0 && height > 0) o.putAll(fields("width", width, "height", height));
        int milli = num(s.get("rate_milli")), centi = num(s.get("rate_centi"));     // a Core below 14 has 1/100 Hz only
        if (milli > 0) o.put("refresh", milli / 1000.0);
        else if (centi > 0) o.put("refresh", centi / 100.0);
        Object hdr = s.get("hdr");
        if (hdr instanceof String && ((String) hdr).startsWith(HDR_PREFIX)) o.put("hdr", ((String) hdr).substring(HDR_PREFIX.length()));
        for (String k : new String[] {"interlaced", "vrr", "allm"}) if (s.get(k) instanceof Boolean) o.put(k, s.get(k));
        if (s.get("range") instanceof String) o.put("range", s.get("range"));
        return o;
    }

    /** A whole number of Core's answer (a Number or its text), 0 when absent or not a number. */
    static int num(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return v == null ? 0 : Integer.parseInt(v.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
