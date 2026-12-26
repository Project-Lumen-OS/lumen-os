// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.lumen.json.Json;
import org.lumen.moduleweb.WebAccess;
import org.lumen.netapi.Http;

/**
 * The HDMI report on a module's web page (paired clients only: WebAccess asks this Api only for a paired token):
 * <ul>
 *   <li>{@code GET hdmi-report/preview}: reads Lumen Core now and keeps that report as a snapshot for
 *       {@link #KEEP_MS}; answers its id, the lines of the what-is-sent screen, the exact body and the texts, in the
 *       projector's language. Nothing is sent. While "No contact with Lumen servers" is on: only that reason, nothing
 *       read;</li>
 *   <li>{@code POST hdmi-report/send} {"id": ..., "note": ...}: sends exactly that snapshot with the note (the user's
 *       press on the page), once; answers the report's code and the bot link.</li>
 * </ul>
 * Every other path: null, for the module's own Api ({@link #chain}).
 */
public final class ReportApi implements WebAccess.Api {
    public static final String TEXT = "hdmi-report/text", PREVIEW = "hdmi-report/preview", SEND = "hdmi-report/send";
    /** A preview stays sendable this long; at most {@link #KEEP} of them at a time (the oldest goes). */
    public static final long KEEP_MS = 15 * 60_000L;
    public static final int KEEP = 4;

    /** Sends a body (Upload.send to Lumen's server); throws when it did not go. */
    public interface Sender {
        Upload.Result send(String json) throws Upload.Failure;
    }

    private static final class Snap {
        final HdmiReport report;
        final long at;

        Snap(HdmiReport report, long at) {
            this.report = report;
            this.at = at;
        }
    }

    private final Supplier<HdmiReport> take;
    private final Sender sender;
    private final BooleanSupplier noContact;
    private final Texts texts;
    private final TimeZone zone;
    private final LongSupplier clock;
    private final SecureRandom random;
    private final Map<String, Snap> snaps = new LinkedHashMap<>();

    public ReportApi(Supplier<HdmiReport> take, Sender sender, BooleanSupplier noContact, Texts texts, TimeZone zone,
            LongSupplier clock, SecureRandom random) {
        this.take = take;
        this.sender = sender;
        this.noContact = noContact;
        this.texts = texts;
        this.zone = zone;
        this.clock = clock;
        this.random = random;
    }

    /** {@code first}'s paths, then {@code then}'s (a module's own Api keeps its own method rules). */
    public static WebAccess.Api chain(WebAccess.Api first, WebAccess.Api then) {
        return (r, path, client) -> {
            Http.Response a = first.handle(r, path, client);
            return a != null ? a : then.handle(r, path, client);
        };
    }

    @Override public Http.Response handle(Http.Request r, String path, String client) {
        switch (path) {
            case TEXT:
                if (!"GET".equals(r.method)) return WebAccess.error(405, "method_not_allowed", "GET");
                return new Http.Response(200, new Json.Obj().put("no_contact", noContact.getAsBoolean()).put("text", texts())
                        .toString());
            case PREVIEW:
                if (!"GET".equals(r.method)) return WebAccess.error(405, "method_not_allowed", "GET");
                return preview();
            case SEND: {
                if (!"POST".equals(r.method)) return WebAccess.error(405, "method_not_allowed", "POST {\"id\":...,\"note\":...}");
                Map<String, Object> body = WebAccess.object(r.body);
                Object id = body == null ? null : body.get("id"), note = body == null ? null : body.get("note");
                if (!(id instanceof String) || (note != null && !(note instanceof String))) {
                    return WebAccess.error(400, "bad_request", "{\"id\":\"<the preview's id>\",\"note\":\"<optional>\"}");
                }
                return send((String) id, (String) note);
            }
            default:
                return null;
        }
    }

    private Json.Obj texts() {
        Json.Obj text = new Json.Obj();
        for (String k : Texts.ALL) text.put(k, texts.get(k));
        return text;
    }

    private Http.Response preview() {
        Json.Obj text = texts();
        if (noContact.getAsBoolean()) {
            return new Http.Response(200, new Json.Obj().put("no_contact", true).put("reason", texts.get(Texts.NO_CONTACT))
                    .put("text", text).toString());
        }
        HdmiReport report = take.get();
        String id = keep(report);
        List<Object> lines = new ArrayList<>();
        for (HdmiReport.Line l : report.lines(zone)) {
            lines.add(new Json.Obj().put("raw", Texts.RAW.equals(l.key)).put("text", Texts.render(texts, l)));
        }
        return new Http.Response(200, new Json.Obj().put("no_contact", false).put("id", id).put("sendable", report.sendable())
                .put("lines", lines).put("body", report.json()).put("text", text).toString());
    }

    private Http.Response send(String id, String note) {
        if (noContact.getAsBoolean()) return WebAccess.error(409, Upload.Failure.NO_CONTACT, texts.get(Texts.NO_CONTACT));
        Snap s;
        synchronized (snaps) {
            expire();
            s = snaps.remove(id);                                    // one send per preview, also when the button is pressed twice
        }
        if (s == null) return WebAccess.error(404, "gone", texts.get(Texts.GONE));
        if (!s.report.sendable()) return WebAccess.error(409, "nothing", texts.get(Texts.NOTHING));
        try {
            Upload.Result res = sender.send(s.report.withNote(note).json());
            return new Http.Response(200, new Json.Obj().put("code", res.code).put("link", res.link)
                    .put("text", texts.get(Texts.SENT, res.code)).toString());
        } catch (Upload.Failure f) {
            synchronized (snaps) {
                snaps.put(id, s);                                    // it did not go: the page may try again
            }
            return WebAccess.error(f.why.equals(Upload.Failure.NO_CONTACT) ? 409 : 502, f.why, texts.get(Texts.FAILED, f.why));
        }
    }

    private String keep(HdmiReport report) {
        byte[] b = new byte[12];
        random.nextBytes(b);
        StringBuilder id = new StringBuilder();
        for (byte x : b) id.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xFF));
        synchronized (snaps) {
            expire();
            while (snaps.size() >= KEEP) {
                Iterator<String> it = snaps.keySet().iterator();
                it.next();
                it.remove();
            }
            snaps.put(id.toString(), new Snap(report, clock.getAsLong()));
        }
        return id.toString();
    }

    private void expire() {
        long now = clock.getAsLong();
        snaps.values().removeIf(s -> now - s.at >= KEEP_MS);
    }
}
