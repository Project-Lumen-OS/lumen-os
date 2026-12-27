// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.netapi

import com.google.gson.GsonBuilder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.lumen.kt.Io
import org.lumen.kt.ToolError
import org.lumen.kt.Words

/**
 * kt netapi: a small client of the projector's network control API, for tests by
 * hand and for scripts.
 *
 *   kt netapi HOST[:PORT] info | capabilities | state
 *   kt netapi HOST pair [CODE] [--client NAME]     no CODE: the projector shows its code; with it: prints the token
 *   kt netapi HOST get PATH | delete PATH
 *   kt netapi HOST put PATH JSON | post PATH [JSON]
 *   kt netapi HOST key NAME [click|down|up]
 *
 * PATH is below /v1/ (`picture/mode`, `settings/lamp`). The token is --token TOKEN or the LUMEN_TOKEN variable.
 * Prints the answer's status line and JSON; exit 0 for a 2xx answer, 1 otherwise.
 */
object NetApiClient {
    const val USAGE = "usage: kt netapi HOST[:PORT] (info | capabilities | state | pair [CODE] [--client NAME] | " +
        "get PATH | delete PATH | put PATH JSON | post PATH [JSON] | key NAME [click|down|up]) [--token TOKEN]"
    const val PORT = 8070

    /** One HTTP call the command line asks for. */
    data class Call(val method: String, val url: String, val body: String?, val token: String?)

    /** The call of a command line; the token from --token, else {@code env["LUMEN_TOKEN"]}. */
    fun plan(args: List<String>, env: Map<String, String>): Call {
        val words = Words(USAGE, args, setOf("--token", "--client"))
        val token = words.one("--token") ?: env["LUMEN_TOKEN"]?.takeIf { it.isNotBlank() }
        if (words.rest.size < 2) words.wrong("need HOST and a command")
        val (host, command) = words.rest
        val base = "http://" + (if (host.contains(':')) host else "$host:$PORT") + "/v1/"
        val more = words.rest.drop(2)
        if (more.size > (wants[command] ?: words.wrong("unknown netapi command $command"))) words.wrong("too many arguments for $command")
        fun need(index: Int, what: String) = more.getOrNull(index) ?: words.wrong("$command needs $what")
        fun path() = base + need(0, "PATH").trimStart('/').removePrefix("v1/")
        fun json(vararg said: Pair<String, String>) = GsonBuilder().disableHtmlEscaping().create().toJson(mapOf(*said))
        return when (command) {
            "pair" -> Call("POST", base + command, more.firstOrNull()?.let { json("pin" to it, "client" to (words.one("--client") ?: "kt netapi")) } ?: "{}", null)
            "get", "delete" -> Call(command.uppercase(), path(), null, token)
            "put" -> Call("PUT", path(), need(1, "JSON"), token)
            "post" -> Call("POST", path(), more.getOrElse(1) { "{}" }, token)
            "key" -> Call("POST", base + command, json("key" to need(0, "NAME"), "action" to more.getOrElse(1) { "click" }), token)
            else -> Call("GET", base + command, null, token)
        }
    }

    /** The commands, each with the most words that it takes. */
    private val wants = mapOf("info" to 0, "capabilities" to 0, "state" to 0, "pair" to 1, "get" to 1, "delete" to 1, "put" to 2, "post" to 2, "key" to 2)

    fun main(args: List<String>, io: Io, env: Map<String, String> = System.getenv()): Int {
        val call = plan(args, env)
        val b = HttpRequest.newBuilder(URI.create(call.url)).timeout(Duration.ofSeconds(10))
        if (call.token != null) b.header("Authorization", "Bearer ${call.token}")
        if (call.body != null) b.header("Content-Type", "application/json")
        b.method(call.method, if (call.body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(call.body))
        val r = try {
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build().send(b.build(), HttpResponse.BodyHandlers.ofString())
        } catch (e: java.io.IOException) {
            throw ToolError("${call.method} ${call.url}: ${e.message ?: e.javaClass.simpleName}")
        }
        io.out.println("HTTP ${r.statusCode()}")
        io.out.println(r.body())
        return if (r.statusCode() in 200..299) 0 else 1
    }
}
