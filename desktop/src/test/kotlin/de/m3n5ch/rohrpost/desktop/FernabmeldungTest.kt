package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Loeschauftrag
import de.m3n5ch.rohrpost.kern.Verbindung
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FernabmeldungTest {
    private val wecker = Channel<Unit>(Channel.CONFLATED)

    /** Liefert `null`, wenn nach 300 ms noch kein Auftrag da ist, dann bliebe auf dem PC alles liegen. */
    private fun warten(verbindung: Verbindung, vararg antworten: Loeschauftrag): Pair<Unit?, Int> = runBlocking {
        var gefragt = 0
        wecker.trySend(Unit)
        val fertig = withTimeoutOrNull(300) { loeschauftragAbwarten(wecker, { verbindung }, { antworten[gefragt++] }, pauseMs = 1, pauseMaxMs = 1) }
        fertig to gefragt
    }

    @Test
    fun solangeDerServerDenPcKenntFragtErNie() {
        for (v in Verbindung.entries - Verbindung.ABGEMELDET) assertEquals(null to 0, warten(v))
    }

    @Test
    fun ohneAuftragBleibtAllesLiegen() {
        val (fertig, gefragt) = warten(Verbindung.ABGEMELDET, Loeschauftrag.NEIN)
        assertNull(fertig)
        assertEquals(1, gefragt)
    }

    @Test
    fun ohneNetzFragtErWeiterBisZumAuftrag() {
        val (fertig, gefragt) = warten(Verbindung.ABGEMELDET, Loeschauftrag.SPAETER, Loeschauftrag.SPAETER, Loeschauftrag.JA)
        assertNotNull(fertig)
        assertEquals(3, gefragt)
    }

    @Test
    fun wachtAufWennDieVerbindungEndet() = runBlocking {
        var verbindung = Verbindung.VERBUNDEN
        wecker.trySend(Unit)
        withTimeout(5_000) {
            loeschauftragAbwarten(wecker, {
                verbindung.also {
                    verbindung = Verbindung.ABGEMELDET
                    wecker.trySend(Unit)
                }
            }, { Loeschauftrag.JA })
        }
    }
}
