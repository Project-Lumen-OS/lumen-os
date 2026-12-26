// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.bool;
import static org.lumen.netapi.Answers.ok;
import static org.lumen.netapi.Answers.text;
import static org.lumen.netapi.Answers.unauthorized;

import java.util.Map;
import org.lumen.control.Projector;
import org.lumen.json.Json;

/** Who may ask: what the projector says of itself to everybody, the pairing, and the token of a request. */
final class Access {
    /** The query field that carries a link token (a client paired with {@code link}: Pairing.linkClient). */
    static final String TOKEN_PARAM = "token";

    private final Projector projector;
    private final Pairing pairing;

    Access(Projector projector, Pairing pairing) {
        this.projector = projector;
        this.pairing = pairing;
    }

    Json.Obj info() {
        Json.Obj o = new Json.Obj().put("api", Router.API);
        for (Map.Entry<String, String> e : projector.info().entrySet()) o.put(e.getKey(), e.getValue());
        return o.put("id", pairing.id()).put("auth", "bearer").put("pairing", "pin");
    }

    Http.Response pair(Map<String, Object> body) throws Http.Bad {
        Object pin = body.get("pin");
        if (pin == null) {
            projector.notice(Projector.NOTICE_PAIR_CODE, pairing.pin());
            return ok(new Json.Obj().put("code_shown", true));
        }
        String client = text(body.get("client"));
        boolean link = body.containsKey("link") && bool(body.get("link"), "link");
        Pairing.Paired got = pairing.pair(text(pin), client, link);
        if (got.kind == Pairing.Paired.Kind.LOCKED) throw new Http.Bad(429, "too_many_attempts", "wait a minute, then pair again");
        if (got.kind == Pairing.Paired.Kind.WRONG) throw new Http.Bad(401, "wrong_code", "the code is not the one on the projector");
        projector.notice(link ? Projector.NOTICE_PAIRED_LINK : Projector.NOTICE_PAIRED, Pairing.name(client));
        Json.Obj o = new Json.Obj().put("token", got.token);
        return ok(link ? o.put("link", true) : o);
    }

    Http.Response forget(Http.Request r) throws Http.Bad {
        String t = client(r);
        if (t == null || !pairing.forget(t)) throw unauthorized();
        return ok(new Json.Obj().put("forgotten", true));
    }

    /**
     * The token that lets this request in: the Authorization header's when a client holds it, or else a link token in
     * the address ({@code ?token=}, only a client that paired with {@code link}); null otherwise. A header token is
     * never looked for in the address, so a token paired without link stays out of links, logs and histories.
     */
    String client(Http.Request r) {
        String t = token(r);
        if (t != null) return pairing.client(t) != null ? t : null;
        String q = r.param(TOKEN_PARAM);
        return q != null && pairing.linkClient(q) != null ? q : null;
    }

    /** The bearer token of the request, or null. */
    static String token(Http.Request r) {
        String a = r.header("authorization");
        if (a == null || !a.regionMatches(true, 0, "Bearer ", 0, 7)) return null;
        String t = a.substring(7).trim();
        return t.isEmpty() ? null : t;
    }
}
