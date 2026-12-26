// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** What a person reads who has made a mistake in a table. */
class TableTest {
    private fun read(text: String, vararg columns: String) = Table.read("a.tsv", text, *columns)

    @Test fun `the cells by the names of the columns`() {
        val table = read("# a note\none\ttwo\n\n1\ta b\n2\t-\n", "one", "two")
        assertThat(table.rows.map { it["one"] }).containsExactly("1", "2").inOrder()
        assertThat(table.rows.map { it.list("two") }).containsExactly(listOf("a", "b"), emptyList<String>()).inOrder()
        assertThat(table.by("one").getValue("2").said("two")).isNull()
        assertThat(table.rows[1].number("one")).isEqualTo(2)
    }

    @Test fun `what is wrong is said with the line and what was wanted there`() {
        assertThat(refusal { read("# only words\n", "one", "two") }).isEqualTo("a.tsv: nothing is in it. Its first line has the names of the columns: one two")
        assertThat(refusal { read("one\tthree\n", "one", "two") }).isEqualTo("a.tsv:1: the first line has the names of the columns: one two, with a tab between them")
        assertThat(refusal { read("one\tone\n") }).isEqualTo("a.tsv:1: the first line has the names of the columns, with a tab between them")
        assertThat(refusal { read("# a note\none\ttwo\n\n1\n") }).isEqualTo("a.tsv:4: 1 cells, and the table has 2 columns: one two. An empty cell is -")
        assertThat(refusal { read("one\ttwo\n1\t\n") }).isEqualTo("a.tsv:2: nothing is in the column two. An empty cell is -")
        val table = read("one\ttwo\n1\tx\n1\ty\n")
        assertThat(refusal { table.by("one") }).isEqualTo("a.tsv:3: one 1 is there already, see a.tsv:2")
        assertThat(refusal { table.rows[0].number("two") }).isEqualTo("a.tsv:2: x in the column two is no number")
        assertThat(refusal { table.rows[0]["three"] }).isEqualTo("a.tsv:2: the table has no column three")
    }
}
