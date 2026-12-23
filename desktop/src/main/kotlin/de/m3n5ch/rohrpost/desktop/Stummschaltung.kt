package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Ablage

/** Wie lange ein Gespräch stumm bleibt (dieselben drei Zeiten wie am Handy). */
internal enum class Stummdauer(val ms: Long?) {
    ACHT_STUNDEN(8 * 60 * 60_000L),
    EINE_WOCHE(7 * 24 * 60 * 60_000L),
    IMMER(null),
}

/**
 * Welche Gespräche auf diesem PC stumm sind und bis wann. Nur lokal je Gerät, nie im Netz. Stumm heißt: keine
 * Windows-Meldung bei neuen Nachrichten. Nachrichten kommen trotzdem an, Anrufe melden sich weiter. Gespeichert wird
 * in der verschlüsselten [Ablage] des PCs. Das Format ist das der Android-App (`app/stumm`: je Zeile Konto, Leerzeichen,
 * Ende in Millisekunden), `toString()` nennt weder Konten noch Zeiten.
 */
internal class Stummschaltung private constructor(private val bis: Map<String, Long>) {
    fun stumm(konto: String, jetzt: Long): Boolean = bis[konto]?.let { it > jetzt } ?: false

    /** Bis wann stumm, [IMMER] für ohne Ende, `null` wenn nicht stumm. */
    fun bis(konto: String, jetzt: Long): Long? = bis[konto]?.takeIf { it > jetzt }

    fun setzen(konto: String, dauer: Stummdauer, jetzt: Long): Stummschaltung =
        Stummschaltung(bis + (konto to (dauer.ms?.let { jetzt + it } ?: IMMER)))

    fun aufheben(konto: String): Stummschaltung = Stummschaltung(bis - konto)

    /** Wirft Abgelaufenes weg. */
    fun bereinigt(jetzt: Long): Stummschaltung = Stummschaltung(bis.filterValues { it > jetzt })

    fun leer(): Boolean = bis.isEmpty()

    fun speichern(): ByteArray = bis.entries.sortedBy { it.key }.joinToString("\n") { "${it.key} ${it.value}" }.encodeToByteArray()

    override fun toString(): String = "Stummschaltung(${bis.size})"

    companion object {
        const val IMMER = Long.MAX_VALUE
        const val SCHLUESSEL = "app/stumm"
        val KEINE = Stummschaltung(emptyMap())

        /** Liest, was [speichern] schrieb. Kaputte Zeilen werden übergangen. */
        fun lesen(bytes: ByteArray?): Stummschaltung {
            if (bytes == null) return KEINE
            val karte = HashMap<String, Long>()
            for (zeile in bytes.decodeToString().lineSequence()) {
                val teile = zeile.split(' ')
                if (teile.size != 2 || teile[0].isEmpty()) continue
                karte[teile[0]] = teile[1].toLongOrNull() ?: continue
            }
            return Stummschaltung(karte)
        }

        fun lesen(ablage: Ablage): Stummschaltung = lesen(ablage.lesen(SCHLUESSEL))
    }
}
