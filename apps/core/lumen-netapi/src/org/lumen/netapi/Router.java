// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.body;
import static org.lumen.netapi.Answers.error;
import static org.lumen.netapi.Answers.notAllowed;
import static org.lumen.netapi.Answers.notFound;
import static org.lumen.netapi.Answers.ok;
import static org.lumen.netapi.Answers.unauthorized;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.lumen.control.Projector;
import org.lumen.json.Json;

/**
 * The endpoints of the API: one table of operations ({@link #operations}), the only
 * way a request reaches the projector, so the OpenAPI document (assets/lumen_netapi/openapi.json, test OpenApiTest)
 * can be checked against it. A row says who may ask (token) and when the unit has it (offered); the answers are in one class for each
 * group of addresses: {@link DocPages}, {@link Access}, {@link StatePaths}, {@link ControlPaths}, {@link SettingPaths}, {@link LensPaths}. Plain Java, any thread; the
 * server calls it once per request.
 */
public final class Router implements HttpServer.Handler {
    public static final int API = 1;
    static final String V = "/v1/";
    /**
     * The one web page that may call the API from a browser and read its answers: the API documentation of the Lumen
     * site (its Try it). Any other origin gets no CORS header, so a page elsewhere still cannot read an answer, and
     * the page the projector serves itself ({@link DocPages#PAGES}) needs none (same origin).
     */
    public static final String SITE = "https://lumen-os.net";

    /** Named settings: the path and the menu feature it reads and writes. */
    static final Map<String, String> SETTINGS = map("picture/mode", "picture.mode", "iris", "picture.iris", "light", "lamp");
    /** Named actions. */
    static final Map<String, String> ACTIONS = map("keystone/auto", "keystone.ak_now");
    /** Named screens: the lens and corner screens a remote moves with its arrows. */
    static final Map<String, String> SCREENS = map("focus/manual", "focus.manual", "lens/zoom", "zoom",
            "lens/shift", "zoom.move", "lens/memory", "zoom.memory", "keystone/manual", "keystone.manual");
    /**
     * The lens steps: the path, then its motor and direction ({@link Projector#lensMotors}, {@link Projector#lensStep}).
     * One call moves the motor {@code ?steps=} steps (1 to {@link LensPaths#MAX_STEPS}, default 1) with no screen.
     */
    static final Map<String, String[]> MOVES = moves("focus/near", Projector.FOCUS, "near", "focus/far", Projector.FOCUS, "far",
            "lens/zoom/bigger", Projector.ZOOM, "bigger", "lens/zoom/smaller", Projector.ZOOM, "smaller",
            "lens/shift/up", Projector.SHIFT, "up", "lens/shift/down", Projector.SHIFT, "down",
            "lens/shift/left", Projector.SHIFT, "left", "lens/shift/right", Projector.SHIFT, "right");

    /** The files of {@link DocPages#PAGES} (the app's assets on Android); null for a file it does not have. */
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

    private final Projector projector;
    private final DocPages docs;
    private final Access access;
    private final ControlPaths control;
    private final SettingPaths settings;
    private final StatePaths state;
    private final LensPaths lens;
    private final List<Op> ops = new ArrayList<>();

    public Router(Projector projector, Pairing pairing) {
        this(projector, pairing, name -> null);
    }

    public Router(Projector projector, Pairing pairing, Pages pages) {
        this(projector, pairing, pages, LensPaths.WAIT_MS);
    }

    Router(Projector projector, Pairing pairing, Pages pages, long lensWaitMs) {
        this.projector = projector;
        docs = new DocPages(pages);
        access = new Access(projector, pairing);
        control = new ControlPaths(projector);
        settings = new SettingPaths(projector, control);
        state = new StatePaths(projector, control, settings);
        lens = new LensPaths(projector, lensWaitMs);
        table();
    }

    /** Every operation, in the order {@link #endpoints} lists them. */
    private void table() {
        BooleanSupplier always = () -> true;
        add("GET", "/", false, always, (r, id) -> DocPages.redirect("/docs"));
        for (Map.Entry<String, String> e : DocPages.PAGES.entrySet()) {
            String file = e.getValue();
            add("GET", e.getKey(), false, always, (r, id) -> docs.page(file));
        }
        add("GET", V + "info", false, always, (r, id) -> ok(access.info()));
        add("POST", V + "pair", false, always, (r, id) -> access.pair(body(r)));
        add("DELETE", V + "pair", false, always, (r, id) -> access.forget(r));
        add("GET", V + "capabilities", true, always, (r, id) -> ok(state.capabilities(endpoints())));
        add("GET", V + "state", true, always, (r, id) -> ok(state.state()));
        add("GET", V + "status", true, always, (r, id) -> ok(state.status()));
        add("GET", V + "signal", true, () -> projector.signal() != null, (r, id) -> ok(state.signal()));
        add("GET", V + "power", true, always, (r, id) -> ok(new Json.Obj().put("power", control.power())));
        add("PUT", V + "power", true, always, (r, id) -> control.power(body(r)));
        add("GET", V + "input", true, always, (r, id) -> ok(control.input()));
        add("PUT", V + "input", true, always, (r, id) -> control.input(body(r)));
        add("GET", V + "volume", true, always, (r, id) -> ok(control.volume()));
        add("PUT", V + "volume", true, always, (r, id) -> control.volume(body(r)));
        add("POST", V + "key", true, always, (r, id) -> control.key(body(r), null));
        add("GET", V + "settings", true, always, (r, id) -> ok(settings.all()));
        BooleanSupplier picture = () -> projector.pictureOff() != null;
        add("GET", V + "picture/mute", true, picture, (r, id) -> ok(new Json.Obj().put("mute", control.pictureOff())));
        add("PUT", V + "picture/mute", true, picture, (r, id) -> control.pictureMute(body(r)));
        add("POST", V + "focus/auto", true, () -> settings.has("focus.af_now"), (r, id) -> settings.autofocus());
        for (Map.Entry<String, String> e : SETTINGS.entrySet()) {
            String f = e.getValue();
            BooleanSupplier offered = () -> settings.has(f);
            add("GET", V + e.getKey(), true, offered, (r, id) -> settings.setting(f));
            add("PUT", V + e.getKey(), true, offered, (r, id) -> settings.setting(f, body(r)));
        }
        for (Map.Entry<String, String> e : ACTIONS.entrySet()) {
            String f = e.getValue();
            add("POST", V + e.getKey(), true, () -> settings.has(f), (r, id) -> settings.action(f));
        }
        for (Map.Entry<String, String> e : SCREENS.entrySet()) {
            String f = e.getValue();
            add("POST", V + e.getKey(), true, () -> settings.has(f), (r, id) -> settings.screen(f, body(r)));
        }
        BooleanSupplier memory = projector::hasLensMemory;
        add("GET", V + "lens/memory", true, memory, (r, id) -> ok(lens.memory()));
        add("POST", V + "lens/memory/{id}/recall", true, memory, (r, id) -> lens.recall(id));
        // one call each, for home theater controllers: POST, no body, the value in the path
        add("POST", V + "power/{id}", true, always, (r, id) -> control.powerTo(id));
        add("POST", V + "picture/mute/{id}", true, picture, (r, id) -> control.pictureMuteTo(id));
        add("POST", V + "input/{id}", true, always, (r, id) -> control.inputTo(id));
        add("POST", V + "volume/{id}", true, always, (r, id) -> control.volumeTo(id));
        for (Map.Entry<String, String> e : SETTINGS.entrySet()) {
            String f = e.getValue();                          // a template: commands() names what the unit takes
            add("POST", V + e.getKey() + "/{id}", true, always, (r, id) -> settings.settingTo(f, id));
        }
        for (Map.Entry<String, String[]> e : MOVES.entrySet()) {
            String motor = e.getValue()[0], dir = e.getValue()[1];
            add("POST", V + e.getKey(), true, () -> projector.lensMotors().contains(motor), (r, id) -> lens.step(r, motor, dir));
        }
        add("GET", V + "settings/{id}", true, always, (r, id) -> settings.setting(id));
        add("PUT", V + "settings/{id}", true, always, (r, id) -> settings.setting(id, body(r)));
        add("POST", V + "actions/{id}", true, always, (r, id) -> settings.action(id));
        add("POST", V + "screens/{id}", true, always, (r, id) -> settings.screen(id, body(r)));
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
        if (!open && access.client(r) == null) throw unauthorized();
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

    @Override public Http.Response refuse(int status, String code, String message) { return error(status, code, message); }

    private static Map<String, String[]> moves(String... v) {
        Map<String, String[]> m = new LinkedHashMap<>();
        for (int i = 0; i < v.length; i += 3) m.put(v[i], new String[] {v[i + 1], v[i + 2]});
        return m;
    }

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
}
