package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.metadata.SealedSessionCipher
import org.signal.libsignal.metadata.protocol.UnidentifiedSenderMessageContent
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.message.PlaintextContent
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import java.time.Instant
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

/**
 * Sealed Sender (M5d) mit den Zertifikaten und dem SealedSessionCipher aus libsignal: Der Server sieht nur den
 * Empfänger, den Absender erfährt erst der Empfänger aus dem geprüften Zertifikat. Erfundene Konten und Texte.
 */
class SealedSenderTest {
    private val server = Testserver()
    private val alex = "11111111-1111-4111-8111-111111111111"
    private val mia = "22222222-2222-4222-8222-222222222222"
    private val jetzt = 1_800_000_000_000L
    private val tag = 24L * 60 * 60 * 1000
    private val stelle = Zertifikatsstelle.erzeugen()

    private fun einrichten(konto: String, nummer: Int = 1): Geraet {
        val geraet = Geraet.einrichten(SpeicherAblage(), Geraeteadresse(konto, nummer))
        server.registrieren(geraet.adresse, geraet.prekeysPflegen(jetzt)!!)
        return geraet
    }

    private fun zertifikat(geraet: Geraet, bis: Long = jetzt + tag, mit: Zertifikatsstelle = stelle): Absenderzertifikat {
        return Absenderzertifikat.lesen(mit.ausstellen(geraet.adresse, geraet.eigeneIdentitaet(), bis))
    }

    private fun versiegelt(von: Geraet, an: Geraet, text: String, z: Absenderzertifikat = zertifikat(von)): Eingang {
        val umschlag = von.verschluesseln(listOf(an.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, text), server::buendel, jetzt, z).single()
        assertEquals(Umschlagart.VERSIEGELT, umschlag.art)
        return Eingang(null, umschlag.art, umschlag.daten)
    }

    @Test
    fun empfaengerErfaehrtDenAbsenderAusDemZertifikat() {
        val j = einrichten(alex)
        val v = einrichten(mia)
        // Erste Nachricht versiegelt (darin eine Erstnachricht mit PQXDH), dann Antwort und weitere.
        val erste = v.empfangen(versiegelt(j, v, "Hallo Mia"), listOf(stelle.wurzel), jetzt)
        assertEquals(j.adresse, erste.absender)
        assertEquals("Hallo Mia", assertIs<Inhalt.Text>(erste.inhalt).text)
        val antwort = j.empfangen(versiegelt(v, j, "Hallo Alex"), listOf(stelle.wurzel), jetzt)
        assertEquals(v.adresse, antwort.absender)
        repeat(3) { n ->
            val e = v.empfangen(versiegelt(j, v, "Nr. $n"), listOf(stelle.wurzel), jetzt)
            assertEquals("Nr. $n", assertIs<Inhalt.Text>(e.inhalt).text)
        }
    }

    @Test
    fun nachrichtOhneSitzungWirdNichtAngenommen() {
        val j = einrichten(alex)
        val v = einrichten(mia)
        v.empfangen(versiegelt(j, v, "echt"), listOf(stelle.wurzel), jetzt)
        // Wer nur Zertifikate ausstellen kann, erfindet einen Schlüssel für Alex und schickt einen PlaintextContent.
        // Dessen Schlussbyte 0x80 gilt zugleich als Polsterung, der Inhalt käme also unverändert an.
        val fremd = InMemorySignalProtocolStore(IdentityKeyPair.generate(), 7)
        val z = Absenderzertifikat.lesen(
            stelle.ausstellen(j.adresse, fremd.identityKeyPair.publicKey.serialize(), jetzt + tag),
        )
        val inhalt = Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "gefälscht").zuBytes()
        val offen = PlaintextContent(byteArrayOf(0xC0.toByte()) + inhalt + byteArrayOf(0x80.toByte()))
        val an = SignalProtocolAddress(v.adresse.konto, v.adresse.geraet)
        fremd.saveIdentity(an, IdentityKey(v.eigeneIdentitaet()))
        fremd.storeSession(an, SessionRecord())
        val daten = SealedSessionCipher(fremd, UUID.fromString(alex), null, 1).encrypt(
            an,
            UnidentifiedSenderMessageContent(
                offen,
                z.zertifikat,
                UnidentifiedSenderMessageContent.CONTENT_HINT_DEFAULT,
                Optional.empty(),
            ),
        )
        erwarteFehler(Fehlerart.UNGUELTIG) {
            v.empfangen(Eingang(null, Umschlagart.VERSIEGELT, daten), listOf(stelle.wurzel), jetzt)
        }
    }

    @Test
    fun falscheWurzelLaesstDieRatscheStehen() {
        val j = einrichten(alex)
        val v = einrichten(mia)
        val eingang = versiegelt(j, v, "geheim")
        erwarteFehler(Fehlerart.ZERTIFIKAT) { v.empfangen(eingang, listOf(Zertifikatsstelle.erzeugen().wurzel), jetzt) }
        erwarteFehler(Fehlerart.ZERTIFIKAT) { v.empfangen(eingang, emptyList(), jetzt) }
        // Mit der richtigen Wurzel (auch neben einer alten) lässt sie sich danach lesen.
        val e = v.empfangen(eingang, listOf(Zertifikatsstelle.erzeugen().wurzel, stelle.wurzel), jetzt)
        assertEquals("geheim", assertIs<Inhalt.Text>(e.inhalt).text)
        erwarteFehler(Fehlerart.DOPPELT) { v.empfangen(eingang, listOf(stelle.wurzel), jetzt) }
    }

    @Test
    fun abgelaufenesZertifikatGiltNicht() {
        val j = einrichten(alex)
        val v = einrichten(mia)
        val eingang = versiegelt(j, v, "spät", zertifikat(j, bis = jetzt + 1000))
        // Geprüft wird zur Zeit des Servers: angenommen vor dem Ablauf, gelesen erst danach, geht.
        erwarteFehler(Fehlerart.ZERTIFIKAT) { v.empfangen(eingang, listOf(stelle.wurzel), jetzt + tag, zeitDesServers = jetzt + 2000) }
        val e = v.empfangen(eingang, listOf(stelle.wurzel), jetzt + tag, zeitDesServers = jetzt + 500)
        assertEquals(j.adresse, e.absender)
    }

    @Test
    fun zertifikatMitFremdemSchluesselGiltNicht() {
        val j = einrichten(alex)
        val v = einrichten(mia)
        val fremd = einrichten("33333333-3333-4333-8333-333333333333")
        // Ein Zertifikat, das Alex’ Konto mit dem Identitätsschlüssel eines anderen verbindet, passt nicht zu dem
        // Schlüssel, mit dem die Nachricht versiegelt ist.
        val falsch = Absenderzertifikat.lesen(stelle.ausstellen(j.adresse, fremd.eigeneIdentitaet(), jetzt + tag))
        val eingang = versiegelt(j, v, "x", falsch)
        assertFailsWith<Protokollfehler> { v.empfangen(eingang, listOf(stelle.wurzel), jetzt) }
    }

    @Test
    fun nichtAnEigeneGeraeteUndNurMitEigenemZertifikat() {
        val j1 = einrichten(alex)
        val j2 = einrichten(alex, 2)
        val v = einrichten(mia)
        val inhalt = Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "x")
        assertFailsWith<IllegalArgumentException> { j1.verschluesseln(listOf(j2.adresse), inhalt, server::buendel, jetzt, zertifikat(j1)) }
        assertFailsWith<IllegalArgumentException> { j1.verschluesseln(listOf(v.adresse), inhalt, server::buendel, jetzt, zertifikat(j2)) }
    }

    @Test
    fun versiegeltVomEigenenKontoWirdAbgelehnt() {
        val j1 = einrichten(alex)
        // Ein Gerät des eigenen Kontos versiegelt nie (der Kern lässt es nicht zu). Kommt so etwas doch an, etwa
        // von einem veränderten Gerät, gilt es nicht. Gebaut wird es hier direkt mit libsignal.
        val anfrage = Kopplungsanfrage.neu()
        val ablage2 = SpeicherAblage()
        val j2 = Geraet.gekoppelt(ablage2, anfrage.annehmen(j1.kopplungBeantworten(anfrage.qrInhalt())), 2)
        server.registrieren(j2.adresse, j2.prekeysPflegen(jetzt)!!)
        val inhalt = Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "von mir")
        j2.verschluesseln(listOf(j1.adresse), inhalt, server::buendel, jetzt)
        val ziel = SignalProtocolAddress(alex, 1)
        val speicher = Schluesselspeicher(ablage2)
        val nachricht = SessionCipher(speicher, SignalProtocolAddress(alex, 2), ziel)
            .encrypt(Polsterung.anfuegen(inhalt.zuBytes()), Instant.ofEpochMilli(jetzt))
        val usmc = UnidentifiedSenderMessageContent(
            nachricht,
            zertifikat(j2).zertifikat,
            UnidentifiedSenderMessageContent.CONTENT_HINT_DEFAULT,
            Optional.empty(),
        )
        val daten = SealedSessionCipher(speicher, UUID.fromString(alex), null, 2).encrypt(ziel, usmc)
        assertFailsWith<Protokollfehler> { j1.empfangen(Eingang(null, Umschlagart.VERSIEGELT, daten), listOf(stelle.wurzel), jetzt) }
    }

    @Test
    fun ohneZertifikatBleibtEsOffen() {
        val j = einrichten(alex)
        val v = einrichten(mia)
        val umschlag = j.verschluesseln(listOf(v.adresse), Inhalt.Text(Nachrichtenkennung.neu(), jetzt, "offen"), server::buendel, jetzt).single()
        assertNotEquals(Umschlagart.VERSIEGELT, umschlag.art)
        // Ohne Absender lässt sich eine offene Nachricht nicht lesen.
        erwarteFehler(Fehlerart.UNGUELTIG) { v.empfangen(Eingang(null, umschlag.art, umschlag.daten), listOf(stelle.wurzel), jetzt) }
        assertEquals(j.adresse, v.empfangen(Eingang(j.adresse, umschlag.art, umschlag.daten), emptyList(), jetzt).absender)
    }

    // --- Zertifikatsstelle (eigenes Textformat Version 1) ---------------------------------------------------

    @Test
    fun zertifikatsstelleUeberstehtSpeichernUndLesen() {
        val gelesen = Zertifikatsstelle.lesen(stelle.zuText())
        assertContentEquals(stelle.wurzel, gelesen.wurzel)
        assertEquals(stelle.zuText(), gelesen.zuText())
        val j = einrichten(alex)
        val z = Absenderzertifikat.lesen(gelesen.ausstellen(j.adresse, j.eigeneIdentitaet(), jetzt + tag))
        assertEquals(alex, z.konto)
        assertEquals(1, z.geraet)
        assertEquals(jetzt + tag, z.gueltigBis)
        pruefer(listOf(stelle.wurzel)).validate(z.zertifikat, jetzt)
    }

    /**
     * Testvektor, von Hand nach der Beschreibung in [Zertifikatsstelle] gebaut: Die Schlüssel sind erfunden
     * (private Werte aus lauter 0x11 bzw. 0x22, nie benutzt), das Zertifikat des Servers hat libsignal einmal mit
     * dem Wurzelschlüssel 0x22… unterschrieben.
     */
    @Test
    fun testvektor() {
        val stelle = Zertifikatsstelle.lesen(VEKTOR)
        assertEquals(WURZEL, stelle.wurzel.alsHex())
        assertEquals(VEKTOR, stelle.zuText())
    }

    @Test
    fun zertifikatsstelleLiestStreng() {
        val zeilen = VEKTOR.split('\n')
        val kaputt = listOf(
            "",
            VEKTOR.removeSuffix("\n"),
            VEKTOR + "\n",
            VEKTOR.replace("rohrpost-zertifikat 1", "rohrpost-zertifikat 2"),
            VEKTOR.replace("wurzel ", "wurzel  "),
            VEKTOR.replace("\n", "\r\n"),
            listOf(zeilen[0], zeilen[2], zeilen[1], zeilen[3], "").joinToString("\n"),
            // Andere Wurzel: Die Unterschrift unter dem Serverzertifikat stimmt nicht mehr.
            VEKTOR.replace(zeilen[1], "wurzel " + java.util.Base64.getEncoder().encodeToString(stelle.wurzel)),
            // Privater Schlüssel passt nicht zum Serverzertifikat.
            VEKTOR.replace(zeilen[3], "schluessel " + java.util.Base64.getEncoder().encodeToString(ByteArray(32) { 0x33 })),
        )
        kaputt.forEach { text -> erwarteFehler(Fehlerart.UNGUELTIG) { Zertifikatsstelle.lesen(text) } }
    }

    @Test
    fun zeigtKeineSchluessel() {
        assertEquals("Zertifikatsstelle", stelle.toString())
        val j = einrichten(alex)
        assertEquals("Absenderzertifikat", zertifikat(j).toString())
    }

    private companion object {
        const val WURZEL = "050faa684ed28867b97f4a6a2dee5df8ce974e76b7018e3f22a1c4cf2678570f20"
        const val VEKTOR =
            "rohrpost-zertifikat 1\n" +
            "wurzel BQ+qaE7SiGe5f0pqLe5d+M6XTna3AY4/IqHEzyZ4Vw8g\n" +
            "server CiUIARIhBXtOkJu+f/5ExGWiIAN9YI7jWJfTHvly8H90iSyw9z8TEkAIcBOKbW5x/N27IVSrVLVBPVuLHfegE6aGW6GRy5iKYymK/XzCfgcwMyt3oncwIKswwMWxRD83AT8QZY/CmmQA\n" +
            "schluessel EBEREREREREREREREREREREREREREREREREREREREVE=\n"
    }
}
