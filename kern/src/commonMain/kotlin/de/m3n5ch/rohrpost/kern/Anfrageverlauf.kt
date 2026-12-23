package de.m3n5ch.rohrpost.kern

/**
 * Stand einer Anfrage zum Mitmachen im Reiter „Anfragen“ (Paket „Anfragen-Übersicht“). Den Verlauf führt nur das
 * Handy, das einladen darf, in seiner eigenen Ablage. Der Server löscht beantwortete Anfragen wie bisher.
 */
enum class Anfragestand {
    /** Wartet auf „Freigeben“ oder „Ablehnen“. */
    OFFEN,

    /** Freigegeben, das neue Handy hat sich noch nicht vorgestellt. */
    FREIGEGEBEN,

    /** Freigegeben, aber das neue Handy hat sich in der Frist der Einladung nicht eingerichtet. */
    NICHT_EINGERICHTET,

    /** Das neue Handy hat sich mit der Einladung eingerichtet und vorgestellt. */
    DABEI,

    /** Auf diesem Handy abgelehnt. */
    ABGELEHNT,

    /** 7 Tage ohne Antwort, der Server hat sie vergessen. */
    ABGELAUFEN,

    /** Beim Server vor Ablauf weg, ohne dass dieses Handy geantwortet hat (anderes eigenes Gerät, Server zurückgesetzt). */
    VERSCHWUNDEN,
}

/** Eine Zeile im Reiter „Anfragen“: wer, wann eingegangen, Stand und seit wann. */
class Anfrageeintrag(
    val nummer: Long,
    val name: String,
    val email: String,
    val eingang: Long,
    val stand: Anfragestand,
    val seit: Long,
) {
    override fun toString(): String = "Anfrageeintrag($stand)"
}

/**
 * Verlauf der Anfragen in der Ablage, ein Eintrag je Nummer unter [PRAEFIX]. Eigenes Format (Testvektor in
 * `AnfrageverlaufTest`):
 *
 * `01` (Fassung) · eingang (8 Bytes) · name (Länge 4 Bytes + UTF-8) · email (ebenso) · stand (1 Byte, gespeichert
 * nur 0 offen, 1 freigegeben, 3 dabei, 4 abgelehnt, 5 abgelaufen, 6 verschwunden) · seit (8 Bytes) · beleg der
 * Einladung (Länge 4 Bytes + Bytes, höchstens 32, leer, solange nicht freigegeben wurde).
 */
internal class Anfrageverlauf(private val ablage: Ablage) {

    private class Gespeichert(
        val eingang: Long,
        val name: String,
        val email: String,
        val stand: Anfragestand,
        val seit: Long,
        val beleg: ByteArray,
    )

    /**
     * Gleicht mit der Liste [offen] vom Server ab: Neue kommen als offen hinzu. Was hier noch offen ist, beim Server
     * aber fehlt, ist abgelaufen (nach [ANFRAGE_MS]) oder verschwunden.
     */
    fun abgleichen(offen: List<Mitmachanfrage>, jetzt: Long) {
        val aenderungen = HashMap<String, ByteArray?>()
        val nummern = offen.map { it.nummer }.toSet()
        val gespeichert = alle()
        // Nur die neuesten [MAX] behalten, damit der Verlauf nicht endlos wächst.
        val bleiben = (gespeichert.map { it.first } + nummern).distinct().sortedDescending().take(MAX).toSet()
        for (a in offen) {
            val schluessel = schluessel(a.nummer)
            if (a.nummer in bleiben && ablage.lesen(schluessel) == null) {
                aenderungen[schluessel] = bytes(Gespeichert(a.eingang, a.name, a.email, Anfragestand.OFFEN, a.eingang, ByteArray(0)))
            }
        }
        for ((nummer, g) in gespeichert) {
            if (g.stand != Anfragestand.OFFEN || nummer in nummern || nummer !in bleiben) continue
            val ablauf = g.eingang + ANFRAGE_MS
            // Eine Stunde Spielraum, falls die Uhr des Handys etwas nachgeht.
            val neu = if (jetzt >= ablauf - SPIELRAUM_MS) {
                Gespeichert(g.eingang, g.name, g.email, Anfragestand.ABGELAUFEN, ablauf, g.beleg)
            } else {
                Gespeichert(g.eingang, g.name, g.email, Anfragestand.VERSCHWUNDEN, jetzt, g.beleg)
            }
            aenderungen[schluessel(nummer)] = bytes(neu)
        }
        for (s in ablage.schluessel(PRAEFIX)) {
            val nummer = nummer(s) ?: continue
            if (nummer !in bleiben) aenderungen[s] = null
        }
        if (aenderungen.isNotEmpty()) ablage.uebernehmen(aenderungen)
    }

    /** Merkt den [beleg] der Einladung für [anfrage], bevor die Freigabe hinausgeht. Der Stand bleibt. */
    fun belegMerken(anfrage: Mitmachanfrage, beleg: ByteArray) {
        val g = ablage.lesen(schluessel(anfrage.nummer))?.let { runCatching { lesen(it) }.getOrNull() }
            ?: Gespeichert(anfrage.eingang, anfrage.name, anfrage.email, Anfragestand.OFFEN, anfrage.eingang, ByteArray(0))
        ablage.schreiben(schluessel(anfrage.nummer), bytes(Gespeichert(g.eingang, g.name, g.email, g.stand, g.seit, beleg)))
    }

    /** [anfrage] ist freigegeben, die Einladung trägt [beleg]. */
    fun freigegeben(anfrage: Mitmachanfrage, beleg: ByteArray, jetzt: Long) =
        ablage.schreiben(schluessel(anfrage.nummer), bytes(Gespeichert(anfrage.eingang, anfrage.name, anfrage.email, Anfragestand.FREIGEGEBEN, jetzt, beleg)))

    /** [anfrage] ist abgelehnt. */
    fun abgelehnt(anfrage: Mitmachanfrage, jetzt: Long) =
        ablage.schreiben(schluessel(anfrage.nummer), bytes(Gespeichert(anfrage.eingang, anfrage.name, anfrage.email, Anfragestand.ABGELEHNT, jetzt, ByteArray(0))))

    /**
     * Das Handy mit der Einladung [beleg] hat sich vorgestellt. Ohne passende Anfrage geschieht nichts. Passt auch,
     * wenn die Freigabe als gescheitert galt (Antwort des Servers verloren) und die Anfrage danach verschwand.
     */
    fun angekommen(beleg: ByteArray, jetzt: Long) {
        if (beleg.isEmpty()) return
        val (nummer, g) = alle().firstOrNull { (_, g) -> g.stand != Anfragestand.DABEI && g.beleg.contentEquals(beleg) } ?: return
        ablage.schreiben(schluessel(nummer), bytes(Gespeichert(g.eingang, g.name, g.email, Anfragestand.DABEI, jetzt, g.beleg)))
    }

    /** Alle Einträge, neueste zuerst. Freigegebene ohne Vorstellung nach [EINLADUNG_MS] gelten als nicht eingerichtet. */
    fun liste(jetzt: Long): List<Anfrageeintrag> = alle().sortedByDescending { it.first }.map { (nummer, g) ->
        val ablauf = g.seit + EINLADUNG_MS
        if (g.stand == Anfragestand.FREIGEGEBEN && jetzt >= ablauf) {
            Anfrageeintrag(nummer, g.name, g.email, g.eingang, Anfragestand.NICHT_EINGERICHTET, ablauf)
        } else {
            Anfrageeintrag(nummer, g.name, g.email, g.eingang, g.stand, g.seit)
        }
    }

    private fun alle(): List<Pair<Long, Gespeichert>> = ablage.schluessel(PRAEFIX).mapNotNull { s ->
        val nummer = nummer(s) ?: return@mapNotNull null
        val g = ablage.lesen(s)?.let { runCatching { lesen(it) }.getOrNull() } ?: return@mapNotNull null
        nummer to g
    }

    companion object {
        const val PRAEFIX = "anfrageverlauf/"
        const val MAX = 200

        /** Wie lange der Server eine offene Anfrage hält (docs/SERVER.md, Mitmachen). */
        const val ANFRAGE_MS = 7L * 24 * 60 * 60 * 1000

        /** Wie lange die Einladung nach dem Freigeben gilt (docs/SERVER.md, Einladungen). */
        const val EINLADUNG_MS = 48L * 60 * 60 * 1000

        private const val SPIELRAUM_MS = 60L * 60 * 1000

        private const val FASSUNG = 1
        private val GESPEICHERT = listOf(
            Anfragestand.OFFEN to 0, Anfragestand.FREIGEGEBEN to 1, Anfragestand.DABEI to 3,
            Anfragestand.ABGELEHNT to 4, Anfragestand.ABGELAUFEN to 5, Anfragestand.VERSCHWUNDEN to 6,
        )

        fun schluessel(nummer: Long): String = PRAEFIX + nummer.toString(16).padStart(16, '0')

        private fun nummer(schluessel: String): Long? = schluessel.removePrefix(PRAEFIX).toLongOrNull(16)

        private fun bytes(g: Gespeichert): ByteArray = eintragBytes(g.eingang, g.name, g.email, g.stand, g.seit, g.beleg)

        /** Bytes eines Eintrags (für den Testvektor sichtbar). */
        fun eintragBytes(eingang: Long, name: String, email: String, stand: Anfragestand, seit: Long, beleg: ByteArray): ByteArray {
            val code = GESPEICHERT.first { it.first == stand }.second
            return Schreiber().byte(FASSUNG).lang(eingang).text(name).text(email).byte(code).lang(seit).folge(beleg).fertig()
        }

        private fun lesen(daten: ByteArray): Gespeichert {
            val l = Leser(daten)
            if (l.byte() != FASSUNG) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val eingang = l.lang()
            val name = l.text(Inhalt.MAX_NAME)
            val email = l.text(Mitmachen.MAX_EMAIL)
            val code = l.byte()
            val stand = GESPEICHERT.firstOrNull { it.second == code }?.first ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
            val seit = l.lang()
            val beleg = l.folge(Einladungscode.BELEG)
            l.ende()
            return Gespeichert(eingang, name, email, stand, seit, beleg)
        }

        /** Liest einen Eintrag als [Anfrageeintrag] (nur für Tests). */
        internal fun eintragLesen(nummer: Long, daten: ByteArray): Anfrageeintrag =
            lesen(daten).let { Anfrageeintrag(nummer, it.name, it.email, it.eingang, it.stand, it.seit) }
    }
}
