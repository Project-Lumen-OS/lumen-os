// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.lumen.models.ReleaseVersion
import org.lumen.release.Checkout
import org.lumen.release.Wave

/** The table of the next releases: what may follow what, and that it fits the models and what is out. */
class WaveCheckTest {
    private fun check(vararg rows: String) = WaveCheck(Wave.read(rows.joinToString("\n") { it.replace(' ', '\t') }), Checkout.models.all)

    @Test fun `the table of this wave`() = assertThat(WaveCheck(Wave.read(Files.readString(Checkout.root.resolve(Wave.FILE))), Checkout.models.all).problems(null)).isEmpty()

    @ParameterizedTest @CsvSource(nullValues = ["-"], value = [
        "1.0.10-beta4,1.0.10-beta5,true", "1.0.10-beta4,1.0.10,true", "1.0.10-beta49,1.0.11-beta1,true", "1.0.10,1.0.11-beta1,true", "1.0.10,1.1.0-beta1,true", "-,1.0.10-beta1,true",
        "1.0.10-beta4,1.0.10-beta6,false", "1.0.10-beta4,1.0.11-beta5,false", "1.0.10-beta4,1.0.9-beta1,false", "1.0.10-beta4,1.0.10-rc1,false", "1.0.10-beta4,1.0.11,false", "1.0.10,1.0.10-beta5,false", "1.0.10,1.0.10,false",
        "1.0.10-beta49,1.0.10-beta50,false", "-,1.0.10-beta2,false", "-,1.0.10,false",
    ])
    fun `what follows`(last: String?, next: String, follows: Boolean) = assertThat(WaveCheck.follows(last?.let(ReleaseVersion::read), ReleaseVersion.read(next)!!)).isEqualTo(follows)

    @Test fun `what is wrong with a row`() {
        val good = "g0111 1.0.10-beta4 2026-12-19 1.0.10-beta5 ota 1 open"
        val out = listOf("x50-1.0.10-beta4", "x50-1.0.10-beta3", "x50max-1.0.10-beta9", "x50")
        assertThat(check(good).problems(out)).isEmpty()
        assertThat(check(good).problems(out + "x50-1.0.10-beta5").single()).contains("the newest release is 1.0.10-beta5, and the table says 1.0.10-beta4")
        assertThat(check(good).problems(emptyList()).single()).contains("the newest release is none")
        assertThat(check(good.replace("beta5", "beta6")).problems(null).single()).contains("does not follow")
        // The owner has stopped beta 42 of the Z9X HB, and its number never goes out.
        fun hb(next: Int) = check("g0130 1.0.10-beta41 2026-12-25 1.0.10-beta$next ota 4 open").problems(null)
        assertThat(hb(43)).isEmpty()
        assertThat(hb(44).single()).contains("does not follow")
        assertThat(check(good.replace("g0111", "g0109")).problems(null).single()).contains("takes no updates over the air")
        assertThat(check(good.replace("g0111", "g9999")).problems(null).single()).contains("there is no such model")
    }

    @Test fun `a version without its decision in the file of the model is named`() {
        val (open, decided) = listOf("open", "a-word").map { check("g0070 - - 1.9.9-beta1 ota 1 $it").undecided() }
        assertThat(open).isEmpty()
        assertThat(decided).containsExactly("devices/g0070/model.toml: candidates = ['1.9.9-beta1 a-word']")
    }
}
