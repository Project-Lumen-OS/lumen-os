// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/** An answer that comes after a newer question, or after the screen has gone, is not heard. */
class NewestTest {
    private final Newest questions = new Newest();
    private final List<String> heard = new ArrayList<>();

    @Test void onlyTheAnswerToTheLastQuestionIsHeard() {
        Consumer<String> first = questions.only(heard::add), second = questions.only(heard::add);
        second.accept("new");
        first.accept("old");
        assertThat(heard).containsExactly("new");
        second.accept("more");                                 // somebody who answers in parts
        assertThat(heard).containsExactly("new", "more").inOrder();
    }

    @Test void nobodyHearsAnAnswerAfterTheEnd() {
        Consumer<String> asked = questions.only(heard::add);
        questions.drop();
        asked.accept("late");
        assertThat(heard).isEmpty();
        questions.<String>only(heard::add).accept("again");
        assertThat(heard).containsExactly("again");
    }
}
