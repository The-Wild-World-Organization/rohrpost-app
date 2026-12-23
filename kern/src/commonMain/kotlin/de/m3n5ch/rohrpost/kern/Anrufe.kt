package de.m3n5ch.rohrpost.kern

/**
 * Bekommt die Anrufsignale, die ankommen (seit M9a), für RingRTC in der App. Aufgerufen wird außerhalb jeder Sperre
 * des Briefträgers, auf dem Faden, der die Nachricht abgeholt hat, für jedes Signal genau einmal.
 *
 * [alterMs] ist die Zeit seit dem Eingang beim Server (RingRTC verwirft zu alte Angebote selbst), [identitaet] der
 * Identitätsschlüssel des Absenders, wie libsignal ihn serialisiert (33 Bytes), den RingRTC in den Schlüsseltausch
 * des Anrufs einbindet.
 */
fun interface Anrufempfang {
    fun signal(von: Geraeteadresse, signal: Anrufsignal, alterMs: Long, identitaet: ByteArray)
}

/**
 * Zugang zum Vermittlungsknoten für Anrufe (seit M9a), vom eigenen Server (`GET /v1/turn`), der ihn bei Cloudflare
 * Realtime TURN holt. Adressen und Zugangsdaten stehen nie im Code (AGENTS.md, Regel 6). [gueltigBis] in ms.
 */
class Turnzugang(val server: List<Iceserver>, val gueltigBis: Long) {
    override fun toString(): String = "Turnzugang"
}

/**
 * Ein Eintrag für die ICE-Server von WebRTC: [adressen] (`stun:`, `turn:` oder `turns:`), bei TURN mit
 * [benutzer] und [kennwort]. `toString()` zeigt keine Zugangsdaten.
 */
class Iceserver(val adressen: List<String>, val benutzer: String?, val kennwort: String?) {
    override fun toString(): String = "Iceserver"
}
