package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ziel von M2: Zwei simulierte Gerätepaare (Alex und Mia mit je Handy und gekoppeltem Zweitgerät) tauschen
 * Nachrichten, auch nach Neustart, Neuinstallation und Schlüsselwechsel. Alles mit erfundenen Konten und
 * Texten, der Server ist [Testserver].
 */
class GeraetepaareTest {
    private val server = Testserver()
    private val alex = "11111111-1111-4111-8111-111111111111"
    private val mia = "22222222-2222-4222-8222-222222222222"
    private val tag = 24L * 60 * 60 * 1000
    private var jetzt = 1_800_000_000_000L

    /** Ein Gerät samt Ablage, so wie die App es später hält. */
    private inner class Handy(var ablage: Ablage, var geraet: Geraet) {
        val adresse get() = geraet.adresse

        fun neustart() {
            geraet = Geraet.oeffnen(ablage)
        }

        fun schicken(an: String, text: String): Nachrichtenkennung {
            val kennung = Nachrichtenkennung.neu()
            zustellen(server.geraete(an), Inhalt.Text(kennung, jetzt, text))
            val eigene = server.geraete(adresse.konto) - adresse
            if (eigene.isNotEmpty()) zustellen(eigene, Inhalt.Text(kennung, jetzt, text, kopieFuer = an))
            return kennung
        }

        fun zustellen(ziele: List<Geraeteadresse>, inhalt: Inhalt) {
            repeat(2) {
                val umschlaege = geraet.verschluesseln(ziele, inhalt, server::buendel, jetzt)
                val veraltet = server.senden(adresse, umschlaege)
                if (veraltet.isEmpty()) return
                veraltet.forEach { geraet.sitzungVerwerfen(it) }
            }
            error("Zustellung klappt auch nach neuer Sitzung nicht")
        }

        fun lesen(): List<Inhalt> = server.abholen(adresse).map { geraet.entschluesseln(it, jetzt) }

        fun texte(): List<String> = lesen().map { assertIs<Inhalt.Text>(it).text }

        fun pflegen() = server.hochladen(adresse, geraet.prekeysPflegen(jetzt))
    }

    private fun einrichten(konto: String): Handy {
        val ablage = SpeicherAblage()
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(konto, 1))
        server.registrieren(geraet.adresse, geraet.prekeysPflegen(jetzt)!!)
        return Handy(ablage, geraet)
    }

    /** Koppeln per QR-Code: Das neue Gerät zeigt ihn, [vorhanden] scannt ihn, die Antwort reist über den Server. */
    private fun koppeln(vorhanden: Handy, nummer: Int): Handy {
        val anfrage = Kopplungsanfrage.neu()
        val antwort = vorhanden.geraet.kopplungBeantworten(anfrage.qrInhalt())
        val ablage = SpeicherAblage()
        val geraet = Geraet.gekoppelt(ablage, anfrage.annehmen(antwort), nummer)
        server.registrieren(geraet.adresse, geraet.prekeysPflegen(jetzt)!!)
        return Handy(ablage, geraet)
    }

    @Test
    fun adresseZeigtKeineKennung() {
        val konto = "0f3c2b7e-1d4a-4b5c-9e8f-123456789abc"
        val text = Geraeteadresse(konto, 3).toString()
        assertFalse(konto in text)
        assertEquals("Geraeteadresse", text)
    }

    @Test
    fun zweiGeraetepaareTauschenNachrichten() {
        val j1 = einrichten(alex)
        val j2 = koppeln(j1, 2)
        val v1 = einrichten(mia)
        val v2 = koppeln(v1, 2)
        assertEquals(alex, j2.adresse.konto)

        val kennung = j1.schicken(mia, "Hallo Mia")
        assertEquals(listOf("Hallo Mia"), v1.texte())
        assertEquals(listOf("Hallo Mia"), v2.texte())
        val kopie = assertIs<Inhalt.Text>(j2.lesen().single())
        assertEquals("Hallo Mia", kopie.text)
        assertEquals(mia, kopie.kopieFuer)
        assertEquals(kennung, kopie.kennung)

        v2.schicken(alex, "Hallo zurück")
        assertEquals(listOf("Hallo zurück"), j1.texte())
        assertEquals(listOf("Hallo zurück"), j2.texte())
        assertEquals(listOf("Hallo zurück"), v1.texte())

        // Haken: Mia hat gelesen
        v1.zustellen(server.geraete(alex), Inhalt.Bestaetigung(Nachrichtenkennung.neu(), jetzt, Bestaetigungsart.GELESEN, listOf(kennung)))
        val gelesen = assertIs<Inhalt.Bestaetigung>(j1.lesen().single())
        assertEquals(listOf(kennung), gelesen.nachrichten)

        // Viele Nachrichten hin und her, die Ratsche läuft weiter
        repeat(5) { runde ->
            j2.schicken(mia, "Runde $runde")
            v1.schicken(alex, "Antwort $runde")
        }
        // Bei Mia kommen Alex’ Nachrichten und Kopien ihrer eigenen an, bei Alex’ Handy Mias Antworten
        // und Kopien dessen, was sein Zweitgerät geschickt hat
        fun aufteilen(inhalte: List<Inhalt>) = inhalte.map { assertIs<Inhalt.Text>(it) }.partition { it.kopieFuer == null }
        val (anMia, miaKopien) = aufteilen(v1.lesen())
        assertEquals((0 until 5).map { "Runde $it" }, anMia.map { it.text })
        assertTrue(miaKopien.isEmpty(), "v1 hat selbst geschickt, es gibt kein anderes Gerät, das Kopien schickt")
        val (anAlex, alexKopien) = aufteilen(j1.lesen())
        assertEquals((0 until 5).map { "Antwort $it" }, anAlex.map { it.text })
        assertEquals((0 until 5).map { "Runde $it" }, alexKopien.map { it.text })
        assertEquals((0 until 5).map { "Antwort $it" }, v2.lesen().map { assertIs<Inhalt.Text>(it).text }.filter { it.startsWith("Antwort") })
    }

    @Test
    fun nachNeustartGehtEsWeiter() {
        val j1 = einrichten(alex)
        val v1 = einrichten(mia)
        j1.schicken(mia, "vor dem Neustart")
        j1.neustart()
        v1.neustart()
        assertEquals(listOf("vor dem Neustart"), v1.texte())
        v1.schicken(alex, "nach dem Neustart")
        j1.neustart()
        assertEquals(listOf("nach dem Neustart"), j1.texte())
        assertEquals(Vertrauen.UNGEPRUEFT, j1.geraet.vertrauen(mia))
    }

    @Test
    fun neuinstallationEinesGekoppeltenGeraets() {
        val j1 = einrichten(alex)
        val v1 = einrichten(mia)
        val v2 = koppeln(v1, 2)
        j1.schicken(mia, "erste")
        v1.texte()
        v2.texte()
        val alteRegistrierung = v2.geraet.registrierung

        // Mias Zweitgerät wird neu installiert und wieder gekoppelt: gleiche Nummer, neue Registrierung
        val neu = koppeln(v1, 2)
        assertNotEquals(alteRegistrierung, neu.geraet.registrierung)
        j1.schicken(mia, "nach Neuinstallation")
        assertEquals(listOf("nach Neuinstallation"), neu.texte())
        assertEquals(listOf("nach Neuinstallation"), v1.texte())
        assertEquals(Vertrauen.UNGEPRUEFT, j1.geraet.vertrauen(mia))
        assertTrue(j1.geraet.schluesselwechsel().isEmpty(), "Gekoppelt heißt gleicher Identitätsschlüssel")

        neu.schicken(alex, "Antwort vom neuen Gerät")
        assertEquals(listOf("Antwort vom neuen Gerät"), j1.texte())
    }

    @Test
    fun neuinstallationOhneSicherungBringtNeuenSchluessel() {
        val j1 = einrichten(alex)
        val v1 = einrichten(mia)
        j1.schicken(mia, "erste")
        v1.texte()
        v1.schicken(alex, "zurück")
        j1.texte()

        // Mia installiert neu, ohne Sicherung: neuer Identitätsschlüssel unter demselben Konto
        val v1neu = einrichten(mia)
        j1.schicken(mia, "nach Neuinstallation")
        assertEquals(listOf("nach Neuinstallation"), v1neu.texte())
        assertEquals(listOf(mia), j1.geraet.schluesselwechsel())
        assertEquals(Vertrauen.UNGEPRUEFT, j1.geraet.vertrauen(mia))
        j1.geraet.schluesselwechselGesehen(mia, j1.geraet.schluesselmarke(mia)!!)
        assertTrue(j1.geraet.schluesselwechsel().isEmpty())

        v1neu.schicken(alex, "neuer Schlüssel, gleiche Mia")
        assertEquals(listOf("neuer Schlüssel, gleiche Mia"), j1.texte())
    }

    @Test
    fun ungepruefterKontaktBekommtEinenHinweisBisErGesehenIst() {
        val j1 = einrichten(alex)
        val v1 = einrichten(mia)
        j1.schicken(mia, "erste")
        v1.texte()
        assertTrue(j1.geraet.neueSchluessel().isEmpty(), "Der erste Schlüssel ist kein Wechsel")

        // Der neue Schlüssel kommt allein über eine empfangene Erstnachricht an.
        einrichten(mia).schicken(alex, "mit neuem Schlüssel")
        assertEquals(listOf("mit neuem Schlüssel"), j1.texte())
        assertEquals(setOf(mia), j1.geraet.neueSchluessel().keys)
        j1.neustart()
        val gezeigt = j1.geraet.neueSchluessel().getValue(mia)
        j1.geraet.schluesselwechselGesehen(mia, gezeigt)
        assertTrue(j1.geraet.neueSchluessel().isEmpty())
        assertEquals(Vertrauen.UNGEPRUEFT, j1.geraet.vertrauen(mia), "Gesehen ist nicht geprüft")
        j1.neustart()
        assertTrue(j1.geraet.neueSchluessel().isEmpty())

        // Wechselt der Schlüssel wieder, kommt der Hinweis wieder. Ein „Verstanden“ zum vorigen lässt ihn stehen.
        einrichten(mia).schicken(alex, "noch ein Schlüssel")
        assertEquals(listOf("noch ein Schlüssel"), j1.texte())
        j1.geraet.schluesselwechselGesehen(mia, gezeigt)
        val neuer = j1.geraet.neueSchluessel().getValue(mia)
        assertNotEquals(gezeigt, neuer)
        j1.geraet.schluesselwechselGesehen(mia, neuer)
        assertTrue(j1.geraet.neueSchluessel().isEmpty())
    }

    @Test
    fun gepruefterKontaktSperrtNachSchluesselwechsel() {
        val j1 = einrichten(alex)
        val v1 = einrichten(mia)
        j1.schicken(mia, "erste")
        v1.texte()

        // Gegenseitig per QR-Code geprüft: gleiche Ziffern auf beiden Seiten
        assertEquals(j1.geraet.sicherheitsnummer(mia).ziffern, v1.geraet.sicherheitsnummer(alex).ziffern)
        assertFalse(j1.geraet.sicherheitsnummerPruefen(mia, j1.geraet.sicherheitsnummer(mia).qr), "Eigener Code passt nicht")
        assertTrue(j1.geraet.sicherheitsnummerPruefen(mia, v1.geraet.sicherheitsnummer(alex).qr))
        assertEquals(Vertrauen.GEPRUEFT, j1.geraet.vertrauen(mia))

        val v1neu = einrichten(mia)
        erwarteFehler(Fehlerart.IDENTITAET_GEAENDERT) { j1.schicken(mia, "darf nicht raus") }
        assertEquals(Vertrauen.GEAENDERT, j1.geraet.vertrauen(mia))
        assertEquals(listOf(mia), j1.geraet.schluesselwechsel())
        assertTrue(j1.geraet.neueSchluessel().isEmpty(), "Geprüfte sperren, statt nur hinzuweisen")
        assertTrue(server.abholen(v1neu.adresse).isEmpty())

        j1.geraet.schluesselwechselGesehen(mia, j1.geraet.schluesselmarke(mia)!!)
        assertEquals(Vertrauen.GEAENDERT, j1.geraet.vertrauen(mia), "Gesehen hebt die Sperre nicht auf")

        // Empfangen geht weiter (wie bei Signal), Senden erst nach dem Annehmen
        v1neu.schicken(alex, "ich bin es wirklich")
        assertEquals(listOf("ich bin es wirklich"), j1.texte())
        erwarteFehler(Fehlerart.IDENTITAET_GEAENDERT) { j1.schicken(mia, "immer noch gesperrt") }
        j1.geraet.aenderungAnnehmen(mia)
        assertEquals(Vertrauen.UNGEPRUEFT, j1.geraet.vertrauen(mia))
        j1.schicken(mia, "jetzt wieder")
        assertEquals(listOf("jetzt wieder"), v1neu.texte())
    }

    @Test
    fun schluesselwechselDerPrekeys() {
        val j1 = einrichten(alex)
        val v1 = einrichten(mia)
        val (ec, kyber) = v1.geraet.vorrat()
        assertEquals(Geraet.VORRAT, ec)
        assertEquals(Geraet.VORRAT, kyber)
        assertNull(v1.geraet.prekeysPflegen(jetzt), "Nichts zu tun direkt nach dem Einrichten")

        // Eine Erstnachricht an den alten signierten Prekey ist noch unterwegs, als Mia wechselt
        j1.schicken(mia, "unterwegs")
        jetzt += 3 * tag
        v1.pflegen()
        assertEquals(listOf("unterwegs"), v1.texte())

        // Ein neues Gerät von Alex bekommt den neuen signierten Prekey
        val j2 = koppeln(j1, 2)
        j2.schicken(mia, "an den neuen Prekey")
        assertEquals(listOf("an den neuen Prekey"), v1.lesen().map { assertIs<Inhalt.Text>(it).text })

        // Nach mehr als 30 Tagen und zwei weiteren Wechseln ist der erste signierte Prekey weg
        jetzt += 31 * tag
        v1.pflegen()
        jetzt += 3 * tag
        v1.pflegen()
        val j3 = einrichten("33333333-3333-4333-8333-333333333333")
        j3.schicken(mia, "nach dem Aufräumen")
        assertEquals(listOf("nach dem Aufräumen"), v1.texte())
        // Übrig sind der neueste, der jüngere davor und der letzte über 30 Tage alte, der erste ist gelöscht
        assertEquals(3, v1.ablage.schluessel("signiert/").size)
    }

    @Test
    fun ohneEinmaligePrekeysHilftDerLetzteAusweg() {
        val v1 = einrichten(mia)
        // Ein Absender, der jedes Mal neu anfängt, verbraucht alle einmaligen Prekeys
        val j1 = einrichten(alex)
        repeat(Geraet.VORRAT) { nummer ->
            j1.geraet.sitzungVerwerfen(v1.adresse)
            j1.schicken(mia, "Nr. $nummer")
        }
        assertEquals(0, server.einmalUebrig(v1.adresse))
        assertEquals(Geraet.VORRAT, v1.texte().size)
        assertEquals(0 to 0, v1.geraet.vorrat())

        // Jetzt nur noch signierter Prekey und Kyber-Prekey für den letzten Ausweg
        j1.geraet.sitzungVerwerfen(v1.adresse)
        val umschlag = j1.geraet.verschluesseln(listOf(v1.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "letzter Ausweg"), server::buendel, jetzt).single()
        val eingang = Eingang(j1.adresse, umschlag.art, umschlag.daten)
        assertEquals("letzter Ausweg", assertIs<Inhalt.Text>(v1.geraet.entschluesseln(eingang, jetzt)).text)
        // Dieselbe Erstnachricht noch einmal: libsignal erkennt sie als doppelt
        erwarteFehler(Fehlerart.DOPPELT) { v1.geraet.entschluesseln(eingang, jetzt) }

        // Nachfüllen
        v1.pflegen()
        assertEquals(Geraet.VORRAT to Geraet.VORRAT, v1.geraet.vorrat())
        assertEquals(Geraet.VORRAT, server.einmalUebrig(v1.adresse))
    }

    @Test
    fun reihenfolgeDoppelteUndVeraenderteNachrichten() {
        val j1 = einrichten(alex)
        val v1 = einrichten(mia)
        j1.schicken(mia, "eins")
        v1.texte()
        v1.schicken(alex, "ok")
        j1.texte()

        val umschlaege = (1..3).map { n ->
            j1.geraet.verschluesseln(listOf(v1.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "Nr. $n"), server::buendel, jetzt).single()
        }
        val eingaenge = umschlaege.map { Eingang(j1.adresse, it.art, it.daten) }
        // Durcheinander angekommen
        for (n in listOf(2, 0, 1)) {
            assertEquals("Nr. ${n + 1}", assertIs<Inhalt.Text>(v1.geraet.entschluesseln(eingaenge[n], jetzt)).text)
        }
        erwarteFehler(Fehlerart.DOPPELT) { v1.geraet.entschluesseln(eingaenge[1], jetzt) }

        // Ein verändertes Byte: Die MAC stimmt nicht, es bricht ab
        val noch = j1.geraet.verschluesseln(listOf(v1.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "echt"), server::buendel, jetzt).single()
        for (stelle in listOf(noch.daten.size / 2, noch.daten.size - 1)) {
            val kaputt = noch.daten.copyOf().also { it[stelle] = (it[stelle].toInt() xor 1).toByte() }
            erwarteFehler(Fehlerart.UNGUELTIG) { v1.geraet.entschluesseln(Eingang(j1.adresse, noch.art, kaputt), jetzt) }
        }
        // Falscher Absender: Die Sitzung gehört zu Alex
        erwarteFehler(Fehlerart.KEINE_SITZUNG) {
            v1.geraet.entschluesseln(Eingang(Geraeteadresse("33333333-3333-4333-8333-333333333333", 1), noch.art, noch.daten), jetzt)
        }
        assertEquals("echt", assertIs<Inhalt.Text>(v1.geraet.entschluesseln(Eingang(j1.adresse, noch.art, noch.daten), jetzt)).text)
    }

    @Test
    fun fremdeDuerfenKeineKopienSchicken() {
        val j1 = einrichten(alex)
        val j2 = koppeln(j1, 2)
        val v1 = einrichten(mia)
        // Mia gibt sich als Alex’ eigenes Gerät aus und schickt eine "Kopie"
        assertFailsWithRequire { v1.geraet.verschluesseln(listOf(j1.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "x", kopieFuer = mia), server::buendel, jetzt) }
        // Am Kern vorbei gebaut, kommt sie trotzdem nicht durch
        val umschlag = v1.geraet.verschluesseln(listOf(j1.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "x"), server::buendel, jetzt).single()
        assertEquals("x", assertIs<Inhalt.Text>(j1.geraet.entschluesseln(Eingang(v1.adresse, umschlag.art, umschlag.daten), jetzt)).text)
        // Die echte Kopie von Alex’ Zweitgerät kommt an
        j2.schicken(mia, "von j2")
        assertEquals(mia, j1.lesen().single().kopieFuer)
    }

    @Test
    fun fremdesBuendelFuerEigenesKontoWirdAbgelehnt() {
        val j1 = einrichten(alex)
        einrichten(mia)
        val fremd = Geraet.einrichten(SpeicherAblage(), Geraeteadresse(alex, 3))
        // Ein Server, der ein Gerät mit anderem Identitätsschlüssel ins eigene Konto schmuggelt
        server.registrieren(fremd.adresse, fremd.prekeysPflegen(jetzt)!!)
        erwarteFehler(Fehlerart.UNGUELTIG) { j1.schicken(mia, "egal") }
    }

    @Test
    fun kopplungNimmtNurDiePassendeAntwortAn() {
        val j1 = einrichten(alex)
        val anfrage = Kopplungsanfrage.neu()
        val andere = Kopplungsanfrage.neu()
        val antwort = j1.geraet.kopplungBeantworten(anfrage.qrInhalt())
        erwarteFehler(Fehlerart.UNGUELTIG) { andere.annehmen(antwort) }
        erwarteFehler(Fehlerart.UNGUELTIG) { anfrage.annehmen(antwort.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }) }

        // Antwort mit dem richtigen Schlüssel, aber ohne die Zufallsbytes aus dem QR-Code
        val qr = anfrage.qrInhalt()
        val ohneGeheimnis = qr.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        erwarteFehler(Fehlerart.UNGUELTIG) { anfrage.annehmen(j1.geraet.kopplungBeantworten(ohneGeheimnis)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { j1.geraet.kopplungBeantworten(qr + 0) }

        val daten = anfrage.annehmen(antwort)
        assertEquals(alex, daten.konto)
        assertEquals("Kopplungsdaten", daten.toString())
    }

    @Test
    fun formateFuerDenServer() {
        val ablage = SpeicherAblage()
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(mia, 1))
        val paket = geraet.prekeysPflegen(jetzt)!!
        val gelesen = Prekeypaket.lesen(paket.zuBytes())
        assertContentEquals(paket.zuBytes(), gelesen.zuBytes())
        assertTrue(gelesen.signaturenStimmen())
        assertEquals(Geraet.VORRAT, gelesen.einmal.size)
        // Eine falsche Signatur fällt auf
        val signiert = paket.signiert!!
        val falsch = Prekeypaket(paket.identitaet, paket.registrierung,
            OeffentlicherPrekey(signiert.kennung, signiert.schluessel, ByteArray(64)), paket.kyberLetzterAusweg, paket.einmal, paket.einmalKyber)
        assertFalse(falsch.signaturenStimmen())
        erwarteFehler(Fehlerart.UNGUELTIG) { Prekeypaket.lesen(paket.zuBytes() + 0) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Schluesselbuendel.lesen(ByteArray(3)) }
        // Ablage enthält keine Klartexte von Nachrichten, nur Datensätze von libsignal
        assertTrue(ablage.schluessel("sitzung/").isEmpty())
    }

    private fun assertFailsWithRequire(block: () -> Unit) {
        kotlin.test.assertFailsWith<IllegalArgumentException> { block() }
    }
}
