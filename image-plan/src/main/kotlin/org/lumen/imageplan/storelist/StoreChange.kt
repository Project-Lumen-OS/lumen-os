// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.storelist

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import org.lumen.imageplan.approval.StoreItem
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.storelist.StoreList.Companion.builds
import org.lumen.imageplan.storelist.StoreList.Companion.models
import org.lumen.imageplan.table
import org.lumen.imageplan.text
import org.lumen.imageplan.textOrNull
import org.lumen.imageplan.texts

/** An image that is out: the [level] of the Lumen Core that it has itself. A row of the table of storeImages. */
internal class StoreSeen(val model: String, val code: Long, val level: Long)

/**
 * Whether the lists [after] are the lists [before] with what [press] names and with nothing else. The stage that publishes asks it, and the computer with the keys asks it again with lists that it has fetched itself, so
 * whoever makes the lists can lose no entry and change none that nobody has named.
 *
 * [keys] gives the certificate that signs the Lumen Core of a model, [module] is the one of the modules. [older] are the signed lists from which a step back may take an entry. [images] are those that are out, if the
 * asker knows them. The packages of a draft are not [sealed] yet: their digests are those of the unsigned files.
 */
internal class StoreChange(private val before: StoreSet, private val after: StoreSet, private val press: StorePress, private val module: String, private val keys: (String) -> String?,
                           private val older: () -> Sequence<StoreSet> = { emptySequence() }, private val images: List<StoreSeen>? = null, private val sealed: Boolean = true) {
    private val wrong = mutableListOf<String>()
    private fun ask(good: Boolean, why: () -> String) { if (!good) wrong += why() }

    /** What is not as it has to be, nothing if the lists may be signed. */
    fun problems(): List<String> {
        wrong.clear()
        list("v3", before.v3, after.v3) { it.v3 }
        list("v4", before.v4, after.v4) { it.v4 }
        ask(after.v4.serial > before.v4.serial) { "v4 has the serial ${after.v4.serial}, and ${before.v4.serial} is out" }
        ask(after.v4.serial > after.v3.serial) { "the serial of v4, ${after.v4.serial}, is not above the one of v3, ${after.v3.serial}" }
        addresses()
        if (images != null) needs(images)
        return wrong.distinct()
    }

    private fun list(name: String, before: StoreList, after: StoreList, of: (StoreSet) -> StoreList) {
        if (before.bytes.contentEquals(after.bytes)) return
        fun top(list: StoreList) = list.said.entrySet().filter { it.key != "modules" && it.key != "serial" }.map { it.key to it.value }
        ask(StoreList.write(after.said).encodeToByteArray().contentEquals(after.bytes)) { "$name is not written as the lists before it" }
        ask(after.said.keySet().toList() == before.said.keySet().toList() && top(before) == top(after)) { "$name has another head" }
        ask(after.serial > before.serial) { "$name has another content and the serial ${after.serial}, and ${before.serial} is out" }
        ask(after.serial <= before.serial + STEP) { "$name has the serial ${after.serial}, more than $STEP above ${before.serial}" }
        val (was, now) = before.entries.keys.toList() to after.entries.keys.toList()
        ask(was.filter(now::contains) == now.filter(was::contains)) { "the entries of $name stand in another order" }
        for (id in was + (now - was.toSet())) {
            val (old, new) = before.entries[id] to after.entries[id]
            val offer = press.offers.singleOrNull { it.item.id == id }
            when {
                offer == null -> ask(old != null && new != null && old.line() == new.line()) { "$name: nobody has named $id, and it is ${if (old == null) "new" else if (new == null) "gone" else "another one"}" }
                new == null -> (builds(old).flatMap { it.models() }.toSet() - offer.models).let { others -> ask(press.back && others.isEmpty()) { "$name: $id is gone${if (press.back) " for ${others.joinToString(" ")} too" else ""}" } }
                else -> entry("$name: $id", offer, old, new) { set -> of(set).entries[id] }
            }
        }
        if (name == "v3") for ((id, entry) in after.entries) if (entry["kind"].textOrNull() == StoreItem.CORE) ask(builds(entry).toSet() == builds(before.entries[id]).toSet() || press.back) { "v3: $id is new there, and the first Store installs a Lumen Core without asking" }
    }

    /** A build without the models that have it. */
    private fun bare(build: JsonObject) = build.deepCopy().apply { remove("models") }.line()
    private fun of(entry: JsonObject?, model: String): List<JsonObject> = builds(entry).filter { model in it.models() }
    private fun view(entry: JsonObject?, model: String): Set<String> = of(entry, model).map(::bare).toSet()

    private fun entry(at: String, offer: StorePress.Offer, old: JsonObject?, new: JsonObject, there: (StoreSet) -> JsonObject?) {
        val item = offer.item
        ask(new["package"].textOrNull() == item.pkg && new["kind"].textOrNull() == item.kind) { "$at is ${new["kind"].textOrNull()} ${new["package"].textOrNull()}, and it has to be the ${item.kind} ${item.pkg}" }
        if (!item.core) ask(new.keySet() == HEAD) { "$at has other keys than an entry: ${(new.keySet() + HEAD - new.keySet().intersect(HEAD)).joinToString(" ")}" }
        for (key in listOf("name", "summary")) texts("$at $key", new[key])
        if (old != null && item.core) ask(old.deepCopy().apply { remove("builds") } == new.deepCopy().apply { remove("builds") }) { "$at has another head" }
        for (model in (builds(old) + builds(new)).flatMap { it.models() }.distinct()) {
            val (was, now) = view(old, model) to view(new, model)
            if (model !in offer.models) { ask(was == now) { "$at: nobody has named $model, and its builds are other ones" }; continue }
            if (press.back) { ask(now == was || older().any { view(there(it), model) == now }) { "$at: no signed list has had these builds for $model" }; continue }
            ask(was.isEmpty() || now.isNotEmpty()) { "$at: $model loses its last build" }
            val fresh = of(new, model).filter { bare(it) !in was }
            ask(fresh.size <= 1) { "$at: $model gets ${fresh.size} new builds" }
            for (build in fresh) fresh("$at for $model", item, model, build, of(old, model))
        }
    }

    /** One build that no list has had yet. */
    private fun fresh(at: String, item: StoreItem, model: String, build: JsonObject, old: List<JsonObject>) = try {
        val (code, sha) = build.number("version_code") to build.text("sha256")
        ask(build.keySet() == (if (item.core) CORE else MODULE) + setOf("art").filter(build::has)) { "$at has other keys than a build: ${build.keySet().joinToString(" ")}" }
        ask(old.all { it.number("version_code") < code }) { "$at has the version $code, and ${old.maxOf { it.number("version_code") }} is out" }
        ask(build.text("url") == "$PLACE/apk/${item.id}/${StoreList.apk(item.id, code, model.takeIf { item.core })}") { "$at has the address ${build.text("url")}" }
        ask(sha256.matches(sha) && build.number("size") > 0) { "$at has no digest with a size" }
        ask(version.matches(build.text("version_name")) && version.matches(build.text("min_os")) && build.number("min_os_code") > 0) { "$at names no version" }
        val key = if (item.core) keys(model) else module
        ask(key != null && build.text("signer") == key && (!item.core || old.all { it.text("signer") == key })) { "$at has the signer ${build.text("signer")}, and it has to be ${key ?: "one that is known"}" }
        if (item.core) ask(build.models() == listOf(model) && build.number("core_api") > 0 && build.texts("permissions").isNotEmpty()) { "$at is no Lumen Core of one model with its level and permissions" }
        else ask(build.number("min_core") > 0 && build.text("rows").isNotEmpty()) { "$at has no level of Lumen Core or no rows" }
        texts("$at changes", build["changes"])
        if (build.has("art")) build.table("art").let { art -> ask(art.keySet() == ART && picture(item.id).matches(art.text("url")) && sha256.matches(art.text("sha256")) && art.number("size") > 0) { "$at has a picture that is none" } }
        Unit
    } catch (refused: IllegalArgumentException) { wrong += "$at: ${refused.message}" }

    /** The Store refuses the whole list for one text of more than [MOST] signs, as UTF-16 counts them. */
    private fun texts(at: String, said: JsonElement?) {
        val all = (said as? JsonObject)?.asMap().orEmpty().mapValues { it.value.textOrNull() }
        ask("en" in all && "ru" in all) { "$at has not both languages" }
        for ((language, text) in all) {
            ask(text != null && text.isNotBlank() && text.length <= MOST) { "$at in $language has ${text?.length ?: 0} signs, and the Store takes 1 to $MOST" }
            ask(text.orEmpty().none { it in "\u2013\u2014" }) { "$at in $language has a long dash" }
        }
    }

    /** One address has one file, in both lists and in those of before. */
    private fun addresses() {
        if (!sealed) return
        listOf(before.v3, before.v4, after.v3, after.v4).flatMap { list -> list.entries.values.flatMap(::builds) }.flatMap { build -> listOfNotNull(build, build["art"] as? JsonObject) }
            .groupBy({ it["url"].textOrNull() }) { it["sha256"].textOrNull() to it["size"] }.filterValues { it.toSet().size > 1 }.keys.forEach { wrong += "$it has two different files" }
    }

    /** Nobody may see a module whose Lumen Core he can get nowhere any more. */
    private fun needs(images: List<StoreSeen>) {
        val cores = after.v4.entries.values.filter { it["kind"].textOrNull() == StoreItem.CORE }.flatMap(::builds)
        for ((id, entry) in after.v4.entries) for (build in builds(entry)) {
            val need = (build["min_core"] as? JsonPrimitive)?.asLong ?: continue
            val lost = build.models().filter { model ->
                val own = images.filter { it.model == model && it.code >= build.number("min_os_code") }
                model in press.models && own.isNotEmpty() && own.none { it.level >= need } && cores.none { core -> model in core.models() && core.number("core_api") >= need && own.any { it.code >= core.number("min_os_code") } }
            }
            ask(lost.isEmpty()) { "v4: $id needs Lumen Core $need, and ${lost.joinToString(" ")} can get none. ${if (press.back) "Take $id back too" else "Bring core too"}" }
        }
    }

    companion object {
        const val MOST = 400
        /** A Store keeps the highest serial that it has seen and refuses every lower one for good. So one list with a very high one would be the last that any projector takes. */
        const val STEP = 1000
        /** Below it every file of the Store has its address. */
        const val PLACE = "${StoreSets.SERVER}/v3"
        private val HEAD = setOf("id", "package", "kind", "level", "preinstalled", "developer", "category", "icon", "name", "summary", "builds")
        private val FILE = setOf("version_code", "version_name", "url", "sha256", "size", "signer", "models", "min_os", "min_os_code", "changes")
        private val CORE = FILE + setOf("core_api", "permissions")
        private val MODULE = FILE + setOf("min_core", "rows")
        private val ART = setOf("url", "sha256", "size")
        private val sha256 = Regex("[0-9a-f]{64}")
        private val version = Regex("[0-9][0-9A-Za-z.+_-]{0,39}")
        private fun picture(id: String) = Regex("${Regex.escape(PLACE)}/art/$id-[1-9][0-9]*\\.png")
    }
}
