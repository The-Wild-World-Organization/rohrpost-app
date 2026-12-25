package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.unit.Density
import de.m3n5ch.rohrpost.desktop.anruf.Anrufphase
import de.m3n5ch.rohrpost.desktop.anruf.Videobild
import de.m3n5ch.rohrpost.desktop.beispiel.Beispieldaten
import de.m3n5ch.rohrpost.desktop.beispiel.Beispielseite
import de.m3n5ch.rohrpost.desktop.beispiel.beispieltelefon
import de.m3n5ch.rohrpost.desktop.sprache.Ton
import de.m3n5ch.rohrpost.desktop.sprache.Wiedergabe
import de.m3n5ch.rohrpost.desktop.sprache.abspieler
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Die Demoansicht für die Store-Prüfung: Inhalt, nachgestellter Anruf, kein Netz, keine Platte. Zeichnet Bilder nach build/vorschau/. */
class BeispielTest {
    /**
     * Schreibt jedes Ziel mit, das Java in diesem Prozess erreichen will: `Socket`, `HttpClient`, `HttpURLConnection` und
     * OkHttp fragen alle zuerst den [ProxySelector]. Verbunden wird nie, der Umweg führt ins Leere.
     */
    private class Netzwaechter : ProxySelector() {
        val ziele = CopyOnWriteArrayList<String>()

        override fun select(uri: URI): List<Proxy> {
            ziele += uri.toString()
            return listOf(Proxy(Proxy.Type.SOCKS, InetSocketAddress(InetAddress.getLoopbackAddress(), 1)))
        }

        override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) = Unit
    }

    private val waechter = Netzwaechter()
    private val vorher: ProxySelector? = ProxySelector.getDefault()

    @BeforeTest
    fun netzBewachen() = ProxySelector.setDefault(waechter)

    @AfterTest
    fun keinNetz() {
        ProxySelector.setDefault(vorher)
        assertEquals(emptyList(), waechter.ziele.toList(), "Die Demoansicht darf nicht ins Netz")
    }

    /** Der Wächter taugt nur, wenn er einen Versuch auch bemerkt. */
    @Test
    fun der_waechter_bemerkt_jeden_versuch() {
        assertFailsWith<IOException> { Socket("192.0.2.1", 443).close() }
        assertEquals(1, waechter.ziele.size)
        assertFailsWith<IOException> { HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI("https://192.0.2.1/")).build(), HttpResponse.BodyHandlers.discarding()) }
        assertTrue(waechter.ziele.size > 1)
        waechter.ziele.clear()
    }

    private fun warten(was: String, sekunden: Int = 10, bis: () -> Boolean) {
        val ende = System.nanoTime() + sekunden * 1_000_000_000L
        while (!bis()) {
            assertTrue(System.nanoTime() < ende, "Nicht eingetreten: $was")
            Thread.sleep(10)
        }
    }

    @Test
    fun zeigt_chats_gruppe_foto_sprache_und_abstimmung() = Beispieldaten.post().use { post ->
        val gespraeche = post.verlauf.gespraeche()
        assertEquals(4, gespraeche.size)
        assertEquals(1, gespraeche.count { it.gruppe != null })
        assertTrue(gespraeche.all { it.name in Beispieldaten.NAMEN })
        val alle = gespraeche.flatMap { post.verlauf.nachrichten(it.konto) }
        assertTrue(alle.map { it.art }.containsAll(listOf(Nachrichtenart.TEXT, Nachrichtenart.ANHANG, Nachrichtenart.ANRUF, Nachrichtenart.ABSTIMMUNG, Nachrichtenart.KONTAKTKARTE)))
        val foto = alle.first { it.anhang?.art == "image/png" }
        assertEquals(960, Image.makeFromEncoded(post.anhangBytes(foto.gespraech, foto.kennung)).width)
        val sprache = alle.first { it.sprache }
        val ton = Ton.aus(post.anhangBytes(sprache.gespraech, sprache.kennung))
        assertTrue(ton.dauerMs in Beispieldaten.MELODIE_MS - 100..Beispieldaten.MELODIE_MS + 100)
    }

    @Test
    fun der_anruf_klingelt_verbindet_und_steht_im_verlauf() = Beispieldaten.post().use { post ->
        beispieltelefon(post).use { telefon ->
            val bild = AtomicReference<Videobild>()
            val eigenes = AtomicReference<Videobild>()
            telefon.beiBild = bild::set
            telefon.beiEigenemBild = eigenes::set
            val vorher = post.verlauf.nachrichten(Beispieldaten.MIA).size
            telefon.anrufen(Beispieldaten.MIA, video = true)
            warten("klingelt") { telefon.stand?.phase == Anrufphase.KLINGELT_DORT }
            warten("läuft") { telefon.stand?.phase == Anrufphase.LAEUFT }
            warten("Bilder") { bild.get() != null && eigenes.get() != null }
            telefon.auflegen()
            warten("vorbei") { telefon.stand?.phase == Anrufphase.VORBEI }
            warten("Vermerk") { post.verlauf.nachrichten(Beispieldaten.MIA).size == vorher + 1 }
            val n = post.verlauf.nachrichten(Beispieldaten.MIA).last()
            assertEquals(Anrufausgang.GESPROCHEN, n.anruf?.ausgang)
        }
    }

    @Test
    fun ein_link_fragt_das_netz_nicht() = Beispieldaten.post().use { post ->
        val n = post.schreiben(Beispieldaten.MIA, "Schau mal: https://beispiel.invalid/seite")
        vorschauHolen(post, Beispieldaten.MIA, n.kennung, n.text!!) { fail("Die Demoansicht holt keine Seite") }
    }

    private class Buehne(breite: Int = 1200, hoehe: Int = 800, dunkel: Boolean = false, inhalt: @Composable () -> Unit) : AutoCloseable {
        /**
         * Alles in der Szene läuft auf dem AWT-Faden ([aufDemAwtFaden]), wie im Programm auf dem Faden der Oberfläche. Ab Werk nimmt
         * [ImageComposeScene] `Unconfined`: Dann geht es nach `withContext(Dispatchers.IO)` im Hintergrundfaden weiter, und
         * zwei Fäden zeichnen zugleich.
         */
        private val faden = object : CoroutineDispatcher() {
            private val wartend = ConcurrentLinkedQueue<Runnable>()
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                wartend += block
            }

            fun leeren() {
                while (true) (wartend.poll() ?: return).run()
            }
        }
        private val szene = aufDemAwtFaden {
            ImageComposeScene(breite, hoehe, Density(1f), coroutineContext = faden) {
                RohrpostThema(dunkel = dunkel) { Box(Modifier.fillMaxSize().background(LocalFarben.current.grund)) { inhalt() } }
            }
        }
        private var zeit = 0L

        fun bild(): ByteArray = aufDemAwtFaden {
            zeit += 100_000_000
            faden.leeren()
            szene.render(zeit).encodeToData(EncodedImageFormat.PNG)!!.bytes
        }

        /** Zeichnet weiter, bis sich eine halbe Sekunde nichts mehr ändert, Hintergrundarbeit braucht echte Zeit. */
        fun ruhig(): ByteArray {
            var alt = bild()
            var gleich = 0
            repeat(200) {
                Thread.sleep(25)
                val neu = bild()
                gleich = if (neu.contentEquals(alt)) gleich + 1 else 0
                alt = neu
                if (gleich >= 20) return alt
            }
            return alt
        }

        fun klick(x: Int, y: Int) {
            val stelle = Offset(x.toFloat(), y.toFloat())
            for (art in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) {
                aufDemAwtFaden { szene.sendPointerEvent(art, stelle) }
                bild()
            }
        }

        @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
        fun tippen(text: String) = aufDemAwtFaden {
            for (z in text) szene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, z.code, nativeEvent = getippt(z)))
        }

        /** Das Ereignis, das AWT für ein geschriebenes Zeichen schickt, daran erkennt das Eingabefeld Text. */
        private fun getippt(z: Char) =
            java.awt.event.KeyEvent(object : java.awt.Component() {}, java.awt.event.KeyEvent.KEY_TYPED, 0, 0, java.awt.event.KeyEvent.VK_UNDEFINED, z)

        override fun close() = aufDemAwtFaden { szene.close() }
    }

    private fun ablegen(name: String, bild: ByteArray) {
        assertTrue(bild.size > 10_000, "$name ist leer")
        File("build/vorschau").apply { mkdirs() }.resolve("beispiel-$name.png").writeBytes(bild)
    }

    /** Alles unter dem Datenordner mit Größe und Zeit. Die Demoansicht darf daran nichts ändern. */
    private fun platte(): List<String> =
        datenordner().toFile().walkTopDown().filter { it.isFile }.map { "${it.path} ${it.length()} ${it.lastModified()}" }.sorted().toList()

    @Test
    fun laesst_sich_ansehen_und_schreibt_nichts_auf_die_platte() {
        val vorher = platte()
        var einstellungen: Einstellungen? = null
        val offen = mutableStateOf(true)
        Buehne { if (offen.value) Beispielseite({}, { einstellungen = it }) { offen.value = false } }.use { b ->
            ablegen("chats", b.ruhig())
            assertTrue(logbuch.ruht)
            // Schreiben und abschicken: Die eigene Nachricht und die feste Antwort erscheinen.
            b.klick(800, 738)
            b.tippen("Gern!")
            b.ruhig()
            b.klick(1131, 742)
            Thread.sleep(4_500)
            ablegen("geschrieben", b.ruhig())
            for ((name, y) in listOf("gruppe" to 229, "noah" to 301, "lena" to 373)) {
                b.klick(300, y)
                ablegen(name, b.ruhig())
            }
            logbuch.schreiben("DARF_NICHT_ERSCHEINEN")
            for ((name, y) in listOf("personen" to 220, "neuigkeiten" to 280)) {
                b.klick(44, y)
                ablegen(name, b.ruhig())
            }
            b.klick(44, 760)
            ablegen("einstellungen", b.ruhig())
            assertNotNull(einstellungen)
            // „Beispiel beenden“ rechts oben: Danach ist alles vergessen, und das Log schreibt wieder.
            b.klick(1100, 24)
            b.ruhig()
            assertFalse(offen.value, "Beispiel beenden wirkt nicht")
            assertNull(einstellungen)
            assertFalse(logbuch.ruht)
        }
        assertEquals(vorher, platte())
    }

    @Test
    fun auch_nach_hintergrundarbeit_zeichnet_nur_ein_faden() {
        val faeden = CopyOnWriteArrayList<Thread>()
        Buehne { LaunchedEffect(Unit) { repeat(20) { withContext(Dispatchers.IO) { Thread.sleep(2) }; faeden += Thread.currentThread() } } }.use { it.ruhig() }
        assertEquals(20, faeden.size)
        assertEquals(setOf(aufDemAwtFaden { Thread.currentThread() }), faeden.toSet())
    }

    /** Compose meldet Lagen verzögert über den AWT-Faden. Zeichnet ein anderer, arbeiten zwei zugleich an der Szene. */
    @Test
    fun auch_verzoegerte_lagemeldungen_kommen_auf_dem_faden_des_zeichnens() {
        val zeichner = CopyOnWriteArrayList<Thread>()
        val melder = CopyOnWriteArrayList<Thread>()
        Buehne {
            Box(
                Modifier.fillMaxSize()
                    .layout { messbar, grenzen -> zeichner += Thread.currentThread(); messbar.measure(grenzen).let { layout(it.width, it.height) { it.place(0, 0) } } }
                    .onLayoutRectChanged(throttleMillis = 0, debounceMillis = 20) { melder += Thread.currentThread() },
            )
        }.use { b ->
            b.ruhig()
            warten("Lagemeldung") { b.bild(); melder.isNotEmpty() }
        }
        assertEquals(zeichner.toSet(), melder.toSet())
    }

    @Test
    fun beim_beenden_verstummt_eine_sprachnachricht() {
        val offen = mutableStateOf(true)
        Buehne { if (offen.value) Beispielseite({}, {}) { offen.value = false } }.use { b ->
            b.ruhig()
            val ton = Ton(ShortArray(8_000 * 60) { 1 }, 8_000)
            abspieler.spielen("beispiel/ton", ton)
            b.klick(1100, 24)
            b.ruhig()
            assertFalse(offen.value, "Beispiel beenden wirkt nicht")
            assertEquals(Wiedergabe(), abspieler.stand.value)
            assertTrue(ton.proben.all { it == 0.toShort() }, "Der Ton liegt noch im Speicher")
        }
    }

    @Test
    fun die_kopplung_pausiert_auch_mit_laufender_anfrage() = runBlocking {
        val ruht = mutableStateOf(true)
        fun schalten(an: Boolean) {
            ruht.value = an
            Snapshot.sendApplyNotifications()
        }
        var begonnen = false
        val antwort = CompletableDeferred<String>()
        val schritt = async { ausserBeispiel({ ruht.value }) { begonnen = true; antwort.await() } }
        repeat(5) { yield() }
        assertFalse(begonnen, "Im Beispiel beginnt keine Anfrage")
        schalten(false)
        repeat(5) { yield() }
        assertTrue(begonnen)
        // Die Anfrage läuft, da geht das Beispiel wieder auf: Ihr Ergebnis wartet, bis es zu ist, und geht nicht verloren.
        schalten(true)
        antwort.complete("gekoppelt")
        repeat(5) { yield() }
        assertFalse(schritt.isCompleted, "Das Ergebnis wirft niemanden aus dem Beispiel")
        schalten(false)
        assertEquals("gekoppelt", schritt.await())
    }

    @Test
    fun dunkel_laesst_sich_zeichnen() = Buehne(dunkel = true) { Beispielseite({}, {}) {} }.use { ablegen("chats-dunkel", it.ruhig()) }

    @Test
    fun die_koppelseite_bietet_das_beispiel_an() {
        var gewuenscht = false
        Buehne { Einrichten(SpeicherAblage(), {}, ruht = true, beispiel = { gewuenscht = true }) { fail("Hier koppelt niemand") } }.use { b ->
            ablegen("koppelseite", b.ruhig())
            b.klick(505, 422)
            assertTrue(gewuenscht, "„Beispiel ansehen“ wirkt nicht")
        }
    }
}
