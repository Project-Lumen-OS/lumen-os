// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.security.SecureRandom
import org.junit.jupiter.api.Test

class PairingTest {
    private class MapStore : Pairing.Store {
        val m = HashMap<String, String>()
        override fun get(key: String): String? = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    private var now = 1_000L
    private val store = MapStore()
    private val pairing = Pairing(store, SecureRandom(), { now })

    @Test fun codeHasSixDigitsAndStays() {
        val pin = pairing.pin()
        assertThat(pin).matches("[0-9]{6}")
        assertThat(pairing.pin()).isEqualTo(pin)
    }

    @Test fun rightCodeGivesATokenThatNamesItsClient() {
        val got = pairing.pair(pairing.pin(), "Home Assistant")
        assertThat(got.kind).isEqualTo(Pairing.Paired.Kind.TOKEN)
        assertThat(got.token).matches("[A-Za-z0-9_-]{43}")
        assertThat(pairing.client(got.token)).isEqualTo("Home Assistant")
        assertThat(pairing.client("not-a-token")).isNull()
        assertThat(pairing.client("")).isNull()
        assertThat(pairing.client(null)).isNull()
        assertThat(pairing.count()).isEqualTo(1)
    }

    @Test fun onlyTheHashIsKept() {
        val got = pairing.pair(pairing.pin(), "phone")
        assertThat(store.m.values.joinToString()).doesNotContain(got.token)
        assertThat(store.m[Pairing.KEY_CLIENTS]).contains(Pairing.hash(got.token))
    }

    /** The clock of the lock counts from the start of the projector, the client is kept with the day of its pairing. */
    @Test fun aClientIsKeptWithItsDate() {
        pairing.pair(pairing.pin(), "phone")
        assertThat(store.m.getValue(Pairing.KEY_CLIENTS).split("\t")[2].toLong()).isGreaterThan(1_700_000_000_000L)
    }

    @Test fun codeChangesAfterAPairing() {
        val first = pairing.pin()
        pairing.pair(first, "a")
        assertThat(pairing.pin()).matches("[0-9]{6}")
        // the old code is spent: pairing with it again is a wrong try (unless the new code happens to be equal)
        if (pairing.pin() != first) assertThat(pairing.pair(first, "b").kind).isEqualTo(Pairing.Paired.Kind.WRONG)
    }

    @Test fun codeWithBlanksAroundIsTheCode() {
        assertThat(pairing.pair(" " + pairing.pin() + " ", "a").kind).isEqualTo(Pairing.Paired.Kind.TOKEN)
    }

    @Test fun fiveWrongTriesLockAMinuteAndChangeTheCode() {
        val pin = pairing.pin()
        val wrong = if (pin == "000000") "111111" else "000000"
        repeat(Pairing.MAX_TRIES - 1) { assertThat(pairing.pair(wrong, "x").kind).isEqualTo(Pairing.Paired.Kind.WRONG) }
        assertThat(pairing.pin()).isEqualTo(pin)                      // four wrong tries: same code
        assertThat(pairing.pair(wrong, "x").kind).isEqualTo(Pairing.Paired.Kind.WRONG)
        val fresh = pairing.pin()
        assertThat(pairing.pair(fresh, "x").kind).isEqualTo(Pairing.Paired.Kind.LOCKED)
        now += Pairing.LOCK_MS - 1
        assertThat(pairing.pair(fresh, "x").kind).isEqualTo(Pairing.Paired.Kind.LOCKED)
        now += 1
        assertThat(pairing.pair(fresh, "x").kind).isEqualTo(Pairing.Paired.Kind.TOKEN)
    }

    @Test fun aRightCodeClearsTheWrongCount() {
        val wrong = { if (pairing.pin() == "000000") "111111" else "000000" }
        repeat(Pairing.MAX_TRIES - 1) { pairing.pair(wrong(), "x") }
        pairing.pair(pairing.pin(), "ok")
        val pin = pairing.pin()
        repeat(Pairing.MAX_TRIES - 1) { pairing.pair(if (pin == "000000") "111111" else "000000", "x") }
        assertThat(pairing.pin()).isEqualTo(pin)
    }

    @Test fun nullCodeIsAWrongTry() {
        assertThat(pairing.pair(null, "x").kind).isEqualTo(Pairing.Paired.Kind.WRONG)
    }

    @Test fun resetForgetsEveryClient() {
        val t = pairing.pair(pairing.pin(), "a").token
        now += Pairing.LOCK_MS * 2
        pairing.reset()
        assertThat(pairing.client(t)).isNull()
        assertThat(pairing.count()).isEqualTo(0)
    }

    @Test fun resetEndsALock() {
        repeat(Pairing.MAX_TRIES) { pairing.pair(if (pairing.pin() == "000000") "111111" else "000000", "x") }
        assertThat(pairing.pair(pairing.pin(), "x").kind).isEqualTo(Pairing.Paired.Kind.LOCKED)
        pairing.reset()
        assertThat(pairing.pair(pairing.pin(), "x").kind).isEqualTo(Pairing.Paired.Kind.TOKEN)
    }

    @Test fun forgetDropsOnlyThatClient() {
        val a = pairing.pair(pairing.pin(), "a").token
        val b = pairing.pair(pairing.pin(), "b").token
        assertThat(pairing.forget(a)).isTrue()
        assertThat(pairing.forget(a)).isFalse()
        assertThat(pairing.client(a)).isNull()
        assertThat(pairing.client(b)).isEqualTo("b")
    }

    @Test fun theOldestGoesPastTheLimit() {
        val tokens = (1..Pairing.MAX_CLIENTS + 1).map { pairing.pair(pairing.pin(), "c$it").token }
        assertThat(pairing.count()).isEqualTo(Pairing.MAX_CLIENTS)
        assertThat(pairing.client(tokens.first())).isNull()
        assertThat(pairing.client(tokens[1])).isEqualTo("c2")
        assertThat(pairing.client(tokens.last())).isEqualTo("c${Pairing.MAX_CLIENTS + 1}")
    }

    @Test fun namesAreSafeToKeep() {
        assertThat(Pairing.name("a\tb\nc")).isEqualTo("a b c")
        assertThat(Pairing.name(null)).isEqualTo("client")
        assertThat(Pairing.name("   ")).isEqualTo("client")
        assertThat(Pairing.name("x".repeat(100))).hasLength(Pairing.MAX_NAME)
        assertThat(Pairing.name("x".repeat(Pairing.MAX_NAME))).hasLength(Pairing.MAX_NAME)
    }

    @Test fun aStoredCodeOfTheWrongLengthIsReplaced() {
        store.m[Pairing.KEY_PIN] = "123"
        assertThat(pairing.pin()).matches("[0-9]{6}")
        store.m[Pairing.KEY_CLIENTS] = "bad line\n\tname\t1"
        assertThat(pairing.count()).isEqualTo(0)
    }

    @Test fun sameComparesWholeTexts() {
        assertThat(Pairing.same("123456", "123456")).isTrue()
        assertThat(Pairing.same("123456", "123457")).isFalse()
        assertThat(Pairing.same("12345", "123456")).isFalse()
    }
}
