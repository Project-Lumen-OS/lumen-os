// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.Registry
import org.lumen.release.Checkout
import org.lumen.release.Refused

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
        scene.release(106, scene.live); scene.release(110, out)
        val entry = scene.hub.of("store")
        // A module that no real table will ever have: the tables here are those of today, and each press adds to them.
        val row = "made-up\t1.0\tfan.info fan.set\trow"
        entry.files["published-110.tsv"] = (before.getValue(names[1]) + "$row\n").encodeToByteArray()

        // Until that is merged no image of these projectors is made: it could bring another Core under the same number, and Android would go on with the one of the Store.
        entry.files["core-host-${code.code}-g0111.apk"] = byteArrayOf(1)
        fun asked(commit: String, kind: String = "beta", models: String = "g0111 g0063", more: String = "") = StoreCodes(scene.desk(env = mapOf("LUMEN_IMAGE_FORM" to """{"models":"$models","kind":"$kind"$more}""", "LUMEN_COMMIT" to commit))).ask()
        val old = scene.committed()
        for (kind in listOf("beta", "trial")) assertThat(assertThrows<Refused> { asked(old, kind) }).hasMessageThat().contains("Lumen Store has a newer Lumen Core for g0111 than published/codes.tsv")
        assertThat(text("image-plan/build/image-run/public.md")).startsWith("### Lumen images: not started\nLumen Store has a newer Lumen Core for g0111")
        // Other projectors, a check, a press for the Store itself and what was asked before are none of it, and a wrong form is said by the step behind it.
        asked(old, models = "g0063"); asked(old, "check"); asked(old, "store", more = ""","store":"core""""); asked(old, models = "", more = ""","repeat":"9001""""); asked(old, models = "g9999")
        // The name alone is no Lumen Core that was out: an upload that broke off leaves it too.
        entry.files["core-9-g0063.apk"] = byteArrayOf(1)
        asked(old, models = "g0063")

        StoreAfter(scene.desk).run()
        asked(scene.committed())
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
