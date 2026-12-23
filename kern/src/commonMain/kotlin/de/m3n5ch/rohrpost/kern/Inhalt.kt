package de.m3n5ch.rohrpost.kern

import java.security.SecureRandom

/** Kennung einer Nachricht: 16 Zufallsbytes, vergeben vom sendenden Gerät. Nicht geheim. */
class Nachrichtenkennung(bytes: ByteArray) {
    private val wert = bytes.copyOf()

    init {
        require(wert.size == LAENGE) { "Kennung muss 16 Bytes haben" }
    }

    val bytes: ByteArray get() = wert.copyOf()

    override fun equals(other: Any?): Boolean = other is Nachrichtenkennung && other.wert.contentEquals(wert)
    override fun hashCode(): Int = wert.contentHashCode()
    override fun toString(): String = wert.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    companion object {
        internal const val LAENGE = 16
        private val zufall = SecureRandom()

        fun neu(): Nachrichtenkennung = Nachrichtenkennung(ByteArray(LAENGE).also { zufall.nextBytes(it) })
    }
}

/**
 * Was eine [Inhalt.Bestaetigung] bestätigt. [ANGEHOERT] (seit dem Paket „Angehört“, Wunsch des Eigentümers vom
 * 08.12.2026): Eine Sprachnachricht wurde abgespielt. Die Zahlen gehen über das Netz und ändern sich nie.
 */
enum class Bestaetigungsart(internal val zahl: Int) { ANGEKOMMEN(1), GELESEN(2), ANGEHOERT(3) }

/**
 * Worauf eine Nachricht antwortet (Paket „Antworten“, Wunsch des Eigentümers vom 12.12.2026): die Kennung der
 * Nachricht [ziel] im selben Gespräch, wer sie geschrieben hat ([von], Konto, auch das eigene), was sie ist ([art])
 * und eine kurze [vorschau] (Text, Beschriftung oder Dateiname, eine Zeile, höchstens [MAX_VORSCHAU] Bytes). Die
 * Vorschau geht mit, damit die Antwort auch dann verständlich bleibt, wenn das Original auf einem Handy nicht (mehr)
 * da ist. Liegt das Original da, zeigt die App es selbst. `toString()` zeigt weder Vorschau noch Konto (Regel 4).
 */
class Zitat(val ziel: Nachrichtenkennung, val von: String, val art: Zitatart, val vorschau: String) {
    init {
        require(Geraeteadresse.istKonto(von)) { "Absender ist keine Kontokennung" }
        require(vorschau.encodeToByteArray().size <= MAX_VORSCHAU) { "Vorschau zu lang" }
        require(vorschau.none { it.isISOControl() }) { "Vorschau mit Steuerzeichen" }
    }

    internal fun schreiben(schreiber: Schreiber) {
        schreiber.roh(ziel.bytes).text(von).byte(art.zahl).text(vorschau)
    }

    override fun toString(): String = "Zitat($art)"

    companion object {
        /** Längste Vorschau in Bytes (UTF-8): genug für eine Zeile auch bei kleiner Schrift. */
        const val MAX_VORSCHAU = 200

        /** Das Zitat für eine Antwort auf [n]: wer sie schrieb ([ich] bei eigenen), was sie ist und eine Zeile davon. */
        internal fun aus(n: Nachricht, ich: String): Zitat {
            val von = if (n.richtung == Richtung.AUS) ich else n.von ?: n.gespraech
            val anhang = n.anhang
            if (n.art == Nachrichtenart.TEXT || anhang == null) return Zitat(n.kennung, von, Zitatart.TEXT, vorschau(n.text))
            val (art, vorschau) = when {
                n.sprache -> Zitatart.SPRACHE to n.text
                // Seit dem Paket „Videonotizen“: Video ohne Dateinamen.
                anhang.name == null && anhang.art.startsWith("video/") -> Zitatart.VIDEO to n.text
                anhang.name == null && anhang.art.startsWith("image/") -> Zitatart.FOTO to n.text
                else -> Zitatart.DATEI to (anhang.name ?: n.text)
            }
            return Zitat(n.kennung, von, art, vorschau(vorschau))
        }

        /** Macht aus [text] eine Vorschau: Zeilenumbrüche und Steuerzeichen als Leerzeichen, gekürzt an einer Zeichengrenze. */
        fun vorschau(text: String?): String {
            val zeile = (text ?: "").map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().replace(Regex(" {2,}"), " ")
            if (zeile.encodeToByteArray().size <= MAX_VORSCHAU) return zeile
            var ende = 0
            var bytes = 0
            while (ende < zeile.length) {
                val c = zeile.codePointAt(ende)
                val laenge = String(Character.toChars(c)).encodeToByteArray().size
                if (bytes + laenge > MAX_VORSCHAU - 3) break
                bytes += laenge
                ende += Character.charCount(c)
            }
            return zeile.substring(0, ende) + "…"
        }

        internal fun lesen(leser: Leser): Zitat {
            val ziel = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
            val von = leser.text(36)
            val zahl = leser.byte()
            // Nachsichtig, der Zusatz ist Steuerung (Typ 64): Eine Art aus einer neueren Fassung zeigt sich als Text,
            // Steuerzeichen werden Leerzeichen. So wird eine Antwort nie „unlesbar“.
            val art = Zitatart.entries.firstOrNull { it.zahl == zahl } ?: Zitatart.TEXT
            return Zitat(ziel, von, art, vorschau(leser.text(MAX_VORSCHAU)))
        }
    }
}

/**
 * Seit dem Paket „Link-Vorschau“ (Freigabe des Eigentümers vom 17.12.2026, Variante A): Titel, Zeile und kleines Bild
 * einer verlinkten Seite. Das Handy des Absenders holt sie, der Empfänger lädt nichts. [bild] ist ein JPEG, höchstens
 * [MAX_BILD] Bytes, oder `null`. `toString()` zeigt weder Adresse noch Titel (Regel 4).
 */
class Linkvorschau(val url: String, val titel: String, val beschreibung: String, val bild: ByteArray?) {
    init {
        require(url.startsWith("https://") && url.encodeToByteArray().size <= MAX_URL) { "Adresse ungültig" }
        require(url.none { it.isISOControl() || it == ' ' }) { "Adresse mit Steuerzeichen" }
        require(titel.encodeToByteArray().size <= MAX_TITEL && titel.none { unsichtbar(it) }) { "Titel ungültig" }
        require(beschreibung.encodeToByteArray().size <= MAX_BESCHREIBUNG && beschreibung.none { unsichtbar(it) }) { "Zeile ungültig" }
        require(titel.isNotBlank() || bild != null) { "Leere Vorschau" }
        require(bild == null || bild.size in 1..MAX_BILD) { "Bild zu groß" }
    }

    internal fun schreiben(schreiber: Schreiber) {
        schreiber.text(url).text(titel).text(beschreibung).folge(bild ?: ByteArray(0))
    }

    override fun equals(other: Any?): Boolean =
        other is Linkvorschau && url == other.url && titel == other.titel && beschreibung == other.beschreibung && bild.contentEquals(other.bild)

    override fun hashCode(): Int = url.hashCode()
    override fun toString(): String = "Linkvorschau"

    companion object {
        const val MAX_URL = 2048
        const val MAX_TITEL = 256
        const val MAX_BESCHREIBUNG = 512
        const val MAX_BILD = 100 * 1024

        /** Steuer- und Formatzeichen (etwa die Umkehr der Schreibrichtung), die eine Zeile verdrehen können. */
        private fun unsichtbar(c: Char) = c.isISOControl() || Character.getType(c) == Character.FORMAT.toInt()

        /** Macht aus [text] eine Zeile ohne Steuerzeichen, gekürzt auf höchstens [bytes] Bytes (an einer Zeichengrenze). */
        fun zeile(text: String, bytes: Int): String {
            val z = text.filter { Character.getType(it) != Character.FORMAT.toInt() }.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().replace(Regex(" {2,}"), " ")
            if (z.encodeToByteArray().size <= bytes) return z
            var ende = 0
            var summe = 0
            while (ende < z.length) {
                val c = z.codePointAt(ende)
                val laenge = String(Character.toChars(c)).encodeToByteArray().size
                if (summe + laenge > bytes - 3) break
                summe += laenge
                ende += Character.charCount(c)
            }
            return z.substring(0, ende) + "…"
        }

        internal fun lesen(leser: Leser): Linkvorschau {
            val url = leser.text(MAX_URL)
            val titel = leser.text(MAX_TITEL)
            val beschreibung = leser.text(MAX_BESCHREIBUNG)
            val bild = leser.folge(MAX_BILD).takeIf { it.isNotEmpty() }
            return try {
                Linkvorschau(url, titel, beschreibung, bild)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        }
    }
}

/** Was die Nachricht ist, auf die ein [Zitat] antwortet. Die Zahlen gehen über das Netz und ändern sich nie. */
enum class Zitatart(internal val zahl: Int) { TEXT(1), FOTO(2), SPRACHE(3), DATEI(4), VIDEO(5) }

/**
 * Was in einer verschlüsselten Nachricht steckt. Das Format ist eigenes von Rohrpost (Version 1), libsignal
 * verschlüsselt nur Bytes. [kopieFuer] ist gesetzt, wenn ein Gerät eine eigene gesendete Nachricht an die
 * anderen Geräte des eigenen Kontos weitergibt, und nennt das Konto des Gesprächs. Das nimmt [Geraet] nur
 * von Geräten des eigenen Kontos an.
 *
 * `toString()` zeigt nie Text oder Schlüssel (AGENTS.md, Regel 4).
 */
sealed class Inhalt(val kennung: Nachrichtenkennung, val zeit: Long, val kopieFuer: String?, val gruppe: String? = null) {
    init {
        require(kopieFuer == null || Geraeteadresse.istKonto(kopieFuer)) { "Gespräch ist keine Kontokennung" }
        require(gruppe == null || Geraeteadresse.istKonto(gruppe)) { "Gruppe ist keine Kennung" }
        // Die Kopie einer Gruppennachricht an eigene Geräte nennt die Gruppe als Gespräch.
        require(gruppe == null || kopieFuer == null || kopieFuer == gruppe) { "Kopie nennt eine andere Gruppe" }
    }

    class Text(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val text: String,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(text.encodeToByteArray().size <= MAX_TEXT) { "Text zu lang" }
        }
    }

    class Anhang(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val verweis: Anhangsverweis,
        val text: String? = null,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(text == null || text.encodeToByteArray().size <= MAX_TEXT) { "Text zu lang" }
        }
    }

    class Bestaetigung(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val art: Bestaetigungsart,
        val nachrichten: List<Nachrichtenkennung>,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(nachrichten.size in 1..MAX_BESTAETIGUNGEN) { "Anzahl der bestätigten Nachrichten ungültig" }
        }
    }

    /**
     * Seit M5: Das neue Konto stellt sich dem vor, der es eingeladen hat, gleich nach dem Einrichten. [name]
     * ist der Name, den der Mensch sich gibt (höchstens [MAX_NAME] Bytes, darf leer sein). [einladung] sind die
     * 32 Bytes des Belegs aus dem QR-Code der Einladung ([Einladungscode.beleg], bis zum Paket „Schlüssel
     * prüfen“ die Einladung selbst), daran erkennt die App des Einladenden, welche es war, nimmt den Namen, den
     * sie selbst dafür vergeben hat, und gilt den Schlüssel des Absenders als geprüft.
     *
     * Seit M8a trägt sie den [profil]schlüssel des Absenders (32 Bytes, `ProfileKey` aus libsignal), aus dem der
     * Empfänger den Zugangsschlüssel für Sealed Sender ableitet, und geht auch an Kontakte, die man per
     * [Kontaktcode] hinzugefügt hat. Wer eine Vorstellung ohne [antwort] bekommt, legt das Gespräch an und stellt
     * sich mit `antwort = true` zurück vor, so haben beide einander in der Liste und kennen den Schlüssel des anderen.
     */
    class Vorstellung(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val name: String,
        einladung: ByteArray?,
        profil: ByteArray? = null,
        val antwort: Boolean = false,
    ) : Inhalt(kennung, zeit, null) {
        private val einladungBytes = einladung?.copyOf()
        val einladung: ByteArray? get() = einladungBytes?.copyOf()
        private val profilBytes = profil?.copyOf()
        val profil: ByteArray? get() = profilBytes?.copyOf()

        init {
            require(name.encodeToByteArray().size <= MAX_NAME) { "Name zu lang" }
            require(einladungBytes == null || einladungBytes.size == Einladungscode.EINLADUNG) { "Einladung muss 32 Bytes haben" }
            require(profilBytes == null || profilBytes.size == PROFIL) { "Profilschlüssel muss 32 Bytes haben" }
        }
    }

    /**
     * Seit M8b: der Stand einer Gruppe, nur von ihrem [ersteller] (Entscheidung des Eigentümers vom 07.12.2026),
     * an alle Mitglieder (auch an die gerade entfernten, damit sie es wissen) und die eigenen Geräte. [fassung]
     * steigt mit jeder Änderung, ältere Stände gelten nicht. [mitglieder] nennt alle Mitglieder samt Ersteller,
     * mit dem Namen, den der Ersteller für sie hat, und ihren Schlüsseln, damit die Mitglieder einander kennen und
     * sich versiegelt schreiben können (Kontakte über Gruppen).
     *
     * Seit dem Paket „Gruppen verwalten“ (Wunsch des Eigentümers vom 12.12.2026): [verwalter] dürfen den Stand
     * ändern, voreingestellt nur der Ersteller. Nur dann geht der Stand als Typ 5 wie bisher hinaus (ältere
     * App-Fassungen lesen ihn), sonst als Typ 12 mit der Liste der Verwalter dahinter.
     */
    class Gruppenstand(
        kennung: Nachrichtenkennung,
        zeit: Long,
        gruppe: String,
        val fassung: Long,
        val name: String,
        val ersteller: String,
        val mitglieder: List<Gruppenmitglied>,
        val verwalter: List<String> = listOf(ersteller),
    ) : Inhalt(kennung, zeit, null, gruppe) {
        init {
            require(fassung >= 1) { "Fassung ungültig" }
            require(name.encodeToByteArray().size <= MAX_NAME) { "Name zu lang" }
            require(Geraeteadresse.istKonto(ersteller)) { "Ersteller ist keine Kontokennung" }
            require(mitglieder.size in 2..MAX_MITGLIEDER) { "Anzahl der Mitglieder ungültig" }
            require(mitglieder.map { it.konto }.distinct().size == mitglieder.size) { "Mitglied doppelt" }
            require(verwalter.isNotEmpty() && verwalter.distinct().size == verwalter.size) { "Verwalter ungültig" }
            require(verwalter.all { v -> mitglieder.any { it.konto == v } }) { "Verwalter ist kein Mitglied" }
        }

        /** Nur der Ersteller verwaltet: das alte Format (Typ 5). */
        internal val nurErsteller: Boolean get() = verwalter == listOf(ersteller)
    }

    /**
     * Seit M8b: der eigene Sender Key eines Geräts für eine Gruppe (`SenderKeyDistributionMessage` aus libsignal),
     * geht über die Sitzung zu zweit an jedes Gerät jedes Mitglieds. Danach kann es die Gruppennachrichten dieses
     * Geräts entschlüsseln.
     */
    class Senderschluessel(
        kennung: Nachrichtenkennung,
        zeit: Long,
        gruppe: String,
        verteilung: ByteArray,
    ) : Inhalt(kennung, zeit, null, gruppe) {
        private val verteilungBytes = verteilung.copyOf()
        val verteilung: ByteArray get() = verteilungBytes.copyOf()

        init {
            require(verteilungBytes.size in 1..MAX_VERTEILUNG) { "Sender Key ungültig" }
        }
    }

    /** Seit M8b: Der Absender tritt aus der Gruppe aus. Geht an alle Mitglieder und die eigenen Geräte. */
    class Austritt(kennung: Nachrichtenkennung, zeit: Long, gruppe: String) : Inhalt(kennung, zeit, null, gruppe)

    /**
     * Seit M8b: Eine Gruppennachricht des Empfängers ließ sich nicht entschlüsseln, weil sein Sender Key fehlte
     * (etwa nach einer Wiederherstellung). Der Empfänger verteilt dann seine Sender Keys an dieses Konto neu.
     */
    class SchluesselAnfordern(kennung: Nachrichtenkennung, zeit: Long) : Inhalt(kennung, zeit, null)

    /**
     * Seit M9a: ein Anrufsignal von RingRTC ([Anrufsignal]), nur zu zweit, nie an eigene Geräte und nie in einer
     * Gruppe. Es steht nicht im Verlauf und verfällt beim Empfänger nach [Brieftraeger.ANRUF_MS].
     */
    class Anruf(kennung: Nachrichtenkennung, zeit: Long, val signal: Anrufsignal) : Inhalt(kennung, zeit, null)

    /**
     * Seit dem Paket „Nachrichten bearbeiten“: neuer [text] für die eigene Textnachricht [ziel], wie bei Signal
     * höchstens [Brieftraeger.BEARBEITEN_MS] nach ihr. Geht wie Text an das Gespräch (auch Gruppen) und an die eigenen
     * Geräte, aber ohne Bestätigung und ohne Benachrichtigung.
     */
    class Bearbeitung(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: Nachrichtenkennung,
        val text: String,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(text.isNotBlank()) { "Leerer Text" }
            require(text.encodeToByteArray().size <= MAX_TEXT) { "Text zu lang" }
        }
    }

    /**
     * Seit dem Paket „Reaktionen“: Der Absender markiert die Nachricht [ziel] im Gespräch mit [emoji], leer nimmt seine
     * Reaktion wieder weg. Je Mensch gilt nur die neueste Reaktion (nach [zeit] laut Absender). Geht wie eine
     * [Bearbeitung] an das Gespräch (auch Gruppen, dort an alle Mitglieder) und an die eigenen Geräte, ohne Bestätigung
     * und ohne Benachrichtigung.
     */
    class Reaktion(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: Nachrichtenkennung,
        val emoji: String,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(emojiGueltig(emoji)) { "Emoji ungültig" }
        }
    }

    /**
     * Seit dem Paket „Nachrichten löschen“ („Für alle“): Der Absender zieht seine Nachricht [ziel] zurück. Geht wie eine
     * [Bearbeitung] an alle, an die die Nachricht ging, und die eigenen Geräte. Typ 68 ist Steuerung (Regel
     * „Verträglichkeit“): Ältere Fassungen übergehen ihn still und zeigen die Nachricht weiter.
     */
    class Loeschung(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: Nachrichtenkennung,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe)

    /**
     * Seit dem Paket „Abstimmungen“ (Wunsch des Eigentümers vom 12.12.2026): eine Frage mit [antworten] (2 bis
     * [MAX_ANTWORTEN]), bei [mehrere] darf jeder mehr als eine wählen. Geht wie Text (zeigt sich im Verlauf, mit
     * Bestätigung, Haken und Benachrichtigung).
     */
    class Abstimmung(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val frage: String,
        val antworten: List<String>,
        val mehrere: Boolean,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(abstimmungGueltig(frage, antworten)) { "Abstimmung ungültig" }
        }
    }

    /**
     * Seit dem Paket „Abstimmungen“: die Stimme des Absenders zur [Abstimmung] [ziel], [auswahl] sind die Nummern der
     * Antworten (ab 0, aufsteigend), leer nimmt sie zurück. Je Mensch gilt nur die neueste (nach [zeit] laut
     * Absender). Geht wie eine [Reaktion] an das Gespräch (in Gruppen an alle Mitglieder) und die eigenen Geräte.
     */
    class Stimme(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: Nachrichtenkennung,
        val auswahl: List<Int>,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(auswahlGueltig(auswahl)) { "Auswahl ungültig" }
        }
    }

    /**
     * Seit dem Paket „Abstimmungen“: Wer die [Abstimmung] [ziel] gestellt hat, beendet sie, danach zählt keine neue
     * Stimme mehr. Geht wie eine [Bearbeitung] an alle, an die die Abstimmung ging, und die eigenen Geräte.
     */
    class AbstimmungBeenden(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: Nachrichtenkennung,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe)

    /**
     * Seit dem Paket „Abstimmung bearbeiten“ (Wunsch des Eigentümers vom 13.12.2026, Variante B): Die [Abstimmung]
     * [neu] (gleich davor gesendet, mit neuer Kennung) ersetzt die eigene Abstimmung [alt]. Die alte verschwindet,
     * die neue zeigt „Bearbeitet am …“, alle stimmen neu ab. Typ 66 ist Steuerung (Regel „Verträglichkeit“): Ältere
     * Fassungen übergehen ihn still und sehen die neue Abstimmung als neue Nachricht, die alte endet mit dem
     * [AbstimmungBeenden], das mitgeht. Gilt nur, wenn alte und neue vom selben Absender sind. Geht an dieselben
     * Empfänger wie die neue Abstimmung und die eigenen Geräte, darf auch vor ihr ankommen.
     */
    class AbstimmungErsetzt(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val neu: Nachrichtenkennung,
        val alt: Nachrichtenkennung,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(neu != alt) { "Ersetzt sich selbst" }
        }
    }

    /**
     * Seit dem Paket „Antworten“ (Wahl des Eigentümers vom 12.12.2026: „Text normal, Zitat extra“): Die Nachricht
     * [nachricht] (Text oder Anhang, gleich davor gesendet) antwortet auf [zitat]. Die Nachricht selbst bleibt im
     * alten Format, so kommt sie auch bei älteren App-Fassungen an. Typ 64 ist Steuerung (Regel „Verträglichkeit“),
     * wer ihn nicht kennt, übergeht ihn still. Geht an
     * dieselben Empfänger wie die Nachricht und an die eigenen Geräte, darf auch vor ihr ankommen.
     */
    class Antwort(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val nachricht: Nachrichtenkennung,
        val zitat: Zitat,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe)

    /**
     * Seit dem Paket „Link-Vorschau“: Die Nachricht [nachricht] (Text, gleich davor gesendet) enthält einen Link, das
     * Handy des Absenders hat die Seite abgerufen und schickt [vorschau] mit. Die Nachricht selbst bleibt im alten
     * Format. Typ 69 ist Steuerung (Regel „Verträglichkeit“), wer ihn nicht kennt, übergeht ihn still. Geht an dieselben
     * Empfänger wie die Nachricht und an die eigenen Geräte, darf auch vor ihr ankommen.
     */
    class Vorschau(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val nachricht: Nachrichtenkennung,
        val vorschau: Linkvorschau,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe)

    /**
     * Seit dem Paket „Kontakt teilen“ (Wahl des Eigentümers vom 13.12.2026, Variante A): Der Absender möchte den
     * Empfänger an den Menschen [an] (Name, wie der Absender ihn nennt) weitergeben und fragt vorher. Typ 16 zeigt sich
     * als Nachricht, Fassungen ab 0.28 zeigen „Bitte Rohrpost aktualisieren“. Nur zu zweit, nie in Gruppen. Die
     * Antwort ist eine [Kontaktfreigabe] mit derselben [kennung].
     */
    class Kontaktfrage(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val an: String,
        kopieFuer: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer) {
        init {
            require(an.encodeToByteArray().size <= MAX_NAME) { "Name zu lang" }
        }
    }

    /**
     * Seit dem Paket „Kontakt teilen“: die Antwort auf die [Kontaktfrage] [ziel]. Bei Ja steht der eigene [code] darin,
     * den der Fragende als [Kontaktkarte] weiterreicht, bei Nein ist er `null`. Typ 65 ist Steuerung, ältere Fassungen
     * übergehen sie still. Geht an den Fragenden und als Kopie an die eigenen Geräte.
     */
    class Kontaktfreigabe(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: Nachrichtenkennung,
        val code: Kontaktcode?,
        kopieFuer: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer) {
        val ja: Boolean get() = code != null
    }

    /**
     * Seit dem Paket „Gruppeneinladung“ (Wahl des Eigentümers vom 17.12.2026, Variante B): Ein Verwalter lädt den
     * Empfänger in die Gruppe [ziel] (Kennung) namens [name] ein, [mitglieder] sind die Namen derer, die schon dabei
     * sind. Der Empfänger tritt erst mit Ja bei ([Einladungsantwort]). Typ 18 zeigt sich als Nachricht, Fassungen ab
     * 0.28 zeigen „Bitte Rohrpost aktualisieren“. Nur zu zweit, nie in Gruppen.
     */
    class Gruppeneinladung(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: String,
        val name: String,
        val mitglieder: List<String>,
        kopieFuer: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer) {
        init {
            require(ziel.length == 36 && name.encodeToByteArray().size <= MAX_NAME) { "Einladung ungültig" }
            require(mitglieder.size <= MAX_MITGLIEDER && mitglieder.all { it.encodeToByteArray().size <= MAX_NAME }) { "Einladung ungültig" }
        }
    }

    /**
     * Seit dem Paket „Gruppeneinladung“: die Antwort auf die [Gruppeneinladung] [ziel]. Typ 67 ist Steuerung, ältere
     * Fassungen übergehen sie still. Geht an den Einladenden und als Kopie an die eigenen Geräte.
     */
    class Einladungsantwort(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val ziel: Nachrichtenkennung,
        val ja: Boolean,
        kopieFuer: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer)

    /**
     * Seit dem Paket „Kontakt teilen“: ein Mensch, der zugestimmt hat, weitergegeben zu werden, mit seinem eigenen
     * [code]. Der Empfänger fügt ihn mit einem Tipp hinzu, wie über einen Link (Schlüssel ungeprüft). Typ 17 zeigt
     * sich als Nachricht. Nur zu zweit.
     */
    class Kontaktkarte(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val code: Kontaktcode,
        kopieFuer: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer)

    /**
     * Seit dem Paket „Chats auf dem PC“ (Typ 70, Steuerung): Das Handy übergibt seinen Verlauf und seine Kontakte an
     * den gekoppelten PC. Der Inhalt liegt als verschlüsselter Anhang beim Server ([verweis], Format in
     * [Verlaufsuebergabe]), hier steht nur der Verweis. Geht nur an eigene Geräte, nie in eine Gruppe.
     */
    class Verlaufsuebergabe(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val verweis: Anhangsverweis,
    ) : Inhalt(kennung, zeit, null, null)

    /**
     * Seit dem Paket „Personen am PC“ (Typ 71, Steuerung): Das Handy sagt den gekoppelten PCs, unter welchem [name]
     * sich das Konto anderen zeigt. Der PC kennt sonst nur seinen Rechnernamen, und der stünde in seinem Kontaktcode.
     * Der Profilschlüssel des Kontos ([profil]) geht mit, damit Name und Schlüssel im Code immer zusammenpassen, auch
     * wenn die Übergabe des Verlaufs scheiterte. Geht nur an eigene Geräte, nie in eine Gruppe.
     */
    class Kontoname(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val name: String,
        profil: ByteArray,
    ) : Inhalt(kennung, zeit, null, null) {
        private val profilBytes = profil.copyOf()
        val profil: ByteArray get() = profilBytes.copyOf()

        init {
            require(name.isNotBlank() && name.encodeToByteArray().size <= MAX_NAME) { "Name ungültig" }
            require(profilBytes.size == PROFIL) { "Profilschlüssel muss 32 Bytes haben" }
        }
    }

    /**
     * Seit dem Paket „Stand am PC“ (Typ 73, Steuerung): Ein eigenes Gerät hat [wen] gefragt, ob es ihn an [an] weitergeben
     * darf ([Kontaktfrage] mit derselben [kennung]). Jedes eigene Gerät kann damit die Antwort annehmen und die
     * [Kontaktkarte] schicken, auch wenn das fragende aus ist. [name] heißt [wen] auf dem fragenden Gerät. Geht nur an
     * eigene Geräte, nie in eine Gruppe.
     */
    class Kontaktweitergabe(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val an: String,
        val wen: String,
        val name: String,
    ) : Inhalt(kennung, zeit, null, null) {
        init {
            require(Geraeteadresse.istKonto(an) && Geraeteadresse.istKonto(wen)) { "Kein Konto" }
            require(name.encodeToByteArray().size <= MAX_NAME) { "Name zu lang" }
        }
    }

    /**
     * Seit dem Paket „Stand am PC“ (Typ 74, Steuerung): bei wem die eigene Gruppennachricht [nachricht] hinausging (`true`)
     * und bei wem nie (`false`). Geht nur an eigene Geräte und nur, wenn es von allen Mitgliedern abweicht: Sonst zeigten
     * sie jemanden als „unterwegs“, der die Nachricht nie bekommt.
     */
    class Zustellstand(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val nachricht: Nachrichtenkennung,
        val mitglieder: Map<String, Boolean>,
        gruppe: String,
        kopieFuer: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        init {
            require(mitglieder.size in 1..MAX_MITGLIEDER && mitglieder.keys.all { Geraeteadresse.istKonto(it) }) { "Mitglieder ungültig" }
        }
    }

    /**
     * Seit dem Paket „Personen am PC“ (Typ 72, Steuerung): Ein PC ohne [Kontoname] bittet das Handy darum. So kommt der
     * Name auch dann gleich, wenn das Handy ihn schon an eine ältere PC-Fassung geschickt hat, die ihn überging.
     */
    class KontonameAnfordern(kennung: Nachrichtenkennung, zeit: Long) : Inhalt(kennung, zeit, null, null)

    /**
     * Seit dem Paket „Abgemeldeter PC löscht sich“ (Typ 75, Steuerung): Das Handy hat diesen PC abgemeldet, er soll alles
     * löschen, was er hält. Gilt nur, wenn er über [Brieftraeger.loeschauftragHolen] kommt, nie als gewöhnliche Nachricht.
     */
    class Geraeteloeschung(kennung: Nachrichtenkennung, zeit: Long) : Inhalt(kennung, zeit, null, null)

    /**
     * Seit dem Paket „Verträglichkeit“ (Wunsch des Eigentümers vom 12.12.2026): ein Inhalt, den diese App-Fassung
     * nicht kennt, weil er von einer neueren kommt (unbekannte Version oder unbekannter Typ). Er geht nie hinaus,
     * [zuBytes] gibt nur die angekommenen Bytes zurück (zum Zurücklegen). [sichtbar]: Er zeigte sich beim Absender
     * als Nachricht (Typ 16 bis 63 oder unbekannte Version), dann erscheint hier „Bitte Rohrpost aktualisieren“.
     * Typ 0 und 64 bis 255 sind Steuerung (wie Stimme oder Bestätigung) und bleiben still. Bei unbekannter Version
     * (3 bis [VERSION_HOECHSTENS]) ist der Kopf nicht lesbar: Kennung aus SHA-256 der Bytes (dasselbe zweimal
     * geschickt erscheint einmal), [zeit] 0, ohne Gruppe.
     */
    class Unbekannt internal constructor(
        kennung: Nachrichtenkennung,
        zeit: Long,
        val sichtbar: Boolean,
        private val roh: ByteArray,
        kopieFuer: String? = null,
        gruppe: String? = null,
    ) : Inhalt(kennung, zeit, kopieFuer, gruppe) {
        internal val bytes: ByteArray get() = roh.copyOf()
    }

    fun zuBytes(): ByteArray {
        if (this is Unbekannt) return bytes
        // Version 2 (seit M8b) nur mit Gruppe, ohne bleibt es Version 1 wie bisher.
        val schreiber = Schreiber().byte(if (gruppe == null) VERSION else VERSION_GRUPPE)
        schreiber.byte(
            when (this) {
                is Text -> TYP_TEXT
                is Anhang -> if (verweis.groesse > Anhangsverschluesselung.MAX_GROESSE_ALT) TYP_GROSSER_ANHANG else TYP_ANHANG
                is Bestaetigung -> TYP_BESTAETIGUNG
                is Vorstellung -> TYP_VORSTELLUNG
                is Gruppenstand -> if (nurErsteller) TYP_GRUPPENSTAND else TYP_GRUPPENSTAND_VERWALTER
                is Senderschluessel -> TYP_SENDERSCHLUESSEL
                is Austritt -> TYP_AUSTRITT
                is SchluesselAnfordern -> TYP_SCHLUESSEL_ANFORDERN
                is Anruf -> TYP_ANRUF
                is Bearbeitung -> TYP_BEARBEITUNG
                is Reaktion -> TYP_REAKTION
                is Loeschung -> TYP_LOESCHUNG
                is Abstimmung -> TYP_ABSTIMMUNG
                is Stimme -> TYP_STIMME
                is AbstimmungBeenden -> TYP_ABSTIMMUNG_BEENDEN
                is Antwort -> TYP_ANTWORT
                is Vorschau -> TYP_VORSCHAU
                is Kontaktfrage -> TYP_KONTAKTFRAGE
                is Kontaktkarte -> TYP_KONTAKTKARTE
                is Kontaktfreigabe -> TYP_KONTAKTFREIGABE
                is AbstimmungErsetzt -> TYP_ABSTIMMUNG_ERSETZT
                is Gruppeneinladung -> TYP_GRUPPENEINLADUNG
                is Einladungsantwort -> TYP_EINLADUNGSANTWORT
                is Verlaufsuebergabe -> TYP_VERLAUFSUEBERGABE
                is Kontoname -> TYP_KONTONAME
                is KontonameAnfordern -> TYP_KONTONAME_ANFORDERN
                is Geraeteloeschung -> TYP_GERAETELOESCHUNG
                is Kontaktweitergabe -> TYP_KONTAKTWEITERGABE
                is Zustellstand -> TYP_ZUSTELLSTAND
                is Unbekannt -> error("geht nicht hinaus")
            },
        )
        schreiber.roh(kennung.bytes).lang(zeit)
        if (kopieFuer == null) schreiber.byte(0) else schreiber.byte(1).text(kopieFuer)
        gruppe?.let { schreiber.text(it) }
        when (this) {
            is Text -> schreiber.text(text)
            is Anhang -> {
                verweis.schreiben(schreiber)
                if (text == null) schreiber.byte(0) else schreiber.byte(1).text(text)
            }
            is Bestaetigung -> {
                schreiber.byte(art.zahl).zahl(nachrichten.size)
                nachrichten.forEach { schreiber.roh(it.bytes) }
            }
            is Vorstellung -> {
                schreiber.text(name)
                val einladung = einladung
                if (einladung == null) schreiber.byte(0) else schreiber.byte(1).roh(einladung)
                profilSchreiben(schreiber, profil)
                schreiber.byte(if (antwort) 1 else 0)
            }
            is Gruppenstand -> {
                schreiber.lang(fassung).text(name).text(ersteller).zahl(mitglieder.size)
                for (m in mitglieder) {
                    schreiber.text(m.konto).text(m.name)
                    val identitaet = m.identitaet
                    if (identitaet == null) schreiber.byte(0) else schreiber.byte(1).roh(identitaet)
                    profilSchreiben(schreiber, m.profil)
                }
                if (!nurErsteller) {
                    schreiber.zahl(verwalter.size)
                    verwalter.forEach { schreiber.text(it) }
                }
            }
            is Senderschluessel -> schreiber.folge(verteilung)
            is Austritt, is SchluesselAnfordern -> Unit
            is Anruf -> signal.schreiben(schreiber)
            is Bearbeitung -> schreiber.roh(ziel.bytes).text(text)
            is Reaktion -> schreiber.roh(ziel.bytes).text(emoji)
            is Loeschung -> schreiber.roh(ziel.bytes)
            is Abstimmung -> {
                schreiber.text(frage).byte(if (mehrere) 1 else 0).zahl(antworten.size)
                antworten.forEach { schreiber.text(it) }
            }
            is Stimme -> {
                schreiber.roh(ziel.bytes).zahl(auswahl.size)
                auswahl.forEach { schreiber.byte(it) }
            }
            is AbstimmungBeenden -> schreiber.roh(ziel.bytes)
            is AbstimmungErsetzt -> schreiber.roh(neu.bytes).roh(alt.bytes)
            is Antwort -> {
                schreiber.roh(nachricht.bytes)
                zitat.schreiben(schreiber)
            }
            is Vorschau -> {
                schreiber.roh(nachricht.bytes)
                vorschau.schreiben(schreiber)
            }
            is Gruppeneinladung -> {
                schreiber.text(ziel).text(name).zahl(mitglieder.size)
                mitglieder.forEach { schreiber.text(it) }
            }
            is Einladungsantwort -> schreiber.roh(ziel.bytes).byte(if (ja) 1 else 0)
            is Kontaktfrage -> schreiber.text(an)
            is Kontaktkarte -> schreiber.text(code.zuText())
            is Kontaktfreigabe -> {
                schreiber.roh(ziel.bytes)
                val c = code
                if (c == null) schreiber.byte(0) else schreiber.byte(1).text(c.zuText())
            }
            is Verlaufsuebergabe -> verweis.schreiben(schreiber)
            is Kontoname -> schreiber.text(name).roh(profil)
            is KontonameAnfordern, is Geraeteloeschung -> Unit
            is Kontaktweitergabe -> schreiber.text(an).text(wen).text(name)
            is Zustellstand -> {
                schreiber.roh(nachricht.bytes).zahl(mitglieder.size)
                for ((konto, erreicht) in mitglieder.entries.sortedBy { it.key }) schreiber.text(konto).byte(if (erreicht) 1 else 0)
            }
            is Unbekannt -> Unit
        }
        return schreiber.fertig()
    }

    private fun profilSchreiben(schreiber: Schreiber, profil: ByteArray?) {
        if (profil == null) schreiber.byte(0) else schreiber.byte(1).roh(profil)
    }

    override fun toString(): String = "Inhalt.${this::class.simpleName}($kennung)"

    companion object {
        /** Längere Texte gehen als Anhang (wie bei Signal). */
        const val MAX_TEXT = 64 * 1024
        const val MAX_BESTAETIGUNGEN = 1000
        const val MAX_NAME = 64

        /** Höchstens so viele Mitglieder samt Ersteller hat eine Gruppe (seit M8b). */
        const val MAX_MITGLIEDER = 50
        internal const val MAX_VERTEILUNG = 1024
        private const val VERSION = 1
        private const val VERSION_GRUPPE = 2
        private const val TYP_TEXT = 1
        private const val TYP_ANHANG = 2
        private const val TYP_BESTAETIGUNG = 3
        private const val TYP_VORSTELLUNG = 4
        private const val TYP_GRUPPENSTAND = 5
        private const val TYP_SENDERSCHLUESSEL = 6
        private const val TYP_AUSTRITT = 7
        private const val TYP_SCHLUESSEL_ANFORDERN = 8
        private const val TYP_ANRUF = 9
        private const val TYP_BEARBEITUNG = 10
        private const val TYP_REAKTION = 11
        private const val TYP_GRUPPENSTAND_VERWALTER = 12
        private const val TYP_ABSTIMMUNG = 13
        private const val TYP_STIMME = 14
        private const val TYP_ABSTIMMUNG_BEENDEN = 15
        private const val TYP_KONTAKTFRAGE = 16
        private const val TYP_KONTAKTKARTE = 17
        private const val TYP_GRUPPENEINLADUNG = 18

        /**
         * Anhang über [Anhangsverschluesselung.MAX_GROESSE_ALT] (seit „Große Videos“), gleiche Bytes wie [TYP_ANHANG]. Eigener
         * Typ, damit Fassungen ab 0.28 „Bitte Rohrpost aktualisieren“ zeigen, statt dass ihre Prüfung der Größe die
         * Nachricht verwirft.
         */
        private const val TYP_GROSSER_ANHANG = 19
        private const val TYP_ANTWORT = 64
        private const val TYP_KONTAKTFREIGABE = 65

        /** Längster Kontaktcode als Text in [Kontaktkarte] und [Kontaktfreigabe] (Paket „Kontakt teilen“). */
        private const val MAX_KONTAKTCODE = 1024
        private const val TYP_ABSTIMMUNG_ERSETZT = 66
        private const val TYP_EINLADUNGSANTWORT = 67
        private const val TYP_LOESCHUNG = 68
        private const val TYP_VORSCHAU = 69

        /** Steuerung (64 bis 255): ältere Fassungen übergehen sie still. Verlauf vom Handy an den PC. */
        private const val TYP_VERLAUFSUEBERGABE = 70
        private const val TYP_KONTONAME = 71
        private const val TYP_KONTONAME_ANFORDERN = 72
        private const val TYP_KONTAKTWEITERGABE = 73
        private const val TYP_ZUSTELLSTAND = 74
        private const val TYP_GERAETELOESCHUNG = 75

        /**
         * Neue Typen (Regel „Verträglichkeit“ in AGENTS.md): 16 bis 63 zeigen sich als Nachricht, ältere Fassungen ab
         * 0.28 zeigen dafür „Bitte Rohrpost aktualisieren“. 64 bis 255 sind Steuerung, die ältere still übergehen.
         */
        internal const val TYP_SICHTBAR_BIS = 63

        /** Versionen darüber (und 0) sind kaputt, nicht neuer. Der Kopf soll sich nie ändern (AGENTS.md). */
        private const val VERSION_HOECHSTENS = 15

        /** Typen, deren Stand die App wieder hinausschickt oder ablegt: hier zählt jedes Byte, Neues braucht einen neuen Typ. */
        private val STRENG = setOf(TYP_VORSTELLUNG, TYP_GRUPPENSTAND, TYP_GRUPPENSTAND_VERWALTER, TYP_SENDERSCHLUESSEL, TYP_AUSTRITT, TYP_SCHLUESSEL_ANFORDERN)

        /** Unbekannter Typ [typ]: zeigt er sich beim Absender als Nachricht? */
        internal fun typSichtbar(typ: Int): Boolean = typ in 1..TYP_SICHTBAR_BIS

        /** Eine [Abstimmung] hat 2 bis so viele Antworten (wie bei Signal). */
        const val MAX_ANTWORTEN = 10

        /** Längste Frage und längste Antwort einer [Abstimmung] in Bytes (UTF-8). */
        const val MAX_FRAGE = 1024
        const val MAX_ANTWORT = 256

        /** Frage und Antworten nicht leer und nicht zu lang, 2 bis [MAX_ANTWORTEN] Antworten. */
        fun abstimmungGueltig(frage: String, antworten: List<String>): Boolean =
            frage.isNotBlank() && frage.encodeToByteArray().size <= MAX_FRAGE &&
                antworten.size in 2..MAX_ANTWORTEN &&
                antworten.all { it.isNotBlank() && it.encodeToByteArray().size <= MAX_ANTWORT }

        /** Nummern von Antworten: jede höchstens einmal, aufsteigend, kleiner als [MAX_ANTWORTEN]. */
        fun auswahlGueltig(auswahl: List<Int>): Boolean =
            auswahl.size <= MAX_ANTWORTEN && auswahl.all { it in 0 until MAX_ANTWORTEN } && auswahl.zipWithNext().all { (a, b) -> a < b }

        /** Längstes Emoji einer [Reaktion] in Bytes (UTF-8), reicht auch für Emojis aus mehreren Zeichen (Familie, Hautfarbe). */
        const val MAX_EMOJI = 32

        /**
         * Leer (weggenommen) oder ein kurzes Emoji: keine Leer- und Steuerzeichen, keine Buchstaben, keine
         * Formatzeichen (etwa die Umkehr der Schreibrichtung) außer dem Verbinder U+200D und den Tags von Flaggen,
         * keine Zeichen zum Übereinanderstapeln außer den Varianten U+FE0E und U+FE0F.
         */
        fun emojiGueltig(emoji: String): Boolean {
            if (emoji.encodeToByteArray().size > MAX_EMOJI) return false
            var i = 0
            while (i < emoji.length) {
                val c = emoji.codePointAt(i)
                i += Character.charCount(c)
                if (Character.isWhitespace(c) || Character.isISOControl(c) || Character.isLetter(c)) return false
                when (Character.getType(c).toByte()) {
                    Character.FORMAT -> if (c != 0x200D && c !in 0xE0020..0xE007F) return false
                    Character.NON_SPACING_MARK -> if (c != 0xFE0E && c != 0xFE0F) return false
                    Character.SURROGATE, Character.UNASSIGNED, Character.PRIVATE_USE -> return false
                }
            }
            return true
        }

        /** Profilschlüssel (`ProfileKey` aus libsignal) und Identitätsschlüssel, wie libsignal sie serialisiert. */
        const val PROFIL = 32
        const val IDENTITAET = 33

        private fun profilLesen(leser: Leser): ByteArray? = when (leser.byte()) {
            0 -> null
            1 -> leser.roh(PROFIL)
            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
        }

        fun lesen(bytes: ByteArray): Inhalt {
            val leser = Leser(bytes)
            val version = leser.byte()
            // Seit dem Paket „Verträglichkeit“: Eine neuere Fassung des Formats ist keine kaputte Nachricht. Sie wird
            // als „Bitte aktualisieren“ gezeigt statt verworfen (libsignal hat sie schon geprüft, die MAC stimmte).
            if (version in VERSION_GRUPPE + 1..VERSION_HOECHSTENS) {
                val kennung = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).copyOf(Nachrichtenkennung.LAENGE)
                return Unbekannt(Nachrichtenkennung(kennung), 0, true, bytes)
            }
            if (version != VERSION && version != VERSION_GRUPPE) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val typ = leser.byte()
            val kennung = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
            val zeit = leser.lang()
            val kopieFuer = when (leser.byte()) {
                0 -> null
                1 -> leser.text(36)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val gruppe = if (version == VERSION_GRUPPE) leser.text(36) else null
            val inhalt = try {
                when (typ) {
                    TYP_TEXT -> Text(kennung, zeit, leser.text(MAX_TEXT), kopieFuer, gruppe)
                    TYP_ANHANG, TYP_GROSSER_ANHANG -> {
                        val verweis = Anhangsverweis.lesen(leser)
                        val text = when (leser.byte()) {
                            0 -> null
                            1 -> leser.text(MAX_TEXT)
                            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                        }
                        Anhang(kennung, zeit, verweis, text, kopieFuer, gruppe)
                    }
                    TYP_BESTAETIGUNG -> {
                        val zahl = leser.byte()
                        val art = Bestaetigungsart.entries.firstOrNull { it.zahl == zahl }
                            ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
                        val anzahl = leser.zahl()
                        if (anzahl !in 1..MAX_BESTAETIGUNGEN) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Bestaetigung(kennung, zeit, art, List(anzahl) { Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE)) }, kopieFuer, gruppe)
                    }
                    TYP_VORSTELLUNG -> {
                        if (kopieFuer != null || gruppe != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        val name = leser.text(MAX_NAME)
                        val einladung = when (leser.byte()) {
                            0 -> null
                            1 -> leser.roh(Einladungscode.EINLADUNG)
                            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                        }
                        val profil = profilLesen(leser)
                        val antwort = when (leser.byte()) {
                            0 -> false
                            1 -> true
                            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                        }
                        Vorstellung(kennung, zeit, name, einladung, profil, antwort)
                    }
                    TYP_GRUPPENSTAND, TYP_GRUPPENSTAND_VERWALTER, TYP_SENDERSCHLUESSEL, TYP_AUSTRITT -> {
                        if (kopieFuer != null || gruppe == null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        when (typ) {
                            TYP_GRUPPENSTAND, TYP_GRUPPENSTAND_VERWALTER -> {
                                val fassung = leser.lang()
                                val name = leser.text(MAX_NAME)
                                val ersteller = leser.text(36)
                                val anzahl = leser.zahl()
                                if (anzahl !in 2..MAX_MITGLIEDER) throw Protokollfehler(Fehlerart.UNGUELTIG)
                                val mitglieder = List(anzahl) {
                                    val konto = leser.text(36)
                                    val mname = leser.text(MAX_NAME)
                                    val identitaet = when (leser.byte()) {
                                        0 -> null
                                        1 -> leser.roh(IDENTITAET)
                                        else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                                    }
                                    Gruppenmitglied(konto, mname, identitaet, profilLesen(leser))
                                }
                                if (typ == TYP_GRUPPENSTAND) {
                                    Gruppenstand(kennung, zeit, gruppe, fassung, name, ersteller, mitglieder)
                                } else {
                                    val zahl = leser.zahl()
                                    if (zahl !in 1..anzahl) throw Protokollfehler(Fehlerart.UNGUELTIG)
                                    val verwalter = List(zahl) { leser.text(36) }
                                    // Typ 12 nur, wenn es etwas anderes ist als der Ersteller allein.
                                    if (verwalter == listOf(ersteller)) throw Protokollfehler(Fehlerart.UNGUELTIG)
                                    Gruppenstand(kennung, zeit, gruppe, fassung, name, ersteller, mitglieder, verwalter)
                                }
                            }
                            TYP_SENDERSCHLUESSEL -> Senderschluessel(kennung, zeit, gruppe, leser.folge(MAX_VERTEILUNG))
                            else -> Austritt(kennung, zeit, gruppe)
                        }
                    }
                    TYP_SCHLUESSEL_ANFORDERN -> {
                        if (kopieFuer != null || gruppe != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        SchluesselAnfordern(kennung, zeit)
                    }
                    TYP_ANRUF -> {
                        if (kopieFuer != null || gruppe != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Anruf(kennung, zeit, Anrufsignal.lesen(leser))
                    }
                    TYP_BEARBEITUNG -> {
                        val ziel = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
                        Bearbeitung(kennung, zeit, ziel, leser.text(MAX_TEXT), kopieFuer, gruppe)
                    }
                    TYP_REAKTION -> {
                        val ziel = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
                        Reaktion(kennung, zeit, ziel, leser.text(MAX_EMOJI), kopieFuer, gruppe)
                    }
                    TYP_ABSTIMMUNG -> {
                        val frage = leser.text(MAX_FRAGE)
                        val mehrere = when (leser.byte()) {
                            0 -> false
                            1 -> true
                            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                        }
                        val anzahl = leser.zahl()
                        if (anzahl !in 2..MAX_ANTWORTEN) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Abstimmung(kennung, zeit, frage, List(anzahl) { leser.text(MAX_ANTWORT) }, mehrere, kopieFuer, gruppe)
                    }
                    TYP_STIMME -> {
                        val ziel = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
                        val anzahl = leser.zahl()
                        if (anzahl !in 0..MAX_ANTWORTEN) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Stimme(kennung, zeit, ziel, List(anzahl) { leser.byte() }, kopieFuer, gruppe)
                    }
                    TYP_LOESCHUNG -> Loeschung(kennung, zeit, Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE)), kopieFuer, gruppe)
                    TYP_ABSTIMMUNG_BEENDEN -> AbstimmungBeenden(kennung, zeit, Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE)), kopieFuer, gruppe)
                    TYP_VORSCHAU -> Vorschau(kennung, zeit, Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE)), Linkvorschau.lesen(leser), kopieFuer, gruppe)
                    TYP_ANTWORT -> Antwort(kennung, zeit, Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE)), Zitat.lesen(leser), kopieFuer, gruppe)
                    // Seit dem Paket „Kontakt teilen“: nur zu zweit, in einer Gruppe ungültig.
                    TYP_KONTAKTFRAGE, TYP_KONTAKTKARTE, TYP_KONTAKTFREIGABE -> {
                        if (gruppe != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        when (typ) {
                            TYP_KONTAKTFRAGE -> Kontaktfrage(kennung, zeit, leser.text(MAX_NAME), kopieFuer)
                            TYP_KONTAKTKARTE -> Kontaktkarte(kennung, zeit, Kontaktcode.lesen(leser.text(MAX_KONTAKTCODE)), kopieFuer)
                            else -> {
                                val ziel = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
                                val code = when (leser.byte()) {
                                    0 -> null
                                    1 -> Kontaktcode.lesen(leser.text(MAX_KONTAKTCODE))
                                    else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                                }
                                Kontaktfreigabe(kennung, zeit, ziel, code, kopieFuer)
                            }
                        }
                    }
                    // Seit dem Paket „Gruppeneinladung“: nur zu zweit, in einer Gruppe ungültig.
                    TYP_GRUPPENEINLADUNG, TYP_EINLADUNGSANTWORT -> {
                        if (gruppe != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        if (typ == TYP_GRUPPENEINLADUNG) {
                            val ziel = leser.text(36)
                            val name = leser.text(MAX_NAME)
                            val anzahl = leser.zahl()
                            if (anzahl !in 0..MAX_MITGLIEDER) throw Protokollfehler(Fehlerart.UNGUELTIG)
                            Gruppeneinladung(kennung, zeit, ziel, name, List(anzahl) { leser.text(MAX_NAME) }, kopieFuer)
                        } else {
                            val ziel = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
                            val ja = when (leser.byte()) {
                                0 -> false
                                1 -> true
                                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                            }
                            Einladungsantwort(kennung, zeit, ziel, ja, kopieFuer)
                        }
                    }
                    TYP_VERLAUFSUEBERGABE -> {
                        if (gruppe != null || kopieFuer != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Verlaufsuebergabe(kennung, zeit, Anhangsverweis.lesen(leser))
                    }
                    TYP_KONTONAME -> {
                        if (gruppe != null || kopieFuer != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Kontoname(kennung, zeit, leser.text(MAX_NAME), leser.roh(PROFIL))
                    }
                    TYP_KONTONAME_ANFORDERN -> {
                        if (gruppe != null || kopieFuer != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        KontonameAnfordern(kennung, zeit)
                    }
                    TYP_GERAETELOESCHUNG -> {
                        if (gruppe != null || kopieFuer != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Geraeteloeschung(kennung, zeit)
                    }
                    TYP_KONTAKTWEITERGABE -> {
                        if (gruppe != null || kopieFuer != null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        val an = leser.text(36)
                        val wen = leser.text(36)
                        if (!Geraeteadresse.istKonto(an) || !Geraeteadresse.istKonto(wen)) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        Kontaktweitergabe(kennung, zeit, an, wen, leser.text(MAX_NAME))
                    }
                    TYP_ZUSTELLSTAND -> {
                        if (gruppe == null) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        val nachricht = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
                        val anzahl = leser.zahl()
                        if (anzahl !in 1..MAX_MITGLIEDER) throw Protokollfehler(Fehlerart.UNGUELTIG)
                        val mitglieder = List(anzahl) {
                            val konto = leser.text(36)
                            if (!Geraeteadresse.istKonto(konto)) throw Protokollfehler(Fehlerart.UNGUELTIG)
                            konto to when (leser.byte()) {
                                0 -> false
                                1 -> true
                                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
                            }
                        }.toMap()
                        Zustellstand(kennung, zeit, nachricht, mitglieder, gruppe, kopieFuer)
                    }
                    TYP_ABSTIMMUNG_ERSETZT -> AbstimmungErsetzt(
                        kennung,
                        zeit,
                        Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE)),
                        Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE)),
                        kopieFuer,
                        gruppe,
                    )

                    // Ein Typ einer neueren Fassung: Kopf gelesen, der Rest bleibt ungelesen.
                    else -> return Unbekannt(kennung, zeit, typSichtbar(typ), bytes, kopieFuer, gruppe)
                }
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            // Seit dem Paket „Verträglichkeit“: Was eine neuere Fassung hinten anhängt, übergeht diese (neue Felder
            // kommen nur ans Ende, AGENTS.md). Bis 0.27 lehnten Apps hier ab. Streng bleiben Stand, Vorstellung und
            // Schlüssel, die die App ablegt oder weitergibt: Ein übergangenes Feld ginge dort still verloren.
            if (typ in STRENG) leser.ende()
            return inhalt
        }
    }
}

/** Art eines [Anrufsignal]s, wie RingRTC sie kennt (seit M9a). */
enum class Anrufart(internal val zahl: Int) { ANGEBOT(1), ANTWORT(2), ICE(3), AUFLEGEN(4), BESETZT(5) }

/**
 * Ein Signal für den Aufbau eines Anrufs (seit M9a). Die [daten] kommen von RingRTC und sind für den Kern nur Bytes
 * (Angebot und Antwort genau ein Stück, ICE ein bis [MAX_ICE] Kandidaten, Auflegen und Besetzt keins), Rohrpost
 * baut nichts davon nach. [anruf] ist die Kennung des Anrufs von RingRTC, [video] gibt es nur beim Angebot.
 * [auflegen] (Art des Auflegens laut RingRTC) und [geraet] (das Gerät, das angenommen oder abgelehnt hat) nur beim
 * Auflegen. [ziel] nennt ein einzelnes Gerät des Empfängers, die anderen Geräte überhören es (wie
 * `destinationDeviceId` bei Signal), ohne geht es an alle (ein Angebot klingelt auf jedem Gerät).
 *
 * `toString()` zeigt keine Daten (AGENTS.md, Regel 4).
 */
class Anrufsignal(
    val anruf: Long,
    val art: Anrufart,
    daten: List<ByteArray> = emptyList(),
    val video: Boolean = false,
    val auflegen: Int = 0,
    val geraet: Int = 0,
    val ziel: Int? = null,
) {
    private val datenListe = daten.map { it.copyOf() }
    val daten: List<ByteArray> get() = datenListe.map { it.copyOf() }

    init {
        val anzahl = when (art) {
            Anrufart.ANGEBOT, Anrufart.ANTWORT -> 1..1
            Anrufart.ICE -> 1..MAX_ICE
            Anrufart.AUFLEGEN, Anrufart.BESETZT -> 0..0
        }
        require(datenListe.size in anzahl) { "Anzahl der Daten passt nicht zur Art" }
        require(datenListe.all { it.size in 1..MAX_DATEN }) { "Daten ungültig" }
        require(!video || art == Anrufart.ANGEBOT) { "Video nur beim Angebot" }
        require(auflegen in 0..255 && (auflegen == 0 || art == Anrufart.AUFLEGEN)) { "Art des Auflegens ungültig" }
        require(geraet in 0..MAX_GERAET && (geraet == 0 || art == Anrufart.AUFLEGEN)) { "Gerät ungültig" }
        require(ziel == null || ziel in 1..MAX_GERAET) { "Zielgerät ungültig" }
    }

    internal fun schreiben(schreiber: Schreiber) {
        schreiber.lang(anruf).byte(art.zahl).byte(if (video) 1 else 0).byte(auflegen).byte(geraet).byte(ziel ?: 0)
        schreiber.zahl(datenListe.size)
        datenListe.forEach { schreiber.folge(it) }
    }

    override fun toString(): String = "Anrufsignal($art)"

    companion object {
        /** Höchstens so viele ICE-Kandidaten in einem Signal. */
        const val MAX_ICE = 32

        /** Größtes Stück Daten von RingRTC (ein Angebot mit Video ist wenige KiB groß). */
        const val MAX_DATEN = 16 * 1024
        private const val MAX_GERAET = 127

        internal fun lesen(leser: Leser): Anrufsignal {
            val anruf = leser.lang()
            val zahl = leser.byte()
            val art = Anrufart.entries.firstOrNull { it.zahl == zahl } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
            val video = when (leser.byte()) {
                0 -> false
                1 -> true
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val auflegen = leser.byte()
            val geraet = leser.byte()
            val ziel = leser.byte().takeIf { it != 0 }
            val anzahl = leser.zahl()
            if (anzahl !in 0..MAX_ICE) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val daten = List(anzahl) { leser.folge(MAX_DATEN) }
            return Anrufsignal(anruf, art, daten, video, auflegen, geraet, ziel)
        }
    }
}

/**
 * Ein Mitglied im [Inhalt.Gruppenstand] (seit M8b): Konto, Name laut Ersteller und, soweit der Ersteller sie
 * kennt, Identitäts- und Profilschlüssel. `toString()` zeigt weder Namen noch Schlüssel.
 */
class Gruppenmitglied(val konto: String, val name: String, identitaet: ByteArray?, profil: ByteArray?) {
    private val identitaetBytes = identitaet?.copyOf()
    val identitaet: ByteArray? get() = identitaetBytes?.copyOf()
    private val profilBytes = profil?.copyOf()
    val profil: ByteArray? get() = profilBytes?.copyOf()

    init {
        require(Geraeteadresse.istKonto(konto)) { "Mitglied ist keine Kontokennung" }
        require(name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
        require(identitaetBytes == null || identitaetBytes.size == Inhalt.IDENTITAET) { "Identitätsschlüssel ungültig" }
        require(profilBytes == null || profilBytes.size == Inhalt.PROFIL) { "Profilschlüssel muss 32 Bytes haben" }
    }

    override fun toString(): String = "Gruppenmitglied"
}

/**
 * Polsterung vor dem Verschlüsseln wie bei Signal (`PushTransportDetails`): Der Klartext wird mit 0x80 und
 * Nullen auf ein Vielfaches von 160 Bytes aufgefüllt, damit die Länge des Chiffretexts wenig über den Inhalt
 * verrät. Keine Krypto, nur Auffüllen.
 */
internal object Polsterung {
    private const val BLOCK = 160
    private const val ENDE: Byte = 0x80.toByte()

    fun anfuegen(daten: ByteArray): ByteArray {
        val laenge = (daten.size + 1 + BLOCK - 1) / BLOCK * BLOCK
        return daten.copyOf(laenge).also { it[daten.size] = ENDE }
    }

    fun entfernen(daten: ByteArray): ByteArray {
        var stelle = daten.size - 1
        while (stelle >= 0 && daten[stelle] == 0.toByte()) stelle--
        if (stelle < 0 || daten[stelle] != ENDE) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return daten.copyOf(stelle)
    }
}
