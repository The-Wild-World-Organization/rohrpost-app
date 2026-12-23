package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Atomare Ablage (seit M5): Ein Schritt des Kerns gilt ganz oder gar nicht. */
class AblageTest {
    private val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val mia = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"

    /** Zählt, wie oft übernommen wird, und kann beim nächsten Mal scheitern (wie eine volle Platte). */
    private class ZaehlendeAblage : Ablage {
        val innen = SpeicherAblage()
        var uebernommen = 0
        var scheitern = false
        override fun lesen(schluessel: String) = innen.lesen(schluessel)
        override fun schluessel(praefix: String) = innen.schluessel(praefix)
        override fun uebernehmen(aenderungen: Map<String, ByteArray?>) {
            if (scheitern) throw IllegalStateException("Platte voll")
            uebernommen++
            innen.uebernehmen(aenderungen)
        }
    }

    @Test
    fun vorgangLiestDurchSeineAenderungenUndSchreibtErstAmEnde() {
        val ablage = SpeicherAblage()
        ablage.schreiben("a/1", byteArrayOf(1))
        ablage.schreiben("a/2", byteArrayOf(2))
        val vorgang = Vorgang(ablage)
        vorgang.schreiben("a/3", byteArrayOf(3))
        vorgang.loeschen("a/1")
        assertEquals(listOf("a/2", "a/3"), vorgang.schluessel("a/"))
        assertNull(vorgang.lesen("a/1"))
        assertContentEquals(byteArrayOf(3), vorgang.lesen("a/3"))
        // Darunter hat sich noch nichts geändert
        assertEquals(listOf("a/1", "a/2"), ablage.schluessel("a/"))
        vorgang.fertig()
        assertEquals(listOf("a/2", "a/3"), ablage.schluessel("a/"))
    }

    @Test
    fun entschluesselnUndAblegenGehenZusammenOderGarNicht() {
        val server = Testserver()
        val alexGeraet = Geraet.einrichten(SpeicherAblage(), Geraeteadresse(alex, 1)).also {
            server.registrieren(it.adresse, it.prekeysPflegen()!!)
        }
        val ablage = ZaehlendeAblage()
        val miaGeraet = Geraet.einrichten(ablage, Geraeteadresse(mia, 1)).also {
            server.registrieren(it.adresse, it.prekeysPflegen()!!)
        }
        val inhalt = Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo")
        val umschlag = alexGeraet.verschluesseln(listOf(miaGeraet.adresse), inhalt, { server.buendel(it) }).single()
        val eingang = Eingang(alexGeraet.adresse, umschlag.art, umschlag.daten)

        // Scheitert das Ablegen der Nachricht, bleibt auch die Ratsche stehen: Die Nachricht lässt sich später lesen.
        val vorher = ablage.innen.schluessel("")
        val zaehler = ablage.uebernommen
        assertFailsWith<IllegalStateException> {
            miaGeraet.entschluesseln(eingang, emptyList(), 2, 2) { _, _, v -> v.schreiben("verlauf/x", byteArrayOf(1)); error("Absturz") }
        }
        assertEquals(vorher, ablage.innen.schluessel(""))
        assertEquals(zaehler, ablage.uebernommen)

        // Scheitert das Übernehmen selbst, ebenso
        ablage.scheitern = true
        assertFailsWith<IllegalStateException> { miaGeraet.entschluesseln(eingang, emptyList(), 2, 2) { _, i, _ -> i } }
        ablage.scheitern = false
        assertEquals(vorher, ablage.innen.schluessel(""))

        // Jetzt klappt es, Nachricht und Ratsche in einem Schritt
        val gelesen = miaGeraet.entschluesseln(eingang, emptyList(), 2, 2) { _, i, v -> v.schreiben("verlauf/x", byteArrayOf(1)); i }
        assertEquals("Hallo", assertIs<Inhalt.Text>(gelesen).text)
        assertEquals(zaehler + 1, ablage.uebernommen)
        assertTrue(ablage.innen.lesen("verlauf/x") != null)
        erwarteFehler(Fehlerart.DOPPELT) { miaGeraet.entschluesseln(eingang) }
    }

    @Test
    fun prekeysPflegenIstEinSchritt() {
        val ablage = ZaehlendeAblage()
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(mia, 1))
        val vorher = ablage.uebernommen
        val paket = geraet.prekeysPflegen()!!
        assertEquals(vorher + 1, ablage.uebernommen)
        assertEquals(Geraet.VORRAT, paket.einmal.size)
        assertEquals(Geraet.VORRAT, ablage.innen.schluessel("prekey/").size)
    }
}
