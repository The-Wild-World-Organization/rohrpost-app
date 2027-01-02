package de.m3n5ch.rohrpost.sicherung

import de.m3n5ch.rohrpost.ui.Dateiarbeit
import de.m3n5ch.rohrpost.ui.Dateiausgang
import de.m3n5ch.rohrpost.ui.Dateistand
import kotlin.test.Test
import kotlin.test.assertEquals

/** Mehrere Sicherungsdateien nacheinander, auch mit verschiedenen Notfallcodes. */
class DateienEinspielenTest {
    private fun stand(ausgang: Dateiausgang, nachrichten: Int = 0) = Dateistand(Dateiarbeit.EINSPIELEN, ausgang, nachrichten = nachrichten)

    /** [code] ist der getippte, sonst gilt der eigene „neu“. */
    private fun versuch(datei: String, code: String?): Dateistand = when {
        datei == "kaputt" -> stand(Dateiausgang.KEINE_DATEI)
        datei.startsWith(code ?: "neu") -> stand(Dateiausgang.FERTIG, 3)
        else -> stand(if (code == null) Dateiausgang.CODE else Dateiausgang.CODE_FALSCH)
    }

    private fun lauf(dateien: List<String>, code: String? = null, bisher: Dateistand = Einspielrest.LEER) =
        einspielenNacheinander(dateien, bisher) { versuch(it, code) }

    @Test
    fun nachDemAltenCodeWirdNurFuerDenRestGefragt() {
        val erst = lauf(listOf("neu-gross", "alt-klein", "alt-gross"))
        assertEquals(Dateiausgang.CODE, erst.stand.ausgang)
        assertEquals(listOf("alt-klein", "alt-gross"), erst.offen)
        val falsch = lauf(erst.offen, "falsch", erst.bisher)
        assertEquals(Dateiausgang.CODE_FALSCH, falsch.stand.ausgang)
        val dann = lauf(falsch.offen, "alt", falsch.bisher)
        assertEquals(stand(Dateiausgang.FERTIG, 9), dann.stand)
        assertEquals(emptyList(), dann.offen)
    }

    @Test
    fun dreiHandysFragenNacheinander() {
        val erst = lauf(listOf("neu", "alt", "uralt"))
        val dann = lauf(erst.offen, "alt", erst.bisher)
        // Der getippte Code passte zu einer Datei, für die letzte kommt die Frage neu.
        assertEquals(Dateiausgang.CODE, dann.stand.ausgang)
        assertEquals(listOf("uralt"), dann.offen)
    }

    @Test
    fun kaputteDateiHaeltDieAnderenNichtAufUndBleibtGenannt() {
        assertEquals(stand(Dateiausgang.KEINE_DATEI, 3), lauf(listOf("kaputt", "neu")).stand)
        val erst = lauf(listOf("kaputt", "alt"))
        assertEquals(Dateiausgang.CODE, erst.stand.ausgang)
        assertEquals(stand(Dateiausgang.KEINE_DATEI, 3), lauf(erst.offen, "alt", erst.bisher).stand)
    }
}
