package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.desktop.sprache.Ton
import kotlin.math.sqrt

/**
 * Rund um das Erkennen, ohne Prozess und Oberfläche testbar: Ton an leisen Stellen in Stücke teilen, Stille gar nicht
 * erst abschreiben (whisper erfindet dort Sätze) und den Text säubern. Kein Text kommt in ein Log (AGENTS.md, Regel 4).
 */
internal object Abschrifttext {
    /** So lang ist ein Stück höchstens: Ein Diktat muss nie länger auf eine laufende Abschrift warten. */
    const val STUECK_MS = 60_000L

    /** In den letzten so vielen Millisekunden eines Stücks sucht [stuecke] die leiseste Stelle. */
    private const val SUCHE_MS = 5_000L

    /** Lauteste 100 ms darunter (von 32767): Stille. Leises Sprechen liegt weit darüber. */
    private const val STILLE = 40.0

    /** Was whisper aus Rauschen macht, weil es mit Untertiteln gelernt hat. Nur, wenn ein Stück aus nichts anderem besteht. */
    private val ERFUNDEN = Regex(
        """Untertitel(ung)?(\.|( im Auftrag)? (der|des|von|vom)) (Amara\.org(-Community)?|ZDF|SWR|WDR|BR|NDR|funk)( für funk)?([,.]? \d{4})?[.!]?""",
        RegexOption.IGNORE_CASE,
    )

    /** Geräusche, die whisper beschreibt, etwa `[Musik]` oder `*Lachen*`. */
    private val GERAEUSCH = Regex("""\[[^\[\]]{1,30}]|\*[^*\n]{1,30}\*""")

    /** Teilt [ton] in Stücke von höchstens [laengeMs], geschnitten an der leisesten Stelle, damit kein Wort zerreißt. */
    fun stuecke(ton: Ton, laengeMs: Long = STUECK_MS): List<Ton> {
        val laenge = (laengeMs * ton.rate / 1000).toInt()
        val aus = ArrayList<Ton>()
        var von = 0
        while (von < ton.proben.size) {
            val bis = schnitt(ton, von, laenge)
            aus += Ton(ton.proben.copyOfRange(von, bis), ton.rate)
            von = bis
        }
        return aus
    }

    private fun schnitt(ton: Ton, von: Int, laenge: Int): Int {
        val ziel = von + laenge
        if (ziel >= ton.proben.size) return ton.proben.size
        val fenster = ton.rate / 10
        var beste = ziel
        var leiseste = Double.MAX_VALUE
        var i = maxOf(von + 1, ziel - minOf(SUCHE_MS * ton.rate / 1000, laenge / 2L).toInt())
        while (i + fenster <= ziel) {
            val e = lautstaerke(ton.proben, i, fenster)
            if (e < leiseste) {
                leiseste = e
                beste = i + fenster / 2
            }
            i += fenster / 2
        }
        return beste
    }

    /** Ob im ganzen [ton] nichts zu hören ist. */
    fun still(ton: Ton): Boolean {
        val fenster = maxOf(1, ton.rate / 10)
        var i = 0
        while (i < ton.proben.size) {
            if (lautstaerke(ton.proben, i, minOf(fenster, ton.proben.size - i)) >= STILLE) return false
            i += fenster
        }
        return true
    }

    private fun lautstaerke(p: ShortArray, von: Int, n: Int): Double {
        var summe = 0.0
        for (k in von until von + n) summe += p[k].toDouble() * p[k]
        return sqrt(summe / n)
    }

    /** Fügt die Texte der Stücke zusammen: Leerraum zusammengezogen, Steuerzeichen, Geräusche, Erfundenes und bloße Satzzeichen (aus Rauschen) weg. Leer, wenn nichts bleibt. */
    fun zusammen(teile: List<String>): String =
        teile.map(::sauber).filter { it.any(Char::isLetterOrDigit) && !ERFUNDEN.matches(it) }.joinToString(" ")

    private fun sauber(s: String): String =
        s.replace(GERAEUSCH, " ").map { if (it.isISOControl()) ' ' else it }.joinToString("").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    /** Text im Schreibfeld nach dem Diktat: [vorher] bleibt, das Gesagte kommt dahinter (wie `Diktattext` am Handy). */
    fun imFeld(vorher: String, gesagt: String): String = when {
        gesagt.isBlank() -> vorher
        vorher.isBlank() -> gesagt.replaceFirstChar { it.uppercase() }
        vorher.last().isWhitespace() -> vorher + gesagt
        else -> "$vorher $gesagt"
    }
}
