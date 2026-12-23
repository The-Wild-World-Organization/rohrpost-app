package de.m3n5ch.rohrpost.kern

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sicherung (seit M7): Code und Schlüssel aus libsignal, eigenes Dateiformat mit Testvektor. Alles synthetisch. */
class SicherungTest {
    // Testvektor aus libsignal (rust/message-backup/src/key.rs, Test `message_backup_key_legacy`, v0.109.1):
    // FAKE_ACCOUNT_ENTROPY_POOL, FAKE_ACI und FAKE_MESSAGE_BACKUP_KEY_LEGACY (ohne Vorwärtsgeheimnis).
    private val aep = "dtjs858asj6tv0jzsqrsmj0ubp335pisj98e9ssnss8myoc08drhtcktyawvx45l"
    private val konto = "659aa5f4-a28d-fcc1-1ea1-b997537a3d95"
    private val aes = "e143f4ad5668d8bfed2f88562f0693f53bda2c0e55c9d71730f30e24695fd6df"
    private val mac = "f425e22a607c529717e1e1b29f9fe139f9d1c7e7d01e371c7753c544a3026649"
    private val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private val code = Sicherungscode.lesen(aep)!!

    @Test
    fun schluesselWieLibsignal() {
        assertEquals(aes + mac, hex(code.schluessel(konto)))
    }

    @Test
    fun codeLesenUndZeigen() {
        val anzeige = code.anzeige
        assertEquals(16, anzeige.split(' ').size)
        assertEquals(aep, anzeige.replace(" ", ""))
        // Getippt mit Großbuchstaben, Leerzeichen und Bindestrichen
        assertEquals(code, Sicherungscode.lesen(anzeige.uppercase().replace(' ', '-')))
        assertEquals(code, Sicherungscode.lesen(anzeige.chunked(20).joinToString("\n")))
        assertNull(Sicherungscode.lesen(aep.dropLast(1)))
        assertNull(Sicherungscode.lesen(aep + "a"))
        assertNull(Sicherungscode.lesen(aep.dropLast(1) + "ä"))
        assertNull(Sicherungscode.lesen(aep.dropLast(1) + "."))
        assertNull(Sicherungscode.lesen(""))
        assertEquals("Sicherungscode", code.toString())
        val neu = Sicherungscode.neu()
        assertEquals(64, neu.anzeige.replace(" ", "").length)
        assertNotEquals(neu, Sicherungscode.neu())
        assertEquals(neu, Sicherungscode.lesen(neu.anzeige))
    }

    private fun ablage() = SpeicherAblage().apply {
        uebernehmen(
            mapOf(
                "eigen/identitaet" to ByteArray(8) { (it + 1).toByte() },
                "eigen/name" to Schreiber().text("Mia").fertig(),
                "gespraech/$alex" to byteArrayOf(1, 2, 3),
                // gehört nicht hinein
                "eigen/registrierung" to byteArrayOf(9),
                "sitzung/$alex/1" to byteArrayOf(9),
                "prekey/1" to byteArrayOf(9),
                "netz/zugang" to ByteArray(32),
                "ausgang/0000000000000001" to byteArrayOf(9),
                "sicherung/code" to byteArrayOf(9),
            ),
        )
    }

    /**
     * Eigener Testvektor, von Hand aus der Beschreibung in `Sicherung.kt` nachgerechnet (Python mit der Bibliothek
     * `cryptography`): Schlüssel aus dem Vektor von libsignal, IV 00 01 … 0f, drei Werte, Zeit 1765000000000.
     * Klartext 167 Bytes, gepolstert auf 541, Datei 636 Bytes.
     */
    @Test
    fun testvektorDatei() {
        val klartext = Sicherung.klartext(ablage(), konto, 1_765_000_000_000, emptySet())
        assertEquals(541, klartext.size)
        val datei = Sicherung.verschluesseln(klartext, code, konto, ByteArray(16) { it.toByte() })
        assertEquals(636, datei.size)
        assertEquals("52505331000000000000021de4311e19284420ad938456738b70d4959ef01c20ebefb620e28cf37c4356b1af", hex(datei.copyOf(44)))
        assertEquals("04b4ea14bc4298fa397bb39004e0606f4437e6ca4630164ea950e6bbb69c2152", sha256(datei))
        assertContentEquals(klartext, Sicherung.entschluesseln(datei, code, konto))
    }

    @Test
    fun nurWasHineingehoert() {
        val inhalt = Sicherung.lesen(Sicherung.klartext(ablage(), konto, 5, emptySet()), konto, emptySet())
        assertEquals(setOf("eigen/identitaet", "eigen/name", "gespraech/$alex"), inhalt.werte.keys)
        assertEquals(5, inhalt.zeit)
        assertEquals("Sicherungsinhalt(3 Werte)", inhalt.toString())
        // Schlüssel der App nur, wenn die App sie nennt
        val a = ablage().apply { schreiben("app/darf-einladen", byteArrayOf(1)) }
        val mit = Sicherung.lesen(Sicherung.klartext(a, konto, 5, setOf("app/darf-einladen")), konto, setOf("app/darf-einladen"))
        assertTrue("app/darf-einladen" in mit.werte)
        assertFalse("app/darf-einladen" in Sicherung.lesen(Sicherung.klartext(a, konto, 5, emptySet()), konto, emptySet()).werte)
        // Ohne Identität gibt es keine Sicherung
        assertFailsWith<Protokollfehler> { Sicherung.klartext(SpeicherAblage(), konto, 5, emptySet()) }
    }

    @Test
    fun falscherCodeFremdesKontoUndVeraendertesBrechenAb() {
        val klartext = Sicherung.klartext(ablage(), konto, 5, emptySet())
        val datei = Sicherung.verschluesseln(klartext, code, konto)
        fun ungueltig(block: () -> Unit) = assertEquals(Fehlerart.UNGUELTIG, assertFailsWith<Protokollfehler> { block() }.art)
        ungueltig { Sicherung.entschluesseln(datei, Sicherungscode.neu(), konto) }
        ungueltig { Sicherung.entschluesseln(datei, code, alex) }
        for (stelle in listOf(0, 5, 20, 44, 60, datei.size - 1)) {
            val kaputt = datei.copyOf().also { it[stelle] = (it[stelle].toInt() xor 1).toByte() }
            ungueltig { Sicherung.entschluesseln(kaputt, code, konto) }
        }
        ungueltig { Sicherung.entschluesseln(datei.copyOf(datei.size - 16), code, konto) }
        ungueltig { Sicherung.entschluesseln(datei + ByteArray(16), code, konto) }
        ungueltig { Sicherung.entschluesseln(ByteArray(10), code, konto) }
        // Klartext eines anderen Kontos, mit fremden Schlüsseln oder Müll in der Polsterung
        ungueltig { Sicherung.lesen(klartext, alex, emptySet()) }
        val fremd = Schreiber().byte(1).text(konto).lang(5).zahl(2)
            .text("eigen/identitaet").folge(byteArrayOf(1)).text("sitzung/x/1").folge(byteArrayOf(1)).fertig()
        ungueltig { Sicherung.lesen(fremd, konto, emptySet()) }
        val doppelt = Schreiber().byte(1).text(konto).lang(5).zahl(2)
            .text("eigen/identitaet").folge(byteArrayOf(1)).text("eigen/identitaet").folge(byteArrayOf(2)).fertig()
        ungueltig { Sicherung.lesen(doppelt, konto, emptySet()) }
        ungueltig { Sicherung.lesen(klartext.copyOf().also { it[it.size - 1] = 1 }, konto, emptySet()) }
    }

    @Test
    fun echtesGeraetOhneSitzungenUndPrekeys() {
        val ablage = SpeicherAblage()
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(konto, 1))
        assertNotNull(geraet.prekeysPflegen())
        val inhalt = Sicherung.lesen(Sicherung.klartext(ablage, konto, 5, emptySet()), konto, emptySet())
        assertEquals(setOf("eigen/identitaet"), inhalt.werte.keys)
        assertTrue(ablage.schluessel("prekey/").isNotEmpty())
    }

    @Test
    fun berichtUndProbeLesenSichSelbstUndAlteZeit() {
        // Bis M7b stand unter sicherung/stand nur die Zeit (8 Bytes).
        val alt = Sicherungsbericht.lesen(Schreiber().lang(1234).fertig())
        assertEquals(1234, alt.zeit)
        assertEquals(0, alt.anhaengeGesichert)
        val neu = Sicherungsbericht.lesen(Sicherungsbericht(99, 3, 2).zuBytes())
        assertEquals(listOf(99L, 3L, 2L), listOf(neu.zeit, neu.anhaengeGesichert.toLong(), neu.anhaengeFehlen.toLong()))
        // Die Zeit steht vorn, so liest auch letzteSicherung den neuen Bericht.
        assertEquals(99, Leser(Sicherungsbericht(99, 3, 2).zuBytes()).lang())

        for (ergebnis in listOf(Probeergebnis(7, Probeart.OK, 5, 10, 2, 1), Probeergebnis(8, Probeart.KEINE_SICHERUNG, null, 0, 0, 0))) {
            val gelesen = Probeergebnis.lesen(ergebnis.zuBytes())
            assertEquals(ergebnis.art, gelesen.art)
            assertEquals(ergebnis.sicherungVon, gelesen.sicherungVon)
            assertEquals(listOf(ergebnis.zeit, ergebnis.nachrichten.toLong(), ergebnis.anhaengeGesichert.toLong(), ergebnis.anhaengeFehlen.toLong()),
                listOf(gelesen.zeit, gelesen.nachrichten.toLong(), gelesen.anhaengeGesichert.toLong(), gelesen.anhaengeFehlen.toLong()))
        }
        assertFailsWith<Protokollfehler> { Probeergebnis.lesen(Probeergebnis(1, Probeart.OK, 1, 1, 1, 1).zuBytes() + 0) }
        assertFalse(Probeergebnis(1, Probeart.UNLESBAR, null, 0, 0, 0).ok)
    }
}
