package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Beispielpost
import de.m3n5ch.rohrpost.kern.Vertrauen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SchluesselwechselTest {
    @Test
    fun aufzaehlungWieAmHandy() {
        assertEquals("Anna", aufzaehlen(listOf("Anna")))
        assertEquals("Anna und Ben", aufzaehlen(listOf("Anna", "Ben")))
        assertEquals("Anna, Ben und Cleo", aufzaehlen(listOf("Anna", "Ben", "Cleo")))
    }

    @Test
    fun hinweistexteSindDieselbenWieAmHandy() {
        assertEquals("Neues Handy bei Mia?", wechseltitel("Mia"))
        assertTrue(wechseltext("Mia", true).startsWith("Rohrpost bei Mia hat sich geändert."))
        assertTrue("in dieser Gruppe" in wechseltext("Mia", false))
    }

    @Test
    fun hinweisFuerUngepruefteSagtWieAmHandy() {
        assertTrue(neuerSchluesselText("Mia").startsWith("Rohrpost bei Mia hat sich geändert."))
        assertTrue("Telefon" in neuerSchluesselText("Mia"))
    }

    @Test
    fun keinGespraechKeinHinweis() {
        assertEquals(0, schluesselwechsel(null, "ich", { null }) { null }.size)
        assertEquals(0, neueSchluessel(null, "ich", mapOf("ich" to "a")).size)
    }

    @Test
    fun werImGespraechEinenNeuenSchluesselHat() {
        val (ich, mia, ben) = listOf(1, 2, 3).map { "00000000-0000-4000-8000-00000000000$it" }
        val fremd = "00000000-0000-4000-8000-000000000004"
        Beispielpost(ich, "Alex", listOf("Ja")).use { p ->
            p.mensch(mia, "Mia")
            p.mensch(ben, "Ben")
            val gruppe = p.gruppeAnlegen("Familie", listOf(mia, ben))
            val neue = mapOf(ich to "a", mia to "b", fremd to "c")
            fun wer(gespraech: String) = neueSchluessel(p.verlauf.gespraech(gespraech), ich, neue).map { Triple(it.konto, it.name, it.marke) }

            assertEquals(listOf(Triple(mia, "Mia", "b")), wer(mia))
            assertEquals(emptyList(), wer(ben))
            assertEquals(listOf(Triple(mia, "Mia", "b")), wer(gruppe), "Weder man selbst noch wer nicht dabei ist")
            val gesperrt = schluesselwechsel(p.verlauf.gespraech(gruppe), ich, { "m" }) { if (it == ben) Vertrauen.GEAENDERT else Vertrauen.UNGEPRUEFT }
            assertEquals(listOf(ben to "m"), gesperrt.map { it.konto to it.marke })
            p.austreten(gruppe)
            assertEquals(emptyList(), wer(gruppe))
        }
    }
}
