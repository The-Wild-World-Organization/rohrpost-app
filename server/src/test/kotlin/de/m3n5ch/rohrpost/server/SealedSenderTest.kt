package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Absenderzertifikat
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Zertifikatsstelle
import de.m3n5ch.rohrpost.kern.Zustand
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import kotlinx.serialization.encodeToString
import java.net.ServerSocket
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Sealed Sender (M5d) Ende zu Ende: Briefträger aus dem Kern gegen den echten Server. Der Server speichert und
 * pusht versiegelte Nachrichten ohne Absender, die App erfährt ihn erst beim Entschlüsseln. Alles synthetisch.
 */
class SealedSenderTest {
    private val stelle = Zertifikatsstelle.erzeugen()
    private val server = Testserver(zertifikate = stelle)
    private val port = ServerSocket(0).use { it.localPort }
    private var engine: EmbeddedServer<*, *>? = null
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()
    private val weitere = mutableListOf<Testserver>()

    /**
     * Startet den Dienst auf [port], auch neu mit anderem [dienst]. Nach `stop` gibt das System den Port nicht immer
     * sofort frei (CI, Lauf vom 12.12.2026: BindException), deshalb ein paar Versuche mit kurzer Pause.
     */
    private fun starten(dienst: Dienst = server.dienst) {
        engine?.stop(0, 0)
        engine = null
        var versuch = 0
        while (true) {
            try {
                engine = embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(dienst) }.start(wait = false)
                return
            } catch (e: java.net.BindException) {
                if (++versuch >= 50) throw e
                Thread.sleep(100)
            }
        }
    }

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine?.stop(0, 0)
        server.beenden()
        weitere.forEach { it.beenden() }
    }

    private fun alexUndMia(): Pair<Brieftraeger, Brieftraeger> {
        val alex = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.also { offen += it }
        val qr = alex.einladen("Mia").zuText()
        val mia = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(qr), "Mia").also { offen += it }
        assertTrue(mia.zustellen())
        alex.abholen()
        assertTrue(alex.zustellen())
        mia.abholen()
        return alex to mia
    }

    private fun absenderGespeichert(): List<String?> = server.db.transaktion { v ->
        v.prepareStatement("SELECT absender FROM nachrichten ORDER BY kennung").use { s ->
            s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
        }
    }

    private fun warten(text: String, bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < ende) {
            if (bedingung()) return
            Thread.sleep(20)
        }
        fail("Nicht eingetreten: $text")
    }

    /** Alex’ Uhr geht 50 Stunden vor und wird erst richtig gestellt, als das Zertifikat längst abgelaufen ist. */
    @Test
    fun richtigGestellteUhrBenutztKeinAbgelaufenesZertifikat() {
        val stunde = 60L * 60 * 1000
        val vor = AtomicLong(50 * stunde)
        starten()
        val alex = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex", uhr = { server.jetzt + vor.get() })!!.also { offen += it }
        val mia = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen("Mia").zuText()), "Mia", uhr = { server.jetzt }).also { offen += it }
        assertTrue(mia.zustellen())
        alex.abholen()
        alex.schreiben(mia.adresse.konto, "Holt das Zertifikat")
        assertTrue(alex.zustellen())
        mia.abholen()

        server.jetzt += 55 * stunde
        vor.set(0)
        val n = alex.schreiben(mia.adresse.konto, "Uhr stimmt wieder")
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals("Uhr stimmt wieder", mia.verlauf.nachricht(alex.adresse.konto, n.kennung)?.text)
    }

    @Test
    fun serverSpeichertUndPushtKeinenAbsender() {
        starten()
        val (alex, mia) = alexUndMia()
        mia.pushToken("token-mia-synthetisch")
        // Gleich zu Beginn: Mias Bestätigung kann schon im Hintergrund hinausgehen, sobald sie die Nachricht hat.
        alex.pushToken("token-alex-synthetisch")
        val n = alex.schreiben(mia.adresse.konto, "Versiegelt")
        assertTrue(alex.zustellen())

        // In der Datenbank steht für Mias Postfach kein Absender.
        assertEquals(listOf<String?>(null), absenderGespeichert())

        // Text weckt weiter mit hoher Priorität
        warten("Dringender Push an Mia") { server.push.dringendAn("token-mia-synthetisch") != null }
        val daten = server.push.dringendAn("token-mia-synthetisch")!!
        assertEquals("3", daten["t"])
        assertNull(daten["a"])
        assertNull(daten["g"])

        // Mia liest den Absender aus dem Zertifikat: Die Nachricht landet im Gespräch mit Alex.
        mia.push(daten)
        assertEquals("Versiegelt", mia.verlauf.nachricht(alex.adresse.konto, n.kennung)!!.text)

        // Ihr „angekommen“ geht ebenso versiegelt zurück, mit normaler Priorität.
        assertTrue(mia.zustellen())
        // Einen Absender trägt höchstens Mias erste Vorstellung, deren Push noch unterwegs sein kann.
        fun versiegelt() = server.push.gesendet.lastOrNull { it.first == "token-alex-synthetisch" && "a" !in it.second }?.second
        warten("Versiegelte Bestätigung an Alex") { versiegelt() != null }
        val bestaetigung = versiegelt()!!
        assertNull(bestaetigung["g"])
        assertNull(server.push.dringendAn("token-alex-synthetisch"))
        alex.push(bestaetigung)
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand)
        assertTrue(absenderGespeichert().isEmpty())
    }

    @Test
    fun neueWurzelHoltDieAppVomServer() {
        starten()
        val (alex, mia) = alexUndMia()
        // Die Zertifikatsdatei ging verloren und wurde neu angelegt: neuer Dienst mit neuer Wurzel, dieselbe Datenbank.
        val neu = Testserver(db = server.db, zertifikate = Zertifikatsstelle.erzeugen()).also { weitere += it }
        starten(neu.dienst)
        // Alex’ Zertifikat stammt noch von der alten Wurzel und gilt bis morgen, Mia kennt beide.
        alex.schreiben(mia.adresse.konto, "mit alter Wurzel")
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals(listOf("mit alter Wurzel"), mia.verlauf.nachrichten(alex.adresse.konto).mapNotNull { it.text }.takeLast(1))
        // Mia schreibt mit einem Zertifikat der neuen Wurzel, Alex kennt sie noch nicht und fragt nach.
        mia.schreiben(alex.adresse.konto, "mit neuer Wurzel")
        assertTrue(mia.zustellen())
        alex.abholen()
        assertEquals("mit neuer Wurzel", alex.verlauf.nachrichten(mia.adresse.konto).mapNotNull { it.text }.last())
    }

    @Test
    fun ohneZertifikatsdateiGehtEsOffenWeiter() {
        val offenServer = Testserver().also { weitere += it }
        starten(offenServer.dienst)
        val (alex, mia) = alexUndMia()
        alex.schreiben(mia.adresse.konto, "offen")
        assertTrue(alex.zustellen())
        assertEquals(listOf(alex.adresse.konto), offenServer.db.transaktion { v ->
            v.prepareStatement("SELECT absender FROM nachrichten").use { s ->
                s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
            }
        })
        mia.abholen()
        assertEquals("offen", mia.verlauf.nachrichten(alex.adresse.konto).mapNotNull { it.text }.last())
    }

    // --- Schnittstelle direkt -------------------------------------------------------------------------------

    @Test
    fun zertifikatNurAngemeldetUndMitDatei() = mitServer(Testserver(zertifikate = stelle)) {
        val j = Handy.erstkonto(client)
        val antwort = client.holen("/v1/zertifikat", j.anmeldung).als<Zertifikat>()
        val z = Absenderzertifikat.lesen(antwort.zertifikat)
        assertEquals(j.adresse.konto, z.konto)
        assertEquals(1, z.geraet)
        assertEquals(1_800_000_000_000L + ZERTIFIKAT_MS, z.gueltigBis)
        assertTrue(stelle.wurzel.contentEquals(antwort.wurzel))
        assertEquals(HttpStatusCode.Unauthorized, client.holen("/v1/zertifikat", null).status)
    }

    @Test
    fun ohneDateiKeinZertifikat() = mitServer {
        val j = Handy.erstkonto(client)
        assertEquals(HttpStatusCode.NotFound, client.holen("/v1/zertifikat", j.anmeldung).status)
    }

    @Test
    fun ohneAnmeldungNurVersiegeltUndMitPassendemAusweis() = mitServer(Testserver(zertifikate = stelle)) {
        val j = Handy.erstkonto(client)
        val v = Handy.eingeladen(client, j.einladen())
        val inhalt = Inhalt.Text(Nachrichtenkennung.neu(), 1, "x")
        val buendel = j.buendel(v.adresse)!!
        val umschlag = j.geraet.verschluesseln(listOf(v.adresse), inhalt, { buendel }).single()
        suspend fun schicken(art: Int, ausweis: ByteArray?, anmeldung: String? = null) = client.put("/v1/nachrichten/${v.adresse.konto}") {
            contentType(ContentType.Application.Json)
            ausweis?.let { header(AUSWEIS, Base64.getEncoder().encodeToString(it)) }
            anmeldung?.let { header(HttpHeaders.Authorization, it) }
            setBody(json.encodeToString(Senden(listOf(Umschlag(1, umschlag.zielRegistrierung, art, umschlag.daten)), true)))
        }.status
        val richtig = it.dienst.speicher.identitaet(v.adresse.konto)!!
        // Falscher Ausweis (etwa der eigene Schlüssel) und gar keiner: abgelehnt
        assertEquals(HttpStatusCode.Unauthorized, schicken(3, it.dienst.speicher.identitaet(j.adresse.konto)!!))
        assertEquals(HttpStatusCode.Unauthorized, schicken(3, null))
        assertEquals(HttpStatusCode.Unauthorized, schicken(3, ByteArray(33)))
        // Ohne Anmeldung nur versiegelt, angemeldet nie versiegelt
        assertEquals(HttpStatusCode.BadRequest, schicken(umschlag.art.zahl, richtig))
        assertEquals(HttpStatusCode.BadRequest, schicken(3, null, j.anmeldung))
        assertEquals(HttpStatusCode.OK, schicken(3, richtig))
        assertEquals(listOf<String?>(null), absenderGespeichertIn(it))
    }

    private fun absenderGespeichertIn(server: Testserver): List<String?> = server.db.transaktion { v ->
        v.prepareStatement("SELECT absender FROM nachrichten").use { s ->
            s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
        }
    }
}
