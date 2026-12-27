package de.m3n5ch.rohrpost.server

import java.net.Inet6Address
import java.net.InetAddress

/**
 * Höchstens [ANZAHL] neue Kopplungen je Netzadresse, solange eine Kopplung gilt ([KOPPLUNG_MS]). `POST /v1/kopplungen`
 * braucht keine Anmeldung, ohne diese Grenze könnte ein Einzelner alle Plätze ([Speicher.KOPPLUNGEN_MAX]) belegen und
 * niemand mehr einen PC koppeln. Mit eigener Zählung gilt dasselbe für `POST /v1/rueckholungen/einloesen`.
 *
 * Die Adressen stehen nur im Arbeitsspeicher, nie in Logs oder in der Datenbank (Regel 4). Abgelaufene fallen bei der
 * nächsten neuen Kopplung weg, ein Neustart vergisst alle.
 */
internal class Kopplungsbremse(private val uhr: () -> Long) {
    private val zeiten = HashMap<String, ArrayDeque<Long>>()

    /** Zählt eine neue Kopplung von [adresse]. `false`, wenn sie zu viel wäre, dann zählt sie nicht mit. */
    @Synchronized
    fun erlaubt(adresse: String): Boolean {
        val jetzt = uhr()
        zeiten.values.forEach { d -> while (d.isNotEmpty() && jetzt - d.first() > KOPPLUNG_MS) d.removeFirst() }
        zeiten.values.removeAll { it.isEmpty() }
        val schluessel = adressgruppe(adresse)
        // Ist die Liste voll, zählt eine neue Adresse nicht mit. Die Grenze für alle zusammen gilt trotzdem.
        if (zeiten.size >= GRENZE && schluessel !in zeiten) return true
        val liste = zeiten.getOrPut(schluessel) { ArrayDeque() }
        if (liste.size >= ANZAHL) return false
        liste.addLast(jetzt)
        return true
    }

    companion object {
        const val ANZAHL = 10
        private const val GRENZE = 10_000
    }
}

/**
 * IPv6 zählt je /64 (ein Anschluss bekommt meist ein ganzes /64 und könnte sonst die Adresse wechseln), IPv4 je
 * Adresse. Was keine IP-Adresse ist, zählt als solches.
 */
internal fun adressgruppe(adresse: String): String {
    if (!adresse.contains(':')) return adresse
    return try {
        val bytes = (InetAddress.getByName(adresse) as? Inet6Address)?.address ?: return adresse
        bytes.copyOf(8).joinToString("") { "%02x".format(it) } + "/64"
    } catch (_: Exception) {
        adresse
    }
}
