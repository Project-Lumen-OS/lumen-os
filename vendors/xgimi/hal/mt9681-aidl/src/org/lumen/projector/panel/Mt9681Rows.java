// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.control.Words;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.utils.MenuValues;
import org.lumen.menu.utils.StateRead;
import org.lumen.projector.game.PictureResets;
import org.lumen.projector.picture.PictureHal;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntPredicate;

/**
 * One section of the menu ({@link Mt9681Features}): its rows ({@link Mt9681Row}) and actions, named in the order in which the stock reads them. What the model does not
 * have is never read, and nobody comes here to write it. HAL thread unless noted.
 */
public abstract class Mt9681Rows {
    /** An action of the menu. */
    public interface Action { Result run() throws Exception; }

    public final RowsEnv env;
    public final PictureHal picture;
    public final Mt9681Features.Host host;
    private final Map<FeatureId, Mt9681Row<?>> rows = new EnumMap<>(FeatureId.class);
    private final Map<FeatureId, Action> actions = new EnumMap<>(FeatureId.class);
    private final List<StateRead> reads = new ArrayList<>();

    public Mt9681Rows(RowsEnv env) {
        this.env = env;
        this.picture = env.picture;
        this.host = env.host;
    }

    // ------------------------------------------------------------------ what a section says of itself

    /** The menu of this projector has the row, or for a slider the row that it stands in. */
    public final boolean has(FeatureId f) { return ProjectorFeatures.offers(env.features, f); }

    /** {@code values}: the value of a word for the vendor, null for a word that is none of the row's. */
    public final <T> Mt9681Row<T> row(FeatureId f, Function<String, T> values) {
        Mt9681Row<T> r = new Mt9681Row<>(this, f, values);
        rows.put(f, r);
        return r;
    }

    public final Mt9681Row<Boolean> toggle(FeatureId f) { return row(f, MenuValues::onOff); }

    public final Mt9681Row<Integer> choice(FeatureId f, Words words) { return row(f, words::number); }

    public final Mt9681Row<Integer> number(FeatureId f, IntPredicate own) {
        return row(f, word -> {
            int v = Integer.parseInt(word.trim());
            return own.test(v) ? v : null;
        });
    }

    /** For a table that answers a word it does not have with -1. */
    static Integer listed(int number) { return number < 0 ? null : number; }

    public final void action(FeatureId f, Action a) { actions.put(f, a); }

    /** One read for {@code all}, at this place of the stock's order, while the model has any of them. */
    public final void reads(StateRead r, FeatureId... all) {
        for (FeatureId f : all) {
            if (!has(f)) continue;
            reads.add(r);
            return;
        }
    }

    /** A read that the menu makes on every model. */
    final void readsAlways(StateRead r) { reads.add(r); }

    // ------------------------------------------------------------------ what the menu does with it

    /** Puts its rows into a state that is being read. */
    public void readRows(MenuState.Builder b) { for (StateRead r : reads) MenuValues.read(b, r); }

    /** The row of {@code f}, null when it is not in this section. Any thread. */
    final Mt9681Row<?> row(FeatureId f) { return rows.get(f); }

    /** The action {@code f}, null when it is not in this section. */
    final Action action(FeatureId f) { return actions.get(f); }

    /** After a write of any section, with its answer. */
    public void reported(FeatureId feature, String value, Result r) {}

    // ------------------------------------------------------------------ answers

    /**
     * The word of a value that the vendor gave: "" for one that is none of the options, so its list stays open with nothing marked and the row says
     * Other. A value that was not read has no word at all: its reading throws, and the row says that.
     */
    public static String word(String token) { return token == null ? "" : token; }

    public final Result refused(String why) { return Result.refused(why, env.now.get()); }

    public final Result check(boolean ok) {
        MenuState after = env.now.get();
        return ok ? Result.done(after) : Result.failed(after);
    }

    /** A reset of this section with what the vendor leaves wrong after it ({@link PictureResets}). */
    final Result reset(PictureResets.Part part, PictureResets.Vendor vendor) throws Exception {
        return check(PictureResets.run(part, env.game, host.game(), vendor));
    }
}
