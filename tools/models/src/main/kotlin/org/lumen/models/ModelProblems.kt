// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/** What is wrong with the descriptions of [models], one line for each fault. [read] gives a file of the checkout. */
internal class ModelProblems(private val models: Models, private val read: (String) -> String?) {
    private val all = models.all

    fun all(): List<String> = (all.flatMap { model -> listOf(::identity, ::keys, ::words, ::hardware, ::updates, ::decisions).flatMap { ask -> asked { ask(model) } } } + families() + twice() + formerNames() + asked(::copies)).distinct()

    /** The faults that [ask] finds, or the one that ends it. Everything else about the models is still looked at. */
    private fun asked(ask: () -> List<String>): List<String> = try { ask() } catch (wrong: IllegalArgumentException) { listOf(checkNotNull(wrong.message)) }
    private fun Model.wrong(key: String, what: String) = "${origin(Model.DEVICE, key) ?: own.file}: [${Model.DEVICE}] $key $what"

    private fun identity(model: Model): List<String> = Model.facts.filter { model.own[Model.FACTS, it].isNullOrEmpty() }.map { "${model.own.file}: [${Model.FACTS}] has no $it" } +
        (if (model.id == model.codes.first().lowercase()) emptyList() else listOf("${model.own.file}: the folder of a model has the name of its first code in small letters")) +
        (if (model.codes.first() == model.own[Model.FACTS, "code"]) emptyList() else listOf("${model.own.file}: [${Model.FACTS}] code is the first one of [${Model.DEVICE}] models")) +
        (if (Regex("[a-z0-9_]+").matches(model.deviceName)) emptyList() else listOf(model.wrong("family", "has small letters, digits and _, not ${model.deviceName}")))

    private fun keys(model: Model): List<String> {
        val known = DeviceKey.entries.associateBy { it.key }
        return (model.keys(Model.DEVICE) - known.keys).map { model.wrong(it, "is no key, see DeviceKey.kt") } +
            known.values.filter { it.required && model[Model.DEVICE, it.key] == null }.map { "${model.own.file}: neither this file nor a family of it has [${Model.DEVICE}] ${it.key}" } +
            model.table(Model.DEVICE).filter { (key, said) -> key in known && !DeviceKey.text.matches(if (key == DeviceKey.KEYS_DIR.key) said.removePrefix("{keys}") else said) }
                .map { (key, said) -> model.wrong(key, "has a character that no value has: $said") }
    }

    /** Every word that stands for one of a few things, asked once. */
    private fun words(model: Model): List<String> = listOf<(Model) -> Any?>(Model::abi, Model::fileSystem, Model::slots, Model::transport, Model::flow, Model::engine, Model::keys, Model::hal, { it.codes.map(it::nameOf) }, { it.codes.map(it::product) })
        .flatMap { ask -> asked { ask(model); emptyList() } }

    private fun hardware(model: Model): List<String> {
        val vendor = "vendors/${model.vendor}/vendor.conf"
        val adapter = model.device("hal_family")
        val families = read(vendor)?.lines()?.firstOrNull { it.startsWith("families=") }?.let { words(it.substringAfter('=')) }
        return listOfNotNull(if (families == null) model.wrong("vendor", "is ${model.vendor}, and there is no $vendor with its families") else if (adapter !in families) model.wrong("hal_family", "is one of the families in $vendor, not $adapter") else null)
    }

    private fun updates(model: Model): List<String> {
        val (engine, id) = model.engine to model.installerId
        if (!Regex("[a-z0-9]+").matches(id)) model.refuse(Model.DEVICE, "installer_id", "has small letters and digits, not $id")
        if (model.flow == InstallFlow.LIVE_INSTALL && model.slots == Slots.SINGLE && model[Model.INSTALLER, "layout"] != Slots.SINGLE.word) model.refuse(Model.DEVICE, "install_flow", "is ${model.flow.word}, which needs a second half or [${Model.INSTALLER}] layout = '${Slots.SINGLE.word}', and slots is ${model.slots.word}")
        val named = model[Model.OTA, "wire_id"]
        if (named != null && engine == OtaEngine.NONE) model.refuse(Model.OTA, "wire_id", "is $named, and [${Model.DEVICE}] ota_engine is ${engine.word}")
        if (engine == OtaEngine.TWO_AREAS && model.slots != Slots.SINGLE) model.refuse(Model.DEVICE, "ota_engine", "is ${engine.word}, which is for a projector with one half, and slots is ${model.slots.word}")
        if (engine == OtaEngine.TWO_AREAS && !Regex("[a-z0-9_]{1,32}").matches(model.need(Model.OTA, "spare"))) model.refuse(Model.OTA, "spare", "is the name of the partition beside super that a system can lie on")
        if (named != null && named != id) model.refuse(Model.OTA, "wire_id", "is $named, and [${Model.DEVICE}] installer_id is $id. A projector has one name in downloads and updates")
        if (named == null && model.table(Model.OTA).isNotEmpty()) throw ModelRefused(model.own.file, "[${Model.OTA}] has no wire_id")
        return emptyList()
    }

    /** Whoever may install has to start Lumen OS Live first, so what `install` opens stands in `starts` too. The other way round nothing follows. */
    private fun decisions(model: Model): List<String> = if (!model.own.has(Release.TABLE)) emptyList() else model.release.let { said ->
        said.install.filter { line -> line.verdict != Verdict.REFUSE && said.starts.none { it.code == line.code && it.stock == line.stock } }.map { "${model.own.file}: [${Release.TABLE}] ${Release.INSTALL}: ${it.code} ${it.stock} is open, and starts has no line for it" }
    }

    private fun families(): List<String> = all.flatMap { it.families }.filter { it.has(Model.FACTS) }.map { "${it.file}: [${Model.FACTS}] in a family. It says who one model is" }

    /** What only one model may have, and the name of a projector that is another one for somebody. */
    private fun twice(): List<String> {
        fun once(what: String, of: (Model) -> List<String>): List<String> = all.flatMap { model -> (try { of(model) } catch (_: ModelRefused) { emptyList() }).distinct().map { it to model } }
            .groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }.map { (said, owners) -> "${owners[1].own.file}: $what $said is that of ${owners[0].id} too" }
        return once("the name in downloads") { listOf(it.installerId) } + once("the name") { model -> model.codes.map(model::editionName) + model.name } + once("the projector") { model -> model.codes.map { "${model.deviceName} $it" } } +
            all.filter { model -> model.deviceName != model.id && all.any { it.deviceName == model.id } }.map { "${it.own.file}: ${it.id} is what the stock of another model calls itself" }
    }

    private fun formerNames(): List<String> = asked { models.formerNames.flatMap { (former, id) ->
        listOfNotNull("${Models.FORMER}: $former stands for $id, which is no model".takeIf { !models.isModel(id) }, "${Models.FORMER}: $former is a former name, and there is a model devices/$former".takeIf { models.isModel(former) })
    } }

    /** Words that are written twice: a folder says what a wider one says already, or all models of a family say the same. A copy stays behind when the other one changes. */
    private fun copies(): List<String> {
        val repeated = all.flatMap { model -> Model.inherited.flatMap { table ->
            val about = model.about(table)
            about.withIndex().flatMap { (at, folder) -> folder.keys(table).mapNotNull { key ->
                val wider = about.drop(at + 1).firstOrNull { key in it.keys(table) } ?: return@mapNotNull null
                // The folder of the model can say with a text of its own what the family says with a name in braces.
                val same = if (at == 0) model.said(folder, table, key) == model.said(wider, table, key) else folder[table, key] == wider[table, key]
                "${folder.file}: [$table] $key says what ${wider.file} says".takeIf { same }
            } }
        } }
        val shared = all.flatMap { model -> model.families.map { it to model } }.groupBy({ it.first.path }, { it.second }).filterValues { it.size > 1 }.flatMap { (family, members) -> Model.inherited.flatMap { table ->
            members.map { it.own.keys(table).toSet() }.reduce(Set<String>::intersect).filter { key -> members.map { it.own[table, key]?.replace(it.id, "{codename}") }.distinct().size == 1 }
                .map { key -> "$family: every model of it says [$table] $key with the same text, so the family says it" }
        } }
        return repeated + shared
    }
}
