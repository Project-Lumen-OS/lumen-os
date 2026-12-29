// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.CoreTable
import org.lumen.release.Checkout
import org.lumen.release.refusal
import org.lumen.release.version

/**
 * From which release on a projector can take Lumen Core through the Store. The fault: a catalog that offers it to an image whose Core did not ask
 * for the same permissions. The Store of that projector refuses it, or it runs without the microphone.
 */
class StoreImagesTest {
    /** Releases that the test makes: a tag, the commit behind it, and what the tree had there. The commits follow each other in this order. */
    private class Made(private val rows: List<Triple<String, String, Map<String, String>>>) : Past {
        private val order = rows.map { it.second }.distinct()
        override fun tags() = rows.map { it.first }.reversed()
        override fun commit(tag: String) = rows.first { it.first == tag }.second
        override fun file(commit: String, name: String) = rows.first { it.second == commit }.third[name]
        override fun has(commit: String, earlier: String) = order.indexOf(earlier) in 0..order.indexOf(commit)
    }

    /** [layers] is the recipe of the X50 line, whose adapter has the version. */
    private fun tree(level: Int, vararg asks: String, models: String = "g0111\tg0100", code: Int? = 4) = mapOf(
        "vendors/xgimi/platforms/mt9681/app/LumenProjector.layers" to "app LumenProjector\nbase      vendors/x/hal\n",
        "vendors/x/hal/AndroidManifest.xml" to if (code == null) "<manifest/>" else "<manifest\n    android:versionCode=\"$code\"\n    android:versionName=\"0.$code\">\n",
        StoreImages.TABLE to "# a comment\nfamily\thost\t$models\nsource\thost\tapps/x.xml\n" + asks.joinToString("") { "perm\thost\tandroid.permission.$it\n" },
        StoreImages.PROTOCOL to "public static final int API = $level;\n    public static final int API_MIN = 1;\n")

    private val past = Made(listOf(
        Triple("x50-1.0.10-beta33", "a", mapOf(StoreImages.PROTOCOL to "int API = 4;")),        // before Core came through the Store
        Triple("x50-1.0.10-beta34", "b", tree(7, "DUMP")),
        Triple("x50max-1.0.10-beta34", "b", tree(7, "DUMP")),
        Triple("x50-1.0.10-beta35", "c", tree(12, "DUMP", "RECORD_AUDIO")),
        Triple("x50-1.0.10-beta36", "d", tree(13, "DUMP", "RECORD_AUDIO")),
        Triple("x50", "d", tree(13)), Triple("index", "d", tree(13)), Triple("build-inputs-1", "d", tree(13))))
    private val images = StoreImages(Checkout.models, past)
    private fun now(vararg asks: String) = CoreTable(tree(15, *asks).getValue(StoreImages.TABLE))
    private fun out(model: String, said: String) = images.out.single { it.model == model && it.version == version(said) }

    @Test fun `the releases that have a Core say its level`() {
        assertEquals(listOf("g0100 1.0.10-beta34 1001034 7", "g0111 1.0.10-beta34 1001034 7", "g0111 1.0.10-beta35 1001035 12", "g0111 1.0.10-beta36 1001036 13"),
            images.out.map { "${it.model} ${it.version} ${it.code} ${it.coreApi}" })
    }

    @Test fun `a Core that asks for more than the one of the image does not go there`() {
        assertEquals(listOf("RECORD_AUDIO"), images.against(out("g0111", "1.0.10-beta34"), now("DUMP", "RECORD_AUDIO"), emptyList(), 6))
        assertEquals(emptyList<String>(), images.against(out("g0111", "1.0.10-beta35"), now("DUMP", "RECORD_AUDIO"), emptyList(), 6))
        assertEquals(emptyList<String>(), images.against(out("g0111", "1.0.10-beta35"), now("DUMP"), emptyList(), 6))        // it may ask for less
    }

    @Test fun `nor one that needs what a later change brought into the image`() {
        val needs = listOf(CoreNeed("host", "d", "the cover"), CoreNeed("core", "e", "of another recipe"))
        assertEquals(listOf("the cover"), images.against(out("g0111", "1.0.10-beta35"), now("DUMP"), needs, 6))
        assertEquals(emptyList<String>(), images.against(out("g0111", "1.0.10-beta36"), now("DUMP"), needs, 6))
    }

    @Test fun `a model that has another Core now gets none`() {
        val moved = CoreTable("family\tcore\tg0111\nperm\tcore\tandroid.permission.DUMP\n")
        assertEquals(1, images.against(out("g0111", "1.0.10-beta36"), moved, emptyList(), 6).size)
        assertEquals(1, images.against(out("g0100", "1.0.10-beta34"), moved, emptyList(), 6).size)
    }

    @Test fun `the release after the last one has the next number`() {
        assertEquals(version("1.0.10-beta37"), StoreImages.after(version("1.0.10-beta36")))
        assertEquals(version("1.0.11-beta1"), StoreImages.after(version("1.0.10")))
    }

    /** The table of this tree: each need names a recipe that is there, a whole commit and a reason. */
    @Test fun `the needs of today can be read`() {
        val recipes = CoreTable(Checkout.text(StoreImages.TABLE)).recipes.values.toSet()
        for (need in StoreImages.needs(Checkout.text(StoreImages.NEEDS))) {
            assertEquals(true, need.recipe in recipes, need.recipe)
            assertEquals(true, need.why.length > 10)
        }
        assertEquals("${StoreImages.NEEDS}: host\t5345957\tx", refusal { StoreImages.needs("host\t5345957\tx") })
        assertEquals(true, StoreImages.level(Files.readString(Path.of("${Checkout.root}", StoreImages.PROTOCOL))) >= 15)
    }
}
