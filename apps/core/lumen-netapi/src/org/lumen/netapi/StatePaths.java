// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.DOWN;
import static org.lumen.netapi.Answers.MUTE;
import static org.lumen.netapi.Answers.NEXT;
import static org.lumen.netapi.Answers.OFF;
import static org.lumen.netapi.Answers.ON;
import static org.lumen.netapi.Answers.PREVIOUS;
import static org.lumen.netapi.Answers.STANDBY;
import static org.lumen.netapi.Answers.UNMUTE;
import static org.lumen.netapi.Answers.UP;
import static org.lumen.netapi.Answers.notReady;
import static org.lumen.netapi.Answers.notSupported;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.lumen.control.Projector;
import org.lumen.control.RemoteKey;
import org.lumen.json.Json;

/** What the projector has and how it stands: its capabilities, the state, the signal. */
final class StatePaths {
    private final Projector projector;
    private final ControlPaths control;
    private final SettingPaths settings;

    StatePaths(Projector projector, ControlPaths control, SettingPaths settings) {
        this.projector = projector;
        this.control = control;
        this.settings = settings;
    }

    /** A projector that does not answer now has not nothing: that it is not ready is the answer then. */
    Json.Obj capabilities(List<String> addresses) throws Http.Bad {
        if (!projector.ready()) throw notReady("the projector");
        List<Object> features = new ArrayList<>();
        for (Projector.Feature f : projector.features()) features.add(SettingPaths.feature(f));
        List<Object> endpoints = new ArrayList<>(addresses);
        List<Object> keys = new ArrayList<>();
        for (RemoteKey k : RemoteKey.values()) keys.add(k.name().toLowerCase(Locale.ROOT));
        return new Json.Obj().put("features", features).put("endpoints", endpoints).put("keys", keys)
                .put("inputs", new ArrayList<Object>(projector.inputs())).put("commands", new ArrayList<Object>(commands()))
                .put("motors", new ArrayList<Object>(motors()));
    }

    /** The lens motors this unit steps by command, in {@link Router#MOVES} order. */
    private List<String> motors() {
        List<String> out = new ArrayList<>();
        Set<String> m = projector.lensMotors();
        for (String[] v : Router.MOVES.values()) if (m.contains(v[0]) && !out.contains(v[0])) out.add(v[0]);
        return out;
    }

    /**
     * Every one-call command this unit takes, as the path below /v1/ to POST (no body): the values of each {id} spelled
     * out, so a controller's button is one line of this list. The stored lens positions keep their {id} (their ids are
     * the vendor's: {@code GET /v1/lens/memory}).
     */
    List<String> commands() {
        List<String> out = new ArrayList<>();
        out.add("power/" + ON);
        out.add("power/" + STANDBY);
        if (projector.pictureOff() != null) {
            out.add("picture/mute/" + ON);
            out.add("picture/mute/" + OFF);
        }
        for (String i : projector.inputs()) out.add("input/" + i);
        for (String v : new String[] {UP, DOWN, MUTE, UNMUTE}) out.add("volume/" + v);
        int[] vol = projector.volume();
        if (vol[0] > 0) for (int v = 0; v <= vol[0]; v++) out.add("volume/" + v);
        Map<String, Projector.Feature> fs = settings.features();
        for (Map.Entry<String, String> e : Router.SETTINGS.entrySet()) {
            Projector.Feature f = fs.get(e.getValue());
            if (f == null) continue;
            String p = e.getKey() + "/";
            if (Projector.CHOICE.equals(f.kind)) {
                out.add(p + NEXT);
                out.add(p + PREVIOUS);
                for (String o : f.options) out.add(p + o);
            } else if (Projector.SLIDER.equals(f.kind)) {
                out.add(p + UP);
                out.add(p + DOWN);
                for (int v = f.min; v <= f.max; v++) out.add(p + v);
            }
        }
        if (fs.containsKey("focus.af_now")) out.add("focus/auto");
        for (Map.Entry<String, String> e : Router.ACTIONS.entrySet()) if (fs.containsKey(e.getValue())) out.add(e.getKey());
        Set<String> m = projector.lensMotors();
        for (Map.Entry<String, String[]> e : Router.MOVES.entrySet()) if (m.contains(e.getValue()[0])) out.add(e.getKey());
        if (projector.hasLensMemory()) out.add("lens/memory/{id}/recall");
        return out;
    }

    Json.Obj state() throws Http.Bad { return settings.into(status()); }

    /**
     * The quick part of the state for a client that asks often (Home Assistant every few seconds): power, picture
     * off, input and volume, each one cheap Core call; no device read of every menu setting (that is
     * {@code GET /v1/state}, as the menu reads when it opens).
     */
    Json.Obj status() throws Http.Bad {
        Json.Obj o = new Json.Obj().put("power", control.power());
        Boolean off = projector.pictureOff();
        if (off != null) o.put("picture_mute", off);
        o.put("input", projector.input());
        return o.put("volume", control.volume());
    }

    /** The prefix of lumen-signal's HDR tokens (hdr_sdr ...): the API names the kind without it (sdr, hdr10 ...). */
    static final String HDR_PREFIX = "hdr_";

    /**
     * GET signal: the signal on screen as the projector's signal panel reads it: {@code active} (an HDMI input shows a
     * picture), the input, the resolution, its nominal refresh rate in Hz (23.976, 59.94) and the HDR kind; 501 where the unit has no signal
     * reader.
     */
    Json.Obj signal() throws Http.Bad {
        Map<String, Object> s = projector.signal();
        if (s == null) throw notSupported("the signal");
        int port = num(s.get("port")), width = num(s.get("width")), height = num(s.get("height"));
        Json.Obj o = new Json.Obj().put("active", port > 0 && width > 0 && height > 0).put("input", projector.input());
        if (width > 0 && height > 0) o.put("width", width).put("height", height);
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
