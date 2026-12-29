// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.body;
import static org.lumen.netapi.Answers.error;
import static org.lumen.netapi.Answers.notAllowed;
import static org.lumen.netapi.Answers.notFound;
import static org.lumen.netapi.Answers.ok;
import static org.lumen.netapi.Answers.unauthorized;
import static org.lumen.netapi.Http.fields;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.lumen.control.Projector;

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
    /** A lens step: the motor and the direction ({@link Projector#lensMotors}, {@link Projector#lensStep}). */
    record Move(String motor, String dir) { }

    /** The lens steps by their path. One call moves the motor {@code ?steps=} steps (1 to {@link LensPaths#MAX_STEPS}, default 1) with no screen. */
    static final Map<String, Move> MOVES = new LinkedHashMap<>();

    static {
        MOVES.put("focus/near", new Move(Projector.FOCUS, "near"));
        MOVES.put("focus/far", new Move(Projector.FOCUS, "far"));
        MOVES.put("lens/zoom/bigger", new Move(Projector.ZOOM, "bigger"));
        MOVES.put("lens/zoom/smaller", new Move(Projector.ZOOM, "smaller"));
        MOVES.put("lens/shift/up", new Move(Projector.SHIFT, "up"));
        MOVES.put("lens/shift/down", new Move(Projector.SHIFT, "down"));
        MOVES.put("lens/shift/left", new Move(Projector.SHIFT, "left"));
        MOVES.put("lens/shift/right", new Move(Projector.SHIFT, "right"));
        MOVES.put("lens/shift/fine/up", new Move(Projector.SHIFT_FINE, "up"));
        MOVES.put("lens/shift/fine/down", new Move(Projector.SHIFT_FINE, "down"));
        MOVES.put("lens/shift/fine/left", new Move(Projector.SHIFT_FINE, "left"));
        MOVES.put("lens/shift/fine/right", new Move(Projector.SHIFT_FINE, "right"));
    }

    /** The files of {@link DocPages#PAGES} (the app's assets on Android); null for a file it does not have. */
    public interface Pages {
        String get(String name);
    }

    interface Answer {
        Http.Response of(Http.Request r, String id) throws Http.Bad;
    }

    /**
     * One operation: method, path ({id}: a feature id, a stored lens position's id or the value of a command), whether the router checks the
     * token first, whether this unit has what it needs, the answer, and the {@code commands} it stands for now: the paths below /v1/ that a
     * controller's button calls with no body (null: it is none).
     */
    record Op(String method, String path, boolean token, BooleanSupplier offered, Answer answer, Supplier<List<String>> commands) {
        Op(String method, String path, boolean token, BooleanSupplier offered, Answer answer) { this(method, path, token, offered, answer, null); }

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
        state = new StatePaths(projector, control, settings, this::commands);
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
        add("GET", V + "power", true, always, (r, id) -> ok(fields("power", control.power())));
        add("PUT", V + "power", true, always, (r, id) -> control.power(body(r)));
        add("GET", V + "input", true, always, (r, id) -> ok(control.input()));
        add("PUT", V + "input", true, always, (r, id) -> control.input(body(r)));
        add("GET", V + "volume", true, always, (r, id) -> ok(control.volume()));
        add("PUT", V + "volume", true, always, (r, id) -> control.volume(body(r)));
        add("POST", V + "key", true, always, (r, id) -> control.key(body(r), null));
        add("GET", V + "settings", true, always, (r, id) -> ok(settings.all()));
        BooleanSupplier picture = () -> projector.pictureOff() != null;
        add("GET", V + "picture/mute", true, picture, (r, id) -> ok(fields("mute", control.pictureOff())));
        add("PUT", V + "picture/mute", true, picture, (r, id) -> control.pictureMute(body(r)));
        command("focus/auto", () -> settings.has("focus.af_now"), (r, id) -> settings.autofocus());
        SETTINGS.forEach((path, f) -> {
            BooleanSupplier here = () -> settings.has(f);
            add("GET", V + path, true, here, (r, id) -> settings.setting(f));
            add("PUT", V + path, true, here, (r, id) -> settings.setting(f, body(r)));
        });
        ACTIONS.forEach((path, f) -> command(path, () -> settings.has(f), (r, id) -> settings.action(f)));
        SCREENS.forEach((path, f) -> add("POST", V + path, true, () -> settings.has(f), (r, id) -> settings.screen(f, body(r))));
        add("GET", V + "lens/memory", true, projector::hasLensMemory, (r, id) -> ok(lens.memory()));
        add("GET", V + "keystone/corners", true, projector::hasCorners, (r, id) -> ok(lens.corners()));
        command("lens/memory/{id}/recall", projector::hasLensMemory, (r, id) -> lens.recall(id));      // its {id} stays: the ids are the vendor's
        // one call each, for home theater controllers: POST, no body, the value in the path
        command("power/{id}", always, ControlPaths::powerWords, (r, id) -> control.powerTo(id));
        command("picture/mute/{id}", picture, ControlPaths::muteWords, (r, id) -> control.pictureMuteTo(id));
        command("input/{id}", always, projector::inputs, (r, id) -> control.inputTo(id));
        command("volume/{id}", always, control::volumeWords, (r, id) -> control.volumeTo(id));
        SETTINGS.forEach((path, f) -> command(path + "/{id}", always, () -> settings.words(f), (r, id) -> settings.settingTo(f, id)));
        command("keystone/corner/{id}", projector::hasCorners, () -> LensPaths.CORNER_WORDS, (r, id) -> lens.corner(r, id));
        MOVES.forEach((path, m) -> command(path, () -> projector.lensMotors().contains(m.motor()), (r, id) -> lens.step(r, m.motor(), m.dir())));
        add("GET", V + "settings/{id}", true, always, (r, id) -> settings.setting(id));
        add("PUT", V + "settings/{id}", true, always, (r, id) -> settings.setting(id, body(r)));
        add("POST", V + "actions/{id}", true, always, (r, id) -> settings.action(id));
        add("POST", V + "screens/{id}", true, always, (r, id) -> settings.screen(id, body(r)));
    }

    private void add(String method, String path, boolean token, BooleanSupplier offered, Answer answer) {
        ops.add(new Op(method, path, token, offered, answer));
    }

    /** A command that is one call as it stands. */
    private void command(String path, BooleanSupplier offered, Answer answer) {
        ops.add(new Op("POST", V + path, true, offered, answer, () -> List.of(path)));
    }

    /** A command with its value in the place of {id}: {@code words} are those that this unit takes now. */
    private void command(String path, BooleanSupplier offered, Supplier<List<String>> words, Answer answer) {
        ops.add(new Op("POST", V + path, true, offered, answer, () -> words.get().stream().map(word -> path.replace("{id}", word)).toList()));
    }

    /** Every operation as "METHOD path" (OPTIONS, the CORS preflight, answers for every path and is not listed). */
    List<String> operations() {
        return ops.stream().map(o -> o.method() + " " + o.path()).toList();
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
        boolean open = !here.isEmpty() && !here.get(0).token();      // a path is open, or not, for all its methods
        if (!open && access.client(r) == null) throw unauthorized();
        if (here.isEmpty()) throw notFound();
        for (Op o : here) if (o.method().equals(r.method)) return o.answer().of(r, id);
        throw notAllowed();
    }

    /**
     * The CORS preflight a browser sends before a call with a token or a JSON body (it carries no token): the methods
     * of the path, and the CORS grant when it comes from {@link #SITE}.
     */
    private static Http.Response preflight(Http.Request r, List<Op> here) {
        String methods = here.stream().map(Op::method).collect(Collectors.joining(", "));
        Http.Response out = new Http.Response(204, null, "", new LinkedHashMap<>()).with("Allow", "OPTIONS, " + methods);
        if (!SITE.equals(r.header("origin"))) return out;
        return out.with("Access-Control-Allow-Methods", methods)
                .with("Access-Control-Allow-Headers", "Authorization, Content-Type")
                .with("Access-Control-Max-Age", "600");
    }

    /** The paths below /v1/ this unit answers, in table order (a named endpoint whose feature it lacks is left out). */
    List<String> endpoints() {
        return ops.stream().filter(o -> o.path().startsWith(V) && !o.path().endsWith("/{id}") && o.offered().getAsBoolean())
                .map(o -> o.path().substring(V.length())).distinct().toList();
    }

    /** Every one-call command this unit takes, a controller's button is one line of this list: those with a value, those without, the stored lens positions. */
    List<String> commands() {
        return ops.stream().filter(o -> o.commands() != null && o.offered().getAsBoolean())
                .sorted(Comparator.comparingInt(o -> o.path().endsWith("{id}") ? 0 : o.path().contains("{id}") ? 2 : 1))
                .flatMap(o -> o.commands().get().stream()).toList();
    }

    @Override public Http.Response refuse(int status, String code, String message) { return error(status, code, message); }

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
}
