// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.InputStore

/** Where the host's tools are: the Android SDK and the JDK that the scripts of the tree use. */
object Host {
    /** The Android SDK folder: ANDROID_SDK, ANDROID_HOME, ANDROID_SDK_ROOT, else the one that ./gradlew sdk makes. */
    fun androidSdk(): File = AndroidSdk.place(System.getenv("ANDROID_SDK"), System::getenv,
        InputStore.cache(System.getenv("LUMEN_CACHE"), System.getProperty("user.home")))

    /** The environment that the scripts need on any host: ANDROID_SDK, and JAVA_HOME = the JDK Gradle runs on when none is set. */
    fun toolEnv(): Map<String, String> {
        val env = HashMap<String, String>()
        if (System.getenv("ANDROID_SDK") == null) env["ANDROID_SDK"] = androidSdk().path
        if (System.getenv("JAVA_HOME") == null) env["JAVA_HOME"] = System.getProperty("java.home")
        return env
    }
}
