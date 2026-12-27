// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import org.lumen.models.Hal
import org.lumen.models.HalTable
import org.lumen.models.Table

/**
 * The class with every call that an adapter can send to the service of its vendor. It is made of the list `calls.tsv` beside the sources of the adapter, and the transport takes nothing else, so nothing
 * that has no line there can be sent. No line of a HIDL adapter has a number: every library counts the calls in its own way, and the table of the firmware knows them by their names.
 */
internal object HalClasses {
    /** The list of an adapter by the name of any file of its sources. */
    fun list(source: String): String = "${source.substringBefore("/src/")}/$LIST"

    fun isHidl(list: Table): Boolean = "signature" in list.columns

    /** What the arguments of the call [row] may be, in the grammar of org.lumen.hal.ArgSpec, null where the typed method of the client alone decides. */
    fun values(row: Table.Row): String? = when (val said = row["values"]) { "client" -> null; "none" -> "-"; else -> said }

    /** HalCodes of an adapter on HIDL for the firmwares of a model. The calls of a second firmware that counts in another way have constants of their own, `NAME_V1167` for v1.1.67. */
    fun hidl(list: Table, hal: Hal): String {
        val main = hal.firmwares.first()
        val calls = list.rows.map { row -> row to number(row, hal, main) }
        val others = hal.firmwares.drop(1).filter { it.codes != main.codes }.flatMap { other ->
            calls.filter { (row, code) -> code != null && row["service"] != BASE && hal.renumbered(row["service"], main, other) }
                .mapNotNull { (row, _) -> hal.code(row["service"], row["method"], row["signature"], other)?.let { Triple(row, it, other) } }
        }
        val constants = calls.withIndex().joinToString("") { (index, call) ->
            val (row, code) = call
            val head = if (row["service"] == calls.getOrNull(index - 1)?.first?.get("service")) "" else "\n    // ${row["service"]}\n"
            head + constant(row, row["name"], code?.toString() ?: questions[row["method"]].takeIf { row["service"] == BASE })
        } + others.groupBy { (row, _, other) -> row["service"] to other }.entries.joinToString("") { (of, all) ->
            "\n    // ${of.first} on ${of.second.version}\n" + all.joinToString("") { (row, code, other) -> constant(row, "${row["name"]}_V${other.version.filter(Char::isDigit)}", "$code") }
        }
        // What GmpfCodes makes the table of the shared client of: it finds a call by its stock method, so nobody writes that table.
        val lists = calls.filter { (row, code) -> code != null && row["service"] != BASE }.groupBy({ it.first["service"] }, { it.first["name"] }).entries.joinToString("") { (service, names) ->
            "\n    /** The calls of $service that this firmware has. */\n    static final List<HidlCode> ${service.uppercase()} = List.of(" + names.chunked(4).joinToString(",") { "\n            ${it.joinToString()}" } + ");\n"
        }
        // An app for one library compares it with that of its projector before the first call. One for several asks the vendor itself which it has.
        val library = if (hal.firmwares.map { it.answer }.distinct().size > 1) "" else {
            val others = hal.tables.first { main in it.firmwares.values }.firmwares.values.map { it.answer }.distinct() - main.answer
            "\n    /** The SHA-256 of the stock library that the numbers are from, and those of the other firmwares that we have read (StockLibrary). */\n    static final String LIBRARY = \"${main.answer}\";\n" +
                "    static final String[] OTHER_LIBRARIES = {${others.joinToString(",") { "\n            \"$it\"" }}\n    };\n"
        }
        // No name of the firmware here: models of one `projector` share the package, and two of their firmwares can have the same numbers.
        return head(list) + """
            package org.lumen.projector.hal;

            import java.util.List;

            /** Every call that this app can send, by its number on the firmware of its projector. One that the firmware does not have is null, see the column firmwares. */
            final class HalCodes {
                private HalCodes() {}
        """.trimIndent() + "\n$library$constants$lists}\n"
    }

    private fun constant(row: Table.Row, name: String, code: String?): String =
        "    static final HidlCode $name = " + (if (code == null) "null" else "new HidlCode($code, \"${row["method"]}\", ${values(row)?.let { "\"$it\"" } ?: "null"})") + ";\n"

    /** The number of the call [row] on [firmware], null for one that it may lack. */
    private fun number(row: Table.Row, hal: Hal, firmware: HalTable.Firmware): Int? {
        val (service, method, signature) = listOf("service", "method", "signature").map(row::get)
        if (service == BASE) return if (method in questions) null else row.refuse("$method is no question that every HIDL service answers. There is ${questions.keys.joinToString(" ")}")
        val wanted = row.list("firmwares").let { it.isEmpty() || firmware.codes in it }
        val code = hal.code(service, method, signature, firmware)
        if (wanted && code == null) row.refuse("$service of ${firmware.name} has no $method(${signature.takeIf { it != Table.EMPTY }.orEmpty()}). If the projectors can do without it, name in the column firmwares those that have it, " +
            "let the app ask GmpfCodes.has before it sends it, and turn the rows of the menu off that need it")
        return code.takeIf { wanted }
    }

    /** GmpfCall of an adapter on AIDL. [ifaces] is the source of its GmpfIface, the services that it speaks to, and [owner] the package. */
    fun aidl(list: Table, ifaces: String, owner: String): String {
        val services = service.findAll(ifaces).associate { it.groupValues[2] to it.groupValues[1] }
        val constants = list.rows.joinToString(",\n") { row ->
            val iface = row.said("service")?.let { name -> "GmpfIface.${services[name] ?: row.refuse("GmpfIface has no service $name. There is ${services.keys.joinToString(" ")}")}" }
            "    ${row["name"]}($iface, ${row["code"]}, \"${row["method"]}\", ${values(row)?.let { "\"$it\"" }}, ${row.said("firmware")?.let { "GmpfFirmware.$it" }})"
        }
        return head(list) + """
            package $owner;

            import org.lumen.hal.AidlTransport;
            import org.lumen.hal.GmpfFirmware;

            /** Every call that this app can send. */
            public enum GmpfCall implements AidlTransport.Method {
        """.trimIndent() + "\n$constants;\n\n" + """
            /** Null for the two questions that every service answers. */
            final GmpfIface iface;
            public final int code;
            /** The name in the stock. */
            public final String method;
            /** What the arguments may be (org.lumen.hal.ArgSpec), null where the client alone decides. */
            final String args;
            /** The firmwares that have the call, null for one that all have. */
            public final GmpfFirmware firmware;

            GmpfCall(GmpfIface iface, int code, String method, String args, GmpfFirmware firmware) {
                this.iface = iface;
                this.code = code;
                this.method = method;
                this.args = args;
                this.firmware = firmware;
            }

            @Override public AidlTransport.Service iface() { return iface; }
            @Override public int code() { return code; }
            @Override public String method() { return method; }
            @Override public String args() { return args; }
            @Override public GmpfFirmware firmware() { return firmware; }
        """.trimIndent().prependIndent("    ").lines().joinToString("\n") { it.trimEnd() } + "\n}\n"
    }

    private fun head(list: Table) = "// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0\n// Made of ${list.name} by ./gradlew generateHalCodes. Do not edit it: a new call is a new line there.\n"

    const val LIST = "calls.tsv"
    /** The service that every HIDL interface has beside its own calls. */
    const val BASE = "IBase"
    private val questions = mapOf("getHashChain" to "0x0f485348")
    private val service = Regex("(\\w+)\\(\"[\\w.]+\\.I(\\w+)\"\\)")
}
