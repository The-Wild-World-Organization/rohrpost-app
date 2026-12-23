package de.m3n5ch.rohrpost

/** Wie lange ein Gespräch stumm bleibt. */
enum class Stummdauer(val ms: Long?) {
    ACHT_STUNDEN(8 * 60 * 60_000L),
    EINE_WOCHE(7 * 24 * 60 * 60_000L),
    IMMER(null),
}

/**
 * Paket „Stummschalten“: Welche Gespräche auf diesem Handy stumm sind und bis wann. Nur lokal, nie im Netz, nie in
 * der Sicherung. Stumm heißt: keine Benachrichtigung, kein Ton. Nachrichten kommen trotzdem an, Anrufe klingeln.
 * `toString()` nennt weder Konten noch Zeiten.
 */
class Stummschaltung private constructor(private val bis: Map<String, Long>) {
    /** Stumm zu [jetzt]? */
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
    }
}
