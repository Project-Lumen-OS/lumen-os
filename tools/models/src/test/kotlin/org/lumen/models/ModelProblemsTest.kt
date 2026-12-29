// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** Each case plants one fault into the sound tree and wants it named, and nothing else. */
class ModelProblemsTest {
    private fun problems(vararg change: Pair<String, String?>): List<String> = models(*change).problems()
    private fun named(vararg change: Pair<String, String?>, problem: String) = assertThat(problems(*change)).containsExactly(problem)
    /** One more word in the table [device] of the first model. */
    private fun said(word: String) = edit(ONE, "[device]" to "[device]\n$word")

    @Test fun `a sound tree has none`() = assertThat(problems()).isEmpty()

    @Test fun `who a model is`() {
        assertThat(problems(edit(ONE, "'{code} ONE002" to "'ONE002 {code}"))).containsExactly("$ONE: the folder of a model has the name of its first code in small letters", "$ONE: [facts] code is the first one of [device] models")
        assertThat(problems(edit(TWO, "slug = 'second'\n" to ""))).contains("$TWO: [facts] has no slug")
        named(edit(LINE, "[device]" to "[facts]\nid = 'near'\n[device]"), problem = "$LINE: [facts] in a family. It says who one model is")
        named(said("family = 'Neutral-One'"), problem = "$ONE: [device] family has small letters, digits and _, not Neutral-One")
    }

    @Test fun `the keys and the words of a projector`() {
        named(said("colour = 'red'"), problem = "$ONE: [device] colour is no key, see DeviceKey.kt")
        named(edit(VENDOR, "slots = 'ab-virtual'\n" to ""), edit(LIVE, "[device]" to "[device]\nslots = 'ab'"), edit("vendors/v/hal-tables/bare/bare.toml", "[device]" to "[device]\nslots = 'ab'"), edit(ONE, "[device]" to "[device]\nslots = ''"),
            problem = "$ONE: neither this file nor a family of it has [device] slots")
        named(said("hardware = '\$(reboot)'"), problem = "$ONE: [device] hardware has a character that no value has: \$(reboot)")
        // A name in braces that nobody replaces would get into a file as it is.
        named(said("hardware = '{board}'"), problem = "$ONE: [device] hardware has a character that no value has: {board}")
        named(said("abi = 'arm'"), problem = "$ONE: [device] abi is one of arm64, arm32, not arm")
        for (key in listOf("image_fs", "slots", "hal_transport", "install_flow", "ota_engine")) assertThat(problems(said("$key = 'maybe'")).single { "$key is one of" in it }).endsWith("not maybe")
    }

    @Test fun `where its keys lie`() {
        for (place in listOf("~/keys", "{keys}/../x", "{keys}//x", "{keys}x", "x/{keys}")) assertThat(problems(said("keys_dir = '$place'")).last()).isEqualTo("$ONE: [device] keys_dir is {keys} or a folder in it, not $place")
    }

    @Test fun `how its hardware is spoken to`() {
        named(edit(LIVE, "hal_family = 'far'" to "hal_family = 'else'"), problem = "$LIVE: [device] hal_family is one of the families in vendors/v/vendor.conf, not else")
        assertThat(problems("vendors/v/vendor.conf" to null)).containsExactly("$VENDOR: [device] vendor is v, and there is no vendors/v/vendor.conf with its families")
        named(said("hal_firmwares = 'near-v1.0.3'"), problem = "$ONE: [device] hal_firmwares has near-v1.0.3, and $TABLES and $BESIDE knows near-v1.0.1 near-v1.0.2 all")
        named(edit(LIVE, "[device]" to "[device]\nhal_tables = '$TABLES'\nhal_firmwares = 'all'"), problem = "$LIVE: [device] hal_firmwares has all, and $TABLES knows near-v1.0.1 near-v1.0.2")
        named(edit(LIVE, "[device]" to "[device]\nhal_tables = '$TABLES'"), problem = "$LIVE: neither this file nor a family of it has [device] hal_firmwares")
        named(edit(LIVE, "[device]" to "[device]\nhal_tables = 'vendors/v/hal-tables/none'\nhal_firmwares = 'all'"), problem = "vendors/v/hal-tables/none: no firmwares.tsv")
        assertThat(problems("$TABLES/firmwares.tsv" to sound.getValue("$TABLES/firmwares.tsv").replace("\tb\t", "\tc\t"))).containsExactly("$TABLES/firmwares.tsv:3: codes.tsv has no column c")
    }

    @Test fun `what may be installed can be started`() =
        named(edit(ONE, ", 'ONE001 v1.0.2 catalog 1, 1.0.0-beta1'" to ""), problem = "$ONE: [release] install: ONE001 v1.0.2 is open, and starts has no line for it")

    @Test fun `installation and updates`() {
        named(said("slots = 'single'"), problem = "$LINE: [device] install_flow is live-install, which needs a second half or [installer] layout = 'single', and slots is single")
        named(edit(ONE, "id = 'one'" to "id = 'One-1'"), problem = "$VENDOR: [device] installer_id has small letters and digits, not One-1")
        // A projector has one name in downloads and updates.
        named(edit(ONE, "[image]" to "[ota]\nwire_id = 'other'\n[image]"), problem = "$ONE: [ota] wire_id is other, and [device] installer_id is one. A projector has one name in downloads and updates")
        named(edit(LIVE, "[release]" to "[ota]\nwire_id = 'live'\n[release]"), problem = "$LIVE: [ota] wire_id is live, and [device] ota_engine is none")
        named(edit(ONE, "[image]" to "[ota]\nwire_id = ''\ntag = 'x'\n[image]"), problem = "$ONE: [ota] has no wire_id")
    }

    @Test fun `what only one model has`() {
        named(edit(LIVE, "id = 'live'" to "id = 'one'"), problem = "$ONE: the name in downloads one is that of live001 too")
        named(edit(LIVE, "name = 'Neutral Live'" to "name = 'Neutral One'"), problem = "$ONE: the name Neutral One is that of live001 too")
        named(edit(LIVE, "name = 'Neutral Live'" to "name = 'Neutral Other'"), problem = "$ONE: the name Neutral Other is that of live001 too")
        // Several models of one build call themselves the same, so the code tells them apart.
        named(edit(LIVE, "[device]" to "[device]\nfamily = 'neutral_family'\nmodels = '{code} ONE002'"), problem = "$ONE: the projector neutral_family ONE002 is that of live001 too")
        assertThat(problems(edit(LIVE, "[device]" to "[device]\nmodels = '{code} ONE002'"))).isEmpty()
        assertThat(problems(edit(LIVE, "[device]" to "[device]\nfamily = 'one001'"))).containsExactly("$ONE: one001 is what the stock of another model calls itself")
    }

    @Test fun `the names of its codes`() {
        for ((wrong, problem) in listOf("TWO001:Neutral" to "TWO001 is no code of this model", "ONE002 Neutral" to "\"ONE002 Neutral\" is no code and name", "ONE002:" to "\"ONE002:\" is no code and name"))
            for (key in listOf("model_names = 'ONE002:Neutral Other'", "model_products = 'ONE002:Product_other'")) named(edit(ONE, key to "${key.substringBefore(" =")} = '$wrong'"), problem = "$ONE: [device] ${key.substringBefore(" =")} $problem")
    }

    @Test fun `the names that folders had before`() {
        fun former(text: String) = problems(Models.FORMER to text)
        assertThat(former("old\tgone001\n")).containsExactly("${Models.FORMER}: old stands for gone001, which is no model")
        assertThat(former("live001\tone001\n")).containsExactly("${Models.FORMER}: live001 is a former name, and there is a model devices/live001")
        assertThat(former("a\tmid\nmid\tone001\n")).containsExactly("${Models.FORMER}: a stands for mid, which is no model")
        // Without a table that can be read nobody knows which model a name is.
        assertThat(refusal { former("old one001\n") }).isEqualTo("${Models.FORMER}:1: \"old one001\" is no former name, tab and model")
        assertThat(refusal { former("# words\nold\tone001\nold\ttwo001\n") }).isEqualTo("${Models.FORMER}: old is there twice")
    }

    @Test fun `a word that is written twice stays behind when the other one changes`() {
        named(edit(TWO, "brand = 'other'" to "brand = 'other'\nabi = 'arm64'"), problem = "$TWO: [device] abi says what $LINE says")
        named(edit(TWO, "'word.OTADEV' = ''" to "'word.OTADEV' = ''\n'word.TAGP' = 'second'"), problem = "$TWO: [image] word.TAGP says what $LINE says")
        named(edit(LINE, "family = 'neutral_family'" to "family = 'neutral_family'\nvendor = 'v'"), problem = "$LINE: [device] vendor says what $VENDOR says")
        val none = "devices/none001/model.toml" to sound.getValue("devices/none001/model.toml") + "keys_dir = '{keys}/x/none001'\n"
        assertThat(problems(said("keys_dir = '{keys}/x/one001'"), edit(TWO, "channel = 'none'" to "channel = 'none'\nkeys_dir = '{keys}/x/two001'"), none))
            .containsExactly("vendors/v/lines/near: every model of it says [device] keys_dir with the same text, so the family says it", "vendors/v/hal-tables/bare: every model of it says [device] keys_dir with the same text, so the family says it")
    }
}
