// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.DOWN;
import static org.lumen.netapi.Answers.MUTE;
import static org.lumen.netapi.Answers.OFF;
import static org.lumen.netapi.Answers.ON;
import static org.lumen.netapi.Answers.STANDBY;
import static org.lumen.netapi.Answers.UNMUTE;
import static org.lumen.netapi.Answers.UP;
import static org.lumen.netapi.Answers.badValue;
import static org.lumen.netapi.Answers.bool;
import static org.lumen.netapi.Answers.failed;
import static org.lumen.netapi.Answers.need;
import static org.lumen.netapi.Answers.notReady;
import static org.lumen.netapi.Answers.notSupported;
import static org.lumen.netapi.Answers.number;
import static org.lumen.netapi.Answers.ok;
import static org.lumen.netapi.Answers.outcome;
import static org.lumen.netapi.Answers.text;
import static org.lumen.netapi.Answers.unknown;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.lumen.control.KeyAction;
import org.lumen.control.Projector;
import org.lumen.control.RemoteKey;
import org.lumen.json.Json;

/** The keys of a remote: power, picture off, input, volume, and any key. Each with its value in the body, and as one call with the value in the address. */
final class ControlPaths {
    private final Projector projector;

    ControlPaths(Projector projector) {
        this.projector = projector;
    }

    /** Only a projector that answers is on or in standby. */
    String power() throws Http.Bad {
        if (!projector.ready()) throw notReady("the projector");
        return projector.awake() ? ON : STANDBY;
    }

    Http.Response power(Map<String, Object> body) throws Http.Bad {
        String want = text(need(body, "power"));
        if (ON.equals(want)) return ok(new Json.Obj().put("power", ON));       // it answers, so it is on
        if (!"standby".equals(want)) throw badValue("power", "on, standby");
        return outcome(projector.standby(), new Json.Obj().put("power", "standby"));
    }

    /** POST power/{id}: on (answers while awake, as PUT), standby (the remote's power key sleep). */
    Http.Response powerTo(String id) throws Http.Bad {
        if (ON.equals(id)) return ok(new Json.Obj().put("power", ON));
        if (!STANDBY.equals(id)) throw unknown("power", ON + ", " + STANDBY);
        return outcome(projector.standby(), new Json.Obj().put("power", STANDBY));
    }

    boolean pictureOff() throws Http.Bad {
        Boolean off = projector.pictureOff();
        if (off == null) throw notSupported("picture/mute");
        return off;
    }

    Http.Response pictureMute(Map<String, Object> body) throws Http.Bad {
        boolean off = pictureOff();
        boolean want = bool(need(body, "mute"), "mute");
        if (want == off) return ok(new Json.Obj().put("mute", want));
        return outcome(projector.pictureOff(want), new Json.Obj().put("mute", want));
    }

    /** POST picture/mute/{id}: on = the picture off (Turn off screen), off = back. */
    Http.Response pictureMuteTo(String id) throws Http.Bad {
        if (!ON.equals(id) && !OFF.equals(id)) throw unknown("picture mute", ON + ", " + OFF);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("mute", ON.equals(id));
        return pictureMute(b);
    }

    Json.Obj input() {
        return new Json.Obj().put("input", projector.input()).put("inputs", new ArrayList<Object>(projector.inputs()));
    }

    Http.Response input(Map<String, Object> body) throws Http.Bad {
        List<String> inputs = projector.inputs();
        String want = text(need(body, "input"));
        if (!inputs.contains(want)) throw badValue("input", String.join(", ", inputs));
        return outcome(projector.input(want), new Json.Obj().put("input", want));
    }

    /** POST input/{id}: one of the unit's inputs. */
    Http.Response inputTo(String id) throws Http.Bad {
        List<String> inputs = projector.inputs();
        if (!inputs.contains(id)) throw unknown("input", String.join(", ", inputs));
        return outcome(projector.input(id), new Json.Obj().put("input", id));
    }

    /** The level and its top, left out while they are not known: no silence is made of them. */
    Json.Obj volume() {
        int[] v = projector.volume();
        Json.Obj o = new Json.Obj();
        if (v[0] > 0) o.put("volume", v[1]).put("max", v[0]);
        return o.put("mute", projector.muted());
    }

    Http.Response volume(Map<String, Object> body) throws Http.Bad {
        int[] v = projector.volume();
        // a step from a level that nobody knows would end at 0
        if (v[0] <= 0 && (body.containsKey("volume") || body.containsKey("step"))) throw notReady("the volume");
        if (body.containsKey("mute")) {
            boolean want = bool(body.get("mute"), "mute");
            Boolean now = projector.muted();
            if (now == null) throw notReady("the mute state");
            if (now != want && !projector.key("mute", "click")) throw failed();
        }
        Integer target = null;
        if (body.containsKey("volume")) target = number(body.get("volume"), "volume");
        else if (body.containsKey("step")) target = Math.max(0, Math.min(v[0], v[1] + number(body.get("step"), "step")));
        if (target != null) {
            if (target < 0 || target > v[0]) throw badValue("volume", "0.." + v[0]);
            if (!projector.setVolume(target)) throw failed();
        } else if (!body.containsKey("mute")) {
            throw new Http.Bad(400, "bad_request", "send volume, step or mute");
        }
        return ok(volume());
    }

    /** POST volume/{id}: up, down (one step), mute, unmute, or a level 0..max. */
    Http.Response volumeTo(String id) throws Http.Bad {
        Map<String, Object> b = new LinkedHashMap<>();
        if (UP.equals(id) || DOWN.equals(id)) b.put("step", UP.equals(id) ? 1 : -1);
        else if (MUTE.equals(id) || UNMUTE.equals(id)) b.put("mute", MUTE.equals(id));
        else if (id.matches("\\d{1,3}")) b.put("volume", id);
        else throw unknown("volume", "up, down, mute, unmute, 0.." + projector.volume()[0]);
        return volume(b);
    }

    Http.Response key(Map<String, Object> body, String after) throws Http.Bad {
        String k = text(need(body, "key")).toLowerCase(Locale.ROOT);
        String a = body.containsKey("action") ? text(body.get("action")).toLowerCase(Locale.ROOT) : "click";
        if (!keyName(k)) throw badValue("key", "a remote key of /v1/capabilities");
        if (!actionName(a)) throw badValue("action", "click, down, up");
        if (!projector.key(k, a)) throw failed();
        return ok(new Json.Obj().put("key", k).put("action", a).put("screen", after));
    }

    static boolean keyName(String k) {
        for (RemoteKey r : RemoteKey.values()) if (r.name().toLowerCase(Locale.ROOT).equals(k)) return true;
        return false;
    }

    private static boolean actionName(String a) {
        for (KeyAction k : KeyAction.values()) if (k.name().toLowerCase(Locale.ROOT).equals(a)) return true;
        return false;
    }
}
