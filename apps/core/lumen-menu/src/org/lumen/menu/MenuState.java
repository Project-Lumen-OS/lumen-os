// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The values the device read, by feature ({@link FeatureId}, kept by its id text: the design notes). Plain data,
 * immutable once built; a feature the device could not read is simply absent.
 *
 * <p>v3 runtime parts (the profile says the MODEL has a feature, these say what is usable
 * NOW): {@link #hidden} rows (the Lumen rule: hide, never a disabled row: HDMI rows off HDMI, a row whose getter
 * failed), {@link #options} subsets of a choice (picture modes of this content, the connected sound outputs),
 * {@link #label} texts of runtime tokens (an output's device name, "AI · Music"), {@link #shownAs} module labels of
 * another token for an option (Auto of the HDMI colour range with the range in use), a {@link #placeholder} for a choice
 * whose value matches no option, {@link #tile} value lines of the card, {@link #note} lines under a row and the
 * {@link #top} level a slider may take now.
 */
public final class MenuState {
    private final Map<String, String> values;
    private final Set<String> hidden;
    private final Map<String, List<String>> options;
    private final Map<String, String> labels;
    private final Map<String, String> shown;
    private final Map<String, String> placeholders;
    private final Map<String, String> tiles;
    private final Map<String, String> notes;
    private final Set<String> disabled;
    private final Set<String> greyed;
    private final Map<String, Integer> tops;
    private final Signal signal;
    private final HdrFormat format;
    private final Object source;

    private MenuState(Builder b) {
        values = Collections.unmodifiableMap(new TreeMap<>(b.v));
        hidden = Collections.unmodifiableSet(new TreeSet<>(b.hidden));
        options = Collections.unmodifiableMap(new TreeMap<>(b.options));
        labels = Collections.unmodifiableMap(new TreeMap<>(b.labels));
        shown = Collections.unmodifiableMap(new TreeMap<>(b.shown));
        placeholders = Collections.unmodifiableMap(new TreeMap<>(b.placeholders));
        tiles = Collections.unmodifiableMap(new TreeMap<>(b.tiles));
        notes = Collections.unmodifiableMap(new TreeMap<>(b.notes));
        disabled = Collections.unmodifiableSet(new TreeSet<>(b.disabled));
        greyed = Collections.unmodifiableSet(new TreeSet<>(b.greyed));
        tops = Collections.unmodifiableMap(new TreeMap<>(b.tops));
        signal = b.signal;
        format = b.format;
        source = b.source;
    }

    public static Builder builder() { return new Builder(); }

    private static String key(FeatureId f) { return f == null ? null : f.id; }

    public boolean has(FeatureId feature) { return values.containsKey(key(feature)); }

    /** The raw text value, or null when not read. */
    public String get(FeatureId feature) { return values.get(key(feature)); }

    /** TOGGLE value: TRUE "on", FALSE "off", null not read. */
    public Boolean on(FeatureId feature) {
        String v = values.get(key(feature));
        return v == null ? null : "on".equals(v) ? Boolean.TRUE : "off".equals(v) ? Boolean.FALSE : null;
    }

    /** SLIDER value, or null when not read or not a number. */
    public Integer number(FeatureId feature) {
        String v = values.get(key(feature));
        if (v == null) return null;
        try {
            return Integer.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** True: the row of {@code feature} (or a picture slider) is not shown now. */
    public boolean hidden(FeatureId feature) { return hidden.contains(key(feature)); }

    /** The options usable now (a subset of the profile's, in its order), or null = all of the profile's. */
    public List<String> options(FeatureId feature) { return options.get(key(feature)); }

    /** The text of a runtime option token (key "feature|token"), or null = the module's label. */
    public String label(FeatureId feature, String token) { return labels.get(feature + "|" + token); }

    /** The token whose module label an option shows now (key "feature|token"), or null = its own label. */
    public String shownAs(FeatureId feature, String token) { return shown.get(feature + "|" + token); }

    /** Text a choice shows when its value matches none of the options (stock "Colour temp 3"), or null. */
    public String placeholder(FeatureId feature) { return placeholders.get(key(feature)); }

    /** The value line of a card tile ({@link MenuSpec.Tile#id}: input and HDR type, the game mode), or null. */
    public String tile(String id) { return tiles.get(id); }

    /** A text line shown under the row of {@code feature} now (why a choice does not run yet), or null. */
    public String note(FeatureId feature) { return notes.get(key(feature)); }

    /** A text line at the top of a section page ({@link MenuSpec} section id), or null. */
    public String note(String section) { return notes.get(section); }

    /** True: the row is shown but cannot be used now (only where stock greys it too, e.g. the equalizer entry). */
    public boolean disabled(FeatureId feature) { return disabled.contains(key(feature)); }

    /**
     * True: the device closes option {@code token} of a choice now (listed greyed, never chosen: {@link SignalRule}),
     * as stock greys a choice cell, e.g. the TITAN enhanced rainbow reduction in the Boost brightness.
     */
    public boolean greyed(FeatureId feature, String token) { return greyed.contains(feature + "|" + token); }

    /**
     * The highest value a slider may take now, below the profile's max (the light level at f/5.5 and f/7 under the
     * user's option Allow lowering brightness: never above the stock light), or null = the profile's max.
     */
    public Integer top(FeatureId feature) { return tops.get(key(feature)); }

    /** The kind of content on screen ({@link SignalRule}), or null when the device did not read it. */
    public Signal signal() { return signal; }

    /** The signal format the picture page names (SDR, HDR10, HDR10+, HLG, Dolby Vision, HDR Vivid), or null when not read. */
    public HdrFormat format() { return format; }

    /**
     * What the adapter read these values from, or null: its rules ({@link ProjectorFeatures#blocked}) answer from this
     * object of the state they are given, never from a field that may be older.
     */
    public Object source() { return source; }

    /** The values by id text. */
    public Map<String, String> asMap() { return values; }

    public Set<String> hiddenSet() { return hidden; }

    @Override public String toString() {
        return values + (hidden.isEmpty() ? "" : " hidden " + hidden) + (options.isEmpty() ? "" : " options " + options)
                + (tiles.isEmpty() ? "" : " tiles " + tiles) + (notes.isEmpty() ? "" : " notes " + notes)
                + (tops.isEmpty() ? "" : " tops " + tops)
                + (signal == null ? "" : " signal " + signal.token) + (format == null ? "" : " format " + format);
    }

    /**
     * This state with {@code part} on top (a live update, ProjectorFeatures.Live: only the values and runtime parts
     * {@code part} names change; its hidden and disabled rows are added).
     */
    public MenuState with(MenuState part) {
        if (part == null) return this;
        Builder b = new Builder();
        b.v.putAll(values);
        b.v.putAll(part.values);
        b.hidden.addAll(hidden);
        b.hidden.addAll(part.hidden);
        b.options.putAll(options);
        b.options.putAll(part.options);
        b.labels.putAll(labels);
        b.labels.putAll(part.labels);
        b.shown.putAll(shown);
        b.shown.putAll(part.shown);
        b.placeholders.putAll(placeholders);
        b.placeholders.putAll(part.placeholders);
        b.tiles.putAll(tiles);
        b.tiles.putAll(part.tiles);
        b.notes.putAll(notes);
        b.notes.putAll(part.notes);
        b.disabled.addAll(disabled);
        b.disabled.addAll(part.disabled);
        b.greyed.addAll(part.greyed.isEmpty() ? greyed : part.greyed);
        tops.forEach((k, t) -> { if (!part.values.containsKey(k)) b.tops.put(k, t); });   // a new value: its own top
        b.tops.putAll(part.tops);
        b.signal = part.signal != null ? part.signal : signal;
        b.format = part.format != null ? part.format : format;
        b.source = part.source != null ? part.source : source;
        return b.build();
    }

    public static final class Builder {
        private final TreeMap<String, String> v = new TreeMap<>();
        private final TreeSet<String> hidden = new TreeSet<>();
        private final TreeMap<String, List<String>> options = new TreeMap<>();
        private final TreeMap<String, String> labels = new TreeMap<>();
        private final TreeMap<String, String> shown = new TreeMap<>();
        private final TreeMap<String, String> placeholders = new TreeMap<>();
        private final TreeMap<String, String> tiles = new TreeMap<>();
        private final TreeMap<String, String> notes = new TreeMap<>();
        private final TreeSet<String> disabled = new TreeSet<>();
        private final TreeSet<String> greyed = new TreeSet<>();
        private final TreeMap<String, Integer> tops = new TreeMap<>();
        private Signal signal;
        private HdrFormat format;
        private Object source;

        public Builder put(FeatureId feature, String value) {
            if (feature != null && value != null) v.put(feature.id, value);
            return this;
        }

        public Builder on(FeatureId feature, Boolean value) {
            return value == null ? this : put(feature, value ? "on" : "off");
        }

        public Builder number(FeatureId feature, Integer value) {
            return value == null ? this : put(feature, Integer.toString(value));
        }

        /** The highest value the slider of {@code feature} may take now ({@link MenuState#top}); null: none. */
        public Builder top(FeatureId feature, Integer value) {
            if (feature != null && value != null) tops.put(feature.id, value);
            return this;
        }

        /** The row (or tile) of {@code feature} is not shown now. */
        public Builder hide(FeatureId feature) {
            if (feature != null) hidden.add(feature.id);
            return this;
        }

        /** The device closes option {@code token} of {@code feature} now ({@link MenuState#greyed}) when {@code yes}. */
        public Builder greyIf(FeatureId feature, String token, boolean yes) {
            if (yes && feature != null && token != null) greyed.add(feature + "|" + token);
            return this;
        }

        /** {@link #hide} when {@code yes}. */
        public Builder hideIf(FeatureId feature, boolean yes) { return yes ? hide(feature) : this; }

        /** Only these options are usable now (tokens of the profile, or runtime tokens with a {@link #label}). */
        public Builder options(FeatureId feature, List<String> tokens) {
            if (feature != null && tokens != null) options.put(feature.id, Collections.unmodifiableList(new java.util.ArrayList<>(tokens)));
            return this;
        }

        public Builder label(FeatureId feature, String token, String text) {
            if (feature != null && token != null && text != null) labels.put(feature + "|" + token, text);
            return this;
        }

        /** The option {@code token} shows the module label of {@code as} (the value written stays {@code token}). */
        public Builder shownAs(FeatureId feature, String token, String as) {
            if (feature != null && token != null && as != null) shown.put(feature + "|" + token, as);
            return this;
        }

        public Builder placeholder(FeatureId feature, String text) {
            if (feature != null && text != null) placeholders.put(feature.id, text);
            return this;
        }

        public Builder tile(String id, String text) {
            if (id != null && text != null) tiles.put(id, text);
            return this;
        }

        public Builder tile(FeatureId feature, String text) { return tile(feature == null ? null : feature.id, text); }

        public Builder note(FeatureId feature, String text) { return note(feature == null ? null : feature.id, text); }

        /** A line at the top of a section page (a {@link MenuSpec} section id). */
        public Builder note(String section, String text) {
            if (section != null && text != null) notes.put(section, text);
            return this;
        }

        public Builder disable(FeatureId feature) {
            if (feature != null) disabled.add(feature.id);
            return this;
        }

        /** The kind of content on screen (null: not read). */
        public Builder signal(Signal s) {
            signal = s;
            return this;
        }

        /** The signal format of the picture page (null: not read). */
        public Builder format(HdrFormat f) {
            format = f;
            return this;
        }

        /** One getHdrType read: the format the picture page names and its content kind for SignalRule (null: not read). */
        public Builder hdr(HdrFormat f) {
            return hdr(f, false);
        }

        /** One getHdrType read and the IMAX Enhanced content flag: the format the page names, the kind of Signal.of. */
        public Builder hdr(HdrFormat f, boolean imax) {
            return format(f).signal(Signal.of(f, imax));
        }

        /** The adapter's own snapshot behind these values ({@link MenuState#source}). */
        public Builder source(Object snapshot) {
            source = snapshot;
            return this;
        }

        public MenuState build() { return new MenuState(this); }
    }
}
