package de.m3n5ch.rohrpost.desktop.anruf

import de.m3n5ch.ringrtc.Native
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class ReflektierterKernTest {
    @AfterTest fun aufraeumen() { Native.aufrufe.clear(); Native.zeilen.clear() }

    @Test
    fun reichtJedenAufrufMitRichtigenTypenDurch() {
        val dll = Files.createTempFile("ringrtc", ".dll")
        try {
            ReflektierterKern.laden(dll, null).use { k ->
                assertEquals(7L, k.neuerAnruf("p", true, 2))
                k.weiter(7, true, listOf("a", "b"), false)
                k.annehmen(7); k.uebergehen(7); k.auflegen(); k.gesendet(7); k.sendenFehlgeschlagen(7)
                k.angebotErhalten("p", 3, 2, 5, 7, true, ByteArray(4), ByteArray(32), ByteArray(32))
                k.antwortErhalten("p", 3, 7, ByteArray(1), ByteArray(32), ByteArray(32))
                k.iceErhalten("p", 3, 7, listOf(ByteArray(1), ByteArray(2)))
                k.auflegenErhalten("p", 3, 7, 2, 0)
                k.besetztErhalten("p", 3, 7)
                k.tonSenden(false); k.bildSenden(true)
                k.bildGeben(2, 1, 2, ByteArray(8))
                assertNull(k.bildHolen(ByteArray(16), 4, 4))
                Native.bild = intArrayOf(2, 1)
                assertEquals(listOf(2, 1), k.bildHolen(ByteArray(16), 4, 4)?.toList())
                Native.zeilen.add("STATE\tp\t7\tringing")
                assertEquals("STATE\tp\t7\tringing", k.naechstes())
                assertNull(k.naechstes())
            }
            assertEquals(
                listOf(
                    "load", "create", "createOutgoingCall p true 2", "proceed 7 true 2 0", "accept 7", "ignore 7", "hangup",
                    "messageSent 7", "messageSendFailed 7", "receivedOffer p 3 2 5 7 1 4", "receivedAnswer 7", "receivedIce 2",
                    "receivedHangup 2 0", "receivedBusy", "audio false", "video true", "sendVideoFrame 2 1 2 8", "receiveVideoFrame 16 4 4", "receiveVideoFrame 16 4 4", "destroy 42",
                ),
                Native.aufrufe,
            )
        } finally {
            Files.deleteIfExists(dll)
        }
    }

    @Test
    fun geraetewahlWirdDurchgereicht() {
        val dll = Files.createTempFile("ringrtc", ".dll")
        try {
            ReflektierterKern.laden(dll, null).use { k ->
                assertEquals(listOf("A", "B"), k.kameras()?.map { it.name })
                assertEquals("m1", k.tongeraete(true)?.kommunikation)
                assertEquals(listOf("l1"), k.tongeraete(false)?.geraete?.map { it.kennung })
                k.tongeraetWaehlen(false, "l1", 3)
                k.kameraStarten(1280, 720, 30, 1)
            }
            assertEquals(listOf("load", "create", "setAudioDevice false l1 3", "startCameraAt 1 1280 720 30", "destroy 42"), Native.aufrufe)
        } finally {
            Files.deleteIfExists(dll)
        }
    }

    @Test
    fun zweitesLadenNimmtDenselbenKlassenlader() {
        val ordner = Files.createTempDirectory("klassen")
        try {
            assertSame(ReflektierterKern.laderFuer(ordner), ReflektierterKern.laderFuer(ordner.resolve(".")))
        } finally {
            Files.delete(ordner)
        }
    }

    @Test
    fun ohneAngabeKeinKern() {
        assertNull(ReflektierterKern.finden())
    }

    @Test
    fun beigelegtesBrauchtDllUndKlassen() {
        val ordner = Files.createTempDirectory("res")
        try {
            assertNull(ReflektierterKern.beigelegt(null))
            assertNull(ReflektierterKern.beigelegt(ordner.toString()))
            val ring = Files.createDirectory(ordner.resolve("ringrtc"))
            Files.writeString(ring.resolve("ringrtc_jvm.dll"), "x")
            assertNull(ReflektierterKern.beigelegt(ordner.toString()))
            Files.writeString(ring.resolve("ringrtc-jvm.jar"), "x")
            assertEquals(ring.resolve("ringrtc_jvm.dll") to ring.resolve("ringrtc-jvm.jar"), ReflektierterKern.beigelegt(ordner.toString()))
        } finally {
            ordner.toFile().deleteRecursively()
        }
    }
}
