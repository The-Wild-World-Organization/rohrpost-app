package de.m3n5ch.rohrpost.kern

/** Wer eine Nachricht geschrieben hat. */
enum class Richtung(internal val zahl: Int) { EIN(1), AUS(2) }

/**
 * Wo eine Nachricht steht. Ausgehende steigen nur: [WARTET] (noch auf dem Handy) → [GESENDET] (beim Server)
 * → [ANGEKOMMEN] (auf dem Handy des anderen) → [GELESEN]. [NICHT_GESENDET] heißt endgültig gescheitert.
 * Eingehende sind [NEU], bis der Mensch das Gespräch ansieht, dann [GELESEN]. Die Zahlen werden gespeichert
 * und ändern sich nie.
 *
 * [ANGEHOERT] (seit dem Paket „Angehört“) gibt es nur bei Sprachnachrichten ([Nachricht.sprache]): ausgehend über
 * [GELESEN], sobald der andere sie abgespielt hat, eingehend, sobald dieses Handy (oder ein anderes eigenes) sie
 * abgespielt hat ([Brieftraeger.angehoert]).
 */
enum class Zustand(internal val zahl: Int, internal val stufe: Int) {
    WARTET(1, 1),
    GESENDET(2, 2),
    ANGEKOMMEN(3, 3),
    GELESEN(4, 4),
    NICHT_GESENDET(5, 0),
    NEU(6, 0),
    ANGEHOERT(7, 5),
}

/**
 * Seit dem Paket „Nicht angekommen“: Die eigene Nachricht ging hinaus, aber seit 30 Tagen kam kein „angekommen“.
 * Der Server hat sie dann gelöscht. Wird nicht gespeichert ([Brieftraeger.verfall]).
 */
enum class Verfall { WIRD_VERSUCHT, NICHT_ANGEKOMMEN }

/**
 * Was eine Nachricht ist. [UNLESBAR]: kam an, ließ sich aber nicht entschlüsseln. [ANRUF] (seit M9b): ein Vermerk
 * über einen Anruf, den nur dieses Handy anlegt ([Brieftraeger.anrufVermerken]), er geht nie hinaus. [ABSTIMMUNG]
 * (seit dem Paket „Abstimmungen“): [Nachricht.text] ist die Frage, alles andere steht in [Nachricht.abstimmung].
 * [NEUER] (seit dem Paket „Verträglichkeit“): kam von einer neueren App-Fassung und lässt sich erst nach dem
 * Aktualisieren zeigen. Zählt wie eine Nachricht (Benachrichtigung, Haken beim Absender). [KONTAKTFRAGE] (seit dem
 * Paket „Kontakt teilen“): jemand möchte einen weitergeben, [Nachricht.text] ist der Name dessen, der einen bekäme.
 * [EINLADUNG] (seit dem Paket „Gruppeneinladung“): eine Einladung in eine Gruppe, [Nachricht.text] ist der Gruppenname, dann je
 * Zeile der Name eines Mitglieds, [Nachricht.kontakt] hält Stand und Frist, [Kontaktvermerk.wen] die Gruppenkennung.
 * [KONTAKTKARTE]: ein weitergegebener Mensch, [Nachricht.text] ist sein Name, alles andere in [Nachricht.kontakt].
 */
enum class Nachrichtenart(internal val zahl: Int) { TEXT(1), ANHANG(2), UNLESBAR(3), ANRUF(4), ABSTIMMUNG(5), NEUER(6), KONTAKTFRAGE(7), KONTAKTKARTE(8), HINWEIS(9), EINLADUNG(10) }

/**
 * Seit dem Paket „Kontakt teilen“: wie weit eine Frage oder Karte ist. Die Zahlen werden gespeichert und ändern sich nie.
 * [OFFEN]: gefragt, noch keine Antwort. [JA]: zugestimmt (bei einer Karte immer). [NEIN]: abgelehnt.
 */
enum class Kontaktstufe(internal val zahl: Int) { OFFEN(1), JA(2), NEIN(3) }

/**
 * Seit dem Paket „Kontakt teilen“, bei [Nachrichtenart.KONTAKTFRAGE] und [Nachrichtenart.KONTAKTKARTE]: die [stufe],
 * bis wann eine offene Frage gilt ([bis]), bei einer eigenen Karte wer weitergegeben wird ([wen], Konto) und bei Ja
 * der [code] des Weitergegebenen. `toString()` zeigt keine Schlüssel.
 */
class Kontaktvermerk(val stufe: Kontaktstufe, val bis: Long, val wen: String?, val code: Kontaktcode?) {
    /** Offen und schon vorbei: Die Frage wurde nie beantwortet (etwa von einer älteren App-Fassung). */
    fun abgelaufen(jetzt: Long): Boolean = stufe == Kontaktstufe.OFFEN && jetzt > bis

    override fun toString(): String = "Kontaktvermerk($stufe)"
}

/**
 * Wie ein Anruf ausging (seit M9b). Die Zahlen werden gespeichert und ändern sich nie. [VERPASST]: niemand hat hier
 * angenommen, [ABGELEHNT]: hier abgelehnt, [NICHT_ANGENOMMEN]: der andere hat nicht angenommen oder abgelehnt,
 * [BESETZT]: der andere telefonierte gerade, [GESPROCHEN]: verbunden, mit Dauer, [GESCHEITERT]: keine Verbindung.
 */
enum class Anrufausgang(internal val zahl: Int) { VERPASST(1), ABGELEHNT(2), NICHT_ANGENOMMEN(3), BESETZT(4), GESPROCHEN(5), GESCHEITERT(6) }

/** Ein Anruf im Verlauf (seit M9b): wie er ausging, wie lange gesprochen wurde und ob mit Bild. */
class Anrufvermerk(val ausgang: Anrufausgang, val dauerMs: Long, val video: Boolean) {
    override fun toString(): String = "Anrufvermerk($ausgang)"
}

/** Eine Nachricht im Verlauf. `toString()` zeigt nie den Text (AGENTS.md, Regel 4). */
class Nachricht internal constructor(
    val kennung: Nachrichtenkennung,
    /** Konto des anderen im Gespräch. */
    val gespraech: String,
    val richtung: Richtung,
    val art: Nachrichtenart,
    val text: String?,
    /** Zeit laut Absender. */
    val zeit: Long,
    /** Wann dieses Handy sie angelegt oder bekommen hat, danach ist der Verlauf sortiert. */
    val eingang: Long,
    val zustand: Zustand,
    internal val laufnummer: Long,
    /** Bei [Nachrichtenart.ANHANG]: was es ist und ob er auf dem Handy liegt. [text] ist dann die Beschriftung. */
    val anhang: Anhangsinfo? = null,
    /** In Gruppen (seit M8b): Konto, das eine eingehende Nachricht geschrieben hat. Sonst `null`. */
    val von: String? = null,
    /** Bei [Nachrichtenart.ANRUF] (seit M9b): wie der Anruf ausging. */
    val anruf: Anrufvermerk? = null,
    /** Seit dem Paket „Nachrichten bearbeiten“: Zeit der letzten Bearbeitung laut Absender, sonst `null`. [text] ist dann der neue. */
    val bearbeitet: Long? = null,
    /** Seit dem Paket „Reaktionen“: wer die Nachricht mit welchem Emoji markiert hat, älteste zuerst. */
    val reaktionen: List<Reaktion> = emptyList(),
    /** Bei [Nachrichtenart.ABSTIMMUNG] (seit dem Paket „Abstimmungen“): Antworten, Stimmen und ob sie beendet ist. */
    val abstimmung: Abstimmungsstand? = null,
    /** Seit dem Paket „Antworten“: worauf die Nachricht antwortet, so wie es mit ihr kam (Vorschau laut Absender). */
    val zitat: Zitat? = null,
    /** Bei [Nachrichtenart.KONTAKTFRAGE] und [Nachrichtenart.KONTAKTKARTE] (seit dem Paket „Kontakt teilen“). */
    val kontakt: Kontaktvermerk? = null,
    /** Seit dem Paket „Nachrichten löschen“: für alle zurückgezogen ([Loeschart.FUER_ALLE]) oder nur hier versteckt. [text] ist dann `null`. */
    val geloescht: Loeschart? = null,
    /** Seit dem Paket „Link-Vorschau“: Titel und Bild der verlinkten Seite, vom Absender geholt (nur Text). */
    val linkvorschau: Linkvorschau? = null,
) {
    /** Eine Sprachnachricht: Anhang mit Art `audio/…` ohne Dateinamen (wie `Sprache.istSprache` in der App). */
    val sprache: Boolean get() = art == Nachrichtenart.ANHANG && anhang != null && anhang.name == null && anhang.art.startsWith("audio/")

    override fun toString(): String = "Nachricht($richtung, $art, $zustand)"
}

/**
 * Seit dem Paket „Nachrichten löschen“: [BEI_MIR] bleibt nur auf diesem Handy als Platzhalter stehen, [FUER_ALLE] hat der
 * Absender zurückgezogen, es bleibt der Platzhalter „Nachricht gelöscht“ (Text, Anhang und Zusätze sind dann weg).
 */
enum class Loeschart(internal val zahl: Int) { BEI_MIR(1), FUER_ALLE(2) }

/** Eine Reaktion an einer Nachricht (seit dem Paket „Reaktionen“): [von] ist das Konto, das reagiert hat (auch das eigene). */
class Reaktion internal constructor(val von: String, val emoji: String, internal val zeit: Long) {
    override fun toString(): String = "Reaktion"
}

/**
 * Eine Abstimmung im Verlauf (seit dem Paket „Abstimmungen“): die [antworten], ob [mehrere] gewählt werden dürfen,
 * seit wann sie [beendet] ist (laut dem, der sie gestellt hat) und die [stimmen] (je Mensch die neueste, ohne
 * zurückgenommene, nur gültige).
 */
class Abstimmungsstand internal constructor(
    val antworten: List<String>,
    val mehrere: Boolean,
    val beendet: Long?,
    val stimmen: List<Stimme>,
) {
    /** Wer Antwort [nummer] gewählt hat, in der Reihenfolge der Stimmen. */
    fun waehler(nummer: Int): List<String> = stimmen.filter { nummer in it.auswahl }.map { it.von }

    /** Die Auswahl von [konto], leer, wenn es (noch) nicht abgestimmt hat. */
    fun auswahlVon(konto: String): List<Int> = stimmen.firstOrNull { it.von == konto }?.auswahl.orEmpty()

    /** Die Auswahl von [konto] nach einem Tipp auf Antwort [nummer], siehe [antippen]. */
    fun nachTipp(konto: String, nummer: Int): List<Int> = antippen(auswahlVon(konto), nummer, mehrere)

    override fun toString(): String = "Abstimmungsstand(${antworten.size} Antworten, ${stimmen.size} Stimmen)"

    companion object {
        /**
         * Die eigene Auswahl nach einem Tipp auf Antwort [nummer]: Bei einer Antwort ersetzt sie die bisherige, noch
         * ein Tipp auf dieselbe nimmt die Stimme zurück. Bei mehreren schaltet der Tipp nur diese eine an oder aus.
         */
        fun antippen(eigene: List<Int>, nummer: Int, mehrere: Boolean): List<Int> = when {
            mehrere -> if (nummer in eigene) eigene - nummer else (eigene + nummer).sorted()
            nummer in eigene -> emptyList()
            else -> listOf(nummer)
        }
    }
}

/** Eine Stimme (seit dem Paket „Abstimmungen“): [von] ist das Konto (auch das eigene), [auswahl] die Nummern der Antworten. */
class Stimme internal constructor(val von: String, val auswahl: List<Int>, internal val zeit: Long) {
    override fun toString(): String = "Stimme"
}

/** Wie weit ein Anhang auf diesem Handy ist. Die Zahlen werden gespeichert und ändern sich nie. */
enum class Anhangsstand(internal val zahl: Int) {
    /** Liegt (verschlüsselt) auf dem Handy und lässt sich öffnen. */
    DA(1),

    /** Wird geladen, sobald der Server erreichbar ist. */
    WARTET(2),

    /** Zu groß, um ihn von selbst zu laden ([Brieftraeger.AUTOMATISCH_MAX]): erst nach [Brieftraeger.anhangLaden]. */
    ANTIPPEN(3),

    /** Der Server hat ihn nicht mehr (er hält Anhänge 30 Tage). */
    ABGELAUFEN(4),

    /** Kam an, passt aber nicht zu Prüfsumme oder MAC. */
    KAPUTT(5),
}

/** Was die Oberfläche über einen Anhang weiß. Schlüssel und Ort bleiben im Kern. */
class Anhangsinfo internal constructor(
    /** MIME-Typ laut Absender, etwa `image/jpeg` oder `audio/mp4`. */
    val art: String,
    /** Dateiname laut Absender, nur bei Dateien. */
    val name: String?,
    /** Größe des Klartexts in Bytes. */
    val groesse: Long,
    /** Länge einer Sprachnachricht. */
    val dauerMs: Long,
    val stand: Anhangsstand,
) {
    override fun toString(): String = "Anhangsinfo($art, $groesse Bytes, $stand)"
}

/**
 * Ein Anhang im Verlauf, nur im Kern: [lokal] ist der Name in der [Anhangsablage], [ablage] die Kennung beim
 * Server (`null`, solange ein eigener noch nicht hochgeladen ist). `toString()` zeigt keinen Schlüssel.
 */
internal class Anhangseintrag(
    val lokal: String,
    val ablage: String?,
    schluessel: ByteArray,
    pruefsumme: ByteArray,
    val groesse: Long,
    val art: String,
    val name: String?,
    val dauerMs: Long,
    val stand: Anhangsstand,
) {
    private val schluesselBytes = schluessel.copyOf()
    private val pruefsummeBytes = pruefsumme.copyOf()
    val pruefsumme: ByteArray get() = pruefsummeBytes.copyOf()
    val schluessel: ByteArray get() = schluesselBytes.copyOf()

    fun verweis(): Anhangsverweis = Anhangsverweis(ablage ?: error("noch nicht hochgeladen"), schluesselBytes, pruefsummeBytes, groesse, art, name, dauerMs)

    /** Verweis nur zum Prüfen und Öffnen auf dem Handy, auch bevor der Server eine Kennung genannt hat. */
    fun oertlich(): Anhangsverweis = Anhangsverweis(ablage ?: "lokal", schluesselBytes, pruefsummeBytes, groesse, art, name, dauerMs)

    /** Wie dieser Eintrag, aber noch nicht hochgeladen. */
    fun ohneAblage() = Anhangseintrag(lokal, null, schluesselBytes, pruefsummeBytes, groesse, art, name, dauerMs, stand)

    fun mit(ablage: String? = this.ablage, stand: Anhangsstand = this.stand, lokal: String = this.lokal) =
        Anhangseintrag(lokal, ablage, schluesselBytes, pruefsummeBytes, groesse, art, name, dauerMs, stand)

    fun info() = Anhangsinfo(art, name, groesse, dauerMs, stand)

    fun zuBytes(): ByteArray {
        val s = Schreiber().byte(FORMAT).text(lokal)
        if (ablage == null) s.byte(0) else s.byte(1).text(ablage)
        s.roh(schluesselBytes).roh(pruefsummeBytes).lang(groesse).text(art)
        if (name == null) s.byte(0) else s.byte(1).text(name)
        return s.lang(dauerMs).byte(stand.zahl).fertig()
    }

    override fun toString(): String = "Anhangseintrag($art, $groesse Bytes, $stand)"

    companion object {
        private const val FORMAT = 1

        fun lesen(bytes: ByteArray): Anhangseintrag {
            val l = Leser(bytes)
            if (l.byte() != FORMAT) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val lokal = l.text(32)
            val ablage = when (l.byte()) {
                0 -> null
                1 -> l.text(128)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val schluessel = l.roh(Anhangsverschluesselung.SCHLUESSEL)
            val pruefsumme = l.roh(32)
            val groesse = l.lang()
            val art = l.text(128)
            val name = when (l.byte()) {
                0 -> null
                1 -> l.text(255)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val dauer = l.lang()
            val stand = l.byte().let { z -> Anhangsstand.entries.firstOrNull { it.zahl == z } } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
            l.ende()
            return Anhangseintrag(lokal, ablage, schluessel, pruefsumme, groesse, art, name, dauer, stand)
        }

        fun aus(verweis: Anhangsverweis, lokal: String, stand: Anhangsstand) = Anhangseintrag(
            lokal, verweis.ablage, verweis.schluessel, verweis.pruefsumme, verweis.groesse, verweis.art, verweis.name, verweis.dauerMs, stand,
        )
    }
}

/**
 * Eine Gruppe (seit M8b). [mitglieder] sind alle Konten samt dem eigenen, solange es dazugehört. Bis zum Paket
 * „Gruppen verwalten“ änderte Mitglieder und Namen nur der [ersteller] (Entscheidung des Eigentümers vom
 * 07.12.2026), seit dem 12.12.2026 alle [verwalter]. [aktiv] ist `false`, wenn dieses Konto ausgetreten oder
 * entfernt ist: Dann geht nichts mehr hinaus, der Verlauf bleibt.
 */
class Gruppe internal constructor(
    val kennung: String,
    val name: String,
    val ersteller: String,
    internal val details: List<Gruppenmitglied>,
    val fassung: Long,
    val aktiv: Boolean,
    /** Verwalter laut Stand, wie er ankam. Wer davon nicht mehr Mitglied ist, zählt nicht. */
    internal val verwalterLaut: List<String> = listOf(ersteller),
    /**
     * Verwalter des Stands, den dieser ersetzt hat. Kommen zwei Stände mit derselben [fassung] (zwei Verwalter
     * ändern gleichzeitig), zählt für den zweiten, wer davor Verwalter war, so landen alle Handys beim selben.
     */
    internal val basisVerwalter: List<String> = verwalterLaut,
) {
    val mitglieder: List<String> get() = details.map { it.konto }

    /**
     * Wer Namen, Mitglieder und Verwalter ändern darf: die Verwalter laut Stand, die noch dabei sind. Ist keiner
     * mehr dabei (etwa nach einem Austritt), das erste Mitglied, auf allen Handys dasselbe.
     */
    val verwalter: List<String>
        get() = verwalterLaut.filter { it in mitglieder }.ifEmpty { mitglieder.take(1) }

    /** Der Name, den der [ersteller] einem Mitglied gegeben hat (seit M8c), für Mitglieder ohne eigenen Namen hier. */
    fun nameVon(konto: String): String? = details.firstOrNull { it.konto == konto }?.name?.takeIf { it.isNotBlank() }

    internal fun mit(details: List<Gruppenmitglied> = this.details, aktiv: Boolean = this.aktiv) =
        Gruppe(kennung, name, ersteller, details, fassung, aktiv, verwalterLaut, basisVerwalter)

    /**
     * Rang für Stände derselben [fassung]: SHA-256 über Name, Mitglieder und Verwalter (sortiert), der größere
     * gewinnt. Namen der Mitglieder und Schlüssel zählen nicht, die schreibt jeder Verwalter nach seinem Handy.
     */
    internal fun rang(): ByteArray {
        val s = Schreiber().text(name)
        mitglieder.sorted().let { l -> s.zahl(l.size); l.forEach { s.text(it) } }
        verwalter.sorted().let { l -> s.zahl(l.size); l.forEach { s.text(it) } }
        return java.security.MessageDigest.getInstance("SHA-256").digest(s.fertig())
    }

    internal fun zuBytes(): ByteArray {
        // Format 2 (seit dem Paket „Gruppen verwalten“) nur, wenn es mehr gibt als den Ersteller als Verwalter.
        val alt = verwalterLaut == listOf(ersteller) && basisVerwalter == verwalterLaut
        val s = Schreiber().byte(if (alt) 1 else 2).lang(fassung).text(name).text(ersteller).byte(if (aktiv) 1 else 0).zahl(details.size)
        for (m in details) {
            s.text(m.konto).text(m.name)
            m.identitaet.let { if (it == null) s.byte(0) else s.byte(1).roh(it) }
            m.profil.let { if (it == null) s.byte(0) else s.byte(1).roh(it) }
        }
        if (!alt) {
            s.zahl(verwalterLaut.size)
            verwalterLaut.forEach { s.text(it) }
            s.zahl(basisVerwalter.size)
            basisVerwalter.forEach { s.text(it) }
        }
        return s.fertig()
    }

    override fun toString(): String = "Gruppe(${details.size} Mitglieder, Fassung $fassung)"

    internal companion object {
        fun lesen(kennung: String, bytes: ByteArray): Gruppe {
            val l = Leser(bytes)
            val format = l.byte()
            if (format != 1 && format != 2) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val fassung = l.lang()
            val name = l.text(Inhalt.MAX_NAME)
            val ersteller = l.text(36)
            val aktiv = l.byte() == 1
            val anzahl = l.zahl()
            if (anzahl !in 0..Inhalt.MAX_MITGLIEDER) throw Protokollfehler(Fehlerart.UNGUELTIG)
            fun optional(laenge: Int) = when (l.byte()) {
                0 -> null
                1 -> l.roh(laenge)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val details = List(anzahl) { Gruppenmitglied(l.text(36), l.text(Inhalt.MAX_NAME), optional(Inhalt.IDENTITAET), optional(Inhalt.PROFIL)) }
            fun konten(): List<String> {
                val zahl = l.zahl()
                if (zahl !in 0..Inhalt.MAX_MITGLIEDER) throw Protokollfehler(Fehlerart.UNGUELTIG)
                return List(zahl) { l.text(36) }
            }
            val verwalter = if (format == 2) konten() else listOf(ersteller)
            val basis = if (format == 2) konten() else verwalter
            l.ende()
            return Gruppe(kennung, name, ersteller, details, fassung, aktiv, verwalter, basis)
        }
    }
}

/** Ein Gespräch mit einem anderen Konto oder (seit M8b) eine Gruppe. */
class Gespraech internal constructor(
    /** Konto des anderen, bei einer Gruppe ihre Kennung. */
    val konto: String,
    /** Name, den dieses Handy für den anderen kennt (leer, bis er sich vorgestellt hat), oder Name der Gruppe. */
    val name: String,
    val letzte: Nachricht?,
    val ungelesen: Int,
    /** Gesetzt, wenn das Gespräch eine Gruppe ist. */
    val gruppe: Gruppe? = null,
) {
    override fun toString(): String = "Gespraech"
}

/**
 * Die Gespräche und Nachrichten eines Handys, in derselben [Ablage] wie die Schlüssel (in der App also
 * verschlüsselt, AGENTS.md, Regel 5). Schreibende Aufrufe kommen vom [Brieftraeger], immer in einem
 * [Vorgang] zusammen mit dem, was dazugehört (etwa der weitergedrehten Ratsche). Lesen darf jeder.
 *
 * Schlüssel in der Ablage: `gespraech/<konto>`, `verlauf/<konto>/<laufnummer>`, `vkennung/<konto>/<kennung>`
 * (findet eine Nachricht zu einer Bestätigung, nur im selben Gespräch), `einladung/<beleg>` (Name für eine
 * offene Einladung), `ersatzbeleg/<beleg>` (Konto einer offenen Ersatzeinladung und bis wann sie gilt), `anhang/<konto>/<kennung>` (seit M6, [Anhangseintrag] mit Schlüssel), `zaehler/verlauf`,
 * seit M8b `gruppe/<gruppe>` ([Gruppe]) und `ghaken/<gruppe>/<kennung>/<konto>` (Haken je Mitglied). Eine Gruppe
 * hat ihren Verlauf unter ihrer Kennung wie ein Gespräch unter dem Konto.
 */
class Verlauf internal constructor(private val ablage: Ablage) {

    // --- Lesen ----------------------------------------------------------------------------------------------

    fun gespraeche(): List<Gespraech> =
        ablage.schluessel(GESPRAECH).map { gespraech(it.removePrefix(GESPRAECH)) }
            .sortedByDescending { it.letzte?.eingang ?: 0L }

    /** Nur die Konten und Gruppen, ohne ihre Nachrichten zu lesen. */
    internal fun konten(): List<String> = ablage.schluessel(GESPRAECH).map { it.removePrefix(GESPRAECH) }

    fun gespraech(konto: String): Gespraech {
        val name = spitzname(konto) ?: geteilterName(konto)
        val schluessel = ablage.schluessel("$VERLAUF$konto/")
        val letzte = schluessel.asReversed().asSequence().mapNotNull { nachricht(it) }.firstOrNull { it.geloescht != Loeschart.BEI_MIR }
        val ungelesen = schluessel.asReversed().asSequence().mapNotNull { nachricht(it) }
            .filter { it.richtung == Richtung.EIN && it.art != Nachrichtenart.HINWEIS && it.geloescht == null }.takeWhile { it.zustand == Zustand.NEU }.count()
        return Gespraech(konto, name, letzte, ungelesen, gruppe(konto))
    }

    // --- Gruppen (seit M8b) ---------------------------------------------------------------------------------

    fun gruppen(): List<Gruppe> = ablage.schluessel(GRUPPE).mapNotNull { gruppe(it.removePrefix(GRUPPE)) }

    fun gruppe(kennung: String): Gruppe? =
        ablage.lesen(GRUPPE + kennung)?.let { runCatching { Gruppe.lesen(kennung, it) }.getOrNull() }

    /**
     * Haken je Mitglied einer eigenen Nachricht in einer Gruppe: wo sie bei jedem steht. Der [Nachricht.zustand]
     * selbst ist der niedrigste davon (ohne die, an die sie nie ging).
     */
    fun haken(gruppe: String, kennung: Nachrichtenkennung): Map<String, Zustand> =
        ablage.schluessel("$HAKEN$gruppe/$kennung/").associate { s ->
            s.substringAfterLast('/') to (ablage.lesen(s)?.firstOrNull()?.toInt()?.let { z -> Zustand.entries.firstOrNull { it.zahl == z } } ?: Zustand.WARTET)
        }

    internal fun gruppeSetzen(gruppe: Gruppe) {
        ablage.schreiben(GRUPPE + gruppe.kennung, gruppe.zuBytes())
        gespraechAnlegen(gruppe.kennung, gruppe.name)
    }

    /**
     * Neuer Haken eines Mitglieds. Steigt nur, wie [zustandSetzen], und rechnet den Zustand der Nachricht neu. Wird sie einem
     * Mitglied nachgereicht („nicht gesendet“ zu [Zustand.WARTET]), sinkt der Zustand: Bei ihm ist sie erst wieder unterwegs.
     */
    internal fun hakenSetzen(gruppe: String, kennung: Nachrichtenkennung, konto: String, zustand: Zustand): Boolean {
        val schluessel = "$HAKEN$gruppe/$kennung/$konto"
        val altZahl = ablage.lesen(schluessel)?.firstOrNull()?.toInt() ?: return false
        val alt = Zustand.entries.firstOrNull { it.zahl == altZahl } ?: return false
        val erlaubt = zustand.stufe > alt.stufe || zustand == Zustand.NICHT_GESENDET && alt == Zustand.WARTET
        if (!erlaubt) return false
        if (zustand == Zustand.ANGEHOERT && nachricht(gruppe, kennung)?.sprache != true) return false
        ablage.schreiben(schluessel, byteArrayOf(zustand.zahl.toByte()))
        if (zustand == Zustand.WARTET) gesamtstandSpeichern(gruppe, kennung) else zustandSetzen(gruppe, kennung, gesamtstand(gruppe, kennung))
        return true
    }

    private fun gesamtstand(gruppe: String, kennung: Nachrichtenkennung): Zustand {
        val zaehlen = haken(gruppe, kennung).values.filter { it != Zustand.NICHT_GESENDET }
        return if (zaehlen.isEmpty()) Zustand.NICHT_GESENDET else zaehlen.minBy { it.stufe }
    }

    /** Der Zustand der Nachricht folgt den Haken, auch nach unten. */
    private fun gesamtstandSpeichern(gruppe: String, kennung: Nachrichtenkennung) {
        val n = nachricht(gruppe, kennung) ?: return
        val gesamt = gesamtstand(gruppe, kennung)
        if (gesamt != n.zustand) speichern(Nachricht(n.kennung, n.gespraech, n.richtung, n.art, n.text, n.zeit, n.eingang, gesamt, n.laufnummer, von = n.von, anruf = n.anruf))
    }

    /**
     * Seit dem Paket „Stand am PC“: Das andere eigene Gerät sagt, bei wem die eigene Nachricht hinausging ([Inhalt.Zustellstand]).
     * Wer schon bestätigt hat, behält seinen Haken. Auch das darf den Zustand der Nachricht senken: Bis dahin
     * galt sie hier als an alle abgeschickt.
     */
    internal fun hakenAbgleichen(gruppe: String, kennung: Nachrichtenkennung, mitglieder: Map<String, Boolean>) {
        val alt = haken(gruppe, kennung)
        for ((konto, zustand) in alt) if (konto !in mitglieder && zustand == Zustand.GESENDET) ablage.loeschen("$HAKEN$gruppe/$kennung/$konto")
        for ((konto, erreicht) in mitglieder) {
            if (alt[konto] == null || alt[konto] == Zustand.GESENDET) hakenAnlegen(gruppe, kennung, listOf(konto), if (erreicht) Zustand.GESENDET else Zustand.NICHT_GESENDET)
        }
        gesamtstandSpeichern(gruppe, kennung)
    }

    internal fun hakenAnlegen(gruppe: String, kennung: Nachrichtenkennung, konten: List<String>, zustand: Zustand = Zustand.WARTET) {
        for (konto in konten) ablage.schreiben("$HAKEN$gruppe/$kennung/$konto", byteArrayOf(zustand.zahl.toByte()))
    }

    /** Die letzten [hoechstens] Nachrichten des Gesprächs, älteste zuerst. */
    fun nachrichten(konto: String, hoechstens: Int = 500): List<Nachricht> =
        ablage.schluessel("$VERLAUF$konto/").takeLast(hoechstens).mapNotNull { nachricht(it) }

    fun nachricht(konto: String, kennung: Nachrichtenkennung): Nachricht? =
        ablage.lesen("$VKENNUNG$konto/$kennung")?.let { Leser(it).lang() }?.let { nachricht(eintrag(konto, it)) }

    /** Ob die Nachricht [kennung] hier schon einmal ankam, auch wenn sie inzwischen verschwunden ist. */
    internal fun kennt(konto: String, kennung: Nachrichtenkennung): Boolean = ablage.lesen("$VKENNUNG$konto/$kennung") != null

    fun gibtEs(konto: String): Boolean = ablage.lesen(GESPRAECH + konto) != null

    /**
     * Der Name aus Einladung, Kontaktcode, Vorstellung oder Gruppenstand, ohne den eigenen aus [spitznameSetzen].
     * Nur er geht in einen Gruppenstand hinaus (Paket „Personen umbenennen“).
     */
    internal fun geteilterName(konto: String): String =
        ablage.lesen(GESPRAECH + konto)?.let { Leser(it).run { text(Inhalt.MAX_NAME).also { ende() } } } ?: ""

    /** Der Name, wie dieses Handy ihn zeigt (eigener Name vor geteiltem), leer wenn keiner bekannt ist. */
    internal fun anzeigename(konto: String): String = spitzname(konto) ?: geteilterName(konto)

    /** Seit dem Paket „Personen umbenennen“: der Name, den dieses Handy dem Menschen selbst gegeben hat, sonst `null`. */
    private fun spitzname(konto: String): String? =
        ablage.lesen(SPITZNAME + konto)?.let { Leser(it).run { text(Inhalt.MAX_NAME).also { ende() } } }?.takeIf { it.isNotEmpty() }

    // --- Schreiben (nur aus dem Briefträger, in einem Vorgang) ---------------------------------------------

    internal fun gespraechAnlegen(konto: String, name: String? = null) {
        if (name == null && gibtEs(konto)) return
        ablage.schreiben(GESPRAECH + konto, Schreiber().text(name ?: "").fertig())
    }

    internal fun umbenennen(konto: String, name: String) {
        require(name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
        gespraechAnlegen(konto, name)
    }

    /**
     * Paket „Personen umbenennen“: eigener Name für den Menschen hinter [konto], nur auf diesem Handy. Er gilt vor dem
     * geteilten Namen, verlässt das Handy aber nie (nur in der eigenen Sicherung), auch nicht im Gruppenstand.
     */
    internal fun spitznameSetzen(konto: String, name: String) {
        require(name.isNotEmpty() && name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name ungültig" }
        require(gibtEs(konto) && gruppe(konto) == null) { "Kein Mensch" }
        ablage.schreiben(SPITZNAME + konto, Schreiber().text(name).fertig())
    }

    /** Legt eine Nachricht an, wenn es sie in diesem Gespräch noch nicht gibt. Liefert sie oder `null`, wenn sie schon da war. */
    internal fun anlegen(
        konto: String,
        kennung: Nachrichtenkennung,
        richtung: Richtung,
        art: Nachrichtenart,
        text: String?,
        zeit: Long,
        jetzt: Long,
        zustand: Zustand,
        von: String? = null,
        anruf: Anrufvermerk? = null,
        zitat: Zitat? = null,
    ): Nachricht? {
        require((art == Nachrichtenart.ANRUF) == (anruf != null) && (anruf == null || von == null)) { "Anrufvermerk passt nicht" }
        if (ablage.lesen("$VKENNUNG$konto/$kennung") != null) return null
        gespraechAnlegen(konto)
        val nummer = naechsteLaufnummer()
        val nachricht = Nachricht(kennung, konto, richtung, art, text, zeit, jetzt, zustand, nummer, von = von, anruf = anruf)
        speichern(nachricht)
        ablage.schreiben("$VKENNUNG$konto/$kennung", Schreiber().lang(nummer).fertig())
        // Seit dem Paket „Nachrichten löschen“: Der Absender hat sie schon zurückgezogen, bevor sie ankam.
        val vorgemerkt = ablage.schluessel("$GELOESCHT_VOR$konto/$kennung/")
        if (vorgemerkt.isNotEmpty()) {
            val gilt = "$GELOESCHT_VOR$konto/$kennung/${richtung.zahl}/${von.orEmpty()}" in vorgemerkt
            vorgemerkt.forEach { ablage.loeschen(it) }
            if (gilt) {
                geloeschtSetzen(konto, kennung, Loeschart.FUER_ALLE)
                return null
            }
        }
        val nachgetragen = vorgemerkteBearbeitung(konto, kennung)
        if (zitat != null) {
            require(richtung == Richtung.AUS && (art == Nachrichtenart.TEXT || art == Nachrichtenart.ANHANG)) { "Nur eigene Texte und Anhänge antworten" }
            zitatSetzen(konto, kennung, null, zitat)
            return nachricht(konto, kennung)
        }
        return if (nachgetragen) nachricht(konto, kennung) else nachricht
    }

    /**
     * Seit dem Paket „Antworten“: Die Nachricht [kennung] in [konto] antwortet auf [zitat]. [wer] hat sie geschrieben,
     * `null` heißt man selbst. Darf vor der Nachricht kommen (der Zusatz geht getrennt), gilt aber nur, wenn sie dann
     * wirklich von [wer] ist und Text oder Anhang. Das erste Zitat bleibt, ein späteres ändert nichts.
     */
    internal fun zitatSetzen(konto: String, kennung: Nachrichtenkennung, wer: String?, zitat: Zitat) {
        // Seit dem Paket „Nachrichten löschen“: Zu einer gelöschten Nachricht legt niemand mehr etwas ab.
        if (geloeschtMarke(konto, kennung)) return
        val schluessel = "$ZITAT$konto/$kennung"
        // Nur in Gesprächen, die es gibt ([merkbar]): Fremde legen so nichts ab.
        if (!merkbar(konto, ZITAT, schluessel) || ablage.lesen(schluessel) != null) return
        val schreiber = if (wer == null) Schreiber().byte(0) else Schreiber().byte(1).text(wer)
        zitat.schreiben(schreiber)
        ablage.schreiben(schluessel, schreiber.fertig())
    }

    /**
     * Seit dem Paket „Link-Vorschau“: Die Textnachricht [kennung] in [konto] hat die Vorschau [vorschau]. [wer] hat sie
     * geschrieben, `null` heißt man selbst. Darf vor der Nachricht kommen, gilt aber nur, wenn sie dann wirklich von
     * [wer] ist und Text. Die erste Vorschau bleibt.
     */
    internal fun vorschauSetzen(konto: String, kennung: Nachrichtenkennung, wer: String?, vorschau: Linkvorschau) {
        // Seit dem Paket „Nachrichten löschen“: Zu einer gelöschten Nachricht legt niemand mehr etwas ab.
        if (geloeschtMarke(konto, kennung)) return
        val schluessel = "$VORSCHAU$konto/$kennung"
        if (!merkbar(konto, VORSCHAU, schluessel) || ablage.lesen(schluessel) != null) return
        val schreiber = if (wer == null) Schreiber().byte(0) else Schreiber().byte(1).text(wer)
        vorschau.schreiben(schreiber)
        ablage.schreiben(schluessel, schreiber.fertig())
    }

    private fun vorschauLesen(konto: String, kennung: Nachrichtenkennung, richtung: Richtung, art: Nachrichtenart, von: String?): Linkvorschau? {
        if (art != Nachrichtenart.TEXT) return null
        val bytes = ablage.lesen("$VORSCHAU$konto/$kennung") ?: return null
        return runCatching {
            val leser = Leser(bytes)
            val wer = when (leser.byte()) {
                0 -> null
                1 -> leser.text(36)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val vorschau = Linkvorschau.lesen(leser)
            leser.ende()
            val passt = if (richtung == Richtung.AUS) wer == null else wer == (von ?: konto)
            vorschau.takeIf { passt }
        }.getOrNull()
    }

    /** Das Zitat der Nachricht, wenn es zu ihr passt (siehe [zitatSetzen]), sonst `null`. */
    private fun zitatLesen(konto: String, kennung: Nachrichtenkennung, richtung: Richtung, art: Nachrichtenart, von: String?): Zitat? {
        if (art != Nachrichtenart.TEXT && art != Nachrichtenart.ANHANG) return null
        val bytes = ablage.lesen("$ZITAT$konto/$kennung") ?: return null
        return runCatching {
            val leser = Leser(bytes)
            val wer = when (leser.byte()) {
                0 -> null
                1 -> leser.text(36)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val zitat = Zitat.lesen(leser)
            leser.ende()
            val passt = if (richtung == Richtung.AUS) wer == null else wer == (von ?: konto)
            zitat.takeIf { passt }
        }.getOrNull()
    }

    /**
     * Seit dem Paket „Nachrichten bearbeiten“: neuer [text] für die Textnachricht [kennung], bearbeitet zur Zeit
     * [zeit] laut Absender. Eine ältere Bearbeitung als die schon gezeigte ändert nichts (Pushs kommen nicht immer
     * der Reihe nach). Ob der Absender das darf, prüft der Briefträger. Liefert `true`, wenn sich etwas geändert hat.
     */
    internal fun bearbeiten(konto: String, kennung: Nachrichtenkennung, text: String, zeit: Long): Boolean {
        // Seit dem Paket „Nachrichten löschen“: Zu einer gelöschten Nachricht legt niemand mehr etwas ab.
        if (geloeschtMarke(konto, kennung)) return false
        val alt = nachricht(konto, kennung) ?: return false
        require(alt.art == Nachrichtenart.TEXT) { "Nur Text lässt sich bearbeiten" }
        val vorher = alt.bearbeitet
        if (vorher != null && zeit <= vorher) return false
        speichern(Nachricht(alt.kennung, alt.gespraech, alt.richtung, alt.art, text, alt.zeit, alt.eingang, alt.zustand, alt.laufnummer, von = alt.von, anruf = alt.anruf))
        ablage.schreiben("$BEARBEITET$konto/$kennung", Schreiber().lang(zeit).fertig())
        return true
    }

    private fun geloeschtMarke(konto: String, kennung: Nachrichtenkennung) = ablage.lesen("$GELOESCHT$konto/$kennung") != null

    /**
     * Seit dem Paket „Nachrichten löschen“: Die Nachricht [kennung] wird zum Platzhalter,
     * nur hier ([Loeschart.BEI_MIR]) oder bei allen ([Loeschart.FUER_ALLE]). Text, Anhangseintrag und Zusätze (Abstimmung, Reaktionen, Zitat) werden
     * gelöscht, die Kennung bleibt, damit dieselbe Nachricht nicht noch einmal erscheint. Ob jemand das darf, prüft der
     * Briefträger. Liefert `true`, wenn sich etwas geändert hat.
     */
    internal fun geloeschtSetzen(konto: String, kennung: Nachrichtenkennung, art: Loeschart): Boolean {
        val alt = nachricht(konto, kennung) ?: return false
        if (alt.geloescht != null) return false
        val zustand = if (alt.richtung == Richtung.EIN && alt.zustand == Zustand.NEU) Zustand.GELESEN else alt.zustand
        speichern(Nachricht(alt.kennung, alt.gespraech, alt.richtung, alt.art, null, alt.zeit, alt.eingang, zustand, alt.laufnummer, von = alt.von, anruf = alt.anruf))
        for (bereich in listOf(ABSTIMMUNG, STIMME, REAKTION, BEARBEITET, BEARBEITET_VOR, ZITAT, VORSCHAU)) {
            ablage.schluessel("$bereich$konto/$kennung").forEach { ablage.loeschen(it) }
        }
        // Eine eigene Datei, die noch hochgeladen werden muss, bleibt, bis das Senden fertig ist.
        if (!(alt.richtung == Richtung.AUS && alt.zustand == Zustand.WARTET)) ablage.loeschen("$ANHANG$konto/$kennung")
        ablage.loeschen("${Brieftraeger.LADEN}$konto/$kennung")
        ablage.schreiben("$GELOESCHT$konto/$kennung", Schreiber().byte(art.zahl).fertig())
        return true
    }

    /**
     * Merkt, dass der Absender ([richtung], [von]) die Nachricht [kennung] zurückgezogen hat, bevor sie hier ankam
     * (Pushs kommen nicht immer der Reihe nach). Kommt sie von demselben Absender, erscheint sie gleich als Platzhalter.
     */
    internal fun loeschenVormerken(konto: String, kennung: Nachrichtenkennung, richtung: Richtung, von: String?) {
        // Ein neu gekoppelter PC kennt das Gespräch oft noch nicht, der Verlauf vom Handy ist noch unterwegs.
        if (!gibtEs(konto) && ablage.lesen(Brieftraeger.PC_GERAET) == null) return
        if (ablage.lesen("$VKENNUNG$konto/$kennung") != null) return
        // Der Text einer zurückgezogenen Nachricht bleibt auch nicht als vorgemerkte Bearbeitung liegen,
        // selbst wenn für das Zurückziehen kein Platz mehr ist.
        ablage.loeschen("$BEARBEITET_VOR$konto/$kennung/${richtung.zahl}/${von.orEmpty()}")
        if (ablage.schluessel("$GELOESCHT_VOR$konto/").size >= VORGEMERKT_MAX) return
        ablage.schreiben("$GELOESCHT_VOR$konto/$kennung/${richtung.zahl}/${von.orEmpty()}", byteArrayOf(1))
    }

    /**
     * Merkt auf einem gekoppelten PC die Bearbeitung einer Nachricht, die dort noch nicht angekommen ist: Der Verlauf
     * vom Handy kann den alten Text bringen. Je Absender ([richtung], [von]) gilt die neueste. Am Handy passiert nichts.
     */
    internal fun bearbeitungVormerken(konto: String, kennung: Nachrichtenkennung, text: String, zeit: Long, richtung: Richtung, von: String?) {
        if (ablage.lesen(Brieftraeger.PC_GERAET) == null || ablage.lesen("$VKENNUNG$konto/$kennung") != null) return
        val absender = "${richtung.zahl}/${von.orEmpty()}"
        if (ablage.lesen("$GELOESCHT_VOR$konto/$kennung/$absender") != null) return
        val schluessel = "$BEARBEITET_VOR$konto/$kennung/$absender"
        val alt = ablage.lesen(schluessel)?.let { Leser(it).lang() }
        if (alt == null && ablage.schluessel("$BEARBEITET_VOR$konto/").size >= VORGEMERKT_MAX) return
        if (alt != null && alt >= zeit) return
        ablage.schreiben(schluessel, Schreiber().lang(zeit).text(text).fertig())
    }

    /** Wendet nach dem Anlegen die vorgemerkte Bearbeitung an und vergisst alle. Liefert `true`, wenn sich der Text geändert hat. */
    private fun vorgemerkteBearbeitung(konto: String, kennung: Nachrichtenkennung): Boolean {
        val vorgemerkt = ablage.schluessel("$BEARBEITET_VOR$konto/$kennung/")
        if (vorgemerkt.isEmpty()) return false
        val n = nachricht(konto, kennung) ?: return false
        val bytes = ablage.lesen("$BEARBEITET_VOR$konto/$kennung/${n.richtung.zahl}/${n.von.orEmpty()}")
        vorgemerkt.forEach { ablage.loeschen(it) }
        if (bytes == null || n.art != Nachrichtenart.TEXT || n.geloescht != null) return false
        val l = Leser(bytes)
        val zeit = l.lang()
        val text = l.text(Inhalt.MAX_TEXT)
        l.ende()
        return zeit - n.zeit in 0..Brieftraeger.BEARBEITEN_MS && bearbeiten(konto, kennung, text, zeit)
    }

    /**
     * Ob zu [konto] etwas abgelegt werden darf, bevor die Nachricht da ist: in Gesprächen, die es gibt, und auf einem
     * gekoppelten PC, dem der Verlauf vom Handy noch fehlen kann, höchstens [VORGEMERKT_MAX] je [bereich]. Was unter
     * [schluessel] schon liegt, darf sich auch dann noch ändern.
     */
    private fun merkbar(konto: String, bereich: String, schluessel: String): Boolean =
        gibtEs(konto) || (ablage.lesen(Brieftraeger.PC_GERAET) != null &&
            (ablage.lesen(schluessel) != null || ablage.schluessel("$bereich$konto/").size < VORGEMERKT_MAX))

    /**
     * Seit dem Paket „Reaktionen“: [wer] markiert die Nachricht [kennung] im Gespräch [konto] zur Zeit [zeit] (laut
     * ihm) mit [emoji], leer nimmt die Reaktion weg. Die Nachricht muss noch nicht da sein. Weggenommene bleiben mit ihrer Zeit gemerkt, damit eine ältere,
     * später angekommene Reaktion nicht wieder auftaucht. Ob [wer] das darf, prüft der Briefträger. Liefert `true`,
     * wenn sich etwas geändert hat.
     */
    internal fun reagieren(konto: String, kennung: Nachrichtenkennung, wer: String, emoji: String, zeit: Long): Boolean {
        // Seit dem Paket „Nachrichten löschen“: Zu einer gelöschten Nachricht legt niemand mehr etwas ab.
        if (geloeschtMarke(konto, kennung)) return false
        require(Geraeteadresse.istKonto(wer) && Inhalt.emojiGueltig(emoji)) { "Reaktion ungültig" }
        // Auch vor der Nachricht (Pushs kommen nicht immer der Reihe nach): Sie zeigt die Reaktion, sobald sie da ist.
        if (!merkbar(konto, REAKTION, "$REAKTION$konto/$kennung")) return false
        val alle = reaktionenLesen(konto, kennung).associateBy { it.von }.toMutableMap()
        val vorher = alle[wer]
        if (vorher != null && zeit <= vorher.zeit) return false
        if (vorher == null && alle.size >= REAKTIONEN_MAX) return false
        alle[wer] = Reaktion(wer, emoji, zeit)
        val schreiber = Schreiber().zahl(alle.size)
        for (r in alle.values.sortedBy { it.von }) schreiber.text(r.von).lang(r.zeit).text(r.emoji)
        ablage.schreiben("$REAKTION$konto/$kennung", schreiber.fertig())
        return true
    }

    /** Zeit der letzten Reaktion von [wer] an dieser Nachricht (auch einer weggenommenen), sonst 0. */
    internal fun reaktionszeit(konto: String, kennung: Nachrichtenkennung, wer: String): Long =
        reaktionenLesen(konto, kennung).firstOrNull { it.von == wer }?.zeit ?: 0L

    /**
     * Seit dem Paket „Kontakt teilen“: merkt Stufe, Frist, Weitergegebenen und Code zur Frage oder Karte [kennung], im
     * selben Vorgang wie [anlegen].
     */
    internal fun kontaktSetzen(konto: String, kennung: Nachrichtenkennung, vermerk: Kontaktvermerk) {
        val s = Schreiber().byte(1).byte(vermerk.stufe.zahl).lang(vermerk.bis)
        vermerk.wen.let { if (it == null) s.byte(0) else s.byte(1).text(it) }
        vermerk.code.let { if (it == null) s.byte(0) else s.byte(1).text(it.zuText()) }
        ablage.schreiben("$KONTAKT$konto/$kennung", s.fertig())
    }

    /** Der [Kontaktvermerk] zu [kennung], `null`, wenn es keinen gibt. */
    internal fun kontakt(konto: String, kennung: Nachrichtenkennung): Kontaktvermerk? {
        val bytes = ablage.lesen("$KONTAKT$konto/$kennung") ?: return null
        val l = Leser(bytes)
        if (l.byte() != 1) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val stufe = l.byte().let { z -> Kontaktstufe.entries.firstOrNull { it.zahl == z } } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
        val bis = l.lang()
        fun optional(): String? = when (l.byte()) {
            0 -> null
            1 -> l.text(KONTAKTCODE_MAX)
            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        val wen = optional()
        val code = optional()?.let { Kontaktcode.lesen(it) }
        l.ende()
        return Kontaktvermerk(stufe, bis, wen, code)
    }

    /** Seit dem Paket „Kontakt teilen“: Die eigene Frage [kennung] wartet auf eine Antwort, die Karte geht dann an [an]. */
    internal fun weitergabeMerken(kennung: Nachrichtenkennung, an: String) =
        ablage.schreiben("$WEITERGABE$kennung", Schreiber().text(an).fertig())

    /** An wen die Karte zur offenen Frage [kennung] gehen soll, `null`, wenn es keine offene gibt. */
    internal fun weitergabe(kennung: Nachrichtenkennung): String? =
        ablage.lesen("$WEITERGABE$kennung")?.let { Leser(it).run { text(36).also { ende() } } }

    internal fun weitergabeVergessen(kennung: Nachrichtenkennung) = ablage.loeschen("$WEITERGABE$kennung")

    /**
     * Seit dem Paket „Abstimmungen“: merkt Antworten und Art der Abstimmung [kennung], im selben Vorgang wie
     * [anlegen] mit [Nachrichtenart.ABSTIMMUNG] und der Frage als Text.
     */
    internal fun abstimmungSetzen(konto: String, kennung: Nachrichtenkennung, antworten: List<String>, mehrere: Boolean, beendet: Long? = null) {
        val s = Schreiber().byte(1).byte(if (mehrere) 1 else 0).lang(beendet ?: 0L).zahl(antworten.size)
        antworten.forEach { s.text(it) }
        ablage.schreiben("$ABSTIMMUNG$konto/$kennung", s.fertig())
    }

    /** Antworten, Art und Ende einer Abstimmung, ohne Stimmen. `null`, wenn es sie hier nicht gibt. */
    private fun abstimmungLesen(konto: String, kennung: Nachrichtenkennung): Triple<List<String>, Boolean, Long?>? {
        val bytes = ablage.lesen("$ABSTIMMUNG$konto/$kennung") ?: return null
        val l = Leser(bytes)
        if (l.byte() != 1) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val mehrere = l.byte() == 1
        val beendet = l.lang().takeIf { it != 0L }
        val anzahl = l.zahl()
        if (anzahl !in 2..Inhalt.MAX_ANTWORTEN) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val antworten = List(anzahl) { l.text(Inhalt.MAX_ANTWORT) }
        l.ende()
        return Triple(antworten, mehrere, beendet)
    }

    /**
     * Beendet die Abstimmung [kennung] zur Zeit [zeit] (laut dem, der sie gestellt hat). Ob der Absender das darf,
     * prüft der Briefträger. Liefert `true`, wenn sich etwas geändert hat.
     */
    internal fun abstimmungBeenden(konto: String, kennung: Nachrichtenkennung, zeit: Long): Boolean {
        val (antworten, mehrere, beendet) = abstimmungLesen(konto, kennung) ?: return false
        if (beendet != null) return false
        abstimmungSetzen(konto, kennung, antworten, mehrere, maxOf(zeit, 1L))
        return true
    }

    /**
     * Seit dem Paket „Abstimmungen“: Stimme von [wer] zur Abstimmung [kennung] zur Zeit [zeit] (laut ihm), leer nimmt
     * sie zurück. Wie [reagieren] auch vor der Abstimmung (Pushs kommen nicht immer der Reihe nach). Gemerkt werden je
     * Mensch die neuesten [STIMMEN_JE] Stimmen, auch zurückgenommene und verspätete ältere: Gezählt wird beim Zeigen je
     * Mensch die neueste gültige, nach dem Ende die neueste bis zum Ende (nach den Uhren von Abstimmendem und Fragendem).
     * So zeigen alle Handys dasselbe, egal in welcher Reihenfolge Stimmen und Ende ankommen. Eine Stimme nach dem
     * bekannten Ende zählt nie und wird nicht gemerkt. Ob [wer] das darf, prüft der Briefträger, ob die Auswahl zur
     * Abstimmung passt, prüft dies hier, sobald sie da ist (und beim Zeigen noch einmal). Liefert `true`, wenn sich
     * etwas geändert hat.
     */
    internal fun abstimmen(konto: String, kennung: Nachrichtenkennung, wer: String, auswahl: List<Int>, zeit: Long): Boolean {
        // Seit dem Paket „Nachrichten löschen“: Zu einer gelöschten Nachricht legt niemand mehr etwas ab.
        if (geloeschtMarke(konto, kennung)) return false
        require(Geraeteadresse.istKonto(wer) && Inhalt.auswahlGueltig(auswahl)) { "Stimme ungültig" }
        if (!merkbar(konto, STIMME, "$STIMME$konto/$kennung") || ersetzt(konto, kennung)) return false
        val n = nachricht(konto, kennung)
        if (n != null) {
            val a = n.abstimmung ?: return false
            if ((a.beendet != null && zeit > a.beendet) || !passt(auswahl, a.antworten.size, a.mehrere)) return false
        }
        val alle = stimmenLesen(konto, kennung).toMutableList()
        val eigene = alle.filter { it.von == wer }
        if (eigene.any { it.zeit == zeit }) return false
        if (eigene.isEmpty() && alle.map { it.von }.toSet().size >= REAKTIONEN_MAX) return false
        if (eigene.size >= STIMMEN_JE) {
            val aelteste = eigene.minBy { it.zeit }
            if (zeit < aelteste.zeit) return false
            alle.remove(aelteste)
        }
        alle.add(Stimme(wer, auswahl, zeit))
        val schreiber = Schreiber().zahl(alle.size)
        for (st in alle.sortedWith(compareBy({ it.von }, { it.zeit }))) {
            schreiber.text(st.von).lang(st.zeit).zahl(st.auswahl.size)
            st.auswahl.forEach { schreiber.byte(it) }
        }
        ablage.schreiben("$STIMME$konto/$kennung", schreiber.fertig())
        return true
    }

    /**
     * Seit dem Paket „Abstimmung bearbeiten“: Die Abstimmung [neu] ersetzt [alt], laut Absender ([richtung], [von]
     * wie bei [endeVormerken]) bearbeitet zur Zeit [zeit]. Darf vor und nach beiden ankommen, gemerkt wird je Absender
     * das erste. Gilt, sobald beide da sind und von diesem Absender ([ersetzen]). So kann niemand ein echtes Ersetzen
     * verdrängen, indem er ein falsches vorausschickt.
     */
    internal fun ersetzenMerken(konto: String, alt: Nachrichtenkennung, neu: Nachrichtenkennung, richtung: Richtung, von: String?, zeit: Long) {
        // Nur in Gesprächen, die es gibt ([merkbar]): Fremde legen so nichts ab.
        if (!merkbar(konto, ERSETZT, "$ERSETZT$konto/$alt/${richtung.zahl}/${von.orEmpty()}") || alt == neu || ersetzt(konto, alt) || ersetzt(konto, neu)) return
        fun vomAbsender(k: Nachrichtenkennung) =
            nachricht(konto, k)?.let { it.art == Nachrichtenart.ABSTIMMUNG && it.richtung == richtung && it.von == von } == true
        // Ist noch keine der beiden da, wartet es, aber höchstens [ERSETZT_WARTEN] je Gespräch: So legt niemand mit
        // erfundenen Kennungen beliebig viel ab.
        if (!vomAbsender(alt) && !vomAbsender(neu) && ablage.schluessel("$ERSETZT$konto/").size >= ERSETZT_WARTEN) return
        val absender = "${richtung.zahl}/${von.orEmpty()}"
        val schluessel = "$ERSETZT$konto/$alt/$absender"
        if (ablage.lesen(schluessel) == null) ablage.schreiben(schluessel, Schreiber().roh(neu.bytes).lang(maxOf(zeit, 1L)).fertig())
        val zurueck = "$ERSETZT_NEU$konto/$neu/$absender"
        if (ablage.lesen(zurueck) == null) ablage.schreiben(zurueck, alt.bytes)
        ersetzen(konto, alt)
    }

    /**
     * Nach dem Anlegen der Abstimmung [kennung]: Ersetzt sie eine andere oder wurde sie selbst schon ersetzt, gilt
     * das jetzt. Liefert `false`, wenn [kennung] dabei verschwunden ist (dann keine Benachrichtigung).
     */
    internal fun ersetzenNachAnlegen(konto: String, kennung: Nachrichtenkennung): Boolean {
        for (s in ablage.schluessel("$ERSETZT_NEU$konto/$kennung/")) {
            ablage.lesen(s)?.takeIf { it.size == Nachrichtenkennung.LAENGE }?.let { ersetzen(konto, Nachrichtenkennung(it)) }
        }
        ersetzen(konto, kennung)
        return nachricht(konto, kennung) != null
    }

    /** Ob die Nachricht [kennung] hier schon war und durch eine bearbeitete Abstimmung ersetzt wurde. */
    private fun ersetzt(konto: String, kennung: Nachrichtenkennung): Boolean =
        ablage.lesen("$VKENNUNG$konto/$kennung") != null && nachricht(konto, kennung) == null

    /** Welche Abstimmung die eigene Abstimmung [neu] ersetzt, sonst `null`. */
    internal fun ersetzteVon(konto: String, neu: Nachrichtenkennung): Nachrichtenkennung? =
        ablage.lesen("$ERSETZT_NEU$konto/$neu/${Richtung.AUS.zahl}/")?.takeIf { it.size == Nachrichtenkennung.LAENGE }?.let { Nachrichtenkennung(it) }

    /**
     * Ersetzt die Abstimmung [alt], wenn ihr Absender ein Ersetzen geschickt hat und auch die neue Abstimmung von ihm
     * da ist: Die alte verschwindet samt Stimmen (die Kennung bleibt bekannt, so kommt sie nicht wieder), die neue
     * gilt als bearbeitet. Liefert `true`, wenn sich etwas geändert hat.
     */
    private fun ersetzen(konto: String, alt: Nachrichtenkennung): Boolean {
        val a = nachricht(konto, alt)?.takeIf { it.art == Nachrichtenart.ABSTIMMUNG } ?: return false
        val bytes = ablage.lesen("$ERSETZT$konto/$alt/${a.richtung.zahl}/${a.von.orEmpty()}") ?: return false
        val l = Leser(bytes)
        val neu = Nachrichtenkennung(l.roh(Nachrichtenkennung.LAENGE))
        val zeit = l.lang()
        l.ende()
        val n = nachricht(konto, neu) ?: return false
        if (n.art != Nachrichtenart.ABSTIMMUNG || n.richtung != a.richtung || n.von != a.von) return false
        ablage.loeschen(eintrag(konto, a.laufnummer))
        // Auch vorgemerkte Enden (`abstimmung/<konto>/<alt>/ende/…`), Haken in Gruppen und gemerktes Ersetzen.
        for (bereich in listOf(ABSTIMMUNG, STIMME, REAKTION, BEARBEITET, ZITAT, VORSCHAU, ERSETZT)) {
            ablage.schluessel("$bereich$konto/$alt").forEach { ablage.loeschen(it) }
        }
        ablage.schluessel("$HAKEN$konto/$alt/").forEach { ablage.loeschen(it) }
        // Rückwärts bleibt nur das eigene (für „Trotzdem weiterschreiben“).
        ablage.schluessel("$ERSETZT_NEU$konto/$neu/").filter { it != "$ERSETZT_NEU$konto/$neu/${Richtung.AUS.zahl}/" }.forEach { ablage.loeschen(it) }
        val vorher = ablage.lesen("$BEARBEITET$konto/$neu")?.let { Leser(it).lang() }
        if (vorher == null || zeit > vorher) ablage.schreiben("$BEARBEITET$konto/$neu", Schreiber().lang(zeit).fertig())
        return true
    }

    /** Zeit der letzten Stimme von [wer] zu dieser Abstimmung (auch einer zurückgenommenen), sonst 0. */
    internal fun stimmzeit(konto: String, kennung: Nachrichtenkennung, wer: String): Long =
        stimmenLesen(konto, kennung).filter { it.von == wer }.maxOfOrNull { it.zeit } ?: 0L

    private fun passt(auswahl: List<Int>, antworten: Int, mehrere: Boolean) =
        auswahl.all { it < antworten } && (mehrere || auswahl.size <= 1)

    /**
     * Merkt das Ende einer Abstimmung, die hier noch nicht angekommen ist (Pushs kommen nicht immer der Reihe nach),
     * je Absender ([richtung], [von]) einmal. Kommt die Abstimmung, gilt es nur, wenn es von dem kam, der sie stellte
     * ([vorgemerktesEnde]).
     */
    internal fun endeVormerken(konto: String, kennung: Nachrichtenkennung, zeit: Long, richtung: Richtung, von: String?) {
        // Eine ersetzte Abstimmung (Paket „Abstimmung bearbeiten“) endet nicht mehr, ihr Ende käme sonst nie weg.
        val schluessel = "$ABSTIMMUNG$konto/$kennung$ENDE${richtung.zahl}/${von.orEmpty()}"
        if (!merkbar(konto, ABSTIMMUNG, schluessel) || nachricht(konto, kennung) != null || ersetzt(konto, kennung)) return
        val alt = ablage.lesen(schluessel)?.let { Leser(it).lang() }
        if (alt != null && alt <= zeit) return
        ablage.schreiben(schluessel, Schreiber().lang(maxOf(zeit, 1L)).fertig())
    }

    /** Beendet die gerade angelegte Abstimmung, wenn ihr Ende vom selben Absender schon da war, und vergisst alle vorgemerkten. */
    internal fun vorgemerktesEnde(konto: String, kennung: Nachrichtenkennung, richtung: Richtung, von: String?) {
        val praefix = "$ABSTIMMUNG$konto/$kennung$ENDE"
        val vorgemerkt = ablage.schluessel(praefix)
        if (vorgemerkt.isEmpty()) return
        ablage.lesen("$praefix${richtung.zahl}/${von.orEmpty()}")?.let { abstimmungBeenden(konto, kennung, Leser(it).lang()) }
        vorgemerkt.forEach { ablage.loeschen(it) }
    }

    /** Alle gemerkten Stimmen zu einer Abstimmung, auch zurückgenommene (leere Auswahl). */
    private fun stimmenLesen(konto: String, kennung: Nachrichtenkennung): List<Stimme> {
        val leser = Leser(ablage.lesen("$STIMME$konto/$kennung") ?: return emptyList())
        val anzahl = leser.zahl()
        if (anzahl !in 0..REAKTIONEN_MAX * STIMMEN_JE) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val liste = List(anzahl) {
            val von = leser.text(36)
            val zeit = leser.lang()
            val zahl = leser.zahl()
            if (zahl !in 0..Inhalt.MAX_ANTWORTEN) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val auswahl = List(zahl) { leser.byte() }
            if (!Geraeteadresse.istKonto(von) || !Inhalt.auswahlGueltig(auswahl)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            Stimme(von, auswahl, zeit)
        }
        leser.ende()
        return liste
    }

    /** Alle gemerkten Reaktionen an einer Nachricht, auch weggenommene (leeres Emoji). */
    private fun reaktionenLesen(konto: String, kennung: Nachrichtenkennung): List<Reaktion> {
        val leser = Leser(ablage.lesen("$REAKTION$konto/$kennung") ?: return emptyList())
        val anzahl = leser.zahl()
        if (anzahl !in 0..REAKTIONEN_MAX) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val liste = List(anzahl) {
            val von = leser.text(36)
            val zeit = leser.lang()
            val emoji = leser.text(Inhalt.MAX_EMOJI)
            if (!Geraeteadresse.istKonto(von) || !Inhalt.emojiGueltig(emoji)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            Reaktion(von, emoji, zeit)
        }
        leser.ende()
        return liste
    }

    /**
     * Neuer Zustand einer Nachricht. Ausgehende steigen nur (eine verspätete Bestätigung setzt nichts zurück).
     * [Zustand.ANGEHOERT] nur für Sprachnachrichten, eingehend von [Zustand.NEU] oder [Zustand.GELESEN] aus.
     */
    internal fun zustandSetzen(konto: String, kennung: Nachrichtenkennung, zustand: Zustand): Boolean {
        val alt = nachricht(konto, kennung) ?: return false
        if (zustand == Zustand.ANGEHOERT && !alt.sprache) return false
        val erlaubt = when (alt.richtung) {
            Richtung.AUS -> zustand.stufe > alt.zustand.stufe || zustand == Zustand.NICHT_GESENDET && alt.zustand == Zustand.WARTET
            Richtung.EIN -> alt.zustand == Zustand.NEU && zustand == Zustand.GELESEN ||
                zustand == Zustand.ANGEHOERT && (alt.zustand == Zustand.NEU || alt.zustand == Zustand.GELESEN)
        }
        if (!erlaubt) return false
        speichern(Nachricht(alt.kennung, alt.gespraech, alt.richtung, alt.art, alt.text, alt.zeit, alt.eingang, zustand, alt.laufnummer, von = alt.von, anruf = alt.anruf))
        return true
    }

    /** Eigene Nachrichten bis zur Zeit [bis], die noch auf [Zustand.GESENDET] stehen. Liest nur die Köpfe, Beschädigtes fehlt. */
    internal fun nurGesendete(konto: String, bis: Long, hoechstens: Int): List<Nachrichtenkennung> =
        ablage.schluessel("$VERLAUF$konto/").takeLast(hoechstens).mapNotNull { s ->
            runCatching { ablage.lesen(s)?.let { kopfLesen(it) } }.getOrNull()
                ?.takeIf { it.richtung == Richtung.AUS && it.zustand == Zustand.GESENDET && it.zeit < bis }?.kennung
        }

    /**
     * Paket „Nicht angekommen“: Das erneute Senden ist endgültig gescheitert, die Nachricht wird von [Zustand.GESENDET]
     * auf [Zustand.NICHT_GESENDET] gesetzt, in einer Gruppe nur bei [mitglied] oder allen, bei denen sie nicht ankam.
     */
    internal fun verfalleneNichtGesendet(konto: String, kennung: Nachrichtenkennung, mitglied: String? = null) {
        val n = nachricht(konto, kennung) ?: return
        val zustand = if (gruppe(konto) != null) {
            haken(konto, kennung).filter { (wer, z) -> z == Zustand.GESENDET && (mitglied == null || wer == mitglied) }
                .keys.forEach { hakenAnlegen(konto, kennung, listOf(it), Zustand.NICHT_GESENDET) }
            gesamtstand(konto, kennung)
        } else {
            if (n.zustand == Zustand.GESENDET) Zustand.NICHT_GESENDET else return
        }
        if (zustand != n.zustand) speichern(Nachricht(n.kennung, n.gespraech, n.richtung, n.art, n.text, n.zeit, n.eingang, zustand, n.laufnummer, von = n.von, anruf = n.anruf))
    }

    /** Eingehende Nachrichten des Gesprächs, die noch [Zustand.NEU] sind. */
    internal fun ungeleseneKennungen(konto: String): List<Nachrichtenkennung> = ungelesene(konto).map { it.kennung }

    /** Ohne Unlesbares und ohne Anrufe (seit M9b): Beide kennt der andere nicht als Nachricht, sie bekommen keine Bestätigung. */
    internal fun ungelesene(konto: String): List<Nachricht> =
        nachrichten(konto, Int.MAX_VALUE).filter {
            it.richtung == Richtung.EIN && it.zustand == Zustand.NEU && it.art != Nachrichtenart.UNLESBAR && it.art != Nachrichtenart.ANRUF && it.geloescht == null
        }

    internal fun alleGelesen(konto: String) {
        for (n in nachrichten(konto, Int.MAX_VALUE)) {
            if (n.richtung == Richtung.EIN && n.zustand == Zustand.NEU) zustandSetzen(konto, n.kennung, Zustand.GELESEN)
        }
    }

    internal fun anhang(konto: String, kennung: Nachrichtenkennung): Anhangseintrag? =
        ablage.lesen("$ANHANG$konto/$kennung")?.let { runCatching { Anhangseintrag.lesen(it) }.getOrNull() }

    internal fun anhangSetzen(konto: String, kennung: Nachrichtenkennung, eintrag: Anhangseintrag) =
        ablage.schreiben("$ANHANG$konto/$kennung", eintrag.zuBytes())

    internal fun anhangVergessen(konto: String, kennung: Nachrichtenkennung) = ablage.loeschen("$ANHANG$konto/$kennung")

    /** Namen aller Anhänge, auf die der Verlauf zeigt (zum Aufräumen der [Anhangsablage]). */
    internal fun anhangNamen(): Set<String> =
        ablage.schluessel(ANHANG).mapNotNull { s -> ablage.lesen(s)?.let { runCatching { Anhangseintrag.lesen(it).lokal }.getOrNull() } }.toSet()

    internal fun einladungMerken(einladung: ByteArray, name: String) =
        ablage.schreiben(EINLADUNG + hex(einladung), Schreiber().text(name).fertig())

    /**
     * Name, den dieses Handy der Einladung gegeben hat. Die Einladung ist danach verbraucht. Seit dem Paket
     * „Schlüssel prüfen“ steht hier der Beleg aus dem QR-Code statt der Einladung selbst, die der Server kennt.
     */
    internal fun einladungEinloesen(einladung: ByteArray): Einladung? {
        val schluessel = EINLADUNG + hex(einladung)
        val eintrag = ablage.lesen(schluessel)?.let { Einladung.lesen(it) } ?: return null
        ablage.loeschen(schluessel)
        return eintrag
    }

    /**
     * Merkt bei der offenen Einladung mit [beleg], dass sie als Link hinausging (seit M10c). `false`, wenn es sie
     * hier nicht (mehr) gibt.
     */
    internal fun einladungAlsLink(beleg: ByteArray): Boolean {
        val schluessel = EINLADUNG + hex(beleg)
        val eintrag = ablage.lesen(schluessel)?.let { Einladung.lesen(it) } ?: return false
        ablage.schreiben(schluessel, Schreiber().text(eintrag.name).zahl(1).fertig())
        return true
    }

    /** Eine offene Einladung: der Name, den dieses Handy ihr gab, und ob sie als Link hinausging (seit M10c). */
    internal class Einladung(val name: String, val perLink: Boolean) {
        companion object {
            fun lesen(daten: ByteArray): Einladung {
                val l = Leser(daten)
                val name = l.text(Inhalt.MAX_NAME)
                // Ältere Einträge (vor M10c) haben nur den Namen. Alles außer einem sauberen „gescannt“ zählt als
                // Link, denn ein Link prüft nichts.
                if (l.amEnde()) return Einladung(name, perLink = false)
                val perLink = runCatching { l.zahl().also { l.ende() } != 0 }.getOrDefault(true)
                return Einladung(name, perLink)
            }
        }
    }

    /**
     * Merkt sich den Beleg einer Ersatzeinladung für [konto] (seit dem Paket „Schlüssel prüfen“): Bringt das neue
     * Handy ihn in seiner Vorstellung zurück, gilt sein neuer Schlüssel als geprüft.
     */
    internal fun ersatzMerken(beleg: ByteArray, konto: String, bis: Long) =
        ablage.schreiben(ERSATZ + hex(beleg), Schreiber().text(konto).lang(bis).fertig())

    /**
     * Gehört [beleg] zu einer Ersatzeinladung für [konto], die [jetzt] noch gilt? Der Beleg ist danach verbraucht,
     * auch wenn Konto oder Zeit nicht passen. Abgelaufene räumt [ersatzAufraeumen] weg.
     */
    internal fun ersatzEinloesen(beleg: ByteArray, konto: String, jetzt: Long): Boolean {
        val schluessel = ERSATZ + hex(beleg)
        val bytes = ablage.lesen(schluessel) ?: return false
        ablage.loeschen(schluessel)
        val (fuer, bis) = runCatching { Leser(bytes).let { it.text(36) to it.lang() } }.getOrNull() ?: return false
        return fuer == konto && jetzt <= bis
    }

    /** Vergisst Belege von Ersatzeinladungen, die abgelaufen sind. */
    internal fun ersatzAufraeumen(jetzt: Long) {
        for (schluessel in ablage.schluessel(ERSATZ)) {
            val bis = ablage.lesen(schluessel)?.let { b -> runCatching { Leser(b).also { it.text(36) }.lang() }.getOrNull() }
            if (bis == null || bis < jetzt) ablage.loeschen(schluessel)
        }
    }


    // --- Übernahme des Verlaufs vom Handy (Paket „Chats auf dem PC“) ----------------------------------------

    /**
     * Mischt einen Verlauf, den das Handy übergeben hat ([Verlaufsuebergabe]), in diesen: Nachrichten, die hier schon
     * stehen (gleiche Kennung), bleiben unverändert, die anderen kommen dazu und alle eines Gesprächs werden nach
     * Eingang neu durchnummeriert. Was zu einer Nachricht gehört (Reaktionen, Antworten, Stimmen, Anhang), kommt nur
     * mit neuen Nachrichten. Gespräche, Namen, Gruppen und Schlüssel der Kontakte kommen, wo hier noch keine stehen.
     * Kennt das Handy einen Kontakt mit einem anderen Schlüssel, wird das gemeldet ([Schluesselspeicher.abgleichen]).
     * Eigene Nachrichten, die auf dem Handy noch auf das Senden warten, gehen nicht mit. Anhänge bekommen hier einen
     * eigenen Namen ([neuerName]) und warten auf das Antippen. Liefert die Zahl der neuen Nachrichten, [zahlen] zählt
     * für das Protokoll mit, was übersprungen wurde.
     *
     * Seit dem Paket „Chats als Datei“ auch für Chats aus einer Sicherungsdatei ([Brieftraeger.ausDateiEinspielen], [ausDatei]).
     */
    internal fun uebernehmen(werte: Map<String, ByteArray>, zahlen: Uebernahmezahlen = Uebernahmezahlen(), ausDatei: Boolean = false, neuerName: () -> String): Int {
        class Neu(val konto: String, val marke: Nachrichtenkennung, val bytes: ByteArray, val eingang: Long, val zeit: Long) {
            val kennung = marke.toString()
        }
        val neu = ArrayList<Neu>()
        for ((schluessel, wert) in werte) {
            if (!schluessel.startsWith(VERLAUF)) continue
            val konto = schluessel.removePrefix(VERLAUF).substringBefore('/')
            val kopf = runCatching { kopfLesen(wert) }.getOrNull()
            if (kopf == null) {
                zahlen.unlesbar++
                continue
            }
            if (kopf.richtung == Richtung.AUS && kopf.zustand == Zustand.WARTET) {
                zahlen.wartend++
                continue
            }
            val kennung = kopf.kennung.toString()
            if (ablage.lesen("$VKENNUNG$konto/$kennung") != null) {
                zahlen.schonDa++
                continue
            }
            neu += Neu(konto, kopf.kennung, wert, kopf.eingang, kopf.zeit)
        }
        zahlen.neu = neu.size
        zahlen.gespraeche = werte.keys.count { it.startsWith(GESPRAECH) }
        val neue = neu.map { "${it.konto}/${it.kennung}" }.toSet()
        // Reaktionen und Stimmen dürfen hier vor der Nachricht angekommen sein. Sie gelten nach Zeit neben denen aus [werte].
        val reaktionenHier = neu.associateWith { n -> runCatching { reaktionenLesen(n.konto, n.marke) }.getOrDefault(emptyList()) }
        val stimmenHier = neu.associateWith { n -> runCatching { stimmenLesen(n.konto, n.marke) }.getOrDefault(emptyList()) }
        for ((schluessel, wert) in werte) {
            if (schluessel.startsWith(VERLAUF) || schluessel.startsWith(VKENNUNG)) continue
            val je = KENNUNGSBEREICHE.firstOrNull { schluessel.startsWith(it) }
            when {
                schluessel.startsWith(ANHANG) -> {
                    val teile = schluessel.removePrefix(ANHANG).split('/')
                    if (teile.size != 2 || "${teile[0]}/${teile[1]}" !in neue) continue
                    val eintrag = runCatching { Anhangseintrag.lesen(wert) }.getOrNull() ?: continue
                    // Nie hochgeladen: Der PC käme nie an ihn, eine Sicherungsdatei bringt ihn mit.
                    if (eintrag.ablage == null && !ausDatei) continue
                    val stand = if (eintrag.stand == Anhangsstand.DA || eintrag.stand == Anhangsstand.WARTET) Anhangsstand.ANTIPPEN else eintrag.stand
                    ablage.schreiben(schluessel, Anhangseintrag(neuerName(), eintrag.ablage, eintrag.schluessel, eintrag.pruefsumme, eintrag.groesse, eintrag.art, eintrag.name, eintrag.dauerMs, stand).zuBytes())
                }
                je != null -> {
                    val teile = schluessel.removePrefix(je).split('/')
                    if (teile.size >= 2 && "${teile[0]}/${teile[1]}" in neue) ablage.schreiben(schluessel, wert)
                }
                schluessel.startsWith(HAKEN) -> {
                    val teile = schluessel.removePrefix(HAKEN).split('/')
                    if (teile.size == 3 && "${teile[0]}/${teile[1]}" in neue) ablage.schreiben(schluessel, wert)
                }
                schluessel.startsWith(GESPRAECH) -> {
                    val da = ablage.lesen(schluessel)
                    if (da == null || geteilterName(schluessel.removePrefix(GESPRAECH)).isEmpty()) ablage.schreiben(schluessel, wert)
                }
                schluessel == Brieftraeger.PROFIL_EIGEN -> Unit
                ablage.lesen(schluessel) == null -> ablage.schreiben(schluessel, wert)
                // Nicht aus einer Datei: Die ist alt, ein anderer Schlüssel darin sagt nichts mehr.
                !ausDatei && schluessel.startsWith(Schluesselspeicher.IDENTITAET) ->
                    Schluesselspeicher(ablage).abgleichen(schluessel.removePrefix(Schluesselspeicher.IDENTITAET), wert)
            }
        }
        for ((konto, je) in neu.groupBy { it.konto }) {
            val alle = ArrayList<Triple<Long, Long, Pair<String, ByteArray>>>()
            for (schluessel in ablage.schluessel("$VERLAUF$konto/")) {
                val bytes = ablage.lesen(schluessel) ?: continue
                val kopf = runCatching { kopfLesen(bytes) }.getOrNull() ?: continue
                alle += Triple(kopf.eingang, kopf.zeit, kopf.kennung.toString() to bytes)
                ablage.loeschen(schluessel)
            }
            je.forEach { alle += Triple(it.eingang, it.zeit, it.kennung to it.bytes) }
            for ((_, _, eintragen) in alle.sortedWith(compareBy({ it.first }, { it.second }))) {
                val nummer = naechsteLaufnummer()
                ablage.schreiben(eintrag(konto, nummer), eintragen.second)
                ablage.schreiben("$VKENNUNG$konto/${eintragen.first}", Schreiber().lang(nummer).fertig())
            }
        }
        // Ein beschädigter Zusatz an einer Nachricht hält die übrigen nicht auf.
        for (n in neu) {
            try {
                // Gelöschtes bleibt gelöscht: Die Art hängt hinten am Wert unter `vkennung/` (siehe [Verlaufsuebergabe]).
                // Erst nach dem Einordnen, damit auch mitgekommene Zusätze und Anhang-Einträge wegfallen.
                val art = werte["$VKENNUNG${n.konto}/${n.kennung}"]?.getOrNull(Long.SIZE_BYTES)?.toInt()
                Loeschart.entries.firstOrNull { it.zahl == art }?.let { geloeschtSetzen(n.konto, n.marke, it) }
                nachAnkunft(n.konto, n.marke, reaktionenHier.getValue(n), stimmenHier.getValue(n))
            } catch (_: Exception) {
                continue
            }
        }
        return neu.size
    }

    /**
     * Wendet auf eine gerade übernommene Nachricht an, was hier schon vor ihr ankam, wie es [anlegen] und das Ablegen einer
     * Abstimmung tun: Zurückziehen, Reaktionen, Stimmen, Ende und Ersetzen.
     */
    private fun nachAnkunft(konto: String, kennung: Nachrichtenkennung, reaktionen: List<Reaktion>, stimmen: List<Stimme>) {
        val n = nachricht(konto, kennung) ?: return
        val vorgemerkt = ablage.schluessel("$GELOESCHT_VOR$konto/$kennung/")
        val gilt = "$GELOESCHT_VOR$konto/$kennung/${n.richtung.zahl}/${n.von.orEmpty()}" in vorgemerkt
        vorgemerkt.forEach { ablage.loeschen(it) }
        if (gilt) {
            geloeschtSetzen(konto, kennung, Loeschart.FUER_ALLE)
            return
        }
        for (r in reaktionen) reagieren(konto, kennung, r.von, r.emoji, r.zeit)
        vorgemerkteBearbeitung(konto, kennung)
        if (n.art != Nachrichtenart.ABSTIMMUNG || n.geloescht != null) return
        for (s in stimmen) abstimmen(konto, kennung, s.von, s.auswahl, s.zeit)
        vorgemerktesEnde(konto, kennung, n.richtung, n.von)
        ersetzenNachAnlegen(konto, kennung)
    }

    private class Kopf(val kennung: Nachrichtenkennung, val richtung: Richtung, val zeit: Long, val eingang: Long, val zustand: Zustand)

    private fun kopfLesen(bytes: ByteArray): Kopf {
        val leser = Leser(bytes)
        val format = leser.byte()
        if (format != FORMAT && format != FORMAT_VON && format != FORMAT_ANRUF) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val kennung = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
        val richtung = leser.byte().let { z -> Richtung.entries.firstOrNull { it.zahl == z } } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
        leser.byte()
        val zeit = leser.lang()
        val eingang = leser.lang()
        val zustand = leser.byte().let { z -> Zustand.entries.firstOrNull { it.zahl == z } } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
        return Kopf(kennung, richtung, zeit, eingang, zustand)
    }

    // --- intern ---------------------------------------------------------------------------------------------

    private fun eintrag(konto: String, nummer: Long) = "$VERLAUF$konto/" + nummer.toString(16).padStart(16, '0')

    private fun naechsteLaufnummer(): Long {
        val nummer = (ablage.lesen(ZAEHLER)?.let { Leser(it).lang() } ?: 0L) + 1
        ablage.schreiben(ZAEHLER, Schreiber().lang(nummer).fertig())
        return nummer
    }

    private fun speichern(n: Nachricht) {
        // Format 2 (seit M8b) nur mit Absender in einer Gruppe, Format 3 (seit M9b) nur für Anrufe, sonst wie bisher Format 1.
        val format = when {
            n.anruf != null -> FORMAT_ANRUF
            n.von != null -> FORMAT_VON
            else -> FORMAT
        }
        val schreiber = Schreiber().byte(format).roh(n.kennung.bytes).byte(n.richtung.zahl).byte(n.art.zahl)
            .lang(n.zeit).lang(n.eingang).byte(n.zustand.zahl)
        if (n.text == null) schreiber.byte(0) else schreiber.byte(1).text(n.text)
        n.von?.let { schreiber.text(it) }
        n.anruf?.let { schreiber.byte(it.ausgang.zahl).lang(it.dauerMs).byte(if (it.video) 1 else 0) }
        ablage.schreiben(eintrag(n.gespraech, n.laufnummer), schreiber.fertig())
    }

    private fun nachricht(schluessel: String): Nachricht? {
        val bytes = ablage.lesen(schluessel) ?: return null
        val konto = schluessel.removePrefix(VERLAUF).substringBefore('/')
        val nummer = schluessel.substringAfterLast('/').toLong(16)
        val leser = Leser(bytes)
        val format = leser.byte()
        if (format != FORMAT && format != FORMAT_VON && format != FORMAT_ANRUF) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val kennung = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
        val richtung = leser.byte().let { z -> Richtung.entries.firstOrNull { it.zahl == z } } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
        // Eine Art aus einer neueren Fassung (etwa aus deren Sicherung) zeigt sich als unlesbar, statt das Gespräch zu sperren.
        val art = leser.byte().let { z -> Nachrichtenart.entries.firstOrNull { it.zahl == z } } ?: Nachrichtenart.UNLESBAR
        val zeit = leser.lang()
        val eingang = leser.lang()
        val zustand = leser.byte().let { z -> Zustand.entries.firstOrNull { it.zahl == z } } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
        val text = when (leser.byte()) {
            0 -> null
            1 -> leser.text(Inhalt.MAX_TEXT)
            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        val von = if (format == FORMAT_VON) leser.text(36) else null
        val anruf = if (format == FORMAT_ANRUF) {
            val ausgang = leser.byte().let { z -> Anrufausgang.entries.firstOrNull { it.zahl == z } } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
            val dauer = leser.lang()
            val video = when (leser.byte()) {
                0 -> false
                1 -> true
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            if (dauer < 0) throw Protokollfehler(Fehlerart.UNGUELTIG)
            Anrufvermerk(ausgang, dauer, video)
        } else {
            null
        }
        if ((art == Nachrichtenart.ANRUF) != (anruf != null)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        leser.ende()
        val geloescht = ablage.lesen("$GELOESCHT$konto/$kennung")?.let { Leser(it).byte() }?.let { z -> Loeschart.entries.firstOrNull { it.zahl == z } }
        if (geloescht != null) return Nachricht(kennung, konto, richtung, art, null, zeit, eingang, zustand, nummer, von = von, anruf = anruf, geloescht = geloescht)
        val anhang = if (art == Nachrichtenart.ANHANG) anhang(konto, kennung)?.info() else null
        val bearbeitet = ablage.lesen("$BEARBEITET$konto/$kennung")?.let { Leser(it).lang() }
        val reaktionen = reaktionenLesen(konto, kennung).filter { it.emoji.isNotEmpty() }.sortedBy { it.zeit }
        // Ein Zitat auf eine gelöschte Nachricht zeigt nichts mehr von ihr.
        val zitat = zitatLesen(konto, kennung, richtung, art, von)?.let { z -> if (geloeschtMarke(konto, z.ziel)) Zitat(z.ziel, z.von, z.art, "") else z }
        // Die Karte öffnet nur einen Link, der auch im Text steht (sonst könnte der Absender etwas anderes unterschieben).
        val linkvorschau = vorschauLesen(konto, kennung, richtung, art, von)?.takeIf { text.orEmpty().contains(it.url.removePrefix("https://"), ignoreCase = true) }
        val abstimmung = if (art == Nachrichtenart.ABSTIMMUNG) {
            abstimmungLesen(konto, kennung)?.let { (antworten, mehrere, beendet) ->
                // Je Mensch die neueste gültige Stimme, nach dem Ende die neueste bis dahin (siehe abstimmen).
                val stimmen = stimmenLesen(konto, kennung)
                    .filter { passt(it.auswahl, antworten.size, mehrere) && (beendet == null || it.zeit <= beendet) }
                    .groupBy { it.von }.values.map { je -> je.maxBy { it.zeit } }
                    .filter { it.auswahl.isNotEmpty() }.sortedBy { it.zeit }
                Abstimmungsstand(antworten, mehrere, beendet, stimmen)
            }
        } else {
            null
        }
        val kontakt = if (art == Nachrichtenart.KONTAKTFRAGE || art == Nachrichtenart.KONTAKTKARTE || art == Nachrichtenart.EINLADUNG) kontakt(konto, kennung) else null
        return Nachricht(kennung, konto, richtung, art, text, zeit, eingang, zustand, nummer, anhang, von, anruf, bearbeitet, reaktionen, abstimmung, zitat, kontakt, linkvorschau = linkvorschau)
    }

    override fun toString(): String = "Verlauf"

    internal companion object {
        private const val FORMAT = 1
        private const val FORMAT_VON = 2
        private const val FORMAT_ANRUF = 3
        const val GESPRAECH = "gespraech/"
        /** Seit dem Paket „Personen umbenennen“: eigene Namen für Menschen, nur auf diesem Handy und in der Sicherung. */
        const val SPITZNAME = "spitzname/"
        const val VERLAUF = "verlauf/"
        const val VKENNUNG = "vkennung/"
        const val EINLADUNG = "einladung/"

        /** Beleg einer Ersatzeinladung: `ersatzbeleg/<beleg>`, darin das Konto (seit dem Paket „Schlüssel prüfen“). */
        const val ERSATZ = "ersatzbeleg/"
        const val ANHANG = "anhang/"
        const val ZAEHLER = "zaehler/verlauf"

        /** Stand je Gruppe (seit M8b, [Gruppe]). */
        const val GRUPPE = "gruppe/"

        /** Bearbeitete Nachrichten: `bearbeitet/<konto>/<kennung>`, darin die Zeit der letzten Bearbeitung (seit dem Paket „Nachrichten bearbeiten“). */
        const val BEARBEITET = "bearbeitet/"

        /**
         * Nur am gekoppelten PC: `bearbeitetvor/<konto>/<kennung>/<richtung>/<von>`, darin Zeit und Text einer
         * Bearbeitung, deren Nachricht noch fehlt.
         */
        const val BEARBEITET_VOR = "bearbeitetvor/"

        /** Seit dem Paket „Nachrichten löschen“: `geloescht/<konto>/<kennung>`, darin die [Loeschart]. */
        const val GELOESCHT = "geloescht/"

        /** Vorgemerktes Zurückziehen einer noch nicht angekommenen Nachricht, höchstens [VORGEMERKT_MAX] je Gespräch. */
        const val GELOESCHT_VOR = "geloeschtvor/"
        private const val VORGEMERKT_MAX = 64

        /**
         * Reaktionen: `reaktion/<konto>/<kennung>`, darin je Mensch Konto, Zeit laut ihm und Emoji, leer heißt
         * weggenommen (seit dem Paket „Reaktionen“).
         */
        const val REAKTION = "reaktion/"

        /**
         * Abstimmungen: `abstimmung/<konto>/<kennung>`, darin Format, ob mehrere Antworten erlaubt sind, Ende (0 heißt
         * offen) und die Antworten. Stimmen: `stimme/<konto>/<kennung>`, darin je Mensch Konto, Zeit laut ihm und die
         * gewählten Nummern, leer heißt zurückgenommen (seit dem Paket „Abstimmungen“).
         */
        const val ABSTIMMUNG = "abstimmung/"

        /** Hinter `abstimmung/<konto>/<kennung>`: vorgemerkte Enden je Absender, `<richtung>/<konto oder leer>`. */
        private const val ENDE = "/ende/"

        /** So viele Stimmen merkt sich eine Abstimmung je Mensch höchstens (siehe [abstimmen]). */
        private const val STIMMEN_JE = 8
        const val STIMME = "stimme/"
        /**
         * Antworten: `zitat/<konto>/<kennung>`, darin wer die Nachricht schrieb (0 selbst, 1 und Konto) und das [Zitat],
         * wie es mit dem Zusatz kam (seit dem Paket „Antworten“).
         */
        const val ZITAT = "zitat/"

        /** Seit dem Paket „Link-Vorschau“: `vorschau/<konto>/<kennung>`, darin wer die Nachricht schrieb (wie bei [ZITAT]) und die [Linkvorschau]. */
        const val VORSCHAU = "vorschau/"

        /**
         * Seit dem Paket „Kontakt teilen“: `kontakt/<konto>/<kennung>`, darin Format, [Kontaktstufe], Frist, wer
         * weitergegeben wird (0 oder 1 und Konto) und der Kontaktcode (0 oder 1 und Text). Offene eigene Fragen:
         * `weitergabe/<kennung>`, darin das Konto, das die Karte bekommen soll.
         */
        const val KONTAKT = "kontakt/"
        const val WEITERGABE = "weitergabe/"
        private const val KONTAKTCODE_MAX = 1024

        /**
         * Bearbeitete Abstimmungen (seit dem Paket „Abstimmung bearbeiten“): `ersetzt/<konto>/<alt>/<richtung>/<konto
         * oder leer>`, darin die Kennung der neuen und die Zeit laut Absender. `ersetztneu/<konto>/<neu>/<richtung>/<konto
         * oder leer>` nennt die alte.
         */
        const val ERSETZT = "ersetzt/"
        const val ERSETZT_NEU = "ersetztneu/"

        /** So viele Ersetzen merkt sich ein Gespräch höchstens, bevor eine der beiden Abstimmungen da ist. */
        private const val ERSETZT_WARTEN = 32

        /** Höchstens so viele Menschen reagieren auf eine Nachricht (mehr als eine Gruppe Mitglieder hat). */
        const val REAKTIONEN_MAX = Inhalt.MAX_MITGLIEDER + 14

        /** Haken je Mitglied: `ghaken/<gruppe>/<kennung>/<konto>`, ein Byte [Zustand.zahl] (seit M8b). */
        const val HAKEN = "ghaken/"

        /** Bereiche, deren Schlüssel `<bereich><konto>/<kennung>[/…]` heißen (die Kennung einer Nachricht an zweiter Stelle). */
        private val KENNUNGSBEREICHE = listOf(BEARBEITET, REAKTION, ABSTIMMUNG, STIMME, ZITAT, KONTAKT, GELOESCHT, VORSCHAU)

        fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }
}
