// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.ToNumberPolicy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.lumen.projector.R;

/**
 * One device's menu profile, devices/&lt;codename&gt;/menu.json. It says which features the
 * projector really has, their option lists and ranges, which rows have a hint picture, what the gear key does and
 * whether the game menu exists. Read strictly: anything unknown is a problem, and a profile with problems shows no
 * menu (fail closed) and fails the host tests.
 */
public final class MenuProfile {
    public static final int SCHEMA = 1;

    /**
     * Hint pictures lumen-menu can draw (HintBlock). A profile names one only where the stock menu has that picture. The
     * focus guide has one per remote kind: the remote in use decides it (lumen-remote FocusGuide), and until it has said what it is the one
     * that the model comes with. A model whose units come with different remotes says focus_guide_remote.
     */
    public static final Set<String> HINT_PICTURES = set("picture_mode", "rear_projection", "eye_follow", "eye_rest",
            "game_mode", "curtain_fit", "dynamic_black", "focus_guide_front", "focus_guide_side", "focus_guide_remote");
    /** What a short / long gear press may do (the short one: GearKeyChoice, the user's setting starts on it). */
    public static final Set<String> GEAR_SHORT = set(GearKeyChoice.QUICK_MENU.token, GearKeyChoice.PICTURE.token);
    public static final Set<String> GEAR_LONG = set("game_menu", "keystone_reset", "none");
    /**
     * What a short gear press does on the eye-protection mask (keys.eye_gear_short, optional): restore = give the
     * picture back (the default), restore_off = also turn eye protection off.
     */
    public static final Set<String> EYE_GEAR_SHORT = set("restore", "restore_off");
    /** Boost hint texts a profile can name (features.boost.summary): what Boost means on that model's stock. */
    public static final Set<String> BOOST_SUMMARIES = set("paler", "brighter");
    public static final Set<String> PQ_ITEMS = set("brightness", "contrast", "saturation", "sharpness");

    private static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
    private static final Set<String> TOP = set("schema", "device", "model", "features", "hints", "keys",
            "game_menu", "sections", "pending");
    /**
     * A choice whose options have an order of their own (levels, numbers, on and off, times): {"ordered": true}, LEFT /
     * RIGHT stop at its ends as stock. Without it a choice is a list of named modes that goes round ({@link #wraps}).
     */
    public static final String ORDERED = "ordered";
    /**
     * The option of a choice the projector's own system keeps as its factory value while that system offers no row to
     * choose it again ({"stock": "rest"}: an eye protection mode, which the stock menu never shows but the vendor
     * stores outside /data for both systems). The menu names it as the factory setting, so the user sees the way back,
     * and an on switch with no mode used yet goes to it ({@link #stockOption}).
     */
    public static final String STOCK = "stock";
    /** picture.pq: the end of the sharpness slider where the stock has another one than for brightness, contrast and saturation. */
    private static final String SHARPNESS_MAX = "sharpness_max";
    /** picture.keep_contrast: the formats in which the option holds DBLE, where it does so in more than SDR and HDR10. */
    private static final String DBLE = "dble", EVERY_FORMAT = "every_format";
    /** zoom: the screen of this model changes the size alone. Where the word is not, a second page moves the picture. */
    private static final String SHIFT = "shift", NO_SHIFT = "none";
    private static final Set<String> PARAMS = set("options", "min", "max", "level", "items", "summary", "support", "jack",
            "name", "iface", "chart", SHIFT, ORDERED, STOCK, SHARPNESS_MAX, DBLE);
    /** The jack of sound.output: the kernel reports a plug, or the headphones are chosen by hand. */
    private static final String SENSED = "sensed", MANUAL = "manual";

    private interface Rule {
        boolean allows(Object said);
    }

    /** A parameter that only {@code feature} has: whether it needs it, and what it is. */
    private record Own(FeatureId feature, boolean needed, String rule, Rule ok) {}

    private static final Map<String, Own> OWN = Map.of(
            "chart", new Own(FeatureId.FOCUS_MANUAL, false, "\"short\" or \"off\" (FocusChart)", v -> FocusChart.SHORT.equals(v) || FocusChart.OFF.equals(v)),
            "jack", new Own(FeatureId.SOUND_OUTPUT, false, "\"sensed\" or \"manual\"", v -> SENSED.equals(v) || MANUAL.equals(v)),
            "summary", new Own(FeatureId.BOOST, false, "one of " + BOOST_SUMMARIES, BOOST_SUMMARIES::contains),
            DBLE, new Own(FeatureId.PICTURE_KEEP_CONTRAST, false, "\"every_format\"", EVERY_FORMAT::equals),
            SHIFT, new Own(FeatureId.ZOOM, false, "\"none\"", NO_SHIFT::equals),
            SHARPNESS_MAX, new Own(FeatureId.PICTURE_PQ, false, "a whole number", v -> whole(v) != null),
            "name", new Own(FeatureId.NETWORK_HOTSPOT, true, "the default hotspot name, 1 to 32 bytes",
                    v -> v instanceof String n && !n.isBlank() && n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 32),
            "iface", new Own(FeatureId.NETWORK_HOTSPOT, true, "the vendor hotspot interface (ap0)", v -> v instanceof String n && n.matches("[a-z]+[0-9]+")));

    /** What each key of the remote may do ("keys"); the first two are in every profile. */
    private static final Map<String, Set<String>> KEYS = Map.of("gear_short", GEAR_SHORT, "gear_long", GEAR_LONG, "eye_gear_short", EYE_GEAR_SHORT,
            "power_short", Set.of(PowerKeyChoice.POWER_MENU.token, PowerKeyChoice.SLEEP.token));

    private final String device, model;
    private final Map<FeatureId, Map<String, Object>> features = new LinkedHashMap<>();
    private final Map<FeatureId, String> hints = new LinkedHashMap<>();
    private final Map<String, String> keys = new HashMap<>();
    /** sections: per section the rows in the model's stock order, and where that comes from. */
    private final Map<String, List<MenuSpec.Group>> orders = new HashMap<>();
    private final Map<String, String> orderSources = new HashMap<>();
    /** The profile's own sub pages (sections.&lt;s&gt; {"page": ...} rows) and their groups. */
    private final Map<FeatureId, List<MenuSpec.Group>> pageOrders = new LinkedHashMap<>();
    private final List<String> pending = new ArrayList<>();
    private final GameProfile game;
    private final List<String> problems = new ArrayList<>();

    private MenuProfile(Map<String, Object> j) {
        for (String k : j.keySet()) if (!TOP.contains(k)) problem("unknown key \"" + k + "\"");
        if (!Long.valueOf(SCHEMA).equals(j.get("schema"))) problem("schema must be " + SCHEMA);
        device = str(j.get("device"), "device");
        model = str(j.get("model"), "model");
        readFeatures(j.get("features"));
        readHints(j.get("hints"));
        readKeys(j.get("keys"));
        game = GameProfile.read(this, j.get("game_menu"));
        if (!game.on && "game_menu".equals(keys.get("gear_long"))) problem("keys.gear_long is game_menu but the game menu is off");
        readSections(j.get("sections"));
        if (j.containsKey("pending")) {
            for (Object o : list(j.get("pending"), "pending")) {
                if (!(o instanceof String id)) problem("pending: not a feature id");
                else if (FeatureId.known(id) != null) problem("pending: " + id + " is a known feature, list it under features");
                else pending.add(id);
            }
        }
    }

    /** Parses and checks a profile; never throws for content problems (see {@link #problems()}). */
    public static MenuProfile parse(String json) {
        Object v;
        try {
            v = GSON.fromJson(json, Object.class);
        } catch (JsonParseException e) {
            MenuProfile p = new MenuProfile(new LinkedHashMap<>());
            p.problems.clear();
            p.problem(e.getMessage());
            return p;
        }
        if (!(v instanceof Map)) {
            MenuProfile p = new MenuProfile(new LinkedHashMap<>());
            p.problems.clear();
            p.problem("the profile is not a JSON object");
            return p;
        }
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) v;
        return new MenuProfile(m);
    }

    // ------------------------------------------------------------------ reading

    private void readFeatures(Object o) {
        Map<String, Object> m = object(o, "features", null);
        if (m == null) return;
        m.forEach((name, said) -> {
            FeatureId id = FeatureId.known(name);
            if (id == null) { problem("unknown feature \"" + name + "\" (add it under pending and ask the lumen-menu lead)"); return; }
            Map<String, Object> par = object(said, id.id, PARAMS);
            if (par == null) return;
            par = new LinkedHashMap<>(par);
            checkChoice(id, par);
            checkNumbers(id, par);
            for (Map.Entry<String, Own> e : OWN.entrySet()) {
                Own own = e.getValue();
                boolean there = par.containsKey(e.getKey());
                if (id != own.feature ? there : there ? !own.ok.allows(par.get(e.getKey())) : own.needed) {
                    problem(id + "." + e.getKey() + ": only " + own.feature + " has it, " + own.rule);
                }
            }
            features.put(id, Collections.unmodifiableMap(par));
        });
        checkTogether();
    }

    /** The options of a choice, its content, its factory option and its order; the content is read into {@code par}. */
    private void checkChoice(FeatureId id, Map<String, Object> par) {
        if (kind(id, par) != FeatureKind.CHOICE) {
            for (String k : new String[] {"options", "support", STOCK, ORDERED}) if (par.containsKey(k)) problem(id + ": only a choice has " + k);
            return;
        }
        List<String> options = tokens(par.get("options"), id + ".options");
        if (options.isEmpty()) problem(id + ": a choice needs a non-empty options list");
        else if ((id == FeatureId.EYE || id.kind == FeatureKind.TOGGLE) && !RowForm.OFF.equals(options.get(0))) problem(id + ": options start with off");
        if (id.kind == FeatureKind.TOGGLE && options.size() < 3) problem(id + ": a switch has options only where its stock has strengths");
        if (par.containsKey("support")) par.put("support", readSupport(id, options, par.get("support")));
        if (par.containsKey(STOCK) && !options.contains(par.get(STOCK))) problem(id + ": \"stock\" names one of its options");
        if (par.containsKey(ORDERED) && !Boolean.TRUE.equals(par.get(ORDERED))) problem(id + ": \"ordered\" is only true (a list of named modes has no key)");
    }

    /** The range of the light level and of the picture sliders, the step of Boost. */
    private void checkNumbers(FeatureId id, Map<String, Object> par) {
        if (id == FeatureId.BOOST) num(par.get("level"), "boost.level");
        if (id != FeatureId.LAMP && id != FeatureId.PICTURE_PQ) return;
        long min = num(par.get("min"), id + ".min"), max = num(par.get("max"), id + ".max");
        if (min >= max) problem(id + ": min must be below max");
        if (id == FeatureId.LAMP) return;
        List<String> items = tokens(par.get("items"), "picture.pq.items");
        if (items.isEmpty() || !PQ_ITEMS.containsAll(items)) problem("picture.pq.items: " + items + " are not some of " + PQ_ITEMS);
        Long sharpness = whole(par.get(SHARPNESS_MAX));
        if (sharpness != null && (sharpness <= min || sharpness >= max)) problem("picture.pq: sharpness_max must be between min and max");
    }

    /** Features that are nothing without another one. */
    private void checkTogether() {
        Set<FeatureId> hotspot = new HashSet<>(MenuSpec.HOTSPOT_ROWS);
        hotspot.retainAll(features.keySet());
        if (!hotspot.isEmpty() && hotspot.size() != MenuSpec.HOTSPOT_ROWS.size()) problem("the hotspot rows come together: " + MenuSpec.HOTSPOT_ROWS);
        if (!hotspot.isEmpty()) needs(hotspot.iterator().next(), FeatureId.NETWORK_WIFI);
        needs(FeatureId.NETWORK_WIFI, FeatureId.NETWORK);
        needs(FeatureId.BLUETOOTH_ADD, FeatureId.BLUETOOTH);
        needs(FeatureId.SOURCE_LIST, FeatureId.INPUT);
        if (needs(FeatureId.BOOST, FeatureId.LAMP)
                && num(features.get(FeatureId.BOOST).get("level"), "boost.level") != num(features.get(FeatureId.LAMP).get("max"), "lamp.max") + 1) {
            problem("boost.level must be lamp.max + 1 (the step after the top light level)");
        }
    }

    /** Both are there; {@code f} without {@code other} is a problem. */
    private boolean needs(FeatureId f, FeatureId other) {
        if (!features.containsKey(f)) return false;
        if (!features.containsKey(other)) problem(f + " needs " + other);
        return features.containsKey(other);
    }

    private void readHints(Object o) {
        Map<String, Object> m = o == null ? null : object(o, "hints", null);
        if (m == null) return;
        m.forEach((name, picture) -> {
            FeatureId f = FeatureId.known(name);
            if (f == null || !features.containsKey(f)) problem("hint for " + name + ", which the profile does not have");
            else if (!(picture instanceof String p) || !HINT_PICTURES.contains(p)) problem("hint " + name + ": unknown picture " + picture + " (known: " + HINT_PICTURES + ")");
            else hints.put(f, p);
        });
    }

    private void readKeys(Object o) {
        Map<String, Object> m = object(o, "keys", KEYS.keySet());
        if (m == null) return;
        KEYS.forEach((key, allowed) -> {
            if (!m.containsKey(key) && !key.equals("gear_short") && !key.equals("gear_long")) return;
            if (m.get(key) instanceof String does && allowed.contains(does)) keys.put(key, does);
            else problem("keys." + key + ": " + m.get(key) + " (allowed " + allowed + ")");
        });
    }

    /**
     * sections (optional): a section's rows in the model's stock order, {"stock": where the order comes from,
     * "groups": [{"header": h, "rows": [...]}, ...]}. A group may have no header, h is one of MenuSpec.HEADERS. Rows are
     * rows of that section (MenuSpec's table, or a row MenuSpec.alsoIn lets the section show too) once each, rows the
     * profile lacks are skipped, and every row of the section the profile has must be there (else it would vanish). A
     * row may be the model's own stock sub page, {"page": id, "groups": [...]} with groups of the same form and rows of
     * the same section: the page row stands there, its rows open behind it (a page of this profile only, never one of
     * MenuSpec's fixed pages, and no page inside it).
     */
    private void readSections(Object o) {
        Set<FeatureId> placed = new HashSet<>();
        if (o != null) readOrders(o, placed);
        for (FeatureId f : features.keySet()) {
            FeatureId page = MenuSpec.pageOf(f);
            if (page != null && !features.containsKey(page) && !placed.contains(f)) problem(f + " needs " + page + " (the page it is a row of)");
            if (f.kind == FeatureKind.PAGE && !MenuSpec.isTablePage(f) && !pageOrders.containsKey(f)) {
                problem(f + ": a page of this profile needs its rows in sections (a {\"page\": \"" + f + "\", \"groups\": ...} row)");
            }
        }
    }

    /** The section orders of {@link #readSections} (sections present); {@code placed} collects every row that has a place. */
    private void readOrders(Object o, Set<FeatureId> placed) {
        Map<String, Object> m = object(o, "sections", null);
        if (m == null) return;
        m.forEach((sec, said) -> {
            String at = "sections." + sec;
            if (!MenuSpec.isSection(sec)) { problem("sections: unknown section " + sec); return; }
            Map<String, Object> s = object(said, at, Set.of("stock", "groups"));
            if (s == null) return;
            Set<FeatureId> named = new HashSet<>();
            orderSources.put(sec, str(s.get("stock"), at + ".stock"));
            orders.put(sec, readGroups(sec, at, s.get("groups"), named));
            for (FeatureId f : features.keySet()) {
                if (sec.equals(MenuSpec.sectionOf(f)) && !named.contains(f)) problem(at + ": " + f + " has no place in the order");
            }
            placed.addAll(named);
        });
    }

    /** The groups of a section order or of a page in it; {@code named} collects every row. */
    private List<MenuSpec.Group> readGroups(String sec, String at, Object o, Set<FeatureId> named) {
        List<MenuSpec.Group> groups = new ArrayList<>();
        for (Object g : list(o, at + ".groups")) {
            Map<String, Object> group = object(g, at + ".groups: a group", Set.of("header", "rows"));
            if (group == null) continue;
            String header = group.containsKey("header") ? str(group.get("header"), at + " header") : null;
            if (header != null && !MenuSpec.HEADERS.contains(header)) problem(at + ": unknown header " + header);
            if (groups.isEmpty() && MenuSpec.LINE.equals(header)) problem(at + ": a line cannot open the page");
            List<FeatureId> rows = new ArrayList<>();
            for (Object said : list(group.get("rows"), at + " rows")) {
                FeatureId f = said instanceof Map ? readPage(sec, at, said, named) : readRow(at, said);
                if (f == null) continue;
                if (!sec.equals(MenuSpec.sectionOf(f)) && !MenuSpec.alsoIn(sec, f)) problem(at + ": " + f + " is no row of " + sec);
                else if (!named.add(f)) problem(at + ": " + f + " twice");
                else rows.add(f);
            }
            if (rows.isEmpty()) problem(at + ": a group without rows");
            groups.add(new MenuSpec.Group(header, rows));
        }
        if (groups.isEmpty()) problem(at + ": no groups");
        return Collections.unmodifiableList(groups);
    }

    private FeatureId readRow(String at, Object said) {
        FeatureId f = said instanceof String name ? FeatureId.known(name) : null;
        if (f == null) problem(at + ": unknown row " + said);
        return f;
    }

    /** A {"page": id, "groups": [...]} row: its groups go to pageOrders, the page id stands as the row. */
    private FeatureId readPage(String sec, String at, Object said, Set<FeatureId> named) {
        Map<String, Object> page = object(said, at, Set.of("page", "groups"));
        FeatureId f = page.get("page") instanceof String name ? FeatureId.known(name) : null;
        if (f == null || f.kind != FeatureKind.PAGE || MenuSpec.isTablePage(f)) {
            problem(at + ": " + page.get("page") + " is no page of a profile (a PAGE feature outside MenuSpec's fixed pages)");
            return null;
        }
        List<MenuSpec.Group> groups = readGroups(sec, at + "." + f, page.get("groups"), named);
        pageOrders.put(f, groups);
        // a page of a wider layer that this profile has nothing for is only not there
        if (!features.containsKey(f)) for (MenuSpec.Group g : groups) for (FeatureId row : g.rows) {
            if (features.containsKey(row)) problem(at + ": page " + f + " is not a feature of the profile (" + row + " would vanish)");
        }
        return f;
    }

    // ------------------------------------------------------------------ helpers

    void problem(String p) { problems.add(p); }

    /** The object {@code o}, whose keys are some of {@code known} (null: they are not checked here); null, and a problem, for anything else. */
    Map<String, Object> object(Object o, String what, Set<String> known) {
        if (!(o instanceof Map)) { problem(what + " must be an object"); return null; }
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
        if (known != null) for (String k : m.keySet()) if (!known.contains(k)) problem(what + ": unknown key \"" + k + "\"");
        return m;
    }

    /**
     * A choice's {@code support}: option -&gt; the kinds of content it is offered for (stock tree {@code support} lists);
     * an option left out is offered for every kind.
     */
    private Map<String, List<ContentKind>> readSupport(FeatureId id, List<String> options, Object o) {
        Map<String, List<ContentKind>> out = new LinkedHashMap<>();
        String at = id + ".support";
        Map<String, Object> m = object(o, at, Set.copyOf(options));
        if (m == null) return out;
        if (m.isEmpty()) problem(at + ": empty");
        m.forEach((option, kinds) -> {
            List<ContentKind> on = new ArrayList<>();
            for (String t : tokens(kinds, at + "." + option)) {
                ContentKind kind = ContentKind.of(t);
                if (kind == null) problem(at + "." + option + ": unknown content " + t);
                else on.add(kind);
            }
            if (on.isEmpty()) problem(at + "." + option + ": empty (leave the option out to offer it always)");
            out.put(option, Collections.unmodifiableList(on));
        });
        return Collections.unmodifiableMap(out);
    }

    private String str(Object o, String what) {
        if (o instanceof String && !((String) o).isEmpty()) return (String) o;
        problem(what + " must be a non-empty string");
        return "";
    }

    long num(Object o, String what) {
        Long n = whole(o);
        if (n == null) problem(what + " must be a whole number");
        return n == null ? 0 : n;
    }

    /** A whole number of the profile, null for anything else. */
    private static Long whole(Object o) { return o instanceof Long ? (Long) o : null; }

    List<Object> list(Object o, String what) {
        if (o instanceof List) {
            @SuppressWarnings("unchecked") List<Object> l = (List<Object>) o;
            return l;
        }
        problem(what + " must be a list");
        return Collections.emptyList();
    }

    List<String> tokens(Object o, String what) {
        List<String> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Object x : list(o, what)) {
            if (!(x instanceof String) || !((String) x).matches("[a-z0-9_]+")) { problem(what + ": bad token " + x); continue; }
            if (!seen.add((String) x)) problem(what + ": " + x + " twice");
            out.add((String) x);
        }
        return out;
    }

    private static Set<String> set(String... a) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(a)));
    }

    // ------------------------------------------------------------------ queries

    /** Empty when the profile is valid. */
    public List<String> problems() { return Collections.unmodifiableList(problems); }

    public boolean ok() { return problems.isEmpty(); }

    public String device() { return device; }

    public String model() { return model; }

    /** THE gate: a feature exists in the menu only when this is true (never a disabled row). */
    public boolean has(FeatureId feature) { return ok() && features.containsKey(feature); }

    public Set<FeatureId> features() { return ok() ? Collections.unmodifiableSet(features.keySet()) : Collections.emptySet(); }

    /** What the row of {@code feature} is called on this model, a string: "Optical zoom and shift" only where its screen moves the picture too. */
    public int title(FeatureId feature) {
        return feature == FeatureId.ZOOM && NO_SHIFT.equals(text(feature, SHIFT)) ? R.string.lumen_m_panel_optical_zoom : feature.title;
    }

    public List<String> options(FeatureId feature) { return strings(feature, "options"); }

    public List<String> items(FeatureId feature) { return strings(feature, "items"); }

    @SuppressWarnings("unchecked")
    private List<String> strings(FeatureId feature, String key) {
        Object o = parameter(feature, key);
        return o == null ? Collections.emptyList() : Collections.unmodifiableList((List<String>) o);
    }

    /** What the profile says under {@code key} of the feature, null for nothing. */
    private Object parameter(FeatureId feature, String key) { return has(feature) ? features.get(feature).get(key) : null; }

    /** True when some option of the choice is offered only for some kinds of content ({@link SignalRule}). */
    public boolean hasSupport(FeatureId feature) { return !supportOf(feature).isEmpty(); }

    /** The choice's factory option ({@link #STOCK}), null when the profile names none. */
    public String stockOption(FeatureId feature) { return text(feature, STOCK); }

    public boolean ordered(FeatureId feature) { return kind(feature) == FeatureKind.CHOICE && Boolean.TRUE.equals(parameter(feature, ORDERED)); }

    /**
     * What {@code feature} is on this model: its own kind, but for a switch that the stock of the model has with strengths. The profile
     * gives such a switch options (off, low, medium, high), and it is a choice.
     */
    public FeatureKind kind(FeatureId feature) { return kind(feature, has(feature) ? features.get(feature) : Collections.emptyMap()); }

    private static FeatureKind kind(FeatureId id, Map<String, ?> par) {
        return id.kind == FeatureKind.TOGGLE && par.containsKey("options") ? FeatureKind.CHOICE : id.kind;
    }

    /**
     * True for a choice of named modes (no "ordered" key): LEFT / RIGHT go round, past the last option the first and
     * before the first the last (ListStep.next). False for an ordered choice, anything else and
     * a feature the profile lacks.
     */
    public boolean wraps(FeatureId feature) {
        return has(feature) && kind(feature) == FeatureKind.CHOICE && !ordered(feature);
    }

    /** The kinds of content {@code option} is offered for; empty = every kind. */
    public List<ContentKind> support(FeatureId feature, String option) {
        List<ContentKind> l = supportOf(feature).get(option);
        return l == null ? Collections.emptyList() : l;
    }

    @SuppressWarnings("unchecked")
    private Map<String, List<ContentKind>> supportOf(FeatureId feature) {
        Object o = parameter(feature, "support");
        return o instanceof Map ? (Map<String, List<ContentKind>>) o : Collections.emptyMap();
    }

    public int number(FeatureId feature, String key, int fallback) {
        return has(feature) && features.get(feature).get(key) instanceof Long n ? n.intValue() : fallback;
    }

    /** The end of the slider {@code f}: that of its row, for the sharpness its own where the profile has one. */
    public int max(FeatureId f, int fallback) {
        int row = number(f.row(), "max", fallback);
        return f == FeatureId.PQ_SHARPNESS ? number(FeatureId.PICTURE_PQ, SHARPNESS_MAX, row) : row;
    }

    /**
     * The kernel reports a plug of the 3.5 mm jack (sound.output "jack", default sensed). "manual": the headphones
     * row is always listed and chosen by hand, Auto never moves to it.
     */
    public boolean jackSensed() {
        return !MANUAL.equals(parameter(FeatureId.SOUND_OUTPUT, "jack"));
    }

    /** A text parameter of a feature (network.hotspot name and iface), or null. */
    public String text(FeatureId feature, String key) {
        return parameter(feature, key) instanceof String v ? v : null;
    }

    /** The hint picture of a row, or null: a picture is drawn only where the profile names one. */
    public String hint(FeatureId feature) { return has(feature) ? hints.get(feature) : null; }

    public Map<FeatureId, String> hints() { return ok() ? Collections.unmodifiableMap(hints) : Collections.emptyMap(); }

    public String gearShort() { return keys.get("gear_short"); }

    /**
     * keys.gear_short: what a short press of the settings button opens until the user picks otherwise (General, Short
     * press of the settings button); the quick menu when the profile names none or the profile is broken.
     */
    public GearKeyChoice gearShortChoice() {
        GearKeyChoice c = ok() ? GearKeyChoice.of(keys.get("gear_short")) : null;
        return c == null ? GearKeyChoice.QUICK_MENU : c;
    }

    public String gearLong() { return keys.get("gear_long"); }

    /** keys.eye_gear_short as named, or null (the default restore). */
    public String eyeGearShort() { return keys.get("eye_gear_short"); }

    /**
     * keys.power_short: what a short press of the remote power key does until the user picks otherwise (General, Short
     * press of the power key); the stock power menu when the profile names none.
     */
    public PowerKeyChoice powerShort() {
        PowerKeyChoice c = PowerKeyChoice.of(keys.get("power_short"));
        return c == null ? PowerKeyChoice.POWER_MENU : c;
    }

    /** A short gear press on the eye-protection mask also turns eye protection off (restore_off; a broken profile: no). */
    public boolean eyeGearShortOff() { return ok() && "restore_off".equals(keys.get("eye_gear_short")); }

    /** The game menu of this model; its {@code on} is false where it has none. */
    public GameProfile game() { return ok() ? game : GameProfile.NONE; }

    public List<String> pending() { return Collections.unmodifiableList(pending); }

    /** The rows of the section in the order of the stock of this model, null for that of MenuSpec's table. */
    List<MenuSpec.Group> order(String section) { return ok() ? orders.get(section) : null; }

    /** The groups of the profile's own pages ({"page": ...} rows of its sections), empty for an invalid profile. */
    Map<FeatureId, List<MenuSpec.Group>> pageOrders() { return ok() ? Collections.unmodifiableMap(pageOrders) : Collections.emptyMap(); }

    /** Where the section's stock order comes from (sections.&lt;s&gt;.stock), null without one. */
    public String orderSource(String section) { return ok() ? orderSources.get(section) : null; }

    /** Same contrast and DBLE everywhere holds DBLE in Dolby Vision, HDR10+ and HLG too, not only in SDR and HDR10. */
    public boolean dbleInEveryFormat() { return EVERY_FORMAT.equals(text(FeatureId.PICTURE_KEEP_CONTRAST, DBLE)); }

    /** The Boost hint of this model (features.boost.summary): "paler" (default) or "brighter". */
    public String boostSummary() {
        String said = text(FeatureId.BOOST, "summary");
        return said == null ? "paler" : said;
    }
}
