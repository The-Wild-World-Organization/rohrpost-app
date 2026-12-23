package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Kontaktcode
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Vertrauen
import de.m3n5ch.rohrpost.kern.Zertifikatsstelle
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import kotlinx.serialization.encodeToString
import java.net.ServerSocket
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Kontakte hinzufügen und Zugangsschlüssel (M8a) Ende zu Ende: Briefträger aus dem Kern gegen den echten Server.
 * Mia liest Linas Kontaktcode ein, danach haben beide einander in der Liste und schreiben sich versiegelt.
 * Erfundene Namen und Texte.
 */
class KontakteTest {
    private val server = Testserver(zertifikate = Zertifikatsstelle.erzeugen())
    private val port = ServerSocket(0).use { it.localPort }
    private val engine: EmbeddedServer<*, *> = embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private fun alex() = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.also { offen += it }

    /** Lädt ein und tauscht die Vorstellungen aus (hin und zurück), wie es die App im Hintergrund tut. */
    private fun einladen(alex: Brieftraeger, name: String): Brieftraeger {
        val neu = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen(name).zuText()), name).also { offen += it }
        assertTrue(neu.zustellen())
        alex.abholen()
        assertTrue(alex.zustellen())
        neu.abholen()
        return neu
    }

    private fun zugangsschluessel(konto: String): ByteArray? = server.db.transaktion { v ->
        v.prepareStatement("SELECT zugangsschluessel FROM konten WHERE kennung = ?").use { s ->
            s.setString(1, konto)
            s.executeQuery().use { r -> if (r.next()) r.getBytes(1) else null }
        }
    }

    private fun absenderAn(konto: String): List<String?> = server.db.transaktion { v ->
        v.prepareStatement("SELECT absender FROM nachrichten WHERE konto = ?").use { s ->
            s.setString(1, konto)
            s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
        }
    }

    @Test
    fun miaFuegtLinaPerKontaktcodeHinzu() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        // Jeder legt seinen Zugangsschlüssel ab.
        listOf(alex, mia, lina).forEach { assertNotNull(zugangsschluessel(it.adresse.konto)) }
        assertFalse(mia.verlauf.gibtEs(lina.adresse.konto))

        // Mia liest Linas QR-Code: Lina steht sofort in ihrer Liste.
        val code = Kontaktcode.lesen(lina.kontaktcode().zuText())
        assertEquals("Lina", code.name)
        assertEquals(lina.adresse.konto, mia.kontaktHinzufuegen(code))
        assertEquals("Lina", mia.verlauf.gespraech(lina.adresse.konto).name)
        // Ihre Vorstellung geht versiegelt hinaus, Linas Handy legt das Gespräch mit Mia an und stellt sich zurück vor.
        assertTrue(mia.zustellen())
        assertEquals(listOf<String?>(null), absenderAn(lina.adresse.konto))
        lina.abholen()
        assertEquals("Mia", lina.verlauf.gespraech(mia.adresse.konto).name)
        assertTrue(lina.zustellen())
        mia.abholen()

        val n = mia.schreiben(lina.adresse.konto, "Hallo Lina")
        assertTrue(mia.zustellen())
        assertEquals(listOf<String?>(null), absenderAn(lina.adresse.konto))
        lina.abholen()
        assertEquals("Hallo Lina", lina.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.text)
        val antwort = lina.schreiben(mia.adresse.konto, "Hallo Mia")
        assertTrue(lina.zustellen())
        mia.abholen()
        assertEquals("Hallo Mia", mia.verlauf.nachricht(lina.adresse.konto, antwort.kennung)!!.text)
    }

    /**
     * Paket „Personen am PC“: Ein gekoppelter PC zeigt anderen den Namen vom Handy, nie seinen Rechnernamen, und erst,
     * wenn Verlauf und Name angekommen sind. Wer ihn über den PC hinzufügt, steht auch am Handy in der Liste.
     */
    @Test
    fun kontaktcodeVomPcTraegtDenNamenVomHandy() {
        fun warten(text: String, bedingung: () -> Boolean) {
            val bis = System.currentTimeMillis() + 20_000
            while (!bedingung()) {
                assertTrue(System.currentTimeMillis() < bis, text)
                Thread.sleep(50)
            }
        }
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val tom = einladen(alex, "Tom")
        val pcAblage = SpeicherAblage()
        val sitzung = Brieftraeger.koppeln(pcAblage, adresse, "RECHNER-7")
        mia.geraetKoppeln(sitzung.text)
        val pc = assertNotNull(sitzung.warten()).also { offen += it }
        assertFalse(pc.kontaktcodeBereit())
        assertEquals(null, pc.kontoname)
        assertFailsWith<IllegalStateException> { pc.kontaktcode() }

        mia.anstossen()
        warten("Name kommt nicht an") { pc.abholen(); pc.anstossen(); pc.kontaktcodeBereit() }
        assertEquals("Mia", pc.kontoname)
        assertEquals("RECHNER-7", pc.eigenerName)
        // Derselbe Code wie am Handy: Name, Schlüssel und Profilschlüssel.
        assertEquals(mia.kontaktcode().zuText(), pc.kontaktcode().zuText())
        assertEquals("Alex", pc.verlauf.gespraech(alex.adresse.konto).name)

        // Tom und Mia kennen sich noch nicht. Der PC fügt ihn hinzu: Bei Tom steht „Mia“, und seine Vorstellung
        // zurück legt ihn auch an Mias Handy an.
        assertFalse(mia.verlauf.gibtEs(tom.adresse.konto))
        assertFalse(tom.verlauf.gibtEs(mia.adresse.konto))
        assertEquals(tom.adresse.konto, pc.kontaktHinzufuegen(tom.kontaktcode()))
        warten("Tom kennt Mia nicht") { pc.zustellen(); tom.abholen(); tom.verlauf.gibtEs(mia.adresse.konto) }
        assertEquals("Mia", tom.verlauf.gespraech(mia.adresse.konto).name)
        warten("Das Handy kennt Tom nicht") { tom.zustellen(); mia.abholen(); mia.verlauf.gibtEs(tom.adresse.konto) }
        assertEquals("Tom", mia.verlauf.gespraech(tom.adresse.konto).name)

        // Ein PC, dessen ältere Fassung den Namen überging, bittet nach dem Neustart selbst darum, obwohl das Handy ihn
        // heute schon geschickt hat.
        pc.beenden()
        pcAblage.loeschen("eigen/kontoname")
        val neu = Brieftraeger.oeffnen(pcAblage)!!.also { offen += it }
        assertFalse(neu.kontaktcodeBereit())
        neu.anstossen()
        warten("Der PC bekommt den Namen nicht auf seine Bitte") { mia.abholen(); neu.abholen(); neu.kontaktcodeBereit() }
        assertEquals(mia.kontaktcode().zuText(), neu.kontaktcode().zuText())
    }

    /** Paket „Personen umbenennen“: Der eigene Name für einen Menschen bleibt, auch wenn er sich neu vorstellt. */
    @Test
    fun eigenerNameBleibtNachNeuerVorstellung() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        mia.kontaktHinzufuegen(Kontaktcode.lesen(lina.kontaktcode().zuText()))
        assertTrue(mia.zustellen())
        lina.abholen()
        assertTrue(lina.zustellen())
        mia.abholen()

        mia.umbenennen(lina.adresse.konto, "  Lili  ")
        assertEquals("Lili", mia.verlauf.gespraech(lina.adresse.konto).name)
        // Der andere erfährt nichts davon: Bei Lina heißt Mia weiter Mia.
        assertEquals("Mia", lina.verlauf.gespraech(mia.adresse.konto).name)

        // Lina fügt Mia noch einmal hinzu, ihre neue Vorstellung ändert Mias Namen für sie nicht.
        lina.kontaktHinzufuegen(Kontaktcode.lesen(mia.kontaktcode().zuText()))
        assertTrue(lina.zustellen())
        mia.abholen()
        assertEquals("Lili", mia.verlauf.gespraech(lina.adresse.konto).name)
        // Ein Kontaktcode ändert einen vergebenen Namen ebenfalls nicht.
        mia.kontaktHinzufuegen(Kontaktcode.lesen(lina.kontaktcode().zuText()))
        assertEquals("Lili", mia.verlauf.gespraech(lina.adresse.konto).name)
        assertFailsWith<IllegalArgumentException> { mia.umbenennen(lina.adresse.konto, "x".repeat(65)) }
        assertFailsWith<IllegalArgumentException> { mia.umbenennen(lina.adresse.konto, "   ") }
        assertEquals("Lili", mia.verlauf.gespraech(lina.adresse.konto).name)

        // Legt Mia eine Gruppe an, steht im Stand für Lina der geteilte Name, nie Mias eigener.
        val gruppe = mia.gruppeAnlegen("Ausflug", listOf(lina.adresse.konto, alex.adresse.konto))
        assertFailsWith<IllegalArgumentException> { mia.umbenennen(gruppe, "Anders") }
        assertTrue(mia.zustellen())
        alex.abholen()
        lina.abholen()
        assertEquals("Lina", alex.verlauf.gruppe(gruppe)!!.nameVon(lina.adresse.konto))
        assertEquals("Lina", lina.verlauf.gruppe(gruppe)!!.nameVon(lina.adresse.konto))
        assertEquals("Lina", mia.verlauf.gruppe(gruppe)!!.nameVon(lina.adresse.konto))
        assertEquals("Lili", mia.verlauf.gespraech(lina.adresse.konto).name)
    }

    @Test
    fun einladungAlsLinkPrueftKeinenSchluessel() {
        val alex = alex()
        val code = alex.einladen("Mia")
        alex.einladungAlsLink(code)
        // Mia fügt den Link ein statt ihn zu scannen.
        val mia = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(code.zuText()), "V.", gescannt = false).also { offen += it }
        assertEquals(Vertrauen.UNGEPRUEFT, mia.vertrauen(alex.adresse.konto))
        assertTrue(mia.zustellen())
        alex.abholen()
        // Alex bekommt den Namen aus seiner Einladung, Mias Schlüssel bleibt aber ungeprüft.
        assertEquals("Mia", alex.verlauf.gespraech(mia.adresse.konto).name)
        assertEquals(Vertrauen.UNGEPRUEFT, alex.vertrauen(mia.adresse.konto))
        assertTrue(alex.zustellen())
        mia.abholen()
        val n = mia.schreiben(alex.adresse.konto, "Hallo per Link")
        assertTrue(mia.zustellen())
        alex.abholen()
        assertEquals("Hallo per Link", alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.text)
        // Später per QR-Code geprüft wie jeder Kontakt.
        mia.kontaktHinzufuegen(Kontaktcode.lesen(alex.kontaktcode().zuText()), gescannt = true)
        assertEquals(Vertrauen.GEPRUEFT, mia.vertrauen(alex.adresse.konto))
        // Eine Ersatzeinladung oder fremde Einladung lässt sich nicht als Link merken.
        assertFailsWith<IllegalArgumentException> { alex.einladungAlsLink(alex.ersatzEinladen(mia.adresse.konto)) }
        assertFailsWith<IllegalArgumentException> { mia.einladungAlsLink(code) }
        // Eine schon eingelöste Einladung geht nicht noch einmal als Link hinaus.
        assertFailsWith<IllegalArgumentException> { alex.einladungAlsLink(code) }
    }

    @Test
    fun gescannterKontaktcodePrueftDenSchluesselEinLinkNicht() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        val gast = einladen(alex, "Gast")
        // Link: ungeprüft wie ein erster Kontakt
        mia.kontaktHinzufuegen(Kontaktcode.lesen(gast.kontaktcode().zuText()))
        assertEquals(Vertrauen.UNGEPRUEFT, mia.vertrauen(gast.adresse.konto))
        // QR-Code von Angesicht zu Angesicht: geprüft, auch nachdem der Link schon da war
        mia.kontaktHinzufuegen(Kontaktcode.lesen(gast.kontaktcode().zuText()), gescannt = true)
        assertEquals(Vertrauen.GEPRUEFT, mia.vertrauen(gast.adresse.konto))
        mia.kontaktHinzufuegen(Kontaktcode.lesen(lina.kontaktcode().zuText()), gescannt = true)
        assertEquals(Vertrauen.GEPRUEFT, mia.vertrauen(lina.adresse.konto))
        assertTrue(mia.zustellen())
        lina.abholen()
        // Lina hat nichts gescannt, für sie bleibt Mia ungeprüft. Schreiben geht in beide Richtungen.
        assertEquals(Vertrauen.UNGEPRUEFT, lina.vertrauen(mia.adresse.konto))
        assertTrue(lina.zustellen())
        mia.abholen()
        val n = mia.schreiben(lina.adresse.konto, "Geprüft")
        assertTrue(mia.zustellen())
        lina.abholen()
        assertEquals("Geprüft", lina.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.text)
        // Ein gescannter Code mit einem anderen Schlüssel ersetzt den bekannten und gilt als geprüft
        val anders = lina.kontaktcode().let { Kontaktcode(it.server, it.konto, it.name, gast.eigeneIdentitaet, it.profil) }
        mia.kontaktHinzufuegen(anders, gescannt = true)
        assertContentEquals(gast.eigeneIdentitaet, mia.identitaet(lina.adresse.konto))
        // Bytes, die kein Schlüssel sind, lehnt er ab
        val kaputt = lina.kontaktcode().let { Kontaktcode(it.server, it.konto, it.name, ByteArray(33), it.profil) }
        assertFailsWith<IllegalArgumentException> { mia.kontaktHinzufuegen(kaputt, gescannt = true) }
    }

    @Test
    fun eigenerCodeUndFremderServerGehenNicht() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        assertFailsWith<IllegalArgumentException> { mia.kontaktHinzufuegen(mia.kontaktcode()) }
        val fremd = mia.kontaktcode().let { Kontaktcode("https://anderer.example", alex.adresse.konto, "X", it.identitaet, it.profil) }
        assertFailsWith<IllegalArgumentException> { mia.kontaktHinzufuegen(fremd) }
        // Ein vorhandener Name bleibt, wenn der Code einen anderen nennt.
        val code = alex.kontaktcode().let { Kontaktcode(it.server, it.konto, "Anders", it.identitaet, it.profil) }
        mia.kontaktHinzufuegen(code)
        assertEquals("Alex", mia.verlauf.gespraech(alex.adresse.konto).name)
    }

    // --- Schnittstelle direkt -------------------------------------------------------------------------------

    @Test
    fun zugangsschluesselErsetztDenIdentitaetsschluesselAlsAusweis() = mitServer(Testserver(zertifikate = Zertifikatsstelle.erzeugen())) {
        val j = Handy.erstkonto(client)
        val v = Handy.eingeladen(client, j.einladen())
        val buendel = j.buendel(v.adresse)!!
        val umschlag = j.geraet.verschluesseln(listOf(v.adresse), Inhalt.Text(Nachrichtenkennung.neu(), 1, "x"), { buendel }).single()
        suspend fun schicken(ausweis: ByteArray) = client.put("/v1/nachrichten/${v.adresse.konto}") {
            contentType(ContentType.Application.Json)
            header(AUSWEIS, Base64.getEncoder().encodeToString(ausweis))
            setBody(json.encodeToString(Senden(listOf(Umschlag(1, umschlag.zielRegistrierung, 3, umschlag.daten)), true)))
        }.status
        suspend fun ablegen(schluessel: ByteArray, anmeldung: String?) =
            client.json("PUT", "/v1/zugangsschluessel", Zugangsschluessel(schluessel), anmeldung).status
        val identitaet = it.dienst.speicher.identitaet(v.adresse.konto)!!
        val zugang = ByteArray(16) { n -> (n + 1).toByte() }

        // Ohne Zugangsschlüssel gilt der Identitätsschlüssel (wie seit M5d).
        assertEquals(HttpStatusCode.OK, schicken(identitaet))
        // Nur angemeldet und nur mit genau 16 Bytes.
        assertEquals(HttpStatusCode.Unauthorized, ablegen(zugang, null))
        assertEquals(HttpStatusCode.BadRequest, ablegen(ByteArray(15), v.anmeldung))
        assertEquals(HttpStatusCode.BadRequest, ablegen(ByteArray(33), v.anmeldung))
        assertEquals(HttpStatusCode.NoContent, ablegen(zugang, v.anmeldung))
        // Danach zählt nur noch er.
        assertEquals(HttpStatusCode.Unauthorized, schicken(identitaet))
        assertEquals(HttpStatusCode.Unauthorized, schicken(ByteArray(16)))
        assertEquals(HttpStatusCode.OK, schicken(zugang))
        // Alex’ Ablegen ändert nur Alex’ Konto.
        assertEquals(HttpStatusCode.NoContent, ablegen(ByteArray(16), j.anmeldung))
        assertEquals(HttpStatusCode.OK, schicken(zugang))
    }
}
