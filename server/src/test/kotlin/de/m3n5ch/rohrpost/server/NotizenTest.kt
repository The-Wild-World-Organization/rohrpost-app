package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Loeschart
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Zustand
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.ServerSocket
import okhttp3.OkHttpClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Notizen: das Gespräch mit dem eigenen Konto. Echter Server, echter Briefträger, erfundene Namen. */
class NotizenTest {
    private val server = Testserver()
    private val port = ServerSocket(0).use { it.localPort }
    private val adresse = "http://127.0.0.1:$port"
    private val engine: EmbeddedServer<*, *> = embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val offen = mutableListOf<Brieftraeger>()
    private val handy = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.also { offen += it }
    private val pcAblage = SpeicherAblage()

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private var anschluss = 0

    /** Jeder PC kommt von einem anderen Anschluss, sonst greift die Kopplungsbremse. */
    private fun koppeln(ablage: SpeicherAblage = pcAblage): Brieftraeger {
        val ip = "198.51.100.${++anschluss}"
        val client = OkHttpClient.Builder().addInterceptor { it.proceed(it.request().newBuilder().header("CF-Connecting-IP", ip).build()) }.build()
        val sitzung = Brieftraeger.koppeln(ablage, adresse, "PC", client)
        handy.geraetKoppeln(sitzung.text)
        return assertNotNull(sitzung.warten()).also { offen += it }
    }

    private fun warten(bedingung: () -> Boolean) {
        val ende = System.nanoTime() + 10_000_000_000
        while (!bedingung()) {
            assertTrue(System.nanoTime() < ende, "dauert zu lange")
            Thread.sleep(10)
        }
    }

    private val ich get() = handy.adresse.konto

    @Test
    fun ohneZweitesGeraetBleibtDieNotizAufDemHandy() {
        val n = handy.schreiben(ich, "Milch kaufen")
        assertTrue(handy.zustellen())
        assertEquals(Zustand.GELESEN, handy.verlauf.nachricht(ich, n.kennung)!!.zustand)
        assertEquals(listOf(ich), handy.verlauf.gespraeche().map { it.konto })
        // Reaktionen gibt es in den Notizen nicht, auch nicht im Menü am PC.
        assertFalse(handy.kannReagieren(handy.verlauf.nachricht(ich, n.kennung)!!))
    }

    @Test
    fun notizKommtAmPcAnUndZurueck() {
        val pc = koppeln()
        handy.verbinden()
        pc.verbinden()
        val n = handy.schreiben(ich, "Vom Handy")
        warten { pc.verlauf.nachricht(ich, n.kennung) != null }
        assertEquals(Zustand.GELESEN, pc.verlauf.nachricht(ich, n.kennung)!!.zustand)
        val zurueck = pc.schreiben(ich, "Vom PC")
        warten { handy.verlauf.nachricht(ich, zurueck.kennung) != null }
        assertEquals(0, handy.verlauf.gespraech(ich).ungelesen)
        pc.bearbeiten(ich, zurueck.kennung, "Vom PC, geändert")
        warten { handy.verlauf.nachricht(ich, zurueck.kennung)!!.text == "Vom PC, geändert" }
        handy.loeschen(ich, n.kennung, fuerAlle = true)
        warten { pc.verlauf.nachricht(ich, n.kennung)!!.geloescht == Loeschart.FUER_ALLE }
    }

    @Test
    fun anhangKommtAmPcAn() {
        val pc = koppeln()
        handy.verbinden()
        pc.verbinden()
        val daten = ByteArray(1000) { it.toByte() }
        val n = handy.anhangSenden(ich, daten.inputStream(), daten.size.toLong(), "application/pdf", "zettel.pdf", 0, null, null)
        warten { pc.verlauf.nachricht(ich, n.kennung) != null }
        assertEquals("zettel.pdf", pc.verlauf.nachricht(ich, n.kennung)!!.anhang?.name)
    }
}
