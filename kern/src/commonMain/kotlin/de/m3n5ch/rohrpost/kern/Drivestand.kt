package de.m3n5ch.rohrpost.kern

/**
 * Was die tägliche Sicherung nach Google Drive sich merkt. Liegt verschlüsselt in der Ablage, weil Prüfsummen von
 * Anhängen und die Adresse eines laufenden Uploads nicht offen auf dem Handy stehen sollen. Gehört nur zu diesem
 * Handy und geht nie mit in eine Sicherung.
 *
 * Format 1: Byte 1, Byte Schalter, lang eingeschaltet, lang bestätigt, lang grossZeit, Folge der Prüfsummen,
 * lang gemeldet, Byte Zustimmung fehlt, Byte Upload offen, dann gegebenenfalls [DriveUpload], zuletzt Text grossId.
 */
data class Drivestand(
    val an: Boolean = false,
    val eingeschaltet: Long = 0,
    /** Zeit der letzten Sicherung, die Google mit passender Größe und Prüfsumme bestätigt hat. */
    val bestaetigt: Long = 0,
    /** Zeit der letzten bestätigten großen Datei. */
    val grossZeit: Long = 0,
    /** Anhänge, die in der letzten großen Datei liegen. */
    val grossSummen: Set<String> = emptySet(),
    val gemeldet: Long = 0,
    val zustimmungFehlt: Boolean = false,
    val offen: DriveUpload? = null,
    /** Kennung dieser großen Datei bei Google. Die kleinen Dateien sind nur mit ihr vollständig. */
    val grossId: String = "",
) {
    internal fun fertig(): ByteArray {
        val s = Schreiber().byte(FORMAT).byte(if (an) 1 else 0).lang(eingeschaltet).lang(bestaetigt).lang(grossZeit)
        s.summen(grossSummen).lang(gemeldet).byte(if (zustimmungFehlt) 1 else 0)
        val u = offen ?: return s.byte(0).text(grossId).fertig()
        s.byte(1).byte(if (u.gross) 1 else 0).text(u.name).text(u.sitzung).lang(u.laenge).text(u.md5).lang(u.begonnen)
        return s.summen(u.summen).text(grossId).fertig()
    }

    internal companion object {
        private const val FORMAT = 1

        private fun Schreiber.summen(summen: Set<String>): Schreiber = apply {
            zahl(summen.size)
            summen.sorted().forEach { text(it) }
        }

        private fun Leser.summen(): Set<String> = List(zahl()) { text(64) }.toSet()

        /** Fehlt sie (Stand aus einer Probe), ist die nächste Datei wieder eine große. */
        private fun Leser.grossId(): String = if (amEnde()) "" else text(200)

        /** Ein unbekanntes oder kaputtes Format heißt: noch nichts eingerichtet. */
        fun lesen(bytes: ByteArray): Drivestand = runCatching {
            val l = Leser(bytes)
            require(l.byte() == FORMAT)
            val stand = Drivestand(
                an = l.byte() == 1,
                eingeschaltet = l.lang(),
                bestaetigt = l.lang(),
                grossZeit = l.lang(),
                grossSummen = l.summen(),
                gemeldet = l.lang(),
                zustimmungFehlt = l.byte() == 1,
            )
            if (l.byte() != 1) return@runCatching stand.copy(grossId = l.grossId())
            val gross = l.byte() == 1
            stand.copy(
                offen = DriveUpload(
                    gross = gross,
                    name = l.text(200),
                    sitzung = l.text(8192),
                    laenge = l.lang(),
                    md5 = l.text(32),
                    begonnen = l.lang(),
                    summen = l.summen(),
                ),
                grossId = l.grossId(),
            )
        }.getOrDefault(Drivestand())
    }
}

/** Ein angefangener Upload, den der nächste Lauf fortsetzt. */
data class DriveUpload(
    val gross: Boolean,
    val name: String,
    /** Adresse der Upload-Sitzung bei Google. Wer sie kennt, kann in sie schreiben. */
    val sitzung: String,
    val laenge: Long,
    val md5: String,
    val begonnen: Long,
    val summen: Set<String>,
) {
    override fun toString(): String = "DriveUpload(…)"
}
