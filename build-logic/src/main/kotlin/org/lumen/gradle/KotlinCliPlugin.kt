// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ApplicationPlugin

/**
 * lumen.kotlin-cli: the Kotlin command line of our own tools (tools/kt), for a person, and for what shell scripts and CI call too. What only
 * the build calls is a task here. It is [KotlinPlugin] and an application (`./gradlew :kt:installDist`, launcher tools/kt/kt).
 */
class KotlinCliPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(KotlinPlugin::class.java)
        p.pluginManager.apply(ApplicationPlugin::class.java)
    }
}
