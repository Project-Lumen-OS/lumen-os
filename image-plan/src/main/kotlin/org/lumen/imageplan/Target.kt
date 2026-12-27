// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/** What the programs of an image are built for, by the word of the model and by the one that Android has for the libraries of an app. */
enum class Target(val system: String, val primary: String) {
    ARM32("arm32", "armeabi-v7a"), ARM64("arm64", "arm64-v8a");

    /** Nothing says that an image can run the programs of another one too, whatever the chip can. [nativeAbis] is null for an app without libraries of its own, never for one whose libraries nobody has looked at. */
    fun requireApplication(nativeAbis: Set<String>?) {
        if (nativeAbis != null) require(primary in nativeAbis) { "incompatible native app" }
    }

    companion object {
        fun of(value: String) = requireNotNull(entries.singleOrNull { it.system == value }) { "unknown target" }
    }
}
