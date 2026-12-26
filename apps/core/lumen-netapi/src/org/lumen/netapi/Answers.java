// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import org.lumen.control.Projector;
import org.lumen.json.Json;

/** What every group of addresses says and reads alike: the answers and refusals, the body of a request and its values, the words of the commands. */
final class Answers {
    static final String ON = "on", OFF = "off", STANDBY = "standby", MUTE = "mute", UNMUTE = "unmute";
    /** The words of the one-call setting commands besides a value: the next or previous option, a slider step. */
    static final String NEXT = "next", PREVIOUS = "previous", UP = "up", DOWN = "down";

    private Answers() { }

    static Http.Response ok(Json.Obj o) { return new Http.Response(200, o.toString()); }

    static Http.Response error(int status, String code, String message) {
        return new Http.Response(status, new Json.Obj().put("error", new Json.Obj().put("code", code).put("message", message)).toString());
    }

    static Http.Response outcome(Projector.Outcome o, Json.Obj done) throws Http.Bad {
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
        if (r.body == null || r.body.trim().isEmpty()) return Collections.emptyMap();     // only read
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

    static Object need(Map<String, Object> body, String field) throws Http.Bad {
        Object v = body.get(field);
        if (v == null) throw new Http.Bad(400, "bad_request", "missing field " + field);
        return v;
    }

    static String text(Object v) { return v == null ? null : v.toString(); }

    static boolean bool(Object v, String field) throws Http.Bad {
        if (v instanceof Boolean) return (Boolean) v;
        throw badValue(field, "true, false");
    }

    static int number(Object v, String field) throws Http.Bad {
        try {
            return Integer.parseInt(text(v).trim());
        } catch (RuntimeException e) {
            throw badValue(field, "a whole number");
        }
    }

    static Http.Bad notFound() { return new Http.Bad(404, "not_found", "no such endpoint"); }

    static Http.Bad notAllowed() { return new Http.Bad(405, "method_not_allowed", "this endpoint does not take that method"); }

    static Http.Bad unauthorized() { return new Http.Bad(401, "unauthorized", "pair first: POST /v1/pair"); }

    /** {@code what} is there and does not say its state now. */
    static Http.Bad notReady(String what) { return new Http.Bad(503, "not_ready", what + " cannot be read now"); }

    static Http.Bad failed() { return new Http.Bad(500, "failed", "the projector did not take it"); }

    static Http.Bad notSupported(String what) { return new Http.Bad(501, "not_supported", what + " is not on this projector"); }

    static Http.Bad badValue(String field, String allowed) {
        return new Http.Bad(400, "bad_request", field + " must be one of: " + allowed);
    }

    /** An {id} the command does not take: 404 with what it takes. */
    static Http.Bad unknown(String what, String allowed) {
        return new Http.Bad(404, "not_found", what + " takes: " + allowed);
    }
}
