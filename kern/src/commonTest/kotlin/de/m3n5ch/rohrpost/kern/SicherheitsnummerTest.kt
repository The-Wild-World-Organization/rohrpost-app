package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.protocol.IdentityKey
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

// Testvektoren aus libsignal v0.109.1, java/client/src/test/java/org/signal/libsignal/protocol/fingerprint/
// NumericFingerprintGeneratorTest.java (öffentliche Testschlüssel und Kennungen).
class SicherheitsnummerTest {
    private val alice = IdentityKey(hex("0506863bc66d02b40d27b8d49ca7c09e9239236f9d7d25d6fcca5ce13c7064d868"))
    private val bob = IdentityKey(hex("05f781b6fb32fed9ba1cf2de978d4d5da28dc34046ae814402b5c0dbd96fda907b"))
    private val aliceKennung = "+14152222222".encodeToByteArray()
    private val bobKennung = "+14153333333".encodeToByteArray()
    private val ziffern = "300354477692869396892869876765458257569162576843440918079131"

    @Test
    fun testvektorenVersion1Und2() {
        val qr = mapOf(
            1 to (
                "080112220a201e301a0353dce3dbe7684cb8336e85136cdc0ee96219494ada305d62a7bd61df1a220a20d62cbf73a11592015b6b9f1682ac306fea3aaf3885b84d12bca631e9d4fb3a4d" to
                    "080112220a20d62cbf73a11592015b6b9f1682ac306fea3aaf3885b84d12bca631e9d4fb3a4d1a220a201e301a0353dce3dbe7684cb8336e85136cdc0ee96219494ada305d62a7bd61df"
                ),
            2 to (
                "080212220a201e301a0353dce3dbe7684cb8336e85136cdc0ee96219494ada305d62a7bd61df1a220a20d62cbf73a11592015b6b9f1682ac306fea3aaf3885b84d12bca631e9d4fb3a4d" to
                    "080212220a20d62cbf73a11592015b6b9f1682ac306fea3aaf3885b84d12bca631e9d4fb3a4d1a220a201e301a0353dce3dbe7684cb8336e85136cdc0ee96219494ada305d62a7bd61df"
                ),
        )
        for ((version, erwartet) in qr) {
            val vonAlice = Geraet.sicherheitsnummer(aliceKennung, alice, bobKennung, bob, version)
            val vonBob = Geraet.sicherheitsnummer(bobKennung, bob, aliceKennung, alice, version)
            assertEquals(ziffern, vonAlice.ziffern)
            assertEquals(ziffern, vonBob.ziffern)
            assertContentEquals(hex(erwartet.first), vonAlice.qr)
            assertContentEquals(hex(erwartet.second), vonBob.qr)
        }
        assertEquals(12, Geraet.sicherheitsnummer(aliceKennung, alice, bobKennung, bob).anzeige.split(" ").size)
    }
}
