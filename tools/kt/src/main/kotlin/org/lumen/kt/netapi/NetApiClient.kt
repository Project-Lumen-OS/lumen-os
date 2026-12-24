// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.netapi

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.lumen.kt.Io
import org.lumen.kt.ToolError
import org.lumen.kt.UsageError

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
        val rest = args.toMutableList()
        val token = option(rest, "--token") ?: env["LUMEN_TOKEN"]?.takeIf { it.isNotBlank() }
        val client = option(rest, "--client") ?: "kt netapi"
        if (rest.size < 2) throw UsageError(USAGE, "need HOST and a command")
        val host = rest[0]
        val base = "http://" + (if (host.contains(':')) host else "$host:$PORT") + "/v1/"
        val cmd = rest[1]
        val a = rest.drop(2)
        fun path(i: Int) = a.getOrNull(i)?.trimStart('/')?.removePrefix("v1/") ?: throw UsageError(USAGE, "$cmd needs PATH")
        fun none(n: Int) { if (a.size > n) throw UsageError(USAGE, "too many arguments for $cmd") }
        return when (cmd) {
            "info", "capabilities", "state" -> { none(0); Call("GET", base + cmd, null, token) }
            "pair" -> {
                none(1)
                val body = a.getOrNull(0)?.let { "{\"pin\":\"${esc(it)}\",\"client\":\"${esc(client)}\"}" } ?: "{}"
                Call("POST", base + "pair", body, null)
            }
            "get" -> { none(1); Call("GET", base + path(0), null, token) }
            "delete" -> { none(1); Call("DELETE", base + path(0), null, token) }
            "put" -> { none(2); Call("PUT", base + path(0), a.getOrNull(1) ?: throw UsageError(USAGE, "put needs JSON"), token) }
            "post" -> { none(2); Call("POST", base + path(0), a.getOrNull(1) ?: "{}", token) }
            "key" -> {
                none(2)
                val name = a.getOrNull(0) ?: throw UsageError(USAGE, "key needs NAME")
                Call("POST", base + "key", "{\"key\":\"${esc(name)}\",\"action\":\"${esc(a.getOrNull(1) ?: "click")}\"}", token)
            }
            else -> throw UsageError(USAGE, "unknown netapi command $cmd")
        }
    }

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

    private fun option(args: MutableList<String>, name: String): String? {
        val i = args.indexOf(name)
        if (i < 0) return null
        if (i + 1 >= args.size) throw UsageError(USAGE, "$name needs a value")
        val v = args[i + 1]
        args.removeAt(i + 1)
        args.removeAt(i)
        return v
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
