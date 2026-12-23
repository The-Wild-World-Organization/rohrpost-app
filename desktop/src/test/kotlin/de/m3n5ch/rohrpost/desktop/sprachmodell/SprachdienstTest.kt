package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.desktop.sprache.Aufnahme
import de.m3n5ch.rohrpost.desktop.sprache.Opus
import de.m3n5ch.rohrpost.desktop.sprache.Ton
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.TargetDataLine
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Laden, Abschrift und Diktat mit nachgebautem Netz, Programm und Mikrofon (nur synthetische Daten). */
class SprachdienstTest {
    private val daten = ByteArray(1000) { it.toByte() }
    private val lieferung = Lieferung("modell.bin", "https://huggingface.co/x", 1000, MessageDigest.getInstance("SHA-256").digest(daten).joinToString("") { "%02x".format(it) })
    private val ordner: Path = Files.createTempDirectory("sprachmodell")
    private val ablage = SpeicherAblage()
    private val offen = ArrayList<AutoCloseable>()
    private val starts = AtomicInteger()
    private val log = CopyOnWriteArrayList<String>()

    @AfterTest
    fun zu() = offen.reversed().forEach { it.close() }

    private fun ton(ms: Int = 1500, laut: Int = 8000) = Ton(ShortArray(16 * ms) { (sin(2 * PI * 440 * it / 16_000) * laut).toInt().toShort() }, 16_000)

    private fun warten(was: String = "", bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!bedingung()) {
            check(System.currentTimeMillis() < ende) { "Zeit um: $was" }
            Thread.sleep(5)
        }
    }

    private fun netz(oeffnen: (Long) -> Antwort = { ab -> Antwort(206, null, ByteArrayInputStream(daten, ab.toInt(), 1000 - ab.toInt())) }) =
        { Herunterlader(ordner, versuche = 1, oeffnen = { _, ab -> oeffnen(ab) }) }

    /** Ein Programm, das auf jede Anfrage [antwort] sagt. */
    private fun dienst(
        lader: () -> Herunterlader = netz(), engine: Path? = Files.createTempFile("w", ".exe"), frei: Long = Long.MAX_VALUE,
        ruheMs: Long = 60_000, antwort: () -> String = { "hallo welt" },
    ) = Sprachdienst(
        ablage, ordner, lieferung, { n, _ -> log += n }, { engine }, lader,
        { e, m, modus ->
            Abschreiber(e, m, modus, bereitSekunden = 5, starten = { port, _ ->
                starts.incrementAndGet()
                val s = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
                s.createContext("/") { x ->
                    x.requestBody.readAllBytes()
                    val a = if (x.requestURI.path == "/inference") """{"text":" ${antwort()}\n"}""".toByteArray() else byteArrayOf(32)
                    x.sendResponseHeaders(200, a.size.toLong())
                    x.responseBody.write(a)
                    x.close()
                }
                s.start()
                Abschreiber.Kindprozess({ true }) { log += "PROGRAMM_ZU"; s.stop(0) }
            })
        },
        { frei }, netzWartenMs = 50, ruheMs = ruheMs,
    ).also { offen += it }

    private fun bereit(d: Sprachdienst) = d.also {
        it.starten()
        warten("Start") { it.stand.value == Modellstand.Fehlt }
        it.laden()
        warten("Bereit") { it.stand.value == Modellstand.Bereit }
    }

    // --- Modell laden

    @Test
    fun ladenErstAufWunschUndMerktIhn() {
        val d = bereit(dienst())
        assertTrue(Files.exists(ordner.resolve("modell.bin")))
        assertTrue(ablage.lesen(Sprachdienst.AN) != null)
        d.close()
        val zweiter = dienst(lader = netz { error("lädt nicht noch einmal") })
        zweiter.starten()
        warten { zweiter.stand.value == Modellstand.Bereit }
    }

    @Test
    fun ohneProgrammGibtEsNichts() {
        val d = dienst(engine = null)
        d.starten()
        warten { d.stand.value == Modellstand.OhneProgramm }
        d.laden()
        assertEquals(Modellstand.OhneProgramm, d.stand.value)
        assertNull(ablage.lesen(Sprachdienst.AN))
    }

    @Test
    fun ohneNetzGehtEsVonSelbstWeiter() {
        val n = AtomicInteger()
        bereit(dienst(lader = netz { ab -> if (n.incrementAndGet() < 4) throw IOException() else Antwort(206, null, ByteArrayInputStream(daten, ab.toInt(), 1000 - ab.toInt())) }))
        assertEquals(4, n.get())
    }

    @Test
    fun beschaedigtesModellWirdBeimStartErsetzt() {
        Files.write(ordner.resolve("modell.bin"), ByteArray(1000))
        ablage.schreiben(Sprachdienst.AN, byteArrayOf(1))
        val d = dienst()
        d.starten()
        warten { d.stand.value == Modellstand.Bereit }
        assertTrue(Files.readAllBytes(ordner.resolve("modell.bin")).contentEquals(daten))
    }

    @Test
    fun zuWenigPlatzSagtEsUndLaedtNicht() {
        val d = dienst(lader = netz { error("darf nicht laden") }, frei = 1000)
        d.starten()
        warten { d.stand.value == Modellstand.Fehlt }
        d.laden()
        warten { d.stand.value == Modellstand.Gescheitert("PLATZ") }
    }

    /** Ein Strom, der nach ein paar Bytes steht, bis ihn jemand schließt. */
    private class Steht : InputStream() {
        private val zu = CountDownLatch(1)
        private var rest = 10
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, von: Int, n: Int): Int {
            if (rest > 0) return rest.also { rest = 0 }
            zu.await()
            throw IOException("zu")
        }
        override fun close() = zu.countDown()
    }

    @Test
    fun abbrechenWirktAuchWennDieVerbindungSteht() {
        val d = dienst(lader = netz { Antwort(206, null, Steht()) })
        d.starten()
        warten { d.stand.value == Modellstand.Fehlt }
        d.laden()
        warten("angefangen") { Files.exists(ordner.resolve("modell.bin.teil")) }
        d.abbrechen()
        assertEquals(Modellstand.Fehlt, d.stand.value)
        warten("Rest weg") { !Files.exists(ordner.resolve("modell.bin.teil")) }
        assertNull(ablage.lesen(Sprachdienst.AN))
        assertEquals(Modellstand.Fehlt, d.stand.value)
    }

    @Test
    fun stehendeVerbindungWirdNeuAufgebaut() {
        val n = AtomicInteger()
        val h = Herunterlader(ordner, stehtMs = 100, log = { e, _ -> log += e }, oeffnen = { _, ab ->
            if (n.incrementAndGet() == 1) Antwort(206, null, Steht()) else Antwort(206, null, ByteArrayInputStream(ByteArray(10) + daten.copyOfRange(10, 1000), ab.toInt(), 1000 - ab.toInt()))
        })
        // Die ersten zehn Bytes aus [Steht] sind Nullen, also passt nur eine Lieferung, die so beginnt.
        val soll = ByteArray(10) + daten.copyOfRange(10, 1000)
        val l = Lieferung("m.bin", "https://huggingface.co/x", 1000, Pruefsumme.sha256(ByteArrayInputStream(soll)))
        assertEquals(Ergebnis.Fertig, h.laden(l))
        assertEquals(2, n.get())
        assertTrue("SPRACHMODELL_STEHT" in log)
    }

    @Test
    fun entfernenLoeschtDasModell() {
        val d = bereit(dienst())
        assertEquals("hallo welt", d.abschreiben(ton()))
        d.entfernen()
        warten { !Files.exists(ordner.resolve("modell.bin")) }
        assertNull(d.abschreiben(ton()))
        assertEquals(Modellstand.Fehlt, d.stand.value)
    }

    // --- Rechnen

    @Test
    fun stilleKommtGarNichtErstDran() {
        val d = bereit(dienst())
        assertEquals("", d.abschreiben(ton(laut = 0)))
        assertEquals(0, starts.get())
    }

    @Test
    fun langerTonGehtInStuecken() {
        val n = AtomicInteger()
        val d = bereit(dienst { "teil ${n.incrementAndGet()}" })
        assertEquals("teil 1 teil 2 teil 3", d.abschreiben(ton(ms = 150_000)))
        assertEquals(1, starts.get())
    }

    @Test
    fun nachRuheEndetDasProgrammUndStartetWieder() {
        val d = bereit(dienst(ruheMs = 100))
        d.abschreiben(ton())
        warten { "SPRACHMODELL_RUHT" in log }
        assertEquals("hallo welt", d.abschreiben(ton()))
        assertEquals(2, starts.get())
    }

    @Test
    fun diktatKommtVorDemNaechstenStueck() {
        val folge = CopyOnWriteArrayList<String>()
        val erstes = CountDownLatch(1)
        val weiter = CountDownLatch(1)
        val d = bereit(dienst {
            if (erstes.count > 0) { erstes.countDown(); weiter.await(10, TimeUnit.SECONDS) }
            "x"
        })
        val lang = Thread { d.abschreiben(ton(ms = 100_000)); folge += "abschrift" }.apply { start() }
        assertTrue(erstes.await(10, TimeUnit.SECONDS))
        val eilig = Thread { d.abschreiben(ton(), eilig = true); folge += "diktat" }.apply { start() }
        Thread.sleep(200)
        weiter.countDown()
        lang.join(10_000)
        eilig.join(10_000)
        assertEquals(listOf("diktat", "abschrift"), folge.toList())
    }

    // --- Abschriften

    private class Quelle : Sprachquelle {
        val da = CopyOnWriteArrayList<Sprachposten>()
        val datei = Opus.Schreiber(48_000).run {
            schreiben(ShortArray(72_000) { (sin(2 * PI * 440 * it / 48_000) * 8000).toInt().toShort() })
            fertig()
        }
        override fun neueste(ab: Long) = da.filter { it.eingang >= ab }
        override fun gibtEs(konto: String, kennung: Nachrichtenkennung) = da.any { it.konto == konto && it.kennung == kennung }
        override fun bytes(konto: String, kennung: Nachrichtenkennung) = datei.copyOf()
    }

    private val jetzt = 100 * Abschriften.ALTER_MS
    private fun posten(alter: Long = 0) = Sprachposten("konto", Nachrichtenkennung.neu(), jetzt - alter)
    private fun abschriften(q: Quelle, d: Sprachdienst) = Abschriften(q, ablage, d, { n, _ -> log += n }, { jetzt }, sammelnMs = 5).also { offen += it }

    @Test
    fun neueVonSelbstAlteNurAufWunsch() {
        val q = Quelle()
        val neu = posten().also { q.da += it }
        val alt = posten(alter = 2 * Abschriften.ALTER_MS).also { q.da += it }
        val a = abschriften(q, bereit(dienst()))
        a.anstossen()
        warten { a.stand.value.texte[neu.schluessel] == "hallo welt" }
        assertFalse(alt.schluessel in a.stand.value.texte)
        a.abschreiben(alt)
        warten { alt.schluessel in a.stand.value.texte }
        warten { a.stand.value.offen.isEmpty() }
        // Der nächste Start liest beide aus der Ablage, ohne neu zu rechnen.
        val nachher = abschriften(q, dienst(engine = null))
        warten { nachher.stand.value.texte.size == 2 }
        assertFalse("hallo" in nachher.stand.value.toString())
    }

    @Test
    fun geloeschteNachrichtNimmtIhrenTextMit() {
        val q = Quelle()
        val n = posten().also { q.da += it }
        val a = abschriften(q, bereit(dienst()))
        a.anstossen()
        warten { n.schluessel in a.stand.value.texte }
        q.da.clear()
        a.anstossen()
        warten { a.stand.value.texte.isEmpty() }
        assertEquals(emptyList(), ablage.schluessel(Abschriften.PRAEFIX))
    }

    @Test
    fun waehrendDesAbschreibensGeloeschtHinterlaesstNichts() {
        val q = Quelle()
        val n = posten().also { q.da += it }
        val a = abschriften(q, bereit(dienst { q.da.clear(); "geheim" }))
        a.anstossen()
        warten { "ABSCHRIFT_GESCHEITERT" in log }
        assertFalse(n.schluessel in a.stand.value.texte)
        assertEquals(emptyList(), ablage.schluessel(Abschriften.PRAEFIX))
    }

    @Test
    fun gescheitertesNurAufWunschNochEinmal() {
        val q = Quelle()
        val n = posten().also { q.da += it }
        val d = bereit(dienst())
        val gut = q.datei.copyOf()
        q.datei.fill(0)
        val a = abschriften(q, d)
        a.anstossen()
        warten { n.schluessel in a.stand.value.gescheitert }
        gut.copyInto(q.datei)
        a.abschreiben(n)
        warten { a.stand.value.texte[n.schluessel] == "hallo welt" }
        assertTrue(a.stand.value.gescheitert.isEmpty())
    }

    @Test
    fun modellWaehrendDerAbschriftEntferntIstKeinFehlschlag() {
        val q = Quelle()
        val n = posten().also { q.da += it }
        val rechnet = CountDownLatch(1)
        val weiter = CountDownLatch(1)
        // Das beendete Programm antwortet nicht mehr.
        val d = bereit(dienst { rechnet.countDown(); weiter.await(10, TimeUnit.SECONDS); throw IllegalStateException("beendet") })
        val a = abschriften(q, d)
        a.anstossen()
        assertTrue(rechnet.await(10, TimeUnit.SECONDS))
        d.entfernen()
        // Der Nachbau endet erst, wenn die laufende Anfrage durch ist: nur auf den Beginn des Beendens warten.
        warten("Beenden") { "PROGRAMM_ZU" in log }
        weiter.countDown()
        warten("Entfernt") { "SPRACHMODELL_ENTFERNT" in log }
        warten("Ruhe") { a.stand.value.offen.isEmpty() }
        assertFalse(n.schluessel in a.stand.value.gescheitert)
    }

    @Test
    fun textDerSichNichtSpeichernLaesstRechnetNichtImmerNeu() {
        val q = Quelle()
        val n = posten().also { q.da += it }
        val gerechnet = AtomicInteger()
        val d = bereit(dienst { gerechnet.incrementAndGet(); "x" })
        val voll = object : Ablage by ablage {
            override fun schreiben(schluessel: String, wert: ByteArray) = throw IOException("voll")
        }
        val a = Abschriften(q, voll, d, { name, _ -> log += name }, { jetzt }, sammelnMs = 5).also { offen += it }
        repeat(4) { a.anstossen(); Thread.sleep(300) }
        assertEquals(1, gerechnet.get())
        assertTrue(n.schluessel in a.stand.value.gescheitert)
        assertTrue(a.stand.value.offen.isEmpty())
    }

    @Test
    fun geloeschterTextWartetNichtAufDieGanzeSchlange() {
        val q = Quelle()
        val posten = List(3) { posten(alter = it.toLong()).also { p -> q.da += p } }
        val gerechnet = AtomicInteger()
        var nochDa: Boolean? = null
        val a = abschriften(q, bereit(dienst {
            when (gerechnet.incrementAndGet()) {
                2 -> q.da -= posten[0]
                3 -> nochDa = ablage.schluessel(Abschriften.PRAEFIX).any { it.endsWith(posten[0].schluessel) }
            }
            "x"
        }))
        a.anstossen()
        warten { gerechnet.get() == 3 && a.stand.value.offen.isEmpty() }
        assertEquals(false, nochDa)
    }

    // --- Diktat

    @Test
    fun ohneMikrofonSagtEsDasDiktatVonSelbst() {
        val k = Diktat(bereit(dienst()), {}, aufnehmen = { p, v, a -> Aufnahme(p, v, a, mikrofon = { throw LineUnavailableException() }) })
        k.beginnen()
        warten { k.stand.value == Diktatstand.Ruhe }
        assertTrue("Kein Mikrofon" in k.hinweis.value)
    }

    private fun mikrofon(rate: Int): TargetDataLine {
        var t = 0
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TargetDataLine::class.java)) { _, m, a ->
            when (m.name) {
                "available" -> { Thread.sleep(2); 2 * rate / 20 }
                "read" -> {
                    val b = a[0] as ByteArray
                    val n = (a[2] as Int) / 2
                    for (i in 0 until n) {
                        val p = (sin(2 * PI * 440 * t++ / rate) * 8000).toInt()
                        b[2 * i] = p.toByte()
                        b[2 * i + 1] = (p shr 8).toByte()
                    }
                    2 * n
                }
                "isOpen", "isRunning" -> true
                else -> null
            }
        } as TargetDataLine
    }

    private fun diktat(d: Sprachdienst, texte: MutableList<String>) = Diktat(d, { texte += it }, aufnehmen = { p, v, a -> Aufnahme(p, v, a, mikrofon = { f -> mikrofon(f.sampleRate.toInt()) }) })

    @Test
    fun diktatGibtTextErstNachFertig() {
        val texte = CopyOnWriteArrayList<String>()
        val k = diktat(bereit(dienst()), texte)
        k.beginnen()
        warten { (k.stand.value as? Diktatstand.Hoert)?.let { it.ms > 1_200 } ?: false }
        assertEquals(emptyList(), texte.toList())
        k.fertig()
        warten { k.stand.value == Diktatstand.Ruhe }
        warten { texte.toList() == listOf("hallo welt") }
        assertEquals("", k.hinweis.value)
    }

    @Test
    fun verworfenesDiktatSchreibtNichtsMehr() {
        val texte = CopyOnWriteArrayList<String>()
        val rechnet = CountDownLatch(1)
        val weiter = CountDownLatch(1)
        val k = diktat(bereit(dienst { rechnet.countDown(); weiter.await(10, TimeUnit.SECONDS); "zu spät" }), texte)
        k.beginnen()
        warten { (k.stand.value as? Diktatstand.Hoert)?.let { it.ms > 1_200 } ?: false }
        k.fertig()
        assertTrue(rechnet.await(10, TimeUnit.SECONDS))
        k.verwerfen()
        weiter.countDown()
        Thread.sleep(300)
        assertEquals(emptyList(), texte.toList())
        assertEquals(Diktatstand.Ruhe, k.stand.value)
    }

    @Test
    fun zuKurzesDiktatSagtEs() {
        val k = diktat(bereit(dienst()), ArrayList())
        k.beginnen()
        k.fertig()
        warten { k.stand.value == Diktatstand.Ruhe }
        assertTrue("zu kurz" in k.hinweis.value)
    }
}

class AbschrifttextTest {
    @Test
    fun schneidetInDerPause() {
        // 10 s laut, mit einer Pause von 8,0 bis 8,4 s.
        val p = ShortArray(160_000) { if (it in 128_000 until 134_400) 0 else if (it % 2 == 0) 5000 else -5000 }
        val s = Abschrifttext.stuecke(Ton(p, 16_000), 9_000)
        assertEquals(2, s.size)
        assertTrue(s[0].proben.size in 128_000..134_400, "${s[0].proben.size}")
        assertEquals(160_000, s.sumOf { it.proben.size })
    }

    @Test
    fun textWirdGesaeubert() {
        assertEquals("Hallo Mia, bis gleich.", Abschrifttext.zusammen(listOf(" Hallo\nMia, [Musik]", "", " bis  gleich. *Lachen*\n")))
        assertEquals("", Abschrifttext.zusammen(listOf(" .\n", " Untertitel der Amara.org-Community\n", "Untertitelung des ZDF, 2020")))
        assertEquals("", Abschrifttext.zusammen(listOf("Untertitel im Auftrag des ZDF für funk, 2017", "Untertitelung. BR 2018", "Untertitel von Amara.org")))
        assertEquals("Untertitel beim ZDF gehen nicht", Abschrifttext.zusammen(listOf("Untertitel beim ZDF gehen nicht")))
        assertEquals("Untertitel der ZDF Mediathek sind kaputt.", Abschrifttext.zusammen(listOf("Untertitel der ZDF Mediathek sind kaputt.")))
        assertEquals("Untertitel im ZDF sind gut, sagt Papa, und die will er heute Abend auch noch einmal anschauen.", Abschrifttext.zusammen(listOf("Untertitel im ZDF sind gut, sagt Papa, und die will er heute Abend auch noch einmal anschauen.")))
    }

    @Test
    fun diktatHintermText() {
        assertEquals("Hallo", Abschrifttext.imFeld("", "hallo"))
        assertEquals("Hallo Mia", Abschrifttext.imFeld("Hallo", "Mia"))
        assertEquals("Hallo\nMia", Abschrifttext.imFeld("Hallo\n", "Mia"))
        assertEquals("Hallo", Abschrifttext.imFeld("Hallo", " "))
    }
}
