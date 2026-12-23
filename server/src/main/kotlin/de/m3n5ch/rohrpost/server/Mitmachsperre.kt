package de.m3n5ch.rohrpost.server

import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * Sperre nach falschem Mitmach-Wort (0.47, Wunsch des Eigentümers vom 14.12.2026): Nach [VERSUCHE] Fehlversuchen
 * innerhalb einer Stunde nimmt der Server von dieser Adresse eine Stunde lang keine Anfrage zum Mitmachen an.
 *
 * Nur befristet, weil sich Handys im Mobilfunk oft eine Adresse teilen. Gilt nur für `POST /v1/anfragen`, nie
 * für Nachrichten. Die Adressen stehen nur im Arbeitsspeicher, nie in Logs oder in der Datenbank (Regel 4), ein
 * Neustart vergisst sie.
 */
class Mitmachsperre(private val uhr: () -> Long) {
    private class Stand(val erster: Long, val fehler: Int, val gesperrtBis: Long)

    private val staende = ConcurrentHashMap<String, Stand>()

    // Gesamtdeckel über alle Adressen: Wer Adressen fälscht oder die Liste füllt, kann trotzdem nur GLOBAL_VERSUCHE
    // Wörter pro Stunde raten. Danach nimmt der Server bis zum Ablauf der Stunde von niemandem eine Anfrage an.
    private val schloss = Any()
    private var globalErster = 0L
    private var globalFehler = 0

    /** Ist [adresse] gerade gesperrt (oder der Gesamtdeckel erreicht)? */
    fun gesperrt(adresse: String): Boolean =
        (staende[gruppe(adresse)]?.gesperrtBis ?: 0) > uhr() || globalGesperrt(uhr())

    private fun globalGesperrt(jetzt: Long): Boolean = synchronized(schloss) {
        globalFehler >= GLOBAL_VERSUCHE && globalErster >= jetzt - DAUER_MS
    }

    private fun globalZaehlen(jetzt: Long): Boolean = synchronized(schloss) {
        if (globalFehler == 0 || globalErster < jetzt - DAUER_MS) {
            globalErster = jetzt
            globalFehler = 0
        }
        globalFehler++
        globalFehler >= GLOBAL_VERSUCHE
    }

    /** Ein falsches Wort von [adresse]. `true`, wenn sie damit gesperrt ist. */
    fun fehlversuch(adresse: String): Boolean {
        val jetzt = uhr()
        val schluessel = gruppe(adresse)
        aufraeumen(jetzt)
        val global = globalZaehlen(jetzt)
        // Ist die Liste trotzdem voll, zählt eine neue Adresse nicht mit: lieber kurz ohne Sperre als ohne Speicher.
        if (staende.size >= GRENZE && !staende.containsKey(schluessel)) return global
        val neu = staende.compute(schluessel) { _, alt ->
            val frisch = alt == null || alt.erster < jetzt - DAUER_MS
            val fehler = if (frisch) 1 else alt.fehler + 1
            val erster = if (frisch) jetzt else alt.erster
            Stand(erster, fehler, if (fehler >= VERSUCHE) jetzt + DAUER_MS else 0)
        }!!
        return neu.gesperrtBis > jetzt || global
    }

    /** Abgelaufenes fliegt raus, Gesperrtes nie vor Ablauf. */
    private fun aufraeumen(jetzt: Long) {
        staende.entries.removeIf { it.value.erster < jetzt - DAUER_MS && it.value.gesperrtBis <= jetzt }
    }

    /**
     * IPv6 zählt je /64 (ein Anschluss bekommt meist ein ganzes /64 und könnte sonst die Adresse wechseln), IPv4 je
     * Adresse. Was keine IP-Adresse ist, zählt als solches.
     */
    private fun gruppe(adresse: String): String {
        if (!adresse.contains(':')) return adresse
        return try {
            val bytes = (InetAddress.getByName(adresse) as? Inet6Address)?.address ?: return adresse
            bytes.copyOf(8).joinToString("") { "%02x".format(it) } + "/64"
        } catch (_: Exception) {
            adresse
        }
    }

    companion object {
        const val VERSUCHE = 3
        const val GLOBAL_VERSUCHE = 30
        const val DAUER_MS = 60L * 60 * 1000
        private const val GRENZE = 10_000
    }
}
