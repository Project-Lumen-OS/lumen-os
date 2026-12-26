// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.lumen.models.Models
import org.lumen.shell.Tree

/** What the plan of each image gives the reader of the owner's files, and which models it says it is for: a trial on a model that is not named there gets none of them. */
class ImagesTest {
    private val root = Path.of(System.getProperty("lumen.tree"))
    private val models = Models(Models.folders(root), { name -> if (Files.isRegularFile(root.resolve(name))) Tree.text(name) else null })
    private val plans = models.all.mapNotNull { model -> models.plan(model)?.let { model to it } }

    @Test fun eachImageHasTheOneReaderWithSettingsAndTheirList() {
        val with = plans.filter { (model, _) -> model.id != "g0058" }   // the Play 6 has no such partition
        assertThat(with.size).isAtLeast(30)
        for ((model, plan) in with) {
            assertWithMessage(model.id).that(plan.files["etc/init/lumen_blobs.rc"]).isEqualTo("release/ota/image/lumen_blobs.rc")
            assertWithMessage(model.id).that(plan.files["etc/lumen/lumen_blobs.sh"]).isEqualTo("release/ota/image/lumen_blobs.sh")
            val settings = plan.files["etc/lumen/blobs.conf"]
            assertWithMessage("the settings of ${model.id}").that(settings).isNotNull()
            val list = Regex("(?m)^allow=(.*)$").find(Tree.text(settings!!))!!.groupValues[1]
            assertWithMessage("$list of ${model.id}").that(plan.files["etc/lumen/$list"]).isNotNull()
        }
    }

    @Test fun eachImageNamesTheCodesOfItsModelAndNoOther() {
        for ((model, plan) in plans) {
            val said = plan.rows.flatMap { it.sources }.filter { it.endsWith("prop.txt") && !it.startsWith("made/") }.distinct().flatMap { Tree.text(it).lines() }.map { it.removePrefix("+") }.filter { it.startsWith("ro.lumen.models=") }
            assertWithMessage(model.id).that(said.map { it.substringAfter('=').replace("@MODEL@", plan.words["MODEL"].orEmpty()) }).containsExactly(model.codes.joinToString(" "))
            plan.words["NAME"]?.let { assertWithMessage(model.id).that(it).isEqualTo(model.name) }
        }
    }
}
