package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.messagebackup.AccountEntropyPool
import org.signal.libsignal.messagebackup.MessageBackupKey
import org.signal.libsignal.protocol.ServiceId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Wiederherstellungscode der Sicherung (seit M7): 64 Zeichen aus `a-z` und `0-9`, erzeugt von libsignal
 * (`AccountEntropyPool`, derselbe Code wie bei Signal). Rund 330 Bit Zufall, deshalb braucht es kein
 * langsames Strecken wie Argon2id, libsignal leitet den Schlüssel mit HKDF ab (`MessageBackupKey`).
 *
 * Er liegt nur in der verschlüsselten Ablage des Handys und beim Eigentümer im Passwortmanager, nie beim
 * Server. `toString()` zeigt ihn nicht (AGENTS.md, Regel 4).
 */
class Sicherungscode private constructor(private val text: String) {
    /** 16 Gruppen zu je 4 Zeichen, so steht er im Notfallblatt und im Passwortmanager. */
    val anzeige: String get() = text.chunked(4).joinToString(" ")

    /**
     * Schlüssel der Sicherung für [konto]: AES-256 und HMAC-SHA256 aus libsignal (`MessageBackupKey` ohne
     * Vorwärtsgeheimnis, Testvektor `message_backup_key_legacy` in libsignal), in der Reihenfolge der Anhänge.
     */
    internal fun schluessel(konto: String): ByteArray {
        val aci = ServiceId.Aci(UUID.fromString(konto))
        val schluessel = MessageBackupKey(text, aci)
        return schluessel.aesKey + schluessel.hmacKey
    }

    internal fun zuBytes(): ByteArray = text.encodeToByteArray()

    override fun equals(other: Any?): Boolean =
        other is Sicherungscode && MessageDigest.isEqual(zuBytes(), other.zuBytes())

    override fun hashCode(): Int = 0

    override fun toString(): String = "Sicherungscode"

    companion object {
        const val LAENGE = 64

        /** Neuer Code aus dem Zufall von libsignal. */
        fun neu(): Sicherungscode = Sicherungscode(AccountEntropyPool.generate())

        /**
         * Liest einen getippten oder kopierten Code: Groß- und Kleinschreibung egal, Leerzeichen und Bindestriche
         * dürfen dazwischen stehen. Alles andere oder ein Code, den libsignal ablehnt, gibt `null`.
         */
        fun lesen(eingabe: String): Sicherungscode? {
            val text = StringBuilder()
            for (zeichen in eingabe) {
                when (zeichen) {
                    in 'a'..'z', in '0'..'9' -> text.append(zeichen)
                    in 'A'..'Z' -> text.append(zeichen + ('a' - 'A'))
                    ' ', '-', '\n', '\t' -> Unit
                    else -> return null
                }
            }
            if (text.length != LAENGE || !AccountEntropyPool.isValid(text.toString())) return null
            return Sicherungscode(text.toString())
        }
    }
}

/**
 * Wie die letzte Sicherung ausging (seit M7c): wann, und wie viele Anhänge, die auf dem Handy liegen, beim
 * Server gesichert sind oder fehlen (Platz voll, zu groß, Datei kaputt).
 */
class Sicherungsbericht(val zeit: Long, val anhaengeGesichert: Int, val anhaengeFehlen: Int) {
    internal fun zuBytes(): ByteArray = Schreiber().lang(zeit).zahl(anhaengeGesichert).zahl(anhaengeFehlen).fertig()

    override fun toString(): String = "Sicherungsbericht($anhaengeGesichert gesichert, $anhaengeFehlen fehlen)"

    internal companion object {
        // Bis M7b stand hier nur die Zeit.
        fun lesen(bytes: ByteArray): Sicherungsbericht {
            val l = Leser(bytes)
            val zeit = l.lang()
            return if (bytes.size == 8) Sicherungsbericht(zeit, 0, 0) else Sicherungsbericht(zeit, l.zahl(), l.zahl())
        }
    }
}

enum class Probeart(internal val zahl: Int) {
    /** Sicherung lesbar, Identität passt, Stichprobe eines Anhangs in Ordnung. */
    OK(1),

    /** Der Server hat keine Sicherung dieses Kontos. */
    KEINE_SICHERUNG(2),

    /** Die Sicherung lässt sich mit dem Code nicht lesen oder gehört zu einer anderen Identität. */
    UNLESBAR(3),

    /** Ein gesicherter Anhang fehlt oder ist verändert. */
    ANHANG_KAPUTT(4),
}

/**
 * Ergebnis einer Probe der Wiederherstellung (seit M7c, `Brieftraeger.probe`): [zeit] der Probe, [art], Zeit
 * der geprüften Sicherung, wie viele Nachrichten darin stehen und wie viele Anhänge gesichert sind oder fehlen.
 */
class Probeergebnis(
    val zeit: Long,
    val art: Probeart,
    val sicherungVon: Long?,
    val nachrichten: Int,
    val anhaengeGesichert: Int,
    val anhaengeFehlen: Int,
) {
    val ok: Boolean get() = art == Probeart.OK

    internal fun zuBytes(): ByteArray = Schreiber().byte(1).lang(zeit).byte(art.zahl).lang(sicherungVon ?: -1)
        .zahl(nachrichten).zahl(anhaengeGesichert).zahl(anhaengeFehlen).fertig()

    override fun toString(): String = "Probeergebnis($art)"

    internal companion object {
        fun lesen(bytes: ByteArray): Probeergebnis {
            val l = Leser(bytes)
            if (l.byte() != 1) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val zeit = l.lang()
            val zahl = l.byte()
            val art = Probeart.entries.firstOrNull { it.zahl == zahl } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
            val von = l.lang().takeIf { it >= 0 }
            val ergebnis = Probeergebnis(zeit, art, von, l.zahl(), l.zahl(), l.zahl())
            l.ende()
            return ergebnis
        }
    }
}

/** Was eine Sicherung enthält, nach dem Prüfen. `toString()` zeigt keine Werte. */
internal class Sicherungsinhalt(val konto: String, val zeit: Long, val werte: Map<String, ByteArray>) {
    override fun toString(): String = "Sicherungsinhalt(${werte.size} Werte)"
}

/**
 * Die Sicherung eines Handys (seit M7, AGENTS.md): Identität, Kontakte samt Vertrauen, Gespräche und Verlauf,
 * verschlüsselt mit dem Schlüssel aus dem [Sicherungscode]. Sie liegt nur so beim Server.
 *
 * Seit M8b gehören der Stand der Gruppen und die Haken je Mitglied dazu, ihr Verlauf steht ohnehin im Verlauf.
 *
 * Nicht darin sind Sitzungen, Prekeys, Registrierung und Sender Keys: Eine Ratsche aus einer Sicherung weiterzudrehen, hieße
 * Schlüssel doppelt zu benutzen. Ein wiederhergestelltes Handy baut neue Sitzungen auf, mit demselben
 * Identitätsschlüssel, die Kontakte sehen also keinen Schlüsselwechsel. Ebenso fehlen Zugang zum Server,
 * Ausgang, Gesehenes und Zertifikate, die gehören zum alten Gerät. Anhänge liegen seit M7c getrennt beim
 * Server (`/v1/sicherung/anhaenge`), in ihrer verschlüsselten Form, ihre Schlüssel stehen nur hier im Verlauf.
 *
 * Klartext, eigenes Format Version 1: `byte 1 ‖ text konto ‖ lang zeit ‖ zahl anzahl ‖ (text schlüssel ‖
 * folge wert)*`, Schlüssel streng aufsteigend, danach Nullen bis zur Größenstufe der Anhänge, damit die Länge
 * nur grob zu sehen ist.
 *
 * Datei: `"RPS1" ‖ lang gepolsterte Größe ‖ SHA-256 über den Rest ‖ IV ‖ AES-256-CBC ‖ HMAC-SHA256`, also
 * genau das Format der Anhänge ([Anhangsverschluesselung]) mit dem Schlüssel aus libsignal. Eine falsche MAC
 * bricht immer ab, ein falscher Code ebenso.
 */
internal object Sicherung {
    const val KLARTEXT_MAX = 64 * 1024 * 1024
    private const val FORMAT = 1
    private const val KOPF = 4 + 8 + 32
    private const val SCHLUESSEL_MAX = 512
    private val MAGIE = "RPS1".encodeToByteArray()
    private val zufall = SecureRandom()

    /** Größte Datei, die eine Sicherung werden kann (der Server nimmt etwas mehr an, siehe docs/SERVER.md). */
    val DATEI_MAX: Long = KOPF + Anhangsverschluesselung.verschluesselteLaenge(KLARTEXT_MAX.toLong())

    /** Einzelne Schlüssel, die in die Sicherung kommen. */
    private val GENAU = setOf(
        Schluesselspeicher.EIGENE_IDENTITAET,
        Brieftraeger.NAME,
        Verlauf.ZAEHLER,
        Brieftraeger.WURZELN,
        Brieftraeger.PROFIL_EIGEN,
    )

    /** Bereiche, die ganz in die Sicherung kommen. */
    private val BEREICHE = listOf(
        Schluesselspeicher.IDENTITAET,
        Schluesselspeicher.WECHSEL,
        Verlauf.GESPRAECH,
        Verlauf.VERLAUF,
        Verlauf.VKENNUNG,
        Verlauf.ANHANG,
        Verlauf.EINLADUNG,
        Verlauf.ERSATZ,
        Brieftraeger.PROFIL,
        // Seit M8b: Stand der Gruppen und Haken je Mitglied. Sender Keys nicht, sie hängen wie Sitzungen am Gerät.
        Verlauf.GRUPPE,
        Verlauf.HAKEN,
        // Seit dem Paket „Nachrichten bearbeiten“: wann eine Nachricht zuletzt bearbeitet wurde (der Text steht im Verlauf).
        Verlauf.BEARBEITET,
        // Seit dem Paket „Nachrichten löschen“: welche Nachrichten gelöscht sind (damit sie nach dem Wiederherstellen nicht zurückkommen).
        Verlauf.GELOESCHT,
        Verlauf.GELOESCHT_VOR,
        // Seit dem Paket „Reaktionen“: wer eine Nachricht mit welchem Emoji markiert hat.
        Verlauf.REAKTION,
        // Seit dem Paket „Abstimmungen“: Antworten, Ende und Stimmen (die Frage steht im Verlauf).
        Verlauf.ABSTIMMUNG,
        Verlauf.STIMME,
        // Seit dem Paket „Antworten“: worauf eine Nachricht antwortet.
        Verlauf.ZITAT,
        // Seit dem Paket „Link-Vorschau“: Titel und Bild verlinkter Seiten.
        Verlauf.VORSCHAU,
        // Seit dem Paket „Kontakt teilen“: Stand von Fragen und Karten, offene eigene Fragen.
        Verlauf.KONTAKT,
        Verlauf.WEITERGABE,
        // Seit dem Paket „Abstimmung bearbeiten“: welche Abstimmung welche ersetzt.
        Verlauf.ERSETZT,
        Verlauf.ERSETZT_NEU,
        // Seit dem Paket „Personen umbenennen“: eigene Namen für Menschen.
        Verlauf.SPITZNAME,
    )

    /** Gehört [schluessel] in die Sicherung? [app] sind Schlüssel der App, die mitgehen sollen. */
    fun gehoertHinein(schluessel: String, app: Set<String>): Boolean =
        schluessel in GENAU || schluessel in app || BEREICHE.any { schluessel.startsWith(it) }

    /** Liest alles, was hineingehört, aus [ablage] und schreibt den gepolsterten Klartext. */
    fun klartext(ablage: Ablage, konto: String, zeit: Long, app: Set<String>): ByteArray {
        val werte = sortedMapOf<String, ByteArray>()
        for (schluessel in GENAU + app) ablage.lesen(schluessel)?.let { werte[schluessel] = it }
        for (bereich in BEREICHE) {
            for (schluessel in ablage.schluessel(bereich)) ablage.lesen(schluessel)?.let { werte[schluessel] = it }
        }
        if (Schluesselspeicher.EIGENE_IDENTITAET !in werte) throw Protokollfehler(Fehlerart.NICHT_EINGERICHTET)
        val schreiber = Schreiber().byte(FORMAT).text(konto).lang(zeit).zahl(werte.size)
        for ((schluessel, wert) in werte) schreiber.text(schluessel).folge(wert)
        val roh = schreiber.fertig()
        require(roh.size <= KLARTEXT_MAX) { "Sicherung zu groß" }
        return roh.copyOf(Anhangsverschluesselung.gepolsterteGroesse(roh.size.toLong()).toInt().coerceAtMost(KLARTEXT_MAX))
    }

    /** Prüft und liest den Klartext. Er muss zu [konto] gehören und darf nur enthalten, was [gehoertHinein]. */
    fun lesen(klartext: ByteArray, konto: String, app: Set<String>): Sicherungsinhalt {
        val leser = Leser(klartext)
        if (leser.byte() != FORMAT) throw Protokollfehler(Fehlerart.UNGUELTIG)
        if (leser.text(36) != konto) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val zeit = leser.lang()
        val anzahl = leser.zahl()
        if (anzahl < 1 || anzahl > klartext.size) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val werte = LinkedHashMap<String, ByteArray>()
        var vorher: String? = null
        repeat(anzahl) {
            val schluessel = leser.text(SCHLUESSEL_MAX)
            val v = vorher
            if (v != null && schluessel <= v) throw Protokollfehler(Fehlerart.UNGUELTIG)
            if (!gehoertHinein(schluessel, app)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            werte[schluessel] = leser.folge(KLARTEXT_MAX)
            vorher = schluessel
        }
        leser.nurNullen()
        if (Schluesselspeicher.EIGENE_IDENTITAET !in werte) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return Sicherungsinhalt(konto, zeit, werte)
    }

    fun verschluesseln(klartext: ByteArray, code: Sicherungscode, konto: String): ByteArray =
        verschluesseln(klartext, code, konto, ByteArray(16).also { zufall.nextBytes(it) })

    /** Mit festem IV, nur für [verschluesseln] und für Testvektoren. */
    fun verschluesseln(klartext: ByteArray, code: Sicherungscode, konto: String, iv: ByteArray): ByteArray {
        require(klartext.size in 1..KLARTEXT_MAX) { "Sicherung zu groß" }
        val schluessel = code.schluessel(konto)
        try {
            val anhang = Anhangsverschluesselung.verschluesseln(klartext, schluessel, iv)
            val aus = ByteArrayOutputStream(KOPF + anhang.daten.size)
            aus.write(MAGIE)
            aus.write(Schreiber().lang(klartext.size.toLong()).fertig())
            aus.write(anhang.pruefsumme)
            aus.write(anhang.daten)
            return aus.toByteArray()
        } finally {
            schluessel.fill(0)
        }
    }

    /** Prüft Kopf, Prüfsumme und MAC und liefert den Klartext. Falscher Code oder fremdes Konto: [Fehlerart.UNGUELTIG]. */
    fun entschluesseln(datei: ByteArray, code: Sicherungscode, konto: String): ByteArray {
        if (datei.size < KOPF || datei.size > DATEI_MAX) throw Protokollfehler(Fehlerart.UNGUELTIG)
        if (!MessageDigest.isEqual(datei.copyOfRange(0, 4), MAGIE)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val groesse = Leser(datei.copyOfRange(4, 12)).lang()
        if (groesse !in 1..KLARTEXT_MAX.toLong()) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val laenge = (datei.size - KOPF).toLong()
        if (laenge != Anhangsverschluesselung.verschluesselteLaenge(groesse)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val schluessel = code.schluessel(konto)
        try {
            val verweis = Anhangsverweis("sicherung", schluessel, datei.copyOfRange(12, KOPF), groesse, "application/octet-stream")
            val aus = ByteArrayOutputStream(groesse.toInt())
            Anhangsverschluesselung.entschluesseln({ ByteArrayInputStream(datei, KOPF, datei.size - KOPF) }, laenge, verweis, aus)
            return aus.toByteArray()
        } finally {
            schluessel.fill(0)
        }
    }
}
