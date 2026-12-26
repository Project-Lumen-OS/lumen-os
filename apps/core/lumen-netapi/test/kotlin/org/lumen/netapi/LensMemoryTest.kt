// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.security.SecureRandom
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.lumen.control.Projector

/**
 * The stored lens positions (the stock lens memory) by slot: the list, the move to one slot without a screen, one move
 * at a time, the refusals before anything moves, 202 while a slow lens still moves.
 */
class LensMemoryTest {
    private val store = object : Pairing.Store {
        val m = HashMap<String, String>()
        override fun get(key: String): String? = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }
    private val pairing = Pairing(store, SecureRandom(), { 0L })
    private val p = FakeProjector()
    private lateinit var token: String

    private val sofaBed = Projector.LensMemory(listOf(Projector.LensSlot(1, "Sofa"), Projector.LensSlot(3, "Bed")), 3, false)

    @BeforeEach fun pair() {
        token = pairing.pair(pairing.pin(), "test").token
        p.feats.add(Projector.Feature("zoom.memory", Projector.SCREEN, emptyList(), 0, 0))
        p.lens = sofaBed
    }

    private fun call(router: Router, method: String, path: String, auth: String? = token): Http.Response {
        val h = linkedMapOf<String, String>()
        if (auth != null) h["authorization"] = "Bearer $auth"
        return router.handle(Http.Request(method, path, h, ""))
    }

    /** An answer waits for the end of a move as long as only a hang takes, or [waitMs]. */
    private fun router(waitMs: Long = 60_000) = Router(p, pairing, { null }, waitMs)

    private fun call(method: String, path: String, auth: String? = token) = call(router(), method, path, auth)

    private fun Http.Response.code(): String = Regex("\"code\":\"([a-z_]+)\"").find(body)!!.groupValues[1]
    private fun Http.Response.reason(): String = Regex("\"reason\":\"([a-z_]+)\"").find(body)!!.groupValues[1]

    @Test fun theListAsTheProjectorReadsIt() {
        val r = call("GET", "/v1/lens/memory")
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).isEqualTo("{\"slots\":[{\"id\":1,\"name\":\"Sofa\"},{\"id\":3,\"name\":\"Bed\"}],\"current\":3,\"moving\":false}")
        assertThat(p.calls).isEmpty()
    }

    @Test fun noCurrentWhenTheLensStandsOnNoSlot() {
        p.lens = Projector.LensMemory(listOf(Projector.LensSlot(1, "Sofa")), -1, false)
        assertThat(call("GET", "/v1/lens/memory").body).isEqualTo("{\"slots\":[{\"id\":1,\"name\":\"Sofa\"}],\"moving\":false}")
        p.lens = Projector.LensMemory(listOf(Projector.LensSlot(1, "Sofa")), 0, false)
        assertThat(call("GET", "/v1/lens/memory").body).contains("\"current\":0")
        p.lens = Projector.LensMemory(emptyList(), -1, true)
        assertThat(call("GET", "/v1/lens/memory").body).isEqualTo("{\"slots\":[],\"moving\":true}")
    }

    @Test fun recallMovesToTheSlotWithoutAScreen() {
        val router = router()
        val r = call(router, "POST", "/v1/lens/memory/3/recall")
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).isEqualTo("{\"slot\":3,\"done\":true}")
        assertThat(p.calls).containsExactly("recall 3")
        assertThat(call(router, "GET", "/v1/lens/memory").body).endsWith(",\"moving\":false,\"recall\":{\"slot\":3,\"state\":\"done\"}}")
        assertThat(call(router, "POST", "/v1/lens/memory/1/recall/").status).isEqualTo(200)    // a trailing slash
        assertThat(p.calls).containsExactly("recall 3", "recall 1").inOrder()
    }

    @Test fun aSlotNotInTheListIsNotFoundAndNothingMoves() {
        for (slot in listOf("2", "0", "-1", "x", "03", "1%20", "3/4")) {
            val r = call("POST", "/v1/lens/memory/$slot/recall")
            assertThat(r.status).isEqualTo(404)
            assertThat(r.code()).isEqualTo("not_found")
        }
        assertThat(call("POST", "/v1/lens/memory/2/recall").body).contains("no lens memory slot 2")
        assertThat(call("POST", "/v1/lens/memory//recall").status).isEqualTo(404)
        assertThat(call("POST", "/v1/lens/memory/recall").status).isEqualTo(404)
        assertThat(p.calls).isEmpty()
    }

    @Test fun aUnitWithoutLensMemoryAnswers501() {
        p.lens = null
        for ((m, path) in listOf("GET" to "/v1/lens/memory", "POST" to "/v1/lens/memory/3/recall")) {
            val r = call(m, path)
            assertThat(r.status).isEqualTo(501)
            assertThat(r.body).contains("lens memory is not on this projector")
        }
        val caps = call("GET", "/v1/capabilities").body
        assertThat(caps).contains("\"lens/memory\"")                     // the screen of zoom.memory stays
        assertThat(caps).doesNotContain("recall")
        assertThat(p.calls).isEmpty()
    }

    @Test fun aProjectorThatNeverHeardOfLensMemoryHasNone() {
        p.stock = true
        assertThat(p.hasLensMemory()).isFalse()
        assertThat(p.lensMemory()).isNull()
        assertThat(p.lensBusy()).isNull()
        assertThat(p.lensRecall(3)).isEqualTo(Projector.Outcome.FAILED)
        assertThat(call("POST", "/v1/lens/memory/3/recall").status).isEqualTo(501)
    }

    @Test fun slotZeroIsASlotLikeAnyOther() {
        p.lens = Projector.LensMemory(listOf(Projector.LensSlot(0, "Wall")), -1, false)
        assertThat(call("POST", "/v1/lens/memory/0/recall").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("recall 0")
    }

    @Test fun capabilitiesNameTheRecallWhereTheUnitHasIt() {
        val caps = call("GET", "/v1/capabilities").body
        assertThat(caps).contains("\"lens/memory\",\"lens/memory/{id}/recall\"]")
        assertThat(caps).doesNotContain("settings/{id}")
        p.feats.removeIf { it.id == "zoom.memory" }                      // a unit with the list but no screen row
        val noScreen = call("GET", "/v1/capabilities").body
        assertThat(noScreen).contains("\"lens/memory\",\"lens/memory/{id}/recall\"]")
        assertThat(call("POST", "/v1/lens/memory").status).isEqualTo(501)
    }

    @Test fun theListUnreadableIsNotReady() {
        p.lensReadable = false
        for ((m, path) in listOf("GET" to "/v1/lens/memory", "POST" to "/v1/lens/memory/3/recall")) {
            val r = call(m, path)
            assertThat(r.status).isEqualTo(503)
            assertThat(r.code()).isEqualTo("not_ready")
        }
        assertThat(p.calls).isEmpty()
    }

    @Test fun aLensScreenOpenRefusesBeforeAnythingMoves() {
        p.busy = "screen_open"
        val r = call("POST", "/v1/lens/memory/3/recall")
        assertThat(r.status).isEqualTo(409)
        assertThat(r.code()).isEqualTo("refused")
        assertThat(r.reason()).isEqualTo("screen_open")
        assertThat(p.calls).isEmpty()
    }

    @Test fun aMoveOfTheProjectorsOwnListRefuses() {
        p.lens = Projector.LensMemory(sofaBed.slots, 3, true)
        val r = call("POST", "/v1/lens/memory/1/recall")
        assertThat(r.status).isEqualTo(409)
        assertThat(r.reason()).isEqualTo("lens_moving")
        assertThat(p.calls).isEmpty()
    }

    @Test fun theVendorsAnswerIsTheAnswer() {
        val router = router()
        p.recall = { Projector.Outcome.refused("lens_moving") }
        val refused = call(router, "POST", "/v1/lens/memory/3/recall")
        assertThat(refused.status).isEqualTo(409)
        assertThat(refused.reason()).isEqualTo("lens_moving")
        assertThat(call(router, "GET", "/v1/lens/memory").body).contains("\"recall\":{\"slot\":3,\"state\":\"refused\"}")
        p.recall = { Projector.Outcome.FAILED }
        assertThat(call(router, "POST", "/v1/lens/memory/3/recall").status).isEqualTo(500)
        assertThat(call(router, "GET", "/v1/lens/memory").body).contains("\"recall\":{\"slot\":3,\"state\":\"failed\"}")
        p.recall = { Projector.Outcome.NOT_READY }
        assertThat(call(router, "POST", "/v1/lens/memory/1/recall").status).isEqualTo(503)
        assertThat(call(router, "GET", "/v1/lens/memory").body).contains("\"recall\":{\"slot\":1,\"state\":\"failed\"}")
        p.recall = { throw IllegalStateException("vendor died") }
        assertThat(call(router, "POST", "/v1/lens/memory/3/recall").status).isEqualTo(500)
        p.recall = { Projector.Outcome.DONE }
        assertThat(call(router, "POST", "/v1/lens/memory/3/recall").status).isEqualTo(200)   // the next move runs
    }

    @Test fun aSlowLensAnswers202AndOneMoveRunsAtATime() {
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        p.recall = { started.countDown(); release.await(60, TimeUnit.SECONDS); Projector.Outcome.DONE }
        val router = router(50)
        val first = call(router, "POST", "/v1/lens/memory/3/recall")
        assertThat(first.status).isEqualTo(202)
        assertThat(first.body).isEqualTo("{\"slot\":3,\"moving\":true}")
        assertThat(started.await(60, TimeUnit.SECONDS)).isTrue()
        val second = call(router, "POST", "/v1/lens/memory/1/recall")
        assertThat(second.status).isEqualTo(409)
        assertThat(second.reason()).isEqualTo("lens_moving")
        assertThat(call(router, "GET", "/v1/lens/memory").body)
            .endsWith(",\"moving\":true,\"recall\":{\"slot\":3,\"state\":\"moving\"}}")
        release.countDown()
        val deadline = System.currentTimeMillis() + 60_000
        while (call(router, "GET", "/v1/lens/memory").body.contains("\"moving\":true") && System.currentTimeMillis() < deadline) {
            Thread.sleep(5)
        }
        assertThat(call(router, "GET", "/v1/lens/memory").body).endsWith(",\"moving\":false,\"recall\":{\"slot\":3,\"state\":\"done\"}}")
        synchronized(p.calls) { assertThat(p.calls).containsExactly("recall 3") }
        p.recall = { Projector.Outcome.DONE }
        assertThat(call(router, "POST", "/v1/lens/memory/1/recall").status).isAnyOf(200, 202)      // not refused: a busy computer needs its 50 ms
    }

    /** The answer comes with the end of the move, not before. */
    @Test fun aMoveWithinTheWaitAnswers200() {
        val moves = CountDownLatch(1)
        val end = CountDownLatch(1)
        p.recall = { moves.countDown(); end.await(); Projector.Outcome.DONE }
        val answer = CompletableFuture.supplyAsync { call("POST", "/v1/lens/memory/3/recall") }
        assertThat(moves.await(60, TimeUnit.SECONDS)).isTrue()
        assertThat(answer.isDone).isFalse()
        end.countDown()
        assertThat(answer.get(60, TimeUnit.SECONDS).status).isEqualTo(200)
    }

    @Test fun methodsAndToken() {
        assertThat(call("PUT", "/v1/lens/memory/3/recall").status).isEqualTo(405)
        assertThat(call("GET", "/v1/lens/memory/3/recall").status).isEqualTo(405)
        assertThat(call("DELETE", "/v1/lens/memory").status).isEqualTo(405)
        assertThat(call("POST", "/v1/lens/memory/3/recall", auth = null).status).isEqualTo(401)
        assertThat(call("GET", "/v1/lens/memory", auth = null).status).isEqualTo(401)
        assertThat(call("POST", "/v1/lens/memory/3/go").status).isEqualTo(404)
        assertThat(p.calls).isEmpty()
    }

    @Test fun theScreenStaysForOldClients() {
        val r = call("POST", "/v1/lens/memory")
        assertThat(r.status).isEqualTo(200)
        assertThat(p.calls).containsExactly("open zoom.memory")
    }

    @Test fun anIdInsideAPathIsOneSegment() {
        val op = Router.Op("POST", "/v1/a/{id}/b", true, { true }, { _, _ -> Answers.ok(obj()) })
        assertThat(op.match("/v1/a/7/b")).isEqualTo("7")
        assertThat(op.match("/v1/a/7/8/b")).isNull()
        assertThat(op.match("/v1/a//b")).isNull()
        assertThat(op.match("/v1/a//7/b")).isNull()
        assertThat(Router.Op("GET", "{id}/b", true, { true }, { _, _ -> Answers.ok(obj()) }).match("7/b")).isEqualTo("7")
        assertThat(op.match("/v1/a/b")).isNull()
        assertThat(op.match("/v1/a/7/bc")).isNull()
        assertThat(op.match("/v2/a/7/b")).isNull()
        val tail = Router.Op("GET", "/v1/s/{id}", true, { true }, { _, _ -> Answers.ok(obj()) })
        assertThat(tail.match("/v1/s/a.b")).isEqualTo("a.b")
        assertThat(tail.match("/v1/s/a/b")).isEqualTo("a/b")
        assertThat(tail.match("/v1/s")).isNull()
        val exact = Router.Op("GET", "/v1/info", false, { true }, { _, _ -> Answers.ok(obj()) })
        assertThat(exact.match("/v1/info")).isEqualTo("")
        assertThat(exact.match("/v1/info2")).isNull()
    }

    private fun obj() = org.lumen.json.Json.Obj()

    /** Whoever is told to stop while the lens moves gets no answer, and the lens goes on. */
    @Test fun aWaitThatIsInterruptedLeavesTheMoveRunning() {
        val release = CountDownLatch(1)
        val moves = LensMoves(p)
        Thread.currentThread().interrupt()
        val answer = moves.step({ release.await(60, TimeUnit.SECONDS); Projector.Outcome.DONE }, 60_000)
        assertThat(Thread.interrupted()).isTrue()
        assertThat(answer).isNull()
        assertThat(moves.running()).isTrue()
        release.countDown()
    }

    @Test fun noMoveKeepsTheProcess() {
        var daemon = false
        val caller = Thread { LensMoves(p).step({ daemon = Thread.currentThread().isDaemon; Projector.Outcome.DONE }, 60_000) }
        caller.apply { isDaemon = false; start(); join() }
        assertThat(daemon).isTrue()
    }
}
