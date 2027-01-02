package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.desktop.anruf.Leitung
import de.m3n5ch.rohrpost.desktop.beispiel.Beispieldaten
import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Iceserver
import java.util.Base64
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.io.path.createTempDirectory
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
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
            protokoll.zeile("""{"id":2,"befehl":"schreiben","konto":"$konto","text":"Hallo"}""")
            assertEquals("true", antwort(2).wort("ok"))
            val nachrichten = protokoll.befehl("""{"id":3,"befehl":"nachrichten","konto":"$konto"}""").getValue("wert").jsonArray
            assertEquals("Hallo", nachrichten.last().jsonObject.wort("text"))
            assertTrue(zeilen.any { it["ereignis"]?.jsonPrimitive?.content == "geaendert" })
        }
    }

    @Test
    fun antwortenReagierenBearbeitenUndLoeschen() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            protokoll.anschliessen(post, null)
            val konto = protokoll.befehl("""{"id":1,"befehl":"gespraeche"}""").getValue("wert").jsonArray
                .map { it.jsonObject }.first { it.wort("name") == "Lena" }.wort("konto")
            var id = 1
            fun tun(befehl: String, felder: String = ""): JsonObject {
                protokoll.zeile("""{"id":${++id},"befehl":"$befehl","konto":"$konto"$felder}""")
                return antwort(id)
            }
            fun letzte() = tun("nachrichten").getValue("wert").jsonArray.last().jsonObject

            tun("schreiben", ""","text":"Frage"""")
            val frage = letzte().wort("kennung")
            tun("schreiben", ""","text":"Dazu","auf":"$frage"""")
            assertEquals("Frage", letzte().wort("zitat"))
            val ziel = ""","kennung":"${letzte().wort("kennung")}""""

            tun("reagieren", """$ziel,"emoji":"👍"""")
            assertEquals("👍", letzte().wort("reaktionen"))
            val punkte = tun("aktionen", ziel).getValue("wert").jsonObject
            assertEquals("👍", punkte.wort("meine"))
            for (name in listOf("antworten", "reagieren", "kopieren", "bearbeiten", "beiMir", "fuerAlle")) assertEquals("true", punkte.wort(name), name)

            tun("bearbeiten", """$ziel,"text":"Anders"""")
            assertEquals("Anders" to "true", letzte().wort("text") to letzte().wort("bearbeitet"))

            assertEquals("true", tun("loeschen", """$ziel,"fuerAlle":true""").wort("ok"))
            assertEquals("FUER_ALLE", letzte().wort("geloescht"))
            assertFalse("zitat" in letzte() || "reaktionen" in letzte())
            assertEquals("false", tun("bearbeiten", """$ziel,"text":"Zu spät"""").wort("ok"))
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

    private fun JsonObject.wert() = getValue("wert").jsonObject

    private fun konto(name: String) = protokoll.befehl("""{"id":90,"befehl":"gespraeche"}""").getValue("wert").jsonArray
        .map { it.jsonObject }.first { it.wort("name") == name }.wort("konto")

    private fun verlauf(konto: String, id: Int) = protokoll.befehl("""{"id":$id,"befehl":"nachrichten","konto":"$konto"}""")
        .getValue("wert").jsonArray.map { it.jsonObject }

    private fun senden(id: Int, konto: String, pfade: List<File>, text: String): JsonObject {
        val liste = pfade.joinToString(",") { JsonPrimitive(it.absolutePath).toString() }
        protokoll.zeile("""{"id":$id,"befehl":"planen","pfade":[$liste]}""")
        val auswahl = antwort(id).wert().wort("auswahl")
        protokoll.zeile("""{"id":${id + 1},"befehl":"anhangSenden","konto":"$konto","auswahl":"$auswahl","text":"$text"}""")
        return antwort(id + 1)
    }

    @Test
    fun anhaengeZeigenSendenUndSpeichern() {
        val ordner = createTempDirectory("anhaenge").toFile()
        try {
            Beispieldaten.post(pauseMs = 60_000).use { post ->
                protokoll.anschliessen(post, null)
                val konto = konto("Mia")
                val foto = verlauf(konto, 1).first { it["anhang"]?.jsonObject?.wort("bild") == "true" }
                protokoll.zeile("""{"id":2,"befehl":"anhangBild","konto":"$konto","kennung":"${foto.wort("kennung")}"}""")
                val bild = Base64.getDecoder().decode(antwort(2).wort("wert"))
                val datei = File(ordner, "bild.png").apply { writeBytes(bild) }
                val notiz = File(ordner, "notiz.txt").apply { writeText("erfunden") }

                // Der Text steht unter dem letzten Foto, auch wenn danach noch eine Datei kommt.
                assertEquals("0", senden(10, konto, listOf(datei, datei, notiz), "Urlaub").wert().wort("gescheitert"))
                val neu = verlauf(konto, 12).takeLast(3)
                assertEquals(listOf("image/jpeg", "image/jpeg", "text/plain"), neu.map { it.getValue("anhang").jsonObject.wort("art") })
                assertEquals(listOf(null, "Urlaub", null), neu.map { it["text"]?.jsonPrimitive?.contentOrNull })

                // Ohne Foto geht der Text als eigene Nachricht hinterher.
                senden(20, konto, listOf(notiz), "dazu")
                val danach = verlauf(konto, 22).takeLast(2)
                assertEquals(listOf("ANHANG", "TEXT"), danach.map { it.wort("art") })

                val ziel = File(ordner, "ziel.txt")
                val kennung = danach.first().wort("kennung")
                protokoll.zeile("""{"id":30,"befehl":"speichername","konto":"$konto","kennung":"$kennung"}""")
                assertEquals("notiz.txt", antwort(30).wort("wert"))
                protokoll.zeile("""{"id":31,"befehl":"anhangSpeichern","konto":"$konto","kennung":"$kennung","ziel":${JsonPrimitive(ziel.absolutePath)}}""")
                assertEquals("true", antwort(31).wort("ok"))
                assertEquals("erfunden", ziel.readText())

                // Was sich nicht öffnen lässt, ersetzt das Ziel nicht und lässt keine Teildatei liegen.
                protokoll.zeile("""{"id":32,"befehl":"anhangSpeichern","konto":"$konto","kennung":"${"0".repeat(32)}","ziel":${JsonPrimitive(ziel.absolutePath)}}""")
                assertEquals("false", antwort(32).wort("ok"))
                assertEquals("erfunden", ziel.readText())
                assertFalse(File(ordner, "ziel.txt.teil").exists())

                // Beim Ende bricht ein laufendes Speichern ab, ohne Rest.
                val spaet = File(ordner, "spaet.txt")
                protokoll.abschliessen()
                val anhaenge = Anhaenge().apply { abbrechen = true }
                assertFails { anhaenge.speichern(post, konto, Nachrichtenkennung(kennung.chunked(2).map { it.toInt(16).toByte() }.toByteArray()), spaet) }
                assertFalse(spaet.exists() || File(ordner, "spaet.txt.teil").exists())
            }
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test
    fun eineAuswahlGiltEinmal() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            protokoll.anschliessen(post, null)
            val konto = konto("Mia")
            protokoll.zeile("""{"id":1,"befehl":"planen","bild":"${Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))}"}""")
            val leer = antwort(1).wert()
            assertEquals("1", leer.wort("uebergangen"))
            assertEquals(0, leer.getValue("teile").jsonArray.size)
            protokoll.zeile("""{"id":2,"befehl":"anhangSenden","konto":"$konto","auswahl":"veraltet","text":"x"}""")
            assertEquals("false", antwort(2).wort("ok"))
        }
    }


    @Test
    fun beimEndeGehtAngenommenesNochHinaus() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            protokoll.anschliessen(post, null)
            val konto = protokoll.befehl("""{"id":1,"befehl":"gespraeche"}""").getValue("wert").jsonArray.first().jsonObject.wort("konto")
            protokoll.zeile("""{"id":2,"befehl":"schreiben","konto":"$konto","text":"Noch schnell"}""")
            protokoll.abschliessen()
            assertTrue(post.verlauf.nachrichten(konto).any { it.text == "Noch schnell" })
        }
    }
}
