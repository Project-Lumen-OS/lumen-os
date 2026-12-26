// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lumen.gradle.erofs.localimage.imageHost

/** The rest of a test starts the pinned packers of [container]. A computer that has others leaves it out and says why. */
internal fun requirePrograms(container: String) = imageHost(container).run { lacks + others }.let { assumeTrue(it.isEmpty(), it.joinToString(". ")) }
