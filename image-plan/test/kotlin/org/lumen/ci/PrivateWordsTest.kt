// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.security.MessageDigest
import java.util.HexFormat
import org.junit.jupiter.api.Test

/** An address, a key or a name of a person or of a computer of ours goes out with a file of the repository. guardSource asks every file by these shapes. */
class PrivateWordsTest {
    @Test fun eachShapeIsFoundAndNothingElse() {
        // Each one is put together here, so the text of this file has none of them.
        val key = "-----BEGIN "
        val wrong = mapOf(
            "a private address" to listOf("10.1" + ".2.3", "see 192.168" + ".8.1.", "(172.20" + ".0.5)", "100.64" + ".0.4:22", "fd7a:" + "115c:a1e0::1"),
            "a private host" to listOf("builder" + ".lan", "nas.home" + ".arpa", "a.tail1234" + ".ts.net", "ssh" + " -p 22 me@somewhere"),
            "an address of a host" to listOf("http://8.8" + ".4.4/x", "https:/" + "/builder:8080", "http:/" + "/tv.local/"),
            "a home directory" to listOf("cd /home" + "/me/x", "\"/Users" + "/me\"", "at /private" + "/tmp/a-1/x"),
            "a computer that only one person has" to listOf("signed on the " + "Mac.", "The " + "Mac signs"),
            "a private key" to listOf(key + "PRIVATE KEY-----", key + "OPENSSH PRIVATE KEY-----", key + "PGP PRIVATE KEY BLOCK-----", "MC4CAQ" + "AwBQYDK2VwBCIE"),
            "a secret" to listOf("ghp" + "_" + "a1".repeat(18), "AKIA" + "ABCDEFGH01234567", "12345678:" + "AA" + "b".repeat(33), "password" + " = \"correct-horse\"", "'api_key'" + ": 'abcdefgh12'"))
        check(wrong.keys == shapes.keys)
        for ((what, texts) in wrong) for (text in texts) check(privateWords("one\n$text\n") == listOf("$what in line 2")) { "$what is not found, or as something else: case ${texts.indexOf(text)}" }
        val good = listOf("kd11cn 1.1.52.6", "org.gradle.api.internal.tasks", "https://docs.github.com/en/actions", "http://127.0.0.1:8765/", "http://localhost:80/", "actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683",
            "org/lumen/home/Manifest.java", key + "CERTIFICATE-----", "https://dl.google.com/android/repository/", "secret = secrets", "v6.10.0.1", "https://\$host/x")
        for (text in good) check(privateWords(text).isEmpty()) { "refused without a reason: $text" }
        for (text in listOf("http://192.0" + ".2.7:80/x", "at 198.51" + ".100.20", "-H 10.0" + ".2.2:8099")) check(privateWords(text).isEmpty()) { "refused without a reason: $text" }
        check(privateWords("see 10.0" + ".2.3").size == 1)
        val name = "nas" + ".lan"
        check(privateWords("a $name") { what, word -> what == "a private host" && word == name }.isEmpty() && privateWords("a $name b x$name") { _, word -> word == name }.size == 1)

        val digest = { text: String -> HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray())) }
        val made = PrivateNames(listOf("0".repeat(32), digest("0".repeat(32) + "some-name"), digest("0".repeat(32) + "writer")))
        check(made.firstIn("a me@some-name:~/x") == 5 && made.firstIn("by Writer-3") == 3 && made.firstIn("some name, awriter, some-names") == null)
    }
}
