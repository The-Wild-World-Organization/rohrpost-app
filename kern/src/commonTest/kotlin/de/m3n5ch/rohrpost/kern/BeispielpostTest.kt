package de.m3n5ch.rohrpost.kern

import java.io.ByteArrayInputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Die Post der Demoansicht: Schreiben und Antworten ohne Server und Schlüssel, alles nur im Arbeitsspeicher. */
class BeispielpostTest {
    private val ich = "00000000-0000-4000-8000-000000000001"
    private val mia = "00000000-0000-4000-8000-000000000002"
    private val noah = "00000000-0000-4000-8000-000000000003"
    private val lena = "00000000-0000-4000-8000-000000000004"
    private val runde = "00000000-0000-4000-8000-000000000005"

    private val post = Beispielpost(ich, "Alex", listOf("Erste Antwort", "Zweite Antwort"), pauseMs = 1).apply {
        mensch(mia, "Mia")
        mensch(noah, "Noah")
        mensch(lena, "Lena")
        gruppe(runde, "Runde", ich, listOf(ich, mia, noah))
    }

    @AfterTest
    fun zu() = post.close()

    private fun warten(was: String, bis: () -> Boolean) {
        val ende = System.nanoTime() + 5_000_000_000
        while (!bis()) {
            assertTrue(System.nanoTime() < ende, "Nicht eingetreten: $was")
            Thread.sleep(2)
        }
    }

    @Test
    fun wer_schreibt_wird_gelesen_und_bekommt_eine_feste_antwort() {
        val n = post.schreiben(mia, "Hallo")
        warten("Antwort") { post.verlauf.nachrichten(mia).size == 2 }
        assertEquals(Zustand.GELESEN, post.verlauf.nachricht(mia, n.kennung)!!.zustand)
        val antwort = post.verlauf.nachrichten(mia).last()
        assertEquals("Erste Antwort", antwort.text)
        assertEquals(Richtung.EIN, antwort.richtung)
        assertEquals(1, post.verlauf.gespraech(mia).ungelesen)
        post.gelesen(mia)
        assertEquals(0, post.verlauf.gespraech(mia).ungelesen)
    }

    @Test
    fun in_der_gruppe_antwortet_ein_mitglied_und_alle_haben_gelesen() {
        val n = post.schreiben(runde, "Hallo zusammen")
        warten("Antwort") { post.verlauf.nachrichten(runde).size == 2 }
        assertEquals(mia, post.verlauf.nachrichten(runde).last().von)
        assertEquals(mapOf(mia to Zustand.GELESEN, noah to Zustand.GELESEN), post.verlauf.haken(runde, n.kennung))
    }

    @Test
    fun auch_vorbereitetes_in_der_gruppe_nennt_wer_gelesen_hat() {
        val kennung = post.abstimmungAblegen(runde, null, "Wann?", listOf("Samstag", "Sonntag"), mapOf(mia to 0), 1_000)
        assertEquals(mapOf(mia to Zustand.GELESEN, noah to Zustand.GELESEN), post.verlauf.haken(runde, kennung))
        assertTrue(post.verlauf.haken(runde, post.ablegen(runde, mia, "Samstag!", 2_000)).isEmpty())
    }

    @Test
    fun nach_dem_schliessen_antwortet_niemand_mehr() {
        post.close()
        post.schreiben(mia, "Noch da?")
        Thread.sleep(50)
        assertEquals(1, post.verlauf.nachrichten(mia).size)
    }

    @Test
    fun antworten_bearbeiten_markieren_und_loeschen_gehen() {
        val frage = post.ablegen(mia, mia, "Kommst du?", 1_000)
        val n = post.schreiben(mia, "Ja", antwortAuf = frage)
        assertEquals(frage, n.zitat?.ziel)
        assertEquals("Ja, gern", post.bearbeiten(mia, n.kennung, "Ja, gern").text)
        assertNotNull(post.bearbeiten(mia, n.kennung, "Ja, sehr gern").bearbeitet)
        assertEquals(listOf("👍"), post.reagieren(mia, frage, "👍").reaktionen.map { it.emoji })
        assertTrue(post.reagieren(mia, frage, "").reaktionen.isEmpty())
        assertFalse(post.kannBearbeiten(post.verlauf.nachricht(mia, frage)!!))
        assertFalse(post.kannFuerAlleLoeschen(post.verlauf.nachricht(mia, frage)!!))
        assertEquals(Loeschart.FUER_ALLE, post.loeschen(mia, n.kennung, fuerAlle = true).geloescht)
        post.loeschen(mia, frage, fuerAlle = false)
        assertEquals(Loeschart.BEI_MIR, post.verlauf.nachrichten(mia).first { it.kennung == frage }.geloescht)
    }

    @Test
    fun anhaenge_bleiben_im_speicher_und_lassen_sich_weiterleiten() {
        val bytes = ByteArray(5_000) { it.toByte() }
        val n = post.anhangSenden(mia, ByteArrayInputStream(bytes), bytes.size.toLong(), "application/pdf", "plan.pdf")
        assertContentEquals(bytes, post.anhangBytes(mia, n.kennung))
        val weiter = post.weiterleiten(mia, n.kennung, noah)
        assertEquals("plan.pdf", weiter.anhang?.name)
        assertContentEquals(bytes, post.anhangBytes(noah, weiter.kennung))
        post.loeschen(mia, n.kennung, fuerAlle = false)
        assertFailsWith<Protokollfehler> { post.anhangBytes(mia, n.kennung) }
        assertFailsWith<IllegalArgumentException> { post.anhangSenden(mia, ByteArrayInputStream(bytes), Beispielpost.ANHANG_MAX + 1, "video/mp4") }
    }

    @Test
    fun abstimmen_beenden_und_neu_stellen() {
        val k = post.abstimmungAblegen(runde, null, "Wann?", listOf("Heute", "Morgen"), mapOf(mia to 1), 1_000)
        val a = post.antwortAntippen(runde, k, 0).abstimmung!!
        assertEquals(listOf(ich), a.waehler(0))
        assertEquals(listOf(mia), a.waehler(1))
        val neu = post.abstimmungBearbeiten(runde, k, "Wann genau?", listOf("Mittags", "Abends"), false)
        assertNull(post.verlauf.nachrichten(runde).firstOrNull { it.kennung == k })
        assertFalse(post.kannAbstimmen(post.abstimmungBeenden(runde, neu.kennung)))
    }

    @Test
    fun gruppe_aendern_einladen_und_verlassen() {
        val g = post.gruppeAnlegen("Neu", listOf(mia))
        post.gruppeAendern(g, name = "Neuer Name")
        assertEquals("Neuer Name", post.verlauf.gruppe(g)!!.name)
        val karte = post.gruppeEinladen(g, lena)
        warten("Beitritt") { lena in post.verlauf.gruppe(g)!!.mitglieder && post.verlauf.nachricht(lena, karte.kennung)!!.kontakt!!.stufe == Kontaktstufe.JA }
        post.austreten(g)
        assertFalse(post.verlauf.gruppe(g)!!.aktiv)
        assertFalse(post.kannReagierenIn(g))
        assertFailsWith<IllegalArgumentException> { post.schreiben(g, "Noch da?") }
    }

    @Test
    fun kontakte_teilen_und_hinzufuegen() {
        val emil = "00000000-0000-4000-8000-000000000006"
        val karte = post.kontaktkarteAblegen(mia, mia, emil, "Emil", 1_000)
        assertEquals(emil, post.kontaktkarteHinzufuegen(mia, karte))
        assertEquals("Emil", post.verlauf.gespraech(emil).name)
        val geteilt = post.kontaktTeilen(mia, noah)
        warten("Einverstanden") { post.verlauf.nachricht(mia, geteilt.kennung)!!.kontakt!!.stufe == Kontaktstufe.JA }
        post.umbenennen(noah, "Noah vom Chor")
        assertEquals("Noah vom Chor", post.verlauf.gespraech(noah).name)
    }

    /** Der Kontaktcode ist lesbar, trägt aber keinen Schlüssel und führt nirgends hin. */
    @Test
    fun der_kontaktcode_traegt_keine_schluessel() {
        val code = Kontaktcode.lesen(post.kontaktcode().zuText())
        assertTrue(code.server.endsWith(".invalid"))
        assertTrue(code.identitaet.all { it == 0.toByte() } && code.profil.all { it == 0.toByte() })
    }

    /** Netz und Schlüssel hängen im Kern an [Postamt] und [Geraet]: Die Beispielpost hält keins von beiden. */
    @Test
    fun kein_postamt_und_kein_geraet() {
        val arten = Beispielpost::class.java.declaredFields.map { it.type }
        assertTrue(arten.isNotEmpty())
        assertTrue(arten.none { it == Postamt::class.java || it == Geraet::class.java || it == Brieftraeger::class.java || it == OrdnerAnhangsablage::class.java })
        assertTrue(post.beispiel)
    }
}
