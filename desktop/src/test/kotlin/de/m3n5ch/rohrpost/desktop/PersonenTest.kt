package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Paket „Personen am PC“: wer unter „Personen“ steht, in welcher Reihenfolge und unter welchem Buchstaben. Erfundene Namen.
class PersonenTest {
    private val ich = "00000000-0000-4000-8000-000000000001"
    private fun konto(n: Int) = "00000000-0000-4000-8000-%012d".format(n)

    @Test
    fun sortiertNachDeutschemAbcOhneNamenHinten() {
        val liste = Personen.liste(
            listOf(konto(2) to "Zoe", konto(3) to "", konto(4) to "ärger", konto(5) to "Anna", konto(6) to "bernd"),
            emptyList(),
            ich,
        )
        assertEquals(listOf("Anna", "ärger", "bernd", "Zoe", ""), liste.map { it.name })
    }

    @Test
    fun ohneBuchstabenHintenUndJederBuchstabeEinmal() {
        val liste = Personen.liste(
            listOf(konto(2) to "3 Tannen", konto(3) to "", konto(4) to "Anna", konto(5) to "😀 Mama", konto(6) to "(Oma)"),
            emptyList(),
            ich,
        )
        assertEquals("Anna", liste.first().name)
        assertEquals("", liste.last().name)
        val buchstaben = liste.map { Personen.buchstabe(it.name) }
        assertEquals(buchstaben.distinct().size, buchstaben.zipWithNext().count { (a, b) -> a != b } + 1)
    }

    @Test
    fun eigenesKontoUndDoppelteFehlen() {
        val liste = Personen.liste(listOf(ich to "Ich", konto(2) to "Anna", konto(2) to "Anna"), emptyList(), ich)
        assertEquals(listOf(konto(2)), liste.map { it.konto })
    }

    @Test
    fun gemeinsameGruppenNachAbc() {
        val gruppen = listOf(
            Gruppenmitglieder("g1", "Wandern", setOf(ich, konto(2), konto(3))),
            Gruppenmitglieder("g2", "Familie", setOf(ich, konto(2))),
        )
        val liste = Personen.liste(listOf(konto(2) to "Anna", konto(3) to "Bernd", konto(4) to "Clara"), gruppen, ich)
        assertEquals(listOf("Familie", "Wandern"), liste[0].gruppen.map { it.name })
        assertEquals(listOf("g1"), liste[1].gruppen.map { it.kennung })
        assertTrue(liste[2].gruppen.isEmpty())
    }

    @Test
    fun schluesselwechselKommtMit() {
        val liste = Personen.liste(listOf(konto(2) to "Anna", konto(3) to "Bernd"), emptyList(), ich) { it == konto(3) }
        assertEquals(listOf(false, true), liste.map { it.schluesselGeaendert })
    }

    @Test
    fun anfangsbuchstaben() {
        assertEquals("A", Personen.buchstabe("Anna"))
        assertEquals("A", Personen.buchstabe(" ärger"))
        assertEquals("O", Personen.buchstabe("Özil"))
        assertEquals("#", Personen.buchstabe("3 Tannen"))
        assertEquals("#", Personen.buchstabe(""))
        assertEquals("#", Personen.buchstabe("😀 Mama"))
    }

    @Test
    fun sucheIgnoriertGrossKlein() {
        val liste = Personen.liste(listOf(konto(2) to "Anna", konto(3) to "Hanna", konto(4) to "Bernd"), emptyList(), ich)
        assertEquals(listOf("Anna", "Hanna"), Personen.filtern(liste, " anna ").map { it.name })
        assertEquals(3, Personen.filtern(liste, "").size)
    }

    @Test
    fun keinKontoImToString() {
        val p = Personen.liste(listOf(konto(2) to "Anna"), emptyList(), ich).single()
        assertTrue(konto(2) !in p.toString() && "Anna" !in p.toString())
    }

    @Test
    fun namenWerdenNachBytesGekuerztOhneZeichenZuZerteilen() {
        assertEquals("Anna", Personen.gekuerzt("Anna", 64))
        assertEquals("", Personen.gekuerzt("", 64))
        assertEquals("ää", Personen.gekuerzt("äää", 5))
        assertEquals("a", Personen.gekuerzt("a😀", 4))
        assertEquals("a😀", Personen.gekuerzt("a😀b", 5))
    }
}
