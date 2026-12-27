// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** A server has said something else than what it was asked for. Another try may get it. */
internal class NoAnswer(why: String) : IOException(why)

/** HTTP for the steps of a release, by the client of the JDK. [second] is how long a second of rest takes, in a test no time. */
internal class Web(private val second: Duration = Duration.ofSeconds(1), redirects: HttpClient.Redirect = HttpClient.Redirect.NORMAL) {
    private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(redirects).connectTimeout(Duration.ofSeconds(30)).build()

    fun rest(seconds: Int) = Thread.sleep(second.multipliedBy(seconds.toLong()).toMillis())

    /** Asks up to [tries] times, as long as [ask] throws an [IOException], with so many seconds of [pause] behind each try. [failed] makes the error out of the last reason. */
    fun <T> again(tries: Int, pause: (Int) -> Int, failed: (String) -> Exception, ask: () -> T): T {
        for (n in 1..tries) try { return ask() } catch (broken: IOException) {
            if (n == tries) throw failed(if (broken is NoAnswer) "${broken.message}" else "$broken")
            rest(pause(n))
        }
        error("no try at all")
    }

    /** The time counts until the last byte of the answer. */
    fun <T> send(request: HttpRequest.Builder, take: HttpResponse.BodyHandler<T>, minutes: Long = 1): HttpResponse<T> {
        val answer = client.sendAsync(request.build(), take)
        return try { answer.get(minutes, TimeUnit.MINUTES) } catch (broken: ExecutionException) { throw broken.cause as? IOException ?: IOException(broken.cause) } catch (_: TimeoutException) {
            answer.cancel(true)
            throw IOException("no answer after $minutes minutes")
        }
    }

    /** The bytes at [address], null for a 404. Any other answer says nothing about them. */
    fun get(address: String): ByteArray? = send(HttpRequest.newBuilder(URI(address)).header("Cache-Control", "no-cache"), BodyHandlers.ofByteArray()).let {
        when (it.statusCode()) { 200 -> it.body(); 404 -> null; else -> throw NoAnswer("it says ${it.statusCode()}") }
    }
}
