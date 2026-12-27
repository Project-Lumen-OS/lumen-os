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
import static org.lumen.netapi.Http.fields;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.lumen.control.KeyAction;
import org.lumen.control.Projector;
import org.lumen.control.RemoteKey;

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
        if (ON.equals(want)) return ok(fields("power", ON));       // it answers, so it is on
        if (!"standby".equals(want)) throw badValue("power", "on, standby");
        return outcome(projector.standby(), fields("power", "standby"));
    }

    static List<String> powerWords() { return List.of(ON, STANDBY); }

    static List<String> muteWords() { return List.of(ON, OFF); }

    /** The words of the volume, and its levels while the top one is known. */
    List<String> volumeWords() {
        int top = projector.volume()[0];
        Stream<String> levels = top > 0 ? IntStream.rangeClosed(0, top).mapToObj(String::valueOf) : Stream.empty();
        return Stream.concat(Stream.of(UP, DOWN, MUTE, UNMUTE), levels).toList();
    }

    /** POST power/{id}: on (answers while awake, as PUT), standby (the remote's power key sleep). */
    Http.Response powerTo(String id) throws Http.Bad {
        if (ON.equals(id)) return ok(fields("power", ON));
        if (!STANDBY.equals(id)) throw unknown("power", ON + ", " + STANDBY);
        return outcome(projector.standby(), fields("power", STANDBY));
    }

    boolean pictureOff() throws Http.Bad {
        Boolean off = projector.pictureOff();
        if (off == null) throw notSupported("picture/mute");
        return off;
    }

    Http.Response pictureMute(Map<String, Object> body) throws Http.Bad {
        boolean off = pictureOff();
        boolean want = bool(need(body, "mute"), "mute");
        if (want == off) return ok(fields("mute", want));
        return outcome(projector.pictureOff(want), fields("mute", want));
    }

    /** POST picture/mute/{id}: on = the picture off (Turn off screen), off = back. */
    Http.Response pictureMuteTo(String id) throws Http.Bad {
        if (!ON.equals(id) && !OFF.equals(id)) throw unknown("picture mute", ON + ", " + OFF);
        return pictureMute(fields("mute", ON.equals(id)));
    }

    Map<String, Object> input() {
        return fields("input", projector.input(), "inputs", projector.inputs());
    }

    Http.Response input(Map<String, Object> body) throws Http.Bad {
        List<String> inputs = projector.inputs();
        String want = text(need(body, "input"));
        if (!inputs.contains(want)) throw badValue("input", String.join(", ", inputs));
        return outcome(projector.input(want), fields("input", want));
    }

    /** POST input/{id}: one of the unit's inputs. */
    Http.Response inputTo(String id) throws Http.Bad {
        List<String> inputs = projector.inputs();
        if (!inputs.contains(id)) throw unknown("input", String.join(", ", inputs));
        return outcome(projector.input(id), fields("input", id));
    }

    /** The level and its top, left out while they are not known: no silence is made of them. */
    Map<String, Object> volume() {
        int[] v = projector.volume();
        boolean known = v[0] > 0;
        return fields("volume", known ? v[1] : null, "max", known ? v[0] : null, "mute", projector.muted());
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
        if (UP.equals(id) || DOWN.equals(id)) return volume(fields("step", UP.equals(id) ? 1 : -1));
        if (MUTE.equals(id) || UNMUTE.equals(id)) return volume(fields("mute", MUTE.equals(id)));
        if (id.matches("\\d{1,3}")) return volume(fields("volume", id));
        throw unknown("volume", "up, down, mute, unmute, 0.." + projector.volume()[0]);
    }

    Http.Response key(Map<String, Object> body, String after) throws Http.Bad {
        String k = text(need(body, "key")).toLowerCase(Locale.ROOT);
        String a = body.containsKey("action") ? text(body.get("action")).toLowerCase(Locale.ROOT) : "click";
        if (!keyName(k)) throw badValue("key", "a remote key of /v1/capabilities");
        if (!actionName(a)) throw badValue("action", "click, down, up");
        if (!projector.key(k, a)) throw failed();
        return ok(fields("key", k, "action", a, "screen", after));
    }

    static boolean keyName(String k) {
        return Arrays.stream(RemoteKey.values()).anyMatch(r -> r.name().toLowerCase(Locale.ROOT).equals(k));
    }

    private static boolean actionName(String a) {
        return Arrays.stream(KeyAction.values()).anyMatch(k -> k.name().toLowerCase(Locale.ROOT).equals(a));
    }
}
