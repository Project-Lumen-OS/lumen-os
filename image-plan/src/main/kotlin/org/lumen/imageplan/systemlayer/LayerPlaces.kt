// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.imagepolicy.PropertyFile

/** Places and keys that more than one function speaks about. A path is below the system directory. */
internal object LayerPlaces {
    const val SYSTEM_PROPS = PropertyFile.SYSTEM
    const val PRODUCT_PROPS = PropertyFile.PRODUCT
    const val EXTENSION_PROPS = PropertyFile.EXTENSION
    /** The release name, and the row of the settings app that shows it. */
    const val VERSION = "ro.lumen.version"
    const val ABOUT = "ro.lineage.display.version"
    val privileged = Regex("((product|system_ext)/)?priv-app/[^/]+/[^/]+\\.apk")
}
