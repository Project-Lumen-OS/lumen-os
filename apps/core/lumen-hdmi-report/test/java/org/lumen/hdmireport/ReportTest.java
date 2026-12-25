// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport;

import static com.google.common.truth.Truth.assertWithMessage;

import com.sun.net.httpserver.HttpServer;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Test;
import org.lumen.control.vcontrol.Json;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleweb.WebAccess;
import org.lumen.netapi.Http;

/**
 * The HDMI report without Android: the body holds exactly the listed keys and nothing of Core's other answers (the
 * serial hash, the device name the user gave, the capabilities), the EDID and CEC caps, the last 10 minutes, the
 * description, the screen listing every value that goes, the send refused before any connection while "No contact
 * with Lumen servers" is on, the server's answer checked, and the page's preview and send (one send of exactly what
 * was shown).
 */
final class ReportTest {
    static final long NOW = 1_795_688_647_000L;                 // 2026-11-26 10:24:07 UTC
    static final String SERIAL_SHA = "5e7c0d2b9a41f3e8c6b5a4d3e2f1a0b9c8d7e6f5a4b3c2d1e0f9a8b7c6d5e4f3";
    static final String DEVICE_NAME = "Living room projector";

    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    private static void yes(String what, boolean v) {
        eq(what, true, v);
    }

    static Map<String, Object> ok(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(CoreProtocol.KEY_OK, true);
        for (int k = 0; k < kv.length; k += 2) m.put((String) kv[k], kv[k + 1]);
        return m;
    }

    /** An EDID of {@code blocks} 128-byte blocks with the header, its bytes counting up from {@code seed}. */
    static String edid(int blocks, int seed) {
        StringBuilder b = new StringBuilder("00ffffffffffff00");
        for (int k = 8; k < blocks * 128; k++) b.append(String.format("%02x", (seed + k) & 0xFF));
        return b.toString();
    }

    static Map<String, Object> info() {
        return ok(CoreProtocol.KEY_API, 8, CoreProtocol.KEY_MODEL, "G0111", CoreProtocol.KEY_LUMEN, "x50-1.0.10-beta40",
                CoreProtocol.KEY_NAME, "Projector product name", CoreProtocol.KEY_DEVICE, DEVICE_NAME,
                CoreProtocol.KEY_SERIAL_SHA256, SERIAL_SHA, CoreProtocol.KEY_UNIT, "0a1f", CoreProtocol.KEY_STOCK, "v1.2.64",
                CoreProtocol.KEY_LUMEN_CODE, 150L, CoreProtocol.KEY_CAPABILITIES, new String[] {"cec", "edid"});
    }

    static Map<String, Object> edidRead(String... hex) {
        String[] names = new String[hex.length];
        int[] ports = new int[hex.length], sizes = new int[hex.length];
        for (int k = 0; k < hex.length; k++) {
            names[k] = "edid20_" + (k + 1) + ".bin";
            ports[k] = k % 4 + 1;
            sizes[k] = hex[k].length() / 2;
        }
        return ok(CoreProtocol.KEY_NAMES, names, CoreProtocol.KEY_PORTS, ports, CoreProtocol.KEY_SIZES, sizes,
                CoreProtocol.KEY_DATA, hex);
    }

    static Map<String, Object> devices() {
        return ok(CoreProtocol.KEY_LOGICAL, new int[] {4, 5}, CoreProtocol.KEY_PHYSICALS, new int[] {0x1000, 0x2000},
                CoreProtocol.KEY_PORTS, new int[] {1, 2}, CoreProtocol.KEY_TYPES, new int[] {4, 5},
                CoreProtocol.KEY_VENDORS, new int[] {0x00A0DE, 0x08001F}, CoreProtocol.KEY_POWERS, new int[] {0, 1},
                CoreProtocol.KEY_NAMES, new String[] {"PlayStation 5", "Sound\u0007bar"});
    }

    static Map<String, Object> history(String[] dirs, String[] frames, String[] times) {
        Map<String, Object> m = ok(CoreProtocol.KEY_DIRS, dirs, CoreProtocol.KEY_FRAMES, frames);
        if (times != null) m.put(CoreProtocol.KEY_TIMES, times);
        return m;
    }

    static Map<String, Object> history() {
        return history(new String[] {"R", "S", "H", "R", "R", "X"},
                new String[] {"80:90:01", "04:8F", "port=1 connected=true", "4F:82:10:00", "zz", "40:04"},
                new String[] {Long.toString(NOW - 11 * 60_000L), Long.toString(NOW - 9 * 60_000L), Long.toString(NOW - 60_000L),
                        Long.toString(NOW), Long.toString(NOW), Long.toString(NOW)});
    }

    static HdmiReport report() {
        return HdmiReport.of(info(), edidRead(edid(2, 1), edid(1, 7)), devices(), history(), NOW);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Object v) {
        return (Map<String, Object>) v;
    }

    static Object parse(String s) {
        try {
            return Json.parse(s);
        } catch (Json.BadJson e) {
            throw new IllegalStateException(e);
        }
    }

    static final Texts ECHO = (key, args) -> key + (args.length == 0 ? "" : " " + Arrays.toString(args));

    /** In their order, and nothing else of Core reaches it. */
    @Test void theBodyHasExactlyTheListedKeys() {
        HdmiReport r = report().withNote("HDMI 2 drops to 1080p");
        String json = r.json();
        Map<String, Object> m = obj(parse(json));
        eq("the body's keys, exactly", HdmiReport.KEYS, new ArrayList<>(m.keySet()));
        eq("the list itself", Arrays.asList("v", "model", "lumen", "stock", "unit", "edid", "cec", "note"), HdmiReport.KEYS);
        for (Object e : (List<?>) m.get("edid")) eq("an EDID's keys", HdmiReport.EDID_KEYS, new ArrayList<>(obj(e).keySet()));
        Map<String, Object> cec = obj(m.get("cec"));
        eq("CEC's keys", HdmiReport.CEC_KEYS, new ArrayList<>(cec.keySet()));
        for (Object d : (List<?>) cec.get("devices")) eq("a device's keys", HdmiReport.DEVICE_KEYS, new ArrayList<>(obj(d).keySet()));
        for (Object x : (List<?>) cec.get("messages")) eq("a message's keys", HdmiReport.MESSAGE_KEYS, new ArrayList<>(obj(x).keySet()));
        yes("never the serial hash", !json.contains(SERIAL_SHA) && !json.contains("serial"));
        yes("never the device name the user gave", !json.contains("Living room") && !json.contains(DEVICE_NAME));
        yes("never the product name, the capabilities", !json.contains("product name") && !json.contains("capabilities"));
        eq("the model, lower case", "g0111", m.get("model"));
        eq("the unit", "0a1f", m.get("unit"));
        eq("the stock version", "v1.2.64", m.get("stock"));
        eq("the note", "HDMI 2 drops to 1080p", m.get("note"));
        // the whole body of a fixed report, byte for byte: a field added anywhere changes it
        HdmiReport small = HdmiReport.of(info(), edidRead(edid(1, 0)),
                ok(CoreProtocol.KEY_LOGICAL, new int[] {4}, CoreProtocol.KEY_NAMES, new String[] {"PS5"}),
                history(new String[] {"R"}, new String[] {"40:04"}, new String[] {Long.toString(NOW)}), NOW);
        eq("the whole body", "{\"v\":1,\"model\":\"g0111\",\"lumen\":\"x50-1.0.10-beta40\",\"stock\":\"v1.2.64\",\"unit\":\"0a1f\","
                + "\"edid\":[{\"port\":1,\"name\":\"edid20_1.bin\",\"hex\":\"" + edid(1, 0) + "\"}],\"cec\":{\"timed\":true,"
                + "\"devices\":[{\"logical\":4,\"physical\":-1,\"port\":-1,\"type\":-1,\"vendor\":-1,\"power\":-1,\"name\":\"PS5\"}],"
                + "\"messages\":[{\"t\":" + NOW + ",\"d\":\"R\",\"f\":\"40:04\"}]},\"note\":\"\"}", small.json());
        // a unit that is not a unit, a model that is not a code: left out
        Map<String, Object> odd = info();
        odd.put(CoreProtocol.KEY_UNIT, "XG0111ABCDEF");
        odd.put(CoreProtocol.KEY_MODEL, "X50 Ultra; rm");
        HdmiReport o = HdmiReport.of(odd, null, null, null, NOW);
        eq("no unit but a unit", "", o.unit);
        eq("no model but a code", "", o.model);
        yes("nothing to send without EDID and CEC", !o.sendable());
        eq("no CEC part without Core's history", "{\"timed\":false,\"devices\":[],\"messages\":[]}", cecPart(o.json()));
    }

    static String cecPart(String json) {
        int i = json.indexOf("\"cec\":") + 6;
        return json.substring(i, json.indexOf(",\"note\""));
    }

    /** Of the EDID, of the CEC messages (the last 10 minutes) and of the note. */
    @Test void theLimits() {
        String[] bad = {edid(1, 0).substring(2), edid(1, 0) + "00", edid(5, 0), "11" + edid(1, 0).substring(2), edid(1, 0).toUpperCase(),
                "zz" + edid(1, 0).substring(2)};
        HdmiReport r = HdmiReport.of(info(), edidRead(bad), null, null, NOW);
        eq("127, 129, 640 bytes, no header, not hex: not sent", 6 - 1, r.skipped);    // upper case hex is lower-cased and taken
        eq("the upper-case EDID is taken lower case", 1, r.edid.size());
        for (int n : new int[] {1, 2, 3, 4}) {
            eq("a whole EDID of " + n + " blocks", 1, HdmiReport.of(info(), edidRead(edid(n, 3)), null, null, NOW).edid.size());
        }
        String[] many = new String[HdmiReport.MAX_EDIDS + 3];
        Arrays.fill(many, edid(2, 0));
        HdmiReport m = HdmiReport.of(info(), edidRead(many), null, null, NOW);
        eq("at most 16 EDIDs", HdmiReport.MAX_EDIDS, m.edid.size());
        eq("the rest counted as not sent", 3, m.skipped);
        // CEC: the last 10 minutes, valid frames and 5 V lines only
        HdmiReport c = report();
        List<String> frames = new ArrayList<>();
        for (HdmiReport.Message x : c.messages) frames.add(x.d + " " + x.f);
        eq("the last 10 minutes, valid entries only", Arrays.asList("S 04:8F", "H port=1 connected=true", "R 4F:82:10:00"), frames);
        yes("timed", c.timed);
        HdmiReport late = HdmiReport.of(info(), null, null, history(new String[] {"R"}, new String[] {"40:04"},
                new String[] {Long.toString(NOW + 11 * 60_000L)}), NOW);
        eq("a time from the future is no time of the window", 0, late.messages.size());
        // an older Core without times: everything it keeps, at most 300, the newest
        String[] dirs = new String[400], fr = new String[400];
        for (int k = 0; k < 400; k++) {
            dirs[k] = "R";
            fr[k] = String.format("40:%02X", k & 0xFF);
        }
        HdmiReport u = HdmiReport.of(info(), null, null, history(dirs, fr, null), NOW);
        yes("untimed", !u.timed);
        eq("at most 300 messages", HdmiReport.MAX_MESSAGES, u.messages.size());
        eq("the newest kept", "40:8F", u.messages.get(u.messages.size() - 1).f);
        eq("untimed messages carry no time", 0L, u.messages.get(0).t);
        eq("a device's name without control characters", "Soundbar", c.devices.get(1).name);
        HdmiReport odd = HdmiReport.of(info(), null, ok(CoreProtocol.KEY_LOGICAL, new int[] {4, 16, -1},
                CoreProtocol.KEY_PHYSICALS, new int[] {0x10000, 0, 0}, CoreProtocol.KEY_VENDORS, new int[] {0x1000000, 0, 0},
                CoreProtocol.KEY_NAMES, new String[] {"a", "b", "c"}), history(new String[] {"R"}, new String[] {"40:04"}, null), NOW);
        eq("only logical addresses 0 to 15", 1, odd.devices.size());
        eq("a physical address beyond 16 bits is not known", -1, odd.devices.get(0).physical);
        eq("a vendor id beyond 24 bits is not known", -1, odd.devices.get(0).vendor);
        // the description
        StringBuilder longNote = new StringBuilder();
        for (int k = 0; k < 1500; k++) longNote.append('a');
        eq("the description capped", HdmiReport.MAX_NOTE, HdmiReport.note(longNote.toString()).length());
        eq("control characters out, new lines kept", "one\ntwo", HdmiReport.note("one\n\u0000two\u001b"));
        // the body as the server takes it: under its caps even at the caps
        String[] big = new String[HdmiReport.MAX_EDIDS];
        Arrays.fill(big, edid(4, 9));
        String[] bd = new String[400], bf = new String[400];
        Arrays.fill(bd, "R");
        Arrays.fill(bf, "4F:A0:00:E0:91:00:01:02:03:04:05:06:07:08:09:0A");
        HdmiReport worst = HdmiReport.of(info(), edidRead(big), devices(), history(bd, bf, null), NOW).withNote(longNote.toString());
        int raw = worst.json().getBytes(StandardCharsets.UTF_8).length;
        yes("the largest body fits the server's cap (" + raw + " bytes)", raw <= Upload.MAX_JSON);
        yes("and its gzip too", Upload.gzip(worst.json().getBytes(StandardCharsets.UTF_8)).length <= Upload.MAX_GZIP);
    }

    /** Before the press, and what never goes too. */
    @Test void theScreenShowsEveryValueThatGoes() {
        HdmiReport r = report().withNote("HDMI 2 drops to 1080p");
        StringBuilder all = new StringBuilder();
        for (HdmiReport.Line l : r.lines(TimeZone.getTimeZone("UTC"))) all.append(Texts.render(ECHO, l)).append('\n');
        String s = all.toString(), flat = s.replace(" ", "").replace("\n", "");
        for (String v : new String[] {r.model, r.lumen, r.stock, r.unit, "HDMI 2 drops to 1080p"}) yes("the screen shows " + v, s.contains(v));
        for (HdmiReport.Edid e : r.edid) {
            yes("the screen shows EDID " + e.name, s.contains(e.name));
            yes("the screen shows every byte of " + e.name, flat.contains(e.hex));
        }
        for (HdmiReport.Message m : r.messages) yes("the screen shows the message " + m.f, s.contains(m.d + "  " + m.f));
        for (HdmiReport.Device d : r.devices) yes("the screen shows the device " + d.name, s.contains(d.name));
        yes("the time of a message", s.contains("10:15:07  S  04:8F"));
        yes("what never goes", s.contains(Texts.NEVER));
        yes("the screen holds no serial hash", !s.contains(SERIAL_SHA));
        HdmiReport none = HdmiReport.of(ok(), null, null, null, NOW);
        StringBuilder n = new StringBuilder();
        for (HdmiReport.Line l : none.lines(TimeZone.getTimeZone("UTC"))) n.append(Texts.render(ECHO, l)).append('\n');
        yes("unknown values are said so", n.toString().contains(Texts.MODEL + " [" + Texts.UNKNOWN));
        yes("no EDID, no CEC: said so", n.toString().contains(Texts.NO_EDID) && n.toString().contains(Texts.NO_CEC));
    }

    /** With No contact with Lumen servers there is no request at all. */
    @Test void theAnswerOfTheServerIsChecked() throws Exception {
        String json = report().json();
        try {
            Upload.send(Upload.URL, json, true);
            yes("No contact with Lumen servers stops the send", false);
        } catch (Upload.Failure f) {
            eq("No contact with Lumen servers: refused before any connection", Upload.Failure.NO_CONTACT, f.why);
        }
        AtomicInteger hits = new AtomicInteger();
        AtomicReference<String> got = new AtomicReference<>(), encoding = new AtomicReference<>(), type = new AtomicReference<>();
        AtomicInteger status = new AtomicInteger(201);
        AtomicReference<String> answer = new AtomicReference<>("{\"code\":\"LH-7R3EM1\",\"token\":\"AbCdEfGhIjKlMnOpQrStUv\","
                + "\"link\":\"https://t.me/Lumen_OS_Bot?start=h_AbCdEfGhIjKlMnOpQrStUv\"}");
        HttpServer srv = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        srv.createContext("/lumen/v1/hdmi", x -> {
            hits.incrementAndGet();
            encoding.set(x.getRequestHeaders().getFirst("Content-Encoding"));
            type.set(x.getRequestHeaders().getFirst("Content-Type"));
            try (InputStream in = new GZIPInputStream(x.getRequestBody())) {
                got.set(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (Exception e) {
                got.set("not gzip");
            }
            byte[] b = answer.get().getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status.get(), b.length);
            try (OutputStream o = x.getResponseBody()) {
                o.write(b);
            }
        });
        srv.start();
        String url = "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + srv.getAddress().getPort() + "/lumen/v1/hdmi";
        try {
            Upload.Result r = Upload.send(url, json, false);
            eq("one request", 1, hits.get());
            eq("the body as it was shown, gzip", json, got.get());
            eq("gzip", "gzip", encoding.get());
            eq("JSON", "application/json", type.get());
            eq("the code", "LH-7R3EM1", r.code);
            eq("the token", "AbCdEfGhIjKlMnOpQrStUv", r.token);
            eq("the link", "https://t.me/Lumen_OS_Bot?start=h_AbCdEfGhIjKlMnOpQrStUv", r.link);
            answer.set("{\"code\":\"LH-7R3EM1\",\"token\":\"AbCdEfGhIjKlMnOpQrStUv\",\"link\":\"https://evil.example/?start=h_AbCdEfGhIjKlMnOpQrStUv\"}");
            eq("a link elsewhere is dropped", "", Upload.send(url, json, false).link);
            String[][] badAnswers = {{"{\"code\":\"LR-UT45TQ\",\"token\":\"AbCdEfGhIjKlMnOpQrStUv\"}", "a problem report code"},
                    {"{\"code\":\"LH-7R3EMI\",\"token\":\"AbCdEfGhIjKlMnOpQrStUv\"}", "an I in the code"},
                    {"{\"code\":\"LH-7R3EM1\",\"token\":\"short\"}", "a short token"}, {"[]", "no object"}, {"<html>", "no JSON"}};
            for (String[] b : badAnswers) {
                answer.set(b[0]);
                try {
                    Upload.send(url, json, false);
                    yes("refused answer: " + b[1], false);
                } catch (Upload.Failure f) {
                    eq("refused answer: " + b[1], Upload.Failure.ANSWER, f.why);
                }
            }
            int[][] codes = {{429, 0}, {400, 1}, {413, 1}, {500, 2}, {200, 2}};
            String[] whys = {Upload.Failure.BUSY, Upload.Failure.REFUSED, Upload.Failure.SERVER};
            for (int[] c : codes) {
                status.set(c[0]);
                answer.set("{}");
                try {
                    Upload.send(url, json, false);
                    yes("HTTP " + c[0] + " is no send", false);
                } catch (Upload.Failure f) {
                    eq("HTTP " + c[0], whys[c[1]], f.why);
                }
            }
            status.set(201);
            int before = hits.get();
            StringBuilder huge = new StringBuilder();
            for (int k = 0; k <= Upload.MAX_JSON; k++) huge.append((char) ('a' + (k * 7919 % 26)));
            try {
                Upload.send(url, huge.toString(), false);
                yes("too big is no send", false);
            } catch (Upload.Failure f) {
                eq("too big: refused before any connection", Upload.Failure.TOO_BIG, f.why);
            }
            eq("no request for a refused body", before, hits.get());
        } finally {
            srv.stop(0);
        }
    }

    static Http.Request req(String method, String path, String body) {
        return new Http.Request(method, "/api/" + path, new LinkedHashMap<>(), body == null ? "" : body);
    }

    /** And never while No contact with Lumen servers is on. */
    @Test void thePageSendsExactlyItsPreviewOnce() {
        AtomicInteger takes = new AtomicInteger();
        List<String> sent = new ArrayList<>();
        AtomicReference<Boolean> cut = new AtomicReference<>(false);
        AtomicLong clock = new AtomicLong(NOW);
        List<HdmiReport> taken = new ArrayList<>();
        ReportApi api = new ReportApi(() -> {
            HdmiReport r = HdmiReport.of(info(), edidRead(edid(2, takes.incrementAndGet())), devices(), history(), NOW);
            taken.add(r);                                        // each read of Core differs (a new EDID byte)
            return r;
        }, json -> {
            sent.add(json);
            return Upload.answer("{\"code\":\"LH-7R3EM1\",\"token\":\"AbCdEfGhIjKlMnOpQrStUv\",\"link\":\"\"}");
        }, cut::get, ECHO, TimeZone.getTimeZone("UTC"), clock::get, new SecureRandom());
        Http.Response t = api.handle(req("GET", ReportApi.TEXT, null), ReportApi.TEXT, "phone");
        eq("the texts answer", 200, t.status);
        eq("the texts read nothing", 0, takes.get());
        cut.set(true);
        Map<String, Object> p = obj(parse(api.handle(req("GET", ReportApi.PREVIEW, null), ReportApi.PREVIEW, "phone").body));
        eq("No contact with Lumen servers: the reason", true, p.get("no_contact"));
        eq("No contact with Lumen servers: nothing read", 0, takes.get());
        yes("No contact with Lumen servers: no id", !p.containsKey("id"));
        cut.set(false);
        p = obj(parse(api.handle(req("GET", ReportApi.PREVIEW, null), ReportApi.PREVIEW, "phone").body));
        eq("the preview reads Core once", 1, takes.get());
        HdmiReport shown = taken.get(0);
        eq("the preview's body is the report's", shown.json(), p.get("body"));
        eq("nothing sent by a preview", 0, sent.size());
        String id = (String) p.get("id");
        eq("send by GET", 405, api.handle(req("GET", ReportApi.SEND, null), ReportApi.SEND, "phone").status);
        eq("send without an id", 400, api.handle(req("POST", ReportApi.SEND, "{}"), ReportApi.SEND, "phone").status);
        eq("send of an unknown id", 404, api.handle(req("POST", ReportApi.SEND, "{\"id\":\"00\"}"), ReportApi.SEND, "phone").status);
        cut.set(true);
        eq("send while the switch is on", 409, api.handle(req("POST", ReportApi.SEND, "{\"id\":\"" + id + "\"}"), ReportApi.SEND, "phone").status);
        eq("nothing sent while the switch is on", 0, sent.size());
        cut.set(false);
        Http.Response s = api.handle(req("POST", ReportApi.SEND, "{\"id\":\"" + id + "\",\"note\":\"no picture\"}"), ReportApi.SEND, "phone");
        eq("sent", 200, s.status);
        eq("exactly the preview with the note", Arrays.asList(shown.withNote("no picture").json()), sent);
        eq("the code to the page", "LH-7R3EM1", obj(parse(s.body)).get("code"));
        eq("one send per preview", 404, api.handle(req("POST", ReportApi.SEND, "{\"id\":\"" + id + "\"}"), ReportApi.SEND, "phone").status);
        p = obj(parse(api.handle(req("GET", ReportApi.PREVIEW, null), ReportApi.PREVIEW, "phone").body));
        clock.addAndGet(ReportApi.KEEP_MS);
        eq("a preview older than 15 minutes", 404,
                api.handle(req("POST", ReportApi.SEND, "{\"id\":\"" + p.get("id") + "\"}"), ReportApi.SEND, "phone").status);
        // chain: the report's paths first, every other path to the module's own Api (EDID info's stays GET only)
        WebAccess.Api own = (r, path, client) -> !"GET".equals(r.method) ? WebAccess.error(405, "read_only", "") : null;
        WebAccess.Api both = ReportApi.chain(api, own);
        eq("a module path goes to the module's Api", 405, both.handle(req("PUT", "file", "x"), "file", "phone").status);
        eq("the report's path stays the report's", 200, both.handle(req("GET", ReportApi.TEXT, null), ReportApi.TEXT, "phone").status);
        eq("an unknown path stays unknown", null, ReportApi.chain(api, (r, path, client) -> null).handle(req("GET", "x", null), "x", "phone"));
    }

    /** The screen looks its texts up by name, so no compiler asks for them. */
    @Test void everyKeyHasAText() throws Exception {
        String texts = Files.readString(Path.of(System.getProperty("report.texts")));
        for (String key : Texts.ALL) yes(key, texts.contains("name=\"" + key + "\""));
    }
}
