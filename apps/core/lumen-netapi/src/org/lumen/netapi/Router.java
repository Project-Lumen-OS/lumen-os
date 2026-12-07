// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.lumen.control.KeyAction;
import org.lumen.control.RemoteKey;
import org.lumen.control.vcontrol.Json;

/**
 * The endpoints of the API: checks the token, the body and the value against what
 * this unit offers, then asks the {@link Projector}. Plain Java, any thread; the server calls it once per request.
 */
public final class Router {
    public static final int API = 1;
    static final String V = "/v1/";
    static final String ON = "on", OFF = "off";

    /** Named settings: the path and the menu feature it reads and writes. */
    static final Map<String, String> SETTINGS = map("picture/mode", "picture.mode", "iris", "picture.iris", "light", "lamp");
    /** Named actions. */
    static final Map<String, String> ACTIONS = map("keystone/auto", "keystone.ak_now");
    /** Named screens: the lens and corner screens a remote moves with its arrows. */
    static final Map<String, String> SCREENS = map("focus/manual", "focus.manual", "lens/zoom", "zoom",
            "lens/shift", "zoom.move", "lens/memory", "zoom.memory", "keystone/manual", "keystone.manual");

    private final Projector projector;
    private final Pairing pairing;

    public Router(Projector projector, Pairing pairing) {
        this.projector = projector;
        this.pairing = pairing;
    }

    public Http.Response handle(Http.Request r) {
        try {
            return route(r);
        } catch (Http.Bad b) {
            return error(b.status, b.code, b.getMessage());
        } catch (RuntimeException e) {
            return error(500, "internal", e.getClass().getSimpleName());
        }
    }

    private Http.Response route(Http.Request r) throws Http.Bad {
        if (!r.path.startsWith(V)) throw notFound();
        String trimmed = r.path.substring(V.length());
        while (trimmed.endsWith("/")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        final String p = trimmed;
        if (p.equals("info")) return only(r, "GET", () -> ok(info()));
        if (p.equals("pair")) {
            if (r.method.equals("POST")) return pair(body(r));
            if (r.method.equals("DELETE")) {
                String t = token(r);
                if (t == null || !pairing.forget(t)) throw unauthorized();
                return ok(new Json.Obj().put("forgotten", true));
            }
            throw notAllowed();
        }
        if (token(r) == null || pairing.client(token(r)) == null) throw unauthorized();
        Map<String, Object> body = body(r);
        switch (p) {
            case "capabilities": return only(r, "GET", () -> ok(capabilities()));
            case "state": return only(r, "GET", () -> ok(state()));
            case "power": return power(r, body);
            case "picture/mute": return pictureMute(r, body);
            case "input": return input(r, body);
            case "volume": return volume(r, body);
            case "key": return only(r, "POST", () -> key(body, null));
            case "focus/auto": return only(r, "POST", () -> {
                feature("focus.af_now", true);                  // the unit's autofocus row: else 501
                return outcome(projector.autofocus(), new Json.Obj().put("autofocus", true));
            });
            case "settings": return only(r, "GET", () -> ok(settings()));
            default: break;
        }
        if (SETTINGS.containsKey(p)) return setting(r, SETTINGS.get(p), body);
        if (ACTIONS.containsKey(p)) return only(r, "POST", () -> action(ACTIONS.get(p)));
        if (SCREENS.containsKey(p)) return only(r, "POST", () -> screen(SCREENS.get(p), body));
        if (p.startsWith("settings/")) return setting(r, p.substring("settings/".length()), body);
        if (p.startsWith("actions/")) return only(r, "POST", () -> action(p.substring("actions/".length())));
        if (p.startsWith("screens/")) return only(r, "POST", () -> screen(p.substring("screens/".length()), body));
        throw notFound();
    }

    // ------------------------------------------------------------------ endpoints

    private Json.Obj info() {
        Json.Obj o = new Json.Obj().put("api", API);
        for (Map.Entry<String, String> e : projector.info().entrySet()) o.put(e.getKey(), e.getValue());
        return o.put("auth", "bearer").put("pairing", "pin");
    }

    private Http.Response pair(Map<String, Object> body) throws Http.Bad {
        Object pin = body.get("pin");
        if (pin == null) {
            projector.notice(Projector.NOTICE_PAIR_CODE, pairing.pin());
            return ok(new Json.Obj().put("code_shown", true));
        }
        String client = text(body.get("client"));
        Pairing.Paired got = pairing.pair(text(pin), client);
        if (got.kind == Pairing.Paired.Kind.LOCKED) throw new Http.Bad(429, "too_many_attempts", "wait a minute, then pair again");
        if (got.kind == Pairing.Paired.Kind.WRONG) throw new Http.Bad(401, "wrong_code", "the code is not the one on the projector");
        projector.notice(Projector.NOTICE_PAIRED, Pairing.name(client));
        return ok(new Json.Obj().put("token", got.token));
    }

    private Json.Obj capabilities() {
        List<Object> features = new ArrayList<>();
        for (Projector.Feature f : projector.features()) features.add(feature(f));
        List<Object> endpoints = new ArrayList<>();
        for (String e : endpoints()) endpoints.add(e);
        List<Object> keys = new ArrayList<>();
        for (RemoteKey k : RemoteKey.values()) keys.add(k.name().toLowerCase(Locale.ROOT));
        return new Json.Obj().put("features", features).put("endpoints", endpoints).put("keys", keys)
                .put("inputs", new ArrayList<Object>(projector.inputs()));
    }

    /** The endpoints this unit answers (a named endpoint whose feature it lacks is left out). */
    List<String> endpoints() {
        Map<String, Projector.Feature> fs = features();
        List<String> out = new ArrayList<>(List.of("info", "pair", "capabilities", "state", "power", "input", "volume",
                "key", "settings"));
        if (projector.pictureOff() != null) out.add("picture/mute");
        if (fs.containsKey("focus.af_now")) out.add("focus/auto");
        for (Map<String, String> m : List.of(SETTINGS, ACTIONS, SCREENS)) {
            for (Map.Entry<String, String> e : m.entrySet()) if (fs.containsKey(e.getValue())) out.add(e.getKey());
        }
        return out;
    }

    private Json.Obj state() {
        Json.Obj o = new Json.Obj().put("power", projector.awake() ? ON : "standby");
        Boolean off = projector.pictureOff();
        if (off != null) o.put("picture_mute", off);
        o.put("input", projector.input());
        o.put("volume", volumeObj());
        return o.put("settings", settings());
    }

    private Json.Obj settings() {
        Map<String, Projector.Feature> fs = features();
        Json.Obj o = new Json.Obj();
        for (Map.Entry<String, String> e : projector.read().entrySet()) {
            Projector.Feature f = fs.get(e.getKey());
            if (f != null && (f.settable() || Projector.INFO.equals(f.kind))) o.put(e.getKey(), e.getValue());
        }
        return o;
    }

    private Http.Response power(Http.Request r, Map<String, Object> body) throws Http.Bad {
        if (r.method.equals("GET")) return ok(new Json.Obj().put("power", projector.awake() ? ON : "standby"));
        if (!r.method.equals("PUT")) throw notAllowed();
        String want = text(need(body, "power"));
        if (ON.equals(want)) return ok(new Json.Obj().put("power", ON));       // it answers, so it is on
        if (!"standby".equals(want)) throw badValue("power", "on, standby");
        return outcome(projector.standby(), new Json.Obj().put("power", "standby"));
    }

    private Http.Response pictureMute(Http.Request r, Map<String, Object> body) throws Http.Bad {
        Boolean off = projector.pictureOff();
        if (off == null) throw notSupported("picture/mute");
        if (r.method.equals("GET")) return ok(new Json.Obj().put("mute", off));
        if (!r.method.equals("PUT")) throw notAllowed();
        boolean want = bool(need(body, "mute"), "mute");
        if (want == off) return ok(new Json.Obj().put("mute", want));
        return outcome(projector.pictureOff(want), new Json.Obj().put("mute", want));
    }

    private Http.Response input(Http.Request r, Map<String, Object> body) throws Http.Bad {
        List<String> inputs = projector.inputs();
        if (r.method.equals("GET")) {
            return ok(new Json.Obj().put("input", projector.input()).put("inputs", new ArrayList<Object>(inputs)));
        }
        if (!r.method.equals("PUT")) throw notAllowed();
        String want = text(need(body, "input"));
        if (!inputs.contains(want)) throw badValue("input", String.join(", ", inputs));
        return outcome(projector.input(want), new Json.Obj().put("input", want));
    }

    private Json.Obj volumeObj() {
        int[] v = projector.volume();
        return new Json.Obj().put("volume", v[1]).put("max", v[0]).put("mute", projector.muted());
    }

    private Http.Response volume(Http.Request r, Map<String, Object> body) throws Http.Bad {
        if (r.method.equals("GET")) return ok(volumeObj());
        if (!r.method.equals("PUT")) throw notAllowed();
        int[] v = projector.volume();
        if (body.containsKey("mute")) {
            boolean want = bool(body.get("mute"), "mute");
            Boolean now = projector.muted();
            if (now == null) throw new Http.Bad(503, "not_ready", "the mute state cannot be read now");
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
        return ok(volumeObj());
    }

    private Http.Response key(Map<String, Object> body, String after) throws Http.Bad {
        String k = text(need(body, "key")).toLowerCase(Locale.ROOT);
        String a = body.containsKey("action") ? text(body.get("action")).toLowerCase(Locale.ROOT) : "click";
        if (!keyName(k)) throw badValue("key", "a remote key of /v1/capabilities");
        if (!actionName(a)) throw badValue("action", "click, down, up");
        if (!projector.key(k, a)) throw failed();
        return ok(new Json.Obj().put("key", k).put("action", a).put("screen", after));
    }

    private Http.Response setting(Http.Request r, String id, Map<String, Object> body) throws Http.Bad {
        Projector.Feature f = feature(id, true);
        if (r.method.equals("GET")) {
            String v = projector.read().get(id);
            return ok(feature(f).put("value", v));
        }
        if (!r.method.equals("PUT")) throw notAllowed();
        if (!f.settable()) throw notAllowed();
        String v = value(f, need(body, "value"));
        return outcome(projector.set(id, v), new Json.Obj().put("id", id).put("value", v));
    }

    private Http.Response action(String id) throws Http.Bad {
        Projector.Feature f = feature(id, true);
        if (!Projector.ACTION.equals(f.kind)) throw notAllowed();
        return outcome(projector.run(id), new Json.Obj().put("id", id).put("done", true));
    }

    private Http.Response screen(String id, Map<String, Object> body) throws Http.Bad {
        Projector.Feature f = feature(id, true);
        if (!Projector.SCREEN.equals(f.kind)) throw notAllowed();
        if (body.containsKey("key")) {                      // check the key before anything opens
            String k = text(body.get("key")).toLowerCase(Locale.ROOT);
            if (!keyName(k)) throw badValue("key", "a remote key of /v1/capabilities");
        }
        Projector.Outcome o = projector.open(id);
        if (o.kind != Projector.Outcome.Kind.DONE || !body.containsKey("key")) {
            return outcome(o, new Json.Obj().put("screen", id));
        }
        return key(body, id);
    }

    // ------------------------------------------------------------------ checks and answers

    private Map<String, Projector.Feature> features() {
        Map<String, Projector.Feature> m = new LinkedHashMap<>();
        for (Projector.Feature f : projector.features()) m.put(f.id, f);
        return m;
    }

    private Projector.Feature feature(String id, boolean named) throws Http.Bad {
        Projector.Feature f = features().get(id);
        if (f == null) throw named ? notSupported(id) : notFound();
        return f;
    }

    private static Json.Obj feature(Projector.Feature f) {
        Json.Obj o = new Json.Obj().put("id", f.id).put("kind", f.kind);
        if (Projector.CHOICE.equals(f.kind)) o.put("options", new ArrayList<Object>(f.options));
        if (Projector.SLIDER.equals(f.kind)) o.put("min", f.min).put("max", f.max);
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

    private static boolean keyName(String k) {
        for (RemoteKey r : RemoteKey.values()) if (r.name().toLowerCase(Locale.ROOT).equals(k)) return true;
        return false;
    }

    private static boolean actionName(String a) {
        for (KeyAction k : KeyAction.values()) if (k.name().toLowerCase(Locale.ROOT).equals(a)) return true;
        return false;
    }

    private static Http.Response outcome(Projector.Outcome o, Json.Obj done) throws Http.Bad {
        switch (o.kind) {
            case DONE: return ok(done);
            case REFUSED: return new Http.Response(409, new Json.Obj().put("error", new Json.Obj().put("code", "refused")
                    .put("message", "the projector does not allow this now").put("reason", o.reason)).toString());
            case NOT_READY: throw new Http.Bad(503, "not_ready", "the projector is not ready");
            case TIMEOUT: throw new Http.Bad(504, "timeout", "the projector did not answer in time");
            default: throw failed();
        }
    }

    /** The JSON object of the body; empty without a body. A body needs Content-Type application/json. */
    static Map<String, Object> body(Http.Request r) throws Http.Bad {
        if (r.body == null || r.body.trim().isEmpty()) return new LinkedHashMap<>();
        String type = r.header("content-type");
        if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            throw new Http.Bad(415, "unsupported_media_type", "send Content-Type: application/json");
        }
        Object v;
        try {
            v = Json.parse(r.body);
        } catch (Json.BadJson e) {
            throw new Http.Bad(400, "bad_request", "the body is not JSON");
        }
        if (!(v instanceof Map)) throw new Http.Bad(400, "bad_request", "the body must be a JSON object");
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) v;
        return m;
    }

    /** The bearer token of the request, or null. */
    static String token(Http.Request r) {
        String a = r.header("authorization");
        if (a == null || !a.regionMatches(true, 0, "Bearer ", 0, 7)) return null;
        String t = a.substring(7).trim();
        return t.isEmpty() ? null : t;
    }

    private static Object need(Map<String, Object> body, String field) throws Http.Bad {
        Object v = body.get(field);
        if (v == null) throw new Http.Bad(400, "bad_request", "missing field " + field);
        return v;
    }

    private static String text(Object v) { return v == null ? null : v.toString(); }

    private static boolean bool(Object v, String field) throws Http.Bad {
        if (v instanceof Boolean) return (Boolean) v;
        throw badValue(field, "true, false");
    }

    private static int number(Object v, String field) throws Http.Bad {
        try {
            return Integer.parseInt(text(v).trim());
        } catch (RuntimeException e) {
            throw badValue(field, "a whole number");
        }
    }

    private interface Endpoint {
        Http.Response answer() throws Http.Bad;
    }

    private static Http.Response only(Http.Request r, String method, Endpoint e) throws Http.Bad {
        if (!r.method.equals(method)) throw notAllowed();
        return e.answer();
    }

    static Http.Response ok(Json.Obj o) { return new Http.Response(200, o.toString()); }

    static Http.Response error(int status, String code, String message) {
        return new Http.Response(status, new Json.Obj().put("error", new Json.Obj().put("code", code).put("message", message)).toString());
    }

    private static Http.Bad notFound() { return new Http.Bad(404, "not_found", "no such endpoint"); }

    private static Http.Bad notAllowed() { return new Http.Bad(405, "method_not_allowed", "this endpoint does not take that method"); }

    private static Http.Bad unauthorized() { return new Http.Bad(401, "unauthorized", "pair first: POST /v1/pair"); }

    private static Http.Bad failed() { return new Http.Bad(500, "failed", "the projector did not take it"); }

    private static Http.Bad notSupported(String what) { return new Http.Bad(501, "not_supported", what + " is not on this projector"); }

    private static Http.Bad badValue(String field, String allowed) {
        return new Http.Bad(400, "bad_request", field + " must be one of: " + allowed);
    }

    private static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
}
