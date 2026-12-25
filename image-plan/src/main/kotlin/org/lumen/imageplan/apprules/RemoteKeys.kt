// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** An XML file of an app. */
internal object Xml {
    const val ANDROID = "http://schemas.android.com/apk/res/android"

    fun read(name: String, text: String): Element = try {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().apply { setErrorHandler(null) }.parse(InputSource(StringReader(text))).documentElement
    } catch (wrong: org.xml.sax.SAXException) { throw RuleRefused("$name: ${wrong.message}") }

    fun Element.children(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
}

/**
 * The keys that Android hands to one app whatever is in front, `res/xml/global_keys.xml` of an overlay of the framework. The reader of Android (GlobalKeyManager) says nothing about
 * a mistake in it: the keys would just be dead. The file stands in the place of the one of Android TV, so its keys have to be in it too.
 */
internal class GlobalKeys(private val name: String, text: String) {
    private val root = Xml.read(name, text)
    private val keys = with(Xml) { root.children() }.filter { it.tagName == "key" }
    /** Each key with the component that gets it. */
    val routes: Map<String, String> = keys.associate { it.getAttribute("keyCode").removePrefix(CODE) to it.getAttribute("component") }

    fun faults(): List<String> {
        val problems = mutableListOf<String>()
        if (root.tagName != "global_keys" || root.getAttribute("version") != "1") problems += "it is no <global_keys version=\"1\">"
        for (key in keys) {
            val (code, component) = key.getAttribute("keyCode") to key.getAttribute("component")
            if (!code.startsWith(CODE) || !name(code)) problems += "\"$code\" is no name of a key"
            if (component.substringBefore('/', "").isEmpty() || component.substringAfter('/', "").isEmpty()) problems += "$code goes to \"$component\", which is no package/.Class"
            if (key.hasAttribute(ASLEEP) && key.getAttribute(ASLEEP) !in setOf("true", "false")) problems += "$code: $ASLEEP is true or false"
            if (code.removePrefix(CODE) in eaten) problems += "Android keeps $code to itself and never asks this list about it"
        }
        problems += keys.groupBy { it.getAttribute("keyCode") }.filterValues { it.size > 1 }.keys.map { "$it is there twice, and Android takes the last one" }
        problems += television.filterKeys { it !in routes }.map { (key, component) -> "$CODE$key is lost, which goes to $component on every Android TV" }
        if (keys.any { it.getAttribute("keyCode") == "${CODE}PAIRING" && it.getAttribute(ASLEEP) != "true" }) problems += "${CODE}PAIRING needs $ASLEEP=\"true\", else no remote can be paired while the screen is off"
        return problems.map { "$name: $it" }
    }

    private fun name(code: String) = code.removePrefix(CODE).let { it.isNotEmpty() && it.all { c -> c in 'A'..'Z' || c in '0'..'9' || c == '_' } }

    companion object {
        const val FILE = "res/xml/global_keys.xml"
        private const val CODE = "KEYCODE_"
        private const val ASLEEP = "dispatchWhenNonInteractive"
        private const val TV = "com.google.android.tv/.receiver.GlobalKeyReceiver"
        private val television = mapOf("DVR" to TV, "GUIDE" to TV, "TV" to TV, "TV_INPUT" to TV, "PAIRING" to "com.android.tv.settings/.GlobalKeyReceiver")

        /** PhoneWindowManager of Android 14 takes these before it looks at the global keys. A key of a remote that a layout calls so does nothing at all. */
        val eaten = setOf("ALL_APPS", "RECENT_APPS", "SCREENSHOT", "KEYBOARD_BACKLIGHT_DOWN", "KEYBOARD_BACKLIGHT_UP", "KEYBOARD_BACKLIGHT_TOGGLE") +
            listOf("PRIMARY", "SECONDARY", "TERTIARY", "TAIL").map { "STYLUS_BUTTON_$it" } + (1..4).flatMap { listOf("FEATURED_APP_$it", "DEMO_APP_$it") } + (1..8).map { "VIDEO_APP_$it" }
    }
}

/**
 * The buttons of the remotes of a vendor on their way: the layout of the remote makes a key of the button, the list of global keys brings the key to the projector app, and the app
 * finds it in its table. `vendors/<vendor>/remotes` has the buttons. One of them that gets lost on the way does nothing, and nobody hears of it.
 */
internal class RemoteKeys(private val vendor: String, private val table: (String) -> Table?) {
    private fun rows(name: String, head: String) = checkNotNull(table("$HOME$vendor/remotes/$name")) { "$name of $vendor" }.rows.filter { it[0] != head }
    private val remotes = rows("remotes.tsv", "id").associate { it[0] to it[3] }
    private val buttons = rows("keys.tsv", "remote").filter { it[4] != "-" }
    private val actions = rows("key_actions.tsv", "id")
    /** The keys of the buttons that a user may give another meaning. */
    private val offered = buttons.filter { it[5] == "app" && it[0] != KEYBOARD }

    /** Each layout has the buttons of the table. */
    fun layouts(): List<String> {
        val problems = buttons.filter { it[0] != KEYBOARD }.mapNotNull { row ->
            val ids = remotes[row[0]] ?: return@mapNotNull "${row.at}: no remote ${row[0]} in remotes.tsv"
            val name = "Vendor_${ids.substringBefore(':')}_Product_${ids.substringAfter(':')}.kl"
            val layout = keys("$HOME$vendor/image/keylayout/$name") ?: return@mapNotNull "${row.at}: the images have no layout $name of ${row[0]}"
            if (layout[row[1]] == row[4]) null else "${row.at}: $name makes ${layout[row[1]] ?: "nothing"} of the button ${row[2]} of ${row[0]}, not ${row[4]}"
        }
        return problems + offered.filter { it[4] in GlobalKeys.eaten }.map { "${it.at}: Android keeps ${it[4]} to itself, so the button ${it[2]} of ${it[0]} would do nothing" }
    }

    /** The list of global keys [name] brings every one of these buttons and actions to the [projector] app, and the battery reports of the remotes in [weak]. */
    fun routes(name: String, keys: GlobalKeys, projector: String, weak: List<String>): List<String> {
        val own = "$projector/.KeyReceiver"
        val lost = offered.map { it[4] }.distinct().filter { keys.routes[it] != own }.map { "$name: the button $it of a remote does not go to $own" }
        val dead = actions.filter { it[1] != "-" && it[1] !in keys.routes }.map { "$name: nobody gets ${it[1]}, so the action ${it[0]} for a button does nothing" } +
            buttons.filter { it[0] != KEYBOARD && it[5] == "no" && it[4] !in keys.routes }.map { "$name: nobody gets ${it[4]}, so the button ${it[2]} of ${it[0]} does nothing" }
        // A remote with weak batteries says so with a button of its own after nearly every other one. The app in front would take it for a key and close its page.
        val reports = weak.flatMap { layout ->
            val key = keys(layout)?.get(low(layout) ?: return@flatMap emptyList())
            if (key != null && keys.routes[key] == own) emptyList() else listOf("$name: the battery report of $layout is ${key ?: "no key"} and does not go to $own, so the app in front gets it")
        }
        return lost + dead + reports
    }

    /** An action that is no key is a word to the projector app. The [manifest] of an app whose [menu] offers it has to know the word. */
    fun intents(tree: String, menu: Set<String>, manifest: String): List<String> = actions.filter { it[2] != "-" && it[3] in menu && "\"${it[2]}\"" !in manifest }.map { "$tree: its menu offers ${it[3]} for a button, and no component of the app knows ${it[2]}" }

    private val layouts = HashMap<String, Map<String, String>?>()
    private fun keys(layout: String): Map<String, String>? = layouts.getOrPut(layout) {
        table(layout)?.rows?.map { it.cells.joinToString(" ").substringBefore('#').trim().split(space) }?.filter { it.size >= 3 && it[0] == "key" }?.associate { it[1] to it[2] }
    }

    companion object {
        const val HOME = "vendors/"
        private const val KEYBOARD = "keyboard"
        private val space = Regex("\\s+")
        /** The scan code of the battery report by the remote. The music controller 000d:3839 has none in its stock layout. */
        private val reports = listOf("000d_Product_3838", "000d_Product_3840", "000d_Product_3841", "000d_Product_3842", "000d_Product_3843", "1d5a_Product_c081").associateWith { "88" } + ("3697_Product_0001" to "81")
        fun low(layout: String): String? = reports[layout.substringAfterLast('/').removePrefix("Vendor_").removeSuffix(".kl")]
    }
}
