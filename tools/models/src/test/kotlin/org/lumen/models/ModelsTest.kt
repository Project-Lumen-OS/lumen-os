// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ModelsTest {
    private val one = models()["one001"]
    private val two = models()["two001"]

    @Test fun `the word of the nearest folder counts, for each key by itself`() {
        assertThat(one.families.map { it.path }).containsExactly("vendors/v/lines/near", "vendors/v/hal-tables/bare", "vendors/v").inOrder()
        assertThat(one.image("epoch") to one.origin("image", "epoch")).isEqualTo("7" to ONE)
        assertThat(one.image("recipe") to one.origin("image", "recipe")).isEqualTo("line" to LINE)
        assertThat(one["cast", "mirror_4k"]).isEqualTo("1")
        // An empty word takes away what the family says, and a key that nobody has is none.
        assertThat(listOf(two.image("word.OTADEV"), two.image("mark"))).containsExactly(null, null)
        assertThat(refusal { two.need("device", "product") }).isEqualTo("$TWO: neither this file nor a family of it has [device] product")
    }

    @Test fun `a name in braces stands for a fact of the model, and any other one stays`() {
        assertThat(listOf("word.TAGP", "word.OTADEV", "word.MPROPF", "tag").map(one::image)).containsExactly("first", "one", "devices/one001/image/one001_ONE001.txt", "{TAGP}-{v}").inOrder()
        assertThat(models(edit(ONE, "slug = 'first'" to "slug = 'first'\nupdates = 'far/neutral'"), edit(LINE, "profile = '{slug}'" to "profile = '{updates}/{slug}'"))["one001"]["installer", "profile"]).isEqualTo("far/neutral/first")
        assertThat(refusal { models(edit(LINE, "base = 'arm64'" to "base = 'arm64'\nbudget = '{product}'"))["two001"].image("budget") }).isEqualTo("$LINE: [image] budget has {product}, and two001 has no such word")
        assertThat(refusal { models(edit(TWO, "name = 'Neutral Two'\n" to ""))["two001"].name }).isEqualTo("$VENDOR: [device] name has {name}, and two001 has no such word")
        // The certificate is a file of the model and no copy of its digest.
        val signed = arrayOf(edit(ONE, "epoch = '7'" to "epoch = '{platform_cert}'"), "devices/one001/certs/platform.x509.pem" to "-----BEGIN CERTIFICATE-----\nYWJj\n-----END CERTIFICATE-----\n")
        assertThat(models(*signed)["one001"].image("epoch")).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        assertThat(refusal { models(signed[0], signed[1].first to "none")["one001"].image("epoch") }).isEqualTo("devices/one001/certs/platform.x509.pem: no certificate")
    }

    @Test fun `a folder can take away a whole table of the wider ones`() {
        assertThat(one.table("installer").keys).containsExactly("profile", "certs")
        assertThat(two.table("installer")).isEmpty()
        assertThat(models(edit(TWO, "[release]" to "[installer]\nstatus = 'supported'\n[release]"))["two001"].table("installer")).containsExactly("status", "supported")
        val less = models(edit(LINE, "extends = 'vendors/v/hal-tables/bare'" to "extends = 'vendors/v/hal-tables/bare'\nwithout = 'catalog cast'"))["one001"]
        assertThat(less.table("catalog") + less.table("cast")).isEmpty()
    }

    @Test fun `the folders of a model are a chain`() {
        fun chain(from: String, to: String) = refusal { models(edit(LINE, from to to))["one001"] }
        assertThat(chain("vendors/v/hal-tables/bare", "vendors/v/lines/near")).isEqualTo("$LINE: a circle through vendors/v/lines/near")
        assertThat(chain("vendors/v/hal-tables/bare", "vendors/v/none")).isEqualTo("$LINE: extends vendors/v/none, which has no none.toml")
        assertThat(chain("'vendors/v/hal-tables/bare'", "['vendors/v']")).isEqualTo("$LINE: extends is a text")
        assertThat(listOf("signal.tsv", "source.tsv", "gone.tsv").map(one::file)).containsExactly("vendors/v/lines/near/signal.tsv", "vendors/v/hal-tables/bare/source.tsv", null).inOrder()
    }

    @Test fun `which models there are`() {
        val models = models()
        // A folder with notes is no model.
        assertThat(models.all.map { it.id }).containsExactly("live001", "none001", "one001", "two001").inOrder()
        assertThat(models.built.map { it.id }).containsExactly("live001", "one001", "two001").inOrder()
        assertThat(models.of("vendors/v/lines/near").map { it.id }).containsExactly("none001", "one001", "two001").inOrder()
        assertThat(models.of("vendors/v/lines/far")).isEmpty()
        assertThat(models["far_neutral"]).isSameInstanceAs(models["two001"])
        assertThat(models.all.map { it.knownAs }).containsExactly("live001", "none001", "one001", "far_neutral").inOrder()
        assertThat(refusal { models["notes"] }).isEqualTo("devices/notes/model.toml: there is no model notes")
        assertThat(refusal { models["gone001"] }).isEqualTo("devices/gone001/model.toml: there is no model gone001")
    }

    @Test fun `what a model says about its projector`() {
        assertThat(listOf(one.name, one.vendor, one.brand, one.deviceName, one.installerId)).containsExactly("Neutral One", "v", "v", "neutral_family", "one").inOrder()
        assertThat(two.brand to models()["live001"].deviceName).isEqualTo("other" to "live001")
        assertThat(one.stocks to one.apps).isEqualTo(listOf("v1.0.1", "v1.0.2") to listOf("LumenProjector", "LumenHome"))
        assertThat(listOf(one.abi, one.fileSystem, one.slots, one.transport, one.flow, one.engine)).containsExactly(Abi.ARM64, FileSystem.EROFS, Slots.AB_VIRTUAL, Transport.HIDL, InstallFlow.LIVE_INSTALL, OtaEngine.UPDATE_ENGINE).inOrder()
        assertThat(one.channels to two.channels).isEqualTo(listOf("one-nogms", "one-test") to emptyList<String>())
        assertThat(listOf(one.keys, two.keys, models(edit(ONE, "[image]" to "keys_dir = '{keys}'\n[image]"))["one001"].keys)).containsExactly("one001", "two001", ".").inOrder()
        assertThat(one.certificates to two.certificates).isEqualTo(listOf("devices/one001/certs/ota.x509.pem", "devices/one001/certs/ota_next.x509.pem") to listOf("devices/two001/certs/ota.x509.pem"))
        assertThat(models()["live001"].certificates).isEmpty()
    }

    @Test fun `what a row about an image can ask`() {
        val apps = "apps = 'LumenProjector LumenHome'"
        fun flags(id: String, vararg change: Pair<String, String?>) = models(*change)[id].flags
        assertThat(flags("one001")).containsExactly("v")
        // Without any way of updates it is only started from Lumen Live.
        assertThat(flags("two001")).containsExactly("v", "liveonly")
        assertThat(flags("one001", edit(VENDOR, apps to "apps = 'LumenProjector LumenUpdater LumenDsuInstall'"))).containsExactly("v", "ota", "install")
        // An app that only a test image has is none of the image.
        assertThat(flags("one001", edit(VENDOR, apps to "apps = 'LumenProjector LumenUpdater'"), edit(LINE, "[image]" to "[image]\ntest_apps = 'LumenUpdater'"))).containsExactly("v")
        assertThat(listOf(one, two, models()["live001"]).map { it.line }).containsExactly("near", "near", null).inOrder()
    }

    @Test fun `the name that users see for a code`() {
        assertThat(one.codes.map(one::nameOf)).containsExactly("Neutral One", "Neutral Other (ONE002)", "Neutral One (ONE003)").inOrder()
        assertThat(one.codes.map(one::product)).containsExactly("Product_one", "Product_other", null).inOrder()
        // The main code can have a name of its own as well.
        assertThat(models(edit(ONE, "'ONE002:Neutral Other'" to "'ONE001:Neutral Own'"))["one001"].run { nameOf("ONE001") }).isEqualTo("Neutral Own (ONE001)")
    }

    @Test fun `the plan of an image`() {
        val plan = checkNotNull(models().run { plan(one) })
        assertThat(plan.model to plan.flags).isEqualTo("one001" to setOf("pub", "ota"))
        assertThat(plan.words).containsExactly("model", "one001", "TAGP", "first", "uuid", "{tag}")
        assertThat(plan.rows.map { it.operation }).containsExactly("file", "file", "append", "edit").inOrder()
        assertThat(plan.files).containsExactly("etc/init/a.rc", "platform/a.rc")
        assertThat(plan.inits).containsExactly("platform/a.rc", "platform/b.rc").inOrder()
        assertThat(plan.edited("patch") to plan.edited("other")).isEqualTo(true to false)
        assertThat(models().plan(two)).isNull()
        for (broken in listOf("", "layer-plan\t2\n", sound.getValue(PLAN).replace("plan\t2", "plan\t3"))) assertThat(refusal { models(PLAN to broken).run { plan(one) } }).isEqualTo("$PLAN: no plan")
    }

    @Test fun `the part of TOML that the files are written in`() {
        fun items(text: String) = Toml.parse("a = $text\nb = 'c'\n", "t").run { assertThat(top["b"]).isEqualTo(TomlValue.Str("c")); (top["a"] as TomlValue.Strings).items }
        assertThat(items("[]") + items("[ ]") + items("['x', 'y',]")).containsExactly("x", "y").inOrder()
        assertThat(items("[   # why\n  'x',   # one\n\n  # none\n  'y'\n]   # done")).containsExactly("x", "y").inOrder()
        for ((text, wrong) in listOf("['x'" to "an array is not closed", "['x' 'y']" to "expected ']'", "[\n 'x',\n y ]" to "expected a string", "x" to "a value outside the subset", "'x" to "a string is not closed", "\"a\\\\nb\"" to "an escaped sign", "'x' y" to "text after the value"))
            assertThat(refusal { Toml.parse("a = $text\n", "t") }).apply { startsWith("t:1: "); contains(wrong) }
        for ((text, wrong) in listOf("a = 'x'\na = 'y'\n" to "t:2: key a twice", "[a]\n[a]\n" to "t:2: table [a] twice", "[a.b]\n" to "t:1: a table header outside the subset: [a.b]", "a\n" to "t:1: expected '=' at column 2"))
            assertThat(refusal { Toml.parse(text, "t") }).isEqualTo(wrong)
    }

    @Test fun `only a reader that knows lists of tables gets them`() {
        val text = "[a]\nb = \"it's\"\n[[c]]\nd = '1'\n[[c]]\n\"d e\" = \"2\"\n"
        val said = Toml.parse(text, "t", lists = true)
        assertThat(said.tables).containsExactly("a", mapOf("b" to TomlValue.Str("it's")))
        assertThat(said.rows).containsExactly("c", listOf(mapOf("d" to TomlValue.Str("1")), mapOf("d e" to TomlValue.Str("2"))))
        assertThat(refusal { Toml.parse(text, "t") }).isEqualTo("t:3: a table header outside the subset: [[c]]")
    }

    @Test fun `a call of the vendor has its number on each firmware`() {
        val hal = checkNotNull(one.hal)
        assertThat(hal.firmwares.map { it.version }).containsExactly("v1.0.2", "v1.0.1").inOrder()
        assertThat(hal.firmwares.map { hal.code("Lens", "move", "int", it) }).containsExactly(8, 7).inOrder()
        assertThat(hal.firmwares.map { hal.call("Lens", 8, it)?.name }).containsExactly("move", "page").inOrder()
        assertThat(hal.code("Lens", "page", "-", hal.firmwares[0])).isNull()
        // Another service has one interface, whatever firmware the first one has.
        assertThat(hal.firmwares.map { hal.call("Frame", 1, it)?.name }).containsExactly("take", "take")
        assertThat(models()["live001"].hal).isNull()
        val twice = models("$TABLES/codes.tsv" to sound.getValue("$TABLES/codes.tsv").replace("\t-\t8\t-", "\t-\t7\t-"))["one001"].hal!!
        assertThat(refusal { twice.call("Lens", 7, twice.firmwares[1]) }).isEqualTo("$TABLES/codes.tsv:4: Lens 7 of a is move already, see $TABLES/codes.tsv:3")
    }
}
