// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.InputStore

/** Where the host's tools are: the Android SDK and the JDK that the scripts of a release use. */
object Host {
    val isMac: Boolean get() = System.getProperty("os.name").lowercase().contains("mac")

    /** The Android SDK folder: ANDROID_SDK, ANDROID_HOME, ANDROID_SDK_ROOT, else the one that ./gradlew sdk makes. */
    fun androidSdk(): File = AndroidSdk.place(System.getenv("ANDROID_SDK"), System::getenv,
        InputStore.cache(System.getenv("LUMEN_CACHE"), System.getProperty("user.home")))

    /**
     * The environment that the scripts of a release need on any host: ANDROID_SDK and, off macOS, JAVA_HOME = the JDK Gradle runs on when none is set (the signing computer picks JDK 21 itself).
     */
    fun toolEnv(): Map<String, String> {
        val env = HashMap<String, String>()
        if (System.getenv("ANDROID_SDK") == null) env["ANDROID_SDK"] = androidSdk().path
        if (System.getenv("JAVA_HOME") == null && !isMac) env["JAVA_HOME"] = System.getProperty("java.home")
        return env
    }
}
