package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufvermerk
import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Richtung
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Name eines Gesprächs in der Liste. Ohne bekannten Namen (nur Kopien vom Handy bisher) hilft ein Stück der Kennung beim Unterscheiden. */
internal fun gespraechsname(konto: String, name: String, gruppe: Boolean): String =
    name.ifBlank { "Unbekannt (${konto.take(4)})" }.let { if (gruppe) "$it (Gruppe)" else it }

private val UHR: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM. HH:mm")

internal fun uhrzeit(ms: Long, zone: ZoneId = ZoneId.of("Europe/Berlin")): String = UHR.format(Instant.ofEpochMilli(ms).atZone(zone))

/** Wer eine Nachricht schrieb: „Ich“, in Gruppen das Mitglied (sonst Kurzform der Kennung), sonst der Gesprächspartner. */
internal fun absendername(n: Nachricht, g: Gespraech?): String {
    val von = n.von
    return when {
        n.richtung == Richtung.AUS -> "Ich"
        von != null -> g?.gruppe?.nameVon(von) ?: "Mitglied ${von.take(4)}"
        else -> g?.name?.ifBlank { null } ?: "Unbekannt"
    }
}

/** Die Reaktionen als eine Zeile, etwa „👍 2  ❤️ 1“. Leer, wenn es keine gibt. */
internal fun reaktionszeile(emojis: List<String>): String =
    emojis.groupingBy { it }.eachCount().entries.joinToString("  ") { (e, n) -> if (n > 1) "$e $n" else e }

/** Die Zeile über dem Text: Absender, Zeit und, wenn bearbeitet, ein Hinweis. */
internal fun kopfzeile(n: Nachricht, g: Gespraech?): String =
    absendername(n, g) + " · " + uhrzeit(n.zeit) + if (n.bearbeitet != null) " · bearbeitet" else ""

/** Text einer Nachricht, wo es keinen Anhang gibt. */
internal fun nachrichtentext(n: Nachricht): String? = when (n.art) {
    Nachrichtenart.ANHANG -> n.text
    Nachrichtenart.ABSTIMMUNG -> n.abstimmung?.let { a ->
        (n.text ?: "Abstimmung") + a.antworten.mapIndexed { i, t -> "\n  ${i + 1}. $t (${a.waehler(i).size})" }.joinToString("")
    } ?: n.text
    Nachrichtenart.ANRUF -> n.anruf?.let { anruftext(it, n.richtung == Richtung.AUS) } ?: "Anruf"
    Nachrichtenart.KONTAKTFRAGE -> "Darf ich dich an ${n.text.orEmpty().ifBlank { "jemanden" }} weitergeben?"
    Nachrichtenart.KONTAKTKARTE -> "Kontakt: ${n.text.orEmpty().ifBlank { "Ohne Namen" }}"
    Nachrichtenart.EINLADUNG -> "Einladung: ${Einladungstext(n.text).gruppe}"
    else -> n.text ?: "[${n.art}]"
}

/** Ein Anruf im Verlauf in Worten, dieselben wie am Handy (`anrufText` in der Android-App). */
internal fun anruftext(a: Anrufvermerk, eigen: Boolean): String = when (a.ausgang) {
    Anrufausgang.VERPASST -> if (a.video) "Verpasster Videoanruf" else "Verpasster Anruf"
    Anrufausgang.ABGELEHNT -> "Abgelehnter Anruf"
    Anrufausgang.NICHT_ANGENOMMEN -> "Nicht angenommen"
    Anrufausgang.BESETZT -> "Besetzt"
    Anrufausgang.GESCHEITERT -> "Keine Verbindung"
    Anrufausgang.GESPROCHEN -> when {
        a.video && eigen -> "Dein Videoanruf"
        a.video -> "Videoanruf"
        eigen -> "Du hast angerufen"
        else -> "Anruf"
    } + " · " + anrufdauer(a.dauerMs)
}

/** Dauer als „3:07“ oder „1:02:03“, wie am Handy. */
internal fun anrufdauer(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sek = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sek) else "%d:%02d".format(m, sek)
}

/** Name zu einer Stimme: „Ich“, in Gruppen das Mitglied, sonst der Gesprächspartner. */
internal fun stimmname(konto: String, ich: String, g: Gespraech?): String = when {
    konto == ich -> "Ich"
    g?.gruppe != null -> g.gruppe?.nameVon(konto) ?: "Mitglied ${konto.take(4)}"
    else -> g?.name?.ifBlank { null } ?: "Unbekannt"
}
