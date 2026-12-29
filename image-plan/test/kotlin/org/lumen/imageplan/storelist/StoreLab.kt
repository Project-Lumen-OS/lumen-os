// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.storelist

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import org.lumen.imageplan.approval.CoreTable
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.approval.StoreTable
import org.lumen.imageplan.digest
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.number
import org.lumen.imageplan.storelist.StoreList.Companion.models
import org.lumen.imageplan.text

/** The two lists as they were live on 29 December 2026, serial 106 and 13, and what the first press of the button makes of them: Cooling fan 1.0 and Lumen Core 0.6 for the X50 and the TITAN. For the tests of the signer and of the release too. */
internal class StoreLab(private val checkout: Path) {
    private val folder = checkout.resolve("image-plan/test/fixtures/store")
    private fun bytes(name: String) = GZIPInputStream(Files.newInputStream(folder.resolve("$name.gz"))).use { it.readAllBytes() }
    private fun signature(name: String): ByteArray = Files.readAllBytes(folder.resolve("$name.signature"))
    val live: StoreSet by lazy { StoreSet(StoreList(bytes("v3.json")), StoreList(bytes("v4.json")), signature("v3.json") to signature("v4.json")) }
    /** Which key has signed the Lumen Core of a model, as the list says. */
    val keys: (String) -> String? = { model -> StoreList.builds(live.v4.entries["core-host"]).firstOrNull { model in it.models() }?.text("signer") }

    /** A press for the entries of [TABLE], with the recipes of the checkout. */
    fun press(words: String = "fan core", vararg models: String = MODELS, back: Boolean = false): StorePress = StorePress.of(words.split(' ').filter { it.isNotEmpty() }, models.toList(), back,
        { if (it == StoreTable.FILE) TABLE else if (it == CoreTable.FILE) Files.readString(checkout.resolve(it)) else null }) { commit, file -> ENTRY.takeIf { commit == COMMIT && file == "apps/modules/fan/store/entry.json" } }

    fun fan(models: List<String> = MODELS.toList(), os: String = "1.0.10-beta37", code: Long = 1): JsonObject = jsonObject("version_code" to code, "version_name" to "1.0", "url" to "${StoreChange.PLACE}/apk/fan/fan-$code.apk", "sha256" to digest("fan"), "size" to 3, "signer" to MODULE, "models" to models,
        "min_os" to os, "min_os_code" to 1_001_037, "min_core" to 17, "rows" to "row\tgeneral\tfan\ttoggle\tfan\n", "changes" to texts("First version."))
    fun entry(vararg builds: JsonObject = arrayOf(fan())): JsonObject = jsonObject("id" to "fan", "package" to "org.lumen.module.fan", "kind" to "module", "level" to "optional", "preinstalled" to false, "developer" to "Lumen", "category" to "system", "icon" to "sensors",
        "summary" to texts("Sets the fan."), "name" to texts("Cooling fan"), "builds" to builds.toList())
    fun core(model: String, code: Long = 6): JsonObject = StoreList.builds(live.v4.entries["core-host"]).first { model in it.models() }.deepCopy().apply {
        for ((key, value) in listOf("version_name" to "0.$code", "url" to "${StoreChange.PLACE}/apk/core-host/core-host-$code-$model.apk", "sha256" to digest("core of $model"), "min_os" to "1.0.10-beta37")) addProperty(key, value)
        for ((key, value) in listOf("version_code" to code, "size" to 5L, "min_os_code" to if (model.startsWith("h")) 1_001_028L else 1_001_037L, "core_api" to 17L)) addProperty(key, value)
        add("changes", texts("The fan."))
    }

    /** The lists of this press, before somebody spoils them with [edit]. v3 stays as it is: no image that reads it can have either of them. */
    fun next(serial: Long = 110, edit: (JsonObject) -> Unit = {}): StoreSet = StoreSet(live.v3, list(live.v4, serial) { said ->
        val entries = said.getAsJsonArray("modules")
        val all = entries.toList().map { it.asJsonObject }
        while (entries.size() > 0) entries.remove(0)
        for (one in all) {
            if (one.text("id") == "netapi") entries.add(entry())
            if (one.text("id") == "core-host") JsonArray().let { new -> MODELS.forEach { new.add(core(it)) }; one.getAsJsonArray("builds").forEach(new::add); one.add("builds", new) }
            entries.add(one)
        }
        edit(said)
    }, live.signatures)

    /** [set] as if other keys had signed it: [module] what this press brings of the modules, and [platform] the Lumen Core of these models. For a test whose keys live as long as it does. */
    fun by(set: StoreSet, module: String, platform: Map<String, String>): StoreSet = StoreSet(set.v3, list(set.v4, set.serial) { said ->
        said.getAsJsonArray("modules").map { it.asJsonObject }.firstOrNull { it.text("id") == "fan" }?.let { fan -> StoreList.builds(fan).forEach { it.addProperty("signer", module) } }
        for (build in StoreList.builds(said.entry("core-host"))) build.models().singleOrNull()?.let(platform::get)?.let { build.addProperty("signer", it) }
    }, set.signatures)

    /** [of] with another serial and whatever [edit] does to it. */
    fun list(of: StoreList, serial: Long, edit: (JsonObject) -> Unit = {}): StoreList = StoreList(StoreList.write(of.said.deepCopy().also { it.addProperty("serial", serial); edit(it) }).encodeToByteArray())

    companion object {
        val MODELS = arrayOf("g0100", "g0111", "h0061", "h0062", "h0063")
        /** The certificate of the modules. */
        const val MODULE = "69314f6e631a3746f160b9c38f9dd975e640e0396571b0e9616f78ef2370cecc"
        const val COMMIT = "1234567890123456789012345678901234567890"
        const val TABLE = "modules = \"$COMMIT\"\n[fan]\nkind = \"module\"\npackage = \"org.lumen.module.fan\"\n[core]\nkind = \"core\"\npackage = \"org.lumen.projector\"\nrecipes = [\"core\", \"g0130\"]\n[core-host]\nkind = \"core\"\npackage = \"org.lumen.x50.projector\"\nrecipes = [\"host\"]\n"
        val ENTRY = """{"models": ["g0100", "g0111", "h0061", "h0062", "h0063"]}"""
        fun texts(en: String, ru: String = "Текст.") = jsonObject("en" to en, "ru" to ru)
        /** The entry [id] of a list as Gson has it, so that a test can change it in its place. */
        fun JsonObject.entry(id: String): JsonObject = getAsJsonArray("modules").map { it.asJsonObject }.first { it.text("id") == id }
        fun JsonObject.build(id: String, model: String): JsonObject = StoreList.builds(entry(id)).filter { model in it.models() }.maxBy { it.number("version_code") }
    }
}
