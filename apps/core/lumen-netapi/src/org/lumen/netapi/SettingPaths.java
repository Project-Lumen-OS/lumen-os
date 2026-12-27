// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.DOWN;
import static org.lumen.netapi.Answers.NEXT;
import static org.lumen.netapi.Answers.OFF;
import static org.lumen.netapi.Answers.ON;
import static org.lumen.netapi.Answers.PREVIOUS;
import static org.lumen.netapi.Answers.UP;
import static org.lumen.netapi.Answers.badValue;
import static org.lumen.netapi.Answers.need;
import static org.lumen.netapi.Answers.notAllowed;
import static org.lumen.netapi.Answers.notReady;
import static org.lumen.netapi.Answers.notSupported;
import static org.lumen.netapi.Answers.number;
import static org.lumen.netapi.Answers.ok;
import static org.lumen.netapi.Answers.outcome;
import static org.lumen.netapi.Answers.text;
import static org.lumen.netapi.Answers.unknown;
import static org.lumen.netapi.Http.fields;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.lumen.control.Projector;

/** The rows of the menu: settings, actions and screens, by the name of an address or by their id. */
final class SettingPaths {
    private final Projector projector;
    private final ControlPaths control;

    SettingPaths(Projector projector, ControlPaths control) {
        this.projector = projector;
        this.control = control;
    }

    Map<String, Projector.Feature> features() {
        Map<String, Projector.Feature> m = new LinkedHashMap<>();
        for (Projector.Feature f : projector.features()) m.put(f.id, f);
        return m;
    }

    boolean has(String id) { return features().containsKey(id); }

    private Projector.Feature feature(String id) throws Http.Bad {
        Projector.Feature f = features().get(id);
        if (f == null) throw notSupported(id);
        return f;
    }

    static Map<String, Object> feature(Projector.Feature f) {
        Map<String, Object> o = fields("id", f.id, "kind", f.kind);
        if (Projector.CHOICE.equals(f.kind)) o.put("options", f.options);
        if (Projector.SLIDER.equals(f.kind)) o.putAll(fields("min", f.min, "max", f.max));
        return o;
    }

    /** The value for the menu: "on"/"off", an option token or a number in range. */
    static String value(Projector.Feature f, Object v) throws Http.Bad {
        switch (f.kind) {
            case Projector.TOGGLE:
                if (v instanceof Boolean) return (Boolean) v ? ON : OFF;
                if (ON.equals(text(v)) || OFF.equals(text(v))) return text(v);
                throw badValue("value", "on, off");
            case Projector.CHOICE:
                if (f.options.contains(text(v))) return text(v);
                throw badValue("value", String.join(", ", f.options));
            default:
                int n = number(v, "value");
                if (n < f.min || n > f.max) throw badValue("value", f.min + ".." + f.max);
                return Integer.toString(n);
        }
    }

    Map<String, Object> all() { return values(projector.reading()); }

    private Map<String, Object> values(Projector.Reading now) {
        Map<String, Projector.Feature> fs = features();
        Map<String, Object> o = fields();
        for (Map.Entry<String, String> e : now.values.entrySet()) {
            Projector.Feature f = fs.get(e.getKey());
            if (f != null && f.readable()) o.put(e.getKey(), e.getValue());
        }
        return o;
    }

    /** Every value into {@code state}, and beside them the names of those that the projector has and did not say. */
    Map<String, Object> into(Map<String, Object> state) {
        Projector.Reading now = projector.reading();
        state.put("settings", values(now));
        if (!now.unread.isEmpty()) state.put("unread", now.unread);
        return state;
    }

    /** GET of a setting: the feature and its value now. */
    Http.Response setting(String id) throws Http.Bad {
        Projector.Feature f = feature(id);
        Map<String, Object> o = feature(f);
        o.put("value", projector.read().get(id));
        return ok(o);
    }

    /** PUT of a setting: a toggle, choice or slider, its value checked against the feature. */
    Http.Response setting(String id, Map<String, Object> body) throws Http.Bad {
        Projector.Feature f = feature(id);
        if (!f.settable()) throw notAllowed();
        return write(id, value(f, need(body, "value")));
    }

    /** The value in the answer is the one that the projector reads after the write. {@code confirmed} says whether it is the one asked for. */
    private Http.Response write(String id, String v) throws Http.Bad {
        Projector.Outcome o = projector.set(id, v);
        return outcome(o, fields("id", id, "value", o.now != null ? o.now : v, "confirmed", o.now == null ? null : v.equals(o.now)));
    }

    /**
     * POST picture/mode/{id}, iris/{id}, light/{id}: an option or a level written as PUT writes it; next and previous
     * (a choice: the option after or before the one now, in the menu's order, round), up and down (a slider: one step,
     * held at its ends).
     */
    Http.Response settingTo(String f, String id) throws Http.Bad {
        Projector.Feature feat = feature(f);
        String v;
        if (Projector.CHOICE.equals(feat.kind) && (NEXT.equals(id) || PREVIOUS.equals(id))) {
            int at = feat.options.indexOf(projector.read().get(f)), n = feat.options.size();
            if (at < 0) throw notReady(f);
            v = feat.options.get((at + (NEXT.equals(id) ? 1 : n - 1)) % n);
        } else if (Projector.SLIDER.equals(feat.kind) && (UP.equals(id) || DOWN.equals(id))) {
            int now;
            try {
                now = Integer.parseInt(projector.read().get(f));
            } catch (RuntimeException e) {
                throw notReady(f);
            }
            int want = Math.max(feat.min, Math.min(feat.max, now + (UP.equals(id) ? 1 : -1)));
            if (want == now) return ok(fields("id", f, "value", Integer.toString(now)));
            v = Integer.toString(want);
        } else if (Projector.CHOICE.equals(feat.kind) && !feat.options.contains(id)) {
            throw unknown(f, NEXT + ", " + PREVIOUS + ", " + String.join(", ", feat.options));
        } else if (Projector.SLIDER.equals(feat.kind) && !id.matches("-?\\d{1,4}")) {
            throw unknown(f, UP + ", " + DOWN + ", " + feat.min + ".." + feat.max);
        } else {
            v = value(feat, id);
        }
        return write(f, v);
    }

    /** What {@link #settingTo} takes for {@code f} on this unit, nothing when the unit lacks it. */
    List<String> words(String f) {
        Projector.Feature feat = features().get(f);
        if (feat == null) return List.of();
        return switch (feat.kind) {
            case Projector.CHOICE -> Stream.concat(Stream.of(NEXT, PREVIOUS), feat.options.stream()).toList();
            case Projector.SLIDER -> Stream.concat(Stream.of(UP, DOWN), IntStream.rangeClosed(feat.min, feat.max).mapToObj(String::valueOf)).toList();
            default -> List.of();
        };
    }

    Http.Response action(String id) throws Http.Bad {
        Projector.Feature f = feature(id);
        if (!Projector.ACTION.equals(f.kind)) throw notAllowed();
        return outcome(projector.run(id), fields("id", id, "done", true));
    }

    /** The unit's autofocus row: else 501. */
    Http.Response autofocus() throws Http.Bad {
        feature("focus.af_now");
        return outcome(projector.autofocus(), fields("autofocus", true));
    }

    Http.Response screen(String id, Map<String, Object> body) throws Http.Bad {
        Projector.Feature f = feature(id);
        if (!Projector.SCREEN.equals(f.kind)) throw notAllowed();
        if (body.containsKey("key")) {                      // check the key before anything opens
            String k = text(body.get("key")).toLowerCase(Locale.ROOT);
            if (!ControlPaths.keyName(k)) throw badValue("key", "a remote key of /v1/capabilities");
        }
        Projector.Outcome o = projector.open(id);
        if (o.kind != Projector.Outcome.Kind.DONE || !body.containsKey("key")) {
            return outcome(o, fields("screen", id));
        }
        return control.key(body, id);
    }
}
