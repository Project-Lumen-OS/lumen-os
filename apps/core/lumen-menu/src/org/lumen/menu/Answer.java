// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;

/** What became of a write or an action of the {@link FeatureStore}. */
public final class Answer {
    /** {@link #reason}: this projector, or this caller, has no such feature. */
    public static final String NOT_OFFERED = "not_offered";
    /** {@link #reason}: the content on screen does not allow this option now ({@link SignalRule}). */
    public static final String NOT_NOW = "not_for_this_content";
    /** {@link #reason}: the first-run setup runs. */
    public static final String SETUP = "setup_running";

    public final ResultKind kind;
    public final FeatureId feature;
    /** The value asked for, null for an action. */
    public final String value;
    /** The value that the projector has by the read after the write, null when it was not read or did not say it. */
    public final String now;
    public final FeatureStore.Origin who;
    /** The note to show: why it was refused, or what a done change did; null for none. */
    public final Note note;
    /** Why it was refused, for a caller without a screen: a name of a string or one of the names above; null when it was not. */
    public final String reason;
    /** The stock question, only with {@link ResultKind#ASK}: yes goes on with {@link FeatureStore#yes}. */
    public final Confirm confirm;
    /** Nothing was sent, the value was set already ({@link Trait#SKIP_SAME}). */
    public final boolean same;

    private Answer(ResultKind kind, FeatureId feature, String value, String now, FeatureStore.Origin who, Note note, String reason, Confirm confirm,
            boolean same) {
        this.kind = kind;
        this.feature = feature;
        this.value = value;
        this.now = now;
        this.who = who;
        this.note = note;
        this.reason = reason;
        this.confirm = confirm;
        this.same = same;
    }

    static Answer of(ResultKind kind, FeatureId f, String value, FeatureStore.Origin who) {
        return new Answer(kind, f, value, null, who, null, null, null, false);
    }

    static Answer same(FeatureId f, String value, FeatureStore.Origin who) {
        return new Answer(ResultKind.DONE, f, value, value, who, null, null, null, true);
    }

    static Answer refused(FeatureId f, String value, FeatureStore.Origin who, Note note, String reason) {
        return new Answer(ResultKind.REFUSED, f, value, null, who, note, reason, null, false);
    }

    static Answer ask(FeatureId f, String value, FeatureStore.Origin who, Confirm question) {
        return new Answer(ResultKind.ASK, f, value, null, who, null, null, question, false);
    }

    /** The adapter's outcome of the write. */
    static Answer of(FeatureId f, String value, FeatureStore.Origin who, ProjectorFeatures.Result r) {
        Note n = r.note != null ? r.note : r.kind == ResultKind.REFUSED && r.reason != null ? Note.of(r.reason) : null;
        String why = r.kind != ResultKind.REFUSED ? null : r.reason != null ? r.reason : n == null ? null : n.res;
        String now = r.after == null ? r.now : r.after.get(f);
        return new Answer(r.kind, f, value, now, who, n, why, r.kind == ResultKind.ASK ? r.confirm : null, false);
    }

    /** The projector took the command. What it has now is {@link #now}. */
    public boolean done() { return kind == ResultKind.DONE; }

    /** The read after the write has the value that was asked for. */
    public boolean confirmed() { return done() && value != null && value.equals(now); }

    @Override public String toString() {
        return feature + (value == null ? "" : "=" + value) + " by " + who + ": " + kind + (same ? " (set already)" : "")
                + (done() && value != null && now != null && !value.equals(now) ? ", reads " + now : "")
                + (reason == null ? "" : " " + reason) + (note == null ? "" : " note " + note) + (confirm == null ? "" : " ask " + confirm);
    }
}
