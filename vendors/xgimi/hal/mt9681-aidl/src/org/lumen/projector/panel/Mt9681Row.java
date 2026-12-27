// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.utils.StateRead;

import java.util.function.Function;

/**
 * One row of the menu in one place: what it takes, how it is read, what the stock asks and refuses, and what is sent. Its section ({@link Mt9681Rows}) names it. A write
 * goes in this order: the word is one of the row's, nothing refuses its value, the vendor is called, then everything is read again. HAL thread.
 *
 * @param <T> the value of the row for the vendor
 */
public final class Mt9681Row<T> {
    /** What the row shows: a switch, a number or a word of its list ({@link Mt9681Rows#word}). Null, or a read that fails, leaves it without a value. */
    public interface Shown { Object value() throws Exception; }

    /** Why {@code value} is not sent now, a note of {@link MenuTokens}; null when it may go. */
    public interface Refusal<T> { String of(T value) throws Exception; }

    /** Sends {@code value} and answers what the vendor has afterwards. */
    public interface Setter<T> { T set(T value) throws Exception; }

    /** Sends {@code value}; true when the vendor took it. */
    public interface Sender<T> { boolean send(T value) throws Exception; }

    /** Refuses or sends {@code value}, for a row that decides both from one read. */
    public interface Writer<T> { Result write(T value) throws Exception; }

    /** The question of the stock before {@code word}, null for none. */
    public interface Question { Confirm of(String word) throws Exception; }

    private final Mt9681Rows section;
    private final FeatureId feature;
    private final Function<String, T> values;
    private Refusal<T> refusal = value -> null;
    private Writer<T> writer;
    private Question question;
    private Runnable then = () -> {};

    /** {@code values}: the value of a word, null for a word that is none of the row's. */
    Mt9681Row(Mt9681Rows section, FeatureId feature, Function<String, T> values) {
        this.section = section;
        this.feature = feature;
        this.values = values;
    }

    /** Its read, at this place of the stock's order. */
    public Mt9681Row<T> reads(Shown shown) { return readsInto(b -> put(b, shown.value())); }

    /** A read that says more than the value. Each read of a row is one for itself: one that fails takes no other away. */
    public Mt9681Row<T> readsInto(StateRead r) {
        section.reads(r, feature);
        return this;
    }

    public Mt9681Row<T> asks(Question q) {
        question = q;
        return this;
    }

    public Mt9681Row<T> refuses(Refusal<T> why) {
        refusal = why;
        return this;
    }

    public Mt9681Row<T> sets(Setter<T> setter) { return sends(value -> value.equals(setter.set(value))); }

    public Mt9681Row<T> sends(Sender<T> sender) {
        return writes(value -> {
            boolean took = sender.send(value);
            if (took) then.run();
            return section.check(took);
        });
    }

    public Mt9681Row<T> writes(Writer<T> w) {
        writer = w;
        return this;
    }

    /** After the vendor took a value, before everything is read again. */
    public Mt9681Row<T> then(Runnable r) {
        then = r;
        return this;
    }

    private void put(MenuState.Builder b, Object value) {
        if (value instanceof Boolean on) b.on(feature, on);
        else if (value != null) b.put(feature, value.toString());
    }

    boolean asks() { return question != null; }

    Confirm question(String word) throws Exception { return question.of(word); }

    /** IllegalArgumentException for a word that is none of the row's: nothing is sent. */
    Result write(String word) throws Exception {
        T value = values.apply(word);
        if (value == null) throw new IllegalArgumentException(feature + " " + word);
        String no = refusal.of(value);
        return no != null ? section.refused(no) : writer.write(value);
    }
}
