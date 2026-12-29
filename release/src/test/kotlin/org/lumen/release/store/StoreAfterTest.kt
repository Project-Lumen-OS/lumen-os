// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.Registry
import org.lumen.release.Checkout

/** What the button writes down behind a press, on a copy of the real tables. */
class StoreAfterTest {
    @TempDir lateinit var dir: Path

    private val names = listOf("image-plan/published/codes.tsv", "apps/core/lumen-module-api/published.tsv", "vendors/xgimi/hal/mt9681-aidl/AndroidManifest.xml", "apps/store/core_permissions.tsv")
    private val wanted = Regex("(devices|vendors)/.*(\\.toml|LumenProjector\\.layers)|image-plan/[^/]*\\.tsv|image-plan/apps/[^/]*\\.tsv|devices/ALIASES\\.tsv")

    @Test fun `the tables have what is out, and the sources the next Lumen Core`() = StoreScene(dir.resolve("scene")).use { scene ->
        for (folder in listOf("devices", "vendors", "image-plan")) Files.walk(Checkout.root.resolve(folder)).use { all -> all.filter { Files.isRegularFile(it) && "/build/" !in "$it" }.map { "${Checkout.root.relativize(it)}" }.filter(wanted::matches).toList() }.plus(names).distinct().forEach { name ->
            Files.copy(Checkout.root.resolve(name), scene.root.resolve(name).also { Files.createDirectories(it.parent) }, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        fun text(name: String) = Files.readString(scene.root.resolve(name))
        val before = names.associateWith(::text)
        val code = checkNotNull(CoreVersion.of(Checkout.models["g0111"]) { name -> scene.root.resolve(name).takeIf { Files.isRegularFile(it) }?.let(Files::readString) })
        // The release has the lists of before and those of a press with the Core that the sources have.
        val out = scene.signed(scene.own(scene.lab.next { said -> for (model in org.lumen.imageplan.storelist.StoreLab.MODELS) with(org.lumen.imageplan.storelist.StoreLab) { said.build("core-host", model).apply { addProperty("version_code", code.code); addProperty("version_name", code.name) } } }))
        val entry = scene.hub.release("store")
        for ((serial, set) in listOf(106 to scene.live, 110 to out)) for ((format, list, said) in listOf(Triple(3, set.v3, set.signatures!!.first), Triple(4, set.v4, set.signatures.second))) { entry.files["v$format-$serial.json"] = list.bytes; entry.files["v$format-$serial.json.sig"] = said }
        val row = "fan\t1.0\tfan.info fan.set\trow"
        entry.files["published-110.tsv"] = (before.getValue(names[1]) + "$row\n").encodeToByteArray()

        StoreAfter(scene.desk).run()
        assertThat(text(names[1])).isEqualTo(before.getValue(names[1]) + "$row\n")
        assertThat(text(names[0]).lines() - before.getValue(names[0]).lines().toSet()).containsExactly("Projector\t*\torg.lumen.x50.projector\t${code.code}\t${code.name}\tlumen-store-110\tstore\t-")
        assertThat(text(names[2])).contains("android:versionCode=\"${code.code + 1}\"")
        // matrixCheck asks exactly this of the next image.
        val row2 = PublishedCodes.load(scene.root.resolve("image-plan")).of(Registry.load(scene.root.resolve("image-plan")).model("g0111"), "LumenProjector")!!
        assertThat(row2.least).isEqualTo(code.code + 1)
        // Once more there is nothing left to do.
        val done = names.map(::text)
        StoreAfter(scene.desk).run()
        assertThat(names.map(::text)).isEqualTo(done)
    }
}
