// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/**
 * What somebody has read of a service of a vendor, the one for light, motors, picture and power: a folder of `vendors/<vendor>/hal-tables`. The same call has another number on another firmware, and a
 * wrong number is another call. So no app writes a number: it names the call, and the number comes out of here.
 *
 * * `codes.tsv` has a line for each call, `service`, `method`, `signature` and what else is known, and behind them a column for each interface with the number of the call there,
 * * `firmwares.tsv` has a line for each stock firmware: the column that is its interface, and the answer that proves it,
 * * `banned.tsv` has the calls that no app may send.
 */
class HalTable(val folder: String, read: (String) -> String?) {
    /** [codes] is its column. [answer] is the hash that the service gives for its interface, or the SHA-256 of the library of one that gives none. */
    class Firmware(val name: String, val codes: String, val answer: String) {
        /** As ro.vendor.build.version.incremental has it. */
        val version: String get() = "v" + name.substringAfterLast("-v")
    }

    /** One line. The same name with other arguments is another call. */
    class Method(private val row: Table.Row) {
        val at: String get() = row.at
        val service: String = row["service"]
        val name: String = row["method"]
        val signature: String = row["signature"]
        /** Its number in the column [codes], null where that interface does not have the call. */
        fun code(codes: String): Int? = row.said(codes)?.let { row.number(codes) }
    }

    private val lines = Table.read("$folder/$FIRMWARES", read("$folder/$FIRMWARES") ?: throw ModelRefused(folder, "no $FIRMWARES"), "firmware", "interface", "answer", "read")
    val firmwares: Map<String, Firmware> = lines.by("firmware").mapValues { (name, row) -> Firmware(name, row["interface"], row["answer"]) }
    private val table = Table.read("$folder/$CODES", read("$folder/$CODES") ?: throw ModelRefused(folder, "no $CODES"))
    val methods: List<Method> = table.rows.map(::Method)
    val banned: Table? = read("$folder/$BANNED")?.let { Table.read("$folder/$BANNED", it) }
    private val numbers = HashMap<String, Map<Pair<String, Int>, Method>>()

    init {
        for (row in lines.rows) if (row["interface"] !in table.columns) row.refuse("$CODES has no column ${row["interface"]}")
    }

    /** The calls of the interface [codes] by their service and number. */
    fun calls(codes: String): Map<Pair<String, Int>, Method> = numbers.getOrPut(codes) {
        val found = HashMap<Pair<String, Int>, Method>()
        for (method in methods) method.code(codes)?.let { code -> found.put(method.service to code, method)?.let { throw TableRefused(method.at, "${method.service} $code of $codes is ${it.name} already, see ${it.at}") } }
        found
    }

    companion object {
        const val CODES = "codes.tsv"
        const val FIRMWARES = "firmwares.tsv"
        const val BANNED = "banned.tsv"
    }
}

/** The service of the vendor on the projectors of one model: its [tables], and the [firmwares] that somebody has read, the main one first. An app sends nothing on any other one. */
class Hal internal constructor(val tables: List<HalTable>, val firmwares: List<HalTable.Firmware>) {
    /** Every table with the interface that it has on [firmware]. A service beside the main one has one interface on all of them. */
    private fun on(firmware: HalTable.Firmware): List<Pair<HalTable, String>> = tables.map { table -> table to (if (firmware in table.firmwares.values) firmware.codes else table.firmwares.values.single().codes) }

    /** What the number [code] of [service] is on [firmware], null for nothing. */
    fun call(service: String, code: Int, firmware: HalTable.Firmware): HalTable.Method? = on(firmware).firstNotNullOfOrNull { (table, codes) -> table.calls(codes)[service to code] }

    /** The number of a call on [firmware], null if that one does not have it. */
    fun code(service: String, method: String, signature: String, firmware: HalTable.Firmware): Int? =
        on(firmware).firstNotNullOfOrNull { (table, codes) -> table.methods.firstOrNull { it.service == service && it.name == method && it.signature == signature }?.code(codes) }

    /** Whether [service] has another number for a call on [other] than on [firmware]. */
    fun renumbered(service: String, firmware: HalTable.Firmware, other: HalTable.Firmware): Boolean = on(firmware).zip(on(other)).any { (one, two) ->
        one.first.methods.any { call -> call.service == service && call.code(one.second).let { it != null && it != (call.code(two.second) ?: it) } }
    }

    companion object {
        /** What [model] says in `hal_tables` and `hal_firmwares`, null for a model whose vendor has no table here. */
        internal fun of(model: Model, table: (String) -> HalTable): Hal? {
            val folders = words(model[Model.DEVICE, TABLES] ?: return null)
            val tables = folders.map(table)
            val named = words(model.device(FIRMWARES))
            val firmwares = named.map { name -> tables.firstNotNullOfOrNull { it.firmwares[name] } ?: model.refuse(Model.DEVICE, FIRMWARES, "has $name, and ${folders.joinToString(" and ")} knows ${tables.flatMap { it.firmwares.keys }.joinToString(" ")}") }
            for (other in tables) if (firmwares.none { it in other.firmwares.values } && other.firmwares.values.map { it.codes }.distinct().size != 1) model.refuse(Model.DEVICE, FIRMWARES, "names no firmware of ${other.folder}, which has more than one interface")
            return Hal(tables, firmwares)
        }

        private const val TABLES = "hal_tables"
        private const val FIRMWARES = "hal_firmwares"
    }
}
