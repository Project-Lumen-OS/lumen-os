// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/**
 * A build of the Projector, which registry.toml names by its [id]. The models with one build share their classes and resources and differ only in their assets, and the
 * task of each package holds it to that. A model can take only a build that speaks its vendor interface [hal].
 */
enum class ProjectorCase(val id: String, val hal: String) {
    MT_X50("mt9681-x50", "mt9681-aidl"), MT_RS30("mt9681-rs30", "mt9681-aidl"), MT_FLAGSHIP("mt9681-rs30-flagship", "mt9681-aidl"), MT_MIRA("mt9681-mira", "mt9681-aidl"), MT_S9("mt9681-s9", "mt9681-aidl"),
    PLAY("g0058", "play6-hidl"), Z9("g0082", "hidl-gmpf"), HB("hb", "aidl-gmpf"), JMGO("kd11cn", "jmgo-hidl"),
    R312("rs20-312", "hidl-gmpf"), R330("rs20-330", "hidl-gmpf"), R352("rs20-352", "hidl-gmpf");

    companion object {
        fun of(id: String): ProjectorCase = requireNotNull(entries.singleOrNull { it.id == id }) { "unknown Projector build" }
    }
}

/** The build of the Projector that stands at its place in this layout. */
internal fun AppLayout.projector(): ProjectorCase {
    require(entries.count { it.app == "LumenProjector" } == 1) { "no Projector in this layout" }
    return requireNotNull(declaration.profile.parts.projector) { "no Projector build named" }
}
