package de.m3n5ch.rohrpost.ui

/**
 * Die Infoseite mit Anleitung und Neuigkeiten liegt auf dem eigenen Server unter `<server>/hilfe` (Hilfe.kt im
 * Server). Die App öffnet sie nur im Browser und spricht selbst mit niemand anderem (Regel 6). Die Adresse kommt
 * aus der eingestellten Serveradresse, nie aus dem Code.
 */
object Hilfeseite {
    private val SERVER = Regex("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?|http://(127[.]0[.]0[.]1|localhost)(:[0-9]{1,5})?")

    /** `<server>/hilfe` oder `null`, wenn die Serveradresse nicht die erwartete Form hat. */
    fun adresse(server: String): String? = seite(server, "hilfe")

    /** `<server>/datenschutz` (Paket „Store-reif“), sonst wie [adresse]. */
    fun datenschutz(server: String): String? = seite(server, "datenschutz")

    private fun seite(server: String, pfad: String): String? {
        val basis = server.trim().trimEnd('/')
        return if (SERVER.matches(basis)) "$basis/$pfad" else null
    }
}
