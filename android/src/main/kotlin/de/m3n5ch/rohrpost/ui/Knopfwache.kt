package de.m3n5ch.rohrpost.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Wann die Knöpfe im Videoanruf zu sehen sind und wann ein Tipp auf sie zählt (Wunsch des Eigentümers vom
 * 08.12.2026 nach dem ersten echten Videoanruf: die Knöpfe verdeckten das Bild, eine leichte Berührung legte auf
 * oder schaltete stumm). Wie bei Signal, WhatsApp und FaceTime: Ein Tipp aufs Bild blendet die Knöpfe aus und
 * wieder ein, ohne Berührung verschwinden sie nach [AUSBLENDEN_MS] von selbst (Signal: 5 Sekunden). Ausgeblendete
 * Knöpfe gibt es nicht, sie lassen sich also auch nicht aus Versehen drücken. Der Tipp, der sie einblendet, löst
 * nichts aus, und [SPERRE_MS] lang danach zählt auch kein Knopf, damit ein schneller zweiter Tipp an derselben
 * Stelle nicht trifft, was gerade erst erschienen ist. Zeiten in Millisekunden einer stetigen Uhr.
 */
class Knopfwache(private val sperreMs: Long = SPERRE_MS) {
    /** Ob die Knöpfe zu sehen sind. Compose-Zustand, die Ansicht zeichnet sich bei jeder Änderung neu. */
    var sichtbar by mutableStateOf(true)
        private set

    /** Zählt bei jeder Berührung hoch, damit die Ansicht die Frist bis zum Ausblenden neu beginnt. */
    var anstoss by mutableIntStateOf(0)
        private set

    private var eingeblendetUm: Long? = null

    /** Ein Tipp aufs Bild (nicht auf einen Knopf): aus wird an, an wird aus. */
    fun tippAufsBild(jetzt: Long) {
        if (sichtbar) sichtbar = false else einblenden(jetzt)
    }

    /** Knöpfe zeigen, etwa wenn das Bild weg ist oder der Anruf nicht mehr läuft. Sind sie schon da, bleibt es so. */
    fun einblenden(jetzt: Long) {
        if (sichtbar) return
        sichtbar = true
        eingeblendetUm = jetzt
        anstoss++
    }

    /** Die Frist ist um: Knöpfe weg. */
    fun ausblenden() {
        sichtbar = false
    }

    /**
     * Ein Knopf wurde gedrückt: Zählt er? Nur sichtbare Knöpfe und nicht in den ersten [sperreMs] nach dem
     * Einblenden. Jede Berührung beginnt die Frist bis zum Ausblenden neu.
     */
    fun knopfZaehlt(jetzt: Long): Boolean {
        if (!sichtbar) return false
        anstoss++
        val seit = eingeblendetUm ?: return true
        return jetzt - seit >= sperreMs
    }

    companion object {
        /** So lange bleiben die Knöpfe im Videoanruf ohne Berührung stehen. */
        const val AUSBLENDEN_MS = 5_000L

        /** So lange zählt nach dem Einblenden kein Knopf. */
        const val SPERRE_MS = 400L

        /** So lange muss der Finger auf „Auflegen“ liegen, bis aufgelegt wird (Vorschlag des Eigentümers: 1 bis 1,5 s). */
        const val AUFLEGEN_HALTEN_MS = 1_000L
    }
}
