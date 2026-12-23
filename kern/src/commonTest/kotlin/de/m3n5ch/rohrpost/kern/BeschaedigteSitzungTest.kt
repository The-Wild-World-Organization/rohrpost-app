package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Beschädigte gespeicherte Sitzungen: libsignal wirft dabei auch Ausnahmen, die es nicht ankündigt
 * (`IllegalStateException` beim Verschlüsseln). Der Kern verwirft so eine Sitzung und baut sie neu auf, ohne die
 * Prüfung geänderter Schlüssel zu umgehen. Ende zu Ende über das Netz prüft es `BeschaedigteSitzungTest` im Server.
 */
class BeschaedigteSitzungTest {
    private val server = Testserver()
    private val alex = "11111111-1111-4111-8111-111111111111"
    private val mia = "22222222-2222-4222-8222-222222222222"
    private val jetzt = 1_800_000_000_000L
    private val stelle = Zertifikatsstelle.erzeugen()

    private inner class Handy(konto: String) {
        val ablage = SpeicherAblage()
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(konto, 1))
        val zertifikat = Absenderzertifikat.lesen(stelle.ausstellen(geraet.adresse, geraet.eigeneIdentitaet(), jetzt + 1000))

        init {
            server.registrieren(geraet.adresse, geraet.prekeysPflegen(jetzt)!!)
        }

        fun sende(an: Handy, text: String, versiegelt: Boolean = true): Eingang {
            val u = geraet.verschluesseln(
                listOf(an.geraet.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, text), server::buendel, jetzt,
                zertifikat.takeIf { versiegelt },
            ).single()
            return Eingang(geraet.adresse.takeIf { !versiegelt }, u.art, u.daten)
        }

        fun lies(e: Eingang): String = assertIs<Inhalt.Text>(geraet.empfangen(e, listOf(stelle.wurzel), jetzt).inhalt).text
    }

    /** Zwei Handys mit eingespielter Sitzung in beide Richtungen. */
    private fun paar(): Pair<Handy, Handy> {
        val a = Handy(alex)
        val m = Handy(mia)
        repeat(2) {
            m.lies(a.sende(m, "hin"))
            a.lies(m.sende(a, "zurück"))
        }
        return a to m
    }

    private fun ByteArray.gekippt(stelle: Int) = copyOf().also { it[stelle] = (it[stelle].toInt() xor 0x55).toByte() }

    /** Eine Fassung, die libsignal liest, an deren quantensicherer Ratsche es beim Verschlüsseln aber scheitert. */
    private fun innenKaputt(a: Handy, m: Handy, gut: ByteArray): ByteArray {
        for (i in gut.indices) {
            val bytes = gut.gekippt(i)
            val lesbar = runCatching { org.signal.libsignal.protocol.state.SessionRecord(bytes).hasSenderChain(java.time.Instant.ofEpochMilli(jetzt)) }.getOrDefault(false)
            if (!lesbar) continue
            a.ablage.schreiben(SITZUNG, bytes)
            val fehler = runCatching {
                org.signal.libsignal.protocol.SessionCipher(
                    Schluesselspeicher(Vorgang(a.ablage)),
                    org.signal.libsignal.protocol.SignalProtocolAddress(alex, 1),
                    org.signal.libsignal.protocol.SignalProtocolAddress(mia, 1),
                ).encrypt(ByteArray(1), java.time.Instant.ofEpochMilli(jetzt))
            }.exceptionOrNull()
            if (fehler is IllegalStateException) return bytes
        }
        error("Keine Stelle gefunden")
    }

    private fun arten(a: Handy, m: Handy): Map<String, ByteArray> {
        val gut = assertNotNull(a.ablage.lesen(SITZUNG))
        return mapOf(
            "abgeschnitten" to gut.copyOf(gut.size / 2),
            "Unsinn" to ByteArray(200) { 0x7F },
            "innen kaputt" to innenKaputt(a, m, gut),
        ).also { a.ablage.schreiben(SITZUNG, gut) }
    }

    @Test
    fun sendenBautDieSitzungNeuAuf() {
        val (a, m) = paar()
        for ((art, bytes) in arten(a, m)) for (versiegelt in listOf(true, false)) {
            a.ablage.schreiben(SITZUNG, bytes)
            assertEquals("Nach $art", m.lies(a.sende(m, "Nach $art", versiegelt)))
            assertEquals("Antwort", a.lies(m.sende(a, "Antwort", versiegelt)))
        }
    }

    @Test
    fun ohneBuendelBleibtEsBeiKeineSitzung() {
        val (a, m) = paar()
        for ((_, bytes) in arten(a, m)) {
            a.ablage.schreiben(SITZUNG, bytes)
            erwarteFehler(Fehlerart.KEINE_SITZUNG) {
                a.geraet.verschluesseln(listOf(m.geraet.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "x"), { null }, jetzt)
            }
        }
    }

    @Test
    fun geaenderterSchluesselSperrtAuchNachEinerBeschaedigtenSitzung() {
        for (art in listOf("abgeschnitten", "Unsinn", "innen kaputt")) {
            val (a, m) = paar()
            a.geraet.sicherheitsnummerPruefen(mia, m.geraet.sicherheitsnummer(alex).qr)
            assertEquals(Vertrauen.GEPRUEFT, a.geraet.vertrauen(mia))
            a.ablage.schreiben(SITZUNG, arten(a, m).getValue(art))
            // Am Server liegt jetzt ein anderer Identitätsschlüssel für Mia.
            val andere = Handy(mia)
            erwarteFehler(Fehlerart.IDENTITAET_GEAENDERT) { a.sende(andere, "darf nicht hinaus") }
            assertEquals(Vertrauen.GEAENDERT, a.geraet.vertrauen(mia))
            assertEquals(listOf(mia), a.geraet.schluesselwechsel())
            erwarteFehler(Fehlerart.IDENTITAET_GEAENDERT) { a.sende(andere, "noch immer nicht") }
        }
    }

    @Test
    fun empfangenMeldetDieBeschaedigteSitzungUndDieNaechsteErstnachrichtHeilt() {
        val (a, m) = paar()
        for ((art, bytes) in arten(a, m)) for (versiegelt in listOf(true, false)) {
            val verloren = m.sende(a, "verloren", versiegelt)
            a.ablage.schreiben(SITZUNG, bytes)
            val fehler = runCatching { a.lies(verloren) }.exceptionOrNull()
            assertEquals(Fehlerart.SITZUNG_BESCHAEDIGT, assertIs<Protokollfehler>(fehler, art).art, art)
            assertEquals(m.geraet.adresse, fehler.absender)
            assertEquals(emptyList(), a.geraet.geraeteMitSitzung(mia))
            assertEquals("Neu", m.lies(a.sende(m, "Neu", versiegelt)))
            assertEquals("Klappt", a.lies(m.sende(a, "Klappt", versiegelt)))
        }
    }

    @Test
    fun erstnachrichtGehtTrotzBeschaedigterSitzungNichtVerloren() {
        val (a, m) = paar()
        for ((art, bytes) in arten(a, m)) for (versiegelt in listOf(true, false)) {
            a.ablage.schreiben(SITZUNG, bytes)
            m.geraet.sitzungVerwerfen(a.geraet.adresse)
            assertEquals(art, a.lies(m.sende(a, art, versiegelt)))
        }
    }

    @Test
    fun veraendertesOhneBeschaedigungLaesstDieSitzungStehen() {
        val (a, m) = paar()
        val gut = m.sende(a, "echt", versiegelt = false)
        erwarteFehler(Fehlerart.UNGUELTIG) { a.lies(Eingang(gut.absender, gut.art, gut.daten.gekippt(gut.daten.size - 1))) }
        assertEquals("echt", a.lies(gut))
    }

    /** Wo auch immer die Bytes kippen: nie eine andere Ausnahme als [Protokollfehler], und Senden geht immer. */
    @Test
    fun ueberallGekipptNieEineFremdeAusnahme() {
        val (a, m) = paar()
        val gut = assertNotNull(a.ablage.lesen(SITZUNG))
        val offen = m.sende(a, "hallo", versiegelt = false)
        val versiegelt = m.sende(a, "hallo", versiegelt = true)
        for (i in gut.indices step 11) {
            a.ablage.schreiben(SITZUNG, gut.gekippt(i))
            a.sende(m, "hallo")
            for (e in listOf(offen, versiegelt)) {
                a.ablage.schreiben(SITZUNG, gut.gekippt(i))
                try {
                    a.lies(e)
                } catch (fehler: Protokollfehler) {
                    assertTrue(fehler.art == Fehlerart.UNGUELTIG || fehler.art == Fehlerart.SITZUNG_BESCHAEDIGT, "Stelle $i: ${fehler.art}")
                    if (e === versiegelt) assertEquals(m.geraet.adresse, fehler.absender, "Stelle $i")
                }
            }
        }
    }

    @Test
    fun beschaedigtePrekeysHaltenDasNachfuellenNichtAuf() {
        val a = Handy(alex)
        for (s in listOf("prekey/", "signiert/", "kyber/").flatMap { a.ablage.schluessel(it) }) a.ablage.schreiben(s, ByteArray(40) { 0x7F })
        val neu = assertNotNull(a.geraet.prekeysPflegen(jetzt))
        assertNotNull(neu.signiert)
        assertNotNull(neu.kyberLetzterAusweg)
        assertEquals(Geraet.VORRAT, neu.einmal.size)
        assertEquals(Geraet.VORRAT, neu.einmalKyber.size)
        a.geraet.allePrekeys()
    }

    /** Abgelegt, nicht verworfen: Was in der alten Sitzung noch unterwegs war, kommt an, die nächste baut eine neue auf. */
    @Test
    fun abgelegteSitzungLiestNochUnterwegsBefindliches() {
        val (a, m) = paar()
        val unterwegs = m.sende(a, "unterwegs")
        Geraet.sitzungAblegen(a.ablage, m.geraet.adresse)
        val neu = a.sende(m, "neu")
        assertEquals("unterwegs", a.lies(unterwegs))
        assertEquals("neu", m.lies(neu))
        assertEquals("klappt", a.lies(m.sende(a, "klappt")))
    }

    /** Mehrere unlesbare hintereinander: jede steht im Verlauf, aber nur die erste erneuert die Sitzung. */
    @Test
    fun dieAnforderungHatEineBremse() {
        val ablage = SpeicherAblage()
        val mia = Geraet.einrichten(ablage, Geraeteadresse(mia, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        server.registrieren(mia.adresse, mia.prekeysPflegen()!!)
        val b = Brieftraeger.oeffnen(ablage)!!
        try {
            val a = Handy(alex)
            fun anforderungen() = ablage.schluessel("ausgang/").count { s ->
                Leser(ablage.lesen(s)!!).run { byte(); text(36); byte(); Inhalt.lesen(folge(Int.MAX_VALUE)) } is Inhalt.SchluesselAnfordern
            }
            val erste = a.geraet.verschluesseln(listOf(mia.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "erste"), server::buendel).single()
            b.verarbeiten(NetzNachricht(1, alex, 1, erste.art.zahl, erste.daten, 0))
            val davor = anforderungen()
            for (nr in 2L..5L) b.verarbeiten(NetzNachricht(nr, alex, 1, Umschlagart.FOLGENACHRICHT.zahl, ByteArray(80) { 7 }, 0))
            assertEquals(davor + 1, anforderungen())
            assertEquals(4, b.verlauf.nachrichten(alex).count { it.art == Nachrichtenart.UNLESBAR })
        } finally {
            b.beenden()
        }
    }

    private companion object {
        const val SITZUNG = "sitzung/22222222-2222-4222-8222-222222222222/1"
    }
}
