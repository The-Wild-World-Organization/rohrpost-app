package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.desktop.anruf.Leitung
import de.m3n5ch.rohrpost.desktop.beispiel.Beispieldaten
import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Iceserver
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class KernprotokollTest {
    private val zeilen = CopyOnWriteArrayList<JsonObject>()
    private val protokoll = Kernprotokoll { zeilen += Json.parseToJsonElement(it).jsonObject }
    private val gesendet = mutableListOf<Pair<String, Anrufsignal>>()
    private val leitung = object : Leitung {
        override val eigenesGeraet = 2
        override val eigeneIdentitaet = ByteArray(33) { it.toByte() }
        override fun senden(konto: String, signal: Anrufsignal, fertig: (Boolean) -> Unit) {
            gesendet += konto to signal
            fertig(true)
        }
        override fun turn(): List<Iceserver> {
            netz.await()
            return listOf(
                Iceserver(listOf("stun:beispiel.invalid:3478"), null, null),
                Iceserver(listOf("turn:beispiel.invalid:3478"), "u", "k"),
            )
        }
    }

    /** Solange er zu ist, antwortet der Server nicht auf die Frage nach dem Vermittlungsknoten. */
    private val netz = CountDownLatch(1)

    /** Die Antwort auf [id], auch wenn sie von einem anderen Faden kommt. */
    private fun antwort(id: Int): JsonObject {
        val ende = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < ende) {
            zeilen.firstOrNull { it["id"]?.jsonPrimitive?.content == "$id" }?.let { return it }
            Thread.sleep(5)
        }
        error("Keine Antwort auf $id")
    }

    private fun Kernprotokoll.befehl(text: String): JsonObject {
        zeile(text)
        return zeilen.last { "id" in it }
    }

    private fun JsonObject.wort(name: String) = getValue(name).jsonPrimitive.content

    @Test
    fun chatsLesenUndSchreiben() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            protokoll.anschliessen(post, null)
            assertEquals("bereit", zeilen.first().wort("stand"))
            val gespraeche = protokoll.befehl("""{"id":1,"befehl":"gespraeche"}""").getValue("wert").jsonArray
            val konto = gespraeche.map { it.jsonObject }.first { it.wort("name") == "Lena" }.wort("konto")
            assertEquals("true", protokoll.befehl("""{"id":2,"befehl":"schreiben","konto":"$konto","text":"Hallo"}""").wort("ok"))
            val nachrichten = protokoll.befehl("""{"id":3,"befehl":"nachrichten","konto":"$konto"}""").getValue("wert").jsonArray
            assertEquals("Hallo", nachrichten.last().jsonObject.wort("text"))
            assertTrue(zeilen.any { it["ereignis"]?.jsonPrimitive?.content == "geaendert" })
        }
    }

    @Test
    fun anrufeOhneDirekteWegeUndOhneTypbyte() {
        Beispieldaten.post().use { post ->
            protokoll.anschliessen(post, leitung)
            netz.countDown()
            protokoll.zeile("""{"id":1,"befehl":"turn"}""")
            val turn = antwort(1).getValue("wert").jsonArray
            assertEquals(1, turn.size)
            assertFalse("stun" in turn.toString())
            val daten = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
            val ok = protokoll.befehl("""{"id":2,"befehl":"anrufSignal","konto":"k","anruf":"-5","art":"ANGEBOT","daten":["$daten"],"video":false,"ziel":1}""")
            assertEquals("true", ok.wort("ok"))
            assertEquals(-5L, gesendet.single().second.anruf)
            assertEquals(1, gesendet.single().second.ziel)
            protokoll.anrufsignal(Geraeteadresse("00000000-0000-4000-8000-000000000001", 1), Anrufsignal(7, Anrufart.BESETZT), 10, ByteArray(33))
            assertEquals(32, Base64.getDecoder().decode(zeilen.last().wort("identitaet")).size)
            assertEquals(32, Base64.getDecoder().decode(zeilen.last().wort("eigeneIdentitaet")).size)
        }
    }

    @Test
    fun kaputteZeilenUndUnbekanntesSchadenNicht() {
        protokoll.zeile("kein json")
        assertEquals("false", protokoll.befehl("""{"id":9,"befehl":"gespraeche"}""").wort("ok"))
        assertEquals(1, zeilen.size)
    }

    @Test
    fun wartenAufDenVermittlungsknotenHaeltNichtsAuf() {
        Beispieldaten.post().use { post ->
            protokoll.anschliessen(post, leitung)
            val leser = thread(isDaemon = true) {
                protokoll.zeile("""{"id":1,"befehl":"turn"}""")
                protokoll.zeile("""{"id":2,"befehl":"gespraeche"}""")
            }
            assertEquals("true", antwort(2).wort("ok"))
            assertTrue(zeilen.none { it["id"]?.jsonPrimitive?.content == "1" })
            netz.countDown()
            assertEquals("true", antwort(1).wort("ok"))
            leser.join(5_000)
        }
    }

    @Test
    fun einAngebotTraegtDenNamen() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            protokoll.anschliessen(post, leitung)
            val konto = post.verlauf.gespraeche().first { it.name == "Lena" }.konto
            protokoll.anrufsignal(Geraeteadresse(konto, 1), Anrufsignal(7, Anrufart.ANGEBOT, listOf(byteArrayOf(1))), 10, ByteArray(33))
            assertEquals("Lena", zeilen.last().wort("name"))
        }
    }
}
