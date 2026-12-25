// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.lumen.control.KeyAction;
import org.lumen.control.RemoteKey;
import org.lumen.control.vcontrol.Json;

/**
 * The endpoints of the API: one table of operations ({@link #operations}), the only
 * way a request reaches the projector, so the OpenAPI document (assets/lumen_netapi/openapi.json, test OpenApiTest)
 * can be checked against it. Checks the token, the body and the value against what this unit offers, then asks the
 * {@link Projector}. Plain Java, any thread; the server calls it once per request.
 */
public final class Router implements HttpServer.Handler {
    public static final int API = 1;
    static final String V = "/v1/";
    static final String ON = "on", OFF = "off", STANDBY = "standby", MUTE = "mute", UNMUTE = "unmute";
    /**
     * The one web page that may call the API from a browser and read its answers: the API documentation of the Lumen
     * site (its Try it). Any other origin gets no CORS header, so a page elsewhere still cannot read an answer, and
     * the page the projector serves itself ({@link #PAGES}) needs none (same origin).
     */
    public static final String SITE = "https://lumen-os.net";
    /** The documentation the projector serves itself, open: path to its file in assets/lumen_netapi/. */
    static final Map<String, String> PAGES = map("/docs", "docs.html", "/docs.css", "docs.css", "/docs.js", "docs.js",
            "/openapi.json", "openapi.json");
    /** The pages' own policy: their script and style only, calls only to this projector. */
    static final String PAGE_CSP = "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; "
            + "img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    /** Named settings: the path and the menu feature it reads and writes. */
    static final Map<String, String> SETTINGS = map("picture/mode", "picture.mode", "iris", "picture.iris", "light", "lamp");
    /** Named actions. */
    static final Map<String, String> ACTIONS = map("keystone/auto", "keystone.ak_now");
    /** Named screens: the lens and corner screens a remote moves with its arrows. */
    static final Map<String, String> SCREENS = map("focus/manual", "focus.manual", "lens/zoom", "zoom",
            "lens/shift", "zoom.move", "lens/memory", "zoom.memory", "keystone/manual", "keystone.manual");
    /**
     * The lens steps: the path, then its motor and direction ({@link Projector#lensMotors}, {@link Projector#lensStep}).
     * One call moves the motor {@code ?steps=} steps (1 to {@link #MAX_STEPS}, default 1) with no screen.
     */
    static final Map<String, String[]> MOVES = moves("focus/near", Projector.FOCUS, "near", "focus/far", Projector.FOCUS, "far",
            "lens/zoom/bigger", Projector.ZOOM, "bigger", "lens/zoom/smaller", Projector.ZOOM, "smaller",
            "lens/shift/up", Projector.SHIFT, "up", "lens/shift/down", Projector.SHIFT, "down",
            "lens/shift/left", Projector.SHIFT, "left", "lens/shift/right", Projector.SHIFT, "right");
    /** The most steps one lens step call takes. */
    static final int MAX_STEPS = 10;
    /** The query field that carries a link token (a client paired with {@code link}: Pairing.linkClient). */
    static final String TOKEN_PARAM = "token";
    /** The words of the one-call setting commands besides a value: the next or previous option, a slider step. */
    static final String NEXT = "next", PREVIOUS = "previous", UP = "up", DOWN = "down";

    /** The files of {@link #PAGES} (the app's assets on Android); null for a file it does not have. */
    public interface Pages {
        String get(String name);
    }

    interface Answer {
        Http.Response of(Http.Request r, String id) throws Http.Bad;
    }

    /**
     * One operation: method, path ({id}: a feature id, or a stored lens position's id), whether the router checks the
     * token first, the answer.
     */
    static final class Op {
        final String method, path;
        final boolean token;
        /** False when this unit lacks what the path needs: left out of {@link Router#endpoints}. */
        final BooleanSupplier offered;
        final Answer answer;

        Op(String method, String path, boolean token, BooleanSupplier offered, Answer answer) {
            this.method = method;
            this.path = path;
            this.token = token;
            this.offered = offered;
            this.answer = answer;
        }

        /**
         * The {id} of {@code p} when this template path takes it, "" when {@code p} is this exact path, else null. The
         * router drops trailing slashes first, so an {id} at the end is never empty; an {id} inside the path is one
         * segment, never empty.
         */
        String match(String p) {
            int at = path.indexOf("{id}");
            if (at < 0) return path.equals(p) ? "" : null;
            String prefix = path.substring(0, at), suffix = path.substring(at + "{id}".length());
            if (!p.startsWith(prefix) || !p.endsWith(suffix) || p.length() <= prefix.length() + suffix.length()) return null;
            String id = p.substring(prefix.length(), p.length() - suffix.length());
            return suffix.isEmpty() || id.indexOf('/') < 0 ? id : null;
        }
    }

    /**
     * How long a lens move call waits for the lens before it answers 202 (the move goes on): below the 3 s after which
     * HTWebRemote gives up on an HTTP command, so a controller sees a success, not a timeout.
     */
    static final long LENS_WAIT_MS = 2_500;
    /** The 409 reason while a lens move runs (one at a time: this API's or the projector's own list's). */
    static final String LENS_MOVING = "lens_moving";

    /**
     * The lens moves of this API: one at a time, each on its own thread, so a call answers when the lens stopped or,
     * after its wait, with 202 while the move goes on ({@code GET /v1/lens/memory} shows it). Keeps the last move and
     * how it ended.
     */
    static final class LensMoves {
        static final String MOVING = "moving", DONE = "done", REFUSED = "refused", FAILED = "failed";
        private final Projector projector;
        /** The slot of the recall running, -1 for a step move or none. */
        private int slot = -1;
        /** The state of the move running or the last one, null before the first move. */
        private String state;
        /** The last recall: its slot and state (null before the first recall). */
        private int lastSlot;
        private String lastState;
        private Projector.Outcome outcome;

        LensMoves(Projector projector) {
            this.projector = projector;
        }

        synchronized boolean running() { return MOVING.equals(state); }

        /** The last recall as {slot, state}, null before the first one. */
        synchronized Json.Obj last() {
            return lastState == null ? null : new Json.Obj().put("slot", lastSlot).put("state", lastState);
        }

        /**
         * Moves to {@code id} and waits for the answer at most {@code waitMs}: the outcome, null when the move still
         * runs, refused {@link #LENS_MOVING} (nothing sent) while another move runs.
         */
        Projector.Outcome move(int id, long waitMs) {
            return run(id, () -> projector.lensRecall(id), waitMs);
        }

        /** A lens step move ({@code job}), one at a time with the recalls; not kept as the last recall. */
        Projector.Outcome step(Supplier<Projector.Outcome> job, long waitMs) {
            return run(-1, job, waitMs);
        }

        private Projector.Outcome run(int id, Supplier<Projector.Outcome> job, long waitMs) {
            CountDownLatch done = new CountDownLatch(1);
            synchronized (this) {
                if (running()) return Projector.Outcome.refused(LENS_MOVING);
                if (id >= 0) {
                    lastSlot = slot = id;
                    lastState = MOVING;
                }
                state = MOVING;
                outcome = null;
            }
            Thread t = new Thread(() -> {
                Projector.Outcome o;
                try {
                    o = job.get();
                } catch (RuntimeException e) {
                    o = Projector.Outcome.FAILED;
                }
                finish(o);
                done.countDown();
            }, "netapi-lens");
            t.setDaemon(true);
            t.start();
            try {
                if (!done.await(waitMs, TimeUnit.MILLISECONDS)) return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            synchronized (this) {
                return outcome;
            }
        }

        private synchronized void finish(Projector.Outcome o) {
            outcome = o == null ? Projector.Outcome.FAILED : o;
            Projector.Outcome.Kind k = outcome.kind;
            state = k == Projector.Outcome.Kind.DONE ? DONE : k == Projector.Outcome.Kind.REFUSED ? REFUSED : FAILED;
            if (slot >= 0) lastState = state;
            slot = -1;
        }
    }

    private final Projector projector;
    private final Pairing pairing;
    private final Pages pages;
    private final List<Op> ops = new ArrayList<>();
    private final LensMoves moves;
    private final long lensWaitMs;

    public Router(Projector projector, Pairing pairing) {
        this(projector, pairing, name -> null);
    }

    public Router(Projector projector, Pairing pairing, Pages pages) {
        this(projector, pairing, pages, LENS_WAIT_MS);
    }

    Router(Projector projector, Pairing pairing, Pages pages, long lensWaitMs) {
        this.projector = projector;
        this.pairing = pairing;
        this.pages = pages;
        this.moves = new LensMoves(projector);
        this.lensWaitMs = lensWaitMs;
        table();
    }

    /** Every operation, in the order {@link #endpoints} lists them. */
    private void table() {
        BooleanSupplier always = () -> true;
        add("GET", "/", false, always, (r, id) -> redirect("/docs"));
        for (Map.Entry<String, String> e : PAGES.entrySet()) {
            String file = e.getValue();
            add("GET", e.getKey(), false, always, (r, id) -> page(file));
        }
        add("GET", V + "info", false, always, (r, id) -> ok(info()));
        add("POST", V + "pair", false, always, (r, id) -> pair(body(r)));
        add("DELETE", V + "pair", false, always, (r, id) -> forget(r));
        add("GET", V + "capabilities", true, always, (r, id) -> ok(capabilities()));
        add("GET", V + "state", true, always, (r, id) -> ok(state()));
        add("GET", V + "status", true, always, (r, id) -> ok(status()));
        add("GET", V + "signal", true, () -> projector.signal() != null, (r, id) -> ok(signal()));
        add("GET", V + "power", true, always, (r, id) -> ok(new Json.Obj().put("power", power())));
        add("PUT", V + "power", true, always, (r, id) -> power(body(r)));
        add("GET", V + "input", true, always,
                (r, id) -> ok(new Json.Obj().put("input", projector.input()).put("inputs", new ArrayList<Object>(projector.inputs()))));
        add("PUT", V + "input", true, always, (r, id) -> input(body(r)));
        add("GET", V + "volume", true, always, (r, id) -> ok(volumeObj()));
        add("PUT", V + "volume", true, always, (r, id) -> volume(body(r)));
        add("POST", V + "key", true, always, (r, id) -> key(body(r), null));
        add("GET", V + "settings", true, always, (r, id) -> ok(settings()));
        BooleanSupplier picture = () -> projector.pictureOff() != null;
        add("GET", V + "picture/mute", true, picture, (r, id) -> ok(new Json.Obj().put("mute", pictureOff())));
        add("PUT", V + "picture/mute", true, picture, (r, id) -> pictureMute(body(r)));
        add("POST", V + "focus/auto", true, () -> has("focus.af_now"), (r, id) -> {
            feature("focus.af_now");                           // the unit's autofocus row: else 501
            return outcome(projector.autofocus(), new Json.Obj().put("autofocus", true));
        });
        for (Map.Entry<String, String> e : SETTINGS.entrySet()) {
            String f = e.getValue();
            BooleanSupplier offered = () -> has(f);
            add("GET", V + e.getKey(), true, offered, (r, id) -> setting(f));
            add("PUT", V + e.getKey(), true, offered, (r, id) -> setting(f, body(r)));
        }
        for (Map.Entry<String, String> e : ACTIONS.entrySet()) {
            String f = e.getValue();
            add("POST", V + e.getKey(), true, () -> has(f), (r, id) -> action(f));
        }
        for (Map.Entry<String, String> e : SCREENS.entrySet()) {
            String f = e.getValue();
            add("POST", V + e.getKey(), true, () -> has(f), (r, id) -> screen(f, body(r)));
        }
        BooleanSupplier lens = projector::hasLensMemory;
        add("GET", V + "lens/memory", true, lens, (r, id) -> ok(lensMemory()));
        add("POST", V + "lens/memory/{id}/recall", true, lens, (r, id) -> recall(id));
        // one call each, for home theater controllers: POST, no body, the value in the path
        add("POST", V + "power/{id}", true, always, (r, id) -> powerTo(id));
        add("POST", V + "picture/mute/{id}", true, picture, (r, id) -> pictureMuteTo(id));
        add("POST", V + "input/{id}", true, always, (r, id) -> inputTo(id));
        add("POST", V + "volume/{id}", true, always, (r, id) -> volumeTo(id));
        for (Map.Entry<String, String> e : SETTINGS.entrySet()) {
            String f = e.getValue();                          // a template: commands() names what the unit takes
            add("POST", V + e.getKey() + "/{id}", true, always, (r, id) -> settingTo(f, id));
        }
        for (Map.Entry<String, String[]> e : MOVES.entrySet()) {
            String motor = e.getValue()[0], dir = e.getValue()[1];
            add("POST", V + e.getKey(), true, () -> projector.lensMotors().contains(motor), (r, id) -> step(r, motor, dir));
        }
        add("GET", V + "settings/{id}", true, always, (r, id) -> setting(id));
        add("PUT", V + "settings/{id}", true, always, (r, id) -> setting(id, body(r)));
        add("POST", V + "actions/{id}", true, always, (r, id) -> action(id));
        add("POST", V + "screens/{id}", true, always, (r, id) -> screen(id, body(r)));
    }

    private void add(String method, String path, boolean token, BooleanSupplier offered, Answer answer) {
        ops.add(new Op(method, path, token, offered, answer));
    }

    /** Every operation as "METHOD path" (OPTIONS, the CORS preflight, answers for every path and is not listed). */
    List<String> operations() {
        List<String> out = new ArrayList<>();
        for (Op o : ops) out.add(o.method + " " + o.path);
        return out;
    }

    public Http.Response handle(Http.Request r) {
        Http.Response out;
        try {
            out = route(r);
        } catch (Http.Bad b) {
            out = error(b.status, b.code, b.getMessage());
        } catch (RuntimeException e) {
            out = error(500, "internal", e.getClass().getSimpleName());
        }
        return cors(r, out);
    }

    /** The site's page may read the answer; nothing is added for any other origin. */
    static Http.Response cors(Http.Request r, Http.Response out) {
        if (!SITE.equals(r.header("origin"))) return out;
        return out.with("Access-Control-Allow-Origin", SITE).with("Vary", "Origin");
    }

    private Http.Response route(Http.Request r) throws Http.Bad {
        String p = r.path;
        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        List<Op> here = new ArrayList<>();
        String id = null;
        for (Op o : ops) {
            String m = o.match(p);
            if (m == null) continue;
            here.add(o);
            id = m;
        }
        if (r.method.equals("OPTIONS")) {
            if (here.isEmpty()) throw notFound();
            return preflight(r, here);
        }
        if (here.isEmpty() && !p.startsWith(V)) throw notFound();
        boolean open = !here.isEmpty() && !here.get(0).token;      // a path is open, or not, for all its methods
        if (!open && client(r) == null) throw unauthorized();
        if (here.isEmpty()) throw notFound();
        for (Op o : here) if (o.method.equals(r.method)) return o.answer.of(r, id);
        throw notAllowed();
    }

    /**
     * The CORS preflight a browser sends before a call with a token or a JSON body (it carries no token): the methods
     * of the path, and the CORS grant when it comes from {@link #SITE}.
     */
    private static Http.Response preflight(Http.Request r, List<Op> here) {
        StringBuilder methods = new StringBuilder();
        for (Op o : here) methods.append(methods.length() == 0 ? "" : ", ").append(o.method);
        Http.Response out = new Http.Response(204, null, "", new LinkedHashMap<>()).with("Allow", "OPTIONS, " + methods);
        if (!SITE.equals(r.header("origin"))) return out;
        return out.with("Access-Control-Allow-Methods", methods.toString())
                .with("Access-Control-Allow-Headers", "Authorization, Content-Type")
                .with("Access-Control-Max-Age", "600");
    }

    // ------------------------------------------------------------------ endpoints

    private static Http.Response redirect(String to) {
        return new Http.Response(302, null, "", new LinkedHashMap<>()).with("Location", to);
    }

    private Http.Response page(String file) throws Http.Bad {
        String text = pages.get(file);
        if (text == null) throw notFound();
        return new Http.Response(200, type(file), text, new LinkedHashMap<>())
                .with("Content-Security-Policy", PAGE_CSP).with("X-Content-Type-Options", "nosniff");
    }

    static String type(String file) {
        if (file.endsWith(".html")) return "text/html; charset=utf-8";
        if (file.endsWith(".css")) return "text/css; charset=utf-8";
        if (file.endsWith(".js")) return "text/javascript; charset=utf-8";
        return Http.JSON;
    }

    private Json.Obj info() {
        Json.Obj o = new Json.Obj().put("api", API);
        for (Map.Entry<String, String> e : projector.info().entrySet()) o.put(e.getKey(), e.getValue());
        return o.put("id", pairing.id()).put("auth", "bearer").put("pairing", "pin");
    }

    private Http.Response pair(Map<String, Object> body) throws Http.Bad {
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

    private Http.Response forget(Http.Request r) throws Http.Bad {
        String t = client(r);
        if (t == null || !pairing.forget(t)) throw unauthorized();
        return ok(new Json.Obj().put("forgotten", true));
    }

    private Json.Obj capabilities() {
        List<Object> features = new ArrayList<>();
        for (Projector.Feature f : projector.features()) features.add(feature(f));
        List<Object> endpoints = new ArrayList<>(endpoints());
        List<Object> keys = new ArrayList<>();
        for (RemoteKey k : RemoteKey.values()) keys.add(k.name().toLowerCase(Locale.ROOT));
        return new Json.Obj().put("features", features).put("endpoints", endpoints).put("keys", keys)
                .put("inputs", new ArrayList<Object>(projector.inputs())).put("commands", new ArrayList<Object>(commands()))
                .put("motors", new ArrayList<Object>(motors()));
    }

    /** The lens motors this unit steps by command, in {@link #MOVES} order. */
    private List<String> motors() {
        List<String> out = new ArrayList<>();
        java.util.Set<String> m = projector.lensMotors();
        for (String[] v : MOVES.values()) if (m.contains(v[0]) && !out.contains(v[0])) out.add(v[0]);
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
        for (int v = 0; v <= vol[0]; v++) out.add("volume/" + v);
        Map<String, Projector.Feature> fs = features();
        for (Map.Entry<String, String> e : SETTINGS.entrySet()) {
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
        for (Map.Entry<String, String> e : ACTIONS.entrySet()) if (fs.containsKey(e.getValue())) out.add(e.getKey());
        java.util.Set<String> m = projector.lensMotors();
        for (Map.Entry<String, String[]> e : MOVES.entrySet()) if (m.contains(e.getValue()[0])) out.add(e.getKey());
        if (projector.hasLensMemory()) out.add("lens/memory/{id}/recall");
        return out;
    }

    /** The paths below /v1/ this unit answers, in table order (a named endpoint whose feature it lacks is left out). */
    List<String> endpoints() {
        List<String> out = new ArrayList<>();
        for (Op o : ops) {
            if (!o.path.startsWith(V) || o.path.endsWith("/{id}")) continue;
            String name = o.path.substring(V.length());
            if (!out.contains(name) && o.offered.getAsBoolean()) out.add(name);
        }
        return out;
    }

    private String power() { return projector.awake() ? ON : STANDBY; }

    private Json.Obj state() {
        return status().put("settings", settings());
    }

    /**
     * The quick part of the state for a client that asks often (Home Assistant every few seconds): power, picture
     * off, input and volume, each one cheap Core call; no device read of every menu setting (that is
     * {@code GET /v1/state}, as the menu reads when it opens).
     */
    private Json.Obj status() {
        Json.Obj o = new Json.Obj().put("power", power());
        Boolean off = projector.pictureOff();
        if (off != null) o.put("picture_mute", off);
        o.put("input", projector.input());
        return o.put("volume", volumeObj());
    }

    /** The prefix of lumen-signal's HDR tokens (hdr_sdr ...): the API names the kind without it (sdr, hdr10 ...). */
    static final String HDR_PREFIX = "hdr_";

    /**
     * GET signal: the signal on screen as the projector's signal panel reads it: {@code active} (an HDMI input shows a
     * picture), the input, the resolution, its nominal refresh rate in Hz (23.976, 59.94) and the HDR kind; 501 where the unit has no signal
     * reader.
     */
    private Json.Obj signal() throws Http.Bad {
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

    private Json.Obj settings() {
        Map<String, Projector.Feature> fs = features();
        Json.Obj o = new Json.Obj();
        for (Map.Entry<String, String> e : projector.read().entrySet()) {
            Projector.Feature f = fs.get(e.getKey());
            if (f != null && (f.settable() || Projector.INFO.equals(f.kind))) o.put(e.getKey(), e.getValue());
        }
        return o;
    }

    private Http.Response power(Map<String, Object> body) throws Http.Bad {
        String want = text(need(body, "power"));
        if (ON.equals(want)) return ok(new Json.Obj().put("power", ON));       // it answers, so it is on
        if (!"standby".equals(want)) throw badValue("power", "on, standby");
        return outcome(projector.standby(), new Json.Obj().put("power", "standby"));
    }

    private boolean pictureOff() throws Http.Bad {
        Boolean off = projector.pictureOff();
        if (off == null) throw notSupported("picture/mute");
        return off;
    }

    private Http.Response pictureMute(Map<String, Object> body) throws Http.Bad {
        boolean off = pictureOff();
        boolean want = bool(need(body, "mute"), "mute");
        if (want == off) return ok(new Json.Obj().put("mute", want));
        return outcome(projector.pictureOff(want), new Json.Obj().put("mute", want));
    }

    private Http.Response input(Map<String, Object> body) throws Http.Bad {
        List<String> inputs = projector.inputs();
        String want = text(need(body, "input"));
        if (!inputs.contains(want)) throw badValue("input", String.join(", ", inputs));
        return outcome(projector.input(want), new Json.Obj().put("input", want));
    }

    private Json.Obj volumeObj() {
        int[] v = projector.volume();
        return new Json.Obj().put("volume", v[1]).put("max", v[0]).put("mute", projector.muted());
    }

    private Http.Response volume(Map<String, Object> body) throws Http.Bad {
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

    /** GET of a setting: the feature and its value now. */
    private Http.Response setting(String id) throws Http.Bad {
        Projector.Feature f = feature(id);
        return ok(feature(f).put("value", projector.read().get(id)));
    }

    /** PUT of a setting: a toggle, choice or slider, its value checked against the feature. */
    private Http.Response setting(String id, Map<String, Object> body) throws Http.Bad {
        Projector.Feature f = feature(id);
        if (!f.settable()) throw notAllowed();
        String v = value(f, need(body, "value"));
        return outcome(projector.set(id, v), new Json.Obj().put("id", id).put("value", v));
    }

    private Http.Response action(String id) throws Http.Bad {
        Projector.Feature f = feature(id);
        if (!Projector.ACTION.equals(f.kind)) throw notAllowed();
        return outcome(projector.run(id), new Json.Obj().put("id", id).put("done", true));
    }

    private Http.Response screen(String id, Map<String, Object> body) throws Http.Bad {
        Projector.Feature f = feature(id);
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

    /** The stored lens positions now: 501 where the unit keeps none, 503 when they could not be read. */
    private Projector.LensMemory lensNow() throws Http.Bad {
        if (!projector.hasLensMemory()) throw notSupported("lens memory");
        Projector.LensMemory m = projector.lensMemory();
        if (m == null) throw new Http.Bad(503, "not_ready", "the lens memory could not be read now");
        return m;
    }

    /** GET lens/memory: the slots, where the lens stands, whether it moves, this API's last move. */
    private Json.Obj lensMemory() throws Http.Bad {
        Projector.LensMemory m = lensNow();
        List<Object> slots = new ArrayList<>();
        for (Projector.LensSlot s : m.slots) slots.add(new Json.Obj().put("id", s.id).put("name", s.name));
        Json.Obj o = new Json.Obj().put("slots", slots);
        if (m.current >= 0) o.put("current", m.current);
        o.put("moving", m.moving || moves.running());
        Json.Obj last = moves.last();
        return last == null ? o : o.put("recall", last);
    }

    /**
     * POST lens/memory/{id}/recall: a slot of the list (else 404), refused while a move runs or a lens screen holds the
     * motors, then the move: 200 when the lens stopped within the wait, 202 while it still moves.
     */
    private Http.Response recall(String slot) throws Http.Bad {
        Projector.LensMemory m = lensNow();
        Projector.LensSlot hit = null;
        for (Projector.LensSlot s : m.slots) if (Integer.toString(s.id).equals(slot)) hit = s;
        if (hit == null) throw new Http.Bad(404, "not_found", "no lens memory slot " + slot);
        int id = hit.id;
        if (m.moving) return outcome(Projector.Outcome.refused(LENS_MOVING), null);
        String busy = projector.lensBusy();
        if (busy != null) return outcome(Projector.Outcome.refused(busy), null);
        Projector.Outcome o = moves.move(id, lensWaitMs);
        if (o == null) return new Http.Response(202, new Json.Obj().put("slot", id).put("moving", true).toString());
        return outcome(o, new Json.Obj().put("slot", id).put("done", true));
    }

    // ------------------------------------------------------------------ one-call commands (POST, no body)

    /** POST power/{id}: on (answers while awake, as PUT), standby (the remote's power key sleep). */
    private Http.Response powerTo(String id) throws Http.Bad {
        if (ON.equals(id)) return ok(new Json.Obj().put("power", ON));
        if (!STANDBY.equals(id)) throw unknown("power", ON + ", " + STANDBY);
        return outcome(projector.standby(), new Json.Obj().put("power", STANDBY));
    }

    /** POST picture/mute/{id}: on = the picture off (Turn off screen), off = back. */
    private Http.Response pictureMuteTo(String id) throws Http.Bad {
        if (!ON.equals(id) && !OFF.equals(id)) throw unknown("picture mute", ON + ", " + OFF);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("mute", ON.equals(id));
        return pictureMute(b);
    }

    /** POST input/{id}: one of the unit's inputs. */
    private Http.Response inputTo(String id) throws Http.Bad {
        List<String> inputs = projector.inputs();
        if (!inputs.contains(id)) throw unknown("input", String.join(", ", inputs));
        return outcome(projector.input(id), new Json.Obj().put("input", id));
    }

    /** POST volume/{id}: up, down (one step), mute, unmute, or a level 0..max. */
    private Http.Response volumeTo(String id) throws Http.Bad {
        Map<String, Object> b = new LinkedHashMap<>();
        if (UP.equals(id) || DOWN.equals(id)) b.put("step", UP.equals(id) ? 1 : -1);
        else if (MUTE.equals(id) || UNMUTE.equals(id)) b.put("mute", MUTE.equals(id));
        else if (id.matches("\\d{1,3}")) b.put("volume", id);
        else throw unknown("volume", "up, down, mute, unmute, 0.." + projector.volume()[0]);
        return volume(b);
    }

    /**
     * POST picture/mode/{id}, iris/{id}, light/{id}: an option or a level written as PUT writes it; next and previous
     * (a choice: the option after or before the one now, in the menu's order, round), up and down (a slider: one step,
     * held at its ends).
     */
    private Http.Response settingTo(String f, String id) throws Http.Bad {
        Projector.Feature feat = feature(f);
        String v;
        if (Projector.CHOICE.equals(feat.kind) && (NEXT.equals(id) || PREVIOUS.equals(id))) {
            int at = feat.options.indexOf(projector.read().get(f)), n = feat.options.size();
            if (at < 0) throw new Http.Bad(503, "not_ready", f + " cannot be read now");
            v = feat.options.get((at + (NEXT.equals(id) ? 1 : n - 1)) % n);
        } else if (Projector.SLIDER.equals(feat.kind) && (UP.equals(id) || DOWN.equals(id))) {
            int now;
            try {
                now = Integer.parseInt(projector.read().get(f));
            } catch (RuntimeException e) {
                throw new Http.Bad(503, "not_ready", f + " cannot be read now");
            }
            int want = Math.max(feat.min, Math.min(feat.max, now + (UP.equals(id) ? 1 : -1)));
            if (want == now) return ok(new Json.Obj().put("id", f).put("value", Integer.toString(now)));
            v = Integer.toString(want);
        } else if (Projector.CHOICE.equals(feat.kind) && !feat.options.contains(id)) {
            throw unknown(f, NEXT + ", " + PREVIOUS + ", " + String.join(", ", feat.options));
        } else if (Projector.SLIDER.equals(feat.kind) && !id.matches("-?\\d{1,4}")) {
            throw unknown(f, UP + ", " + DOWN + ", " + feat.min + ".." + feat.max);
        } else {
            v = value(feat, id);
        }
        return outcome(projector.set(f, v), new Json.Obj().put("id", f).put("value", v));
    }

    /**
     * POST focus/near ... lens/shift/right: {@code steps} short steps of one motor with no screen (query {@code steps}
     * or the body's), one lens move at a time; 200 when the motor stopped within the wait, 202 while it still moves.
     */
    private Http.Response step(Http.Request r, String motor, String dir) throws Http.Bad {
        if (!projector.lensMotors().contains(motor)) throw notSupported(motor + " steps");
        int n = steps(r);
        if (moves.running()) return outcome(Projector.Outcome.refused(LENS_MOVING), null);
        String busy = projector.lensBusy();
        if (busy != null) return outcome(Projector.Outcome.refused(busy), null);
        Projector.Outcome o = moves.step(() -> projector.lensStep(motor, dir, n), lensWaitMs);
        Json.Obj what = new Json.Obj().put("motor", motor).put("direction", dir).put("steps", n);
        if (o == null) return new Http.Response(202, what.put("moving", true).toString());
        return outcome(o, what.put("done", true));
    }

    /** The steps of a lens step call: the query's, else the body's, else 1; 1 to {@link #MAX_STEPS}. */
    static int steps(Http.Request r) throws Http.Bad {
        Object v = r.param("steps");
        if (v == null) v = body(r).get("steps");
        if (v == null) return 1;
        int n = number(v, "steps");
        if (n < 1 || n > MAX_STEPS) throw badValue("steps", "1.." + MAX_STEPS);
        return n;
    }

    /**
     * The token that lets this request in: the Authorization header's when a client holds it, or else a link token in
     * the address ({@code ?token=}, only a client that paired with {@code link}); null otherwise. A header token is
     * never looked for in the address, so a token paired without link stays out of links, logs and histories.
     */
    private String client(Http.Request r) {
        String t = token(r);
        if (t != null) return pairing.client(t) != null ? t : null;
        String q = r.param(TOKEN_PARAM);
        return q != null && pairing.linkClient(q) != null ? q : null;
    }

    // ------------------------------------------------------------------ checks and answers

    private Map<String, Projector.Feature> features() {
        Map<String, Projector.Feature> m = new LinkedHashMap<>();
        for (Projector.Feature f : projector.features()) m.put(f.id, f);
        return m;
    }

    private boolean has(String id) { return features().containsKey(id); }

    private Projector.Feature feature(String id) throws Http.Bad {
        Projector.Feature f = features().get(id);
        if (f == null) throw notSupported(id);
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

    static Http.Response ok(Json.Obj o) { return new Http.Response(200, o.toString()); }

    @Override public Http.Response refuse(int status, String code, String message) { return error(status, code, message); }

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

    /** An {id} the command does not take: 404 with what it takes. */
    private static Http.Bad unknown(String what, String allowed) {
        return new Http.Bad(404, "not_found", what + " takes: " + allowed);
    }

    private static Map<String, String[]> moves(String... v) {
        Map<String, String[]> m = new LinkedHashMap<>();
        for (int i = 0; i < v.length; i += 3) m.put(v[i], new String[] {v[i + 1], v[i + 2]});
        return m;
    }

    private static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
}
