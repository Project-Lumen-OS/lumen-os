// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.Project

/** The folder of everything that this build makes: build/gradle of the checkout, or -Plumen.out=DIR. The tests of a module and each tool have a folder of their own in it. */
internal fun Project.outputs(): File = providers.gradleProperty("lumen.out").orNull?.let(::File) ?: File(rootDir, "build/gradle")
