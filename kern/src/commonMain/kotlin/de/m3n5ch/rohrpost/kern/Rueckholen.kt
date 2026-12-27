package de.m3n5ch.rohrpost.kern

import java.security.MessageDigest
import java.util.Base64

/**
 * Konto zurückholen per Link (Wahl des Eigentümers vom 27.12.2026): Der Eigentümer schickt jemandem mit einem neuen Handy einen
 * Link. Das neue Handy meldet sich damit beim Eigentümer, beide zeigen dieselbe sechsstellige Zahl. Erst wenn der
 * Eigentümer nach einem Anruf freigibt, bekommt es eine Ersatzeinladung ([Einladungscode.ersatz]), und erst wenn es sie
 * einlöst, sind die alten Geräte des Kontos weg.
 *
 * Verschlüsselt wird wie beim [Mitmachen] nur mit HPKE aus libsignal, hier wird nur zusammengesteckt:
 *
 * - Der Link trägt ein Geheimnis (32 Zufallsbytes) und den öffentlichen Schlüssel des Eigentümers für Anfragen. Der Server
 *   sieht vom Geheimnis nur [linkPruefwert]. Damit ist der Link beim Server genau einmal einzulösen.
 * - Die Anfrage `01 ‖ geheimnis(32) ‖ antwortschlüssel(33)` ist für den Schlüssel aus dem Link versiegelt. Nur wer den Link
 *   hat, kann sie bauen, der Server kann also keine eigene unterschieben.
 * - Die [zahl] hängt am Antwortschlüssel. Hat ein Fremder den Link abgefangen und zuerst geöffnet, sieht die richtige
 *   Person gar keine Zahl, und der Eigentümer merkt es am Telefon.
 * - Die Antwort ist die Ersatzeinladung im Format von [Mitmachen.antwortBytes], versiegelt für den Antwortschlüssel.
 *
 * Testvektoren in `RueckholenTest`.
 */
internal object Rueckholen {
    private const val VERSION = 1
    const val INFO_ANFRAGE = "Rohrpost Rueckholen Anfrage 1"
    const val INFO_ANTWORT = "Rohrpost Rueckholen Antwort 1"
    private const val INFO_LINK = "Rohrpost Rueckholen Link 1"
    private const val INFO_ZAHL = "Rohrpost Rueckholen Zahl 1"

    /** Was in einer Anfrage steht. */
    class Anfrageinhalt(val geheimnis: ByteArray, val antwortschluessel: ByteArray) {
        override fun toString(): String = "Rueckholinhalt"
    }

    fun anfrageBytes(geheimnis: ByteArray, antwortschluessel: ByteArray): ByteArray {
        require(geheimnis.size == Rueckholcode.GEHEIMNIS) { "Geheimnis ungültig" }
        require(antwortschluessel.size == Mitmachen.SCHLUESSEL) { "Schlüssel ungültig" }
        return Schreiber().byte(VERSION).roh(geheimnis).roh(antwortschluessel).fertig()
    }

    fun anfrageLesen(bytes: ByteArray): Anfrageinhalt {
        val leser = Leser(bytes)
        if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val geheimnis = leser.roh(Rueckholcode.GEHEIMNIS)
        val schluessel = leser.roh(Mitmachen.SCHLUESSEL)
        leser.ende()
        return Anfrageinhalt(geheimnis, schluessel)
    }

    /** Woran der Server den Link erkennt: SHA-256 über `INFO_LINK ‖ 00 ‖ geheimnis`. Das Geheimnis selbst sieht er nie. */
    fun linkPruefwert(geheimnis: ByteArray): ByteArray = sha256(INFO_LINK, geheimnis)

    /**
     * Die Zahl zum Vergleichen am Telefon: SHA-256 über `INFO_ZAHL ‖ 00 ‖ geheimnis ‖ antwortschlüssel`, die ersten 8 Bytes
     * als Zahl ohne Vorzeichen, davon die letzten sechs Stellen.
     */
    fun zahl(geheimnis: ByteArray, antwortschluessel: ByteArray): String {
        val anfang = Leser(sha256(INFO_ZAHL, geheimnis, antwortschluessel)).lang()
        return java.lang.Long.remainderUnsigned(anfang, 1_000_000L).toString().padStart(6, '0')
    }

    private fun sha256(info: String, vararg teile: ByteArray): ByteArray {
        val rechner = MessageDigest.getInstance("SHA-256")
        rechner.update((info + "\u0000").encodeToByteArray())
        teile.forEach { rechner.update(it) }
        return rechner.digest()
    }
}

/**
 * Was der Link zum Zurückholen eines Kontos trägt: Serveradresse, Geheimnis, Schlüssel des Eigentümers für Anfragen und der
 * Name, mit dem er sich zeigt. Welches Konto es ist, steht nicht darin.
 *
 * Eigenes Format wie [Einladungscode], als Text `rohrpost:` und Base64url ohne Auffüllung über
 * `06 ‖ text(server) ‖ geheimnis(32) ‖ schlüssel(33) ‖ text(name)`. Ältere Apps lesen `06` nicht und halten es für keinen
 * Rohrpost-Code. Das Geheimnis zeigt `toString()` nie.
 */
class Rueckholcode internal constructor(val server: String, geheimnis: ByteArray, schluessel: ByteArray, val name: String) {
    private val geheimnisBytes = geheimnis.copyOf()
    private val schluesselBytes = schluessel.copyOf()

    internal val geheimnis: ByteArray get() = geheimnisBytes.copyOf()
    internal val schluessel: ByteArray get() = schluesselBytes.copyOf()

    init {
        require(Postamt.serveradresse(server)?.toString()?.removeSuffix("/") == server) { "Serveradresse ungültig" }
        require(geheimnisBytes.size == GEHEIMNIS) { "Geheimnis muss 32 Bytes haben" }
        require(schluesselBytes.size == Mitmachen.SCHLUESSEL && Schluesselspeicher.istSchluessel(schluesselBytes)) { "Schlüssel ungültig" }
        require(name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
    }

    fun zuText(): String {
        val bytes = Schreiber().byte(VERSION).text(server).roh(geheimnisBytes).roh(schluesselBytes).text(name).fertig()
        return PRAEFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    override fun toString(): String = "Rueckholcode"

    companion object {
        internal const val GEHEIMNIS = 32
        private const val VERSION = 6
        private const val PRAEFIX = "rohrpost:"
        private const val MAX_SERVER = 200

        /** Liest den Text. Alles, was nicht genau passt, wirft [Protokollfehler] mit [Fehlerart.UNGUELTIG]. */
        fun lesen(text: String): Rueckholcode {
            if (!text.startsWith(PRAEFIX)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val rest = text.removePrefix(PRAEFIX)
            if (rest.any { !(it.isLetterOrDigit() && it.code < 128) && it != '-' && it != '_' }) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val bytes = try {
                Base64.getUrlDecoder().decode(rest)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val leser = Leser(bytes)
            if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val server = leser.text(MAX_SERVER)
            val geheimnis = leser.roh(GEHEIMNIS)
            val schluessel = leser.roh(Mitmachen.SCHLUESSEL)
            val name = leser.text(Inhalt.MAX_NAME)
            leser.ende()
            return try {
                Rueckholcode(server, geheimnis, schluessel, name)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        }
    }
}

/** Ein verschickter Link auf dem Handy des Eigentümers, solange ihn niemand geöffnet hat. */
class Rueckhollink internal constructor(val nummer: Long, val konto: String, val code: Rueckholcode, val gueltigBis: Long) {
    override fun toString(): String = "Rueckhollink"
}

/** Für das Konto wartet schon ein neues Handy auf die Freigabe, ein neuer Link würde es stillschweigend abweisen. */
class RueckholungWartet : Exception("Anfrage wartet")

/** Ein neues Handy hat den Link geöffnet und wartet auf die Freigabe, wie das Handy des Eigentümers es zeigt. */
class Rueckholanfrage internal constructor(
    val nummer: Long,
    val konto: String,
    val zahl: String,
    val eingang: Long,
    internal val antwortschluessel: ByteArray,
) {
    override fun toString(): String = "Rueckholanfrage"
}

/** Stand auf dem neuen Handy, das ein Konto zurückholt. */
sealed interface Rueckholstand {
    /** Der Eigentümer hat noch nicht entschieden, die [zahl] steht auch auf seinem Handy. */
    class Wartet(val zahl: String) : Rueckholstand {
        override fun toString(): String = "Wartet"
    }

    /** Der Link gilt nicht (mehr): abgelaufen, zurückgezogen oder schon auf einem anderen Handy geöffnet. */
    data object LinkUngueltig : Rueckholstand

    /** Abgelehnt oder zu lange gewartet. */
    data object Abgelehnt : Rueckholstand

    /** Freigegeben, das Konto gehört jetzt diesem Handy. Weiter mit [Brieftraeger.fortsetzen] oder [Brieftraeger.ohneSicherungWeiter]. */
    data object Freigegeben : Rueckholstand
}

/**
 * Die verschickten Links in der Ablage des Eigentümers, einer je Nummer unter [PRAEFIX]: `01 ‖ text(konto) ‖ geheimnis(32) ‖
 * gültig bis (8 Bytes) ‖ stand (1 Byte)`. Nur was hier steht, lässt sich freigeben: Welches Konto zu einer Nummer gehört,
 * sagt nie der Server. Nicht in der Sicherung.
 */
internal class Rueckholablage(private val ablage: Ablage) {
    /** [FREIGEGEBEN] bleibt gemerkt, damit ein neuer Link die alte Freigabe zurücknimmt. Die Reihenfolge ist das Format. */
    enum class Stand { VERSCHICKT, GEOEFFNET, FREIGEGEBEN }

    class Eintrag(val konto: String, val geheimnis: ByteArray, val gueltigBis: Long, val stand: Stand) {
        fun mit(stand: Stand, gueltigBis: Long = this.gueltigBis) = Eintrag(konto, geheimnis, gueltigBis, stand)
    }

    fun merken(nummer: Long, e: Eintrag) = ablage.schreiben(schluessel(nummer), bytes(e))

    fun vergessen(nummer: Long) = ablage.loeschen(schluessel(nummer))

    fun lesen(nummer: Long): Eintrag? = ablage.lesen(schluessel(nummer))?.let { runCatching { lesen(it) }.getOrNull() }

    fun alle(): Map<Long, Eintrag> = ablage.schluessel(PRAEFIX).mapNotNull { s ->
        val nummer = s.removePrefix(PRAEFIX).toLongOrNull(16) ?: return@mapNotNull null
        lesen(nummer)?.let { nummer to it }
    }.toMap()

    /** Vergisst, was sicher vorbei ist: [ANFRAGE_MS] nach dem letzten Zeitpunkt, zu dem der Link noch ging. */
    fun aufraeumen(jetzt: Long) = alle().forEach { (nummer, e) -> if (jetzt > e.gueltigBis + ANFRAGE_MS) vergessen(nummer) }

    companion object {
        const val PRAEFIX = "eigen/rueckholung/"

        /** So lange wartet eine Anfrage beim Server (docs/SERVER.md), mit einer Stunde Spielraum für die Uhr des Handys. */
        const val ANFRAGE_MS = 25L * 60 * 60 * 1000

        private fun schluessel(nummer: Long) = PRAEFIX + nummer.toString(16).padStart(16, '0')

        fun bytes(e: Eintrag): ByteArray =
            Schreiber().byte(1).text(e.konto).roh(e.geheimnis).lang(e.gueltigBis).byte(e.stand.ordinal).fertig()

        fun lesen(bytes: ByteArray): Eintrag {
            val l = Leser(bytes)
            if (l.byte() != 1) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val e = Eintrag(
                l.text(36), l.roh(Rueckholcode.GEHEIMNIS), l.lang(), Stand.entries.getOrNull(l.byte()) ?: throw Protokollfehler(Fehlerart.UNGUELTIG),
            )
            l.ende()
            return e
        }
    }
}
