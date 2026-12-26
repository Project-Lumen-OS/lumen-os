// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.remotes

import org.lumen.generate.Refused
import org.lumen.generate.Tree
import org.lumen.models.Table

enum class Kind { BLE_REMOTE, BLE_MUSIC, USB_DONGLE, IR, KEYPAD, GENERIC }

/** One input device. [vendor] and [product] are its HID numbers, [combo] the keys that start pairing, [art] its picture, [layout]: every image has a key layout for it. */
class Remote(val id: String, val kind: Kind, val names: List<String>, val vendor: Int?, val product: Int?, val combo: String, val voice: Boolean, val battery: Boolean, val art: String, val layout: Boolean)

/** A remote whose firmware string has one of [parts] in it has the picture [token] of its focus key, null: Lumen has none. */
class FocusPicture(val parts: List<String>, val token: String?)

/** An Android key, [name] without KEYCODE_. */
class Key(val name: String, val code: Int)

/** The name of a text of lumen-remote, and the number that stands in it, 0 for none. */
data class Caption(val text: String, val number: Int)

/** What a key does while the user has given it no app. */
enum class Unbound { HOST, ALL_APPS, PICK, SIGNAL }

/** A key that a user may give an app. */
class Offer(val key: Key, val ofRemote: Boolean, val unbound: Unbound, val name: Caption) {
    /** Everything but the key: it has to be the same in every row with this key. */
    val meaning get() = Triple(ofRemote, unbound, name)
}

/** What a key can do beside opening an app: it presses [key] or sends [intent]. */
class Action(val id: String, val key: Key?, val intent: String?, val feature: String?, val name: Caption, val hdmi: Int, val icon: String)

/** The tables of vendors/xgimi/remotes that become Java. The head of each one explains its columns. */
class RemoteTables(tree: Tree) {
    val remotes: List<Remote> = tree.table("$PLACE/remotes.tsv", "id", "kind", "names", "vid_pid", "input", "combo", "voice", "battery", "art", "stock", "lumen_kl", "evidence").once("id") { row ->
        val (vendor, product) = row.said("vid_pid")?.let { word -> hid.matchEntire(word)?.destructured?.let { (vendor, product) -> vendor.toInt(16) to product.toInt(16) } ?: row.refuse("$word is no pair of HID numbers") } ?: (null to null)
        if (row["lumen_kl"] !in setOf("0", "1")) row.refuse("lumen_kl is 0 or 1")
        Remote(row["id"], row.word("kind"), row.said("names")?.split('|').orEmpty(), vendor, product, row.said("combo").orEmpty(), row.said("voice") != null, row.said("battery") != null, row.said("art").orEmpty(), row["lumen_kl"] == "1")
    }

    /** In the order in which they are looked through. The last row stands for every other remote and has no picture, so it needs no entry. */
    val focus: List<FocusPicture> = tree.table("$PLACE/focus_guide.tsv", "match", "token", "stock_picture", "stock_text", "key").let { rows ->
        val rest = rows.lastOrNull()?.takeIf { it["match"] == "*" && it.said("token") == null } ?: throw Refused("$PLACE/focus_guide.tsv: the last row is * without a picture")
        (rows - rest).map { row ->
            val parts = row["match"].split('|')
            if (parts.any { it.isEmpty() || it == "*" }) row.refuse("${row["match"]} is no list of parts")
            FocusPicture(parts, row.said("token"))
        }
    }

    /** The keys that nobody can give an app. */
    val fixed: List<Key> = tree.table("$PLACE/fixed_keys.tsv", "keycode", "group", "why").once("keycode") { row ->
        if (row["group"] !in groups) row.refuse("unknown group ${row["group"]}")
        row.key() ?: row.refuse("a key is needed")
    }

    /** The keys that a user can give an app, each one once, by their numbers. */
    val offered: List<Offer> = tree.table("$PLACE/keys.tsv", "remote", "scancode", "stock_label", "stock_action", "keycode", "bind", "unbound", "name", "note").let { rows ->
        val seen = HashSet<Pair<String, String>>()
        val offers = sortedMapOf<Int, Offer>()
        for (row in rows) {
            val ofRemote = row["remote"] != KEYBOARD
            if (ofRemote && remotes.none { it.id == row["remote"] }) row.refuse("remotes.tsv has no ${row["remote"]}")
            if (ofRemote == (row.said("scancode") == null)) row.refuse("a key of a remote has a scancode, one of a keyboard has none")
            row.said("scancode")?.let { it.toIntOrNull() ?: row.refuse("$it is no scancode") }
            if (!seen.add(row["remote"] to (row.said("scancode") ?: row["keycode"]))) row.refuse("this key of ${row["remote"]} is there twice")
            val key = row.key()
            when (row["bind"]) {
                "no" -> if (row.said("unbound") != null || row.said("name") != null) row.refuse("a key that no app can have has neither unbound nor name")
                "app" -> {
                    if (key == null) row.refuse("a key that Lumen does not map cannot have an app")
                    if (fixed.any { it.code == key.code }) row.refuse("${key.name} is a fixed key (fixed_keys.tsv)")
                    val offer = Offer(key, ofRemote, row.word("unbound"), row.caption())
                    if (offers.getOrPut(key.code) { offer }.meaning != offer.meaning) row.refuse("${key.name} means something else in another row")
                }
                else -> row.refuse("bind is app or no")
            }
        }
        offers.values.toList()
    }

    val actions: List<Action> = tree.table("$PLACE/key_actions.tsv", "id", "keycode", "intent", "feature", "name", "hdmi", "icon", "stock", "note").once("id") { row ->
        val (key, intent) = row.key() to row.said("intent")
        if ((key == null) == (intent == null)) row.refuse("an action presses a key or sends an intent, exactly one of them")
        if (intent != null && !ownIntent.matches(intent)) row.refuse("$intent is no org.lumen.<app>.action.<NAME>")
        if (offered.any { it.key.code == key?.code }) row.refuse("${key?.name} is a key that a user may give an app: pressing it could loop")
        for (column in listOf("id", "icon")) if (!word.matches(row[column])) row.refuse("\"${row[column]}\" is no $column")
        row.said("feature")?.let { if (!featureId.matches(it)) row.refuse("$it is no row of a menu") }
        Action(row["id"], key, intent, row.said("feature"), row.caption(), row["hdmi"].toUIntOrNull()?.toInt() ?: row.refuse("hdmi is the number of inputs that it needs"), row["icon"])
    }

    /** What [read] makes of each row, no two with the same word in [column]. */
    private fun <T> List<Table.Row>.once(column: String, read: (Table.Row) -> T): List<T> = HashSet<String>().let { seen -> map { row -> if (!seen.add(row[column])) row.refuse("${row[column]} is there twice"); read(row) } }

    private fun Table.Row.key(): Key? = said("keycode")?.let { name -> Key(name, KeyCodes.of[name] ?: refuse("unknown key code $name (add it to KeyCodes.kt)")) }

    private inline fun <reified T : Enum<T>> Table.Row.word(column: String): T = enumValues<T>().firstOrNull { it.name.lowercase() == this[column] } ?: refuse("$column is ${enumValues<T>().joinToString(", ") { it.name.lowercase() }}, not ${this[column]}")

    /** app_3 is the text `app` with a 3, and f the F key with the number of its key code. */
    private fun Table.Row.caption(): Caption {
        val name = said("name") ?: refuse("a name is needed")
        if (name == "f") return Caption(name, this["keycode"].drop(1).toIntOrNull() ?: refuse("${this["keycode"]} is no F key"))
        return numbered.matchEntire(name)?.destructured?.let { (text, number) -> Caption(text, number.toInt()) } ?: Caption(name, 0)
    }

    private companion object {
        const val PLACE = "vendors/xgimi/remotes"
        const val KEYBOARD = "keyboard"
        val groups = setOf("control", "gear", "mic", "focus", "power", "volume")
        val hid = Regex("([0-9a-fA-F]+):([0-9a-fA-F]+)")
        val numbered = Regex("(.+)_(\\d+)")
        val ownIntent = Regex("org\\.lumen\\.[a-z0-9_.]+\\.action\\.[A-Z0-9_]+")
        val featureId = Regex("[a-z0-9_]+(\\.[a-z0-9_]+)*")
        val word = Regex("[A-Za-z0-9][A-Za-z0-9_]*")
    }
}
