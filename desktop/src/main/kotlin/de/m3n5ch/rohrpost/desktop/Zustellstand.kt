package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Kontaktstufe
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Richtung
import de.m3n5ch.rohrpost.kern.Zustand

/*
 * Der Stand eigener Nachrichten am PC (Paket „Stand am PC“, 22.12.2026): abgeschickt, angekommen, gelesen, in Gruppen
 * „2 von 3 gelesen“. Regeln und Worte wie am Handy (`Gruppenstatus` und `Kurzwort` dort). Reine Logik, die Oberfläche
 * steht in `Zustellansicht.kt`.
 */

/** Wie ein Stand aussieht: leise, gelesen (Zeichen im Verlauf der Hausfarben, Wort in Blau) oder Fehler. */
internal enum class Standton { LEISE, GELESEN, FEHLER }

/** Ein Wort mit seinem Zeichen. [mikrofon]: bei Sprachnachrichten daneben, ob sie angehört wurde. */
internal data class Standwort(val text: String, val form: Symbolform, val ton: Standton, val mikrofon: Standton? = null, val beschreibung: String = text)

/** Wo eine eigene Gruppennachricht bei einem Mitglied steht. */
internal class Mitgliedsstand(val name: String, val zustand: Zustand) {
    override fun toString(): String = "Mitgliedsstand($zustand)"
}

/** Ob an [n] ein Stand gehört: eigene Nachrichten, aber kein Anruf, nichts Gelöschtes, keine Einladung und keine Karte, die noch auf ein Ja wartet. */
internal fun traegtStand(n: Nachricht): Boolean =
    traegtStand(n.richtung == Richtung.AUS, n.art, geloescht = n.geloescht != null, zugestimmt = n.kontakt?.stufe == Kontaktstufe.JA)

internal fun traegtStand(eigen: Boolean, art: Nachrichtenart, geloescht: Boolean, zugestimmt: Boolean): Boolean = eigen && !geloescht && when (art) {
    Nachrichtenart.TEXT, Nachrichtenart.ANHANG, Nachrichtenart.ABSTIMMUNG -> true
    Nachrichtenart.KONTAKTKARTE -> zugestimmt
    else -> false
}

/** Das Wort zum Stand einer Nachricht zu zweit, `null`, wenn es keins gibt. */
internal fun standwort(z: Zustand, sprache: Boolean): Standwort? = when (z) {
    Zustand.WARTET -> Standwort("wird gesendet", Symbolform.UHR, Standton.LEISE)
    Zustand.GESENDET -> Standwort("abgeschickt", Symbolform.HAKEN, Standton.LEISE)
    Zustand.ANGEKOMMEN -> Standwort("angekommen", Symbolform.ZWEI_HAKEN, Standton.LEISE)
    Zustand.GELESEN -> if (sprache) Standwort("gelesen", Symbolform.GELESEN, Standton.GELESEN, Standton.LEISE, "gelesen, noch nicht angehört")
    else Standwort("gelesen", Symbolform.GELESEN, Standton.GELESEN)
    Zustand.ANGEHOERT -> Standwort("gelesen", Symbolform.GELESEN, Standton.GELESEN, Standton.GELESEN, "gelesen und angehört")
    Zustand.NICHT_GESENDET -> Standwort("nicht gesendet", Symbolform.WARNUNG, Standton.FEHLER)
    Zustand.NEU -> null
}

/** Die Mitglieder nach ihrem Stand sortiert. Wer angehört hat, zählt nicht noch einmal unter gelesen. */
internal class Gruppenstand(haken: List<Mitgliedsstand>) {
    private val sortiert = haken.sortedBy { it.name.lowercase() }
    private fun namen(vararg z: Zustand) = sortiert.filter { it.zustand in z }.map { it.name.ifBlank { "?" } }

    val angehoert = namen(Zustand.ANGEHOERT)
    val gelesen = namen(Zustand.GELESEN)
    val angekommen = namen(Zustand.ANGEKOMMEN)
    val unterwegs = namen(Zustand.WARTET, Zustand.GESENDET, Zustand.NEU)
    val nichtGesendet = namen(Zustand.NICHT_GESENDET)
    val gesamt = haken.size

    /** Es ging noch an keinen hinaus. */
    val wartetNur = unterwegs.isNotEmpty() && haken.all { it.zustand == Zustand.WARTET || it.zustand == Zustand.NICHT_GESENDET }

    /** Das kurze Wort neben der Uhrzeit: wie weit die Nachricht gekommen ist. */
    fun wort(): Standwort = when {
        angehoert.isNotEmpty() -> Standwort(anteil(angehoert, "angehört", "alle angehört"), Symbolform.MIKROFON, Standton.GELESEN)
        gelesen.isNotEmpty() -> Standwort(anteil(gelesen, "gelesen", "alle gelesen"), Symbolform.GELESEN, Standton.GELESEN)
        angekommen.isNotEmpty() -> Standwort(anteil(angekommen, "angekommen", "bei allen angekommen"), Symbolform.ZWEI_HAKEN, Standton.LEISE)
        unterwegs.isNotEmpty() -> Standwort("unterwegs", Symbolform.UHR, Standton.LEISE)
        else -> Standwort("nicht gesendet", Symbolform.WARNUNG, Standton.FEHLER)
    }

    private fun anteil(wer: List<String>, wort: String, alle: String) = if (wer.size == gesamt) alle else "${wer.size} von $gesamt $wort"

    /** Dasselbe in ganzen Worten mit Namen, für das Fenster „Wer hat es gelesen?“. */
    fun zeilen(offline: Boolean): List<Standwort> = buildList {
        fun zeile(wer: List<String>, alle: String, teils: String, form: Symbolform, ton: Standton) {
            if (wer.isNotEmpty()) add(Standwort(if (wer.size == gesamt) alle else "$teils ${aufzaehlen(wer)}", form, ton))
        }
        zeile(angehoert, "Alle haben es angehört", "Angehört von", Symbolform.MIKROFON, Standton.GELESEN)
        zeile(gelesen, "Alle haben es gelesen", "Gelesen von", Symbolform.GELESEN, Standton.GELESEN)
        zeile(angekommen, "Bei allen angekommen", "Angekommen bei", Symbolform.ZWEI_HAKEN, Standton.LEISE)
        if (wartetNur && offline) add(Standwort(WARTET_AUF_NETZ, Symbolform.UHR, Standton.FEHLER))
        else if (unterwegs.isNotEmpty()) add(Standwort("Unterwegs zu ${aufzaehlen(unterwegs)}", Symbolform.UHR, Standton.LEISE))
        if (nichtGesendet.isNotEmpty()) add(Standwort(nichtGesendetAn(nichtGesendet), Symbolform.WARNUNG, Standton.FEHLER))
    }

    override fun toString(): String = "Gruppenstand($gesamt)"
}

internal const val WARTET_AUF_NETZ = "Wartet auf das Netz. Geht von selbst raus."
private const val BESCHEID = "Bitte dem Betreiber Bescheid sagen."

private fun nichtGesendetAn(namen: List<String>) = "Nicht gesendet an ${aufzaehlen(namen)}. $BESCHEID"

/** Was unter der Blase steht, wenn jemand etwas tun muss oder es nicht von selbst weitergeht, sonst `null`. [haken] ist zu zweit leer. */
internal fun standwarnung(z: Zustand, haken: List<Mitgliedsstand>, offline: Boolean): String? {
    if (haken.isEmpty()) return when {
        z == Zustand.NICHT_GESENDET -> "Nicht gesendet. $BESCHEID"
        z == Zustand.WARTET && offline -> WARTET_AUF_NETZ
        else -> null
    }
    val g = Gruppenstand(haken)
    return listOfNotNull(
        WARTET_AUF_NETZ.takeIf { offline && g.wartetNur },
        nichtGesendetAn(g.nichtGesendet).takeIf { g.nichtGesendet.isNotEmpty() },
    ).joinToString("\n").ifEmpty { null }
}

/** Die Haken je Mitglied mit Namen: zuerst wie der Kontakt an diesem PC heißt, sonst wie im Stand der Gruppe. */
internal fun mitgliedsstaende(haken: Map<String, Zustand>, g: Gespraech?, gespraeche: List<Gespraech>): List<Mitgliedsstand> = haken.map { (konto, z) ->
    val name = gespraeche.firstOrNull { it.konto == konto && it.gruppe == null }?.name.orEmpty()
        .ifBlank { g?.gruppe?.nameVon(konto).orEmpty() }.ifBlank { "Mitglied ${konto.take(4)}" }
    Mitgliedsstand(name, z)
}
