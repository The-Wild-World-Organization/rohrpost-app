package de.m3n5ch.rohrpost.kern

/**
 * Die Übergabe des Verlaufs vom Handy an den gekoppelten PC (seit dem Paket „Chats auf dem PC“, Typ 70).
 *
 * Das Handy sammelt Kontakte und Verlauf (nur, was auch die Sicherung kennt, aber ohne den privaten
 * Identitätsschlüssel), verschlüsselt es wie jeden Anhang ([Anhangsverschluesselung], AES-256-CBC und HMAC aus
 * der Plattform), legt es beim Server ab und schickt dem PC in einer versiegelten Nachricht den Verweis
 * ([Inhalt.Verlaufsuebergabe]). Der Server sieht nur einen Anhang mehr (30 Tage).
 *
 * Klartext, Format 1: `byte 1 ‖ text konto ‖ lang zeit ‖ zahl anzahl ‖ (text schlüssel ‖ folge wert)*`, Schlüssel
 * streng aufsteigend, danach nichts. Testvektor in `VerlaufsuebergabeTest`.
 *
 * Ist eine Nachricht gelöscht, trägt ihr Wert unter `vkennung/` hinten ein Byte mehr, die [Loeschart]. Neue Bereiche
 * lehnt ein älterer PC ab, diesen Wert überliest er.
 *
 * Nicht dabei sind Sitzungen, Prekeys, Registrierung, Zugang, Ausgang, Einladungen und offene Fragen: Das gehört
 * zum einzelnen Gerät. Anhänge selbst gehen nicht mit, nur ihre Einträge samt Schlüssel, der PC lädt sie beim
 * Öffnen vom Server (er hält sie 30 Tage, sonst aus der Sicherung).
 */
internal object Verlaufsuebergabe {
    const val KLARTEXT_MAX = 64 * 1024 * 1024
    private const val FORMAT = 1
    private const val SCHLUESSEL_MAX = 512

    /** Bereiche, die mitgehen (Schlüssel beginnen damit). */
    val BEREICHE = listOf(
        Verlauf.GESPRAECH, Verlauf.SPITZNAME, Verlauf.VERLAUF, Verlauf.VKENNUNG, Verlauf.ANHANG, Verlauf.GRUPPE, Verlauf.HAKEN,
        Verlauf.BEARBEITET, Verlauf.REAKTION, Verlauf.ABSTIMMUNG, Verlauf.STIMME, Verlauf.ZITAT, Verlauf.KONTAKT,
        Verlauf.ERSETZT, Verlauf.ERSETZT_NEU,
        // Öffentliche Schlüssel der Kontakte samt Vertrauen und die Profilschlüssel (ohne sie bräche am PC die Zustellung an Kontakte).
        Schluesselspeicher.IDENTITAET, Schluesselspeicher.WECHSEL, Brieftraeger.PROFIL,
    )

    private fun gehoertHinein(schluessel: String): Boolean =
        schluessel == Brieftraeger.PROFIL_EIGEN || BEREICHE.any { schluessel.startsWith(it) }

    fun klartext(ablage: Ablage, konto: String, zeit: Long): ByteArray {
        val werte = sortedMapOf<String, ByteArray>()
        ablage.lesen(Brieftraeger.PROFIL_EIGEN)?.let { werte[Brieftraeger.PROFIL_EIGEN] = it }
        for (bereich in BEREICHE) {
            for (schluessel in ablage.schluessel(bereich)) ablage.lesen(schluessel)?.let { werte[schluessel] = it }
        }
        for (schluessel in ablage.schluessel(Verlauf.VKENNUNG)) {
            val marke = ablage.lesen(Verlauf.GELOESCHT + schluessel.removePrefix(Verlauf.VKENNUNG)) ?: continue
            werte[schluessel]?.let { werte[schluessel] = it + marke }
        }
        val schreiber = Schreiber().byte(FORMAT).text(konto).lang(zeit).zahl(werte.size)
        for ((schluessel, wert) in werte) schreiber.text(schluessel).folge(wert)
        val roh = schreiber.fertig()
        require(roh.size <= KLARTEXT_MAX) { "Verlauf zu groß" }
        return roh
    }

    /** Prüft und liest den Klartext. Er muss zu [konto] gehören und darf nur enthalten, was hineingehört. */
    fun lesen(klartext: ByteArray, konto: String): Map<String, ByteArray> {
        val leser = Leser(klartext)
        if (leser.byte() != FORMAT) throw Protokollfehler(Fehlerart.UNGUELTIG)
        if (leser.text(36) != konto) throw Protokollfehler(Fehlerart.UNGUELTIG)
        leser.lang()
        val anzahl = leser.zahl()
        if (anzahl < 0 || anzahl > klartext.size) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val werte = LinkedHashMap<String, ByteArray>()
        var vorher: String? = null
        repeat(anzahl) {
            val schluessel = leser.text(SCHLUESSEL_MAX)
            val v = vorher
            if (v != null && schluessel <= v) throw Protokollfehler(Fehlerart.UNGUELTIG)
            if (!gehoertHinein(schluessel)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            werte[schluessel] = leser.folge(KLARTEXT_MAX)
            vorher = schluessel
        }
        leser.ende()
        return werte
    }
}
