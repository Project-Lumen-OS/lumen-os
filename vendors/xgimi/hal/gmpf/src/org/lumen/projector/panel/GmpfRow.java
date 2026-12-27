// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One row of the menu in one place: what it takes, how the vendor is asked for it and what a press sends. Its section ({@link GmpfRows}) names it, and
 * {@link GmpfRules} shows what was read. What a stock refuses and asks before is its {@link GmpfStock}. Everything here but {@link #press} and {@link #first} runs on the HAL
 * thread.
 *
 * @param <T> the value of the row for the vendor
 */
final class GmpfRow<T> implements GmpfRows.Reading {
    interface Get { Object from(GmpfClient g, Gmpf2Client g2) throws Exception; }

    interface Tell<T> { void to(T value, GmpfClient g, Gmpf2Client g2) throws Exception; }

    /** True: the vendor says that it took the value. */
    interface Send<T> { boolean to(T value, GmpfClient g, Gmpf2Client g2) throws Exception; }

    /** Null when done, {@link GmpfFeatures#SEE}, or a result of its own. */
    interface Write<T> { Result to(T value, GmpfClient g, Gmpf2Client g2) throws Exception; }

    private final GmpfRows section;
    private final FeatureId feature;
    private final Function<String, T> values;
    private Get get;
    private Consumer<T> first = value -> { };
    private Write<T> write;
    private boolean onHdmi, alone;

    /** {@code values}: the value of a word of the menu, null for a word that is none of the row's. */
    GmpfRow(GmpfRows section, FeatureId feature, Function<String, T> values) {
        this.section = section;
        this.feature = feature;
        this.values = values;
    }

    /** Its getter, at this place in the order in which the section is read. The answer is found under the row ({@link Snapshot#value}). */
    GmpfRow<T> reads(Get get) {
        this.get = get;
        section.reads(this);
        return this;
    }

    @Override public void into(Snapshot in, GmpfClient g, Gmpf2Client g2) throws Exception {
        in.put(feature, null);                                 // a read that fails leaves no old value behind
        in.put(feature, get.from(g, g2));
    }

    /** Main thread, before the vendor is told, also when it is away. */
    GmpfRow<T> first(Consumer<T> first) {
        this.first = first;
        return this;
    }

    /** The vendor keeps it for the input on the window, which is asked right before. */
    GmpfRow<T> onHdmi() {
        onHdmi = true;
        return this;
    }

    /** A slider that is held: after a step only its own value is read again ({@link GmpfFeatures#write}). */
    GmpfRow<T> alone() {
        alone = true;
        return this;
    }

    GmpfRow<T> writes(Write<T> write) {
        this.write = write;
        return this;
    }

    /** A setter whose no is a failure. */
    GmpfRow<T> sends(Send<T> send) { return writes((value, g, g2) -> GmpfRows.took(send.to(value, g, g2))); }

    /** A setter that also says no to a value that it took: after a no the value read back decides. */
    GmpfRow<T> tries(Send<T> send) { return writes((value, g, g2) -> send.to(value, g, g2) ? null : GmpfFeatures.SEE); }

    /** A setter that answers nothing, which counts as done. */
    GmpfRow<T> tells(Tell<T> tell) {
        return writes((value, g, g2) -> {
            tell.to(value, g, g2);
            return null;
        });
    }

    /** A setter whose answer says nothing: the value read back decides. */
    GmpfRow<T> looks(Tell<T> tell) {
        return writes((value, g, g2) -> {
            tell.to(value, g, g2);
            return GmpfFeatures.SEE;
        });
    }

    /** Main thread. False when {@code word} is no value of the row: nothing is sent then. */
    boolean press(String word, Consumer<Result> cb) {
        T value = values.apply(word);
        if (value == null) return false;
        Snapshot shown = section.menu.last();
        if (shown != null && !GmpfRules.fits(section.stock, feature, shown)) {       // no such row for this signal
            cb.accept(Result.refused(null, null));
            return true;
        }
        first.accept(value);
        section.menu.write(feature, feature + " " + word, (g, g2) -> onHdmi && !GmpfRows.onHdmi(g, feature.id) ? GmpfRows.HDMI_ONLY : write.to(value, g, g2),
                alone ? this : null, in -> value.equals(in.value(feature)), cb);
        return true;
    }
}
