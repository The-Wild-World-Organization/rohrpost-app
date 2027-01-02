package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.desktop.Einstellungen
import de.m3n5ch.rohrpost.desktop.anruf.Leitung
import de.m3n5ch.rohrpost.desktop.beispiel.Beispieldaten
import de.m3n5ch.rohrpost.desktop.sprache.Aufnahme
import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Linkvorschau
import de.m3n5ch.rohrpost.kern.Vertrauen
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Iceserver
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.io.File
import java.lang.reflect.Proxy
import javax.sound.sampled.TargetDataLine
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.io.path.createTempDirectory
import kotlinx.serialization.json.JsonNull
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
    fun spracheKommtInStueckenUndZaehltAlsAngehoert() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            protokoll.anschliessen(post, null)
            val konto = protokoll.konto("Noah")
            val sprache = protokoll.befehl("""{"id":2,"befehl":"nachrichten","konto":"$konto"}""").getValue("wert").jsonArray
                .map { it.jsonObject }.first { it["anhang"]?.jsonObject?.get("medium")?.jsonPrimitive?.content == "sprache" }
            val kennung = sprache.wort("kennung")
            assertTrue(sprache.getValue("anhang").jsonObject.getValue("dauer").jsonPrimitive.content.toLong() > 0)
            fun stueck(id: Int, ab: Int, laenge: Int): ByteArray {
                protokoll.zeile("""{"id":$id,"befehl":"medium","konto":"$konto","kennung":"$kennung","ab":$ab,"laenge":$laenge}""")
                val wert = antwort(id).getValue("wert").jsonObject
                assertEquals("audio/ogg", wert.wort("art"))
                assertEquals(post.anhangBytes(konto, wert.kennungAus(kennung)).size.toString(), wert.wort("gesamt"))
                return Base64.getDecoder().decode(wert.wort("daten"))
            }
            val anfang = stueck(3, 0, 4)
            assertEquals("OggS", anfang.decodeToString())
            val alles = stueck(4, 0, 1_000_000)
            assertTrue(alles.copyOfRange(0, 4).contentEquals(anfang))
            assertTrue(alles.copyOfRange(10, 20).contentEquals(stueck(5, 10, 10)))
            assertEquals(0, stueck(6, alles.size + 5, 10).size)
            protokoll.zeile("""{"id":7,"befehl":"medienVergessen"}""")
            assertEquals("true", antwort(7).wort("ok"))
            assertTrue(alles.contentEquals(stueck(8, 0, 1_000_000)))
            assertEquals("true", protokoll.befehl("""{"id":9,"befehl":"angehoert","konto":"$konto","kennung":"$kennung"}""").wort("ok"))
        }
    }

    @Test
    fun einTextIstKeinMedium() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            protokoll.anschliessen(post, null)
            val konto = protokoll.konto("Noah")
            val text = protokoll.befehl("""{"id":2,"befehl":"nachrichten","konto":"$konto"}""").getValue("wert").jsonArray
                .map { it.jsonObject }.first { "anhang" !in it }.wort("kennung")
            protokoll.zeile("""{"id":3,"befehl":"medium","konto":"$konto","kennung":"$text","ab":0,"laenge":10}""")
            assertEquals("false", antwort(3).wort("ok"))
        }
    }

    @Test
    fun aufnehmenUndSenden() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            val eigenes = Kernprotokoll(aufnahmebau = erfundenesMikrofon) { zeilen += Json.parseToJsonElement(it).jsonObject }
            eigenes.anschliessen(post, null)
            val konto = eigenes.konto("Noah")
            assertEquals("true", eigenes.befehl("""{"id":2,"befehl":"aufnahmeStarten","konto":"$konto"}""").wort("ok"))
            assertEquals("false", eigenes.befehl("""{"id":3,"befehl":"aufnahmeStarten","konto":"$konto"}""").wort("ok"))
            warten { zeilen.any { it["ereignis"]?.jsonPrimitive?.content == "aufnahme" && it.wort("ms").toLong() >= 1_200 } }
            eigenes.zeile("""{"id":4,"befehl":"aufnahmeSenden"}""")
            assertEquals("true", antwort(4).wort("ok"))
            val letzte = eigenes.befehl("""{"id":5,"befehl":"nachrichten","konto":"$konto"}""").getValue("wert").jsonArray.last().jsonObject
            assertEquals("true", letzte.wort("aus"))
            assertEquals("sprache", letzte.getValue("anhang").jsonObject.wort("medium"))
            // Ohne laufende Aufnahme gibt es nichts zu senden.
            eigenes.zeile("""{"id":6,"befehl":"aufnahmeSenden"}""")
            assertEquals("false", antwort(6).wort("ok"))
        }
    }

    @Test
    fun verworfeneAufnahmeGehtNichtHinaus() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            val eigenes = Kernprotokoll(aufnahmebau = erfundenesMikrofon) { zeilen += Json.parseToJsonElement(it).jsonObject }
            eigenes.anschliessen(post, null)
            val konto = eigenes.konto("Noah")
            val vorher = post.verlauf.nachrichten(konto, 200).size
            eigenes.befehl("""{"id":2,"befehl":"aufnahmeStarten","konto":"$konto"}""")
            assertEquals("true", eigenes.befehl("""{"id":3,"befehl":"aufnahmeVerwerfen"}""").wort("ok"))
            eigenes.zeile("""{"id":4,"befehl":"aufnahmeSenden"}""")
            assertEquals("false", antwort(4).wort("ok"))
            assertEquals(vorher, post.verlauf.nachrichten(konto, 200).size)
        }
    }

    @Test
    fun sendenSchliesstDasMikrofonSofort() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            val pegel = AtomicInteger()
            val sprechen = Sprechen({ _, voll, aufgegeben -> erfundenesMikrofon({ _, _ -> pegel.incrementAndGet() }, voll, aufgegeben) }) {}
            assertTrue(sprechen.starten("x"))
            warten { pegel.get() > 0 }
            // Der Sender ist belegt: Die Aufgabe bleibt liegen, das Mikrofon muss trotzdem zu sein.
            sprechen.senden(post, null, {}) {}
            Thread.sleep(200)
            val danach = pegel.get()
            Thread.sleep(400)
            assertEquals(danach, pegel.get())
        }
    }

    @Test
    fun kleineDateienBleibenGemerktGrosseVerdraengenDieAeltesten() {
        val medien = Medien()
        val klein = List(4) { ByteArray(8) { 1 } }
        klein.forEachIndexed { i, b -> medien.merken("$i", b) }
        assertTrue(klein.all { it[0] == 1.toByte() })
        medien.merken("gross", ByteArray(Medien.GEMERKT_BYTES.toInt()))
        assertTrue(klein.take(3).all { it[0] == 0.toByte() })
        assertEquals(1.toByte(), klein[3][0])
    }

    private fun Kernprotokoll.konto(name: String): String =
        befehl("""{"id":1,"befehl":"gespraeche"}""").getValue("wert").jsonArray.map { it.jsonObject }.first { it.wort("name") == name }.wort("konto")

    private fun JsonObject.kennungAus(hex: String) = Nachrichtenkennung(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())

    private fun warten(bis: () -> Boolean) {
        val ende = System.nanoTime() + 10_000_000_000
        while (!bis()) {
            check(System.nanoTime() < ende) { "zu lange gewartet" }
            Thread.sleep(10)
        }
    }

    /** Ein Mikrofon, das ohne Pause leise Rauschen liefert, in Echtzeit wie ein echtes. */
    private val erfundenesMikrofon: Aufnahmebau = { pegel, voll, aufgegeben ->
        var letzte = 0L
        val leitung = Proxy.newProxyInstance(TargetDataLine::class.java.classLoader, arrayOf(TargetDataLine::class.java)) { _, methode, werte ->
            when (methode.name) {
                "start" -> { letzte = System.currentTimeMillis(); null }
                "available" -> ((System.currentTimeMillis() - letzte) * 96).toInt()
                "read" -> {
                    letzte = System.currentTimeMillis()
                    val laenge = werte!![2] as Int
                    (werte[0] as ByteArray).fill(3, 0, laenge)
                    laenge
                }
                "open", "close" -> null
                else -> error(methode.name)
            }
        } as TargetDataLine
        Aufnahme(pegel, voll, aufgegeben, mikrofon = { leitung })
    }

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

    /** Ein Gespräch der Demoansicht samt Helfer, der auf die Antwort jedes Befehls wartet. */
    private inner class Chat(dienst: Briefdienst, private val an: Kernprotokoll = protokoll, ablage: Ablage? = null) {
        private var id = 100

        init {
            an.anschliessen(dienst, null, ablage)
        }

        fun tun(befehl: String, felder: String = ""): JsonObject {
            an.zeile("""{"id":${++id},"befehl":"$befehl"$felder}""")
            return antwort(id)
        }

        fun gespraech(name: String) = tun("gespraeche").getValue("wert").jsonArray.map { it.jsonObject }.first { it.wort("name") == name }
        val lena = gespraech("Lena").wort("konto")
        val noah = gespraech("Noah").wort("konto")
        fun verlauf(konto: String = lena, mehr: String = "") =
            tun("nachrichten", ""","konto":"$konto"$mehr""").getValue("wert").jsonArray.map { it.jsonObject }
    }

    @Test
    fun suchenUndWeiterleiten() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            val c = Chat(post)
            c.tun("schreiben", ""","konto":"${c.lena}","text":"Der Zwetschgenkuchen ist fertig"""")
            val treffer = c.tun("suchen", ""","text":"zwetschgen"""").getValue("wert").jsonArray.single().jsonObject
            assertEquals(Triple("Lena", "Du: Der ", "Zwetschgen"), Triple(treffer.wort("name"), treffer.wort("vor"), treffer.wort("treffer")))
            val kennung = treffer.wort("kennung")
            val imChat = c.tun("suchen", ""","text":"kuchen","konto":"${c.lena}"""").getValue("wert").jsonArray
            assertTrue(JsonPrimitive(kennung) in imChat)
            assertTrue(c.tun("suchen", ""","text":"z"""").getValue("wert").jsonArray.isEmpty(), "Ein Buchstabe sucht nicht überall")

            assertEquals("true", c.gespraech("Noah").wort("schreibbar"))
            val ziel = ""","konto":"${c.lena}","kennung":"$kennung""""
            assertEquals("true", c.tun("aktionen", ziel).getValue("wert").jsonObject.wort("weiterleiten"))
            assertEquals("true", c.tun("weiterleiten", """$ziel,"an":"${c.noah}"""").wort("ok"))
            assertEquals("Der Zwetschgenkuchen ist fertig", c.verlauf(c.noah).last().wort("text"))
        }
    }

    @Test
    fun einAlterTrefferKommtMitInDenVerlauf() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            val c = Chat(post)
            c.tun("schreiben", ""","konto":"${c.lena}","text":"ganz alt"""")
            val alt = c.verlauf().last().wort("kennung")
            repeat(205) { post.schreiben(c.lena, "Nummer $it") }
            assertEquals(200, c.verlauf().size)
            assertEquals(alt, c.verlauf(mehr = ""","mit":"$alt"""").first().wort("kennung"))
        }
    }

    @Test
    fun abstimmenBearbeitenUndBeenden() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            val c = Chat(post)
            val konto = ""","konto":"${c.lena}""""
            assertEquals("false", c.tun("abstimmen", """$konto,"frage":"Wann?","antworten":["Heute"],"mehrere":false""").wort("ok"))
            c.tun("abstimmen", """$konto,"frage":" Wann? ","antworten":["Heute","Morgen",""],"mehrere":false""")
            fun letzte() = c.verlauf().last()
            fun stand() = letzte().getValue("abstimmung").jsonObject
            fun antworten() = stand().getValue("antworten").jsonArray.map { it.jsonObject }
            assertEquals("Wann?" to listOf("Heute", "Morgen"), letzte().wort("text") to antworten().map { it.wort("text") })
            var ziel = """$konto,"kennung":"${letzte().wort("kennung")}""""

            c.tun("antippen", """$ziel,"nummer":1""")
            assertEquals("true", antworten()[1].wort("gewaehlt"))
            assertEquals(listOf(JsonPrimitive("Ich")), antworten()[1].getValue("wer").jsonArray.toList())
            val punkte = c.tun("aktionen", ziel).getValue("wert").jsonObject
            assertEquals("true" to "true", punkte.wort("abstimmungBearbeiten") to punkte.wort("beenden"))

            c.tun("abstimmen", """$konto,"frage":"Wo?","antworten":["Hier","Dort"],"mehrere":true,"ersetzt":"${letzte().wort("kennung")}"""")
            assertEquals("Wo?" to "true", letzte().wort("text") to stand().wort("mehrere"))
            ziel = """$konto,"kennung":"${letzte().wort("kennung")}""""
            c.tun("beenden", ziel)
            assertEquals("true" to "false", stand().wort("beendet") to stand().wort("kann"))
            assertEquals("false", c.tun("antippen", """$ziel,"nummer":0""").wort("ok"))
        }
    }

    @Test
    fun geaenderteSchluesselWerdenGemeldetUndNurMitDerGezeigtenMarkeAngenommen() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            var geprueft: String? = null
            var neue = emptyMap<String, String>()
            val angenommen = CopyOnWriteArrayList<String>()
            val dienst = object : Briefdienst by post {
                override fun vertrauen(konto: String) = if (konto == geprueft) Vertrauen.GEAENDERT else null
                override fun schluesselmarke(konto: String) = "marke1"
                override fun neueSchluessel() = neue
                override fun aenderungAnnehmen(konto: String, marke: String) {
                    angenommen += "annehmen $marke"
                }
                override fun neuenSchluesselGesehen(konto: String, marke: String) {
                    angenommen += "gesehen $marke"
                }
            }
            val c = Chat(dienst)
            val konto = ""","konto":"${c.lena}""""
            fun stand() = c.tun("schluessel", konto).getValue("wert").jsonObject
            assertEquals(JsonNull to "false", stand().getValue("wechsel") to stand().wort("gesperrt"))

            geprueft = c.lena
            val wechsel = stand().getValue("wechsel").jsonObject
            assertEquals("Neues Handy bei Lena?" to "true", wechsel.wort("titel") to stand().wort("gesperrt"))
            c.tun("schluesselAnnehmen", ""","wer":${wechsel.getValue("wer")}""")

            geprueft = null
            neue = mapOf(c.lena to "marke2")
            val hinweis = stand().getValue("neu").jsonObject
            assertEquals("false", stand().wort("gesperrt"))
            c.tun("schluesselGesehen", ""","wer":${hinweis.getValue("wer")}""")
            assertEquals(listOf("annehmen marke1", "gesehen marke2"), angenommen.toList())
        }
    }

    @Test
    fun linkVorschauNurWennAngeschaltetUndDerSchalterBleibt() {
        Beispieldaten.post(pauseMs = 60_000).use { post ->
            val geholt = LinkedBlockingQueue<String>()
            val angehaengt = LinkedBlockingQueue<String>()
            val dienst = object : Briefdienst by post {
                override val beispiel get() = false
                override fun vorschauAnhaengen(konto: String, kennung: Nachrichtenkennung, vorschau: Linkvorschau) = angehaengt.add(vorschau.titel)
            }
            val ablage = object : Ablage {
                val werte = HashMap<String, ByteArray>()
                override fun lesen(schluessel: String) = werte[schluessel]
                override fun schluessel(praefix: String) = werte.keys.filter { it.startsWith(praefix) }.sorted()
                override fun uebernehmen(aenderungen: Map<String, ByteArray?>) {
                    for ((k, v) in aenderungen) if (v == null) werte.remove(k) else werte[k] = v
                }
            }
            val helfer = Kernprotokoll({ geholt.add(it); Linkvorschau(it, "Titel", "", null) }) { zeilen += Json.parseToJsonElement(it).jsonObject }
            val c = Chat(dienst, helfer, ablage)
            fun schreiben(text: String) = c.tun("schreiben", ""","konto":"${c.lena}","text":"$text"""")
            fun an() = c.tun("einstellungen").getValue("wert").jsonObject.wort("linkvorschau")

            assertEquals("true", an())
            schreiben("schau https://beispiel.invalid/a")
            assertEquals("https://beispiel.invalid/a", geholt.poll(5, TimeUnit.SECONDS))
            assertEquals("Titel", angehaengt.poll(5, TimeUnit.SECONDS))

            c.tun("linkvorschau", ""","an":false""")
            assertEquals("false", an())
            assertTrue(Einstellungen.LINKVORSCHAU_AUS in ablage.werte)
            schreiben("schau https://beispiel.invalid/b")
            assertNull(geholt.poll(300, TimeUnit.MILLISECONDS))

            c.tun("linkvorschau", ""","an":true""")
            assertFalse(Einstellungen.LINKVORSCHAU_AUS in ablage.werte)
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
