package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Loeschauftrag
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.PcAbmeldung
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Verbindung
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.ServerSocket
import okhttp3.OkHttpClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Das Handy meldet einen PC ab, der löscht sich nur auf dessen Auftrag. Echter Server, echter Briefträger, erfundene Namen. */
class FernabmeldungTest {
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

    private fun auftraege(): Int = server.db.transaktion { v ->
        v.prepareStatement("SELECT COUNT(*) FROM abmeldungen").use { a -> a.executeQuery().use { it.next(); it.getInt(1) } }
    }

    private fun warten(bedingung: () -> Boolean) {
        val ende = System.nanoTime() + 10_000_000_000
        while (!bedingung()) {
            assertTrue(System.nanoTime() < ende, "dauert zu lange")
            Thread.sleep(10)
        }
    }

    /** Der PC nimmt einen Verlauf nur vom Handy an, dieser Weg muss offen bleiben. */
    @Test
    fun verlaufVomHandyKommtAufDemPcAn() {
        val mia = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(handy.einladen("Mia").zuText()), "Mia").also { offen += it }
        assertTrue(mia.zustellen())
        handy.abholen()
        val n = handy.schreiben(mia.adresse.konto, "Vor dem Koppeln")
        assertTrue(handy.zustellen())
        val pc = koppeln()
        handy.verbinden()
        pc.verbinden()
        warten {
            pc.verlauf.nachricht(mia.adresse.konto, n.kennung) != null
        }
    }

    @Test
    fun verbundenerPcErfaehrtEsUndFindetDenAuftrag() {
        val pc = koppeln()
        pc.verbinden()
        warten { pc.verbindung == Verbindung.VERBUNDEN }
        assertEquals(PcAbmeldung.LOESCHT_SICH, handy.pcAbmelden(pc.adresse.geraet))
        warten { pc.verbindung == Verbindung.ABGEMELDET }
        assertFalse(pc.loeschauftragLiegtVor)
        assertEquals(Loeschauftrag.JA, pc.loeschauftragHolen())
        assertEquals(emptyList(), handy.gekoppeltePcs())
        // Bestätigt: Der Server hat nichts mehr dazu.
        pc.loeschauftragErledigen()
        assertEquals(0, auftraege())
    }

    @Test
    fun auftragUeberstehtDenAbsturzVorDemLoeschen() {
        val pc = koppeln()
        handy.pcAbmelden(pc.adresse.geraet)
        assertEquals(Loeschauftrag.JA, pc.loeschauftragHolen())
        pc.beenden()
        // Neu geöffnet: Derselbe Umschlag ließe sich kein zweites Mal öffnen, die Ablage weiß es noch.
        val wieder = assertNotNull(Brieftraeger.oeffnen(pcAblage)).also { offen += it }
        assertTrue(wieder.loeschauftragLiegtVor)
        assertEquals(Loeschauftrag.JA, wieder.loeschauftragHolen())
    }

    @Test
    fun unbekanntBeimServerIstKeinAuftrag() {
        val pc = koppeln()
        // Etwa nach dem Zurückspielen einer alten Sicherung: Der Server kennt den PC nicht, niemand hat ihn abgemeldet.
        server.dienst.speicher.geraetEntfernen(pc.adresse.konto, pc.adresse.geraet)
        assertEquals(Loeschauftrag.NEIN, pc.loeschauftragHolen())
        assertFalse(pc.loeschauftragLiegtVor)
    }

    @Test
    fun angemeldeterPcBekommtKeinen() {
        assertEquals(Loeschauftrag.NEIN, koppeln().loeschauftragHolen())
    }

    @Test
    fun derServerAlleinKannNichtsLoeschenLassen() {
        val pc = koppeln()
        // Ein untergeschobener Umschlag, den nicht das Handy verschlüsselt hat.
        val registrierung = server.dienst.speicher.geraeteMitSchluesseln(pc.adresse.konto).single { it.first == pc.adresse.geraet }.second
        val falsch = Eingangsumschlag(pc.adresse.geraet, registrierung, 1, ByteArray(200) { it.toByte() })
        assertEquals(Speicher.Abmeldeergebnis.Abgemeldet, server.dienst.speicher.geraetAbmelden(pc.adresse.konto, falsch, server.jetzt))
        assertEquals(Loeschauftrag.NEIN, pc.loeschauftragHolen())
        assertFalse(pc.loeschauftragLiegtVor)
    }

    @Test
    fun auftragDesEinenPcsGiltNichtFuerDenNaechstenMitDerselbenNummer() {
        val alt = koppeln()
        assertEquals(PcAbmeldung.LOESCHT_SICH, handy.pcAbmelden(alt.adresse.geraet))
        val neu = koppeln(SpeicherAblage())
        assertEquals(alt.adresse, neu.adresse)
        assertEquals(Loeschauftrag.NEIN, neu.loeschauftragHolen())
        assertEquals(Loeschauftrag.JA, alt.loeschauftragHolen())
        // Und der neue lässt sich mit eigener Sitzung ebenso abmelden.
        assertEquals(PcAbmeldung.LOESCHT_SICH, handy.pcAbmelden(neu.adresse.geraet))
        assertEquals(Loeschauftrag.JA, neu.loeschauftragHolen())
    }

    @Test
    fun ohneServerFragtDerPcSpaeterNochEinmal() {
        val pc = koppeln()
        handy.pcAbmelden(pc.adresse.geraet)
        engine.stop(0, 0)
        assertEquals(Loeschauftrag.SPAETER, pc.loeschauftragHolen())
        assertEquals(Netzfehlerart.KEIN_NETZ, assertFailsWith<Netzfehler> { handy.pcAbmelden(2) }.art)
    }

    @Test
    fun halbGekoppelterPcHatNichtsZuLoeschen() {
        val sitzung = Brieftraeger.koppeln(SpeicherAblage(), adresse, "PC")
        val nummer = handy.geraetKoppeln(sitzung.text)
        assertFalse(handy.gekoppeltePcs().single().fertig)
        assertEquals(PcAbmeldung.OHNE_CHATS, handy.pcAbmelden(nummer))
        assertEquals(emptyList(), handy.gekoppeltePcs())
        assertEquals(0, auftraege())
    }

    @Test
    fun auftraegeVerfallenUndSindJeKontoBegrenzt() {
        val konto = handy.adresse.konto
        repeat(Speicher.ABMELDUNGEN_MAX + 1) { i ->
            server.jetzt += 1
            val pc = koppeln(SpeicherAblage())
            handy.pcAbmelden(pc.adresse.geraet)
            pc.beenden()
            assertEquals(minOf(i + 1, Speicher.ABMELDUNGEN_MAX), auftraege())
        }
        server.jetzt += Speicher.ABMELDUNG_MS
        server.dienst.speicher.aufraeumen(server.jetzt)
        assertEquals(1, auftraege())
        server.jetzt += 1
        server.dienst.speicher.aufraeumen(server.jetzt)
        assertEquals(0, auftraege())
        assertNull(server.dienst.speicher.loeschauftrag(konto, 2, Zugang.zufall()))
    }

    @Test
    fun derNeuesteAuftragBleibtAuchInDerselbenMillisekunde() {
        repeat(Speicher.ABMELDUNGEN_MAX + 3) {
            val pc = koppeln(SpeicherAblage())
            assertEquals(PcAbmeldung.LOESCHT_SICH, handy.pcAbmelden(pc.adresse.geraet))
            assertEquals(Loeschauftrag.JA, pc.loeschauftragHolen())
            pc.beenden()
        }
        assertEquals(Speicher.ABMELDUNGEN_MAX, auftraege())
    }

    @Test
    fun alsNachrichtLoeschtDerAuftragNichts() = mitServer { _ ->
        val h = Handy.erstkonto(client)
        val pc = Handy.gekoppelt(client, h)
        h.senden(h.adresse.konto, Inhalt.Geraeteloeschung(Nachrichtenkennung.neu(), 1))
        // Er kommt an wie jede Steuerung, der Briefträger übergeht ihn (siehe Kern).
        assertTrue(pc.abholen().single() is Inhalt.Geraeteloeschung)
    }

    @Test
    fun einPcDarfNurSichSelbstAbmeldenUndDasKontoNichtAnfassen() = mitServer { server ->
        val h = Handy.erstkonto(client)
        val pc = Handy.gekoppelt(client, h)
        val zwei = Handy.gekoppelt(client, h)
        val a = pc.anmeldung
        val b64 = base64url(Zugang.zufall())
        assertEquals(403, client.loeschen("/v1/geraete/1", a))
        assertEquals(403, client.loeschen("/v1/geraete/3", a))
        // Auch das Handy selbst lässt sich nicht austragen, sonst hätte das Konto keins mehr.
        assertEquals(403, client.loeschen("/v1/geraete/1", h.anmeldung))
        assertEquals(403, client.json("POST", "/v1/geraete/3/abmelden", Umschlag(3, 1, 1, ByteArray(10)), a).status.value)
        assertEquals(400, client.json("POST", "/v1/geraete/1/abmelden", Umschlag(1, 1, 1, ByteArray(10)), h.anmeldung).status.value)
        assertEquals(403, client.loeschen("/v1/konto", a))
        assertEquals(403, client.json("POST", "/v1/einladungen", EinladungAnlegen(null), a).status.value)
        assertEquals(403, client.json("PUT", "/v1/kopplungen/$b64", KopplungAntwort(byteArrayOf(1)), a).status.value)
        assertEquals(403, client.holen("/v1/anfragen", a).status.value)
        assertEquals(403, client.loeschen("/v1/anfragen/wort", a))
        assertEquals(403, client.loeschen("/v1/anfragen/1", a))
        assertEquals(403, client.holen("/v1/sicherung", a).status.value)
        assertEquals(403, client.holen("/v1/sicherung/anhaenge", a).status.value)
        assertEquals(403, client.loeschen("/v1/sicherung/anhaenge/${"0".repeat(64)}", a))
        // Alles steht noch, und sich selbst darf er abmelden.
        assertEquals(listOf(1, 2, 3), server.dienst.speicher.eigeneGeraete(h.adresse.konto).map { it.geraet })
        assertEquals(204, client.loeschen("/v1/geraete/2", a))
        assertEquals(200, client.holen("/v1/nachrichten", zwei.anmeldung).status.value)
    }

    @Test
    fun veralteteRegistrierungMeldetNichtAb() = mitServer { server ->
        val h = Handy.erstkonto(client)
        val pc = Handy.gekoppelt(client, h)
        val r = server.dienst.speicher.geraeteMitSchluesseln(h.adresse.konto).single { it.first == 2 }.second
        val falsch = if (r == 1) 2 else 1
        assertEquals(410, client.json("POST", "/v1/geraete/2/abmelden", Umschlag(2, falsch, 1, ByteArray(10)), h.anmeldung).status.value)
        assertEquals(200, client.holen("/v1/nachrichten", pc.anmeldung).status.value)
        assertEquals(400, client.json("POST", "/v1/geraete/2/abmelden", Umschlag(2, r, 3, ByteArray(10)), h.anmeldung).status.value)
        assertEquals(400, client.json("POST", "/v1/geraete/2/abmelden", Umschlag(2, r, 1, ByteArray(LOESCHAUFTRAG_MAX + 1)), h.anmeldung).status.value)
        assertEquals(204, client.json("POST", "/v1/geraete/2/abmelden", Umschlag(2, r, 1, ByteArray(LOESCHAUFTRAG_MAX)), h.anmeldung).status.value)
        // Nur mit dem alten Zugang des PCs, und nur einmal zu bestätigen.
        assertEquals(401, client.holen("/v1/abmeldung", h.anmeldung).status.value)
        assertEquals(401, client.holen("/v1/abmeldung", null).status.value)
        assertEquals(200, client.holen("/v1/abmeldung", pc.anmeldung).status.value)
        assertEquals(204, client.loeschen("/v1/abmeldung", pc.anmeldung))
        assertEquals(401, client.loeschen("/v1/abmeldung", pc.anmeldung))
        assertEquals(401, client.holen("/v1/abmeldung", pc.anmeldung).status.value)
    }
}
