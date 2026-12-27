// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;

import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * What one row of the Play 6 menu sends ({@link Play6Rows}). Where it is and what it shows is in {@link Play6MenuGates}. A write that the last read allows goes in this order on
 * p6-hal: the word is one of the row's, the mode or the input is asked again right before the call, then the call.
 *
 * @param <T> the value of the row for the vendor
 */
final class Play6Row<T> {
    /** p6-hal: null when {@code value} may go, "" when it is refused without a note, else the name of the note. */
    interface Check<T> { String refusal(T value, Play6Gmpf g, Play6Gmpf2 g2) throws Exception; }

    /** p6-hal: the call. An exception is a failure. */
    interface Call<T> { void send(T value, Play6Gmpf g, Play6Gmpf2 g2) throws Exception; }

    private final FeatureId feature;
    private final Function<String, T> values;
    private final Call<T> call;
    private Check<? super T> check = (value, g, g2) -> null;
    private BiPredicate<T, Play6MenuGates.Read> has;

    /** {@code values}: the value of a word, null for a word that is none of the row's. */
    Play6Row(FeatureId feature, Function<String, T> values, Call<T> call) {
        this.feature = feature;
        this.values = values;
        this.call = call;
    }

    Play6Row<T> checked(Check<? super T> c) {
        check = c;
        return this;
    }

    /** What the last read shows already is refused at once, like a word that is none of the row's: these calls are felt also without a change. */
    Play6Row<T> unlessNow(BiPredicate<T, Play6MenuGates.Read> now) {
        has = now;
        return this;
    }

    /** Main thread: nothing to send. */
    boolean idle(String word, Play6MenuGates.Read last) {
        if (has == null) return false;
        try {
            T value = values.apply(word);
            return value == null || has.test(value, last);
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /** p6-hal: null when it is done. */
    Result write(String word, Play6Gmpf g, Play6Gmpf2 g2) throws Exception {
        T value = values.apply(word);
        if (value == null) throw new IllegalArgumentException(feature + " " + word);
        String no = check.refusal(value, g, g2);
        if (no != null) return Result.refused(no.isEmpty() ? null : no, null);
        call.send(value, g, g2);
        return null;
    }
}
