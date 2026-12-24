package de.m3n5ch.rohrpost.server

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WartebremseTest {
    private val uhr = System::currentTimeMillis

    /** Startet [anzahl] wartende Abfragen je Kennung und zählt, wie oft jede die Datenbank fragt. */
    private fun abfragen(bremse: Wartebremse, kennungen: List<String>): List<Int> = runBlocking {
        val ende = uhr() + 4 * WARTEN_SCHRITT_MS
        kennungen.map { kennung ->
            async {
                val zaehler = AtomicInteger()
                bremse.abwarten(kennung, ende, { true }) { zaehler.incrementAndGet() }
                zaehler.get()
            }
        }.awaitAll()
    }

    @Test
    fun ueberDerGrenzeJeKennungNurZweiAbfragen() {
        val anzahl = abfragen(Wartebremse(uhr, jeKennung = 2, gesamt = 10), List(5) { "a" })
        assertEquals(3, anzahl.count { it == 2 }, "$anzahl")
        assertTrue(anzahl.count { it > 2 } == 2, "$anzahl")
    }

    @Test
    fun ueberDerGesamtgrenzeNurZweiAbfragen() {
        val anzahl = abfragen(Wartebremse(uhr, jeKennung = 2, gesamt = 3), List(6) { "k$it" })
        assertEquals(3, anzahl.count { it == 2 }, "$anzahl")
    }

    @Test
    fun plaetzeWerdenWiederFrei() {
        val bremse = Wartebremse(uhr, jeKennung = 1, gesamt = 1)
        repeat(2) { assertTrue(abfragen(bremse, listOf("a")).single() > 2) }
    }

    @Test
    fun fertigerStandEndetSofortOhnePlatz() = runBlocking {
        val bremse = Wartebremse(uhr, jeKennung = 1, gesamt = 1)
        val zaehler = AtomicInteger()
        bremse.abwarten("a", uhr() + 10_000, { false }) { zaehler.incrementAndGet() }
        assertEquals(1, zaehler.get())
    }
}
