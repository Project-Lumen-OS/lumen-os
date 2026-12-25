// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/** The finished packages of one model: one for each app of its [layout], in the same order, each with the digest that it had when it was read. */
internal class ModelPackages(val layout: AppLayout, val apks: List<ReviewApk>) {
    init { require(apks.map { it.app } == layout.required) { "incomplete or unordered app inputs" } }

    /** The build that made each app. */
    val recipes: Map<String, String> = apks.associate { it.app to it.recipe }

    /** For whoever stages or compares them. A package with native code has no place in these images. */
    fun contents(): List<Content> = apks.map { it.bind(layout) }.also { all -> require(all.all { it.native == null }) { "unexpected native producer" } }

    fun tree(): AppTree = AppTree(layout, contents(), 946684800L)
}
