// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.jupiter.api.Test

class WaveTest {
    @Test fun `a row says what a model gets next`() {
        val wave = Wave.read("# a comment\ng0114\t1.0.10-beta1\t2026-12-01\t1.0.10-beta2\tlive\t3\topen\ng0111\t-\t-\t1.0.10-beta1\tota\t1\towner-1\n")
        assertThat(wave.rows.map { it.model }).containsExactly("g0114", "g0111").inOrder()
        val (old, new) = wave.rows
        assertThat(listOf(old.last, old.day, old.next, old.way, old.group, old.decision)).containsExactly(version("1.0.10-beta1"), LocalDate.of(2026, 12, 1), version("1.0.10-beta2"), Way.LIVE, 3, null).inOrder()
        assertThat(listOf(new.last, new.day, new.next, new.way, new.group, new.decision)).containsExactly(null, null, version("1.0.10-beta1"), Way.OTA, 1, "owner-1").inOrder()
        assertThat(wave["g0111"]).isSameInstanceAs(new)
        assertThat(wave["g0082"]).isNull()
    }

    @Test fun `a row that nobody can follow is refused with its line`() {
        val row = "g0111\t1.0.10-beta1\t2026-12-01\t1.0.10-beta2\tota\t1\topen"
        for ((wrong, why) in listOf(row.removeSuffix("\topen") to "model, last, day", row.replace("\topen", "\t") to "model, last, day", "$row\n$row" to "g0111 is there twice", row.replace("ota", "both") to "way is ota or live",
            row.replace("\t1\t", "\tone\t") to "is no number", row.replace("beta2", "2") to "is no version", row.replace("2026-12-01", "-") to "belong together", row.replace("2026-12-01", "2026-13-01") to "is no day"))
            assertThat(refusal { Wave.read("# head\n$wrong\n") }).run { startsWith("${Wave.FILE}:"); contains(why) }
    }

    @Test fun `the real table can be read`() {
        assertThat(Checkout.wave.rows).isNotEmpty()
    }
}
