// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.lumen.release.Checkout
import org.lumen.release.ReleaseTags

class KnownTest {
    @Test fun `what is out, and what is gone and keeps its number`() = PlayedGitHub().use { played ->
        played.release("x50-1.0.10-beta5")
        played.release("x50-1.0.10-beta4", draft = true)
        played.release("x50")
        played.release("z9x-1.0.10", beta = false)
        played.release("wave-3")
        for (tag in listOf("x50-1.0.10-beta3", "gradle-final", "v1.0.3", "wave-2")) played.tags[tag] = "c"
        assertThat(knownReleases(played.hub(null), ReleaseTags(Checkout.models.all))).isEqualTo("tag\tmodel\tversion\tstate\n" +
            "x50-1.0.10-beta3\tg0111\t1.0.10-beta3\tgone\nx50-1.0.10-beta4\tg0111\t1.0.10-beta4\tgone\nx50-1.0.10-beta5\tg0111\t1.0.10-beta5\tout\nz9x-1.0.10\tg0082\t1.0.10\tout\n")
    }
}
