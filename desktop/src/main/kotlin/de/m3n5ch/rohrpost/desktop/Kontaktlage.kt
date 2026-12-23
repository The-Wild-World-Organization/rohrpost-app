package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Kontaktcode
import de.m3n5ch.rohrpost.kern.Kontaktstufe
import de.m3n5ch.rohrpost.kern.Kontaktvermerk
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Richtung
import de.m3n5ch.rohrpost.kern.Weblink
import de.m3n5ch.rohrpost.kern.Zustand

/*
 * Kontaktcode und „Kontakt teilen“ am PC (Paket „Personen am PC“, 22.12.2026), Regeln wie am Handy. Reine Logik,
 * das strenge Lesen macht der Kern.
 */

/** Wie eine Kontaktfrage oder Kontaktkarte gerade steht. */
internal enum class Kontaktlage {
    FRAGE_OFFEN, FRAGE_JA, FRAGE_NEIN, FRAGE_VORBEI,

    /** Eigene Karte: gefragt, zugestimmt, abgelehnt, ohne Antwort verfallen, Frage ging nicht hinaus. */
    GEFRAGT, GETEILT, ABGELEHNT, KEINE_ANTWORT, NICHT_GEFRAGT,

    /** Fremde Karte. */
    HINZUFUEGEN, SCHON_DA, NICHT_MOEGLICH,
}

/**
 * Die Lage einer Frage ([frage]) oder Karte mit dem Vermerk [k]. [eigene]: hier geteilt, [ungesendet]: die Frage ging
 * nicht hinaus. [antwortbar] und [schonDa] fragt sie nur, wenn es darauf ankommt.
 */
internal fun kontaktlage(
    frage: Boolean, eigene: Boolean, ungesendet: Boolean, k: Kontaktvermerk, jetzt: Long,
    pruefen: (Kontaktcode) -> Kontaktfehler?, antwortbar: () -> Boolean, schonDa: (String) -> Boolean,
): Kontaktlage {
    val code = k.code
    return when {
        frage -> when (k.stufe) {
            Kontaktstufe.JA -> Kontaktlage.FRAGE_JA
            Kontaktstufe.NEIN -> Kontaktlage.FRAGE_NEIN
            Kontaktstufe.OFFEN -> if (antwortbar()) Kontaktlage.FRAGE_OFFEN else Kontaktlage.FRAGE_VORBEI
        }
        eigene -> when (k.stufe) {
            Kontaktstufe.JA -> Kontaktlage.GETEILT
            Kontaktstufe.NEIN -> Kontaktlage.ABGELEHNT
            Kontaktstufe.OFFEN -> when {
                ungesendet -> Kontaktlage.NICHT_GEFRAGT
                k.abgelaufen(jetzt) -> Kontaktlage.KEINE_ANTWORT
                else -> Kontaktlage.GEFRAGT
            }
        }
        code == null || pruefen(code) != null -> Kontaktlage.NICHT_MOEGLICH
        schonDa(code.konto) -> Kontaktlage.SCHON_DA
        else -> Kontaktlage.HINZUFUEGEN
    }
}

/** Die Lage von [n], `null`, wenn es keine Kontaktfrage, Kontaktkarte oder Einladung in eine Gruppe ist. */
internal fun kontaktlage(b: Briefdienst, n: Nachricht): Kontaktlage? {
    if (n.art == Nachrichtenart.EINLADUNG) {
        val eigene = n.richtung == Richtung.AUS
        return kontaktlage(
            !eigene, eigene, n.zustand == Zustand.NICHT_GESENDET, n.kontakt ?: return null, System.currentTimeMillis(),
            { null }, { b.kannEinladungAntworten(n) }, { false },
        )
    }
    if (n.art != Nachrichtenart.KONTAKTFRAGE && n.art != Nachrichtenart.KONTAKTKARTE) return null
    return kontaktlage(
        n.art == Nachrichtenart.KONTAKTFRAGE, n.richtung == Richtung.AUS, n.zustand == Zustand.NICHT_GESENDET, n.kontakt ?: return null,
        System.currentTimeMillis(), { kontaktPruefen(it, b.adresse.konto, b.server) }, { b.kannKontaktAntworten(n) }, { b.verlauf.gibtEs(it) },
    )
}

/** Warum sich ein Kontakt nicht hinzufügen lässt. */
internal enum class Kontaktfehler(val satz: String) {
    KEINER("Das ist kein Kontaktcode. Bitte den ganzen Link oder Code einfügen."),
    EIGENES("Das ist dein eigener Code. Den braucht die andere Person."),
    ANDERER_SERVER("Dieser Code gehört zu einem anderen Rohrpost-Server."),
}

/** Ob sich [code] hinzufügen lässt, `null` heißt ja. */
internal fun kontaktPruefen(code: Kontaktcode, ich: String, server: String): Kontaktfehler? = when {
    code.konto == ich -> Kontaktfehler.EIGENES
    code.server != server -> Kontaktfehler.ANDERER_SERVER
    else -> null
}

private val LINK = Regex("rohrpost:[A-Za-z0-9_-]+|" + Weblink.MUSTER.pattern)

/** Länger ist kein Text, in dem ein Kontaktlink gesucht wird (wie am Handy). */
private const val LINK_MAX = 4096

/** Der erste Kontaktcode in [text], als Link oder Code, auch mitten in einem Satz. `null`, wenn keiner darin steht. */
internal fun kontaktFinden(text: String): Kontaktcode? = LINK.findAll(text.take(LINK_MAX)).firstNotNullOfOrNull { fund ->
    try {
        when {
            Weblink.istWeblink(fund.value) -> Weblink.kontaktLesen(fund.value)
            Kontaktcode.istKontaktcode(fund.value) -> Kontaktcode.lesen(fund.value)
            else -> null
        }
    } catch (_: Exception) {
        // Eine Einladung oder ein beschädigter Link: der nächste.
        null
    }
}
