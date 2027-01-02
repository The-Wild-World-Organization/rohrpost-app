package de.m3n5ch.rohrpost.kern

import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Ein gekoppelter PC des eigenen Kontos ([Brieftraeger.gekoppeltePcs]). [gekoppeltAm] in ms, `null` bei einem älteren
 * Server. [fertig]: Er hat sich eingerichtet und bekommt Nachrichten. Sonst blieb das Koppeln auf halbem Weg stehen.
 */
data class GekoppelterPc(val nummer: Int, val gekoppeltAm: Long?, val fertig: Boolean = true)

/** Was [Brieftraeger.pcAbmelden] erreicht hat. */
enum class PcAbmeldung {
    /** Abgemeldet. Der PC löscht seine Chats, sobald er den Server wieder erreicht. */
    LOESCHT_SICH,

    /** Abgemeldet, aber ohne Löschauftrag: Was auf dem PC liegt, bleibt dort. */
    CHATS_BLEIBEN,

    /** Abgemeldet, und auf dem PC liegt nichts: Er war nie fertig eingerichtet. */
    OHNE_CHATS,
}

/** Antwort auf die Frage eines abgemeldeten PCs, ob er seine Daten löschen soll ([Brieftraeger.loeschauftragHolen]). */
enum class Loeschauftrag {
    /** Das eigene Handy hat es Ende zu Ende verschlüsselt angeordnet. */
    JA,

    /** Es gibt keinen Auftrag. Dass der Server den PC nicht kennt, genügt nie, es kann auch an ihm liegen. */
    NEIN,

    /** Der Server gab gerade keine klare Antwort, später noch einmal fragen. */
    SPAETER,
}

/** Wie das Handy gerade mit dem Server verbunden ist, für den Streifen „Kein Internet“. */
enum class Verbindung {
    /** Keine Verbindung gewünscht (App im Hintergrund, Zustellung dann über Push). */
    AUS,
    VERBINDET,
    VERBUNDEN,

    /** Gewünscht, aber der Server ist nicht erreichbar. Der Briefträger versucht es mit wachsender Pause weiter. */
    KEIN_NETZ,

    /** Der Server kennt dieses Gerät nicht mehr. Nur neu Einrichten hilft. */
    ABGEMELDET,
}

/**
 * Wie weit ein Anhang beim Hochladen ist (seit dem Paket „Sende-Fortschritt“): [gesendet] von [gesamt] Bytes
 * (verschlüsselt). [laeuft] ist `false`, wenn es gerade abgebrochen ist und auf den nächsten Versuch wartet.
 */
data class Sendefortschritt(val gesendet: Long, val gesamt: Long, val laeuft: Boolean) {
    /** Anteil von 0 bis 1. */
    val anteil: Float get() = if (gesamt <= 0) 0f else (gesendet.toDouble() / gesamt).coerceIn(0.0, 1.0).toFloat()
}

/** Meldet der App, dass sich etwas geändert hat (Verlauf oder [Verbindung]). Die App liest dann neu. */
fun interface Beobachter {
    fun geaendert()
}

/**
 * Alles, was die App für Nachrichten braucht, über einem eingerichteten [Geraet]: schreiben, zustellen,
 * abholen, quittieren, bestätigen. Die Oberfläche spricht nur mit dieser Klasse und mit [Verlauf].
 *
 * Zuverlässig zuerst (Anforderung Nr. 1):
 * - Eine geschriebene Nachricht liegt sofort im Verlauf und im Ausgang, beides in einem Vorgang. Der Ausgang
 *   wird abgearbeitet, sobald der Server erreichbar ist, auch nach einem Neustart der App.
 * - Eine angekommene Nachricht wird erst quittiert (und damit beim Server gelöscht), wenn sie samt
 *   weitergedrehter Ratsche in der Ablage liegt ([Geraet.entschluesseln] mit Vorgang).
 * - Doppeltes (Websocket und Push, erneutes Senden) erkennt er an der Kennung des Servers und an der
 *   Kennung der Nachricht.
 * - Was sich nicht entschlüsseln lässt, wird quittiert und erscheint als „unlesbar“, damit nichts still
 *   verschwindet und das Postfach nicht hängt.
 *
 * Alles, was die Ablage oder das Gerät anfasst, läuft nacheinander unter einer Sperre. Netzaufrufe laufen
 * außerhalb, damit Empfangen nicht auf ein langsames Senden wartet. Alle Aufrufe blockieren.
 */
class Brieftraeger private constructor(
    private val ablage: Ablage,
    private val postamt: Postamt,
    private val uhr: () -> Long,
    private val anhaenge: Anhangsablage,
) : Briefdienst {
    private val zustand = Any()
    private val sendeSperre = Any()
    private val nachsendeSperre = Any()
    private val ladeSperre = Any()
    private val geraet = Geraet.oeffnen(ablage)
    private val beobachter = CopyOnWriteArrayList<Beobachter>()
    private val arbeiter: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "Brieftraeger").apply { isDaemon = true }
    }

    /** Eigener Faden für Anrufsignale (seit M9a), damit sie nicht hinter einem großen Anhang im Ausgang warten. */
    private val anrufArbeiter: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Anrufsignale").apply { isDaemon = true }
    }

    /** Angekommene Anrufsignale, die nach dem Ablegen an [anrufempfang] gehen (unter der Sperre `zustand`). */
    private val anrufeAngekommen = ArrayList<Pair<Geraeteadresse, Inhalt.Anruf>>()

    /** Bekommt angekommene Anrufsignale (seit M9a). Ohne Empfänger verfallen sie. */
    @Volatile var anrufempfang: Anrufempfang? = null

    @Volatile private var turnGemerkt: Turnzugang? = null

    /** Bekommt [Protokollereignis]se (seit dem Paket „Logging“), nie Inhalte. Ohne Empfänger verfallen sie. */
    @Volatile var protokollant: Protokollant? = null

    private fun vermerken(ereignis: Protokollereignis, zahl: Long = 0) {
        try {
            protokollant?.vermerken(ereignis, zahl)
        } catch (_: Exception) {
            // bewusst still: nur ein Protokoll
        }
    }

    /** Zuletzt vermerkter Fehlercode je Ereignis, damit Wiederholungen ohne Netz das Protokoll nicht fluten. */
    private val letzteFehler = java.util.concurrent.ConcurrentHashMap<Protokollereignis, Long>()

    /** Vermerkt einen Fehler nur, wenn er sich vom letzten gleicher Art unterscheidet. [fehlerVorbei] setzt das zurück. */
    private fun fehlerVermerken(ereignis: Protokollereignis, fehler: Throwable) {
        val code = Fehlercode.von(fehler)
        if (letzteFehler.put(ereignis, code) != code) vermerken(ereignis, code)
    }

    private fun fehlerVorbei(vararg ereignisse: Protokollereignis) = ereignisse.forEach { letzteFehler.remove(it) }

    override val adresse: Geraeteadresse get() = geraet.adresse

    /** Nur zum Lesen. Geschrieben wird über die Methoden des Briefträgers. */
    override val verlauf: Verlauf = Verlauf(ablage)

    /** Name, mit dem sich dieses Handy anderen zeigt (in Einladungen und der Vorstellung). */
    val eigenerName: String get() = eigenerNameIn(ablage)

    private fun eigenerNameIn(a: Ablage): String = a.lesen(NAME)?.let { Leser(it).text(Inhalt.MAX_NAME) } ?: ""

    /**
     * Unter welchem Namen sich das Konto anderen zeigt (Kontaktcode, Vorstellung, Gruppen). Am Handy der [eigenerName].
     * Am PC steht dort der Rechnername, deshalb sagt ihm das Handy den richtigen ([Inhalt.Kontoname]), `null`, solange er fehlt.
     */
    override val kontoname: String? get() = kontonameIn(ablage)

    private fun kontonameIn(a: Ablage): String? =
        if (!istPc(a)) eigenerNameIn(a) else a.lesen(KONTONAME)?.let { Leser(it).text(Inhalt.MAX_NAME) }

    /** Ob dieses Gerät ein gekoppelter PC ist. Die ersten PCs (bis 18.12.2026) haben die Marke nicht, aber nie die Nummer des Handys. */
    private fun istPc(a: Ablage): Boolean = a.lesen(PC_GERAET) != null || adresse.geraet != HAUPTGERAET

    override val server: String get() = postamt.basis.toString().removeSuffix("/")

    @Volatile override var verbindung: Verbindung = Verbindung.AUS
        private set

    override fun beobachten(b: Beobachter) = beobachter.add(b)

    override fun nichtMehrBeobachten(b: Beobachter) = beobachter.remove(b)

    private fun melden() = beobachter.forEach { b -> leise { b.geaendert() } }

    // --- Sende-Fortschritt (seit dem Paket „Sende-Fortschritt“) ----------------------------------------------

    private val sendefortschritte = java.util.concurrent.ConcurrentHashMap<String, Sendefortschritt>()
    private val fortschrittBeobachter = CopyOnWriteArrayList<Beobachter>()
    @Volatile private var fortschrittGemeldet = 0L

    /** Ab welchem Byte das Hochladen je Anhang zuletzt im Protokoll steht, damit Wiederholungen es nicht fluten. */
    private val hochladenVermerkt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Wie weit der Anhang der eigenen Nachricht [kennung] an [konto] beim Hochladen ist, oder `null`, wenn gerade keiner
     * hochgeht oder er schon oben ist. Nur im Speicher: Nach einem Neustart steht er wieder da, sobald es weitergeht.
     */
    override fun sendefortschritt(konto: String, kennung: Nachrichtenkennung): Sendefortschritt? = sendefortschritte["$konto/$kennung"]

    /** Alle [sendefortschritt]e der Nachrichten an [konto], nach Kennung der Nachricht (als Text). */
    fun sendefortschritte(konto: String): Map<String, Sendefortschritt> =
        sendefortschritte.filterKeys { it.startsWith("$konto/") }.mapKeys { it.key.removePrefix("$konto/") }

    /**
     * Wird gerufen, wenn sich ein [sendefortschritt] ändert, höchstens etwa alle [FORTSCHRITT_TAKT_MS]. Getrennt von
     * [beobachten], damit die Oberfläche dafür nicht den ganzen Verlauf neu liest.
     */
    override fun fortschrittBeobachten(b: Beobachter) = fortschrittBeobachter.add(b)

    override fun fortschrittNichtMehrBeobachten(b: Beobachter) = fortschrittBeobachter.remove(b)

    private fun fortschrittMelden() = fortschrittBeobachter.forEach { b -> leise { b.geaendert() } }

    private fun fortschrittSetzen(schluessel: String, neu: Sendefortschritt, immer: Boolean = false) {
        sendefortschritte[schluessel] = neu
        val jetzt = System.currentTimeMillis()
        if (immer || jetzt - fortschrittGemeldet >= FORTSCHRITT_TAKT_MS) {
            fortschrittGemeldet = jetzt
            fortschrittMelden()
        }
    }

    private inline fun <T> vorgang(block: (Vorgang) -> T): T = synchronized(zustand) {
        val vorgang = Vorgang(ablage)
        val ergebnis = block(vorgang)
        vorgang.fertig()
        ergebnis
    }

    // --- Anrufe (seit M9a) ----------------------------------------------------------------------------------

    /** Eigener Identitätsschlüssel (33 Bytes, wie libsignal ihn serialisiert), für RingRTC. */
    val eigeneIdentitaet: ByteArray get() = synchronized(zustand) { geraet.eigeneIdentitaet() }

    /** Identitätsschlüssel eines Kontakts, wie ihn dieses Handy kennt, oder `null`. */
    fun identitaet(konto: String): ByteArray? = synchronized(zustand) { geraet.identitaet(konto) }

    /** Wie weit der Schlüssel von [konto] geprüft ist, oder `null`, wenn dieses Handy ihn nicht kennt. */
    override fun vertrauen(konto: String): Vertrauen? = synchronized(zustand) { geraet.vertrauen(konto) }

    override fun schluesselmarke(konto: String): String? = synchronized(zustand) { geraet.schluesselmarke(konto) }

    override fun neueSchluessel(): Map<String, String> = synchronized(zustand) { geraet.neueSchluessel() }

    override fun neuenSchluesselGesehen(konto: String, marke: String) {
        synchronized(zustand) { geraet.schluesselwechselGesehen(konto, marke) }
        melden()
    }

    /**
     * „Trotzdem weiterschreiben“ (seit dem Paket „Schlüssel prüfen“): nimmt den neuen Schlüssel eines geprüften
     * Kontakts an ([Vertrauen.GEAENDERT]), er gilt danach als ungeprüft. Nachrichten an ihn, die deshalb in den
     * letzten [NOCHMAL_MS] „nicht gesendet“ wurden (Text und Anhänge, in Gruppen nur an ihn), gehen noch einmal hinaus,
     * mit derselben Kennung. Bei jedem anderen Stand tut es nichts, ebenso wenn inzwischen ein anderer Schlüssel gilt
     * als der gezeigte ([marke] aus [schluesselmarke]).
     */
    override fun aenderungAnnehmen(konto: String, marke: String) {
        val angenommen = vorgang { v ->
            val speicher = Schluesselspeicher(v)
            if (speicher.vertrauen(konto) != Vertrauen.GEAENDERT || speicher.marke(konto) != marke) return@vorgang false
            speicher.vertrauenSetzen(konto, Vertrauen.UNGEPRUEFT)
            speicher.wechselGesehen(konto)
            nochmalSenden(v, konto)
            true
        }
        if (!angenommen) return
        melden()
        anstossen()
    }

    /**
     * Legt Nachrichten an [konto], die in den letzten [NOCHMAL_MS] „nicht gesendet“ wurden (Text und Anhänge, in
     * Gruppen nur an ihn), mit derselben Kennung wieder in den Ausgang. Aufgerufen, wenn ein geänderter Schlüssel wieder gilt:
     * nach „Trotzdem weiterschreiben“, nach einem Beleg aus einer Ersatzeinladung oder einem gescannten Kontaktcode.
     * Was aus einem anderen Grund nicht hinausging, scheitert dann eben noch einmal.
     */
    private fun nochmalSenden(v: Ablage, konto: String) {
        val verlauf = Verlauf(v)
        inGruppenNachreichen(v, verlauf, konto)
        if (verlauf.gruppe(konto) != null || !verlauf.gibtEs(konto)) return
        val ab = uhr() - NOCHMAL_MS
        for (n in verlauf.nachrichten(konto, NOCHMAL_HOECHSTENS)) {
            if (n.richtung != Richtung.AUS || n.zustand != Zustand.NICHT_GESENDET || n.geloescht != null) continue
            // Eine verfallene Nachricht zählt ab dem letzten Versuch, sie selbst ist längst älter.
            if (maxOf(n.zeit, erneutGemerkt(n, v)?.zeit ?: 0L) < ab) continue
            if (wiederEinreihen(v, verlauf, konto, n)) verlauf.zustandSetzen(konto, n.kennung, Zustand.WARTET)
        }
    }

    /**
     * Holt in Gruppen nach, was am geänderten Schlüssel von [konto] scheiterte. Neu Geschriebenes steht für das Mitglied
     * auf „nicht gesendet“ und geht, auf jedem Gerät, wie zu zweit noch einmal hinaus. Nachgesendetes (nur Handy) blieb
     * „gesendet“ stehen ([gruppeSenden]).
     */
    private fun inGruppenNachreichen(v: Ablage, verlauf: Verlauf, konto: String) {
        val liegtSchon by lazy(LazyThreadSafetyMode.NONE) { imAusgang() }
        val ab = uhr() - NOCHMAL_MS
        for (gruppe in verlauf.gruppen()) {
            if (!gruppe.aktiv || konto !in gruppe.mitglieder) continue
            for (n in verlauf.nachrichten(gruppe.kennung, NOCHMAL_HOECHSTENS)) {
                if (n.richtung != Richtung.AUS || n.geloescht != null) continue
                // Erst die Frist, die Haken je Mitglied kosten mehr Zugriffe.
                if (maxOf(n.zeit, erneutGemerkt(n, v)?.zeit ?: 0L) < ab) continue
                if (verlauf.haken(gruppe.kennung, n.kennung)[konto] != Zustand.NICHT_GESENDET) continue
                // In der normalen Reihe, damit eine spätere Bearbeitung sie nicht überholt und „Bei mir löschen“ sie noch findet.
                if (wiederEinreihen(v, verlauf, gruppe.kennung, n, nurOffene = true)) verlauf.hakenSetzen(gruppe.kennung, n.kennung, konto, Zustand.WARTET)
            }
            if (adresse.geraet != HAUPTGERAET) continue
            for (kennung in verlauf.nurGesendete(gruppe.kennung, bis = Long.MAX_VALUE, hoechstens = NOCHMAL_HOECHSTENS)) {
                if (verlauf.haken(gruppe.kennung, kennung)[konto] != Zustand.GESENDET || gruppe.kennung to kennung in liegtSchon) continue
                nachreichen(v, verlauf, gruppe.kennung, kennung)
            }
        }
    }

    /**
     * Legt [n] mit derselben Kennung wieder in den Ausgang, mit [nachrang] erst nach allem anderen, mit [nurOffene] in
     * einer Gruppe nur an die, bei denen sie noch wartet. `false`, wenn es dafür nichts (mehr) zu schicken gibt.
     */
    private fun wiederEinreihen(v: Ablage, verlauf: Verlauf, konto: String, n: Nachricht, nachrang: Boolean = false, nurOffene: Boolean = false): Boolean {
        val gruppe = if (verlauf.gruppe(konto) != null) konto else null
        when (n.art) {
            Nachrichtenart.TEXT -> {
                auftrag(v, konto, Inhalt.Text(n.kennung, n.zeit, n.text ?: return false, gruppe = gruppe), kopie = true, nachrang = nachrang, nurOffene = nurOffene)
                n.zitat?.let { auftrag(v, konto, Inhalt.Antwort(Nachrichtenkennung.neu(), n.zeit, n.kennung, it, gruppe = gruppe), kopie = true, nachrang = nachrang, nurOffene = nurOffene) }
                n.linkvorschau?.let { auftrag(v, konto, Inhalt.Vorschau(Nachrichtenkennung.neu(), n.zeit, n.kennung, it, gruppe = gruppe), kopie = true, nachrang = nachrang, nurOffene = nurOffene) }
            }
            Nachrichtenart.ABSTIMMUNG -> {
                val a = n.abstimmung ?: return false
                auftrag(v, konto, Inhalt.Abstimmung(n.kennung, n.zeit, n.text ?: return false, a.antworten, a.mehrere, gruppe = gruppe), kopie = true, nachrang = nachrang, nurOffene = nurOffene)
                verlauf.ersetzteVon(konto, n.kennung)?.let {
                    auftrag(v, konto, Inhalt.AbstimmungErsetzt(Nachrichtenkennung.neu(), n.bearbeitet ?: n.zeit, n.kennung, it, gruppe = gruppe), kopie = true, nachrang = nachrang, nurOffene = nurOffene)
                    // Für ältere Fassungen auch das Ende der alten, sonst bliebe sie dort offen.
                    auftrag(v, konto, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), n.bearbeitet ?: n.zeit, it, gruppe = gruppe), kopie = true, nachrang = nachrang, nurOffene = nurOffene)
                }
                // Auch ihr Ende ist mit verfallen, sonst käme sie als offene an.
                a.beendet?.let { auftrag(v, konto, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), it, n.kennung, gruppe = gruppe), kopie = true, nachrang = nachrang, nurOffene = nurOffene) }
            }
            // Seit dem Paket „Kontakt teilen“: eine Karte, zu der schon das Ja kam (die Frage ist verbraucht).
            Nachrichtenart.KONTAKTKARTE -> {
                val code = n.kontakt?.code?.takeIf { n.kontakt.stufe == Kontaktstufe.JA } ?: return false
                auftrag(v, konto, Inhalt.Kontaktkarte(n.kennung, n.zeit, code), kopie = true, nachrang = nachrang, nurOffene = nurOffene)
            }
            Nachrichtenart.ANHANG -> {
                if (verlauf.anhang(konto, n.kennung) == null) return false
                ausgangSchreiben(v, Schreiber().byte(FORMAT_HOCHLADEN).text(konto).byte(kopierbyte(kopie = true, nurOffene = nurOffene)).roh(n.kennung.bytes).lang(n.zeit).also {
                    if (n.text == null) it.byte(0) else it.byte(1).text(n.text)
                }.fertig(), nachrang)
            }
            else -> return false
        }
        return true
    }

    // --- Verfallene Nachrichten (Paket „Nicht angekommen“) --------------------------------------------------

    /**
     * Ob die eigene Nachricht beim Server verfallen sein kann: hinausgegangen, seit [VERFALL_MS] ohne „angekommen“.
     * [Verfall.WIRD_VERSUCHT], solange der Briefträger es noch selbst versucht oder auf die Antwort eines erneuten
     * Sendens wartet, danach [Verfall.NICHT_ANGEKOMMEN]. `null`, wenn alles in Ordnung ist.
     */
    override fun verfall(n: Nachricht): Verfall? {
        val jetzt = uhr()
        // Zuerst das Alter: Die Oberfläche fragt für jede Nachricht.
        if (jetzt - n.zeit <= VERFALL_MS || !kannVerfallen(n)) return null
        val merk = erneutGemerkt(n)
        val gesendet = merk?.zeit ?: n.zeit
        val wartet = jetzt - gesendet <= VERFALL_MS
        val versuche = merk?.anzahl ?: 0
        if (versuche == 0) {
            if (wartet || gesendet < (zeitpunkt(VERFALL_AB) ?: jetzt) - VERFALL_RUECKBLICK_MS || bestaetigungVerpasst(gesendet, jetzt)) return null
        } else if (wartet) {
            return Verfall.WIRD_VERSUCHT
        }
        return if (versuche < VERFALL_VERSUCHE && gehtVonSelbst(n)) Verfall.WIRD_VERSUCHT else Verfall.NICHT_ANGEKOMMEN
    }

    /** „Erneut senden“ unter einer [Verfall.NICHT_ANGEKOMMEN]en Nachricht. Liefert `false`, wenn nichts hinausgeht. */
    override fun erneutSenden(konto: String, kennung: Nachrichtenkennung): Boolean {
        val gesendet = vorgang { v ->
            val verlauf = Verlauf(v)
            val n = verlauf.nachricht(konto, kennung) ?: return@vorgang false
            verfall(n) == Verfall.NICHT_ANGEKOMMEN && neuVersuchen(v, verlauf, n)
        }
        melden()
        if (gesendet) anstossen()
        return gesendet
    }

    /**
     * Schickt höchstens [VERFALL_VERSUCHE] mal von selbst neu, was seit [VERFALL_MS] ohne „angekommen“ ist. Der
     * Empfänger erkennt Doppeltes an der Kennung und bestätigt es noch einmal. Nur das Handy (Gerät 1), höchstens
     * alle [VERFALL_PRUEFEN_MS]. Gesucht wird außerhalb der Sperre, damit der Empfang nicht wartet, und ein beschädigter
     * Eintrag hält nur seine eigene Nachricht auf. Liefert `true`, wenn etwas im Ausgang liegt.
     */
    private fun verfalleneNeuSenden(): Boolean {
        val jetzt = uhr()
        vorgang { v -> if (v.lesen(VERFALL_AB) == null) v.schreiben(VERFALL_AB, Schreiber().lang(jetzt).fertig()) }
        if (adresse.geraet != HAUPTGERAET) return false
        val zuletzt = zeitpunkt(VERFALL_GEPRUEFT)
        if (zuletzt != null && jetzt - zuletzt in 0 until VERFALL_PRUEFEN_MS) return false
        vorgang { it.schreiben(VERFALL_GEPRUEFT, Schreiber().lang(jetzt).fertig()) }
        var etwas = false
        var geaendert = false
        for (konto in verlauf.konten()) {
            for (kennung in verlauf.nurGesendete(konto, bis = jetzt - VERFALL_MS, hoechstens = NOCHMAL_HOECHSTENS)) {
                leise({ fehlerVermerken(Protokollereignis.HINTERGRUND_FEHLER, it) }) {
                    vorgang { v ->
                        val verlauf = Verlauf(v)
                        val n = verlauf.nachricht(konto, kennung)
                        if (n != null && verfall(n) == Verfall.WIRD_VERSUCHT && jetzt - (erneutGemerkt(n, v)?.zeit ?: n.zeit) > VERFALL_MS) {
                            geaendert = true
                            if (neuVersuchen(v, verlauf, n)) etwas = true
                        }
                    }
                }
            }
        }
        if (geaendert) melden()
        return etwas
    }

    /**
     * Beim Server ging ein Postfach verloren ([wechsel] ist neu), etwa weil jemand ein neues Handy hat. Wessen, sagt er
     * nicht. Deshalb geht noch einmal hinaus, was in den letzten [VERFALL_MS] niemand bestätigt hat. Wer es schon hat,
     * erkennt es an der Kennung und bestätigt es noch einmal. Nur das Handy (Gerät 1), nur bei einer Änderung. Wer noch
     * keinen Wert kennt (neue Fassung der App), für den zählt ein leerer: Steht beim Server schon einer, ging schon etwas
     * verloren. Ältere Server nennen keinen.
     */
    private fun nachsenden(wechsel: String?) {
        if (wechsel == null || adresse.geraet != HAUPTGERAET) return
        // Abholen und Hintergrund sehen den neuen Wert oft zugleich.
        synchronized(nachsendeSperre) {
            val bisher = synchronized(zustand) { ablage.lesen(WECHSEL) }?.decodeToString().orEmpty()
            if (bisher == wechsel) return
            val liegtSchon = synchronized(zustand) { imAusgang() }
            for (konto in verlauf.konten()) {
                for (kennung in verlauf.nurGesendete(konto, bis = Long.MAX_VALUE, hoechstens = NOCHMAL_HOECHSTENS)) {
                    if (konto to kennung in liegtSchon) continue
                    leise({ fehlerVermerken(Protokollereignis.HINTERGRUND_FEHLER, it) }) {
                        vorgang { v -> nachreichen(v, Verlauf(v), konto, kennung) }
                    }
                }
            }
            // Zuletzt: Bricht es vorher ab, fängt es noch einmal an.
            vorgang { it.schreiben(WECHSEL, wechsel.encodeToByteArray()) }
        }
    }

    /** Nachrichten, die im Ausgang liegen, als Gespräch und Kennung. */
    private fun imAusgang(): Set<Pair<String, Nachrichtenkennung>> =
        ablage.schluessel(AUSGANG).mapNotNull { auftragLesen(it) }.filter { it.zeigtSich }.map { it.konto to it.kennung }.toSet()

    /**
     * Schickt eine unbestätigte Nachricht noch einmal, ohne es als Versuch zu zählen. Die Zeit merkt es sich, damit
     * [nochmalSenden] sie findet, wenn es am geänderten Schlüssel scheitert.
     */
    private fun nachreichen(v: Ablage, verlauf: Verlauf, konto: String, kennung: Nachrichtenkennung) {
        val jetzt = uhr()
        val n = verlauf.nachricht(konto, kennung) ?: return
        val merk = erneutGemerkt(n, v)
        // Älteres ist Sache von [verfalleneNeuSenden].
        if (!kannVerfallen(n) || jetzt - (merk?.zeit ?: n.zeit) > VERFALL_MS) return
        if (gehtVonSelbst(n)) {
            // Kleine Anhänge lädt es neu hoch, der Server kann sie mit verloren haben.
            verlauf.anhang(konto, kennung)?.takeIf { anhaenge.laenge(it.lokal) != null }?.let { verlauf.anhangSetzen(konto, kennung, it.ohneAblage()) }
        } else if (jetzt - n.zeit > VERFALL_MS - GROSS_REST_MS) {
            // Ein großer geht mit dem alten Verweis. Verfällt die Datei beim Server bald, käme er an und ließe sich nicht
            // mehr laden. Dann bleibt es bei „Erneut senden“ nach [VERFALL_MS].
            return
        }
        if (wiederEinreihen(v, verlauf, konto, n, nachrang = true)) erneutMerken(v, n, jetzt, merk?.anzahl ?: 0)
    }

    private fun kannVerfallen(n: Nachricht): Boolean {
        if (n.richtung != Richtung.AUS || n.geloescht != null || n.gespraech == adresse.konto) return false
        if (n.art !in VERFALLBAR) return false
        val gruppe = verlauf.gruppe(n.gespraech)
            ?: return n.zustand == Zustand.GESENDET
        return gruppe.aktiv && verlauf.haken(n.gespraech, n.kennung).any { (konto, z) -> z == Zustand.GESENDET && konto in gruppe.mitglieder }
    }

    /** Große Anhänge lädt nur der Mensch noch einmal hoch, wie beim Empfangen (mobile Daten). */
    private fun gehtVonSelbst(n: Nachricht): Boolean = (n.anhang?.groesse ?: 0L) <= AUTOMATISCH_MAX

    private fun zeitpunkt(schluessel: String): Long? = synchronized(zustand) { ablage.lesen(schluessel) }?.let { Leser(it).lang() }

    /** Merkt, wann dieses Gerät zuletzt beim Server war, und eine Lücke, in der Bestätigungen dort verfallen sein können. */
    private fun verbindungMerken() = vorgang { v ->
        val jetzt = uhr()
        val zuletzt = v.lesen(VERBUNDEN_ZULETZT)?.let { Leser(it).lang() }
        if (zuletzt != null && jetzt - zuletzt > VERFALL_MS) v.schreiben(VERBUNDEN_LUECKE, Schreiber().lang(jetzt).fertig())
        v.schreiben(VERBUNDEN_ZULETZT, Schreiber().lang(jetzt).fertig())
    }

    /**
     * War der PC länger als [VERFALL_MS] aus, kann „angekommen“ für ihn verfallen sein. Dann weiß er nichts und sagt
     * nichts. Das Handy sendet in dem Fall neu und bekommt die Bestätigung noch einmal.
     */
    private fun bestaetigungVerpasst(gesendet: Long, jetzt: Long): Boolean {
        if (adresse.geraet == HAUPTGERAET) return false
        val zuletzt = zeitpunkt(VERBUNDEN_ZULETZT)
        return zuletzt != null && jetzt - zuletzt > VERFALL_MS || gesendet < (zeitpunkt(VERBUNDEN_LUECKE) ?: Long.MIN_VALUE)
    }

    private class Erneut(val zeit: Long, val anzahl: Int)

    private fun erneutGemerkt(n: Nachricht, v: Ablage = ablage): Erneut? =
        v.lesen("$ERNEUT${n.gespraech}/${n.kennung}")?.let { Leser(it).let { l -> Erneut(l.lang(), l.byte()) } }

    private fun erneutMerken(v: Ablage, n: Nachricht, zeit: Long, anzahl: Int) =
        v.schreiben("$ERNEUT${n.gespraech}/${n.kennung}", Schreiber().lang(zeit).byte(minOf(anzahl, VERFALL_VERSUCHE)).fertig())

    /**
     * Reiht [n] neu ein und merkt sich Zeit und Zahl der Versuche. Ein Anhang wird neu hochgeladen. Gibt es nichts
     * mehr zu schicken (die Datei fehlt), wird [n] „nicht gesendet“.
     */
    private fun neuVersuchen(v: Ablage, verlauf: Verlauf, n: Nachricht): Boolean {
        val anhang = if (n.art == Nachrichtenart.ANHANG) verlauf.anhang(n.gespraech, n.kennung)?.takeIf { anhaenge.laenge(it.lokal) != null } else null
        // Der Server hat auch den Anhang nach 30 Tagen gelöscht.
        anhang?.let { verlauf.anhangSetzen(n.gespraech, n.kennung, it.ohneAblage()) }
        if (n.art == Nachrichtenart.ANHANG && anhang == null || !wiederEinreihen(v, verlauf, n.gespraech, n, nachrang = true)) {
            verlauf.verfalleneNichtGesendet(n.gespraech, n.kennung)
            return false
        }
        erneutMerken(v, n, uhr(), (erneutGemerkt(n, v)?.anzahl ?: 0) + 1)
        return true
    }

    /** Ging eine Nachricht erst lange nach dem Schreiben hinaus (oder noch einmal), zählen die 30 Tage ab jetzt. */
    private fun hinausgegangen(v: Ablage, verlauf: Verlauf, konto: String, kennung: Nachrichtenkennung) {
        val n = verlauf.nachricht(konto, kennung) ?: return
        val merk = erneutGemerkt(n, v)
        val jetzt = uhr()
        if (merk != null || jetzt - n.zeit > SPAET_MS) erneutMerken(v, n, jetzt, merk?.anzahl ?: 0)
    }

    /**
     * Schickt ein Anrufsignal an [konto], einen Kontakt (Gespräch zu zweit, keine Gruppe). Es geht sofort auf einem
     * eigenen Faden hinaus, versiegelt (das Angebot `dringend` wie Text), aber nicht durch den Ausgang: Es steht nicht in der
     * Ablage und nicht im Verlauf, und ist der Server nicht erreichbar, versucht er es nur, solange es nicht
     * verfallen ist ([ANRUF_MS]). Signale an dasselbe Konto gehen in der Reihenfolge hinaus, in der sie kommen.
     * [fertig] meldet, ob der Server es angenommen hat (für `messageSent` und `messageSendFailure` von RingRTC).
     */
    fun anrufSignal(konto: String, signal: Anrufsignal, fertig: ((Boolean) -> Unit)? = null) {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        require(verlauf.gibtEs(konto) && verlauf.gruppe(konto) == null) { "Kein Kontakt" }
        val inhalt = Inhalt.Anruf(Nachrichtenkennung.neu(), uhr(), signal)
        val auftrag = Runnable {
            var gesendet = false
            while (true) {
                try {
                    senden(konto, inhalt, ausserSich = false)
                    gesendet = true
                    break
                } catch (fehler: Netzfehler) {
                    if (fehler.art == Netzfehlerart.ANMELDEN) {
                        verbindung = Verbindung.ABGEMELDET
                        melden()
                        break
                    }
                    val nochmal = fehler.art in setOf(Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER, Netzfehlerart.SERVER) &&
                        uhr() - inhalt.zeit + ANRUF_PAUSE_MS < ANRUF_MS
                    if (!nochmal) break
                    try {
                        Thread.sleep(ANRUF_PAUSE_MS)
                    } catch (_: InterruptedException) {
                        break
                    }
                } catch (_: Exception) {
                    // Geänderter Schlüssel eines geprüften Kontakts, kein Bündel: dieser Anruf geht nicht.
                    break
                }
            }
            fertig?.let { f -> leise { f(gesendet) } }
        }
        try {
            anrufArbeiter.execute(auftrag)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            fertig?.let { f -> leise { f(false) } }
        }
    }

    /**
     * Zugang zum Vermittlungsknoten für Anrufe vom eigenen Server, gemerkt, solange er noch mindestens
     * [TURN_REST_MS] gilt. `null`, wenn der Server keinen anbietet, dann kommt seit M10c kein Anruf zustande (die App ruft nur über
     * den Vermittlungsknoten an). Ohne Netz wirft es.
     */
    fun turn(): Turnzugang? {
        turnGemerkt?.takeIf { it.gueltigBis - uhr() >= TURN_REST_MS }?.let { return it }
        val antwort = postamt.turn() ?: return null
        val server = antwort.server.mapNotNull { s ->
            val adressen = s.urls.filter { u -> TURN_SCHEMATA.any { u.startsWith(it) } }
            if (adressen.isEmpty()) null else Iceserver(adressen, s.benutzer, s.kennwort)
        }
        if (server.isEmpty()) return null
        return Turnzugang(server, antwort.gueltigBis).also { turnGemerkt = it }
    }

    /**
     * Vermerkt einen Anruf mit [konto] im Verlauf (seit M9b), nur auf diesem Handy: Er geht nie hinaus und bekommt
     * keine Bestätigung. [eingehend] mit [Anrufausgang.VERPASST] bleibt ungelesen, bis das Gespräch offen ist (so
     * zeigen Liste und Benachrichtigung den verpassten Anruf), alles andere gilt sofort als gelesen. [zeit] ist der
     * Beginn des Anrufs, [dauerMs] nur bei [Anrufausgang.GESPROCHEN].
     */
    fun anrufVermerken(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long = 0, video: Boolean = false, zeit: Long = uhr()): Nachricht {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        require(dauerMs >= 0 && (dauerMs == 0L || ausgang == Anrufausgang.GESPROCHEN)) { "Dauer passt nicht" }
        val richtung = if (eingehend) Richtung.EIN else Richtung.AUS
        val zustand = when {
            eingehend && ausgang == Anrufausgang.VERPASST -> Zustand.NEU
            eingehend -> Zustand.GELESEN
            else -> Zustand.GESENDET
        }
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            require(verlauf.gibtEs(konto) && verlauf.gruppe(konto) == null) { "Kein Kontakt" }
            verlauf.anlegen(
                konto, Nachrichtenkennung.neu(), richtung, Nachrichtenart.ANRUF, null, zeit, uhr(), zustand,
                anruf = Anrufvermerk(ausgang, dauerMs, video),
            )!!
        }
        melden()
        return nachricht
    }

    /** Gibt die Anrufsignale aus [verarbeiten] an [anrufempfang], außerhalb jeder Sperre. */
    private fun anrufeMelden(liste: List<Pair<Geraeteadresse, Inhalt.Anruf>>) {
        if (liste.isEmpty()) return
        val empfang = anrufempfang ?: return
        for ((von, anruf) in liste) {
            val identitaet = identitaet(von.konto) ?: continue
            leise { empfang.signal(von, anruf.signal, (uhr() - anruf.zeit).coerceAtLeast(0), identitaet) }
        }
    }

    // --- Schreiben und Lesen --------------------------------------------------------------------------------

    /**
     * Schreibt [text] an [konto]: sofort in Verlauf und Ausgang, zugestellt wird im Hintergrund ([anstossen]). Seit
     * dem Paket „Antworten“ antwortet sie mit [antwortAuf] auf eine Nachricht desselben Gesprächs ([kannAntworten]).
     */
    override fun schreiben(konto: String, text: String, antwortAuf: Nachrichtenkennung?): Nachricht {
        require(Geraeteadresse.istKonto(konto)) { "Kein Konto" }
        require(text.isNotBlank()) { "Leerer Text" }
        val jetzt = uhr()
        val gruppe = gruppeZumSchreiben(konto)
        val zitat = antwortAuf?.let { zitatFuer(verlauf, konto, it) }
        val inhalt = Inhalt.Text(Nachrichtenkennung.neu(), jetzt, text, gruppe = gruppe?.kennung)
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val n = verlauf.anlegen(konto, inhalt.kennung, Richtung.AUS, Nachrichtenart.TEXT, text, jetzt, jetzt, Zustand.WARTET, zitat = zitat)!!
            gruppe?.let { verlauf.hakenAnlegen(it.kennung, inhalt.kennung, empfaenger(it)) }
            auftrag(v, konto, inhalt, kopie = true)
            // Seit dem Paket „Antworten“: der Text im alten Format (ältere Apps lesen ihn), das Zitat als Zusatz danach.
            zitat?.let { auftrag(v, konto, Inhalt.Antwort(Nachrichtenkennung.neu(), jetzt, inhalt.kennung, it, gruppe = gruppe?.kennung), kopie = true) }
            n
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Seit dem Paket „Link-Vorschau“: Das Handy hat die Seite des Links in der eigenen Textnachricht [kennung] an [konto]
     * abgerufen. Die [vorschau] steht sofort im Verlauf und geht als stiller Zusatz hinterher (Typ 69), die Nachricht
     * selbst ist da längst unterwegs. Liefert `false`, wenn es die Nachricht nicht gibt oder sie nicht dem Gespräch gehört.
     */
    override fun vorschauAnhaengen(konto: String, kennung: Nachrichtenkennung, vorschau: Linkvorschau): Boolean {
        val gesendet = vorgang { v ->
            val verlauf = Verlauf(v)
            val n = verlauf.nachricht(konto, kennung)
            if (n == null || n.richtung != Richtung.AUS || n.art != Nachrichtenart.TEXT || n.linkvorschau != null || n.geloescht != null) {
                false
            } else {
                verlauf.vorschauSetzen(konto, kennung, null, vorschau)
                val gruppe = verlauf.gruppe(konto)?.kennung
                auftrag(v, konto, Inhalt.Vorschau(Nachrichtenkennung.neu(), n.zeit, kennung, vorschau, gruppe = gruppe), kopie = true)
                true
            }
        }
        if (gesendet) {
            melden()
            anstossen()
        }
        return gesendet
    }

    /**
     * Ob sich [n] weiterleiten lässt (seit dem Paket „Weiterleiten“): Text oder Anhang (Foto, Datei, Sprach- und
     * Videonachricht), ein Anhang nur, wenn er auf dem Handy liegt. Eigene Nachrichten, die nie hinausgingen, nicht.
     */
    override fun kannWeiterleiten(n: Nachricht): Boolean {
        if (n.richtung == Richtung.AUS && n.zustand == Zustand.NICHT_GESENDET) return false
        return when (n.art) {
            Nachrichtenart.TEXT -> !n.text.isNullOrBlank()
            Nachrichtenart.ANHANG -> n.anhang?.stand == Anhangsstand.DA
            else -> false
        }
    }

    /**
     * Schickt [kennung] aus dem Gespräch [von] als neue Nachricht an [an] weiter (seit dem Paket „Weiterleiten“). Es geht
     * ein ganz gewöhnlicher Text oder Anhang hinaus, ohne Zitat und ohne Zusatz: Jede App-Fassung zeigt ihn wie eine
     * selbst geschriebene Nachricht. Ein Anhang wird dabei neu verschlüsselt (neuer Schlüssel, neue Datei) und in einem
     * Strom weitergereicht, auch bei großen Dateien ohne alles im Speicher zu halten.
     */
    override fun weiterleiten(von: String, kennung: Nachrichtenkennung, an: String): Nachricht {
        val quelle = verlauf.nachricht(von, kennung)
        require(quelle != null && kannWeiterleiten(quelle)) { "Das lässt sich nicht weiterleiten" }
        require(verlauf.gruppe(an) != null || vertrauen(an) != Vertrauen.GEAENDERT) { "Schlüssel geändert" }
        if (quelle.art == Nachrichtenart.TEXT) return schreiben(an, quelle.text!!)
        val eintrag = verlauf.anhang(von, kennung)!!
        val rohr = java.io.PipedInputStream(64 * 1024)
        val aus = java.io.PipedOutputStream(rohr)
        var fehler: Throwable? = null
        val leser = Thread {
            try {
                aus.use { anhangOeffnen(von, kennung, it) }
            } catch (t: Throwable) {
                fehler = t
                try { aus.close() } catch (_: java.io.IOException) { }
            }
        }
        leser.isDaemon = true
        leser.start()
        val nachricht = try {
            anhangSenden(an, rohr, eintrag.groesse, eintrag.art, eintrag.name, eintrag.dauerMs, quelle.text)
        } catch (e: Exception) {
            try { rohr.close() } catch (_: java.io.IOException) { }
            leser.join()
            // Die erste Ursache zählt: Scheiterte schon das Lesen, steht sie vor dem „Eingabe kürzer“ des Verschlüsselns.
            throw fehler?.also { it.addSuppressed(e) } ?: e
        }
        leser.join()
        fehler?.let { throw it }
        return nachricht
    }

    /**
     * Ob sich auf die Nachricht [n] antworten lässt (seit dem Paket „Antworten“): Text, Anhang oder Abstimmung (zitiert mit
     * ihrer Frage), eigene nur, wenn sie
     * hinausging. Ob man im Gespräch schreiben darf, sagt wie immer das Schreibfeld.
     */
    override fun kannAntworten(n: Nachricht): Boolean = reaktionsfaehig(n)

    /**
     * Das [Zitat] für eine Antwort auf [ziel] im Gespräch [konto]: wer sie schrieb, was sie ist und eine Zeile davon.
     * Die Nachricht muss in diesem Gespräch auf diesem Handy liegen.
     */
    private fun zitatFuer(verlauf: Verlauf, konto: String, ziel: Nachrichtenkennung): Zitat {
        val n = verlauf.nachricht(konto, ziel)
        require(n != null && kannAntworten(n)) { "Darauf lässt sich nicht antworten" }
        return Zitat.aus(n, adresse.konto)
    }

    /**
     * Ob sich die Nachricht [n] noch bearbeiten lässt (seit dem Paket „Nachrichten bearbeiten“): eigener Text, der
     * hinausgeht oder hinausging, höchstens [BEARBEITEN_MS] alt, in einer Gruppe nur, solange man darin ist. Zu zweit
     * nicht, solange sich der geprüfte Schlüssel des anderen geändert hat: Die Bearbeitung käme dann nie an.
     */
    override fun kannBearbeiten(n: Nachricht): Boolean {
        if (n.geloescht != null || n.richtung != Richtung.AUS || n.art != Nachrichtenart.TEXT || n.zustand == Zustand.NICHT_GESENDET) return false
        if (uhr() - n.zeit !in 0..BEARBEITEN_MS) return false
        val gruppe = verlauf.gruppe(n.gespraech) ?: return vertrauen(n.gespraech) != Vertrauen.GEAENDERT
        return gruppe.aktiv && empfaenger(gruppe).isNotEmpty()
    }

    /**
     * Ersetzt den Text der eigenen Nachricht [kennung] an [konto] durch [text] (seit dem Paket „Nachrichten
     * bearbeiten“): sofort im Verlauf, die [Inhalt.Bearbeitung] geht wie Text durch den Ausgang an das Gespräch und
     * die eigenen Geräte. Wie bei Signal nur bis [BEARBEITEN_MS] nach dem Senden ([kannBearbeiten]).
     */
    override fun bearbeiten(konto: String, kennung: Nachrichtenkennung, text: String): Nachricht {
        require(Geraeteadresse.istKonto(konto)) { "Kein Konto" }
        require(text.isNotBlank()) { "Leerer Text" }
        val jetzt = uhr()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val alt = verlauf.nachricht(konto, kennung)
            require(alt != null && kannBearbeiten(alt)) { "Lässt sich nicht bearbeiten" }
            if (alt.text == text) return@vorgang alt
            val gruppe = gruppeZumSchreiben(konto)
            // Immer neuer als die letzte Bearbeitung, auch wenn die Uhr zurückgestellt wurde (sonst nähme sie niemand an).
            val zeit = maxOf(jetzt, (alt.bearbeitet ?: 0L) + 1)
            check(verlauf.bearbeiten(konto, kennung, text, zeit))
            auftrag(v, konto, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), zeit, kennung, text, gruppe = gruppe?.kennung), kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Stellt an [konto] die Frage [frage] mit [antworten] zur Abstimmung (seit dem Paket „Abstimmungen“), bei [mehrere]
     * darf jeder mehr als eine wählen. Geht wie Text: sofort in Verlauf und Ausgang, mit Haken und Benachrichtigung.
     */
    override fun abstimmungSenden(konto: String, frage: String, antworten: List<String>, mehrere: Boolean): Nachricht {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        val f = frage.trim()
        val a = antworten.map { it.trim() }.filter { it.isNotEmpty() }
        require(Inhalt.abstimmungGueltig(f, a)) { "Abstimmung ungültig" }
        val jetzt = uhr()
        val gruppe = gruppeZumSchreiben(konto)
        val inhalt = Inhalt.Abstimmung(Nachrichtenkennung.neu(), jetzt, f, a, mehrere, gruppe = gruppe?.kennung)
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            verlauf.anlegen(konto, inhalt.kennung, Richtung.AUS, Nachrichtenart.ABSTIMMUNG, f, jetzt, jetzt, Zustand.WARTET)!!
            verlauf.abstimmungSetzen(konto, inhalt.kennung, a, mehrere)
            gruppe?.let { verlauf.hakenAnlegen(it.kennung, inhalt.kennung, empfaenger(it)) }
            auftrag(v, konto, inhalt, kopie = true)
            verlauf.nachricht(konto, inhalt.kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Ob sich zur Abstimmung [n] (noch) abstimmen lässt (seit dem Paket „Abstimmungen“): nicht beendet, eigene nur,
     * wenn sie hinausging, und im Gespräch wie bei [kannReagierenIn].
     */
    override fun kannAbstimmen(n: Nachricht): Boolean =
        n.art == Nachrichtenart.ABSTIMMUNG && n.abstimmung != null && n.abstimmung.beendet == null &&
            !(n.richtung == Richtung.AUS && n.zustand == Zustand.NICHT_GESENDET) && kannReagierenIn(n.gespraech)

    /** Ob dieses Konto die Abstimmung [n] beenden darf: nur wer sie gestellt hat, solange sie offen ist. */
    override fun kannBeenden(n: Nachricht): Boolean = n.richtung == Richtung.AUS && kannAbstimmen(n)

    /** Ob dieses Konto die Abstimmung [n] bearbeiten darf (seit dem Paket „Abstimmung bearbeiten“): wie [kannBeenden]. */
    override fun kannAbstimmungBearbeiten(n: Nachricht): Boolean = kannBeenden(n)

    /**
     * Bearbeitet die eigene Abstimmung [kennung] an [konto] (seit dem Paket „Abstimmung bearbeiten“, Variante B): Sie
     * geht mit [frage], [antworten] und [mehrere] als neue Abstimmung hinaus (unten im Chat, mit Benachrichtigung),
     * dazu [Inhalt.AbstimmungErsetzt] und das Ende der alten. Die alte verschwindet samt Stimmen, alle stimmen neu ab.
     * Ältere Fassungen sehen die alte beendet und die neue als neue Abstimmung. Liefert die neue.
     */
    override fun abstimmungBearbeiten(konto: String, kennung: Nachrichtenkennung, frage: String, antworten: List<String>, mehrere: Boolean): Nachricht {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        val f = frage.trim()
        val a = antworten.map { it.trim() }.filter { it.isNotEmpty() }
        require(Inhalt.abstimmungGueltig(f, a)) { "Abstimmung ungültig" }
        val jetzt = uhr()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val alt = verlauf.nachricht(konto, kennung)
            require(alt != null && kannAbstimmungBearbeiten(alt)) { "Lässt sich nicht bearbeiten" }
            val gruppe = gruppeZumSchreiben(konto)
            // Immer neuer als die alte, auch wenn die Uhr zurückgestellt wurde.
            val zeit = maxOf(jetzt, alt.zeit + 1)
            val neu = Inhalt.Abstimmung(Nachrichtenkennung.neu(), zeit, f, a, mehrere, gruppe = gruppe?.kennung)
            verlauf.anlegen(konto, neu.kennung, Richtung.AUS, Nachrichtenart.ABSTIMMUNG, f, zeit, jetzt, Zustand.WARTET)!!
            verlauf.abstimmungSetzen(konto, neu.kennung, a, mehrere)
            gruppe?.let { verlauf.hakenAnlegen(it.kennung, neu.kennung, empfaenger(it)) }
            auftrag(v, konto, neu, kopie = true)
            auftrag(v, konto, Inhalt.AbstimmungErsetzt(Nachrichtenkennung.neu(), zeit, neu.kennung, kennung, gruppe = gruppe?.kennung), kopie = true)
            // Für ältere Fassungen: Dort bleibt die alte stehen, beendet, damit niemand mehr darin abstimmt.
            verlauf.abstimmungBeenden(konto, kennung, zeit)
            auftrag(v, konto, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), zeit, kennung, gruppe = gruppe?.kennung), kopie = true)
            verlauf.ersetzenMerken(konto, kennung, neu.kennung, Richtung.AUS, null, zeit)
            verlauf.nachricht(konto, neu.kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Gibt die eigene Stimme zur Abstimmung [kennung] an [konto] ab (seit dem Paket „Abstimmungen“): [auswahl] sind
     * die Nummern der Antworten, leer nimmt die Stimme zurück. Sofort im Verlauf, die [Inhalt.Stimme] geht wie eine
     * Reaktion an das Gespräch (in Gruppen an alle Mitglieder) und die eigenen Geräte.
     */
    fun abstimmen(konto: String, kennung: Nachrichtenkennung, auswahl: List<Int>): Nachricht {
        val sortiert = auswahl.distinct().sorted()
        require(Inhalt.auswahlGueltig(sortiert)) { "Auswahl ungültig" }
        return stimmeAbgeben(konto, kennung) { sortiert }
    }

    /**
     * Ein Tipp auf Antwort [nummer] der Abstimmung [kennung] an [konto] (siehe [Abstimmungsstand.antippen]). Die neue
     * Auswahl entsteht aus der gemerkten eigenen Stimme im selben Vorgang, so gehen schnelle Tipps nacheinander nicht
     * verloren.
     */
    override fun antwortAntippen(konto: String, kennung: Nachrichtenkennung, nummer: Int): Nachricht {
        require(nummer in 0 until Inhalt.MAX_ANTWORTEN) { "Antwort ungültig" }
        return stimmeAbgeben(konto, kennung) { a ->
            require(nummer < a.antworten.size) { "Antwort ungültig" }
            a.nachTipp(adresse.konto, nummer)
        }
    }

    private fun stimmeAbgeben(konto: String, kennung: Nachrichtenkennung, auswahl: (Abstimmungsstand) -> List<Int>): Nachricht {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        val jetzt = uhr()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val alt = verlauf.nachricht(konto, kennung)
            require(alt != null && kannAbstimmen(alt)) { "Lässt sich nicht abstimmen" }
            val stand = alt.abstimmung!!
            val sortiert = auswahl(stand)
            if (stand.auswahlVon(adresse.konto) == sortiert) return@vorgang alt
            val gruppe = gruppeZumSchreiben(konto)
            // Immer neuer als die letzte eigene, auch wenn die Uhr zurückgestellt wurde (sonst nähme sie niemand an).
            val zeit = maxOf(jetzt, verlauf.stimmzeit(konto, kennung, adresse.konto) + 1)
            require(verlauf.abstimmen(konto, kennung, adresse.konto, sortiert, zeit)) { "Stimme passt nicht" }
            auftrag(v, konto, Inhalt.Stimme(Nachrichtenkennung.neu(), zeit, kennung, sortiert, gruppe = gruppe?.kennung), kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Beendet die eigene Abstimmung [kennung] an [konto] (seit dem Paket „Abstimmungen“): Danach zählt keine neue
     * Stimme mehr. Geht wie eine Bearbeitung an alle, an die die Abstimmung ging, und die eigenen Geräte.
     */
    override fun abstimmungBeenden(konto: String, kennung: Nachrichtenkennung): Nachricht {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        val jetzt = uhr()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val alt = verlauf.nachricht(konto, kennung)
            require(alt != null && kannBeenden(alt)) { "Lässt sich nicht beenden" }
            val gruppe = gruppeZumSchreiben(konto)
            require(verlauf.abstimmungBeenden(konto, kennung, jetzt)) { "Lässt sich nicht beenden" }
            auftrag(v, konto, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), jetzt, kennung, gruppe = gruppe?.kennung), kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    // --- Kontakt teilen (seit dem Paket „Kontakt teilen“, Variante A vom 13.12.2026) --------------------------

    /**
     * Möchte [wen] an [an] weitergeben (beides Kontakte zu zweit, keine Gruppen): [wen] bekommt eine [Inhalt.Kontaktfrage]
     * mit dem Namen, den [an] sich selbst gegeben hat (nie einen eigenen Spitznamen). Im Chat mit [an] steht sofort eine
     * eigene Karte „wurde gefragt“. Sagt [wen] Ja, geht die [Inhalt.Kontaktkarte] mit derselben Kennung von selbst an [an]
     * ([kontaktfreigabeAnnehmen]). Ohne Antwort bis [KONTAKTFRAGE_MS] verfällt die Frage.
     * Seit dem Paket „Stand am PC“ erfahren es die eigenen Geräte, sobald die Frage hinausging ([Inhalt.Kontaktweitergabe]):
     * Jedes davon kann die Antwort annehmen, auch wenn das fragende aus ist. Tun es zwei, kommt die Karte mit derselben
     * Kennung an und zeigt sich nur einmal.
     */
    override fun kontaktTeilen(an: String, wen: String): Nachricht {
        require(Geraeteadresse.istKonto(an) && Geraeteadresse.istKonto(wen)) { "Kein Konto" }
        require(an != wen && an != adresse.konto && wen != adresse.konto) { "Kein anderes Konto" }
        val jetzt = uhr()
        val kennung = Nachrichtenkennung.neu()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            require(kannTeilen(verlauf, an) && kannTeilen(verlauf, wen)) { "Nur Kontakte zu zweit" }
            val name = verlauf.gespraech(wen).name
            verlauf.anlegen(an, kennung, Richtung.AUS, Nachrichtenart.KONTAKTKARTE, name, jetzt, jetzt, Zustand.WARTET)!!
            verlauf.kontaktSetzen(an, kennung, Kontaktvermerk(Kontaktstufe.OFFEN, jetzt + KONTAKTFRAGE_MS, wen, null))
            verlauf.weitergabeMerken(kennung, an)
            auftrag(v, wen, Inhalt.Kontaktfrage(kennung, jetzt, verlauf.geteilterName(an)), kopie = false)
            verlauf.nachricht(an, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /** Wen man weitergeben oder wem man jemanden geben kann: Gespräche zu zweit mit einem bekannten Schlüssel. */
    private fun kannTeilen(verlauf: Verlauf, konto: String): Boolean =
        verlauf.gibtEs(konto) && verlauf.gruppe(konto) == null && geraet.identitaet(konto) != null && geraet.vertrauen(konto) != Vertrauen.GEAENDERT

    /** Die Konten, die sich weitergeben lassen oder etwas bekommen können (für die Auswahl in der App). */
    override fun teilbareKontakte(): List<String> = vorgang { v ->
        val verlauf = Verlauf(v)
        verlauf.gespraeche().map { it.konto }.filter { it != adresse.konto && kannTeilen(verlauf, it) }
    }

    /** Ob sich die Frage [n] (noch) beantworten lässt: eingegangen, offen, nicht verfallen, Gespräch nicht gesperrt. */
    override fun kannKontaktAntworten(n: Nachricht): Boolean {
        val k = n.kontakt ?: return false
        return n.art == Nachrichtenart.KONTAKTFRAGE && n.richtung == Richtung.EIN && !k.abgelaufen(uhr()) && k.stufe == Kontaktstufe.OFFEN &&
            kannReagierenIn(n.gespraech)
    }

    /**
     * Beantwortet die Frage [kennung] von [konto] ([ja] gibt den eigenen [kontaktcode] mit). Die [Inhalt.Kontaktfreigabe]
     * geht an den Fragenden und die eigenen Geräte, die die Frage damit auch als beantwortet zeigen.
     */
    override fun kontaktAntworten(konto: String, kennung: Nachrichtenkennung, ja: Boolean): Nachricht {
        val jetzt = uhr()
        val code = if (ja) kontaktcode() else null
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val n = verlauf.nachricht(konto, kennung)
            require(n != null && kannKontaktAntworten(n)) { "Lässt sich nicht beantworten" }
            val k = n.kontakt!!
            verlauf.kontaktSetzen(konto, kennung, Kontaktvermerk(if (ja) Kontaktstufe.JA else Kontaktstufe.NEIN, k.bis, null, null))
            auftrag(v, konto, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), jetzt, kennung, code), kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Fügt den Menschen von der Karte [kennung] im Chat mit [konto] hinzu, wie über einen Link ([kontaktHinzufuegen],
     * Schlüssel ungeprüft). Liefert sein Konto.
     */
    override fun kontaktkarteHinzufuegen(konto: String, kennung: Nachrichtenkennung): String {
        val n = verlauf.nachricht(konto, kennung)
        val code = n?.kontakt?.code
        require(n != null && n.art == Nachrichtenart.KONTAKTKARTE && code != null) { "Keine Karte" }
        return kontaktHinzufuegen(code)
    }

    /**
     * Eine Antwort von [absender] auf die eigene Frage [f.ziel]: Gilt nur vom Gefragten, solange die Frage offen ist,
     * und bei Ja nur mit seinem eigenen Code auf diesem Server. Bei Ja geht die Karte an den, der ihn bekommen soll.
     * Kennt dieses Gerät die Frage noch nicht (die Nachricht vom fragenden Gerät ist noch unterwegs), wartet die Antwort
     * auf sie ([weitergabeAnnehmen]).
     */
    private fun kontaktfreigabeAnnehmen(verlauf: Verlauf, v: Ablage, absender: String, f: Inhalt.Kontaktfreigabe, jetzt: Long, eingang: Long) {
        val an = verlauf.weitergabe(f.ziel)
        if (an == null) {
            // Schon beantwortet: Dann gibt es den Vermerk an der Karte.
            if (!verlauf.gibtEs(absender) || v.schluessel(Verlauf.KONTAKT).any { it.endsWith("/${f.ziel}") }) return
            val schluessel = "$FREIGABE_FRUEH$absender/${f.ziel}"
            if (v.lesen(schluessel) == null) fruehSchreiben(v, "$FREIGABE_FRUEH$absender/", mapOf(schluessel to Schreiber().lang(jetzt).lang(eingang).folge(f.zuBytes()).fertig()), FREIGABE_FRUEH_MAX)
            return
        }
        val k = verlauf.kontakt(an, f.ziel) ?: return
        // Es zählt, wann die Antwort beim Server ankam (nicht, wann dieses Handy wieder Netz hat), mit einem Tag Kulanz
        // für schiefe Uhren: Der Gefragte rechnet die Frist ab der Zeit des Fragenden.
        if (k.wen != absender || k.stufe != Kontaktstufe.OFFEN || (if (eingang > 0) minOf(eingang, jetzt) else jetzt) > k.bis + KONTAKT_KULANZ_MS) return
        val code = f.code
        if (code != null && (code.konto != absender || code.server != server)) return
        verlauf.weitergabeVergessen(f.ziel)
        if (code == null) {
            verlauf.kontaktSetzen(an, f.ziel, Kontaktvermerk(Kontaktstufe.NEIN, k.bis, absender, null))
            return
        }
        verlauf.kontaktSetzen(an, f.ziel, Kontaktvermerk(Kontaktstufe.JA, k.bis, absender, code))
        auftrag(v, an, Inhalt.Kontaktkarte(f.ziel, jetzt, code), kopie = true)
    }

    /**
     * Ein anderes eigenes Gerät hat gefragt ([Inhalt.Kontaktweitergabe]): dieselbe Karte im Chat, dieselbe Frist. Kam die
     * Antwort schon vorher, gilt sie jetzt.
     */
    private fun weitergabeAnnehmen(verlauf: Verlauf, v: Ablage, w: Inhalt.Kontaktweitergabe, jetzt: Long) {
        if (w.an == w.wen || w.an == adresse.konto || w.wen == adresse.konto) return
        if (!verlauf.gibtEs(w.an) || verlauf.gruppe(w.an) != null || verlauf.gruppe(w.wen) != null) return
        val schluessel = "$FREIGABE_FRUEH${w.wen}/${w.kennung}"
        val frueh = v.lesen(schluessel)
        if (frueh != null) v.loeschen(schluessel)
        val name = (if (verlauf.gibtEs(w.wen)) verlauf.gespraech(w.wen).name else "").ifBlank { w.name }
        // Ist die Karte schon da, hat das andere Gerät sie selbst schon geschickt.
        verlauf.anlegen(w.an, w.kennung, Richtung.AUS, Nachrichtenart.KONTAKTKARTE, name, w.zeit, jetzt, Zustand.WARTET) ?: return
        verlauf.kontaktSetzen(w.an, w.kennung, Kontaktvermerk(Kontaktstufe.OFFEN, minOf(w.zeit, jetzt) + KONTAKTFRAGE_MS, w.wen, null))
        verlauf.weitergabeMerken(w.kennung, w.an)
        if (frueh == null) return
        val l = Leser(frueh)
        l.lang()
        val eingang = l.lang()
        kontaktfreigabeAnnehmen(verlauf, v, w.wen, Inhalt.lesen(l.folge(Int.MAX_VALUE)) as Inhalt.Kontaktfreigabe, jetzt, eingang)
    }

    /** Ein anderes eigenes Gerät hat die Karte an [an] schon geschickt: Die offene hier gilt damit als beantwortet. */
    private fun karteVomEigenenGeraet(verlauf: Verlauf, an: String, karte: Inhalt.Kontaktkarte) {
        if (verlauf.weitergabe(karte.kennung) != an) return
        val k = verlauf.kontakt(an, karte.kennung)?.takeIf { it.stufe == Kontaktstufe.OFFEN && it.wen == karte.code.konto } ?: return
        verlauf.weitergabeVergessen(karte.kennung)
        verlauf.kontaktSetzen(an, karte.kennung, Kontaktvermerk(Kontaktstufe.JA, k.bis, k.wen, karte.code))
        verlauf.zustandSetzen(an, karte.kennung, Zustand.GESENDET)
    }

    /**
     * Legt ab, was vor der Nachricht ankam, zu der es gehört. Jeder Wert beginnt mit der Zeit, unter [praefix] bleiben
     * höchstens [hoechstens], die ältesten gehen zuerst.
     */
    private fun fruehSchreiben(v: Ablage, praefix: String, werte: Map<String, ByteArray>, hoechstens: Int) {
        for ((schluessel, wert) in werte) v.schreiben(schluessel, wert)
        val alle = v.schluessel(praefix)
        if (alle.size > hoechstens) alle.sortedBy { Leser(v.lesen(it)!!).lang() }.take(alle.size - hoechstens).forEach { v.loeschen(it) }
    }

    /**
     * Seit dem Paket „Stand am PC“: Bestätigungen von [von] zu Nachrichten, die dieses Gerät noch nicht kennt. Schreibt man
     * am anderen eigenen Gerät, kann die Bestätigung vor der Kopie da sein (in Gruppen geht die Kopie erst nach allen
     * Mitgliedern hinaus). Ohne das bliebe der Stand hier stehen. [fruehereHakenNachholen] wendet sie an.
     */
    private fun hakenVormerken(verlauf: Verlauf, v: Ablage, gespraech: String, von: String, b: Inhalt.Bestaetigung, jetzt: Long) {
        val neu = zustandAus(b.art)
        val werte = b.nachrichten.filter { !verlauf.kennt(gespraech, it) }.takeLast(HAKEN_FRUEH_MAX)
            .map { "$HAKEN_FRUEH$gespraech/$it/$von" }
            .filter { s -> v.lesen(s)?.let { gemerkterHaken(it) }.let { it == null || neu.stufe > it.stufe } }
            .associateWith { Schreiber().lang(jetzt).byte(neu.zahl).fertig() }
        if (werte.isNotEmpty()) fruehSchreiben(v, "$HAKEN_FRUEH$gespraech/", werte, HAKEN_FRUEH_MAX)
    }

    private fun gemerkterHaken(bytes: ByteArray): Zustand? = Leser(bytes).run { lang(); byte() }.let { z -> Zustand.entries.firstOrNull { it.zahl == z } }

    /** Die Kopie der eigenen Nachricht [kennung] ist gerade angelegt: Bestätigungen, die schon vorher kamen, gelten jetzt. */
    private fun fruehereHakenNachholen(verlauf: Verlauf, v: Ablage, gespraech: String, kennung: Nachrichtenkennung) {
        val gruppe = verlauf.gruppe(gespraech) != null
        v.lesen("$STAND_FRUEH$gespraech/$kennung")?.let { bytes ->
            v.loeschen("$STAND_FRUEH$gespraech/$kennung")
            val z = Leser(bytes).run { lang(); Inhalt.lesen(folge(Int.MAX_VALUE)) } as Inhalt.Zustellstand
            verlauf.hakenAbgleichen(gespraech, kennung, z.mitglieder.filterKeys { it != adresse.konto })
        }
        for (s in v.schluessel("$HAKEN_FRUEH$gespraech/$kennung/")) {
            val zustand = v.lesen(s)?.let { gemerkterHaken(it) }
            v.loeschen(s)
            if (zustand == null) continue
            if (gruppe) verlauf.hakenSetzen(gespraech, kennung, s.substringAfterLast('/'), zustand) else verlauf.zustandSetzen(gespraech, kennung, zustand)
        }
    }

    /**
     * Ob sich die Nachricht [n] mit einem Emoji markieren lässt (seit dem Paket „Reaktionen“): Text oder Anhang, eigene
     * nur, wenn sie hinausging. In einer Gruppe nur, solange man darin ist, zu zweit nicht, solange sich der geprüfte
     * Schlüssel des anderen geändert hat (die Reaktion käme dann nie an).
     */
    override fun kannReagieren(n: Nachricht): Boolean =
        n.gespraech != adresse.konto && reaktionsfaehig(n) && kannReagierenIn(n.gespraech)

    /** Der Teil von [kannReagieren], der nur an der Nachricht hängt (Art, Zustand). */
    fun reaktionsfaehig(n: Nachricht): Boolean =
        n.geloescht == null && n.art in MARKIERBAR && !(n.richtung == Richtung.AUS && n.zustand == Zustand.NICHT_GESENDET)

    /**
     * Seit dem Paket „Nachrichten löschen“: „Bei mir löschen“ geht bei jeder Nachricht im Verlauf, außer bei Fragen und
     * Karten, die noch auf eine Antwort warten (sie gehören zu einem Ablauf).
     */
    override fun kannLoeschen(n: Nachricht): Boolean =
        n.geloescht == null && n.art in LOESCHBAR

    /**
     * „Für alle löschen“ geht nur bei eigenem Text, Anhang oder eigener Abstimmung, die schon hinausgegangen ist, und wenn
     * die Gegenseite erreichbar ist (wie [kannReagierenIn]). Eine Frist gibt es nicht.
     */
    override fun kannFuerAlleLoeschen(n: Nachricht): Boolean =
        n.geloescht == null && n.richtung == Richtung.AUS && n.art in MARKIERBAR &&
            n.zustand != Zustand.NICHT_GESENDET && n.zustand != Zustand.WARTET && kannReagierenIn(n.gespraech)

    /**
     * Löscht die Nachricht [kennung] an [konto] (seit dem Paket „Nachrichten löschen“). [fuerAlle] zieht die eigene
     * zurück: Sie wird bei allen zum Platzhalter, die [Inhalt.Loeschung] geht wie eine Bearbeitung durch den Ausgang an
     * das Gespräch (in Gruppen an alle, an die sie ging) und die eigenen Geräte. Sonst verschwindet sie nur auf diesem
     * Handy, nichts geht hinaus.
     */
    override fun loeschen(konto: String, kennung: Nachrichtenkennung, fuerAlle: Boolean): Nachricht {
        require(Geraeteadresse.istKonto(konto)) { "Kein Konto" }
        val jetzt = uhr()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val alt = verlauf.nachricht(konto, kennung)
            require(alt != null && if (fuerAlle) kannFuerAlleLoeschen(alt) else kannLoeschen(alt)) { "Lässt sich nicht löschen" }
            val gruppe = if (fuerAlle) gruppeZumSchreiben(konto) else null
            check(verlauf.geloeschtSetzen(konto, kennung, if (fuerAlle) Loeschart.FUER_ALLE else Loeschart.BEI_MIR))
            if (!fuerAlle && alt.richtung == Richtung.AUS) ausDemAusgang(v, konto, kennung)
            if (fuerAlle) auftrag(v, konto, Inhalt.Loeschung(Nachrichtenkennung.neu(), jetzt, kennung, gruppe = gruppe?.kennung), kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        anhaengeAufraeumen()
        melden()
        if (fuerAlle) anstossen()
        return nachricht
    }

    /** Der Teil von [kannReagieren], der nur am Gespräch hängt: einmal je Gespräch zu fragen statt je Nachricht. */
    override fun kannReagierenIn(gespraech: String): Boolean {
        val gruppe = verlauf.gruppe(gespraech) ?: return vertrauen(gespraech) != Vertrauen.GEAENDERT
        return gruppe.aktiv && empfaenger(gruppe).isNotEmpty()
    }

    /**
     * Markiert die Nachricht [kennung] an [konto] mit [emoji] (seit dem Paket „Reaktionen“), leer nimmt die eigene
     * Reaktion weg. Sofort im Verlauf, die [Inhalt.Reaktion] geht wie eine Bearbeitung durch den Ausgang an das
     * Gespräch (in Gruppen an alle Mitglieder) und die eigenen Geräte.
     */
    override fun reagieren(konto: String, kennung: Nachrichtenkennung, emoji: String): Nachricht {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        require(Inhalt.emojiGueltig(emoji)) { "Emoji ungültig" }
        val jetzt = uhr()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val alt = verlauf.nachricht(konto, kennung)
            require(alt != null && kannReagieren(alt)) { "Lässt sich nicht markieren" }
            val eigene = alt.reaktionen.firstOrNull { it.von == adresse.konto }
            if ((eigene?.emoji ?: "") == emoji) return@vorgang alt
            val gruppe = gruppeZumSchreiben(konto)
            // Immer neuer als die letzte eigene, auch wenn die Uhr zurückgestellt wurde (sonst nähme sie niemand an).
            val zeit = maxOf(jetzt, verlauf.reaktionszeit(konto, kennung, adresse.konto) + 1)
            require(verlauf.reagieren(konto, kennung, adresse.konto, emoji, zeit)) { "Zu viele Reaktionen" }
            auftrag(v, konto, Inhalt.Reaktion(Nachrichtenkennung.neu(), zeit, kennung, emoji, gruppe = gruppe?.kennung), kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Schickt einen Anhang an [konto] (seit M6): [groesse] Bytes aus [eingabe], höchstens [SENDEN_MAX]. Er wird
     * sofort verschlüsselt in die [Anhangsablage] geschrieben und steht im Verlauf, hochgeladen und zugestellt
     * wird im Hintergrund wie Text. [art] ist der MIME-Typ, [name] der Dateiname (nur bei Dateien), [dauerMs]
     * die Länge einer Sprachnachricht, [text] eine Beschriftung.
     */
    override fun anhangSenden(
        konto: String,
        eingabe: InputStream,
        groesse: Long,
        art: String,
        name: String?,
        dauerMs: Long,
        text: String?,
        /** Seit dem Paket „Antworten“: die Nachricht, auf die der Anhang antwortet (etwa mit einer Sprachnachricht). */
        antwortAuf: Nachrichtenkennung?,
    ): Nachricht {
        require(Geraeteadresse.istKonto(konto)) { "Kein Konto" }
        require(groesse in 0..SENDEN_MAX) { "Anhang zu groß" }
        // Vor dem Verschlüsseln, damit eine Antwort auf etwas, das es nicht gibt, keinen Anhang ablegt.
        val zitat = antwortAuf?.let { zitatFuer(verlauf, konto, it) }
        val beschriftung = text?.takeIf { it.isNotBlank() }
        require(beschriftung == null || beschriftung.encodeToByteArray().size <= Inhalt.MAX_TEXT) { "Text zu lang" }
        val gruppe = gruppeZumSchreiben(konto)
        val lokal = neuerName()
        var schluessel: Anhangsschluessel? = null
        anhaenge.schreiben(lokal) { schluessel = Anhangsverschluesselung.verschluesseln(eingabe, groesse, it) }
        val s = schluessel!!
        // Prüft zugleich Art, Name und Dauer, bevor etwas in den Verlauf kommt.
        val eintrag = try {
            Anhangseintrag(lokal, null, s.schluessel, s.pruefsumme, groesse, art, name, dauerMs, Anhangsstand.DA).also { it.oertlich() }
        } catch (fehler: IllegalArgumentException) {
            anhaenge.loeschen(lokal)
            throw fehler
        }
        val jetzt = uhr()
        val kennung = Nachrichtenkennung.neu()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            verlauf.anlegen(konto, kennung, Richtung.AUS, Nachrichtenart.ANHANG, beschriftung, jetzt, jetzt, Zustand.WARTET, zitat = zitat)!!
            verlauf.anhangSetzen(konto, kennung, eintrag)
            gruppe?.let { verlauf.hakenAnlegen(it.kennung, kennung, empfaenger(it)) }
            ausgangSchreiben(v, Schreiber().byte(FORMAT_HOCHLADEN).text(konto).byte(1).roh(kennung.bytes).lang(jetzt).also {
                if (beschriftung == null) it.byte(0) else it.byte(1).text(beschriftung)
            }.fertig())
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /** Lädt einen Anhang, der zu groß war, um von selbst zu kommen, oder dessen Laden gescheitert ist. */
    override fun anhangLaden(konto: String, kennung: Nachrichtenkennung) {
        val geaendert = vorgang { v ->
            val verlauf = Verlauf(v)
            val eintrag = verlauf.anhang(konto, kennung) ?: return@vorgang false
            if (eintrag.stand == Anhangsstand.DA || eintrag.stand == Anhangsstand.WARTET) return@vorgang false
            verlauf.anhangSetzen(konto, kennung, eintrag.mit(stand = Anhangsstand.WARTET))
            v.schreiben("$LADEN$konto/$kennung", ByteArray(0))
            true
        }
        if (geaendert) {
            melden()
            anstossen()
        }
    }

    /**
     * Schreibt den Klartext eines Anhangs, der auf dem Handy liegt, nach [ausgabe]. Prüfsumme und MAC werden
     * dabei geprüft. Wirft [Protokollfehler], wenn er nicht da oder verändert ist, dann gilt die Ausgabe nicht.
     */
    override fun anhangOeffnen(konto: String, kennung: Nachrichtenkennung, ausgabe: OutputStream) {
        val eintrag = verlauf.anhang(konto, kennung)?.takeIf { it.stand == Anhangsstand.DA } ?: throw Protokollfehler(Fehlerart.NICHT_DA)
        val laenge = anhaenge.laenge(eintrag.lokal) ?: throw Protokollfehler(Fehlerart.NICHT_DA)
        Anhangsverschluesselung.entschluesseln({ anhaenge.lesen(eintrag.lokal) ?: throw Protokollfehler(Fehlerart.NICHT_DA) }, laenge, eintrag.oertlich(), ausgabe)
    }

    /**
     * Wie [anhangOeffnen], für kleine Anhänge (Fotos, Sprachnachrichten) gleich als Bytes. Scheitert der zweite
     * Durchgang, gibt es nichts zurück, und der Puffer mit dem schon entschlüsselten Teil wird überschrieben, wie
     * nach Erfolg auch (seit M10b, H6 aus M10a).
     */
    override fun anhangBytes(konto: String, kennung: Nachrichtenkennung): ByteArray {
        val aus = Leerbarer()
        try {
            anhangOeffnen(konto, kennung, aus)
            return aus.toByteArray()
        } finally {
            aus.leeren()
        }
    }

    /** Ein Puffer, der seinen Inhalt überschreiben kann (Stücke von vor dem Wachsen räumt nur die Speicherbereinigung). */
    private class Leerbarer : java.io.ByteArrayOutputStream() {
        fun leeren() {
            buf.fill(0)
            reset()
        }
    }

    /** Welcher Zustand einer ausgehenden Nachricht (oder bei eigenen Geräten einer eingehenden) zu einer Bestätigung gehört. */
    private fun zustandAus(art: Bestaetigungsart) = when (art) {
        Bestaetigungsart.ANGEKOMMEN -> Zustand.ANGEKOMMEN
        Bestaetigungsart.GELESEN -> Zustand.GELESEN
        Bestaetigungsart.ANGEHOERT -> Zustand.ANGEHOERT
    }

    /**
     * Seit dem Paket „Angehört“ (Wunsch des Eigentümers vom 08.12.2026): Der Mensch hat die eingehende
     * Sprachnachricht [kennung] im Gespräch [konto] abgespielt. Sie gilt hier als angehört, und der Absender erfährt
     * es wie bei „gelesen“ Ende-zu-Ende verschlüsselt ([Bestaetigungsart.ANGEHOERT]), die eigenen Geräte auch. Nur
     * einmal je Nachricht, nur für Sprachnachrichten. `true`, wenn sich etwas geändert hat.
     */
    override fun angehoert(konto: String, kennung: Nachrichtenkennung): Boolean {
        val geaendert = vorgang { v ->
            val verlauf = Verlauf(v)
            val n = verlauf.nachricht(konto, kennung) ?: return@vorgang false
            if (n.richtung != Richtung.EIN || !n.sprache || !verlauf.zustandSetzen(konto, kennung, Zustand.ANGEHOERT)) return@vorgang false
            val bestaetigung = Inhalt.Bestaetigung(Nachrichtenkennung.neu(), uhr(), Bestaetigungsart.ANGEHOERT, listOf(kennung), gruppe = if (verlauf.gruppe(konto) != null) konto else null)
            when {
                bestaetigung.gruppe == null -> lesemeldung(v, konto, bestaetigung, kopie = true)
                n.von != null && n.von != adresse.konto -> lesemeldung(v, n.von, bestaetigung, kopie = true)
            }
            true
        }
        if (geaendert) {
            melden()
            anstossen()
        }
        return geaendert
    }

    /** Der Mensch hat das Gespräch angesehen: Neue Nachrichten gelten als gelesen, der Absender erfährt es. */
    override fun gelesen(konto: String) {
        val geaendert = vorgang { v ->
            val verlauf = Verlauf(v)
            if (verlauf.gruppe(konto) != null) {
                // In einer Gruppe erfährt es jeder Absender für seine Nachrichten (seit M8b), die eigenen Geräte einmal.
                val ungelesen = verlauf.ungelesene(konto)
                verlauf.alleGelesen(konto)
                var kopie = true
                for ((von, liste) in ungelesen.groupBy { it.von }) {
                    if (von == null || von == adresse.konto) continue
                    liste.map { it.kennung }.chunked(Inhalt.MAX_BESTAETIGUNGEN).forEach {
                        lesemeldung(v, von, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), uhr(), Bestaetigungsart.GELESEN, it, gruppe = konto), kopie)
                        kopie = false
                    }
                }
                return@vorgang !v.leer
            }
            val kennungen = verlauf.ungeleseneKennungen(konto)
            verlauf.alleGelesen(konto)
            kennungen.chunked(Inhalt.MAX_BESTAETIGUNGEN).forEach {
                lesemeldung(v, konto, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), uhr(), Bestaetigungsart.GELESEN, it), kopie = true)
            }
            !v.leer
        }
        if (geaendert) {
            melden()
            anstossen()
        }
    }

    /**
     * Löscht das eigene Konto beim Server samt allem, was er dazu hält (Paket „Store-reif“, Pflicht bei Google
     * Play), und hält diesen Briefträger an. Die Ablage bleibt, die App löscht danach alle ihre Daten. Wirft
     * [Netzfehler] (ohne Netz `KEIN_NETZ`, für das Konto, das einlädt, `ABGELEHNT`), dann läuft alles weiter wie
     * vorher.
     */
    fun kontoLoeschen() {
        postamt.kontoLoeschen()
        beenden()
    }

    /**
     * Meldet dieses gekoppelte Gerät (den PC) beim Server ab und hält diesen Briefträger an. Das Konto und die anderen
     * Geräte bleiben. Die Ablage löscht danach die App. Kennt der Server das Gerät schon nicht mehr, ist das Ziel
     * erreicht. Wirft sonst [Netzfehler] (ohne Netz `KEIN_NETZ`), dann läuft alles weiter wie vorher. Das Handy (Gerät
     * 1) trägt das Konto und lässt sich so nicht abmelden (`ABGELEHNT`), dafür gibt es [kontoLoeschen].
     */
    fun geraetAbmelden() {
        if (adresse.geraet == HAUPTGERAET) throw Netzfehler(Netzfehlerart.ABGELEHNT)
        try {
            postamt.geraetEntfernen(adresse.geraet)
        } catch (fehler: Netzfehler) {
            if (fehler.art != Netzfehlerart.ANMELDEN && fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
        }
        beenden()
    }

    /**
     * Die gekoppelten PCs des Kontos, wie der Server sie kennt, der zuletzt gekoppelte zuerst. Auch einer, der sich
     * noch nicht fertig eingerichtet hat, steht dabei. Wirft [Netzfehler].
     */
    fun gekoppeltePcs(): List<GekoppelterPc> = postamt.eigeneGeraete()
        .filter { it.geraet != HAUPTGERAET && it.geraet != adresse.geraet }
        .map { GekoppelterPc(it.geraet, it.angelegt, it.bereit) }
        .sortedWith(compareByDescending<GekoppelterPc> { it.gekoppeltAm ?: 0L }.thenByDescending { it.nummer })

    /**
     * Meldet einen gekoppelten PC vom Handy aus ab (etwa einen verlorenen). Der Server trennt ihn sofort und verwirft
     * sein Postfach, neue Nachrichten bekommt er nicht mehr. Dazu hinterlässt das Handy ihm einen Ende-zu-Ende
     * verschlüsselten Löschauftrag, den er beim nächsten Verbinden holt ([loeschauftragHolen]). Das Abmelden geht vor:
     * Lässt sich kein Auftrag hinterlassen, meldet es trotzdem ab und sagt das. Kennt der Server das Gerät schon nicht
     * mehr, ist das Ziel erreicht. Wirft sonst [Netzfehler]. Nur das Handy darf das (`ABGELEHNT`), und nie für sich selbst.
     */
    fun pcAbmelden(nummer: Int): PcAbmeldung {
        if (adresse.geraet != HAUPTGERAET || nummer == HAUPTGERAET) throw Netzfehler(Netzfehlerart.ABGELEHNT)
        val ziel = Geraeteadresse(adresse.konto, nummer)
        val ergebnis = mitLoeschauftragAbmelden(ziel)
        if (ergebnis != PcAbmeldung.LOESCHT_SICH) {
            try {
                postamt.geraetEntfernen(nummer)
            } catch (fehler: Netzfehler) {
                if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
            }
        }
        // Die Nummer kann ein anderer PC bekommen.
        synchronized(zustand) { geraet.sitzungVerwerfen(ziel) }
        // Sonst gingen bis zu einer Stunde lang noch Kopien an die alte Nummer.
        eigeneVergessen()
        return ergebnis
    }

    /** [PcAbmeldung.LOESCHT_SICH]: abgemeldet und Auftrag hinterlegt. Sonst ist beim Server noch nichts geschehen. */
    private fun mitLoeschauftragAbmelden(ziel: Geraeteadresse): PcAbmeldung {
        repeat(2) {
            val auftrag = try {
                verschluesseln(ziel, Inhalt.Geraeteloeschung(Nachrichtenkennung.neu(), uhr()), null)
            } catch (fehler: Protokollfehler) {
                return if (fehler.art == Fehlerart.KEINE_SITZUNG) PcAbmeldung.OHNE_CHATS else PcAbmeldung.CHATS_BLEIBEN
            }
            try {
                if (postamt.geraetAbmelden(auftrag)) return PcAbmeldung.LOESCHT_SICH
            } catch (fehler: Netzfehler) {
                when (fehler.art) {
                    // Endgültig: Ein älterer Server kennt den Weg nicht, oder er nimmt genau diesen Umschlag nie an.
                    Netzfehlerart.UNBEKANNT, Netzfehlerart.ABGELEHNT, Netzfehlerart.UNGUELTIG, Netzfehlerart.ZU_GROSS -> return PcAbmeldung.CHATS_BLEIBEN
                    // Vorübergehend, auch ein Serverfehler: Jetzt ohne Auftrag abzumelden, verlöre ihn für immer.
                    else -> throw fehler
                }
            }
            // Der PC hat sich unter derselben Nummer neu eingerichtet: mit frischer Sitzung noch einmal.
            synchronized(zustand) { geraet.sitzungVerwerfen(ziel) }
        }
        return PcAbmeldung.CHATS_BLEIBEN
    }

    /** Ob [loeschauftragHolen] schon einen gültigen Auftrag gefunden hat, etwa vor einem Absturz mitten im Löschen. */
    val loeschauftragLiegtVor: Boolean get() = synchronized(zustand) { ablage.lesen(LOESCHAUFTRAG) != null }

    /**
     * Für einen PC, den der Server nicht mehr kennt ([Verbindung.ABGEMELDET]): fragt, ob das Handy ihm einen
     * Löschauftrag hinterlassen hat. [Loeschauftrag.JA] nur, wenn er sich mit der Sitzung zum eigenen Handy (Gerät 1)
     * entschlüsseln lässt. Der Server allein kann also nie etwas löschen lassen. Das Ergebnis liegt danach in der
     * Ablage, denn ein zweites Mal ließe sich derselbe Umschlag nicht öffnen. Löschen muss die App.
     */
    fun loeschauftragHolen(): Loeschauftrag {
        if (adresse.geraet == HAUPTGERAET) return Loeschauftrag.NEIN
        if (loeschauftragLiegtVor) return Loeschauftrag.JA
        val handy = Geraeteadresse(adresse.konto, HAUPTGERAET)
        val eingang = try {
            val auftrag = postamt.loeschauftrag()
            val art = Umschlagart.von(auftrag.art)
            if (art == Umschlagart.VERSIEGELT) return Loeschauftrag.NEIN
            Eingang(handy, art, auftrag.daten)
        } catch (fehler: Netzfehler) {
            // Nur „anmelden“ (401) heißt, dass es keinen Auftrag gibt. Alles andere kann vorübergehen.
            return if (fehler.art == Netzfehlerart.ANMELDEN) Loeschauftrag.NEIN else Loeschauftrag.SPAETER
        } catch (_: Protokollfehler) {
            return Loeschauftrag.NEIN
        }
        return synchronized(zustand) {
            try {
                val jetzt = uhr()
                geraet.entschluesseln(eingang, emptyList(), jetzt, jetzt) { absender, inhalt, v ->
                    if (absender == handy && inhalt is Inhalt.Geraeteloeschung) {
                        v.schreiben(LOESCHAUFTRAG, Schreiber().lang(jetzt).fertig())
                        Loeschauftrag.JA
                    } else {
                        Loeschauftrag.NEIN
                    }
                }
            } catch (_: Protokollfehler) {
                Loeschauftrag.NEIN
            }
        }
    }

    /** Sagt dem Server, dass der Löschauftrag angekommen ist, und hält diesen Briefträger an. Ohne Netz bleibt er dort bis zum Ablauf. */
    fun loeschauftragErledigen() {
        try {
            postamt.loeschauftragErledigt()
        } catch (_: Netzfehler) {
            // Der Auftrag passt nur zu diesem PC und verfällt von selbst.
        }
        beenden()
    }

    /**
     * Koppelt ein weiteres Gerät des eigenen Kontos (der PC): [text] ist der gescannte QR-Code des neuen Geräts
     * als Text (`rohrpost-pc:…`, siehe [Kopplungscode]). Verschlüsselt den Identitätsschlüssel des Kontos für es und schickt die Antwort
     * über den Server. Liefert die Nummer des neuen Geräts. Ein anderer Code: [Fehlerart.UNGUELTIG]; abgelaufen
     * oder schon beantwortet: [Netzfehlerart.UNBEKANNT].
     */
    fun geraetKoppeln(text: String): Int {
        val nummer = try {
            val (kennung, qr) = Kopplungscode.lesen(Kopplungscode.ausText(text))
            val antwort = synchronized(zustand) { geraet.kopplungBeantworten(qr) }
            postamt.kopplungBeantworten(kennung, antwort)
        } catch (fehler: Exception) {
            vermerken(Protokollereignis.KOPPLUNG_GESCHEITERT, Fehlercode.von(fehler))
            throw fehler
        }
        vermerken(Protokollereignis.KOPPLUNG_BEANTWORTET, nummer.toLong())
        // Die gemerkte Liste der eigenen Geräte (eine Stunde) kennt den PC noch nicht, sonst bekäme er keine Kopien.
        eigeneVergessen()
        // Seit dem Paket „Chats auf dem PC“: Verlauf und Kontakte gehen gleich mit (Entscheidung des Eigentümers 18.12.2026: alles, ohne Frage).
        verlaufZumPc()
        return nummer
    }

    /**
     * Übergibt Kontakte und Verlauf an die gekoppelten PCs (Typ 70, [Verlaufsuebergabe]): verschlüsselt als Anhang
     * beim Server, der Verweis geht versiegelt an die eigenen Geräte. Läuft nach [geraetKoppeln] von selbst. Es merkt sich
     * die Übergabe ([UEBERGABE_OFFEN]) und versucht es wieder, bis sie angenommen ist (der PC hat gleich nach dem Koppeln
     * noch keine Prekeys beim Server, dann scheitert der erste Versuch) oder [UEBERGABE_FRIST_MS] um sind. Nicht über den
     * Ausgang: Dort würde ein gescheiterter Versuch die Übergabe für immer verwerfen.
     */
    fun verlaufZumPc() {
        vorgang { v ->
            v.schreiben(UEBERGABE_OFFEN, Schreiber().lang(uhr()).fertig())
            v.loeschen(UEBERGABE_INHALT)
            // Ein neuer PC braucht auch den Namen, gleich nach dem Verlauf.
            v.loeschen(KONTONAME_GEMELDET)
        }
    }

    /** Wann dieser PC zuletzt nach dem [Inhalt.Kontoname] gefragt hat. Nach einem Neustart fragt er gleich wieder. */
    @Volatile private var kontonameGefragt: Long? = null

    /**
     * Name und Profilschlüssel des Kontos auf allen eigenen Geräten ([Inhalt.Kontoname], Paket „Personen am PC“). Das
     * Handy schickt sie nach der Übergabe des Verlaufs, danach täglich und immer, wenn ein PC darum bittet
     * ([Inhalt.KontonameAnfordern]). Ein PC, dem sie fehlen, bittet höchstens einmal in der Stunde. Liefert `false`,
     * wenn der Server gerade nicht erreichbar ist (dann versucht es [anstossen] von selbst wieder).
     */
    private fun kontonameAbgleichen(): Boolean {
        val pc = istPc(ablage)
        val inhalt = vorgang { v ->
            val jetzt = uhr()
            val zuletzt = if (pc) kontonameGefragt else v.lesen(KONTONAME_GEMELDET)?.takeIf { it.size == 8 }?.let { Leser(it).lang() }
            val name = eigenerNameIn(v).trim()
            when {
                pc && v.lesen(KONTONAME) != null -> null
                zuletzt != null && jetzt - zuletzt in 0 until (if (pc) KONTONAME_FRAGE_MS else KONTONAME_MS) -> null
                pc -> Inhalt.KontonameAnfordern(Nachrichtenkennung.neu(), jetzt)
                name.isEmpty() -> null
                else -> Inhalt.Kontoname(Nachrichtenkennung.neu(), jetzt, name, eigenesProfil(v))
            }
        } ?: return true
        return try {
            // Auch ohne PC gilt der Tag als erledigt. Beim Koppeln löscht [verlaufZumPc] das Merkzeichen.
            senden(adresse.konto, inhalt, ausserSich = true)
            if (pc) kontonameGefragt = uhr() else vorgang { it.schreiben(KONTONAME_GEMELDET, Schreiber().lang(uhr()).fertig()) }
            true
        } catch (fehler: Netzfehler) {
            fehler.art != Netzfehlerart.KEIN_NETZ && fehler.art != Netzfehlerart.SPAETER && fehler.art != Netzfehlerart.SERVER
        } catch (_: Protokollfehler) {
            // Das andere Gerät hat gerade keine Schlüssel beim Server: beim nächsten Anstoß wieder.
            true
        }
    }

    /** Ein Versuch der Übergabe, falls eine aussteht. Liefert `false`, wenn es später noch einmal versucht werden soll. */
    private fun uebergabeNachholen(): Boolean {
        val marke = synchronized(zustand) { ablage.lesen(UEBERGABE_OFFEN) } ?: return true
        // Ältere Fassungen schrieben hier ein einzelnes Byte: dann zählt die Frist ab jetzt.
        val seit = if (marke.size == 8) Leser(marke).lang() else uhr()
        // Nur löschen, wenn inzwischen niemand die Übergabe neu angestoßen hat (zweiter PC während eines Versuchs).
        val erledigt = {
            vorgang { v ->
                if (v.lesen(UEBERGABE_OFFEN).contentEquals(marke)) { v.loeschen(UEBERGABE_OFFEN); v.loeschen(UEBERGABE_INHALT) }
            }
        }
        if (uhr() - seit > UEBERGABE_FRIST_MS) {
            vermerken(Protokollereignis.VERLAUF_AUFGEGEBEN)
            erledigt()
            return true
        }
        // Nur einmal bis zum Erfolg, der nächste Versuch kommt von selbst.
        val ohnePc = {
            if (letzteFehler.put(Protokollereignis.VERLAUF_OHNE_PC, 0) == null) vermerken(Protokollereignis.VERLAUF_OHNE_PC)
            false
        }
        return try {
            // Erst wenn der PC beim Server zu sehen ist: Was danach geschrieben wird, bekommt er als Kopie, alles davor steht
            // im Verlauf. Früher gesammelt, fehlte ihm, was dazwischen kam.
            if (synchronized(zustand) { geraet.geraeteMitSitzung(adresse.konto) }.none { it != adresse.geraet } && eigeneGeraete().isEmpty()) return ohnePc()
            // Einmal hochladen, der fertige Inhalt wird gemerkt und bei jedem Versuch nur noch gesendet.
            val gemerkt = synchronized(zustand) { ablage.lesen(UEBERGABE_INHALT) }
            val inhalt = (gemerkt?.let { try { Inhalt.lesen(it) } catch (_: Exception) { null } } as? Inhalt.Verlaufsuebergabe) ?: run {
                val (klartext, nachrichten, gespraeche) = synchronized(zustand) {
                    Triple(
                        Verlaufsuebergabe.klartext(ablage, adresse.konto, uhr()),
                        ablage.schluessel(Verlauf.VERLAUF).size,
                        ablage.schluessel(Verlauf.GESPRAECH).size,
                    )
                }
                val anhang = Anhangsverschluesselung.verschluesseln(klartext)
                klartext.fill(0)
                val kennung = postamt.anhangHochladen(anhang.daten.size.toLong()) { java.io.ByteArrayInputStream(anhang.daten) }
                // Erst nach dem Hochladen, sonst stünden die Zahlen ohne Netz bei jedem Versuch neu im Protokoll (Paket „Logging“).
                vermerken(Protokollereignis.VERLAUF_NACHRICHTEN, nachrichten.toLong())
                vermerken(Protokollereignis.VERLAUF_GESPRAECHE, gespraeche.toLong())
                vermerken(Protokollereignis.VERLAUF_HOCHGELADEN, anhang.daten.size.toLong())
                Inhalt.Verlaufsuebergabe(Nachrichtenkennung.neu(), uhr(), anhang.verweis(kennung, "application/octet-stream"))
                    .also { neu -> vorgang { it.schreiben(UEBERGABE_INHALT, neu.zuBytes()) } }
            }
            // Das Gerät kann erst seit kurzem da sein: die Liste frisch holen, und ohne Geräte oder Schlüssel noch einmal.
            eigeneVergessen()
            val ziele = senden(adresse.konto, inhalt, ausserSich = true)
            if (ziele.isEmpty()) return ohnePc()
            vermerken(Protokollereignis.VERLAUF_GESCHICKT, ziele.size.toLong())
            fehlerVorbei(Protokollereignis.VERLAUF_OHNE_PC, Protokollereignis.VERLAUF_GESCHEITERT)
            erledigt()
            true
        } catch (fehler: Netzfehler) {
            fehlerVermerken(Protokollereignis.VERLAUF_GESCHEITERT, fehler)
            false
        } catch (fehler: Protokollfehler) {
            fehlerVermerken(Protokollereignis.VERLAUF_GESCHEITERT, fehler)
            false
        }
    }

    /** `true`, solange ein Verlauf vom Handy angekommen ist, aber noch nicht übernommen (am PC „Übertrage Verlauf …“). */
    override fun uebergabeOffen(): Boolean = synchronized(zustand) { ablage.schluessel(UEBERGABE).isNotEmpty() }

    /**
     * Holt angekommene Verlaufsübergaben ab und mischt sie in den Verlauf ([Verlauf.uebernehmen]). Liefert `false`, wenn
     * der Server gerade nicht erreichbar ist (der nächste Anstoß versucht es wieder). Was sich nicht lesen lässt, wird verworfen.
     */
    internal fun uebergabenHolen(): Boolean {
        for (schluessel in synchronized(zustand) { ablage.schluessel(UEBERGABE) }) {
            val verweis = (runCatching { Inhalt.lesen(synchronized(zustand) { ablage.lesen(schluessel) } ?: ByteArray(0)) }.getOrNull() as? Inhalt.Verlaufsuebergabe)?.verweis
            var werte: Map<String, ByteArray>? = null
            if (verweis != null && verweis.groesse <= Verlaufsuebergabe.KLARTEXT_MAX) {
                try {
                    val aus = java.io.ByteArrayOutputStream()
                    postamt.anhangLaden(verweis.ablage, Anhangsverschluesselung.verschluesselteLaenge(verweis.groesse), aus)
                    vermerken(Protokollereignis.UEBERGABE_GELADEN, aus.size().toLong())
                    val klartext = Anhangsverschluesselung.entschluesseln(aus.toByteArray(), verweis)
                    try {
                        werte = Verlaufsuebergabe.lesen(klartext, adresse.konto)
                    } finally {
                        klartext.fill(0)
                    }
                } catch (fehler: Netzfehler) {
                    fehlerVermerken(Protokollereignis.UEBERGABE_GESCHEITERT, fehler)
                    when (fehler.art) {
                        Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER, Netzfehlerart.SERVER -> return false
                        Netzfehlerart.ANMELDEN -> {
                            verbindung = Verbindung.ABGEMELDET
                            melden()
                            return false
                        }
                        else -> Unit
                    }
                } catch (fehler: Exception) {
                    // Beschädigt, fremd oder sonst etwas, das sich bei jedem Anstoß wiederholte (etwa ein falsches Größenfeld): nicht übernehmen.
                    fehlerVermerken(Protokollereignis.UEBERGABE_GESCHEITERT, fehler)
                }
            } else {
                // Kein lesbarer Verweis oder zu groß.
                vermerken(Protokollereignis.UEBERGABE_GESCHEITERT, Fehlercode.von(Protokollfehler(Fehlerart.UNGUELTIG)))
            }
            val zahlen = Uebernahmezahlen()
            vorgang { v ->
                if (werte != null) {
                    werte[PROFIL_EIGEN]?.let { if (it.size == Inhalt.PROFIL) v.schreiben(PROFIL_EIGEN, it) }
                    Verlauf(v).uebernehmen(werte, zahlen) { neuerName() }
                    alleWartendenAblegen(v)
                }
                v.loeschen(schluessel)
            }
            fehlerVorbei(Protokollereignis.UEBERGABE_GESCHEITERT)
            if (werte != null) {
                vermerken(Protokollereignis.UEBERGABE_EINTRAEGE, werte.size.toLong())
                vermerken(Protokollereignis.UEBERNOMMEN_GESPRAECHE, zahlen.gespraeche.toLong())
                vermerken(Protokollereignis.UEBERNOMMEN_NACHRICHTEN, zahlen.neu.toLong())
                vermerken(Protokollereignis.UEBERSPRUNGEN_SCHON_DA, zahlen.schonDa.toLong())
                vermerken(Protokollereignis.UEBERSPRUNGEN_WARTEND, zahlen.wartend.toLong())
                vermerken(Protokollereignis.UEBERSPRUNGEN_UNLESBAR, zahlen.unlesbar.toLong())
            }
            melden()
        }
        return true
    }

    /** Meldet das FCM-Token beim Server an (`null` meldet es ab). */
    fun pushToken(token: String?) = postamt.pushToken(token)

    /**
     * Gibt dem Menschen hinter [konto] einen eigenen Namen, nur auf diesem Handy (Paket „Personen umbenennen“). Er
     * erscheint überall in der App, geht aber nie hinaus, auch nicht im Stand einer Gruppe, die dieses Handy anlegt
     * oder ändert. Wirft [IllegalArgumentException] für leere oder zu lange Namen, Gruppen und unbekannte Konten.
     */
    override fun umbenennen(konto: String, name: String) {
        vorgang { Verlauf(it).spitznameSetzen(konto, name.trim()) }
        melden()
    }

    // --- Gruppen (seit M8b) ----------------------------------------------------------------------------------

    /**
     * Legt eine Gruppe mit [name] und den Kontakten [mitglieder] an (jeder darf das, Entscheidung des Eigentümers
     * vom 07.12.2026). Jedes Mitglied muss ein Gespräch mit diesem Handy haben. Der Stand geht an alle Mitglieder
     * und die eigenen Geräte, darin stehen ihre Namen und Schlüssel, so lernen sie einander kennen. Liefert die
     * Kennung der Gruppe, unter der auch ihr Verlauf steht.
     */
    override fun gruppeAnlegen(name: String, mitglieder: List<String>): String {
        val kennung = java.util.UUID.randomUUID().toString()
        vorgang { v ->
            val konten = mitgliederPruefen(v, mitglieder)
            val stand = Gruppe(kennung, namePruefen(name), adresse.konto, details(v, konten + adresse.konto), 1, aktiv = true)
            Verlauf(v).gruppeSetzen(stand)
            standVerschicken(v, stand, konten)
        }
        melden()
        anstossen()
        return kennung
    }

    /**
     * Ändert Namen, Mitglieder oder (seit dem Paket „Gruppen verwalten“, Wunsch des Eigentümers vom 12.12.2026)
     * Verwalter einer Gruppe. Das darf jeder [Gruppe.verwalter], bis dahin nur, wer sie angelegt hat. Neue
     * Mitglieder müssen Kontakte sein, entfernte bekommen den neuen Stand noch, damit ihr Handy es weiß. Nach jedem
     * Wechsel der Mitglieder entstehen neue Sender Keys. Wer ändert, bleibt Verwalter. Ist der Ersteller noch
     * dabei, bleibt er Mitglied und Verwalter, nur er selbst kann das ändern (durch Austreten). Kommt er nach einem
     * Austritt zurück, ist er wieder Verwalter.
     */
    override fun gruppeAendern(gruppe: String, name: String?, mitglieder: List<String>?, verwalter: List<String>?) {
        vorgang { v -> gruppeAendernIn(v, gruppe, name, mitglieder, verwalter) }
        melden()
        anstossen()
    }

    /** Der Teil von [gruppeAendern] im laufenden Vorgang. [hinweise] `false`: Die Hinweiszeile zum Stand schreibt der Aufrufer. */
    private fun gruppeAendernIn(v: Ablage, gruppe: String, name: String?, mitglieder: List<String>?, verwalter: List<String>?, hinweise: Boolean = true) {
        run {
            val verlauf = Verlauf(v)
            val alt = verlauf.gruppe(gruppe) ?: throw IllegalArgumentException("Keine Gruppe")
            require(alt.aktiv && adresse.konto in alt.verwalter) { "Nur Verwalter" }
            val konten = mitglieder?.let { mitgliederPruefen(v, it) } ?: alt.mitglieder.filter { it != adresse.konto }
            val alle = konten + adresse.konto
            if (alt.ersteller != adresse.konto && alt.ersteller in alt.mitglieder) {
                require(alt.ersteller in alle && (verwalter == null || alt.ersteller in verwalter || alt.ersteller !in alt.verwalter)) { "Ersteller bleibt" }
            }
            // Der Ersteller verwaltet immer mit, auch wenn er ging und wiederkam: Ohne ihn gilt der Stand nirgends ([standGilt]).
            val neueVerwalter = ((verwalter ?: alt.verwalter).filter { it in alle } + adresse.konto + listOf(alt.ersteller).filter { it in alle }).distinct()
            // Namen der Mitglieder bleiben die des Erstellers, eigene Namen anderer Verwalter gehen nicht hinaus.
            val mitNamen = details(v, alle).map { m ->
                val bisher = alt.details.firstOrNull { it.konto == m.konto }
                // Ein PC, der den eigenen Namen noch nicht vom Handy hat, lässt den bisherigen stehen.
                if (m.konto == adresse.konto) (if (bisher != null && kontonameIn(v) == null) Gruppenmitglied(m.konto, bisher.name, m.identitaet, bisher.profil) else m)
                else if (alt.ersteller == adresse.konto || bisher == null) m else Gruppenmitglied(m.konto, bisher.name, m.identitaet, m.profil)
            }
            val neu = Gruppe(
                gruppe, name?.let { namePruefen(it) } ?: alt.name, alt.ersteller, mitNamen, alt.fassung + 1, aktiv = true,
                verwalterLaut = neueVerwalter, basisVerwalter = alt.verwalter,
            )
            verlauf.gruppeSetzen(neu)
            if (hinweise) hinweiseZumStand(verlauf, alt, neu, adresse.konto)
            v.schreiben(EIGENER_STAND + gruppe, Schreiber().lang(neu.fassung).fertig())
            if (alt.mitglieder.toSet() != neu.mitglieder.toSet()) senderschluesselWechseln(v, gruppe)
            standVerschicken(v, neu, (alt.mitglieder + konten).distinct().filter { it != adresse.konto })
        }
    }

    // --- Gruppeneinladung (seit dem Paket „Gruppeneinladung“, Variante B vom 17.12.2026) ---------------------

    /**
     * Lädt den Kontakt [konto] in die Gruppe [gruppe] ein (nur Verwalter): Im Chat mit [konto] steht sofort die Karte
     * „wartet auf Antwort“, [konto] bekommt eine [Inhalt.Gruppeneinladung]. Erst mit Ja trägt dieses Handy ihn in die
     * Gruppe ein ([einladungsantwortAnnehmen]). Ohne Antwort bis [KONTAKTFRAGE_MS] verfällt die Einladung.
     * Seit dem Paket „Gruppen am PC“ geht die Einladung als Kopie an die eigenen Geräte: Jedes davon kann das Ja annehmen,
     * auch wenn der PC, der eingeladen hat, aus ist. Tun es zwei, ist es derselbe Stand, der zweite ändert nichts ([standGilt]).
     */
    override fun gruppeEinladen(gruppe: String, konto: String): Nachricht {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Kein anderes Konto" }
        val jetzt = uhr()
        val kennung = Nachrichtenkennung.neu()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val g = verlauf.gruppe(gruppe) ?: throw IllegalArgumentException("Keine Gruppe")
            require(g.aktiv && adresse.konto in g.verwalter) { "Nur Verwalter" }
            require(konto !in g.mitglieder && g.mitglieder.size + 1 < Inhalt.MAX_MITGLIEDER) { "Einladen geht nicht" }
            require(kannTeilen(verlauf, konto)) { "Nur Kontakte zu zweit" }
            // Eine noch offene Einladung an ihn gilt weiter (Speichern im Bearbeiten-Bild verschickt keine zweite).
            val offene = verlauf.nachrichten(konto).firstOrNull { n ->
                n.art == Nachrichtenart.EINLADUNG && n.richtung == Richtung.AUS && n.zustand != Zustand.NICHT_GESENDET &&
                    n.kontakt?.let { it.wen == gruppe && it.stufe == Kontaktstufe.OFFEN && !it.abgelaufen(jetzt) } == true
            }
            if (offene != null) return@vorgang offene
            val namen = g.mitglieder.map { m ->
                if (m == adresse.konto) g.nameVon(m) ?: "Jemand" else verlauf.geteilterName(m).ifBlank { g.nameVon(m) ?: "Jemand" }
            }
            val einladung = Inhalt.Gruppeneinladung(kennung, jetzt, gruppe, g.name, namen)
            verlauf.anlegen(konto, kennung, Richtung.AUS, Nachrichtenart.EINLADUNG, einladungstext(g.name, namen), jetzt, jetzt, Zustand.WARTET)!!
            verlauf.kontaktSetzen(konto, kennung, Kontaktvermerk(Kontaktstufe.OFFEN, jetzt + KONTAKTFRAGE_MS, gruppe, null))
            auftrag(v, konto, einladung, kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /** Gruppenname, dann je Zeile ein Mitglied: so liegt die Karte im Verlauf. */
    private fun einladungstext(name: String, mitglieder: List<String>): String = (listOf(name) + mitglieder).joinToString("\n")

    /** Ob sich die Einladung [n] (noch) beantworten lässt: eingegangen, offen, nicht verfallen, Gespräch nicht gesperrt. */
    override fun kannEinladungAntworten(n: Nachricht): Boolean {
        val k = n.kontakt ?: return false
        return n.art == Nachrichtenart.EINLADUNG && n.richtung == Richtung.EIN && !k.abgelaufen(uhr()) && k.stufe == Kontaktstufe.OFFEN &&
            kannReagierenIn(n.gespraech)
    }

    /** Beantwortet die Einladung [kennung] von [konto]. Bei Ja trägt der Einladende einen ein, die Gruppe kommt dann als Stand. */
    override fun einladungAntworten(konto: String, kennung: Nachrichtenkennung, ja: Boolean): Nachricht {
        val jetzt = uhr()
        val nachricht = vorgang { v ->
            val verlauf = Verlauf(v)
            val n = verlauf.nachricht(konto, kennung)
            require(n != null && kannEinladungAntworten(n)) { "Lässt sich nicht beantworten" }
            val k = n.kontakt!!
            verlauf.kontaktSetzen(konto, kennung, Kontaktvermerk(if (ja) Kontaktstufe.JA else Kontaktstufe.NEIN, k.bis, k.wen, null))
            auftrag(v, konto, Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), jetzt, kennung, ja), kopie = true)
            verlauf.nachricht(konto, kennung)!!
        }
        melden()
        anstossen()
        return nachricht
    }

    /**
     * Eine Antwort von [absender] auf die eigene Einladung [f.ziel]: Gilt nur vom Eingeladenen, solange sie offen ist
     * (Frist wie bei [kontaktfreigabeAnnehmen]). Bei Ja kommt er in die Gruppe, sofern man noch Verwalter ist.
     * Kennt dieses Gerät die Einladung noch nicht (die Kopie vom einladenden Gerät ist noch unterwegs), wartet die Antwort
     * auf sie ([fruehereAntwortNachholen]).
     */
    private fun einladungsantwortAnnehmen(verlauf: Verlauf, v: Ablage, absender: String, f: Inhalt.Einladungsantwort, jetzt: Long, eingang: Long) {
        val da = verlauf.nachricht(absender, f.ziel)
        if (da == null) {
            val schluessel = "$EINLADUNG_FRUEH$absender/${f.ziel}"
            // Die erste Antwort zählt, wie bei einer Einladung, die schon da ist.
            if (verlauf.gibtEs(absender) && v.lesen(schluessel) == null && v.schluessel("$EINLADUNG_FRUEH$absender/").size < EINLADUNG_FRUEH_MAX) {
                v.schreiben(schluessel, Schreiber().lang(eingang).folge(f.zuBytes()).fertig())
            }
            return
        }
        val n = da.takeIf { it.art == Nachrichtenart.EINLADUNG && it.richtung == Richtung.AUS } ?: return
        val k = n.kontakt ?: return
        if (k.stufe != Kontaktstufe.OFFEN || (if (eingang > 0) minOf(eingang, jetzt) else jetzt) > k.bis + KONTAKT_KULANZ_MS) return
        verlauf.kontaktSetzen(absender, f.ziel, Kontaktvermerk(if (f.ja) Kontaktstufe.JA else Kontaktstufe.NEIN, k.bis, k.wen, null))
        val kennung = k.wen ?: return
        val g = verlauf.gruppe(kennung) ?: return
        val wer = namensform(verlauf, g, absender)
        if (!f.ja) {
            hinweisAblegen(verlauf, kennung, "$wer hat die Einladung abgelehnt.")
            return
        }
        if (absender in g.mitglieder) return
        // Vorher prüfen, nicht nachher abfangen: Ein Fehler mitten in der Änderung ließe halbe Schreibvorgänge zurück.
        val neue = g.mitglieder.filter { it != adresse.konto } + absender
        val ok = g.aktiv && adresse.konto in g.verwalter && neue.size < Inhalt.MAX_MITGLIEDER && verlauf.gibtEs(absender) && verlauf.gruppe(absender) == null
        if (ok) gruppeAendernIn(v, kennung, null, neue, null, hinweise = false)
        hinweisAblegen(verlauf, kennung, if (ok) "$wer ist der Einladung gefolgt." else "$wer wollte der Einladung folgen, konnte aber nicht hinzugefügt werden.")
    }

    /** Die Kopie der eigenen Einladung [kennung] an [konto] ist da: Kam die Antwort schon vorher, gilt sie jetzt. */
    private fun fruehereAntwortNachholen(verlauf: Verlauf, v: Ablage, konto: String, kennung: Nachrichtenkennung, jetzt: Long) {
        val schluessel = "$EINLADUNG_FRUEH$konto/$kennung"
        val bytes = v.lesen(schluessel) ?: return
        v.loeschen(schluessel)
        val l = Leser(bytes)
        val eingang = l.lang()
        einladungsantwortAnnehmen(verlauf, v, konto, Inhalt.lesen(l.folge(Int.MAX_VALUE)) as Inhalt.Einladungsantwort, jetzt, eingang)
    }

    /** Tritt aus der Gruppe aus: Die anderen Mitglieder und eigenen Geräte erfahren es, der Verlauf bleibt. */
    override fun austreten(gruppe: String) {
        vorgang { v ->
            val verlauf = Verlauf(v)
            val alt = verlauf.gruppe(gruppe) ?: throw IllegalArgumentException("Keine Gruppe")
            if (!alt.aktiv) return@vorgang
            hinweisAblegen(verlauf, gruppe, "Du hast die Gruppe verlassen.")
            verlauf.gruppeSetzen(alt.mit(aktiv = false))
            var kopie = true
            for (konto in alt.mitglieder.filter { it != adresse.konto }) {
                auftrag(v, konto, Inhalt.Austritt(Nachrichtenkennung.neu(), uhr(), gruppe), kopie)
                kopie = false
            }
        }
        melden()
        anstossen()
    }

    private fun namePruefen(name: String): String =
        name.trim().also { require(it.isNotEmpty() && it.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name ungültig" } }

    private fun mitgliederPruefen(v: Ablage, mitglieder: List<String>): List<String> {
        val verlauf = Verlauf(v)
        val konten = mitglieder.distinct().filter { it != adresse.konto }
        require(konten.isNotEmpty() && konten.size < Inhalt.MAX_MITGLIEDER) { "Anzahl der Mitglieder ungültig" }
        require(konten.all { Geraeteadresse.istKonto(it) && verlauf.gibtEs(it) && verlauf.gruppe(it) == null }) { "Nur Kontakte" }
        return konten
    }

    /** Mitglieder mit dem Namen, den dieses Handy für sie hat, und den Schlüsseln, die es kennt. */
    private fun details(v: Ablage, konten: List<String>): List<Gruppenmitglied> {
        val verlauf = Verlauf(v)
        val speicher = Schluesselspeicher(v)
        return konten.map { konto ->
            if (konto == adresse.konto) {
                // Ein PC, der beides noch nicht vom Handy hat, lässt es weg, statt etwas Falsches zu verteilen.
                val name = kontonameIn(v)
                Gruppenmitglied(konto, name.orEmpty(), speicher.identityKeyPair.publicKey.serialize(), if (name == null) null else eigenesProfil(v))
            } else {
                Gruppenmitglied(konto, verlauf.geteilterName(konto), speicher.identitaet(konto)?.serialize(), v.lesen(PROFIL + konto))
            }
        }
    }

    /** Der Stand geht an [an] (nicht sich selbst) und als Kopie einmal an die eigenen Geräte. */
    private fun standVerschicken(v: Ablage, stand: Gruppe, an: List<String>) {
        if (stand.details.size < 2) return
        val inhalt = Inhalt.Gruppenstand(Nachrichtenkennung.neu(), uhr(), stand.kennung, stand.fassung, stand.name, stand.ersteller, stand.details, stand.verwalter)
        an.forEachIndexed { i, konto -> auftrag(v, konto, inhalt, kopie = i == 0) }
    }

    /** Wer eine Nachricht in die Gruppe bekommt: alle Mitglieder außer diesem Konto. */
    private fun empfaenger(gruppe: Gruppe): List<String> = gruppe.mitglieder.filter { it != adresse.konto }

    /** Die Gruppe hinter [konto], wenn es eine ist. In eine Gruppe, aus der dieses Konto draußen ist, geht nichts. */
    private fun gruppeZumSchreiben(konto: String): Gruppe? {
        val gruppe = verlauf.gruppe(konto) ?: return null
        require(gruppe.aktiv && empfaenger(gruppe).isNotEmpty()) { "Nicht mehr in der Gruppe" }
        return gruppe
    }

    /** Neuer eigener Sender Key beim nächsten Senden: neue Verteilung, alle müssen ihn neu bekommen. */
    private fun senderschluesselWechseln(v: Ablage, gruppe: String) {
        v.loeschen(VERTEILUNG + gruppe)
        for (s in v.schluessel("$VERTEILT$gruppe/")) v.loeschen(s)
    }

    // --- Kontakte hinzufügen (seit M8a) ----------------------------------------------------------------------

    /**
     * Ob sich der [kontaktcode] zeigen lässt. Am Handy immer. Ein frisch gekoppelter PC hat erst einen eigenen
     * Profilschlüssel und nur den Rechnernamen: Beides muss vorher vom Handy gekommen sein ([Inhalt.Kontoname]),
     * sonst trüge der Code einen falschen Namen oder einen Schlüssel, der nicht zum Konto passt. Aus demselben Grund
     * geht bis dahin auch kein [kontaktHinzufuegen].
     */
    override fun kontaktcodeBereit(): Boolean = synchronized(zustand) { kontonameIn(ablage) != null && ablage.schluessel(UEBERGABE).isEmpty() }

    /** Der eigene [Kontaktcode] für QR-Code oder Link: damit fügen andere dieses Konto hinzu. Nur, wenn [kontaktcodeBereit]. */
    override fun kontaktcode(): Kontaktcode = vorgang { v ->
        check(kontaktcodeBereit()) { "Name noch nicht vom Handy da" }
        Kontaktcode(server, adresse.konto, kontonameIn(v)!!, geraet.eigeneIdentitaet(), eigenesProfil(v))
    }

    /**
     * Fügt das Konto aus [code] hinzu: Gespräch mit dem Namen aus dem Code (ein vorhandener Name bleibt),
     * Identitätsschlüssel ungeprüft wie ein erster Kontakt (ein schon bekannter bleibt), Profilschlüssel, und eine
     * Vorstellung an das Konto, die dort das Gespräch mit diesem Handy anlegt. Nur Konten desselben Servers.
     * Liefert das Konto. Am PC nur, wenn [kontaktcodeBereit].
     *
     * Seit dem Paket „Schlüssel prüfen“: Wurde der Code als QR-Code vom anderen Handy [gescannt], gilt der
     * Schlüssel daraus als geprüft und ersetzt einen anderen bekannten. Ein Link prüft nichts, denn er kann
     * über jeden Weg gekommen sein.
     */
    override fun kontaktHinzufuegen(code: Kontaktcode, gescannt: Boolean): String {
        require(code.server == server) { "Anderer Server" }
        require(code.konto != adresse.konto) { "Eigenes Konto" }
        vorgang { v ->
            check(kontaktcodeBereit()) { "Name noch nicht vom Handy da" }
            val verlauf = Verlauf(v)
            if (!verlauf.gibtEs(code.konto) || verlauf.geteilterName(code.konto).isEmpty()) verlauf.umbenennen(code.konto, code.name)
            val speicher = Schluesselspeicher(v)
            if (gescannt) {
                val vorher = speicher.vertrauen(code.konto)
                require(speicher.festlegen(code.konto, code.identitaet)) { "Schlüssel ungültig" }
                if (vorher == Vertrauen.GEAENDERT) nochmalSenden(v, code.konto)
            } else {
                speicher.vorgeben(code.konto, code.identitaet)
            }
            v.schreiben(PROFIL + code.konto, code.profil)
            auftrag(v, code.konto, Inhalt.Vorstellung(Nachrichtenkennung.neu(), uhr(), kontonameIn(v)!!, null, eigenesProfil(v)), kopie = false)
        }
        anstossen()
        return code.konto
    }

    /** Der eigene Profilschlüssel, angelegt beim ersten Bedarf (Handys, die vor M8a eingerichtet wurden). */
    private fun eigenesProfil(v: Ablage): ByteArray =
        v.lesen(PROFIL_EIGEN) ?: Profilschluessel.neu().also { v.schreiben(PROFIL_EIGEN, it) }

    /**
     * Legt den Zugangsschlüssel beim Server ab, wenn er dort noch nicht liegt (nach dem Einrichten, nach einer
     * Wiederherstellung oder bei Handys aus der Zeit vor M8a).
     */
    private fun zugangsschluesselMelden() {
        val schluessel = vorgang { v -> Profilschluessel.zugangsschluessel(eigenesProfil(v)) } ?: return
        if (synchronized(zustand) { ablage.lesen(ZUGANG_GEMELDET) }?.contentEquals(schluessel) == true) return
        postamt.zugangsschluessel(schluessel)
        vorgang { it.schreiben(ZUGANG_GEMELDET, schluessel) }
    }

    /**
     * Was ein versiegelter Umschlag an [konto] dem Server zeigt: der Zugangsschlüssel aus dessen Profilschlüssel,
     * ohne ihn wie seit M5d der Identitätsschlüssel (der Server nimmt ihn nur, solange das Konto keinen
     * Zugangsschlüssel abgelegt hat).
     */
    private fun zustellausweis(konto: String): ByteArray? = synchronized(zustand) {
        ablage.lesen(PROFIL + konto)?.let { Profilschluessel.zugangsschluessel(it) } ?: geraet.identitaet(konto)
    }

    fun einladen(name: String): Einladungscode {
        require(name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
        val einladung = postamt.einladungAnlegen()
        val beleg = ByteArray(Einladungscode.BELEG).also { zufall.nextBytes(it) }
        vorgang { Verlauf(it).einladungMerken(beleg, name.trim()) }
        return Einladungscode(server, einladung.einladung, adresse.konto, eigenerName, eigeneIdentitaet, beleg)
    }

    /**
     * Merkt sich, dass die Einladung [code] als Link hinausgeht statt als QR-Code (seit M10c): Wer den Link
     * unterwegs mitliest, könnte den Beleg zurückbringen. Das Handy, das sich damit vorstellt, bekommt den Namen
     * der Einladung, sein Schlüssel gilt aber nur ungeprüft wie bei einem Kontaktlink.
     */
    fun einladungAlsLink(code: Einladungscode) {
        require(!code.ersatz && code.konto == adresse.konto) { "Einladung ungültig" }
        // Gibt es die Einladung hier nicht mehr (schon eingelöst), geht kein Link hinaus.
        require(vorgang { Verlauf(it).einladungAlsLink(code.beleg) }) { "Einladung unbekannt" }
    }

    /**
     * Einladung, mit der [konto] auf einem neuen Handy neu eingerichtet wird (seit M7, nur das erste Konto darf
     * das). Beim Einlösen fallen alle alten Geräte des Kontos weg, das neue Handy holt die Sicherung
     * ([wiederherstellen]) und behält so Identität und Chats.
     */
    fun ersatzEinladen(konto: String): Einladungscode {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Konto ungültig" }
        val einladung = postamt.einladungAnlegen(ersetzt = konto)
        val beleg = ByteArray(Einladungscode.BELEG).also { zufall.nextBytes(it) }
        vorgang { Verlauf(it).ersatzMerken(beleg, konto, uhr() + ERSATZ_MS) }
        return Einladungscode(server, einladung.einladung, adresse.konto, eigenerName, eigeneIdentitaet, beleg, ersatz = true)
    }

    // --- Konto zurückholen per Link (nur das Handy, das einladen darf) -----------------------------------------

    /**
     * Neuer Link, mit dem [konto] aus der Ferne auf ein neues Handy kommt ([Weblink.rueckholung]). Er gilt eine Stunde und
     * einmal, ein früherer Link für dasselbe Konto wird vorher zurückgezogen. Am Konto ändert sich noch nichts, erst
     * [rueckholungFreigeben] erlaubt es. Auch eine Freigabe, die noch kein Handy eingelöst hat, gilt danach nicht mehr. Wartet
     * schon ein neues Handy auf die Freigabe, wirft es [RueckholungWartet] und lässt alles, wie es ist.
     */
    fun rueckhollinkAnlegen(konto: String): Rueckhollink {
        require(Geraeteadresse.istKonto(konto) && konto != adresse.konto) { "Konto ungültig" }
        if (rueckholanfragen().any { it.konto == konto }) throw RueckholungWartet()
        for ((nummer, e) in Rueckholablage(ablage).alle()) {
            if (e.konto != konto) continue
            try {
                rueckholungAblehnen(nummer)
            } catch (fehler: Netzfehler) {
                // Schon eingelöst: Der frühere Link ist erledigt, dieser gilt für das nächste Handy.
                if (fehler.art != Netzfehlerart.ZU_SPAET) throw fehler
            }
        }
        val geheimnis = ByteArray(Rueckholcode.GEHEIMNIS).also { zufall.nextBytes(it) }
        val code = Rueckholcode(server, geheimnis, Mitmachen.oeffentlich(anfragepaar()), eigenerName)
        val angelegt = postamt.rueckholungAnlegen(Rueckholen.linkPruefwert(geheimnis))
        vorgang { Rueckholablage(it).merken(angelegt.nummer, Rueckholablage.Eintrag(konto, geheimnis, angelegt.gueltigBis, Rueckholablage.Stand.VERSCHICKT)) }
        return Rueckhollink(angelegt.nummer, konto, code, angelegt.gueltigBis)
    }

    /** Der offene Link für [konto], den noch niemand geöffnet hat, `null` ohne. */
    fun rueckhollink(konto: String): Rueckhollink? {
        val (nummer, e) = Rueckholablage(ablage).alle().entries.firstOrNull { (_, e) -> e.konto == konto && e.stand == Rueckholablage.Stand.VERSCHICKT && e.gueltigBis > uhr() }
            ?: return null
        val paar = ablage.lesen(ANFRAGEPAAR) ?: return null
        return Rueckhollink(nummer, konto, Rueckholcode(server, e.geheimnis, Mitmachen.oeffentlich(paar), eigenerName), e.gueltigBis)
    }

    /**
     * Neue Handys, die einen Link geöffnet haben und auf die Freigabe warten. Es fehlt, was nicht zu einem Link von diesem
     * Handy passt: Ohne das Geheimnis aus dem Link gibt es nichts freizugeben, egal was der Server schickt.
     */
    fun rueckholanfragen(): List<Rueckholanfrage> {
        vorgang { Rueckholablage(it).aufraeumen(uhr()) }
        if (Rueckholablage(ablage).alle().isEmpty()) return emptyList()
        val paar = ablage.lesen(ANFRAGEPAAR) ?: return emptyList()
        return postamt.rueckholungen().mapNotNull { eintrag ->
            val gemerkt = Rueckholablage(ablage).lesen(eintrag.nummer) ?: return@mapNotNull null
            val inhalt = try {
                Rueckholen.anfrageLesen(Mitmachen.oeffnen(paar, eintrag.anfrage, Rueckholen.INFO_ANFRAGE))
            } catch (_: Protokollfehler) {
                return@mapNotNull null
            }
            if (!java.security.MessageDigest.isEqual(inhalt.geheimnis, gemerkt.geheimnis)) return@mapNotNull null
            if (gemerkt.stand == Rueckholablage.Stand.VERSCHICKT) {
                vorgang { Rueckholablage(it).merken(eintrag.nummer, gemerkt.mit(Rueckholablage.Stand.GEOEFFNET)) }
            }
            Rueckholanfrage(eintrag.nummer, gemerkt.konto, Rueckholen.zahl(inhalt.geheimnis, inhalt.antwortschluessel), eintrag.angelegt, inhalt.antwortschluessel)
        }
    }

    /**
     * Gibt [anfrage] frei, nachdem der Eigentümer die Zahl verglichen hat: Das neue Handy bekommt eine Ersatzeinladung und löst
     * sie von selbst ein, dann sind die alten Geräte des Kontos weg. Der Beleg darin ist hier nicht gemerkt: Ein aus der
     * Ferne zurückgeholtes Handy mit neuem Schlüssel gilt nicht als geprüft. Ging die Antwort des Servers verloren, darf es
     * wiederholt werden.
     */
    fun rueckholungFreigeben(anfrage: Rueckholanfrage) {
        val gemerkt = requireNotNull(Rueckholablage(ablage).lesen(anfrage.nummer)?.takeIf { it.konto == anfrage.konto }) { "Anfrage unbekannt" }
        val einladung = postamt.einladungAnlegen(ersetzt = anfrage.konto)
        val beleg = ByteArray(Einladungscode.BELEG).also { zufall.nextBytes(it) }
        val code = Einladungscode(server, einladung.einladung, adresse.konto, eigenerName, eigeneIdentitaet, beleg, ersatz = true)
        try {
            postamt.rueckholungBeantworten(
                anfrage.nummer, Mitmachen.versiegeln(anfrage.antwortschluessel, Mitmachen.antwortBytes(code.zuText()), Rueckholen.INFO_ANTWORT),
                einladung.einladung,
            )
        } catch (fehler: Netzfehler) {
            // Ein früherer Versuch kam an, nur seine Antwort nicht.
            if (fehler.art != Netzfehlerart.ZU_SPAET) throw fehler
        }
        vorgang { Rueckholablage(it).merken(anfrage.nummer, gemerkt.mit(Rueckholablage.Stand.FREIGEGEBEN, einladung.gueltigBis)) }
    }

    /**
     * Zieht den Link [nummer] zurück, lehnt seine Anfrage ab oder nimmt die Freigabe zurück. Beim Server schon weg gilt auch.
     * Hat das neue Handy das Konto schon übernommen: [Netzfehlerart.ZU_SPAET].
     */
    fun rueckholungAblehnen(nummer: Long) {
        try {
            postamt.rueckholungLoeschen(nummer)
        } catch (fehler: Netzfehler) {
            if (fehler.art == Netzfehlerart.ZU_SPAET) vorgang { Rueckholablage(it).vergessen(nummer) }
            if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
        }
        vorgang { Rueckholablage(it).vergessen(nummer) }
    }

    private fun anfragepaar(): ByteArray = synchronized(zustand) {
        ablage.lesen(ANFRAGEPAAR) ?: Mitmachen.schluesselpaar().also { ablage.schreiben(ANFRAGEPAAR, it) }
    }

    // --- Sicherung (seit M7) --------------------------------------------------------------------------------

    /** Wiederherstellungscode dieses Handys. Gibt es noch keinen, entsteht er jetzt und bleibt. */
    fun sicherungscode(): Sicherungscode = vorgang { v ->
        v.lesen(CODE)?.let { Sicherungscode.lesen(it.decodeToString()) }
            ?: Sicherungscode.neu().also { v.schreiben(CODE, it.zuBytes()) }
    }

    /** Zeit der letzten gelungenen Sicherung beim Server, oder `null`. */
    val letzteSicherung: Long? get() = ablage.lesen(SICHERUNG_STAND)?.let { Leser(it).lang() }

    /** Stand der letzten gelungenen Sicherung samt Anhängen (seit M7c), oder `null`. */
    val sicherungsstand: Sicherungsbericht? get() = ablage.lesen(SICHERUNG_STAND)?.let { Sicherungsbericht.lesen(it) }

    /** Ergebnis der letzten Probe ([probe]), oder `null`. */
    val letzteProbe: Probeergebnis? get() = ablage.lesen(PROBE)?.let { runCatching { Probeergebnis.lesen(it) }.getOrNull() }

    /**
     * Sichert Identität, Kontakte und Verlauf verschlüsselt beim Server ([Sicherung]), dazu die Schlüssel der
     * App in [app]. Vor dem Hochladen entschlüsselt er die fertige Datei noch einmal und vergleicht (Gegenprobe),
     * eine kaputte Sicherung ersetzt nie die vorige. Netzfehler gehen an den Aufrufer.
     *
     * Seit M7c kommen die Anhänge dazu, die auf dem Handy liegen: genau in der verschlüsselten Form, in der sie
     * über den Server gingen, benannt nach ihrer Prüfsumme. Hochgeladen wird nur, was dem Server noch fehlt,
     * kleine zuerst. Ist sein Platz voll, fehlen die übrigen (siehe [Sicherungsbericht]). Erst nach der neuen
     * Sicherung löscht er gesicherte Anhänge, auf die sie nicht mehr zeigt.
     */
    fun sichern(app: Set<String> = emptySet()): Sicherungsbericht {
        val zeit = uhr()
        val (datei, eintraege) = sicherungBauen(app, zeit)
        val vorhanden = anhaengeSichern(eintraege)
        postamt.sicherungHochladen(datei)
        val gebraucht = eintraege.map { Verlauf.hex(it.pruefsumme) }.toSet()
        for (alt in vorhanden - gebraucht) leise { postamt.sicherungsanhangLoeschen(alt) }
        val da = eintraege.filter { it.stand == Anhangsstand.DA }.map { Verlauf.hex(it.pruefsumme) }.toSet()
        val stand = Sicherungsbericht(zeit, da.count { it in vorhanden }, da.count { it !in vorhanden })
        vorgang { it.schreiben(SICHERUNG_STAND, stand.zuBytes()) }
        melden()
        return stand
    }

    /** Verschlüsselt den Stand von jetzt als [Sicherung], samt Gegenprobe, und nennt die Anhänge, auf die er zeigt. */
    private fun sicherungBauen(app: Set<String>, zeit: Long): Pair<ByteArray, List<Anhangseintrag>> {
        val code = sicherungscode()
        val konto = adresse.konto
        val (klartext, eintraege) = synchronized(zustand) {
            Sicherung.klartext(ablage, konto, zeit, app) to anhangseintraege(ablage)
        }
        try {
            val datei = Sicherung.verschluesseln(klartext, code, konto)
            val probe = Sicherung.entschluesseln(datei, code, konto)
            try {
                if (!MessageDigest.isEqual(probe, klartext)) throw Protokollfehler(Fehlerart.UNGUELTIG)
                Sicherung.lesen(probe, konto, app)
            } finally {
                probe.fill(0)
            }
            return datei to eintraege
        } finally {
            klartext.fill(0)
        }
    }

    // --- Chats als Datei (Paket „Chats als Datei“) ----------------------------------------------------------

    /** Zeit der letzten Datei, die der Mensch gespeichert hat ([dateiVermerken]), oder `null`. */
    val letzteDatei: Long? get() = ablage.lesen(DATEI_STAND)?.let { Leser(it).lang() }

    /** Die App hat die Datei dort abgelegt, wo der Mensch sie haben wollte. */
    fun dateiVermerken() {
        vorgang { it.schreiben(DATEI_STAND, Schreiber().lang(uhr()).fertig()) }
        melden()
    }

    /** Ungefähre Größe einer Sicherungsdatei: alle Anhänge auf dem Handy, ohne den Text (höchstens 64 MB dazu). */
    fun dateigroesse(ohne: Set<String> = emptySet()): Long =
        dateianhaenge(synchronized(zustand) { anhangseintraege(ablage) })
            .filter { Verlauf.hex(it.pruefsumme) !in ohne }.sumOf { anhaenge.laenge(it.lokal) ?: 0L }

    /** Stand der täglichen Sicherung nach Google Drive ([Drivestand]). Geht nie mit in eine Sicherung. */
    fun driveStand(): Drivestand = ablage.lesen(DRIVE_STAND)?.let { Drivestand.lesen(it) } ?: Drivestand()

    /** Ändert den Stand in einem Zug, damit gleichzeitige Läufe und Schalter nichts verlieren. */
    fun driveStandAendern(aenderung: (Drivestand) -> Drivestand): Drivestand {
        val neu = vorgang { v ->
            val alt = v.lesen(DRIVE_STAND)?.let { Drivestand.lesen(it) } ?: Drivestand()
            aenderung(alt).also { v.schreiben(DRIVE_STAND, it.fertig()) }
        }
        melden()
        return neu
    }

    /**
     * Fragt den Server, ob dieses Handy noch zum Konto gehört. `false` nur, wenn er es abweist, etwa weil ein neues
     * Handy es ersetzt hat. Ohne Netz gilt es weiter als angemeldet.
     */
    fun nochAngemeldet(): Boolean {
        try {
            postamt.eigeneGeraete()
        } catch (fehler: Netzfehler) {
            if (fehler.art != Netzfehlerart.ANMELDEN) return true
            verbindung = Verbindung.ABGEMELDET
            melden()
            return false
        }
        return true
    }

    private fun dateianhaenge(eintraege: List<Anhangseintrag>) =
        eintraege.filter { it.stand == Anhangsstand.DA }.distinctBy { Verlauf.hex(it.pruefsumme) }

    /**
     * Schreibt alles, was auch [sichern] sichert, samt der Anhänge auf dem Handy verschlüsselt nach [ausgabe]
     * ([Sicherungsdatei]). Nichts geht an den Server. Fehlt ein Anhang oder ist er auf dem Handy beschädigt, zählt
     * der [Dateibericht] ihn, ebenso Anhänge, die dieses Handy noch nicht geladen hat. Fehler beim
     * Schreiben gehen an den Aufrufer, die Datei gilt dann nicht.
     * [fortschritt] bekommt geschriebene und erwartete Bytes.
     */
    fun inDateiSichern(
        ausgabe: OutputStream,
        app: Set<String> = emptySet(),
        /** Prüfsummen (hex) von Anhängen, die nicht mit hinein sollen, weil sie schon anderswo liegen. */
        ohne: Set<String> = emptySet(),
        fortschritt: (Long, Long) -> Unit = { _, _ -> },
    ): Dateibericht {
        val (sicherung, eintraege) = sicherungBauen(app, uhr())
        val nachrichten = synchronized(zustand) { ablage.schluessel(Verlauf.VERLAUF).size }
        val da = dateianhaenge(eintraege).filter { Verlauf.hex(it.pruefsumme) !in ohne }
        val gesamt = sicherung.size + da.sumOf { anhaenge.laenge(it.lokal) ?: 0L }
        var bisher = sicherung.size.toLong()
        var drin = 0
        val geschrieben = mutableSetOf<String>()
        Sicherungsdatei.kopf(ausgabe, sicherung)
        fortschritt(bisher, gesamt)
        for (eintrag in da) {
            val laenge = anhaenge.laenge(eintrag.lokal) ?: continue
            val heil = (anhaenge.lesen(eintrag.lokal) ?: continue).use { quelle ->
                Sicherungsdatei.anhang(ausgabe, eintrag.pruefsumme, laenge, quelle) { n ->
                    bisher += n
                    fortschritt(bisher, gesamt)
                }
            }
            if (heil) {
                drin++
                geschrieben += Verlauf.hex(eintrag.pruefsumme)
            }
        }
        Sicherungsdatei.ende(ausgabe)
        val dabei = da.map { Verlauf.hex(it.pruefsumme) }.toSet()
        val nichtGeladen = eintraege.filter { it.stand == Anhangsstand.WARTET || it.stand == Anhangsstand.ANTIPPEN }
            .map { Verlauf.hex(it.pruefsumme) }.toSet() - dabei
        return Dateibericht(nachrichten, drin, da.size - drin, nichtGeladen = nichtGeladen.size, summen = geschrieben)
    }

    /**
     * Holt Chats aus einer Sicherungsdatei dieses Kontos auf dieses Handy: Was hier schon steht, bleibt, wie es ist,
     * der Rest kommt dazu ([Verlauf.uebernehmen]). Hier Gelöschtes kommt nicht zurück. Name, Identität und Zugang
     * dieses Handys bleiben. Danach füllt es die Anhänge, die hier fehlen, jeder geprüft (Prüfsumme und MAC).
     * [quelle] öffnet die Datei von vorn, [code] ist der Notfallcode, der galt, als sie entstand. Passt er nicht oder
     * ist die Datei fremd oder beschädigt, wirft es [Fehlerart.UNGUELTIG] und nichts ist geändert. Bricht das Lesen erst
     * bei den Anhängen ab, sind die Nachrichten da ([Dateibericht.abgeschnitten]), ein neuer Versuch holt den Rest.
     */
    fun ausDateiEinspielen(
        quelle: () -> InputStream,
        code: Sicherungscode = sicherungscode(),
        app: Set<String> = emptySet(),
        fortschritt: (Long) -> Unit = {},
    ): Dateibericht = synchronized(einspielSperre) {
        quelle().use { ein ->
            val sicherung = Sicherungsdatei.sicherung(ein)
            val inhalt = sicherungOeffnen(sicherung, code, adresse.konto, app)
            val zahlen = Uebernahmezahlen()
            vorgang { v ->
                Verlauf(v).uebernehmen(uebernehmbar(v, inhalt.werte), zahlen, ausDatei = true) { neuerName() }
                alleWartendenAblegen(v)
            }
            melden()
            var bisher = sicherung.size.toLong()
            fortschritt(bisher)
            val gemeint = inhalt.werte.filterKeys { it.startsWith(Verlauf.ANHANG) }.values
                .mapNotNull { runCatching { Anhangseintrag.lesen(it) }.getOrNull() }
                .filter { it.stand == Anhangsstand.DA }.map { Verlauf.hex(it.pruefsumme) }.toSet()
            var geholt = 0
            einspielend = true
            val abgeschnitten = try {
                Sicherungsdatei.anhaenge(ein) { summe, laenge, daten ->
                    if (anhangEinspielen(summe, laenge, daten)) geholt++
                    bisher += laenge
                    fortschritt(bisher)
                }
                false
            } catch (_: java.io.IOException) {
                // Datei zu Ende, Verbindung zum Anbieter weg oder Speicher voll: Was da ist, bleibt.
                true
            } catch (_: Protokollfehler) {
                true
            } finally {
                einspielend = false
                if (aufraeumenDanach) {
                    aufraeumenDanach = false
                    leise { anhaengeAufraeumen() }
                }
            }
            val offen = synchronized(zustand) { anhangseintraege(ablage) }.groupBy { Verlauf.hex(it.pruefsumme) }
                .count { (summe, je) -> summe in gemeint && je.none { it.stand == Anhangsstand.DA } }
            Dateibericht(zahlen.neu, geholt, offen, abgeschnitten)
        }
    }

    /** Nur was zu Chats und Kontakten gehört: nichts, was dieses Handy selbst ausmacht oder zu einem alten Ablauf gehört. */
    private fun uebernehmbar(v: Ablage, werte: Map<String, ByteArray>): Map<String, ByteArray> = werte.filterKeys { schluessel ->
        when {
            // Kennt das Handy den Schlüssel des Kontakts schon, sagt ein alter Wechsel nichts mehr.
            schluessel.startsWith(Schluesselspeicher.WECHSEL) ->
                v.lesen(Schluesselspeicher.IDENTITAET + schluessel.removePrefix(Schluesselspeicher.WECHSEL)) == null
            schluessel.startsWith(Verlauf.GELOESCHT) || schluessel.startsWith(Verlauf.GELOESCHT_VOR) || schluessel.startsWith(Verlauf.VORSCHAU) -> true
            else -> Verlaufsuebergabe.BEREICHE.any { schluessel.startsWith(it) }
        }
    }

    /** Legt einen Anhang aus der Datei zu jeder Nachricht, der er fehlt. Liefert `false`, wenn ihn keine braucht oder er beschädigt ist. */
    private fun anhangEinspielen(summe: String, laenge: Long, daten: InputStream): Boolean {
        fun fehlt(e: Anhangseintrag) = e.stand != Anhangsstand.DA && Verlauf.hex(e.pruefsumme) == summe
        val ziele = synchronized(zustand) {
            ablage.schluessel(Verlauf.ANHANG).filter { s ->
                ablage.lesen(s)?.let { runCatching { Anhangseintrag.lesen(it) }.getOrNull() }?.let(::fehlt) == true
            }
        }
        if (ziele.isEmpty()) return false
        var geholt = false
        var erster: String? = null
        for (schluessel in ziele) {
            val lokal = neuerName()
            val eintrag = synchronized(zustand) { ablage.lesen(schluessel) }?.let { Anhangseintrag.lesen(it) } ?: continue
            val vorlage = erster
            anhaenge.schreiben(lokal) { aus ->
                if (vorlage == null) daten.copyTo(aus) else (anhaenge.lesen(vorlage) ?: throw java.io.IOException("weg")).use { it.copyTo(aus) }
            }
            try {
                Anhangsverschluesselung.pruefen({ anhaenge.lesen(lokal) ?: throw Protokollfehler(Fehlerart.UNGUELTIG) }, laenge, eintrag.oertlich())
            } catch (_: Protokollfehler) {
                anhaenge.loeschen(lokal)
                if (vorlage == null) return false
                continue
            }
            // Inzwischen vom Server geladen oder gelöscht: Dann gilt das.
            val uebernommen = vorgang { v ->
                val jetzt = v.lesen(schluessel)?.let { Anhangseintrag.lesen(it) }
                if (jetzt == null || !fehlt(jetzt)) return@vorgang false
                v.schreiben(schluessel, jetzt.mit(stand = Anhangsstand.DA, lokal = lokal).zuBytes())
                v.loeschen(LADEN + schluessel.removePrefix(Verlauf.ANHANG))
                true
            }
            if (!uebernommen) {
                anhaenge.loeschen(lokal)
                if (vorlage == null) return geholt
                continue
            }
            if (erster == null) erster = lokal
            geholt = true
        }
        if (geholt) melden()
        return geholt
    }

    /** Lädt fehlende Anhänge in die Sicherung. Liefert die Prüfsummen, die der Server danach hat. */
    private fun anhaengeSichern(eintraege: List<Anhangseintrag>): Set<String> {
        val vorhanden = postamt.sicherungsanhaenge().anhaenge.toMutableSet()
        var voll = false
        val fehlend = eintraege.filter { it.stand == Anhangsstand.DA }
            .distinctBy { Verlauf.hex(it.pruefsumme) }
            .filter { Verlauf.hex(it.pruefsumme) !in vorhanden }
            .sortedBy { it.groesse }
        for (eintrag in fehlend) {
            if (voll) break
            val hex = Verlauf.hex(eintrag.pruefsumme)
            val laenge = anhaenge.laenge(eintrag.lokal) ?: continue
            // Der Server nimmt in der Sicherung höchstens 100 MB je Anhang (Cloudflare), größere bleiben draußen.
            if (laenge > SICHERUNG_ANHANG_MAX) continue
            try {
                postamt.sicherungsanhangHochladen(hex, laenge) { anhaenge.lesen(eintrag.lokal) ?: throw java.io.IOException("weg") }
                vorhanden += hex
            } catch (fehler: Netzfehler) {
                when (fehler.art) {
                    // Voll: Die übrigen sind größer und passen auch nicht mehr.
                    Netzfehlerart.VOLL -> voll = true
                    // Zu groß oder Inhalt passt nicht zur Prüfsumme (Datei auf dem Handy kaputt): nur dieser fehlt.
                    Netzfehlerart.ZU_GROSS, Netzfehlerart.UNGUELTIG -> Unit
                    else -> throw fehler
                }
            }
        }
        return vorhanden
    }

    /**
     * Probe der Wiederherstellung (seit M7c): holt die Sicherung vom Server, entschlüsselt sie mit dem Code
     * dieses Handys, liest sie wie ein neues Handy und vergleicht den Identitätsschlüssel. Dazu prüft er, ob
     * der Server alle Anhänge hat, auf die sie zeigt, und lädt einen davon als Stichprobe (Prüfsumme und MAC).
     * Ist die Stichprobe verändert, löscht er sie beim Server, damit die nächste Sicherung sie neu hochlädt.
     * Eingespielt wird nichts. Das Ergebnis bleibt ([letzteProbe]), Netzfehler gehen an den Aufrufer.
     */
    fun probe(app: Set<String> = emptySet()): Probeergebnis {
        val code = sicherungscode()
        val konto = adresse.konto
        val jetzt = uhr()
        val ergebnis = probeOhneAblage(code, konto, app, jetzt)
        vorgang { it.schreiben(PROBE, ergebnis.zuBytes()) }
        melden()
        return ergebnis
    }

    private fun probeOhneAblage(code: Sicherungscode, konto: String, app: Set<String>, jetzt: Long): Probeergebnis {
        val datei = postamt.sicherungLaden(Sicherung.DATEI_MAX) ?: return Probeergebnis(jetzt, Probeart.KEINE_SICHERUNG, null, 0, 0, 0)
        val inhalt = try {
            sicherungOeffnen(datei, code, konto, app)
        } catch (_: Protokollfehler) {
            return Probeergebnis(jetzt, Probeart.UNLESBAR, null, 0, 0, 0)
        }
        val eigene = synchronized(zustand) { ablage.lesen(Schluesselspeicher.EIGENE_IDENTITAET) }
        if (eigene == null || !MessageDigest.isEqual(eigene, inhalt.werte[Schluesselspeicher.EIGENE_IDENTITAET])) {
            return Probeergebnis(jetzt, Probeart.UNLESBAR, inhalt.zeit, 0, 0, 0)
        }
        val nachrichten = inhalt.werte.keys.count { it.startsWith(Verlauf.VERLAUF) }
        val da = inhalt.werte.filterKeys { it.startsWith(Verlauf.ANHANG) }.values
            .mapNotNull { runCatching { Anhangseintrag.lesen(it) }.getOrNull() }
            .filter { it.stand == Anhangsstand.DA }
            .distinctBy { Verlauf.hex(it.pruefsumme) }
        val vorhanden = postamt.sicherungsanhaenge().anhaenge.toSet()
        val gesichert = da.filter { Verlauf.hex(it.pruefsumme) in vorhanden }
        val fehlen = da.size - gesichert.size
        val stichprobe = gesichert.filter { it.groesse <= AUTOMATISCH_MAX }.let { if (it.isEmpty()) null else it[zufall.nextInt(it.size)] }
        if (stichprobe != null) {
            val hoechstens = Anhangsverschluesselung.verschluesselteLaenge(stichprobe.groesse)
            val aus = java.io.ByteArrayOutputStream()
            try {
                postamt.sicherungsanhangLaden(Verlauf.hex(stichprobe.pruefsumme), hoechstens, aus)
                val bytes = aus.toByteArray()
                Anhangsverschluesselung.pruefen({ java.io.ByteArrayInputStream(bytes) }, bytes.size.toLong(), stichprobe.oertlich())
            } catch (fehler: Netzfehler) {
                if (fehler.art != Netzfehlerart.UNBEKANNT && fehler.art != Netzfehlerart.ZU_GROSS) throw fehler
                return Probeergebnis(jetzt, Probeart.ANHANG_KAPUTT, inhalt.zeit, nachrichten, gesichert.size, fehlen)
            } catch (_: Protokollfehler) {
                // Weg damit, die nächste Sicherung lädt ihn neu hoch.
                leise { postamt.sicherungsanhangLoeschen(Verlauf.hex(stichprobe.pruefsumme)) }
                return Probeergebnis(jetzt, Probeart.ANHANG_KAPUTT, inhalt.zeit, nachrichten, gesichert.size, fehlen)
            }
        }
        return Probeergebnis(jetzt, Probeart.OK, inhalt.zeit, nachrichten, gesichert.size, fehlen)
    }

    // --- Zustellen ------------------------------------------------------------------------------------------

    private fun auftrag(v: Ablage, konto: String, inhalt: Inhalt, kopie: Boolean, nurKopie: Boolean = false, nachrang: Boolean = false, nurOffene: Boolean = false) =
        ausgangSchreiben(v, auftragBytes(konto, inhalt, kopie, nurKopie, nurOffene), nachrang)

    private fun auftragBytes(konto: String, inhalt: Inhalt, kopie: Boolean, nurKopie: Boolean = false, nurOffene: Boolean = false) =
        Schreiber().byte(FORMAT).text(konto).byte(kopierbyte(kopie, nurKopie, nurOffene)).folge(inhalt.zuBytes()).fertig()

    /** 0 ohne Kopie, 1 mit, 2 nur die Kopie, 3 mit Kopie und nur an offene Mitglieder. Ältere Fassungen lesen 3 wie 1. */
    private fun kopierbyte(kopie: Boolean, nurKopie: Boolean = false, nurOffene: Boolean = false): Int =
        if (nurOffene) 3 else if (nurKopie) 2 else if (kopie) 1 else 0

    /**
     * Ob dieses Handy „gelesen“ und „angehört“ meldet und die der anderen zeigt (seit dem Paket „Lesebestätigung“,
     * Wunsch des Eigentümers vom 17.12.2026, wie bei Signal). Voreingestellt an. „Angekommen“ gilt immer.
     */
    fun lesebestaetigungen(): Boolean = ablage.lesen(LESEBESTAETIGUNG_AUS) == null

    fun lesebestaetigungenSchalten(an: Boolean) {
        synchronized(zustand) { if (an) ablage.loeschen(LESEBESTAETIGUNG_AUS) else ablage.schreiben(LESEBESTAETIGUNG_AUS, byteArrayOf(1)) }
    }

    /**
     * „Gelesen“ oder „angehört“ an [konto]: Ist die Lesebestätigung aus, geht nichts an den anderen, nur (einmal, mit
     * [kopie]) die Kopie an die eigenen Geräte, damit sie sich weiter abgleichen.
     */
    private fun lesemeldung(v: Ablage, konto: String, inhalt: Inhalt, kopie: Boolean) {
        if (lesebestaetigungen()) auftrag(v, konto, inhalt, kopie)
        else if (kopie) auftrag(v, konto, inhalt, kopie = true, nurKopie = true)
    }

    /** [nachrang]: erst, wenn sonst nichts mehr im Ausgang liegt. Der Ausgang geht nach Schlüssel sortiert hinaus. */
    private fun ausgangSchreiben(v: Ablage, bytes: ByteArray, nachrang: Boolean = false) {
        val nummer = (v.lesen(ZAEHLER_AUSGANG)?.let { Leser(it).lang() } ?: 0L) + 1
        v.schreiben(ZAEHLER_AUSGANG, Schreiber().lang(nummer).fertig())
        v.schreiben((if (nachrang) NACHRANG else AUSGANG) + nummer.toString(16).padStart(16, '0'), bytes)
    }

    /**
     * Wartet die eigene Nachricht [kennung] noch im Ausgang, geht sie nach „Bei mir löschen“ nicht mehr hinaus,
     * samt ihren Zusätzen. Ist sie schon hinaus, bleibt der Ausgang, wie er ist. Was gerade unterwegs ist, lässt
     * sich nicht mehr aufhalten, und wer in einer Gruppe die Nachricht schon hat, behält sie.
     */
    private fun ausDemAusgang(v: Ablage, konto: String, kennung: Nachrichtenkennung) {
        val auftraege = v.schluessel(AUSGANG).mapNotNull { auftragLesen(it) }.filter { it.konto == konto && !it.nachrang }
        val nachricht = auftraege.filter { it.zeigtSich && it.kennung == kennung }
        if (nachricht.isEmpty()) return
        // Wird sie nur nachgereicht, haben die anderen sie schon: Eine Bearbeitung für sie geht weiter hinaus.
        val nurNachgereicht = nachricht.all { it.nurOffene }
        val zusaetze = auftraege.filter { bezug(it.inhalt) == kennung && (it.nurOffene || !nurNachgereicht) }
        for (auftrag in nachricht + zusaetze) {
            v.loeschen(auftrag.schluessel)
            for (s in v.schluessel(GESENDET_AN + auftrag.schluessel.removePrefix(AUSGANG) + "/")) v.loeschen(s)
        }
        Verlauf(v).anhangVergessen(konto, kennung)
        v.loeschen("$TEILSTAND$konto/$kennung")
        sendefortschritte.remove("$konto/$kennung")
        hochladenVermerkt.remove("$konto/$kennung")
        // War es eine bearbeitete Abstimmung, darf auch ihre noch wartende Vorfassung nicht mehr hinaus.
        Verlauf(v).ersetzteVon(konto, kennung)?.let { ausDemAusgang(v, konto, it) }
    }

    /** Auf welche Nachricht sich ein Zusatz bezieht, oder `null`. */
    private fun bezug(inhalt: Inhalt?): Nachrichtenkennung? = when (inhalt) {
        is Inhalt.Antwort -> inhalt.nachricht
        is Inhalt.Vorschau -> inhalt.nachricht
        is Inhalt.Bearbeitung -> inhalt.ziel
        is Inhalt.Reaktion -> inhalt.ziel
        is Inhalt.Stimme -> inhalt.ziel
        is Inhalt.AbstimmungBeenden -> inhalt.ziel
        is Inhalt.AbstimmungErsetzt -> inhalt.neu
        else -> null
    }

    /**
     * Ein Auftrag im Ausgang: entweder ein fertiger [inhalt] oder (seit M6) ein Anhang, der erst hochgeladen
     * werden muss ([hochladen]). Danach ersetzt ihn an derselben Stelle der fertige Inhalt mit dem Verweis.
     */
    private class Auftrag(val schluessel: String, val konto: String, val inhalt: Inhalt?, val kopie: Boolean, val hochladen: Hochladen? = null, kopierbyte: Int = 0) {
        /** Nur für die eigenen Geräte (Lesebestätigung aus). */
        val nurKopie: Boolean = hochladen == null && kopierbyte == 2
        /** In einer Gruppe nur an die Mitglieder, bei denen die Nachricht noch wartet ([inGruppenNachreichen]). */
        val nurOffene: Boolean = kopierbyte == 3
        val kennung: Nachrichtenkennung get() = inhalt?.kennung ?: hochladen!!.kennung
        /** Eine verfallene Nachricht, die noch einmal hinausgeht. */
        val nachrang: Boolean get() = schluessel.startsWith(NACHRANG)
        val zeigtSich: Boolean get() = hochladen != null || inhalt is Inhalt.Text || inhalt is Inhalt.Anhang || inhalt is Inhalt.Abstimmung ||
            inhalt is Inhalt.Kontaktkarte || inhalt is Inhalt.Gruppeneinladung
    }

    private class Zurueckgenommen : RuntimeException()

    private class Hochladen(val kennung: Nachrichtenkennung, val zeit: Long, val text: String?)

    /** Erster Auftrag im Ausgang. Einen, der sich nicht lesen lässt, verwirft er, damit der Ausgang nicht hängt. */
    private fun naechsterAuftrag(): Auftrag? = synchronized(zustand) {
        while (true) {
            val schluessel = ablage.schluessel(AUSGANG).firstOrNull() ?: return null
            auftragLesen(schluessel)?.let { return it }
            vorgang { it.loeschen(schluessel) }
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    /** `false`, wenn der Auftrag inzwischen aus dem Ausgang genommen wurde ([ausDemAusgang]). */
    private fun wartetNoch(auftrag: Auftrag): Boolean = synchronized(zustand) { ablage.lesen(auftrag.schluessel) != null }

    /** `null`, wenn er sich nicht lesen lässt. */
    private fun auftragLesen(schluessel: String): Auftrag? = try {
        val leser = Leser(ablage.lesen(schluessel) ?: ByteArray(0))
        val format = leser.byte()
        if (format != FORMAT && format != FORMAT_HOCHLADEN) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val konto = leser.text(36)
        val kopieByte = leser.byte()
        val kopie = kopieByte != 0
        if (format == FORMAT) {
            val inhalt = Inhalt.lesen(leser.folge(Int.MAX_VALUE))
            leser.ende()
            Auftrag(schluessel, konto, inhalt, kopie, kopierbyte = kopieByte)
        } else {
            val kennung = Nachrichtenkennung(leser.roh(Nachrichtenkennung.LAENGE))
            val zeit = leser.lang()
            val text = when (leser.byte()) {
                0 -> null
                1 -> leser.text(Inhalt.MAX_TEXT)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            leser.ende()
            Auftrag(schluessel, konto, null, kopie, Hochladen(kennung, zeit, text), kopieByte)
        }
    } catch (_: Protokollfehler) {
        null
    }

    private val einspielSperre = Any()
    @Volatile private var einspielend = false
    @Volatile private var aufraeumenDanach = false

    private val sendePause = java.util.concurrent.atomic.AtomicInteger(SENDEPAUSE_MIN_MS)
    private var sendeVersuch: ScheduledFuture<*>? = null

    /**
     * Stößt [zustellen] im Hintergrund an. Ist der Server nicht erreichbar, versucht er es selbst wieder, mit
     * wachsender Pause (5 Sekunden bis 5 Minuten), solange der Briefträger lebt. Die App stößt zusätzlich an,
     * wenn das Netz zurückkommt.
     */
    fun anstossen() {
        if (arbeiter.isShutdown) return
        arbeiter.execute {
            var fertig = false
            leise({ fehlerVermerken(Protokollereignis.HINTERGRUND_FEHLER, it) }) {
                prekeysHochladen()
                val zugestellt = zustellen()
                fertig = laden() && zugestellt && uebergabeNachholen() && uebergabenHolen() && kontonameAbgleichen()
            }
            if (fertig) fehlerVorbei(Protokollereignis.HINTERGRUND_FEHLER)
            synchronized(sendePause) {
                sendeVersuch?.cancel(false)
                sendeVersuch = null
                if (fertig) {
                    sendePause.set(SENDEPAUSE_MIN_MS)
                } else if (!arbeiter.isShutdown && verbindung != Verbindung.ABGEMELDET) {
                    val warten = sendePause.get()
                    sendePause.set(minOf(warten * 2, SENDEPAUSE_MAX_MS))
                    sendeVersuch = arbeiter.schedule({ anstossen() }, warten.toLong(), TimeUnit.MILLISECONDS)
                }
            }
        }
    }

    /**
     * Arbeitet den Ausgang der Reihe nach ab. Liefert `true`, wenn er leer ist, `false`, wenn der Server
     * gerade nicht erreichbar ist (der nächste Anstoß versucht es wieder).
     */
    fun zustellen(): Boolean {
        synchronized(sendeSperre) {
            // Frisches zuerst: Die Suche nach Verfallenem darf es nicht aufhalten.
            if (!zustellenGesperrt()) return false
            var etwas = false
            leise({ fehlerVermerken(Protokollereignis.HINTERGRUND_FEHLER, it) }) { etwas = verfalleneNeuSenden() }
            return !etwas || zustellenGesperrt()
        }
    }

    private fun zustellenGesperrt(): Boolean {
        while (true) {
            val auftrag = naechsterAuftrag() ?: return true
            val endgueltig: Zustand? = try {
                if (auftrag.hochladen != null) {
                    // Erst hochladen, dann steht an derselben Stelle der fertige Inhalt, der wie Text hinausgeht.
                    if (hochladen(auftrag, auftrag.hochladen)) continue
                    Zustand.NICHT_GESENDET
                } else {
                    val inhalt = auftrag.inhalt!!
                    val gruppe = inhalt.gruppe?.takeIf { it == auftrag.konto }
                    val notiz = auftrag.konto == adresse.konto && auftrag.kopie
                    if (auftrag.nurKopie || notiz) {
                        // Nur für die eigenen Geräte (Lesebestätigung aus, Notizen): an einen anderen geht nichts.
                    } else if (gruppe != null) {
                        // Gruppennachricht (seit M8b): Haken je Mitglied setzt gruppeSenden selbst.
                        if (!gruppeSenden(auftrag, gruppe, inhalt)) return false
                    } else {
                        // Eine Übergabe an das eigene Konto geht nur an die anderen eigenen Geräte.
                        senden(auftrag.konto, inhalt, ausserSich = auftrag.konto == adresse.konto)
                    }
                    // Inzwischen bei mir gelöscht: Dann bekommen auch die eigenen Geräte keine Kopie mehr.
                    if (auftrag.kopie && wartetNoch(auftrag)) senden(adresse.konto, kopie(inhalt, auftrag.konto), ausserSich = true)
                    // Eine Notiz erwartet keine Bestätigung: gleich „gelesen“, so gilt sie nie als „nicht angekommen“.
                    if (gruppe != null) null else if (notiz) Zustand.GELESEN else Zustand.GESENDET
                }
            } catch (fehler: Netzfehler) {
                when (fehler.art) {
                    // Später noch einmal
                    Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER, Netzfehlerart.SERVER -> return false
                    Netzfehlerart.ANMELDEN -> {
                        verbindung = Verbindung.ABGEMELDET
                        melden()
                        return false
                    }
                    // Der Server nimmt es nie an: nicht den ganzen Ausgang aufhalten.
                    else -> Zustand.NICHT_GESENDET
                }
            } catch (_: Protokollfehler) {
                // Neuer Schlüssel bei einem geprüften Kontakt, kein Bündel zu bekommen oder ein ungültiges Bündel.
                Zustand.NICHT_GESENDET
            }
            vorgang { v ->
                v.loeschen(auftrag.schluessel)
                for (s in v.schluessel(GESENDET_AN + auftrag.schluessel.removePrefix(AUSGANG) + "/")) v.loeschen(s)
                // Seit dem Paket „Kontakt teilen“: Ging die Frage nie hinaus, sagt es die eigene Karte (statt eine Woche „gefragt“).
                val frage = auftrag.inhalt as? Inhalt.Kontaktfrage
                if (frage != null && endgueltig == Zustand.NICHT_GESENDET) {
                    val verlauf = Verlauf(v)
                    verlauf.weitergabe(frage.kennung)?.let { an ->
                        verlauf.weitergabeVergessen(frage.kennung)
                        verlauf.zustandSetzen(an, frage.kennung, Zustand.NICHT_GESENDET)
                    }
                }
                // Seit dem Paket „Stand am PC“: Erst jetzt ist sicher, dass die Frage ankommt. Die eigenen Geräte warten mit auf die Antwort.
                if (frage != null && endgueltig == Zustand.GESENDET) {
                    val verlauf = Verlauf(v)
                    verlauf.weitergabe(frage.kennung)?.let { an ->
                        val name = verlauf.gespraech(auftrag.konto).name
                        auftrag(v, adresse.konto, Inhalt.Kontaktweitergabe(frage.kennung, frage.zeit, an, auftrag.konto, name), kopie = false)
                    }
                }
                if (auftrag.zeigtSich && auftrag.kopie && endgueltig == null) zustellstandMelden(Verlauf(v), v, auftrag)
                if (auftrag.zeigtSich && endgueltig != null) {
                    val verlauf = Verlauf(v)
                    if (verlauf.gruppe(auftrag.konto) != null) {
                        // Gescheitert, bevor ein Mitglied an der Reihe war: für alle, die noch warten.
                        verlauf.haken(auftrag.konto, auftrag.kennung).filterValues { it == Zustand.WARTET }.keys
                            .forEach { verlauf.hakenSetzen(auftrag.konto, auftrag.kennung, it, endgueltig) }
                    } else {
                        verlauf.zustandSetzen(auftrag.konto, auftrag.kennung, endgueltig)
                    }
                    if (auftrag.nachrang && endgueltig == Zustand.NICHT_GESENDET) verlauf.verfalleneNichtGesendet(auftrag.konto, auftrag.kennung)
                }
                if (auftrag.zeigtSich && !auftrag.nurKopie && endgueltig != Zustand.NICHT_GESENDET) hinausgegangen(v, Verlauf(v), auftrag.konto, auftrag.kennung)
            }
            melden()
        }
    }

    /**
     * Seit dem Paket „Stand am PC“: Ging eine Gruppennachricht nicht an genau die Mitglieder, die das andere eigene Gerät
     * annimmt (alle), erfährt es das. Die Kopie selbst sagt es nicht.
     */
    private fun zustellstandMelden(verlauf: Verlauf, v: Ablage, auftrag: Auftrag) {
        val gruppe = verlauf.gruppe(auftrag.konto) ?: return
        val haken = verlauf.haken(auftrag.konto, auftrag.kennung).ifEmpty { return }
        if (haken.keys == empfaenger(gruppe).toSet() && Zustand.NICHT_GESENDET !in haken.values) return
        val stand = Inhalt.Zustellstand(Nachrichtenkennung.neu(), uhr(), auftrag.kennung, haken.mapValues { it.value != Zustand.NICHT_GESENDET }, auftrag.konto)
        auftrag(v, auftrag.konto, stand, kopie = true, nurKopie = true)
    }

    /** [Inhalt.Zustellstand] vom anderen eigenen Gerät. Fehlt die Kopie der Nachricht noch, wartet er auf sie. */
    private fun zustellstandAnnehmen(verlauf: Verlauf, v: Ablage, gruppe: String, z: Inhalt.Zustellstand, jetzt: Long) {
        if (!verlauf.kennt(gruppe, z.nachricht)) {
            val schluessel = "$STAND_FRUEH$gruppe/${z.nachricht}"
            fruehSchreiben(v, "$STAND_FRUEH$gruppe/", mapOf(schluessel to Schreiber().lang(jetzt).folge(z.zuBytes()).fertig()), STAND_FRUEH_MAX)
        } else if (verlauf.nachricht(gruppe, z.nachricht)?.richtung == Richtung.AUS) {
            verlauf.hakenAbgleichen(gruppe, z.nachricht, z.mitglieder.filterKeys { it != adresse.konto })
        }
    }

    /**
     * Lädt den Anhang eines Auftrags hoch und ersetzt den Auftrag durch den fertigen Inhalt. Liefert `false`,
     * wenn der Anhang auf dem Handy fehlt (dann geht er nie hinaus). Netzfehler wirft es weiter.
     */
    private fun hochladen(auftrag: Auftrag, h: Hochladen): Boolean {
        val merkSchluessel = "$TEILSTAND${auftrag.konto}/${h.kennung}"
        val fortschrittSchluessel = "${auftrag.konto}/${h.kennung}"
        // Geht der Anhang nie hinaus, bleibt weder Balken noch gemerkter Stand stehen.
        fun vergessen() {
            sendefortschritte.remove(fortschrittSchluessel)
            hochladenVermerkt.remove(fortschrittSchluessel)
            vorgang { it.loeschen(merkSchluessel) }
            fortschrittMelden()
        }
        val eintrag = verlauf.anhang(auftrag.konto, h.kennung) ?: run {
            vergessen()
            return false
        }
        val kennung = eintrag.ablage ?: run {
            val laenge = anhaenge.laenge(eintrag.lokal) ?: run {
                vergessen()
                return false
            }
            // Seit dem Paket „Sende-Fortschritt“: ein abgebrochenes Hochladen in Teilen geht dort weiter, wo es war.
            val gemerkt = Teilstand.lesen(synchronized(zustand) { ablage.lesen(merkSchluessel) })
            val start = minOf((gemerkt?.fertig ?: 0) * Postamt.TEIL, laenge)
            // Ohne Netz kommt derselbe Versuch mit wachsender Pause wieder: nur vermerken, was sich geändert hat.
            if (hochladenVermerkt.put(fortschrittSchluessel, start) != start) {
                if (gemerkt != null && start > 0) vermerken(Protokollereignis.HOCHLADEN_FORTGESETZT, start) else vermerken(Protokollereignis.HOCHLADEN_BEGONNEN, laenge)
            }
            fortschrittSetzen(fortschrittSchluessel, Sendefortschritt(start, laenge, laeuft = true), immer = true)
            try {
                postamt.anhangHochladen(
                    laenge,
                    stand = gemerkt,
                    merken = { neu ->
                        // Zwischen zwei Teilen: Wurde die Nachricht gelöscht, endet das Hochladen hier.
                        if (!wartetNoch(auftrag)) throw Zurueckgenommen()
                        if (neu == null) vermerken(Protokollereignis.HOCHLADEN_NEU_BEGONNEN)
                        vorgang { v -> if (neu == null) v.loeschen(merkSchluessel) else v.schreiben(merkSchluessel, neu.zuBytes()) }
                    },
                    fortschritt = { gesendet -> fortschrittSetzen(fortschrittSchluessel, Sendefortschritt(gesendet, laenge, laeuft = true)) },
                ) { anhaenge.lesen(eintrag.lokal) ?: throw java.io.IOException("Anhang fehlt") }
            } catch (fehler: Exception) {
                // Inzwischen bei mir gelöscht: nichts bleibt stehen, der nächste Auftrag ist dran.
                if (!wartetNoch(auftrag)) {
                    vergessen()
                    return true
                }
                fehlerVermerken(Protokollereignis.HOCHLADEN_ABGEBROCHEN, fehler)
                // Was der Server nie annimmt (zu groß, abgelehnt …), wird im Ausgang „nicht gesendet“: kein „geht weiter“.
                if (fehler is Netzfehler && fehler.art !in WIEDERHOLBAR) {
                    vergessen()
                    throw fehler
                }
                // Was schon beim Server liegt, bleibt: Der Balken steht dort, wo es beim nächsten Versuch weitergeht.
                val bleibt = Teilstand.lesen(synchronized(zustand) { ablage.lesen(merkSchluessel) })?.fertig?.let { minOf(it * Postamt.TEIL, laenge) } ?: 0
                fortschrittSetzen(fortschrittSchluessel, Sendefortschritt(bleibt, laenge, laeuft = false), immer = true)
                throw fehler
            }.also {
                vermerken(Protokollereignis.HOCHLADEN_FERTIG, laenge)
                fehlerVorbei(Protokollereignis.HOCHLADEN_ABGEBROCHEN)
                hochladenVermerkt.remove(fortschrittSchluessel)
            }
        }
        sendefortschritte.remove(fortschrittSchluessel)
        fortschrittMelden()
        vorgang { v ->
            v.loeschen(merkSchluessel)
            // Während des Hochladens bei mir gelöscht: weder Anhangseintrag noch Auftrag wieder anlegen.
            if (v.lesen(auftrag.schluessel) == null) return@vorgang
            val neu = eintrag.mit(ablage = kennung)
            Verlauf(v).anhangSetzen(auftrag.konto, h.kennung, neu)
            val gruppe = Verlauf(v).gruppe(auftrag.konto)?.kennung
            v.schreiben(auftrag.schluessel, auftragBytes(auftrag.konto, Inhalt.Anhang(h.kennung, h.zeit, neu.verweis(), h.text, gruppe = gruppe), auftrag.kopie, nurOffene = auftrag.nurOffene))
            // Seit dem Paket „Antworten“: Das Zitat steht im Verlauf und geht als Zusatz hinter dem Anhang hinaus.
            Verlauf(v).nachricht(auftrag.konto, h.kennung)?.zitat?.let {
                auftrag(v, auftrag.konto, Inhalt.Antwort(Nachrichtenkennung.neu(), h.zeit, h.kennung, it, gruppe = gruppe), auftrag.kopie, nachrang = auftrag.nachrang, nurOffene = auftrag.nurOffene)
            }
        }
        return true
    }

    // --- Anhänge laden (seit M6) ----------------------------------------------------------------------------

    /**
     * Lädt alle Anhänge, die darauf warten (`laden/<konto>/<kennung>`), prüft sie und legt sie verschlüsselt ab.
     * Liefert `false`, wenn der Server gerade nicht erreichbar ist (der nächste Anstoß versucht es wieder).
     */
    internal fun laden(): Boolean {
        synchronized(ladeSperre) {
            for (schluessel in synchronized(zustand) { ablage.schluessel(LADEN) }) {
                val konto = schluessel.removePrefix(LADEN).substringBefore('/')
                val kennung = runCatching { Nachrichtenkennung(hexBytes(schluessel.substringAfterLast('/'))) }.getOrNull()
                val eintrag = kennung?.let { verlauf.anhang(konto, it) }
                val stand: Anhangsstand = if (eintrag == null) {
                    Anhangsstand.KAPUTT
                } else {
                    try {
                        // Kam er inzwischen aus einer Sicherungsdatei, ist nichts mehr zu laden.
                        if (eintrag.stand == Anhangsstand.DA) Anhangsstand.DA else ladenEiner(eintrag)
                    } catch (fehler: Netzfehler) {
                        when (fehler.art) {
                            Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER, Netzfehlerart.SERVER -> return false
                            Netzfehlerart.ANMELDEN -> {
                                verbindung = Verbindung.ABGEMELDET
                                melden()
                                return false
                            }
                            Netzfehlerart.UNBEKANNT -> Anhangsstand.ABGELAUFEN
                            else -> Anhangsstand.KAPUTT
                        }
                    }
                }
                vorgang { v ->
                    v.loeschen(schluessel)
                    // Eine inzwischen gelöschte Nachricht (Paket „Nachrichten löschen“) bekommt ihren Anhangseintrag nicht zurück.
                    // Ebenso gilt, was in der Zwischenzeit aus einer Sicherungsdatei kam ([anhangEinspielen]).
                    val schonDa = eintrag != null && Verlauf(v).anhang(konto, kennung)?.stand == Anhangsstand.DA
                    if (eintrag != null && !schonDa && Verlauf(v).nachricht(konto, kennung)?.geloescht == null) Verlauf(v).anhangSetzen(konto, kennung, eintrag.mit(stand = stand))
                }
                melden()
            }
            return true
        }
    }

    /**
     * Lädt einen Anhang vom Server. Hat der Server ihn nicht mehr (nach 30 Tagen) oder kennt das Handy keine
     * Kennung (etwa nach dem Wiederherstellen), holt er ihn aus den gesicherten Anhängen dieses Kontos (seit M7c).
     */
    private fun ladenEiner(eintrag: Anhangseintrag): Anhangsstand {
        val hoechstens = Anhangsverschluesselung.verschluesselteLaenge(eintrag.groesse)
        val kennung = eintrag.ablage
        var geladen = false
        if (kennung != null) {
            try {
                anhaenge.schreiben(eintrag.lokal) { postamt.anhangLaden(kennung, hoechstens, it) }
                geladen = true
            } catch (fehler: Netzfehler) {
                if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
            }
        }
        if (!geladen) {
            anhaenge.schreiben(eintrag.lokal) { postamt.sicherungsanhangLaden(Verlauf.hex(eintrag.pruefsumme), hoechstens, it) }
        }
        val laenge = anhaenge.laenge(eintrag.lokal) ?: return Anhangsstand.KAPUTT
        return try {
            Anhangsverschluesselung.pruefen({ anhaenge.lesen(eintrag.lokal) ?: throw Protokollfehler(Fehlerart.UNGUELTIG) }, laenge, eintrag.oertlich())
            Anhangsstand.DA
        } catch (_: Protokollfehler) {
            anhaenge.loeschen(eintrag.lokal)
            Anhangsstand.KAPUTT
        }
    }

    /** Löscht Anhänge in der Ablage, auf die kein Verlauf mehr zeigt (etwa nach einem Absturz beim Senden). */
    private fun anhaengeAufraeumen() {
        // Ein Anhang aus einer Sicherungsdatei liegt schon da, bevor der Verlauf auf ihn zeigt.
        // Dann räumt das Einspielen am Ende selbst auf.
        if (einspielend) {
            aufraeumenDanach = true
            return
        }
        (anhaenge as? OrdnerAnhangsablage)?.aufraeumen()
        val bekannt = verlauf.anhangNamen()
        anhaenge.namen().filter { it !in bekannt }.forEach { leise { anhaenge.loeschen(it) } }
    }

    /**
     * Verschlüsselt für alle Geräte von [konto] und schickt es ab, ganz oder gar nicht (wie bei Signal). Bei 409
     * und 410 nennt der Server die richtigen Geräte, dann geht es mit neuer Liste noch einmal.
     */
    private fun senden(konto: String, inhalt: Inhalt, ausserSich: Boolean): List<Int> {
        // Sealed Sender: an andere Konten versiegelt, solange der Server ein Zertifikat ausstellt und den
        // Zustellausweis annimmt. Sonst (und an eigene Geräte, die den Absender ohnehin kennen) wie bisher.
        var versiegeln: Absenderzertifikat? = if (ausserSich) null else absenderzertifikat()
        var ziele: List<Int> = synchronized(zustand) { geraet.geraeteMitSitzung(konto) }
        if (ausserSich) ziele = if (ziele.isEmpty()) eigeneGeraete() else ziele
        if (ziele.isEmpty() && !ausserSich) ziele = postamt.geraete(konto)
        ziele = ziele.filterNot { ausserSich && it == adresse.geraet }
        repeat(VERSUCHE) {
            if (ziele.isEmpty()) {
                if (ausserSich) return emptyList()
                throw Netzfehler(Netzfehlerart.UNBEKANNT)
            }
            val umschlaege = ziele.map { verschluesseln(Geraeteadresse(konto, it), inhalt, versiegeln) }
            val ausweis = versiegeln?.let { zustellausweis(konto) }
            val antwort = try {
                postamt.senden(konto, umschlaege, dringend(inhalt, ausserSich), ausweis)
            } catch (fehler: Netzfehler) {
                // Der Server nimmt den Ausweis nicht an (etwa neuer Schlüssel beim Empfänger): offen noch einmal.
                if (ausweis == null || fehler.art != Netzfehlerart.ANMELDEN) throw fehler
                versiegeln = null
                return@repeat
            }
            when (antwort) {
                is Sendeantwort.Angenommen -> return ziele
                is Sendeantwort.Abweichung -> {
                    synchronized(zustand) { antwort.ueberzaehlig.forEach { geraet.sitzungVerwerfen(Geraeteadresse(konto, it)) } }
                    ziele = (ziele - antwort.ueberzaehlig.toSet() + antwort.fehlend).distinct().sorted()
                    if (ausserSich) eigeneVergessen()
                }
                is Sendeantwort.Veraltet ->
                    synchronized(zustand) { antwort.geraete.forEach { geraet.sitzungVerwerfen(Geraeteadresse(konto, it)) } }
            }
        }
        throw Netzfehler(Netzfehlerart.SERVER)
    }

    /**
     * Schickt eine Gruppennachricht an jedes Mitglied, das sie beim Schreiben bekommen sollte (seit M8b). Wer sie
     * schon hat, ist gemerkt (`ggesendet/<auftrag>/<konto>`), so bekommt nach einer Unterbrechung niemand sie
     * doppelt. Was ein Mitglied nie annimmt, wird für dieses Mitglied „nicht gesendet“, die anderen bekommen sie
     * trotzdem. Liefert `false`, wenn der Server gerade nicht erreichbar ist.
     */
    private fun gruppeSenden(auftrag: Auftrag, gruppe: String, inhalt: Inhalt): Boolean {
        val marke = GESENDET_AN + auftrag.schluessel.removePrefix(AUSGANG) + "/"
        val stand = verlauf.gruppe(gruppe)
        val alle = stand?.let { empfaenger(it) }.orEmpty().toSet()
        // Ohne Haken (vor dem Paket „Stand am PC“ am anderen eigenen Gerät geschrieben, oder eine schon ersetzte Abstimmung)
        // geht eine Änderung an alle Mitglieder. Sonst erführe niemand davon.
        val vorgesehen = when {
            // Geht sie noch einmal hinaus, nur an die, bei denen sie nicht ankam.
            auftrag.zeigtSich -> verlauf.haken(gruppe, auftrag.kennung).filterValues {
                if (auftrag.nurOffene) it == Zustand.WARTET else !auftrag.nachrang || it == Zustand.GESENDET
            }.keys
            // Eine Bearbeitung geht an alle, an die die bearbeitete Nachricht ging (die noch Mitglied sind).
            inhalt is Inhalt.Bearbeitung -> verlauf.haken(gruppe, inhalt.ziel).keys.ifEmpty { alle }
            // Das Zurückziehen einer Nachricht ebenso.
            inhalt is Inhalt.Loeschung -> verlauf.haken(gruppe, inhalt.ziel).keys.ifEmpty { alle }
            // Das Ende einer Abstimmung ebenso.
            inhalt is Inhalt.AbstimmungBeenden -> verlauf.haken(gruppe, inhalt.ziel).keys.ifEmpty { alle }
            // Der Zusatz einer Antwort an dieselben wie die Nachricht selbst.
            inhalt is Inhalt.Antwort -> verlauf.haken(gruppe, inhalt.nachricht).filterValues { it != Zustand.NICHT_GESENDET }.keys
            inhalt is Inhalt.Vorschau -> verlauf.haken(gruppe, inhalt.nachricht).filterValues { it != Zustand.NICHT_GESENDET }.keys
            // Das Ersetzen einer Abstimmung an dieselben wie die neue Abstimmung.
            inhalt is Inhalt.AbstimmungErsetzt -> verlauf.haken(gruppe, inhalt.neu).filterValues { it != Zustand.NICHT_GESENDET }.keys
            // Eine Reaktion geht an alle Mitglieder (auch auf fremde Nachrichten, an die es keine Haken gibt), eine Stimme ebenso.
            inhalt is Inhalt.Reaktion || inhalt is Inhalt.Stimme -> alle
            else -> emptySet()
        }
        val empfaenger = vorgesehen.filter { stand != null && stand.aktiv && it in stand.mitglieder }.sorted()
        for (konto in vorgesehen - empfaenger.toSet()) {
            vorgang { Verlauf(it).hakenSetzen(gruppe, auftrag.kennung, konto, Zustand.NICHT_GESENDET) }
        }
        for (konto in empfaenger) {
            if (!wartetNoch(auftrag)) break
            if (synchronized(zustand) { ablage.lesen(marke + konto) } != null) continue
            val ergebnis = try {
                anMitglied(gruppe, konto, inhalt)
                Zustand.GESENDET
            } catch (fehler: Netzfehler) {
                when (fehler.art) {
                    Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER, Netzfehlerart.SERVER -> return false
                    Netzfehlerart.ANMELDEN -> throw fehler
                    else -> Zustand.NICHT_GESENDET
                }
            } catch (_: Protokollfehler) {
                Zustand.NICHT_GESENDET
            }
            vorgang { v ->
                v.schreiben(marke + konto, ByteArray(0))
                // Haken nur für Nachrichten im Verlauf, nicht für Bearbeitungen und Reaktionen.
                if (auftrag.zeigtSich) {
                    if (auftrag.nachrang && ergebnis == Zustand.NICHT_GESENDET) {
                        // Am geänderten Schlüssel scheitert es nur, bis er angenommen ist: Dann geht sie noch einmal hinaus.
                        if (Schluesselspeicher(v).vertrauen(konto) != Vertrauen.GEAENDERT) Verlauf(v).verfalleneNichtGesendet(gruppe, auftrag.kennung, konto)
                    } else Verlauf(v).hakenSetzen(gruppe, auftrag.kennung, konto, ergebnis)
                }
            }
            melden()
        }
        return true
    }

    /**
     * Eine Gruppennachricht an alle Geräte eines Mitglieds: einmal mit dem eigenen Sender Key verschlüsselt und je
     * Gerät versiegelt ([Geraet.gruppeVerschluesseln]). Geräte, die den aktuellen Sender Key noch nicht haben,
     * bekommen ihn vorher über die Sitzung zu zweit. Stellt der Server kein Zertifikat aus oder nimmt er den
     * Zustellausweis nicht an, geht die Nachricht zu zweit verschlüsselt wie jede andere, damit nichts hängen bleibt.
     */
    private fun anMitglied(gruppe: String, konto: String, inhalt: Inhalt) {
        val zertifikat = absenderzertifikat() ?: run {
            senden(konto, inhalt, ausserSich = false)
            return
        }
        repeat(VERSUCHE) {
            val verteilung = verteilung(gruppe)
            var geraete = synchronized(zustand) { geraet.geraeteMitSitzung(konto) }
            if (geraete.isEmpty() || geraete.any { !hatSenderschluessel(gruppe, konto, it, verteilung) }) {
                val schluessel = synchronized(zustand) { geraet.senderschluessel(verteilung) }
                geraete = senden(konto, Inhalt.Senderschluessel(Nachrichtenkennung.neu(), uhr(), gruppe, schluessel), ausserSich = false)
                vorgang { v -> geraete.forEach { v.schreiben("$VERTEILT$gruppe/$konto/$it", uuidBytes(verteilung)) } }
            }
            val umschlaege = try {
                synchronized(zustand) { geraet.gruppeVerschluesseln(verteilung, geraete.map { Geraeteadresse(konto, it) }, inhalt, zertifikat, uhr()) }
            } catch (fehler: Protokollfehler) {
                if (fehler.art != Fehlerart.KEINE_SITZUNG) throw fehler
                senderschluesselVergessen(konto)
                return@repeat
            }
            val ausweis = zustellausweis(konto) ?: run {
                senden(konto, inhalt, ausserSich = false)
                return
            }
            val antwort = try {
                postamt.senden(konto, umschlaege, dringend(inhalt, ausserSich = false), ausweis)
            } catch (fehler: Netzfehler) {
                if (fehler.art != Netzfehlerart.ANMELDEN) throw fehler
                senden(konto, inhalt, ausserSich = false)
                return
            }
            when (antwort) {
                is Sendeantwort.Angenommen -> return
                is Sendeantwort.Abweichung -> {
                    synchronized(zustand) { antwort.ueberzaehlig.forEach { geraet.sitzungVerwerfen(Geraeteadresse(konto, it)) } }
                    senderschluesselVergessen(konto)
                }
                is Sendeantwort.Veraltet -> {
                    synchronized(zustand) { antwort.geraete.forEach { geraet.sitzungVerwerfen(Geraeteadresse(konto, it)) } }
                    senderschluesselVergessen(konto)
                }
            }
        }
        throw Netzfehler(Netzfehlerart.SERVER)
    }

    /** Die eigene Verteilung (Kennung des Sender Keys) für die Gruppe, neu nach jedem Wechsel der Mitglieder. */
    private fun verteilung(gruppe: String): java.util.UUID = vorgang { v ->
        // Ein beschädigter eigener Sender Key ließe jede Nachricht scheitern: neue Verteilung, dann bekommt ihn jeder neu.
        v.lesen(VERTEILUNG + gruppe)?.let { uuidAus(it) }?.takeUnless { geraet.senderschluesselBeschaedigt(it) }
            ?: java.util.UUID.randomUUID().also { v.schreiben(VERTEILUNG + gruppe, uuidBytes(it)) }
    }

    /** Hat dieses Gerät den aktuellen Sender Key? Ohne Sitzung (neu eingerichtet, Schlüsselwechsel) nie. */
    private fun hatSenderschluessel(gruppe: String, konto: String, geraetNr: Int, verteilung: java.util.UUID): Boolean =
        synchronized(zustand) { ablage.lesen("$VERTEILT$gruppe/$konto/$geraetNr") }?.contentEquals(uuidBytes(verteilung)) == true

    /** Alle Geräte von [konto] bekommen die eigenen Sender Keys beim nächsten Senden neu, in jeder Gruppe. */
    private fun senderschluesselVergessen(konto: String) = vorgang { v -> senderschluesselVergessen(v, konto) }

    private fun senderschluesselVergessen(v: Ablage, konto: String) {
        for (s in v.schluessel(VERTEILT)) if (s.split('/').getOrNull(2) == konto) v.loeschen(s)
    }

    /**
     * Nur was beim Empfänger eine Benachrichtigung zeigt, weckt mit hoher Priorität: Text und Anhang an andere.
     * Bestätigungen, Vorstellungen und Kopien an eigene Geräte kommen mit normaler Priorität (wie `urgent` bei
     * Signal). Sonst stuft Android die App bei Google-Push zurück, und echte Nachrichten kämen verspätet. Von den
     * Anrufsignalen (seit M9a) weckt nur das Angebot, denn es zeigt den Anruf. Während eines Anrufs halten beide Apps
     * den Websocket offen (M9b), so kommt der Rest auch ohne Push sofort an, wie bei Signal.
     */
    private fun dringend(inhalt: Inhalt, ausserSich: Boolean): Boolean =
        !ausserSich && (inhalt is Inhalt.Text || inhalt is Inhalt.Anhang || inhalt is Inhalt.Abstimmung ||
            inhalt is Inhalt.Kontaktfrage || inhalt is Inhalt.Kontaktkarte || inhalt is Inhalt.Gruppeneinladung || (inhalt is Inhalt.Anruf && inhalt.signal.art == Anrufart.ANGEBOT))

    /** Je Gerät einzeln: Fehlt die Sitzung, holt er ein Bündel (außerhalb der Sperre) und versucht es noch einmal. */
    private fun verschluesseln(ziel: Geraeteadresse, inhalt: Inhalt, versiegeln: Absenderzertifikat?): Umschlag {
        var gefragt = false
        try {
            return synchronized(zustand) { geraet.verschluesseln(listOf(ziel), inhalt, { gefragt = true; null }, uhr(), versiegeln).single() }
        } catch (fehler: Protokollfehler) {
            if (!gefragt || fehler.art != Fehlerart.KEINE_SITZUNG) throw fehler
        }
        val buendel = postamt.buendel(ziel) ?: throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
        return synchronized(zustand) { geraet.verschluesseln(listOf(ziel), inhalt, { buendel }, uhr(), versiegeln).single() }
    }

    // --- Sealed Sender --------------------------------------------------------------------------------------

    /**
     * Das eigene Absenderzertifikat, erneuert, wenn es vor mehr als [ZERTIFIKAT_ERNEUERN_MS] geholt wurde. `null`,
     * wenn der Server keins ausstellt, dann geht die Nachricht offen hinaus. Ist der Server nicht erreichbar,
     * wirft es wie jedes Senden.
     *
     * Die eigene Uhr kann falsch gehen. Deshalb entscheidet zuerst, wie lange das Holen her ist, nicht allein der Ablauf
     * ([Absenderzertifikat.gueltigBis], Uhr des Servers): Geht sie nach, hielte es sonst ein abgelaufenes für gültig, und die
     * Empfänger lehnten es still ab. Ist es nach der eigenen Uhr fast abgelaufen, holt es trotzdem ein neues, denn eine
     * vorgehende Uhr kann inzwischen richtig gestellt sein. Geht sie dauerhaft vor, fragt es dann vor jedem Senden, das neue
     * Zertifikat gilt aber (sonst ginge die Nachricht offen hinaus). Nicht zu erkennen ist nur eine Uhr, die nach dem Holen
     * um etwa die vergangene Zeit zurückspringt.
     */
    private fun absenderzertifikat(): Absenderzertifikat? {
        val gemerkt = synchronized(zustand) { ablage.lesen(ZERTIFIKAT) }?.let { runCatching { Absenderzertifikat.lesen(it) }.getOrNull() }
        val geholt = zeitpunkt(ZERTIFIKAT_GEHOLT)
        val jetzt = uhr()
        if (gemerkt != null && geholt != null && jetzt - geholt in 0 until ZERTIFIKAT_ERNEUERN_MS && gemerkt.gueltigBis - jetzt > ZERTIFIKAT_ERNEUERN_MS) return gemerkt
        return try {
            zertifikatHolen()
        } catch (fehler: Netzfehler) {
            when (fehler.art) {
                Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER, Netzfehlerart.ANMELDEN -> throw fehler
                else -> null
            }
        }
    }

    /** Holt Zertifikat und Wurzel vom eigenen Server. Neue Wurzeln kommen zu den bekannten dazu. */
    private fun zertifikatHolen(): Absenderzertifikat? {
        val antwort = postamt.zertifikat() ?: return null
        val zertifikat = try {
            // Nur die Unterschriften. Der Server hat es eben ausgestellt, ob die eigene Uhr stimmt, ist egal.
            Absenderzertifikat.lesen(antwort.zertifikat).also { pruefer(listOf(antwort.wurzel)).validate(it.zertifikat, it.gueltigBis) }
        } catch (_: Exception) {
            return null
        }
        if (zertifikat.konto != adresse.konto || zertifikat.geraet != adresse.geraet) return null
        vorgang { v ->
            v.schreiben(ZERTIFIKAT, zertifikat.bytes)
            v.schreiben(ZERTIFIKAT_GEHOLT, Schreiber().lang(uhr()).fertig())
            val bekannt = wurzeln(v)
            if (bekannt.none { it.contentEquals(antwort.wurzel) }) {
                val neu = (bekannt + listOf(antwort.wurzel)).takeLast(WURZELN_MAX)
                v.schreiben(WURZELN, Schreiber().zahl(neu.size).also { s -> neu.forEach { s.folge(it) } }.fertig())
            }
        }
        return zertifikat
    }

    /** Wurzeln, die der eigene Server genannt hat (öffentliche Schlüssel, gegen sie prüft libsignal). */
    private fun wurzeln(a: Ablage = ablage): List<ByteArray> = runCatching {
        val leser = Leser(a.lesen(WURZELN) ?: return emptyList())
        List(leser.zahl().coerceIn(0, WURZELN_MAX)) { leser.folge(64) }
    }.getOrDefault(emptyList())

    /**
     * Kopie für die eigenen Geräte. Sie nennt das Gespräch, bei Gruppen die Gruppe. Stand und Austritt einer Gruppe
     * gehen unverändert, die eigenen Geräte erkennen sie am eigenen Konto als Absender.
     */
    private fun kopie(inhalt: Inhalt, konto: String): Inhalt {
        val gespraech = inhalt.gruppe ?: konto
        return when (inhalt) {
            is Inhalt.Text -> Inhalt.Text(inhalt.kennung, inhalt.zeit, inhalt.text, gespraech, inhalt.gruppe)
            is Inhalt.Anhang -> Inhalt.Anhang(inhalt.kennung, inhalt.zeit, inhalt.verweis, inhalt.text, gespraech, inhalt.gruppe)
            is Inhalt.Antwort -> Inhalt.Antwort(inhalt.kennung, inhalt.zeit, inhalt.nachricht, inhalt.zitat, gespraech, inhalt.gruppe)
            is Inhalt.Vorschau -> Inhalt.Vorschau(inhalt.kennung, inhalt.zeit, inhalt.nachricht, inhalt.vorschau, gespraech, inhalt.gruppe)
            is Inhalt.Bestaetigung -> Inhalt.Bestaetigung(inhalt.kennung, inhalt.zeit, inhalt.art, inhalt.nachrichten, gespraech, inhalt.gruppe)
            is Inhalt.Bearbeitung -> Inhalt.Bearbeitung(inhalt.kennung, inhalt.zeit, inhalt.ziel, inhalt.text, gespraech, inhalt.gruppe)
            is Inhalt.Reaktion -> Inhalt.Reaktion(inhalt.kennung, inhalt.zeit, inhalt.ziel, inhalt.emoji, gespraech, inhalt.gruppe)
            is Inhalt.Loeschung -> Inhalt.Loeschung(inhalt.kennung, inhalt.zeit, inhalt.ziel, gespraech, inhalt.gruppe)
            is Inhalt.Abstimmung -> Inhalt.Abstimmung(inhalt.kennung, inhalt.zeit, inhalt.frage, inhalt.antworten, inhalt.mehrere, gespraech, inhalt.gruppe)
            is Inhalt.Stimme -> Inhalt.Stimme(inhalt.kennung, inhalt.zeit, inhalt.ziel, inhalt.auswahl, gespraech, inhalt.gruppe)
            is Inhalt.AbstimmungBeenden -> Inhalt.AbstimmungBeenden(inhalt.kennung, inhalt.zeit, inhalt.ziel, gespraech, inhalt.gruppe)
            is Inhalt.Kontaktfrage -> Inhalt.Kontaktfrage(inhalt.kennung, inhalt.zeit, inhalt.an, gespraech)
            is Inhalt.Kontaktkarte -> Inhalt.Kontaktkarte(inhalt.kennung, inhalt.zeit, inhalt.code, gespraech)
            is Inhalt.Kontaktfreigabe -> Inhalt.Kontaktfreigabe(inhalt.kennung, inhalt.zeit, inhalt.ziel, inhalt.code, gespraech)
            is Inhalt.Gruppeneinladung -> Inhalt.Gruppeneinladung(inhalt.kennung, inhalt.zeit, inhalt.ziel, inhalt.name, inhalt.mitglieder, gespraech)
            is Inhalt.Einladungsantwort -> Inhalt.Einladungsantwort(inhalt.kennung, inhalt.zeit, inhalt.ziel, inhalt.ja, gespraech)
            is Inhalt.AbstimmungErsetzt -> Inhalt.AbstimmungErsetzt(inhalt.kennung, inhalt.zeit, inhalt.neu, inhalt.alt, gespraech, inhalt.gruppe)
            is Inhalt.Zustellstand -> Inhalt.Zustellstand(inhalt.kennung, inhalt.zeit, inhalt.nachricht, inhalt.mitglieder, inhalt.gruppe!!, gespraech)
            is Inhalt.Gruppenstand, is Inhalt.Austritt -> inhalt
            is Inhalt.Vorstellung, is Inhalt.Senderschluessel, is Inhalt.SchluesselAnfordern, is Inhalt.Anruf, is Inhalt.Unbekannt, is Inhalt.Verlaufsuebergabe,
            is Inhalt.Kontoname, is Inhalt.KontonameAnfordern, is Inhalt.Kontaktweitergabe, is Inhalt.Geraeteloeschung ->
                throw IllegalArgumentException("Geht nicht an eigene Geräte")
        }
    }

    /** Die anderen Geräte des eigenen Kontos, gemerkt für eine Stunde (sonst kostete jede Nachricht eine Anfrage mehr). */
    private fun eigeneGeraete(): List<Int> {
        // Solange ein neuer PC auf den Verlauf wartet, immer frisch: Er erscheint beim Server erst mit seinen Prekeys, eine
        // kurz davor gemerkte leere Liste nähme ihm sonst eine Stunde lang jede Kopie.
        val gemerkt = synchronized(zustand) { if (ablage.lesen(UEBERGABE_OFFEN) == null) ablage.lesen(EIGENE) else null }?.let { Leser(it) }
        if (gemerkt != null) {
            val zeit = gemerkt.lang()
            if (uhr() - zeit in 0 until EIGENE_MS) return List(gemerkt.zahl()) { gemerkt.zahl() }
        }
        val liste = postamt.geraete(adresse.konto).filter { it != adresse.geraet }
        val schreiber = Schreiber().lang(uhr()).zahl(liste.size)
        liste.forEach { schreiber.zahl(it) }
        vorgang { it.schreiben(EIGENE, schreiber.fertig()) }
        return liste
    }

    private fun eigeneVergessen() = vorgang { it.loeschen(EIGENE) }

    // --- Prekeys --------------------------------------------------------------------------------------------

    /**
     * Erzeugt neue Prekeys, wenn nötig, und lädt alle hoch, die noch nicht beim Server sind. Danach fragt er
     * höchstens einmal in der Stunde, ob der Server aus einer Sicherung zurückgespielt wurde ([serverstandPruefen]).
     */
    fun prekeysHochladen() {
        synchronized(zustand) {
            geraet.prekeysPflegen(uhr()) { paket, v -> prekeysVormerken(v, paket) }
        }
        while (true) {
            val (schluessel, paket) = synchronized(zustand) {
                val s = ablage.schluessel(PREKEYS).firstOrNull()
                s?.let { it to ablage.lesen(it)?.let { b -> Prekeypaket.lesen(b) } }
            } ?: break
            if (paket != null) postamt.prekeysHochladen(paket)
            vorgang { it.loeschen(schluessel) }
        }
        serverstandPruefen()
        try {
            zugangsschluesselMelden()
        } catch (_: Netzfehler) {
            // Nie auf Kosten des Zustellens: Beim nächsten Anstoß geht es wieder. Ein Server vor M8a kennt den Weg
            // nicht, dort gilt weiter der Identitätsschlüssel.
        }
    }

    @Volatile private var standGeprueft: Long? = null

    /**
     * Wurde der Server aus einer Sicherung zurückgespielt (seit M7c), meldet er einen neuen Stand und hat alle
     * einmaligen Prekeys verworfen. Dann lädt dieses Gerät alle seine Prekeys neu hoch ([Geraet.allePrekeys]).
     * Gefragt wird höchstens einmal in der Stunde.
     */
    private fun serverstandPruefen() {
        val jetzt = uhr()
        val zuletzt = standGeprueft
        if (zuletzt != null && jetzt - zuletzt in 0 until STAND_PRUEFEN_MS) return
        val vorrat = postamt.vorrat()
        val stand = vorrat.stand
        val bisher = ablage.lesen(SERVERSTAND)?.decodeToString()
        if (bisher != null && bisher != stand) {
            postamt.prekeysHochladen(synchronized(zustand) { geraet.allePrekeys() })
        }
        if (bisher != stand) vorgang { it.schreiben(SERVERSTAND, stand.encodeToByteArray()) }
        nachsenden(vorrat.wechsel)
        standGeprueft = jetzt
    }

    // --- Empfangen ------------------------------------------------------------------------------------------

    /** Holt alles aus dem Postfach ab, legt es ab und quittiert. */
    fun abholen() {
        var wechsel: String?
        do {
            val postfach = postamt.abholen()
            wechsel = postfach.wechsel
            for (n in postfach.nachrichten) {
                verarbeiten(n)
                postamt.quittieren(n.kennung)
            }
        } while (postfach.mehr && postfach.nachrichten.isNotEmpty())
        // Erst jetzt: Bestätigungen aus dem Postfach sparen das Nachsenden.
        nachsenden(wechsel)
        aufraeumen()
        verbindungMerken()
        anstossen()
    }

    // --- Neuigkeiten (Paket „Neuigkeiten“) ------------------------------------------------------------------

    /**
     * Die Patchnotes der Projekte vom eigenen Server, neueste zuerst. Öffentlicher Text, kein Nachrichteninhalt
     * (Ausnahme zu Regel 2). Die App ruft das nur, wenn der Nutzer „Neuigkeiten“ eingeschaltet hat.
     */
    fun neuigkeiten(limit: Int = NEUIGKEITEN_LIMIT): Neuigkeiten {
        val feed = postamt.feed(limit.coerceIn(1, 100))
        return Neuigkeiten(
            feed.eintraege.map { Feedeintrag(it.nummer, it.projekt, it.version, it.titel, it.zeit, it.neu, it.besser, it.behoben) },
            feed.projekte,
        )
    }

    // --- Mitmachen: Anfragen freigeben (Paket „Mitmachen“, nur das Handy, das einladen darf) -----------------

    /**
     * Legt den öffentlichen Schlüssel für Anfragen beim Server ab (beim ersten Mal neu erzeugt, liegt nur in der
     * verschlüsselten Ablage und geht nicht in die Sicherung). Die App ruft das bei jedem Start, wenn sie einladen
     * darf. Ein anderes Konto bekommt [Netzfehlerart.ABGELEHNT].
     */
    fun anfrageschluesselAblegen() {
        postamt.anfrageschluesselAblegen(Mitmachen.oeffentlich(anfragepaar()))
        // Seit 0.47: Das Mitmach-Wort gleich mit. Was dieses Handy weiß, gilt: Hat der Server es vergessen
        // (zurückgespielte Datenbank), bekommt er es wieder. Kennt das Handy keins (neu eingerichtet, das Wort ist
        // nicht in der Sicherung), lässt es das des Servers in Ruhe, statt es ungefragt wegzunehmen (seit 0.49).
        mitmachWort()?.let { postamt.mitmachwortSetzen(Mitmachen.wortPruefwert(it)) }
    }

    /**
     * Das Mitmach-Wort (seit 0.47): Ist eins gesetzt, lehnt [anfragen] jede Anfrage mit anderem oder ohne Wort ab
     * (nur noch als „abgelehnt“ im Verlauf, nicht in der Liste der offenen). Liegt nur in der verschlüsselten Ablage dieses Handys, nicht in der Sicherung.
     */
    fun mitmachWort(): String? = ablage.lesen(MITMACHWORT)?.decodeToString()

    /** Setzt das Mitmach-Wort, leer oder `null` nimmt es weg (dann kommt jede Anfrage durch wie bis 0.46). */
    fun mitmachWortSetzen(wort: String?) {
        val text = wort?.trim()?.split(Regex("\\s+"))?.joinToString(" ").orEmpty()
        require(text.encodeToByteArray().size <= Mitmachen.MAX_WORT) { "Wort zu lang" }
        // Erst der Server, dann die Ablage: Ohne Netz bleibt alles, wie es war.
        postamt.mitmachwortSetzen(text.takeIf { it.isNotEmpty() }?.let(Mitmachen::wortPruefwert))
        if (text.isEmpty()) ablage.loeschen(MITMACHWORT) else ablage.schreiben(MITMACHWORT, text.encodeToByteArray())
    }

    /**
     * Offene Anfragen zum Mitmachen. Was sich nicht öffnen lässt (älterer Schlüssel), fehlt in der Liste. Passt das
     * Wort nicht zum [mitmachWort], lehnt das Handy die Anfrage beim Server ab, ohne sie zu zeigen oder zu merken.
     */
    fun anfragen(): List<Mitmachanfrage> {
        val paar = ablage.lesen(ANFRAGEPAAR) ?: return emptyList()
        val wort = mitmachWort()?.let(Mitmachen::wortNormal)
        val liste = postamt.anfragen().mapNotNull { eintrag ->
            val inhalt = try {
                Mitmachen.anfrageLesen(Mitmachen.oeffnen(paar, eintrag.anfrage, Mitmachen.INFO_ANFRAGE))
            } catch (_: Protokollfehler) {
                return@mapNotNull null
            }
            if (wort != null && Mitmachen.wortNormal(inhalt.wort) != wort) {
                // Erst in den Verlauf (je Nummer nur ein Eintrag, also gefahrlos wiederholbar), dann beim Server
                // ablehnen: So bleibt keine Anfrage spurlos, auch wenn die App dazwischen endet.
                val abgelehnt = Mitmachanfrage(eintrag.nummer, inhalt.name.trim(), inhalt.email.trim(), eintrag.angelegt, inhalt.antwortschluessel)
                vorgang { Anfrageverlauf(it).abgelehnt(abgelehnt, uhr()) }
                try {
                    postamt.anfrageAblehnen(eintrag.nummer)
                } catch (_: Netzfehler) {
                    // Schon weg ist recht, sonst beim nächsten Laden noch einmal. Die übrigen kommen trotzdem.
                }
                return@mapNotNull null
            }
            Mitmachanfrage(eintrag.nummer, inhalt.name.trim(), inhalt.email.trim(), eintrag.angelegt, inhalt.antwortschluessel)
        }
        // Seit dem Paket „Anfragen-Übersicht“: Neue kommen in den Verlauf, Verschwundene bekommen ihren Stand.
        vorgang { Anfrageverlauf(it).abgleichen(liste, uhr()) }
        return liste
    }

    /**
     * Verlauf aller Anfragen, die dieses Handy gesehen hat, neueste zuerst (Paket „Anfragen-Übersicht“). Nur auf
     * dem Handy, das einladen darf, und nur aus der eigenen Ablage, ohne Netz.
     */
    fun anfrageverlauf(): List<Anfrageeintrag> = vorgang { Anfrageverlauf(it).liste(uhr()) }

    /**
     * Gibt [anfrage] frei: legt eine Einladung an wie [einladen] und [einladungAlsLink] (der Schlüssel gilt beim
     * neuen Handy nur ungeprüft) und schickt sie verschlüsselt zurück. Sobald das neue Handy sie abholt, richtet es
     * sich ein und stellt sich vor wie nach einem Einladungslink.
     */
    fun freigeben(anfrage: Mitmachanfrage, name: String = anfrage.name) {
        val code = einladen(name.trim().ifEmpty { "Neu" })
        einladungAlsLink(code)
        val antwort = Mitmachen.versiegeln(anfrage.antwortschluessel, Mitmachen.antwortBytes(code.zuText()), Mitmachen.INFO_ANTWORT)
        // Den Beleg vorher merken: Geht nur die Antwort des Servers verloren, findet die Vorstellung ihn trotzdem.
        vorgang { Anfrageverlauf(it).belegMerken(anfrage, code.beleg) }
        postamt.anfrageBeantworten(anfrage.nummer, antwort)
        vorgang { Anfrageverlauf(it).freigegeben(anfrage, code.beleg, uhr()) }
    }

    /** Lehnt [anfrage] ab. Schon weg (abgelaufen, anderes Gerät war schneller) gilt auch als abgelehnt. */
    fun ablehnen(anfrage: Mitmachanfrage) {
        try {
            postamt.anfrageAblehnen(anfrage.nummer)
        } catch (fehler: Netzfehler) {
            if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
        }
        vorgang { Anfrageverlauf(it).abgelehnt(anfrage, uhr()) }
    }

    /**
     * Daten eines Pushs von FCM (docs/SERVER.md): Kurze Nachrichten stehen ganz darin und werden gleich
     * entschlüsselt und quittiert, sonst holt er das Postfach ab. Auch danach holt er ab, was noch liegt: Ging ein
     * früherer Push verloren, ließe sich die Nachricht dazu nach ein paar Runden nicht mehr entschlüsseln. Klappt das
     * nicht, wirft er, und die App holt später nach.
     */
    fun push(daten: Map<String, String>) {
        val kennung = daten["k"]?.toLongOrNull() ?: return abholen()
        val chiffre = daten["d"]
        if (chiffre == null) {
            abholen()
            return
        }
        val art = daten["t"]?.toIntOrNull() ?: return abholen()
        // Versiegelt (Sealed Sender) steht kein Absender darin, sonst muss er dabei sein.
        val versiegelt = art == Umschlagart.VERSIEGELT.zahl
        val n = try {
            NetzNachricht(
                kennung,
                if (versiegelt) null else daten["a"] ?: return abholen(),
                if (versiegelt) null else daten["g"]?.toIntOrNull() ?: return abholen(),
                art,
                java.util.Base64.getDecoder().decode(chiffre),
                daten["z"]?.toLongOrNull() ?: return abholen(),
            )
        } catch (_: IllegalArgumentException) {
            return abholen()
        }
        verarbeiten(n)
        // Was ein eingebetteter Inhalt auslöst (Bestätigung, neue Schlüssel), geht auch ohne das Abholen hinaus.
        anstossen()
        postamt.quittieren(n.kennung)
        abholen()
    }

    /** Legt eine Nachricht des Servers ab. Danach darf sie quittiert werden, was auch passiert. */
    internal fun verarbeiten(n: NetzNachricht) {
        // Die Anrufe gleich in derselben Sperre mitnehmen: Push, Verbindung und Hintergrund legen auch gleichzeitig ab.
        var anrufe = emptyList<Pair<Geraeteadresse, Inhalt.Anruf>>()
        fun ablegen(letzterVersuch: Boolean) = synchronized(zustand) {
            anrufeAngekommen.clear()
            verarbeitenGesperrt(n, letzterVersuch).also { anrufe = anrufeAngekommen.toList() }
        }
        var neu = ablegen(letzterVersuch = false)
        if (neu == null) {
            // Versiegelt, aber das Zertifikat passt zu keiner bekannten Wurzel: Wurzel beim eigenen Server
            // nachfragen (außerhalb der Sperre) und noch einmal. Ohne Netz wirft es, dann bleibt die Nachricht
            // unquittiert beim Server.
            zertifikatHolen()
            neu = ablegen(letzterVersuch = true)
        }
        if (neu == true) melden()
        anrufeMelden(anrufe)
    }

    /** `null`: versiegelt mit unbekannter Wurzel, erst nachfragen ([letzterVersuch] noch nicht gesetzt). */
    private fun verarbeitenGesperrt(n: NetzNachricht, letzterVersuch: Boolean): Boolean? {
        val gesehen = GESEHEN + n.kennung.toString(16).padStart(16, '0')
        if (ablage.lesen(gesehen) != null) return false
        val jetzt = uhr()
        val merken = Schreiber().lang(jetzt).fertig()
        val art = runCatching { Umschlagart.von(n.art) }.getOrNull()
        val ohneAbsender = n.absender == null && n.absenderGeraet == null
        val genannt = if (n.absender != null && n.absenderGeraet != null) {
            runCatching { Geraeteadresse(n.absender, n.absenderGeraet) }.getOrNull()
        } else {
            null
        }
        val passt = when (art) {
            null -> false
            Umschlagart.VERSIEGELT -> ohneAbsender
            else -> genannt != null && genannt != adresse
        }
        if (!passt) {
            // Kann vom eigenen Server nicht kommen. Nur merken, damit es nicht hängen bleibt.
            vorgang { it.schreiben(gesehen, merken) }
            return false
        }
        if (genannt?.konto == adresse.konto) eigeneVergessen()
        try {
            var von: Geraeteadresse? = null
            geraet.entschluesseln(Eingang(genannt, art!!, n.daten), wurzeln(), jetzt, n.eingang) { absender, inhalt, v ->
                ablegen(Verlauf(v), v, absender, inhalt, jetzt, n.eingang)
                v.schreiben(gesehen, merken)
                von = absender
            }
            // Kam damit ein Sender Key, lassen sich Gruppennachrichten dieses Geräts lesen, die vor ihm ankamen.
            von?.let { zurueckgelegteOeffnen(it) }
            if (art == Umschlagart.ERSTNACHRICHT || art == Umschlagart.VERSIEGELT) anstossen()
            return true
        } catch (fehler: Protokollfehler) {
            if (fehler.art == Fehlerart.ZERTIFIKAT && !letzterVersuch) return null
            // Bei versiegelten Nachrichten ist der Absender nur bekannt, wenn das Zertifikat stimmte. Sonst
            // lässt sie sich keinem Gespräch zuordnen und wird nur quittiert.
            val absender = genannt ?: fehler.absender
            if (fehler.art == Fehlerart.KEINE_SITZUNG && art == Umschlagart.VERSIEGELT && absender != null) {
                // Seit M8b: meist eine Gruppennachricht, deren Sender Key noch nicht da ist (Pushs kommen nicht
                // immer der Reihe nach). Sie wartet verschlüsselt, bis er kommt ([zurueckgelegteOeffnen]), höchstens
                // [ZURUECK_MS], dann erscheint sie als unlesbar. Der Absender verteilt seine Sender Keys neu.
                zuruecklegen(n, absender, gesehen, merken, jetzt)
                return false
            }
            // Eine beschädigte Sitzung ist schon weg, da geht es immer nur mit einer neuen weiter. Sonst mit Bremse.
            val erneuern = absender != null &&
                (fehler.art == Fehlerart.SITZUNG_BESCHAEDIGT || (fehler.art in SITZUNGSFEHLER && erneuernErlaubt(absender, jetzt)))
            vorgang { v ->
                v.schreiben(gesehen, merken)
                if (fehler.art != Fehlerart.DOPPELT && absender != null && absender.konto != adresse.konto) unlesbar(v, absender.konto, jetzt)
                // Der Absender weiß nichts davon und schriebe weiter in die alte Sitzung. Diese Nachricht baut sie bei
                // beiden neu auf, ohne dass jemand etwas tun muss.
                if (erneuern) {
                    Geraet.sitzungAblegen(v, absender)
                    v.schreiben("$ERNEUERT${absender.konto}/${absender.geraet}", Schreiber().lang(jetzt).fertig())
                    schluesselAnfordern(v, absender.konto, jetzt)
                }
            }
            if (erneuern) anstossen()
            return fehler.art != Fehlerart.DOPPELT
        }
    }

    /**
     * Eine versiegelte Nachricht, deren Inneres noch nicht zu lesen ist (Sender Key fehlt), wartet verschlüsselt in
     * der Ablage (`zurueck/<konto>/<gerät>/<kennung>`). Sie ist damit beim Handy und darf quittiert werden.
     */
    private fun zuruecklegen(n: NetzNachricht, absender: Geraeteadresse, gesehen: String, merken: ByteArray, jetzt: Long) {
        val kennung = n.kennung.toString(16).padStart(16, '0')
        val praefix = "$ZURUECK${absender.konto}/${absender.geraet}/"
        // Genau dieselben Bytes warten schon (der Absender hat die Anfrage wiederholt): Eine genügt, sonst erschiene die
        // zweite später als „unlesbar“, obwohl die erste zu lesen war.
        val schonDa = ablage.schluessel(praefix).any { s ->
            ablage.lesen(s)?.let { runCatching { Leser(it).run { lang(); lang(); folge(Int.MAX_VALUE) } }.getOrNull() }?.contentEquals(n.daten) == true
        }
        vorgang { v ->
            v.schreiben(gesehen, merken)
            if (!schonDa) v.schreiben("$praefix$kennung", Schreiber().lang(jetzt).lang(n.eingang).folge(n.daten).fertig())
            val zuletzt = v.lesen(ANGEFORDERT + absender.konto)?.let { Leser(it).lang() }
            if (zuletzt == null || jetzt - zuletzt !in 0 until ANFORDERN_MS) schluesselAnfordern(v, absender.konto, jetzt)
        }
    }

    /** Je Gerät höchstens einmal in [ANFORDERN_MS]: Was noch in der alten Sitzung unterwegs war, soll nicht gleich die neue ersetzen. */
    private fun erneuernErlaubt(von: Geraeteadresse, jetzt: Long): Boolean {
        val zuletzt = ablage.lesen("$ERNEUERT${von.konto}/${von.geraet}")?.let { Leser(it).lang() }
        return zuletzt == null || jetzt - zuletzt !in 0 until ANFORDERN_MS
    }

    private fun schluesselAnfordern(v: Ablage, konto: String, jetzt: Long) {
        v.schreiben(ANGEFORDERT + konto, Schreiber().lang(jetzt).fertig())
        auftrag(v, konto, Inhalt.SchluesselAnfordern(Nachrichtenkennung.neu(), jetzt), kopie = false)
    }

    /** Versucht zurückgelegte Nachrichten von [absender] noch einmal. Fehlt der Sender Key weiter, warten sie weiter. */
    private fun zurueckgelegteOeffnen(absender: Geraeteadresse) {
        for (schluessel in ablage.schluessel("$ZURUECK${absender.konto}/${absender.geraet}/")) {
            val l = Leser(ablage.lesen(schluessel) ?: continue)
            val angekommen = l.lang()
            val eingang = l.lang()
            val daten = l.folge(Int.MAX_VALUE)
            try {
                geraet.entschluesseln(Eingang(null, Umschlagart.VERSIEGELT, daten), wurzeln(), uhr(), eingang) { von, inhalt, v ->
                    ablegen(Verlauf(v), v, von, inhalt, angekommen, eingang)
                    v.loeschen(schluessel)
                }
            } catch (fehler: Protokollfehler) {
                if (fehler.art == Fehlerart.KEINE_SITZUNG) continue
                // Auch [Fehlerart.DOPPELT]: Gelesen wurde sie nie. So nennt libsignal es, wenn der neu geschickte
                // Sender Key schon weiter ist als diese Nachricht. Sie ist verloren, das soll zu sehen sein.
                vorgang { v ->
                    v.loeschen(schluessel)
                    unlesbar(v, absender.konto, angekommen)
                }
            }
        }
    }

    private fun unlesbar(v: Ablage, konto: String, zeit: Long) {
        vermerken(Protokollereignis.UNLESBAR)
        Verlauf(v).anlegen(konto, Nachrichtenkennung.neu(), Richtung.EIN, Nachrichtenart.UNLESBAR, null, zeit, zeit, Zustand.NEU)
    }

    /** Was ein entschlüsselter Inhalt im Verlauf bewirkt, im Vorgang der Entschlüsselung. */
    private fun ablegen(verlauf: Verlauf, v: Ablage, absender: Geraeteadresse, inhalt: Inhalt, jetzt: Long, eingang: Long = jetzt) {
        val vonSelbst = absender.konto == adresse.konto
        val gespraech = inhalt.kopieFuer
        // Von einer neueren Fassung (Paket „Verträglichkeit“): Steuerung bleibt still, was sich beim Absender als
        // Nachricht zeigt, erscheint hier als „Bitte Rohrpost aktualisieren“ wie ein Text (auch als eigene Kopie).
        if (inhalt is Inhalt.Unbekannt && !inhalt.sichtbar) return
        if (inhalt.gruppe != null && gruppeAblegen(verlauf, v, absender, inhalt, jetzt)) return
        when (inhalt) {
            is Inhalt.Anruf -> {
                // Nur von Kontakten (Gespräch zu zweit), nicht von eigenen Geräten, nur fürs eigene Gerät oder alle,
                // und nur frisch: Ein Anruf von vor einer Minute klingelt nicht mehr. Die Zeit zählt ab dem Eingang
                // beim Server, nicht nach der Uhr des Absenders.
                val kontakt = !vonSelbst && verlauf.gibtEs(absender.konto) && verlauf.gruppe(absender.konto) == null
                val fuerMich = inhalt.signal.ziel == null || inhalt.signal.ziel == adresse.geraet
                if (kontakt && fuerMich && jetzt - eingang < ANRUF_MS) {
                    anrufeAngekommen += absender to Inhalt.Anruf(inhalt.kennung, eingang, inhalt.signal)
                }
            }
            is Inhalt.Gruppenstand, is Inhalt.Senderschluessel, is Inhalt.Austritt -> Unit
            // Nur ein PC nimmt einen Verlauf an, nur vom eigenen Handy. Geholt wird er später ([uebergabenHolen]).
            is Inhalt.Verlaufsuebergabe -> when {
                !vonSelbst || absender.geraet != HAUPTGERAET -> vermerken(Protokollereignis.UEBERGABE_ABGELEHNT, 1)
                v.lesen(PC_GERAET) == null -> vermerken(Protokollereignis.UEBERGABE_ABGELEHNT, 2)
                else -> {
                    v.schreiben(UEBERGABE + inhalt.kennung, inhalt.zuBytes())
                    vermerken(Protokollereignis.UEBERGABE_ANGEKOMMEN)
                }
            }
            // Nur am PC und nur vom eigenen Handy: Ein anderer PC kennt nur seinen Rechnernamen.
            is Inhalt.Kontoname -> if (vonSelbst && absender.geraet == HAUPTGERAET && istPc(v)) {
                v.schreiben(KONTONAME, Schreiber().text(inhalt.name).fertig())
                v.schreiben(PROFIL_EIGEN, inhalt.profil)
            }
            // Nur am Handy und nur von einem eigenen PC. Die Antwort geht über [kontonameAbgleichen] hinaus.
            is Inhalt.KontonameAnfordern -> if (vonSelbst && !istPc(v)) {
                v.loeschen(KONTONAME_GEMELDET)
                anstossen()
            }
            // Kommt nur über [loeschauftragHolen], als Nachricht gilt es nie.
            is Inhalt.Geraeteloeschung -> Unit
            is Inhalt.Kontaktweitergabe -> if (vonSelbst) weitergabeAnnehmen(verlauf, v, inhalt, jetzt)
            is Inhalt.Zustellstand -> if (vonSelbst && gespraech != null && gespraech == inhalt.gruppe) zustellstandAnnehmen(verlauf, v, gespraech, inhalt, jetzt)
            is Inhalt.SchluesselAnfordern -> {
                // Der andere hat die bisherige Sitzung vielleicht nicht mehr. Hat er darin noch nie geantwortet, behält
                // libsignal sie beim Senden je nach Zufall trotzdem, dann käme dort nichts mehr an. Also neu aufbauen.
                Geraet.sitzungAblegen(v, absender)
                if (!vonSelbst) senderschluesselVergessen(v, absender.konto)
            }
            is Inhalt.Text, is Inhalt.Anhang, is Inhalt.Abstimmung, is Inhalt.Unbekannt, is Inhalt.Kontaktfrage, is Inhalt.Kontaktkarte, is Inhalt.Gruppeneinladung -> {
                // Seit dem Paket „Kontakt teilen“: Fragen und Karten nur zu zweit, nie in einem Gruppenchat.
                if ((inhalt is Inhalt.Kontaktfrage || inhalt is Inhalt.Kontaktkarte || inhalt is Inhalt.Gruppeneinladung) && verlauf.gruppe(gespraech ?: absender.konto) != null) return
                if (gespraech != null) {
                    if (vonSelbst) {
                        // Notizen (Gespräch mit dem eigenen Konto) sind gleich „gelesen“.
                        val stand = if (gespraech == adresse.konto) Zustand.GELESEN else Zustand.GESENDET
                        zeigen(verlauf, gespraech, inhalt, Richtung.AUS, jetzt, stand)?.let {
                            anhangVormerken(verlauf, v, gespraech, inhalt)
                            // Haken je Mitglied wie auf dem Gerät, das sie schickte ([Verlauf.haken]).
                            verlauf.gruppe(gespraech)?.let { g -> verlauf.hakenAnlegen(gespraech, inhalt.kennung, empfaenger(g), Zustand.GESENDET) }
                            fruehereHakenNachholen(verlauf, v, gespraech, inhalt.kennung)
                        }
                        if (inhalt is Inhalt.Kontaktkarte) karteVomEigenenGeraet(verlauf, gespraech, inhalt)
                        if (inhalt is Inhalt.Gruppeneinladung) fruehereAntwortNachholen(verlauf, v, gespraech, inhalt.kennung, jetzt)
                    }
                } else if (!vonSelbst) {
                    zeigen(verlauf, absender.konto, inhalt, Richtung.EIN, jetzt, Zustand.NEU)
                        ?.let { anhangVormerken(verlauf, v, absender.konto, inhalt) }
                    // Auch für Doppeltes (erneut gesendet) bestätigen: Die erste Bestätigung kann verloren gegangen sein.
                    auftrag(v, absender.konto, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), jetzt, Bestaetigungsart.ANGEKOMMEN, listOf(inhalt.kennung)), kopie = false)
                }
            }
            is Inhalt.Bearbeitung -> {
                if (gespraech != null) {
                    if (vonSelbst) bearbeitungAnnehmen(verlauf, gespraech, inhalt, Richtung.AUS, null)
                } else if (!vonSelbst) {
                    bearbeitungAnnehmen(verlauf, absender.konto, inhalt, Richtung.EIN, null)
                }
            }
            is Inhalt.Reaktion -> {
                if (gespraech != null) {
                    if (vonSelbst && gespraech != adresse.konto) reaktionAnnehmen(verlauf, gespraech, inhalt, adresse.konto)
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    reaktionAnnehmen(verlauf, absender.konto, inhalt, absender.konto)
                }
            }
            is Inhalt.Stimme -> {
                if (gespraech != null) {
                    if (vonSelbst && gespraech != adresse.konto) verlauf.abstimmen(gespraech, inhalt.ziel, adresse.konto, inhalt.auswahl, inhalt.zeit)
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    verlauf.abstimmen(absender.konto, inhalt.ziel, absender.konto, inhalt.auswahl, inhalt.zeit)
                }
            }
            is Inhalt.Antwort -> {
                // Seit dem Paket „Antworten“: Zu zweit zitiert man nur sich selbst oder den anderen, sonst gilt es nicht.
                if (gespraech != null) {
                    if (vonSelbst && verlauf.gruppe(gespraech) == null) {
                        if (inhalt.zitat.von == gespraech || inhalt.zitat.von == adresse.konto) verlauf.zitatSetzen(gespraech, inhalt.nachricht, null, inhalt.zitat)
                    } else if (vonSelbst) {
                        verlauf.zitatSetzen(gespraech, inhalt.nachricht, null, inhalt.zitat)
                    }
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    if (inhalt.zitat.von == absender.konto || inhalt.zitat.von == adresse.konto) {
                        verlauf.zitatSetzen(absender.konto, inhalt.nachricht, absender.konto, inhalt.zitat)
                    }
                }
            }
            is Inhalt.Vorschau -> {
                // Seit dem Paket „Link-Vorschau“: Zu zweit nur vom Absender selbst für dessen Text (siehe vorschauLesen).
                if (gespraech != null) {
                    if (vonSelbst) verlauf.vorschauSetzen(gespraech, inhalt.nachricht, null, inhalt.vorschau)
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    verlauf.vorschauSetzen(absender.konto, inhalt.nachricht, absender.konto, inhalt.vorschau)
                }
            }
            is Inhalt.Kontaktfreigabe -> {
                if (gespraech != null) {
                    // Auf einem anderen eigenen Gerät beantwortet: hier auch.
                    if (vonSelbst && gespraech != adresse.konto) {
                        val n = verlauf.nachricht(gespraech, inhalt.ziel)
                        val k = n?.kontakt
                        val stufe = if (inhalt.ja) Kontaktstufe.JA else Kontaktstufe.NEIN
                        if (n != null && n.art == Nachrichtenart.KONTAKTFRAGE && n.richtung == Richtung.EIN && k != null && k.stufe == Kontaktstufe.OFFEN) {
                            verlauf.kontaktSetzen(gespraech, inhalt.ziel, Kontaktvermerk(stufe, k.bis, null, null))
                        } else if (n == null && verlauf.gibtEs(gespraech) && verlauf.gruppe(gespraech) == null) {
                            // Die Antwort kam vor der Frage (Pushs kommen nicht immer der Reihe nach): vormerken, die
                            // Frage übernimmt sie beim Anlegen.
                            verlauf.kontaktSetzen(gespraech, inhalt.ziel, Kontaktvermerk(stufe, 0, null, null))
                        }
                    }
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    kontaktfreigabeAnnehmen(verlauf, v, absender.konto, inhalt, jetzt, eingang)
                }
            }
            is Inhalt.Einladungsantwort -> {
                if (gespraech != null) {
                    // Auf einem anderen eigenen Gerät beantwortet: hier auch.
                    if (vonSelbst && gespraech != adresse.konto) {
                        val k = verlauf.nachricht(gespraech, inhalt.ziel)?.takeIf { it.art == Nachrichtenart.EINLADUNG && it.richtung == Richtung.EIN }?.kontakt
                        if (k != null && k.stufe == Kontaktstufe.OFFEN) {
                            verlauf.kontaktSetzen(gespraech, inhalt.ziel, Kontaktvermerk(if (inhalt.ja) Kontaktstufe.JA else Kontaktstufe.NEIN, k.bis, k.wen, null))
                        }
                    }
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    einladungsantwortAnnehmen(verlauf, v, absender.konto, inhalt, jetzt, eingang)
                }
            }
            is Inhalt.Loeschung -> {
                if (gespraech != null) {
                    if (vonSelbst) loeschungAnnehmen(verlauf, gespraech, inhalt, Richtung.AUS, null)
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    loeschungAnnehmen(verlauf, absender.konto, inhalt, Richtung.EIN, null)
                }
            }
            is Inhalt.AbstimmungBeenden -> {
                if (gespraech != null) {
                    if (vonSelbst && gespraech != adresse.konto) beendenAnnehmen(verlauf, gespraech, inhalt, Richtung.AUS, null)
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    beendenAnnehmen(verlauf, absender.konto, inhalt, Richtung.EIN, null)
                }
            }
            is Inhalt.AbstimmungErsetzt -> {
                // Seit dem Paket „Abstimmung bearbeiten“: Es gilt nur, wenn alte und neue vom selben Absender sind.
                if (gespraech != null) {
                    if (vonSelbst && gespraech != adresse.konto) verlauf.ersetzenMerken(gespraech, inhalt.alt, inhalt.neu, Richtung.AUS, null, inhalt.zeit)
                } else if (!vonSelbst && verlauf.gruppe(absender.konto) == null) {
                    verlauf.ersetzenMerken(absender.konto, inhalt.alt, inhalt.neu, Richtung.EIN, null, inhalt.zeit)
                }
            }
            is Inhalt.Bestaetigung -> {
                if (gespraech == null && !vonSelbst) {
                    // Nur für eigene Nachrichten: Der andere kann seine eigenen hier nicht als angehört ausgeben.
                    // Mit abgeschalteter Lesebestätigung zeigt dieses Handy nur „angekommen“ (wie Signal).
                    if (inhalt.art == Bestaetigungsart.ANGEKOMMEN || lesebestaetigungen()) {
                        inhalt.nachrichten.filter { verlauf.nachricht(absender.konto, it)?.richtung == Richtung.AUS }
                            .forEach { verlauf.zustandSetzen(absender.konto, it, zustandAus(inhalt.art)) }
                        if (verlauf.gibtEs(absender.konto) && verlauf.gruppe(absender.konto) == null) hakenVormerken(verlauf, v, absender.konto, absender.konto, inhalt, jetzt)
                    }
                } else if (gespraech != null && vonSelbst && inhalt.art != Bestaetigungsart.ANGEKOMMEN) {
                    // Auf einem anderen eigenen Gerät gelesen oder (seit dem Paket „Angehört“) angehört.
                    inhalt.nachrichten.forEach { verlauf.zustandSetzen(gespraech, it, zustandAus(inhalt.art)) }
                }
            }
            is Inhalt.Vorstellung -> {
                if (!vonSelbst) {
                    // Seit dem Paket „Schlüssel prüfen“: Der Beleg stand nur im QR-Code und kam in einer Sitzung mit
                    // diesem Handy an, also hat ihn das Handy geschickt, das den QR-Code gescannt hat. Sein Schlüssel
                    // (aus dieser Sitzung, auch ein gerade neuer nach einer Ersatzeinladung) gilt damit als geprüft.
                    val beleg = inhalt.einladung
                    // Seit M10c: Ging die Einladung als Link hinaus, gibt es nur den Namen, geprüft ist nichts.
                    val einladung = beleg?.let { verlauf.einladungEinloesen(it) }
                    // Seit dem Paket „Anfragen-Übersicht“: Kam die Einladung aus einer Anfrage, ist die Person jetzt dabei.
                    if (einladung != null) Anfrageverlauf(v).angekommen(beleg, jetzt)
                    val vergeben = einladung?.name
                    val ersatz = beleg != null && einladung == null && verlauf.ersatzEinloesen(beleg, absender.konto, jetzt)
                    if ((einladung != null && !einladung.perLink) || ersatz) {
                        val speicher = Schluesselspeicher(v)
                        val vorher = speicher.vertrauen(absender.konto)
                        speicher.vertrauenSetzen(absender.konto, Vertrauen.GEPRUEFT)
                        // Was in der Zwischenzeit am noch unbestätigten neuen Schlüssel scheiterte, geht jetzt hinaus.
                        if (vorher == Vertrauen.GEAENDERT) nochmalSenden(v, absender.konto)
                    }
                    val bisher = verlauf.geteilterName(absender.konto)
                    val name = vergeben?.takeIf { it.isNotEmpty() } ?: bisher.ifEmpty { inhalt.name }
                    verlauf.umbenennen(absender.konto, name)
                    inhalt.profil?.let { v.schreiben(PROFIL + absender.konto, it) }
                    // Seit M8a: zurück vorstellen, damit auch der andere den eigenen Profilschlüssel kennt.
                    // Ein PC, der den Namen des Kontos noch nicht kennt, überlässt das dem Handy.
                    val eigener = kontonameIn(v)
                    if (!inhalt.antwort && eigener != null) {
                        val antwort = Inhalt.Vorstellung(Nachrichtenkennung.neu(), jetzt, eigener, null, eigenesProfil(v), antwort = true)
                        auftrag(v, absender.konto, antwort, kopie = false)
                    }
                }
            }
        }
    }

    /**
     * Was ein Inhalt mit Gruppe bewirkt (seit M8b). Liefert `false`, wenn er wie jeder andere weitergeht (Kopien
     * eigener Nachrichten, Gelesen von eigenen Geräten).
     */
    private fun gruppeAblegen(verlauf: Verlauf, v: Ablage, absender: Geraeteadresse, inhalt: Inhalt, jetzt: Long): Boolean {
        val kennung = inhalt.gruppe!!
        val vonSelbst = absender.konto == adresse.konto
        val gruppe = verlauf.gruppe(kennung)
        // Seit dem Paket „Stand am PC“: Die Kopie einer eigenen Nachricht wartet wie jede andere auf den Stand der Gruppe. Legte
        // sie das Gespräch selbst an, nähme [standAnnehmen] den Stand danach nie mehr an.
        if (gruppe == null && vonSelbst && inhalt.kopieFuer == kennung && !verlauf.gibtEs(kennung)) {
            warten(v, kennung, absender, inhalt, jetzt)
            return true
        }
        when (inhalt) {
            is Inhalt.Gruppenstand -> if (standAnnehmen(verlauf, v, absender, inhalt)) staendeNachholen(verlauf, v, kennung)
            is Inhalt.Senderschluessel -> Geraet.senderschluesselAnnehmen(v, absender, inhalt.verteilung)
            is Inhalt.Austritt -> {
                austrittAnnehmen(verlauf, v, absender, gruppe)
                staendeNachholen(verlauf, v, kennung)
            }
            is Inhalt.Text, is Inhalt.Anhang, is Inhalt.Abstimmung, is Inhalt.Unbekannt -> {
                if (inhalt.kopieFuer != null) return false
                if (vonSelbst) return true
                if (gruppe == null || absender.konto !in gruppe.mitglieder) {
                    // Der Stand mit diesem Mitglied ist noch nicht da (er kommt vom Ersteller, nicht vom Absender).
                    if (gruppe == null || gruppe.aktiv) warten(v, kennung, absender, inhalt, jetzt)
                    return true
                }
                if (!gruppe.aktiv) return true
                zeigen(verlauf, kennung, inhalt, Richtung.EIN, jetzt, Zustand.NEU, von = absender.konto)
                    ?.let { anhangVormerken(verlauf, v, kennung, inhalt) }
                auftrag(v, absender.konto, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), jetzt, Bestaetigungsart.ANGEKOMMEN, listOf(inhalt.kennung), gruppe = kennung), kopie = false)
            }
            is Inhalt.Bearbeitung, is Inhalt.AbstimmungBeenden, is Inhalt.Loeschung -> {
                if (inhalt.kopieFuer != null) return false
                if (vonSelbst) return true
                if (gruppe == null || absender.konto !in gruppe.mitglieder) {
                    // Wie Text: wartet mit der Nachricht, die es ändert, auf den Stand (der Reihe nach).
                    if (gruppe == null || gruppe.aktiv) warten(v, kennung, absender, inhalt, jetzt)
                    return true
                }
                if (!gruppe.aktiv) return true
                when (inhalt) {
                    is Inhalt.Bearbeitung -> bearbeitungAnnehmen(verlauf, kennung, inhalt, Richtung.EIN, absender.konto)
                    is Inhalt.Loeschung -> loeschungAnnehmen(verlauf, kennung, inhalt, Richtung.EIN, absender.konto)
                    else -> beendenAnnehmen(verlauf, kennung, inhalt as Inhalt.AbstimmungBeenden, Richtung.EIN, absender.konto)
                }
            }
            is Inhalt.Antwort -> {
                if (inhalt.kopieFuer != null) return false
                if (vonSelbst) return true
                if (gruppe == null || absender.konto !in gruppe.mitglieder) {
                    // Wie Text: wartet mit der Nachricht, zu der es gehört, auf den Stand (der Reihe nach).
                    if (gruppe == null || gruppe.aktiv) warten(v, kennung, absender, inhalt, jetzt)
                    return true
                }
                if (!gruppe.aktiv) return true
                // Seit dem Paket „Antworten“: In Gruppen darf das Zitat jeden nennen, auch frühere Mitglieder.
                verlauf.zitatSetzen(kennung, inhalt.nachricht, absender.konto, inhalt.zitat)
            }
            is Inhalt.Vorschau -> {
                if (inhalt.kopieFuer != null) return false
                if (vonSelbst) return true
                if (gruppe == null || absender.konto !in gruppe.mitglieder) {
                    // Wie Text: wartet mit der Nachricht, zu der es gehört, auf den Stand (der Reihe nach).
                    if (gruppe == null || gruppe.aktiv) warten(v, kennung, absender, inhalt, jetzt)
                    return true
                }
                if (!gruppe.aktiv) return true
                verlauf.vorschauSetzen(kennung, inhalt.nachricht, absender.konto, inhalt.vorschau)
            }
            is Inhalt.AbstimmungErsetzt -> {
                if (inhalt.kopieFuer != null) return false
                if (vonSelbst) return true
                if (gruppe == null || absender.konto !in gruppe.mitglieder) {
                    // Wie Text: wartet mit der Abstimmung, zu der es gehört, auf den Stand (der Reihe nach).
                    if (gruppe == null || gruppe.aktiv) warten(v, kennung, absender, inhalt, jetzt)
                    return true
                }
                if (!gruppe.aktiv) return true
                verlauf.ersetzenMerken(kennung, inhalt.alt, inhalt.neu, Richtung.EIN, absender.konto, inhalt.zeit)
            }
            is Inhalt.Reaktion, is Inhalt.Stimme -> {
                if (inhalt.kopieFuer != null) return false
                if (vonSelbst) return true
                if (gruppe == null || absender.konto !in gruppe.mitglieder) {
                    // Wie Text: wartet auf den Stand mit diesem Mitglied (der Reihe nach), aber nur, solange höchstens
                    // die Hälfte der Plätze belegt ist. Reaktionen verdrängen so nie wartende Nachrichten.
                    if ((gruppe == null || gruppe.aktiv) && v.schluessel("$WARTEN$kennung/").size < WARTEN_MAX / 2) {
                        warten(v, kennung, absender, inhalt, jetzt)
                    }
                    return true
                }
                if (!gruppe.aktiv) return true
                when (inhalt) {
                    is Inhalt.Reaktion -> reaktionAnnehmen(verlauf, kennung, inhalt, absender.konto)
                    else -> (inhalt as Inhalt.Stimme).let { verlauf.abstimmen(kennung, it.ziel, absender.konto, it.auswahl, it.zeit) }
                }
            }
            is Inhalt.Bestaetigung -> {
                if (inhalt.kopieFuer != null) return false
                if (vonSelbst) return true
                // Haken gibt es nur für die, an die die Nachricht ging. „Gelesen“ und „angehört“ nur mit Lesebestätigung.
                if (inhalt.art != Bestaetigungsart.ANGEKOMMEN && !lesebestaetigungen()) return true
                if (gruppe == null) {
                    // Zu einer Kopie, die selbst noch auf den Stand wartet. Wie bei Reaktionen höchstens die Hälfte der Plätze.
                    if (v.schluessel("$WARTEN$kennung/").size < WARTEN_MAX / 2) warten(v, kennung, absender, inhalt, jetzt)
                    return true
                }
                inhalt.nachrichten.forEach { verlauf.hakenSetzen(kennung, it, absender.konto, zustandAus(inhalt.art)) }
                if (absender.konto in gruppe.mitglieder) hakenVormerken(verlauf, v, kennung, absender.konto, inhalt, jetzt)
            }
            // Anrufsignale und (seit dem Paket „Kontakt teilen“) Kontaktfragen, -karten und -freigaben haben nie eine
            // Gruppe (das Lesen lehnt sie ab).
            is Inhalt.Zustellstand, is Inhalt.Geraeteloeschung -> return false
            is Inhalt.Vorstellung, is Inhalt.SchluesselAnfordern, is Inhalt.Anruf, is Inhalt.Verlaufsuebergabe, is Inhalt.Kontoname, is Inhalt.KontonameAnfordern, is Inhalt.Kontaktweitergabe,
            is Inhalt.Kontaktfrage, is Inhalt.Kontaktkarte, is Inhalt.Kontaktfreigabe, is Inhalt.Gruppeneinladung, is Inhalt.Einladungsantwort -> return false
        }
        return true
    }

    /**
     * Ein neuer Stand von einem Verwalter, wenn er gilt ([standGilt]).
     * Wer nicht darin steht, ist entfernt. Kennt dieses Handy ein Mitglied noch nicht, entsteht das Gespräch mit dem
     * Namen und den Schlüsseln aus dem Stand (Kontakte über Gruppen, Wunsch des Eigentümers vom 07.12.2026).
     */
    private fun standAnnehmen(verlauf: Verlauf, v: Ablage, absender: Geraeteadresse, s: Inhalt.Gruppenstand): Boolean {
        val kennung = s.gruppe!!
        val alt = verlauf.gruppe(kennung)
        if (!standGilt(alt, absender.konto, s)) {
            // Zu früh (etwa vor dem Stand, der den Absender zum Verwalter machte, oder vor einem Austritt): warten.
            if (alt != null && s.fassung > alt.fassung && absender.konto in alt.mitglieder) standParken(v, kennung, absender, s)
            return false
        }
        val dabei = s.mitglieder.any { it.konto == adresse.konto }
        if (alt == null && !dabei) return false
        if (verlauf.gruppe(kennung) == null && verlauf.gibtEs(kennung)) return false
        // Gleiche Fassung ersetzt nur, die Basis bleibt die des Stands davor.
        val basis = if (alt == null) s.verwalter else if (s.fassung == alt.fassung) alt.basisVerwalter else alt.verwalter
        val neu = Gruppe(kennung, s.name, s.ersteller, s.mitglieder, s.fassung, aktiv = dabei, verwalterLaut = s.verwalter, basisVerwalter = basis)
        verlauf.gruppeSetzen(neu)
        if (alt == null || alt.mitglieder.toSet() != neu.mitglieder.toSet()) senderschluesselWechseln(v, kennung)
        // Hat dieser Stand einen eigenen derselben Fassung verdrängt, bekommt ihn auch, wer nur im eigenen stand.
        if (alt != null && s.fassung == alt.fassung && eigenerStand(v, kennung) == s.fassung && alt.aktiv) {
            for (konto in alt.mitglieder.filter { k -> k != adresse.konto && s.mitglieder.none { it.konto == k } }) {
                auftrag(v, konto, Inhalt.Gruppenstand(Nachrichtenkennung.neu(), uhr(), kennung, neu.fassung, neu.name, neu.ersteller, neu.details, neu.verwalter), kopie = false)
            }
        }
        if (!dabei) {
            if (alt != null && alt.aktiv) hinweiseZumStand(verlauf, alt, neu, absender.konto)
            return true
        }
        val speicher = Schluesselspeicher(v)
        for (m in s.mitglieder) {
            if (m.konto == adresse.konto || verlauf.gruppe(m.konto) != null) continue
            if (!verlauf.gibtEs(m.konto) || verlauf.geteilterName(m.konto).isEmpty()) verlauf.umbenennen(m.konto, m.name)
            m.identitaet?.let { speicher.vorgeben(m.konto, it) }
            if (v.lesen(PROFIL + m.konto) == null) m.profil?.let { v.schreiben(PROFIL + m.konto, it) }
        }
        hinweiseZumStand(verlauf, alt, neu, absender.konto)
        wartendeAblegen(verlauf, v, kennung)
        return true
    }

    /**
     * Seit dem Paket „Gruppenhinweise“: Wer hinzugekommen oder entfernt worden ist, steht als Hinweiszeile im
     * Gruppenverlauf (nur auf diesem Handy, kein neues Netzformat). [wer] hat den Stand gemacht. Ohne [alt] war es
     * der erste Stand, den dieses Handy sieht (man wurde hinzugefügt), eine Wiederkehr nach Austritt zählt auch.
     */
    private fun hinweiseZumStand(verlauf: Verlauf, alt: Gruppe?, neu: Gruppe, wer: String) {
        val ich = adresse.konto
        val von = namensform(verlauf, neu, wer)
        val zeilen = mutableListOf<String>()
        val warDrin = alt != null && alt.aktiv
        if (ich in neu.mitglieder && !warDrin) {
            if (wer != ich) zeilen += "$von hat dich zur Gruppe hinzugefügt."
        } else if (ich !in neu.mitglieder) {
            if (warDrin && wer != ich) zeilen += "$von hat dich aus der Gruppe entfernt."
        } else if (alt != null) {
            for (k in neu.mitglieder.filter { it !in alt.mitglieder && it != ich }.sorted()) {
                zeilen += "$von ${if (wer == ich) "hast" else "hat"} ${namensform(verlauf, neu, k, akkusativ = true)} hinzugefügt."
            }
            for (k in alt.mitglieder.filter { it !in neu.mitglieder && it != ich }.sorted()) {
                zeilen += "$von ${if (wer == ich) "hast" else "hat"} ${namensform(verlauf, alt, k, akkusativ = true)} entfernt."
            }
        }
        for (z in zeilen) hinweisAblegen(verlauf, neu.kennung, z)
    }

    /** „Du“ für dieses Konto, sonst der Name wie auf diesem Handy, sonst der aus dem Stand. */
    private fun namensform(verlauf: Verlauf, g: Gruppe, konto: String, akkusativ: Boolean = false): String =
        if (konto == adresse.konto) (if (akkusativ) "dich" else "Du")
        else verlauf.anzeigename(konto).ifBlank { g.nameVon(konto) ?: "Jemand" }

    /** Legt eine stille Hinweiszeile ab: nie ungelesen, ohne Bestätigung, ohne Benachrichtigung. */
    private fun hinweisAblegen(verlauf: Verlauf, gruppe: String, text: String) {
        val jetzt = uhr()
        verlauf.anlegen(gruppe, Nachrichtenkennung.neu(), Richtung.EIN, Nachrichtenart.HINWEIS, text, jetzt, jetzt, Zustand.GELESEN)
    }

    private fun eigenerStand(v: Ablage, gruppe: String): Long? =
        v.lesen(EIGENER_STAND + gruppe)?.let { runCatching { Leser(it).lang() }.getOrNull() }

    /** Merkt einen zu frühen Stand, höchstens [STAND_WARTEN_MAX] je Gruppe (die mit der niedrigsten Fassung). */
    private fun standParken(v: Ablage, gruppe: String, absender: Geraeteadresse, s: Inhalt.Gruppenstand) {
        val schluessel = "$STAND_WARTEN$gruppe/${s.fassung.toString().padStart(19, '0')}/${absender.konto}"
        v.schreiben(schluessel, Schreiber().text(absender.konto).zahl(absender.geraet).folge(s.zuBytes()).fertig())
        v.schluessel("$STAND_WARTEN$gruppe/").sorted().drop(STAND_WARTEN_MAX).forEach { v.loeschen(it) }
    }

    /** Prüft wartende Stände noch einmal, der Reihe nach, bis keiner mehr dazukommt. Veraltete fallen weg. */
    private fun staendeNachholen(verlauf: Verlauf, v: Ablage, gruppe: String) {
        var weiter = true
        while (weiter) {
            weiter = false
            for (schluessel in v.schluessel("$STAND_WARTEN$gruppe/").sorted()) {
                val alt = verlauf.gruppe(gruppe) ?: return
                val gelesen = runCatching {
                    val l = Leser(v.lesen(schluessel)!!)
                    Geraeteadresse(l.text(36), l.zahl()) to (Inhalt.lesen(l.folge(Int.MAX_VALUE)) as Inhalt.Gruppenstand)
                }.getOrNull()
                if (gelesen == null || gelesen.second.gruppe != gruppe || gelesen.second.fassung <= alt.fassung) {
                    v.loeschen(schluessel)
                    continue
                }
                val (absender, s) = gelesen
                if (!standGilt(alt, absender.konto, s)) continue
                v.loeschen(schluessel)
                if (standAnnehmen(verlauf, v, absender, s)) {
                    weiter = true
                    break
                }
            }
        }
    }

    /**
     * Ob ein Stand gilt (seit dem Paket „Gruppen verwalten“). Eine neue Gruppe nur von einem ihrer Verwalter, sonst
     * nur von einem Verwalter des Stands hier und mit höherer Fassung. Bei gleicher Fassung (zwei Verwalter änderten
     * gleichzeitig) gilt, wer vor dem Stand hier Verwalter war, und der höhere [Gruppe.rang], so kommen alle Handys
     * beim selben Stand an. Ist der Ersteller dabei, kann nur er selbst sich herausnehmen oder abwählen.
     */
    private fun standGilt(alt: Gruppe?, absender: String, s: Inhalt.Gruppenstand): Boolean {
        // Eine Gruppe, die dieses Konto angelegt haben soll, kennt es selbst. Sonst kann niemand prüfen, wer sie
        // angelegt hat: Das Schild „Hat die Gruppe angelegt“ glaubt dem ersten Verwalter, von dem sie kommt.
        if (alt == null) return absender in s.verwalter && (s.ersteller != adresse.konto || absender == adresse.konto)
        if (alt.ersteller != s.ersteller || s.fassung < alt.fassung) return false
        if (s.fassung == alt.fassung) {
            if (absender !in alt.basisVerwalter) return false
            val kandidat = Gruppe(alt.kennung, s.name, s.ersteller, s.mitglieder, s.fassung, true, s.verwalter)
            if (!groesser(kandidat.rang(), alt.rang())) return false
        } else if (absender !in alt.verwalter) {
            return false
        }
        if (absender != alt.ersteller && alt.ersteller in alt.mitglieder) {
            if (s.mitglieder.none { it.konto == alt.ersteller } || alt.ersteller !in s.verwalter) return false
        }
        return true
    }

    private fun groesser(a: ByteArray, b: ByteArray): Boolean {
        for (i in a.indices) {
            val x = a[i].toInt() and 0xff
            val y = b[i].toInt() and 0xff
            if (x != y) return x > y
        }
        return false
    }

    /**
     * Ein Mitglied tritt aus. Danach schickt der erste verbliebene Verwalter einen neuen Stand ohne es, damit alle
     * Handys wieder gleich zählen. Ist keiner mehr dabei, verwaltet auf allen Handys das erste Mitglied
     * ([Gruppe.verwalter]), ohne neuen Stand.
     */
    private fun austrittAnnehmen(verlauf: Verlauf, v: Ablage, absender: Geraeteadresse, gruppe: Gruppe?) {
        if (gruppe == null) return
        if (absender.konto == adresse.konto) {
            if (gruppe.aktiv) hinweisAblegen(verlauf, gruppe.kennung, "Du hast die Gruppe verlassen.")
            verlauf.gruppeSetzen(gruppe.mit(aktiv = false))
            return
        }
        if (absender.konto !in gruppe.mitglieder) return
        if (gruppe.aktiv) hinweisAblegen(verlauf, gruppe.kennung, "${namensform(verlauf, gruppe, absender.konto)} hat die Gruppe verlassen.")
        val ohne = gruppe.mit(details = gruppe.details.filter { it.konto != absender.konto })
        senderschluesselWechseln(v, gruppe.kennung)
        // Neuer Stand nur, wenn noch ein echter Verwalter dabei ist. Sonst zählen alle Handys gleich (erstes Mitglied),
        // und ältere App-Fassungen bekommen keinen Typ 12, nur weil der Ersteller ging.
        val echte = ohne.verwalterLaut.filter { it in ohne.mitglieder }
        if (gruppe.aktiv && echte.firstOrNull() == adresse.konto) {
            val neu = Gruppe(
                gruppe.kennung, gruppe.name, gruppe.ersteller, ohne.details, gruppe.fassung + 1, aktiv = true,
                verwalterLaut = ohne.verwalter, basisVerwalter = gruppe.verwalter,
            )
            verlauf.gruppeSetzen(neu)
            v.schreiben(EIGENER_STAND + gruppe.kennung, Schreiber().lang(neu.fassung).fertig())
            standVerschicken(v, neu, empfaenger(neu))
        } else {
            verlauf.gruppeSetzen(ohne)
        }
    }

    /**
     * Eine Bearbeitung gilt nur für eine Textnachricht in diesem Gespräch, in der erwarteten [richtung], in einer
     * Gruppe nur vom selben Absender ([von]), und nur bis [BEARBEITEN_MS] nach ihr (beides nach der Uhr des
     * Absenders). Kam die Nachricht selbst noch nicht an, bleibt es bei ihr, wie sie dann ankommt,
     * nur der gekoppelte PC merkt sich die Bearbeitung ([Verlauf.bearbeitungVormerken]).
     */
    private fun bearbeitungAnnehmen(verlauf: Verlauf, konto: String, b: Inhalt.Bearbeitung, richtung: Richtung, von: String?) {
        val n = verlauf.nachricht(konto, b.ziel) ?: return verlauf.bearbeitungVormerken(konto, b.ziel, b.text, b.zeit, richtung, von)
        if (n.richtung != richtung || n.art != Nachrichtenart.TEXT || n.von != von || n.geloescht != null) return
        if (b.zeit - n.zeit !in 0..BEARBEITEN_MS) return
        verlauf.bearbeiten(konto, b.ziel, b.text, b.zeit)
    }

    /**
     * Eine Reaktion gilt nur in einem Gespräch, das es gibt, und je Mensch nur die neueste (nach seiner Uhr). Kam die
     * Nachricht noch nicht an (Pushs kommen nicht immer der Reihe nach), wird sie gemerkt und erscheint mit ihr. An
     * Anrufvermerken und Unlesbarem zeigt die App keine Reaktionen. Wer reagiert hat ([wer]), kommt aus der Sitzung,
     * nie aus dem Inhalt.
     */
    private fun reaktionAnnehmen(verlauf: Verlauf, konto: String, r: Inhalt.Reaktion, wer: String) {
        val n = verlauf.nachricht(konto, r.ziel)
        if (n != null && (n.art !in MARKIERBAR || n.geloescht != null)) return
        verlauf.reagieren(konto, r.ziel, wer, r.emoji, r.zeit)
    }

    /**
     * „Für alle löschen“ gilt nur für Text, Anhang oder Abstimmung in diesem Gespräch, in der erwarteten [richtung]
     * (die des Absenders) und in einer Gruppe nur vom Schreiber selbst ([von]). Kam die Nachricht noch nicht an, wartet
     * es, bis sie kommt ([Verlauf.loeschenVormerken]).
     */
    private fun loeschungAnnehmen(verlauf: Verlauf, konto: String, b: Inhalt.Loeschung, richtung: Richtung, von: String?) {
        val n = verlauf.nachricht(konto, b.ziel) ?: return verlauf.loeschenVormerken(konto, b.ziel, richtung, von)
        if (n.richtung != richtung || n.art !in MARKIERBAR || n.von != von) return
        verlauf.geloeschtSetzen(konto, b.ziel, Loeschart.FUER_ALLE)
    }

    /**
     * Das Ende einer Abstimmung gilt nur für eine Abstimmung in diesem Gespräch, in der erwarteten [richtung] (die
     * des Absenders), in einer Gruppe nur von dem, der sie gestellt hat ([von]). Kam sie noch nicht an, wartet es, bis
     * sie kommt ([Verlauf.endeVormerken], geprüft in [zeigen]).
     */
    private fun beendenAnnehmen(verlauf: Verlauf, konto: String, b: Inhalt.AbstimmungBeenden, richtung: Richtung, von: String?) {
        val n = verlauf.nachricht(konto, b.ziel) ?: return verlauf.endeVormerken(konto, b.ziel, b.zeit, richtung, von)
        if (n.richtung != richtung || n.art != Nachrichtenart.ABSTIMMUNG || n.von != von) return
        verlauf.abstimmungBeenden(konto, b.ziel, b.zeit)
    }

    /** Legt Text, Anhang oder (seit dem Paket „Abstimmungen“) eine Abstimmung im Verlauf an, `null`, wenn sie schon da war. */
    private fun zeigen(
        verlauf: Verlauf,
        konto: String,
        inhalt: Inhalt,
        richtung: Richtung,
        jetzt: Long,
        zustand: Zustand,
        von: String? = null,
    ): Nachricht? =
        when (inhalt) {
            is Inhalt.Text -> verlauf.anlegen(konto, inhalt.kennung, richtung, Nachrichtenart.TEXT, inhalt.text, inhalt.zeit, jetzt, zustand, von)
            is Inhalt.Anhang -> verlauf.anlegen(konto, inhalt.kennung, richtung, Nachrichtenart.ANHANG, inhalt.text, inhalt.zeit, jetzt, zustand, von)
            is Inhalt.Abstimmung -> verlauf.anlegen(konto, inhalt.kennung, richtung, Nachrichtenart.ABSTIMMUNG, inhalt.frage, inhalt.zeit, jetzt, zustand, von)
                ?.let {
                    verlauf.abstimmungSetzen(konto, inhalt.kennung, inhalt.antworten, inhalt.mehrere)
                    verlauf.vorgemerktesEnde(konto, inhalt.kennung, richtung, von)
                    // Seit dem Paket „Abstimmung bearbeiten“: Eine schon ersetzte zeigt sich nicht mehr.
                    if (verlauf.ersetzenNachAnlegen(konto, inhalt.kennung)) verlauf.nachricht(konto, inhalt.kennung) else null
                }
            // Seit dem Paket „Kontakt teilen“: Eine Frage gilt ab Eingang [KONTAKTFRAGE_MS], eine Karte ist immer ein Ja.
            // Die Frist zählt ab der Zeit des Fragenden (höchstens ab jetzt), so endet sie auf beiden Handys gleich, auch
            // wenn die Frage lange unterwegs war. Hat ein eigenes Gerät schon geantwortet, gilt seine Antwort.
            is Inhalt.Kontaktfrage -> verlauf.anlegen(konto, inhalt.kennung, richtung, Nachrichtenart.KONTAKTFRAGE, inhalt.an, inhalt.zeit, jetzt, zustand, von)
                ?.let {
                    val vorher = runCatching { verlauf.kontakt(konto, inhalt.kennung) }.getOrNull()?.stufe ?: Kontaktstufe.OFFEN
                    verlauf.kontaktSetzen(konto, inhalt.kennung, Kontaktvermerk(vorher, minOf(inhalt.zeit, jetzt) + KONTAKTFRAGE_MS, null, null))
                    verlauf.nachricht(konto, inhalt.kennung)
                }
            is Inhalt.Kontaktkarte -> verlauf.anlegen(konto, inhalt.kennung, richtung, Nachrichtenart.KONTAKTKARTE, inhalt.code.name, inhalt.zeit, jetzt, zustand, von)
                ?.let {
                    verlauf.kontaktSetzen(konto, inhalt.kennung, Kontaktvermerk(Kontaktstufe.JA, 0, inhalt.code.konto, inhalt.code))
                    verlauf.nachricht(konto, inhalt.kennung)
                }
            // Seit dem Paket „Gruppeneinladung“: Frist wie bei der Kontaktfrage, die Gruppenkennung steht im Vermerk.
            is Inhalt.Gruppeneinladung -> verlauf.anlegen(konto, inhalt.kennung, richtung, Nachrichtenart.EINLADUNG, einladungstext(inhalt.name, inhalt.mitglieder), inhalt.zeit, jetzt, zustand, von)
                ?.let {
                    val vorher = runCatching { verlauf.kontakt(konto, inhalt.kennung) }.getOrNull()?.stufe ?: Kontaktstufe.OFFEN
                    verlauf.kontaktSetzen(konto, inhalt.kennung, Kontaktvermerk(vorher, minOf(inhalt.zeit, jetzt) + KONTAKTFRAGE_MS, inhalt.ziel, null))
                    verlauf.nachricht(konto, inhalt.kennung)
                }
            is Inhalt.Unbekannt -> verlauf.anlegen(konto, inhalt.kennung, richtung, Nachrichtenart.NEUER, null, inhalt.zeit.takeIf { it > 0 } ?: jetzt, jetzt, zustand, von)
            else -> throw IllegalArgumentException("Zeigt sich nicht")
        }

    /** Legt eine Gruppennachricht zurück, bis der Stand mit ihrem Absender da ist (höchstens [WARTEN_MAX] je Gruppe). */
    private fun warten(v: Ablage, gruppe: String, absender: Geraeteadresse, inhalt: Inhalt, jetzt: Long) {
        val vorhanden = v.schluessel("$WARTEN$gruppe/")
        if (vorhanden.size >= WARTEN_MAX) v.loeschen(vorhanden.first())
        val nummer = (v.lesen(ZAEHLER_WARTEN)?.let { Leser(it).lang() } ?: 0L) + 1
        v.schreiben(ZAEHLER_WARTEN, Schreiber().lang(nummer).fertig())
        v.schreiben(
            "$WARTEN$gruppe/" + nummer.toString(16).padStart(16, '0'),
            Schreiber().text(absender.konto).zahl(absender.geraet).lang(jetzt).folge(inhalt.zuBytes()).fertig(),
        )
    }

    /** Seit dem Paket „Stand am PC“: Mit einem übernommenen Verlauf kamen Gruppen, auf deren Stand hier schon etwas wartete. */
    private fun alleWartendenAblegen(v: Ablage) {
        val verlauf = Verlauf(v)
        v.schluessel(WARTEN).map { it.removePrefix(WARTEN).substringBefore('/') }.distinct().forEach { wartendeAblegen(verlauf, v, it) }
    }

    /** Legt zurückgelegte Nachrichten ab, deren Absender jetzt Mitglied ist. Die übrigen warten weiter. */
    private fun wartendeAblegen(verlauf: Verlauf, v: Ablage, gruppe: String) {
        val stand = verlauf.gruppe(gruppe) ?: return
        for (schluessel in v.schluessel("$WARTEN$gruppe/")) {
            val gelesen = runCatching {
                val l = Leser(v.lesen(schluessel)!!)
                Triple(Geraeteadresse(l.text(36), l.zahl()), l.lang(), Inhalt.lesen(l.folge(Int.MAX_VALUE)))
            }.getOrNull()
            if (gelesen == null) {
                v.loeschen(schluessel)
                continue
            }
            val (absender, zeit, inhalt) = gelesen
            if (absender.konto !in stand.mitglieder) continue
            v.loeschen(schluessel)
            ablegen(verlauf, v, absender, inhalt, zeit)
        }
    }

    /** Merkt einen angekommenen Anhang vor: klein genug, lädt er von selbst, sonst erst auf Wunsch. */
    private fun anhangVormerken(verlauf: Verlauf, v: Ablage, konto: String, inhalt: Inhalt) {
        val verweis = (inhalt as? Inhalt.Anhang)?.verweis ?: return
        val automatisch = verweis.groesse <= AUTOMATISCH_MAX
        verlauf.anhangSetzen(konto, inhalt.kennung, Anhangseintrag.aus(verweis, neuerName(), if (automatisch) Anhangsstand.WARTET else Anhangsstand.ANTIPPEN))
        if (automatisch) v.schreiben("$LADEN$konto/${inhalt.kennung}", ByteArray(0))
    }

    /** Vergisst Kennungen des Servers, die älter sind als alles, was er noch zustellen könnte. */
    private fun aufraeumen() = vorgang { v ->
        val jetzt = uhr()
        val grenze = jetzt - GESEHEN_MS
        for (s in ablage.schluessel(GESEHEN)) {
            val zeit = ablage.lesen(s)?.let { Leser(it).lang() } ?: continue
            if (zeit < grenze) v.loeschen(s)
        }
        for (s in ablage.schluessel(ERNEUERT)) {
            val zeit = ablage.lesen(s)?.let { runCatching { Leser(it).lang() }.getOrNull() } ?: 0L
            if (jetzt - zeit !in 0 until ANFORDERN_MS) v.loeschen(s)
        }
        // Seit M8b: Was zu lange auf seinen Sender Key wartet, erscheint als unlesbar, damit nichts still verschwindet.
        for (s in ablage.schluessel(ZURUECK)) {
            val zeit = ablage.lesen(s)?.let { runCatching { Leser(it).lang() }.getOrNull() } ?: 0L
            if (jetzt - zeit !in 0 until ZURUECK_MS) {
                v.loeschen(s)
                unlesbar(v, s.removePrefix(ZURUECK).substringBefore('/'), jetzt)
            }
        }
        for (s in ablage.schluessel(WARTEN)) {
            val zeit = ablage.lesen(s)?.let { runCatching { Leser(it).run { text(36); zahl(); lang() } }.getOrNull() } ?: 0L
            if (jetzt - zeit !in 0 until GESEHEN_MS) v.loeschen(s)
        }
        // Seit dem Paket „Schlüssel prüfen“: abgelaufene Belege von Ersatzeinladungen
        Verlauf(v).ersatzAufraeumen(jetzt)
    }

    // --- Websocket ------------------------------------------------------------------------------------------

    @Volatile private var gewuenscht = false
    private var leitung: WebSocket? = null
    private var neuVersuch: ScheduledFuture<*>? = null
    private val wiederholung = Wiederholung(PAUSE_MIN_MS, PAUSE_MAX_MS, PAUSE_STABIL_MS) { System.nanoTime() / 1_000_000 }

    /** Hält eine Verbindung zum Server, solange die App zu sehen ist. Nachrichten kommen dann sofort. */
    fun verbinden() {
        synchronized(this) {
            gewuenscht = true
            if (leitung != null || verbindung == Verbindung.ABGEMELDET) return
            neuVersuch?.cancel(false)
            verbindung = Verbindung.VERBINDET
            leitung = postamt.verbinden(Zuhoerer())
        }
        melden()
    }

    fun trennen() {
        synchronized(this) {
            gewuenscht = false
            neuVersuch?.cancel(false)
            leitung?.close(1000, null)
            leitung = null
            if (verbindung != Verbindung.ABGEMELDET) verbindung = Verbindung.AUS
        }
        melden()
    }

    fun beenden() {
        trennen()
        arbeiter.shutdown()
        anrufArbeiter.shutdownNow()
    }

    private fun verloren(socket: WebSocket, abgemeldet: Boolean) {
        synchronized(this) {
            if (leitung !== socket) return
            leitung = null
            verbindung = when {
                abgemeldet -> Verbindung.ABGEMELDET
                gewuenscht -> Verbindung.KEIN_NETZ
                else -> Verbindung.AUS
            }
            if (gewuenscht && !abgemeldet && !arbeiter.isShutdown) {
                val warten = wiederholung.naechste() + zufall.nextInt(PAUSE_STREUUNG_MS)
                neuVersuch = arbeiter.schedule({ if (gewuenscht) verbinden() }, warten.toLong(), TimeUnit.MILLISECONDS)
            }
        }
        melden()
    }

    private inner class Zuhoerer : WebSocketListener() {
        /**
         * Nachrichten, die sich nicht ablegen ließen (etwa Speicher kurz voll), in ihrer Reihenfolge. Der Server schickt sie
         * über diese Verbindung nicht noch einmal. Sie kommen vor jeder neuen wieder an die Reihe, sonst wären sie nach ein
         * paar Runden nicht mehr zu entschlüsseln, halten die neue aber nicht auf.
         */
        private val liegen = ArrayDeque<NetzNachricht>()
        private var liegenPause = SENDEPAUSE_MIN_MS
        private var liegenGeplant = false

        /** Es blieben mehr liegen, als in [liegen] passen. Den Rest holt [abholen], sobald wieder etwas geht. */
        private var ueberlauf = false

        /** Es fehlte am Netz, nicht an der Ablage: Bis zum nächsten geplanten Versuch wartet keine neue Nachricht auf eine alte. */
        private var netzFehlt = false

        /** Legt [n] ab und quittiert. Sonst der Fehler (Ablage kaputt oder voll, kein Netz): Dann bleibt [n] auch beim Server. */
        private fun annehmen(webSocket: WebSocket, n: NetzNachricht): Exception? {
            try {
                verarbeiten(n)
            } catch (fehler: Exception) {
                return fehler
            }
            webSocket.send(rahmenFormat.encodeToString(NetzRahmen.serializer(), NetzRahmen.Quittung(n.kennung)))
            return null
        }

        private fun angekommen(webSocket: WebSocket, n: NetzNachricht) {
            // Nur bis zum ersten Fehler: Alle durchzuprobieren hielte die neue auf, das macht der geplante Versuch.
            while (true) {
                val alte = synchronized(liegen) { if (netzFehlt) null else liegen.firstOrNull() } ?: break
                val fehler = annehmen(webSocket, alte)
                synchronized(liegen) { if (fehler == null) liegen.remove(alte) else if (fehler is Netzfehler) netzFehlt = true }
                if (fehler != null) break
            }
            val fehler = annehmen(webSocket, n)
            synchronized(liegen) {
                if (fehler is Netzfehler) netzFehlt = true
                if (fehler != null && liegen.none { it.kennung == n.kennung }) {
                    if (liegen.size < LIEGEN_MAX) liegen += n else ueberlauf = true
                }
                liegenPlanen(webSocket)
            }
        }

        /** Kommt nichts Neues, versucht er es von selbst wieder, solange diese Verbindung steht. Nur in der Sperre von [liegen]. */
        private fun liegenPlanen(webSocket: WebSocket) {
            if (liegen.isEmpty() && !ueberlauf) {
                liegenPause = SENDEPAUSE_MIN_MS
                return
            }
            if (liegenGeplant || arbeiter.isShutdown) return
            liegenGeplant = true
            arbeiter.schedule({ nochmal(webSocket) }, liegenPause.toLong(), TimeUnit.MILLISECONDS)
        }

        /** Der geplante Versuch. Ohne Sperre, damit neue Nachrichten nicht auf ihn warten: Doppelt abgelegt wird nichts ([GESEHEN]). */
        private fun nochmal(webSocket: WebSocket) {
            if (leitung !== webSocket) return
            var netz = true
            for (alte in synchronized(liegen) { liegen.toList() }) {
                val fehler = annehmen(webSocket, alte)
                if (fehler == null) synchronized(liegen) { liegen.remove(alte) }
                if (fehler is Netzfehler) {
                    netz = false
                    break
                }
            }
            val nachholen = synchronized(liegen) { netz && ueberlauf && liegen.isEmpty() }
            val geholt = nachholen && runCatching { abholen() }.isSuccess
            synchronized(liegen) {
                netzFehlt = !netz
                if (geholt) ueberlauf = false
                liegenGeplant = false
                liegenPause = minOf(liegenPause * 2, SENDEPAUSE_MAX_MS)
                liegenPlanen(webSocket)
            }
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(this@Brieftraeger) {
                if (leitung !== webSocket) return
                wiederholung.geoeffnet()
                verbindung = Verbindung.VERBUNDEN
            }
            melden()
            anstossen()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val rahmen = runCatching { rahmenFormat.decodeFromString(NetzRahmen.serializer(), text) }.getOrNull() ?: return
            when (rahmen) {
                is NetzRahmen.Neu -> angekommen(webSocket, rahmen.nachricht)
                is NetzRahmen.Leer -> {
                    arbeiter.execute { leise { aufraeumen(); verbindungMerken() } }
                    anstossen()
                }
                is NetzRahmen.Quittung -> Unit
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            verloren(webSocket, abgemeldet = reason == "anmelden")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = verloren(webSocket, abgemeldet = reason == "anmelden")

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            verloren(webSocket, abgemeldet = response?.code == 401)
    }

    override fun toString(): String = "Brieftraeger"

    companion object {
        /** Wie viele Einträge „Neuigkeiten“ auf einmal holt (der Server hält die neuesten 500). */
        const val NEUIGKEITEN_LIMIT = 100

        /** Das Handy, das das Konto trägt. Jedes gekoppelte Gerät hat eine höhere Nummer. */
        private const val HAUPTGERAET = 1

        /** Am PC: Das Handy hat ihn abgemeldet und das Löschen angeordnet ([loeschauftragHolen]). */
        private const val LOESCHAUFTRAG = "eigen/loeschauftrag"

        /**
         * Größter Anhang zum Senden: 1 GB (seit „Große Videos“, vorher 90 MB). Über [Postamt.EINZEL_MAX] verschlüsselt
         * geht er in Teilen hoch, weil Cloudflare höchstens 100 MB je Anfrage nimmt. Über 100 MiB geht der Inhalt
         * als eigener Typ ([Inhalt]), damit ältere Apps „Bitte aktualisieren“ zeigen.
         */
        const val SENDEN_MAX = 1_000_000_000L

        /** Größter Anhang (verschlüsselt), den die Sicherung beim Server aufnimmt. */
        private const val SICHERUNG_ANHANG_MAX = 100L * 1024 * 1024

        /** Bis zu dieser Größe lädt das Handy Anhänge von selbst, größere erst auf Wunsch (mobile Daten). */
        const val AUTOMATISCH_MAX = 25L * 1024 * 1024

        /** So lange nach dem Senden lässt sich eine Textnachricht bearbeiten, wie bei Signal (Entscheidung des Eigentümers vom 07.12.2026). */
        const val BEARBEITEN_MS = 24L * 60 * 60 * 1000

        /**
         * So lange gilt eine Frage „Darf ich dich weitergeben?“ (Paket „Kontakt teilen“). Ältere App-Fassungen
         * können nicht antworten, danach zeigt die eigene Karte „Keine Antwort“.
         */
        const val KONTAKTFRAGE_MS = 7L * 24 * 60 * 60 * 1000

        /** So lange nach der Frist nimmt der Fragende ein Ja noch an (schiefe Uhren, Antwort kurz vor Ende). */
        private const val KONTAKT_KULANZ_MS = 24L * 60 * 60 * 1000

        /** Arten, die sich mit einem Emoji markieren lassen (seit dem Paket „Abstimmungen“ auch Abstimmungen). */
        internal val MARKIERBAR = setOf(Nachrichtenart.TEXT, Nachrichtenart.ANHANG, Nachrichtenart.ABSTIMMUNG)
        internal val LOESCHBAR = MARKIERBAR + setOf(Nachrichtenart.ANRUF, Nachrichtenart.UNLESBAR, Nachrichtenart.NEUER)

        /** Anrufsignale verfallen nach einer Minute (seit M9a), gerechnet ab dem Eingang beim Server. */
        const val ANRUF_MS = 60_000L
        private const val ANRUF_PAUSE_MS = 1_000L

        /** Ein gemerkter Zugang zum Vermittlungsknoten muss noch so lange gelten (länger als jeder Anruf dauern soll). */
        private const val TURN_REST_MS = 6L * 60 * 60 * 1000
        private val TURN_SCHEMATA = listOf("stun:", "turn:", "turns:")

        private const val FORMAT = 1
        private const val FORMAT_HOCHLADEN = 2
        /** Ablageschlüssel: vorhanden heißt Lesebestätigung aus. Die Oberfläche schreibt ihn mit, ohne einen Briefträger. */
        const val LESEBESTAETIGUNG_AUS = "app/lesebestaetigung-aus"
        internal const val LADEN = "laden/"

        /** Seit dem Paket „Sende-Fortschritt“: `teilstand/<konto>/<kennung>` = angefangenes Hochladen in Teilen ([Teilstand]). */
        private const val TEILSTAND = "teilstand/"

        /** Netzfehler, nach denen der Ausgang es später noch einmal versucht (wie in [zustellen]). */
        private val WIEDERHOLBAR = setOf(Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER, Netzfehlerart.SERVER, Netzfehlerart.ANMELDEN)

        /** So oft meldet der Briefträger einen [Sendefortschritt] höchstens. */
        const val FORTSCHRITT_TAKT_MS = 250L

        /** Marke dieses Geräts als PC (nur ein per [koppeln] entstandenes Gerät nimmt einen Verlauf vom Handy an). */
        internal const val PC_GERAET = "eigen/pc"

        /** Am PC: wie das Konto heißt, vom Handy ([Inhalt.Kontoname]). */
        internal const val KONTONAME = "eigen/kontoname"

        /** Merkzeichen am Handy: wann die PCs zuletzt den Namen bekamen. */
        internal const val KONTONAME_GEMELDET = "eigen/kontonamegemeldet"
        private const val KONTONAME_MS = 24L * 60 * 60 * 1000
        private const val KONTONAME_FRAGE_MS = 60L * 60 * 1000

        /** Merkzeichen am Handy: Die Verlaufsübergabe an den PC steht noch aus (sie scheiterte, etwa ohne Netz). */
        internal const val UEBERGABE_OFFEN = "eigen/uebergabeoffen"
        internal const val UEBERGABE_INHALT = "eigen/uebergabeinhalt"
        private const val UEBERGABE_FRIST_MS = 24L * 60 * 60 * 1000

        /** Eine angekommene, noch nicht übernommene Verlaufsübergabe: `uebergabe/<kennung>`, darin der [Inhalt.Verlaufsuebergabe]. */
        internal const val UEBERGABE = "uebergabe/"
        private const val VERSUCHE = 5
        internal const val NAME = "eigen/name"

        /** Eigener Profilschlüssel (seit M8a, [Profilschluessel]), geht mit in die Sicherung. */
        internal const val PROFIL_EIGEN = "eigen/profil"

        /** Schlüsselpaar für Anfragen zum Mitmachen (Paket „Mitmachen“), nicht in der Sicherung. */
        internal const val ANFRAGEPAAR = "eigen/anfragepaar"
        internal const val MITMACHWORT = "eigen/mitmachwort"

        /** Die eigene offene Anfrage zum Mitmachen, solange das Handy noch kein Konto hat. */
        internal const val MITMACHEN = "mitmachen/"
        private const val MITMACHEN_SERVER = "mitmachen/server"
        private const val MITMACHEN_KENNUNG = "mitmachen/kennung"
        private const val MITMACHEN_PAAR = "mitmachen/paar"
        private const val MITMACHEN_NAME = "mitmachen/name"
        private const val MITMACHEN_CODE = "mitmachen/code"

        /** Das neue Handy holt per Link ein Konto zurück, solange es noch keins hat. */
        internal const val RUECKHOLEN = "rueckholen/"
        private const val RUECKHOLEN_CODE = "rueckholen/code"
        private const val RUECKHOLEN_KENNUNG = "rueckholen/kennung"
        private const val RUECKHOLEN_PAAR = "rueckholen/paar"
        private const val RUECKHOLEN_GEMELDET = "rueckholen/gemeldet"
        private const val RUECKHOLEN_ZUGANG = "rueckholen/zugang"

        /** Profilschlüssel der Kontakte, je Konto (seit M8a). */
        internal const val PROFIL = "profil/"

        /** Zugangsschlüssel, den der Server zuletzt angenommen hat (seit M8a). */
        private const val ZUGANG_GEMELDET = "netz/zugangsschluessel"
        internal const val SERVER = "netz/server"
        internal const val ZUGANG = "netz/zugang"
        private const val EIGENE = "netz/eigene"
        private const val ZERTIFIKAT = "netz/zertifikat"
        /** Wann es geholt wurde, nach der eigenen Uhr. */
        private const val ZERTIFIKAT_GEHOLT = "netz/zertifikat-geholt"
        internal const val WURZELN = "netz/wurzeln"
        private const val CODE = "sicherung/code"
        private const val SICHERUNG_STAND = "sicherung/stand"
        private const val PROBE = "sicherung/probe"
        private const val DATEI_STAND = "sicherung/datei"
        private const val DRIVE_STAND = "sicherung/drive"
        private const val SERVERSTAND = "netz/serverstand"
        /** Zuletzt gesehener Wert von `wechsel` des Servers ([nachsenden]). */
        private const val WECHSEL = "netz/wechsel"
        private const val STAND_PRUEFEN_MS = 60L * 60 * 1000

        /** Konto beim Server angelegt, Sicherung noch nicht eingespielt ([wiederherstellen]). */
        private const val OFFEN = "sicherung/offen"
        private const val WURZELN_MAX = 4

        /** Absenderzertifikate gelten einen Tag ([docs/SERVER.md]), erneuert wird ab der Hälfte. */
        private const val ZERTIFIKAT_ERNEUERN_MS = 12L * 60 * 60 * 1000
        private const val PREKEYS = "netz/prekeys/"
        private const val AUSGANG = "ausgang/"
        /** Sortiert hinter jeder Nummer in [AUSGANG] (sechzehn Hexziffern). */
        private const val NACHRANG = "ausgang/n"
        private const val GESEHEN = "gesehen/"
        private const val ZAEHLER_AUSGANG = "zaehler/ausgang"
        private const val ZAEHLER_PREKEYS = "zaehler/prekeys"
        private const val EIGENE_MS = 60L * 60 * 1000

        /** Eigene Verteilung des Sender Keys je Gruppe (seit M8b), 16 Bytes einer UUID, nicht in der Sicherung. */
        private const val VERTEILUNG = "gverteilung/"

        /**
         * Stände, die zu früh kamen (Paket „Gruppen verwalten“): `gstandwarten/<gruppe>/<fassung>/<konto>` mit
         * Absender und Stand. Sie werden nach jedem angenommenen Stand und jedem Austritt noch einmal geprüft.
         */
        private const val STAND_WARTEN = "gstandwarten/"
        private const val STAND_WARTEN_MAX = 16

        /** Fassung des letzten Stands, den dieses Konto selbst verschickt hat: `geigen/<gruppe>`. */
        private const val EIGENER_STAND = "geigen/"

        /** Antworten auf eigene Einladungen, deren Kopie noch fehlt: `einlfrueh/<konto>/<kennung>`, Eingang und Inhalt. */
        private const val EINLADUNG_FRUEH = "einlfrueh/"
        private const val EINLADUNG_FRUEH_MAX = 20

        /** Antworten auf Fragen eines anderen eigenen Geräts, von denen dieses noch nicht weiß: `freifrueh/<konto>/<kennung>`, Zeit, Eingang und Inhalt. */
        private const val FREIGABE_FRUEH = "freifrueh/"
        private const val FREIGABE_FRUEH_MAX = 20

        /** Bestätigungen zu Nachrichten, deren Kopie noch fehlt: `hakfrueh/<gespräch>/<kennung>/<konto>`, Zeit und ein Byte [Zustand.zahl]. */
        private const val HAKEN_FRUEH = "hakfrueh/"
        private const val HAKEN_FRUEH_MAX = 100

        /** [Inhalt.Zustellstand] zu Nachrichten, deren Kopie noch fehlt: `hakstand/<gruppe>/<kennung>`, Zeit und Inhalt. */
        private const val STAND_FRUEH = "hakstand/"
        private const val STAND_FRUEH_MAX = 20

        /** Welches Gerät welche Verteilung hat: `gverteilt/<gruppe>/<konto>/<gerät>`. */
        private const val VERTEILT = "gverteilt/"

        /** Mitglieder, die eine Gruppennachricht schon haben: `ggesendet/<auftrag>/<konto>`. */
        private const val GESENDET_AN = "ggesendet/"

        /** Gruppennachrichten, deren Absender noch nicht im Stand steht: `gwarten/<gruppe>/<nummer>`. */
        private const val WARTEN = "gwarten/"
        private const val ZAEHLER_WARTEN = "zaehler/gwarten"
        private const val WARTEN_MAX = 200

        /** Versiegelte Nachrichten, deren Sender Key noch fehlt: `zurueck/<konto>/<gerät>/<kennung>`. */
        private const val ZURUECK = "zurueck/"
        private const val ZURUECK_MS = 60L * 60 * 1000

        /** „Trotzdem weiterschreiben“ schickt, was in dieser Zeit am geänderten Schlüssel scheiterte, noch einmal. */
        private const val NOCHMAL_MS = 7L * 24 * 60 * 60 * 1000
        private const val NOCHMAL_HOECHSTENS = 5_000

        /** So lange hält der Server eine nicht abgeholte Nachricht (`docs/SERVER.md`). */
        const val VERFALL_MS = 30L * 24 * 60 * 60 * 1000

        /** So lange muss ein großer Anhang beim Server noch liegen, damit [nachsenden] ihn mit dem alten Verweis schickt. */
        private const val GROSS_REST_MS = 7L * 24 * 60 * 60 * 1000

        const val VERFALL_VERSUCHE = 3
        private const val VERFALL_PRUEFEN_MS = 12L * 60 * 60 * 1000
        private const val VERFALL_GEPRUEFT = "verfall/geprueft"
        /** Seit wann diese App Verfallenes neu sendet. Was damals schon älter als [VERFALL_RUECKBLICK_MS] war, bleibt, wie es ist. */
        private const val VERFALL_AB = "verfall/ab"
        private const val VERFALL_RUECKBLICK_MS = 2 * VERFALL_MS
        private const val SPAET_MS = 24L * 60 * 60 * 1000
        private const val VERBUNDEN_ZULETZT = "verbunden/zuletzt"
        private const val VERBUNDEN_LUECKE = "verbunden/luecke"
        private const val ERNEUT = "erneut/"
        private val VERFALLBAR = setOf(Nachrichtenart.TEXT, Nachrichtenart.ANHANG, Nachrichtenart.ABSTIMMUNG, Nachrichtenart.KONTAKTKARTE)

        /** Ein Beleg aus einer Ersatzeinladung gilt so lange wie die Einladung beim Server (48 Stunden). */
        private const val ERSATZ_MS = 48L * 60 * 60 * 1000

        /** Wann zuletzt ein Konto um seine Sender Keys gebeten wurde (`angefordert/<konto>`). */
        private const val ANGEFORDERT = "angefordert/"

        /** Wann die Sitzung mit einem Gerät zuletzt nach einem Fehler erneuert wurde (`erneuert/<konto>/<gerät>`). */
        private const val ERNEUERT = "erneuert/"

        /** Damit scheitert auch jede weitere Nachricht dieses Geräts, solange beide in derselben Sitzung bleiben. */
        private val SITZUNGSFEHLER = setOf(Fehlerart.UNGUELTIG, Fehlerart.PREKEY_FEHLT)
        private const val ANFORDERN_MS = 60L * 60 * 1000

        private fun uuidBytes(u: java.util.UUID): ByteArray = Schreiber().lang(u.mostSignificantBits).lang(u.leastSignificantBits).fertig()

        private fun uuidAus(b: ByteArray): java.util.UUID = Leser(b).let { java.util.UUID(it.lang(), it.lang()) }

        /** Der Server hält unquittierte Nachrichten höchstens 30 Tage, gemerkt wird etwas länger. */
        private const val GESEHEN_MS = 35L * 24 * 60 * 60 * 1000
        private const val SENDEPAUSE_MIN_MS = 5_000
        private const val SENDEPAUSE_MAX_MS = 5 * 60_000
        /** So viele Nachrichten, die sich nicht ablegen ließen, hält eine Verbindung im Arbeitsspeicher. */
        private const val LIEGEN_MAX = 100
        private const val PAUSE_MIN_MS = 1_000
        private const val PAUSE_MAX_MS = 60_000
        private const val PAUSE_STABIL_MS = 30_000L
        private const val PAUSE_STREUUNG_MS = 1_000
        private val zufall = SecureRandom()

        /** Für Arbeit im Hintergrund: Ein Fehler darf den Arbeiter nicht anhalten, der nächste Anstoß versucht es neu. */
        private inline fun leise(fehler: (Exception) -> Unit = {}, block: () -> Unit) {
            try {
                block()
            } catch (e: Exception) {
                // Keine Inhalte in Logs (AGENTS.md, Regel 4): höchstens ein Fehlercode ins Protokoll, der Zustand zeigt es der App.
                try {
                    fehler(e)
                } catch (_: Exception) {
                    // bewusst still
                }
            }
        }

        /** Alle Anhänge im Verlauf von [ablage]. */
        private fun anhangseintraege(ablage: Ablage): List<Anhangseintrag> =
            ablage.schluessel(Verlauf.ANHANG).mapNotNull { s -> ablage.lesen(s)?.let { runCatching { Anhangseintrag.lesen(it) }.getOrNull() } }

        /** Entschlüsselt und prüft eine Sicherung ([Sicherung]). */
        private fun sicherungOeffnen(datei: ByteArray, code: Sicherungscode, konto: String, app: Set<String>): Sicherungsinhalt {
            val klartext = Sicherung.entschluesseln(datei, code, konto)
            try {
                return Sicherung.lesen(klartext, konto, app)
            } finally {
                klartext.fill(0)
            }
        }

        /** Sieht [ein] nach einer Sicherungsdatei aus ([ausDateiEinspielen])? Liest nur die ersten Bytes. */
        fun istSicherungsdatei(ein: InputStream): Boolean = Sicherungsdatei.passt(ein)

        private fun neuerName(): String = Verlauf.hex(ByteArray(16).also { zufall.nextBytes(it) })

        private fun hexBytes(text: String): ByteArray {
            require(text.length == 32)
            return ByteArray(16) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        private fun prekeysVormerken(v: Ablage, paket: Prekeypaket) {
            val nummer = (v.lesen(ZAEHLER_PREKEYS)?.let { Leser(it).lang() } ?: 0L) + 1
            v.schreiben(ZAEHLER_PREKEYS, Schreiber().lang(nummer).fertig())
            v.schreiben(PREKEYS + nummer.toString(16).padStart(16, '0'), paket.zuBytes())
        }

        /** Öffnet den Briefträger eines eingerichteten Handys, oder `null`, wenn die Ablage keins enthält. */
        fun oeffnen(
            ablage: Ablage,
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
        ): Brieftraeger? {
            val server = ablage.lesen(SERVER)?.decodeToString() ?: return null
            val zugang = ablage.lesen(ZUGANG) ?: return null
            val geraet = runCatching { Geraet.oeffnen(ablage) }.getOrNull() ?: return null
            return Brieftraeger(ablage, Postamt(server, Anmeldung(geraet.adresse, zugang), client), uhr, anhaenge)
                .also { b -> leise { b.anhaengeAufraeumen() } }
        }

        /**
         * Richtet das allererste Konto ein (das Handy des Eigentümers), mit dem Einrichtungscode, den der Eigentümer tippt.
         *
         * Seit M7d nimmt derselbe Weg auch den Ersatzcode für ein neues Handy des Eigentümers. Dann hat der Server
         * dessen vorhandenes Konto neu eingerichtet (die alten Geräte sind weg), und das Ergebnis ist `null`:
         * [wiederherstellungOffen] ist `true`, weiter geht es wie nach einer Ersatzeinladung mit [fortsetzen]
         * (Notfallcode) oder [ohneSicherungWeiter].
         */
        fun einrichten(
            ablage: Ablage,
            server: String,
            einrichtungscode: String,
            name: String,
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
        ): Brieftraeger? = anlegen(ablage, Postamt(server, null, client), null, einrichtungscode, name, uhr, anhaenge)

        /**
         * Richtet ein neues Handy mit einer Einladung aus dem QR-Code ein und stellt es dem Einladenden vor.
         * Danach gibt es das Gespräch mit ihm schon, mit dem Namen aus dem QR-Code.
         *
         * Kam die Einladung als Link statt gescannt ([gescannt] `false`, seit M10c), gilt der Schlüssel des
         * Einladenden nur ungeprüft wie bei einem Kontaktlink.
         */
        fun annehmen(
            ablage: Ablage,
            code: Einladungscode,
            name: String,
            gescannt: Boolean = true,
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
        ): Brieftraeger {
            // Eine Ersatzeinladung richtet ein vorhandenes Konto neu ein, dafür gibt es [wiederherstellen].
            require(!code.ersatz) { "Ersatzeinladung" }
            require(Schluesselspeicher.istSchluessel(code.identitaet)) { "Schlüssel ungültig" }
            // Eine Einladung richtet nie ein vorhandenes Konto neu ein, also gibt es hier immer einen Briefträger.
            val b = anlegen(ablage, Postamt(code.server, null, client), code.einladung, null, name, uhr, anhaenge)
                ?: throw Netzfehler(Netzfehlerart.SERVER)
            b.vorgang { v ->
                Verlauf(v).gespraechAnlegen(code.konto, code.name)
                // Seit dem Paket „Schlüssel prüfen“: Für den Einladenden gilt nur der Schlüssel aus dem QR-Code, ein
                // anderes Bündel vom Server nimmt das Handy nicht an. Die Vorstellung bringt den Beleg zurück.
                // Ein Link kann unterwegs verändert worden sein, sein Schlüssel gilt nur ungeprüft (seit M10c).
                val speicher = Schluesselspeicher(v)
                if (gescannt) speicher.festlegen(code.konto, code.identitaet) else speicher.vorgeben(code.konto, code.identitaet)
                val vorstellung = Inhalt.Vorstellung(Nachrichtenkennung.neu(), uhr(), b.eigenerName, code.beleg, b.eigenesProfil(v))
                b.auftrag(v, code.konto, vorstellung, kopie = false)
            }
            b.anstossen()
            return b
        }

        /** Ist [text] der QR-Code eines PCs, der gekoppelt werden will (`rohrpost-pc:…`)? */
        fun istPcKopplung(text: String): Boolean = Kopplungscode.istText(text)

        /**
         * Beginnt, dieses Gerät (den PC) als weiteres Gerät eines vorhandenen Kontos zu koppeln. Die Ablage muss
         * leer sein. Das Ergebnis zeigt den QR-Code, das vorhandene Gerät scannt ihn ([geraetKoppeln]).
         */
        fun koppeln(
            ablage: Ablage,
            server: String,
            name: String,
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
        ): Koppelsitzung {
            require(name.trim().isNotEmpty() && name.trim().encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name ungültig" }
            require(ablage.schluessel("").isEmpty()) { "Ablage ist nicht leer" }
            val postamt = Postamt(server, null, client)
            val zugang = ByteArray(Anmeldung.ZUGANG).also { zufall.nextBytes(it) }
            val angelegt = postamt.kopplungAnlegen(zugang)
            if (angelegt.kennung.size != Kopplungscode.KENNUNG) throw Netzfehler(Netzfehlerart.SERVER)
            val anfrage = Kopplungsanfrage.neu()
            return Koppelsitzung(
                code = Kopplungscode.bauen(angelegt.kennung, anfrage.qrInhalt()),
                gueltigBis = angelegt.gueltigBis,
            ) { warten ->
                val fertig = postamt.kopplungAbholen(angelegt.kennung, warten) ?: return@Koppelsitzung null
                val daten = anfrage.annehmen(fertig.antwort)
                if (daten.konto != fertig.konto) throw Protokollfehler(Fehlerart.UNGUELTIG)
                val serverText = postamt.basis.toString().removeSuffix("/")
                val geraet = Geraet.gekoppelt(
                    ablage,
                    daten,
                    fertig.geraet,
                    mapOf(
                        SERVER to serverText.encodeToByteArray(),
                        ZUGANG to zugang,
                        NAME to Schreiber().text(name.trim()).fertig(),
                        PROFIL_EIGEN to Profilschluessel.neu(),
                        PC_GERAET to byteArrayOf(1),
                    ),
                )
                val b = Brieftraeger(ablage, postamt.als(Anmeldung(geraet.adresse, zugang)), uhr, anhaenge)
                // Bis die Prekeys beim Server sind, sieht niemand das Gerät. Scheitert das, holt [anstossen] es nach.
                leise { b.prekeysHochladen() }
                b
            }
        }

        // --- Mitmachen: Anfrage vom neuen Handy (Paket „Mitmachen“) ------------------------------------------

        /**
         * Bittet den Eigentümer von [server] um Aufnahme, mit [name] und, wenn gewünscht, [email] (nur sein Handy
         * kann beides lesen). Die Anfrage wartet in der Ablage, bis [mitmachenAbholen] die Antwort bringt.
         * Ohne abgelegten Schlüssel beim Server: [Netzfehlerart.UNBEKANNT], zu viele Anfragen: [Netzfehlerart.SPAETER].
         */
        fun mitmachen(ablage: Ablage, server: String, name: String, email: String = "", wort: String = "", client: OkHttpClient? = null) {
            require(name.trim().isNotEmpty()) { "Name fehlt" }
            require(ablage.schluessel("").all { it.startsWith(MITMACHEN) }) { "Ablage ist nicht leer" }
            val postamt = Postamt(server, null, client)
            val ziel = postamt.anfrageschluessel()
            if (ziel.size != Mitmachen.SCHLUESSEL) throw Netzfehler(Netzfehlerart.SERVER)
            val paar = Mitmachen.schluesselpaar()
            val kennung = ByteArray(32).also { zufall.nextBytes(it) }
            val klartext = Mitmachen.anfrageBytes(Mitmachen.oeffentlich(paar), name.trim(), email.trim(), wort.trim())
            val daten = try {
                Mitmachen.versiegeln(ziel, klartext, Mitmachen.INFO_ANFRAGE)
            } catch (_: Protokollfehler) {
                throw Netzfehler(Netzfehlerart.SERVER)
            }
            mitmachenAbbrechen(ablage)
            // Erst merken, dann senden: Ist die Anfrage beim Server, findet das Handy die Antwort auch nach einem Neustart.
            ablage.uebernehmen(
                mapOf(
                    MITMACHEN_SERVER to postamt.basis.toString().removeSuffix("/").encodeToByteArray(),
                    MITMACHEN_KENNUNG to kennung,
                    MITMACHEN_PAAR to paar,
                    MITMACHEN_NAME to name.trim().encodeToByteArray(),
                ),
            )
            try {
                postamt.anfrageStellen(kennung, daten, wort.takeIf { it.isNotBlank() }?.let(Mitmachen::wortPruefwert))
            } catch (fehler: Netzfehler) {
                mitmachenAbbrechen(ablage)
                throw fehler
            }
        }

        /** Wartet dieses Handy auf eine Antwort zu seiner Anfrage? */
        fun mitmachenOffen(ablage: Ablage): Boolean = ablage.lesen(MITMACHEN_SERVER) != null

        /** Der Name aus der eigenen Anfrage, solange sie offen ist. */
        fun mitmachenName(ablage: Ablage): String? = ablage.lesen(MITMACHEN_NAME)?.decodeToString()

        /** Vergisst die eigene Anfrage (der Eigentümer sieht sie bis zum Ablauf noch, eine Freigabe geht dann ins Leere). */
        fun mitmachenAbbrechen(ablage: Ablage) {
            val alt = ablage.schluessel(MITMACHEN)
            if (alt.isNotEmpty()) ablage.uebernehmen(alt.associateWith { null })
        }

        /**
         * Fragt nach der Antwort auf die eigene Anfrage, mit [warten] bis zu 25 Sekunden lang. Freigegeben: richtet
         * das Handy mit der Einladung ein wie [annehmen] mit einem Link (Schlüssel des Einladenden ungeprüft).
         * Ohne Netz wirft es [Netzfehler], die Anfrage bleibt dann gemerkt.
         */
        fun mitmachenAbholen(
            ablage: Ablage,
            warten: Boolean = false,
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
        ): Mitmachstand {
            val server = ablage.lesen(MITMACHEN_SERVER)?.decodeToString() ?: return Mitmachstand.Abgelehnt
            val name = mitmachenName(ablage) ?: ""
            var text = ablage.lesen(MITMACHEN_CODE)?.decodeToString()
            if (text == null) {
                val kennung = ablage.lesen(MITMACHEN_KENNUNG) ?: return Mitmachstand.Abgelehnt.also { mitmachenAbbrechen(ablage) }
                val paar = ablage.lesen(MITMACHEN_PAAR) ?: return Mitmachstand.Abgelehnt.also { mitmachenAbbrechen(ablage) }
                val antwort = try {
                    Postamt(server, null, client).anfrageAbholen(kennung, warten)
                } catch (fehler: Netzfehler) {
                    if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
                    mitmachenAbbrechen(ablage)
                    return Mitmachstand.Abgelehnt
                } ?: return Mitmachstand.Wartet
                text = try {
                    Mitmachen.antwortLesen(Mitmachen.oeffnen(paar, antwort, Mitmachen.INFO_ANTWORT))
                } catch (_: Protokollfehler) {
                    mitmachenAbbrechen(ablage)
                    return Mitmachstand.Abgelehnt
                }
                // Gleich merken, falls das Einrichten scheitert (die Antwort beim Server läuft nach 48 Stunden ab).
                ablage.schreiben(MITMACHEN_CODE, text.encodeToByteArray())
            }
            val code = try {
                Einladungscode.lesen(text)
            } catch (_: Protokollfehler) {
                null
            }
            // Die Serveradresse kommt aus der Einladung (Einstellung des Eigentümers), nicht vom Rechner der Anfrage.
            if (code == null || code.ersatz) {
                mitmachenAbbrechen(ablage)
                return Mitmachstand.Abgelehnt
            }
            val gemerkt = ablage.schluessel(MITMACHEN).associateWith { ablage.lesen(it) }
            mitmachenAbbrechen(ablage)
            return try {
                Mitmachstand.Fertig(annehmen(ablage, code, name, gescannt = false, client = client, uhr = uhr, anhaenge = anhaenge))
            } catch (fehler: Netzfehler) {
                // Die Einladung ist abgelaufen (48 Stunden) oder schon benutzt: Dann hilft nur eine neue Anfrage.
                if (fehler.art == Netzfehlerart.ABGELEHNT && ablage.schluessel("").isEmpty()) return Mitmachstand.Abgelehnt
                // Noch kein Konto angelegt (etwa kein Netz): Anfrage samt Einladung bleibt für den nächsten Versuch.
                if (ablage.schluessel("").isEmpty()) ablage.uebernehmen(gemerkt)
                throw fehler
            } catch (fehler: Exception) {
                if (ablage.schluessel("").isEmpty()) ablage.uebernehmen(gemerkt)
                throw fehler
            }
        }

        // --- Konto zurückholen per Link: das neue Handy ------------------------------------------------------

        /**
         * Beginnt, mit dem Link [code] ein Konto auf dieses Handy zurückzuholen. Hier merkt es sich nur alles Nötige, zum
         * Server geht es mit [rueckholenAbholen], auch nach einem Neustart oder ohne Netz.
         */
        fun rueckholen(ablage: Ablage, code: Rueckholcode) {
            val alt = ablage.schluessel("")
            require(alt.all { it.startsWith(MITMACHEN) || it.startsWith(RUECKHOLEN) }) { "Ablage ist nicht leer" }
            ablage.uebernehmen(
                alt.associateWith<String, ByteArray?> { null } + mapOf(
                    RUECKHOLEN_CODE to code.zuText().encodeToByteArray(),
                    RUECKHOLEN_KENNUNG to ByteArray(32).also { zufall.nextBytes(it) },
                    RUECKHOLEN_PAAR to Mitmachen.schluesselpaar(),
                ),
            )
        }

        /** Holt dieses Handy gerade ein Konto zurück und wartet auf die Freigabe? */
        fun rueckholenOffen(ablage: Ablage): Boolean = ablage.lesen(RUECKHOLEN_CODE) != null

        /** Name dessen, der den Link geschickt hat, solange [rueckholenOffen]. */
        fun rueckholenVon(ablage: Ablage): String? =
            ablage.lesen(RUECKHOLEN_CODE)?.let { runCatching { Rueckholcode.lesen(it.decodeToString()).name }.getOrNull() }

        /**
         * Bricht ab. Der Link ist dann verbraucht, wenn er schon beim Server war. `false`, wenn das Einlösen schon begonnen hat:
         * Dann gehört das Konto vielleicht schon diesem Handy, und nur [rueckholenAbholen] bringt es zu Ende.
         */
        fun rueckholenAbbrechen(ablage: Ablage): Boolean {
            if (ablage.lesen(RUECKHOLEN_ZUGANG) != null) return false
            rueckholenVergessen(ablage)
            return true
        }

        private fun rueckholenVergessen(ablage: Ablage) {
            val alt = ablage.schluessel(RUECKHOLEN)
            if (alt.isNotEmpty()) ablage.uebernehmen(alt.associateWith { null })
        }

        /**
         * Der nächste Schritt beim Zurückholen, so oft wie nötig: meldet sich beim Server (dieselbe Kennung darf das
         * wiederholen, falls dessen Antwort verloren ging), fragt nach der Freigabe, mit [warten] bis zu 25 Sekunden lang,
         * und löst sie ein. Danach ist [wiederherstellungOffen] `true`. Ohne Netz wirft es [Netzfehler], alles bleibt gemerkt.
         */
        fun rueckholenAbholen(ablage: Ablage, warten: Boolean = false, client: OkHttpClient? = null): Rueckholstand {
            val code = ablage.lesen(RUECKHOLEN_CODE)?.let { runCatching { Rueckholcode.lesen(it.decodeToString()) }.getOrNull() }
            val kennung = ablage.lesen(RUECKHOLEN_KENNUNG)
            val paar = ablage.lesen(RUECKHOLEN_PAAR)
            if (code == null || kennung == null || paar == null) return Rueckholstand.LinkUngueltig.also { rueckholenVergessen(ablage) }
            val postamt = Postamt(code.server, null, client)
            val zahl = Rueckholen.zahl(code.geheimnis, Mitmachen.oeffentlich(paar))
            if (ablage.lesen(RUECKHOLEN_GEMELDET) == null) {
                val anfrage = Rueckholen.anfrageBytes(code.geheimnis, Mitmachen.oeffentlich(paar))
                try {
                    postamt.rueckholungEinloesen(
                        Rueckholen.linkPruefwert(code.geheimnis), kennung, Mitmachen.versiegeln(code.schluessel, anfrage, Rueckholen.INFO_ANFRAGE),
                    )
                } catch (fehler: Netzfehler) {
                    if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
                    rueckholenVergessen(ablage)
                    return Rueckholstand.LinkUngueltig
                }
                ablage.schreiben(RUECKHOLEN_GEMELDET, byteArrayOf(1))
                // Die Zahl gleich zeigen, gewartet wird beim nächsten Aufruf.
                return Rueckholstand.Wartet(zahl)
            }
            val antwort = try {
                postamt.rueckholungAbholen(kennung, warten)
            } catch (fehler: Netzfehler) {
                if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
                rueckholenVergessen(ablage)
                return Rueckholstand.Abgelehnt
            } ?: return Rueckholstand.Wartet(zahl)
            val einladung = try {
                Einladungscode.lesen(Mitmachen.antwortLesen(Mitmachen.oeffnen(paar, antwort, Rueckholen.INFO_ANTWORT)))
            } catch (_: Protokollfehler) {
                null
            }
            if (einladung == null || !einladung.ersatz || !Schluesselspeicher.istSchluessel(einladung.identitaet)) {
                rueckholenVergessen(ablage)
                return Rueckholstand.Abgelehnt
            }
            val ziel = Postamt(einladung.server, null, client)
            // Vor dem Einlösen gemerkt: Geht die Antwort verloren, wiederholt es dieses Handy mit demselben Zugang, denn die alten
            // Geräte des Kontos sind dann schon weg.
            val zugang = ablage.lesen(RUECKHOLEN_ZUGANG)
                ?: ByteArray(Anmeldung.ZUGANG).also { zufall.nextBytes(it); ablage.schreiben(RUECKHOLEN_ZUGANG, it) }
            val konto = try {
                ziel.kontoAnlegen(einladung.einladung, null, zugang)
            } catch (fehler: Netzfehler) {
                // Abgelaufen oder schon benutzt: Dann hilft nur ein neuer Link.
                if (fehler.art != Netzfehlerart.ABGELEHNT) throw fehler
                rueckholenVergessen(ablage)
                return Rueckholstand.Abgelehnt
            }
            // In einem Zug mit dem neuen Konto weg, damit nach einem Absturz genau einer der beiden Stände gilt.
            offenMerken(
                ablage, ziel, zugang, konto, einladung.konto, einladung.name, einladung.identitaet, ByteArray(0),
                gescannt = false, weg = ablage.schluessel(RUECKHOLEN),
            )
            return Rueckholstand.Freigegeben
        }

        /**
         * Richtet ein neues Handy mit einer Ersatzeinladung ([ersatzEinladen]) ein und spielt die Sicherung des
         * Kontos ein (seit M7): Identität, Kontakte und Chats sind danach wieder da, Sitzungen entstehen neu.
         *
         * Die Einladung ist danach verbraucht und die alten Geräte sind weg. Scheitert das Einspielen (kein
         * Netz, keine Sicherung, falscher Code), bleibt das Handy angemeldet: [wiederherstellungOffen] ist dann
         * `true`, weiter geht es mit [fortsetzen] oder [ohneSicherungWeiter].
         */
        fun wiederherstellen(
            ablage: Ablage,
            code: Einladungscode,
            sicherungscode: Sicherungscode,
            app: Set<String> = emptySet(),
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
        ): Brieftraeger {
            ersatzAnnehmen(ablage, code, client)
            return fortsetzen(ablage, sicherungscode, app, client, uhr, anhaenge)
        }

        /**
         * Löst die Ersatzeinladung ein, ohne die Sicherung zu holen (seit M7b): Das Handy ist danach angemeldet,
         * die alten Geräte des Kontos sind weg, und [wiederherstellungOffen] ist `true`. Weiter mit [fortsetzen]
         * oder, wenn niemand den Code hat, mit [ohneSicherungWeiter].
         */
        fun ersatzAnnehmen(ablage: Ablage, code: Einladungscode, client: OkHttpClient? = null) {
            require(code.ersatz) { "Keine Ersatzeinladung" }
            require(ablage.schluessel("").isEmpty()) { "Ablage ist nicht leer" }
            require(Schluesselspeicher.istSchluessel(code.identitaet)) { "Schlüssel ungültig" }
            val ohneAnmeldung = Postamt(code.server, null, client)
            val zugang = ByteArray(Anmeldung.ZUGANG).also { zufall.nextBytes(it) }
            val konto = ohneAnmeldung.kontoAnlegen(code.einladung, null, zugang)
            offenMerken(ablage, ohneAnmeldung, zugang, konto, code.konto, code.name, code.identitaet, code.beleg)
        }

        /**
         * Merkt sich ein beim Server neu eingerichtetes Konto, dessen Sicherung noch fehlt. Ohne [einladender]
         * (leer) ist es das Konto des Eigentümers (Ersatzcode, seit M7d).
         */
        private fun offenMerken(
            ablage: Ablage,
            postamt: Postamt,
            zugang: ByteArray,
            konto: NetzKontoAngelegt,
            einladender: String,
            name: String,
            identitaet: ByteArray,
            beleg: ByteArray,
            gescannt: Boolean = true,
            weg: Collection<String> = emptyList(),
        ) {
            val stand = Schreiber().text(konto.konto).zahl(konto.geraet).text(einladender).text(name).folge(identitaet).folge(beleg)
            // Nur aus der Ferne kommt ein Byte dazu, sonst bleibt der Eintrag, wie ihn frühere Fassungen schreiben.
            if (!gescannt) stand.byte(0)
            ablage.uebernehmen(
                weg.associateWith<String, ByteArray?> { null } + mapOf(
                    SERVER to postamt.basis.toString().removeSuffix("/").encodeToByteArray(),
                    ZUGANG to zugang,
                    OFFEN to stand.fertig(),
                ),
            )
        }

        /** Name dessen, der die Ersatzeinladung geschickt hat, solange die Wiederherstellung offen ist (für die App). */
        fun wiederherstellungVon(ablage: Ablage): String? = runCatching { offen(ablage).name }.getOrNull()

        /** Ist auf diesem Handy eine Wiederherstellung angefangen, aber nicht fertig? */
        fun wiederherstellungOffen(ablage: Ablage): Boolean = ablage.lesen(OFFEN) != null

        /**
         * Ist die offene Wiederherstellung die des Eigentümers (mit dem Ersatzcode, seit M7d)? Sein Handy darf
         * danach einladen, auch ohne Sicherung.
         */
        fun wiederherstellungEigentuemer(ablage: Ablage): Boolean = runCatching { offen(ablage).einladender.isEmpty() }.getOrDefault(false)

        /** [identitaet] und [beleg] stammen aus dem QR-Code der Ersatzeinladung, beim Eigentümer sind sie leer. */
        private class Offen(
            val server: String,
            val zugang: ByteArray,
            val adresse: Geraeteadresse,
            val einladender: String,
            val name: String,
            val identitaet: ByteArray,
            val beleg: ByteArray,
            /** `false`, wenn das Konto aus der Ferne per Link zurückkam: Der Schlüssel des Einladenden gilt dann nur ungeprüft. */
            val gescannt: Boolean,
        )

        private fun offen(ablage: Ablage): Offen {
            val l = Leser(ablage.lesen(OFFEN) ?: throw Protokollfehler(Fehlerart.NICHT_EINGERICHTET))
            val adresse = Geraeteadresse(l.text(36), l.zahl())
            // Leer beim Konto des Eigentümers (Ersatzcode), sonst das Konto, das die Ersatzeinladung schickte.
            val einladender = l.text(36)
            val name = l.text(Inhalt.MAX_NAME)
            // Vor dem Paket „Schlüssel prüfen“ geschrieben: ohne Schlüssel und Beleg, dann wie beim Eigentümer leer.
            val identitaet = if (l.amEnde()) ByteArray(0) else l.folge(Inhalt.IDENTITAET)
            val beleg = if (l.amEnde()) ByteArray(0) else l.folge(Einladungscode.BELEG)
            val gescannt = l.amEnde() || l.byte() != 0
            l.ende()
            val server = ablage.lesen(SERVER)?.decodeToString() ?: throw Protokollfehler(Fehlerart.NICHT_EINGERICHTET)
            val zugang = ablage.lesen(ZUGANG) ?: throw Protokollfehler(Fehlerart.NICHT_EINGERICHTET)
            return Offen(server, zugang, adresse, einladender, name, identitaet, beleg, gescannt)
        }

        /**
         * Holt die Sicherung und spielt sie ein, nach [wiederherstellen]. Keine Sicherung beim Server ist
         * [Netzfehlerart.UNBEKANNT], ein falscher Code [Fehlerart.UNGUELTIG]. Die Ablage bleibt dann, wie sie war.
         *
         * Mit einer Sicherungsdatei in [datei] (Paket „Chats als Datei“) gilt trotzdem zuerst der Server, seine Sicherung ist
         * meist neuer. Hat er keine, kommt alles aus der Datei. Passt der Code nur zur Datei, bricht es mit
         * [Fehlerart.ANDERE_SICHERUNG] ab: Das nächste Sichern ersetzte die vielleicht neueren Chats beim Server. Erst mit
         * [nurDatei] (der Mensch hat zugestimmt) geht es dann mit der Datei weiter. Sie muss in jedem Fall zum Code
         * passen. Ihre übrigen Chats und Anhänge holt danach [ausDateiEinspielen].
         */
        fun fortsetzen(
            ablage: Ablage,
            sicherungscode: Sicherungscode,
            app: Set<String> = emptySet(),
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
            datei: (() -> InputStream)? = null,
            nurDatei: Boolean = false,
        ): Brieftraeger {
            val o = offen(ablage)
            val postamt = Postamt(o.server, Anmeldung(o.adresse, o.zugang), client)
            val ausDatei = datei?.let { quelle -> sicherungOeffnen(quelle().use { Sicherungsdatei.sicherung(it) }, sicherungscode, o.adresse.konto, app) }
            val vomServer = postamt.sicherungLaden(Sicherung.DATEI_MAX)?.let { bytes ->
                try {
                    sicherungOeffnen(bytes, sicherungscode, o.adresse.konto, app)
                } catch (fehler: Protokollfehler) {
                    if (ausDatei == null) throw fehler
                    if (!nurDatei) throw Protokollfehler(Fehlerart.ANDERE_SICHERUNG)
                    null
                }
            }
            val inhalt = vomServer ?: ausDatei ?: throw Netzfehler(Netzfehlerart.UNBEKANNT)
            val werte = LinkedHashMap<String, ByteArray?>(inhalt.werte)
            val identitaet = werte.remove(Schluesselspeicher.EIGENE_IDENTITAET)!!
            // Anhänge lädt das Handy neu, vom Server oder aus den gesicherten Anhängen (seit M7c), große erst auf Tipp.
            for ((schluessel, wert) in inhalt.werte) {
                if (!schluessel.startsWith(Verlauf.ANHANG)) continue
                val eintrag = runCatching { Anhangseintrag.lesen(wert) }.getOrNull() ?: continue
                val stand = if (eintrag.groesse <= AUTOMATISCH_MAX) Anhangsstand.WARTET else Anhangsstand.ANTIPPEN
                werte[schluessel] = eintrag.mit(stand = stand).zuBytes()
                if (stand == Anhangsstand.WARTET) werte[LADEN + schluessel.removePrefix(Verlauf.ANHANG)] = ByteArray(0)
            }
            werte[OFFEN] = null
            werte[CODE] = sicherungscode.zuBytes()
            Geraet.wiederherstellen(ablage, o.adresse, identitaet, werte, vorhanden = setOf(SERVER, ZUGANG, OFFEN))
            val b = Brieftraeger(ablage, postamt, uhr, anhaenge)
            // Der Schlüssel des Einladenden kam von Angesicht zu Angesicht (seit dem Paket „Schlüssel prüfen“).
            // Per Link zurückgeholt bleibt, was die Sicherung über ihn weiß.
            if (o.einladender.isNotEmpty() && o.identitaet.isNotEmpty()) {
                b.vorgang { v -> Schluesselspeicher(v).let { if (o.gescannt) it.festlegen(o.einladender, o.identitaet) else it.vorgeben(o.einladender, o.identitaet) } }
            }
            leise { b.prekeysHochladen() }
            b.anstossen()
            return b
        }

        /**
         * Ohne alte Chats weiter, wenn es keine Sicherung gibt oder der Code fehlt: neuer Identitätsschlüssel,
         * die Kontakte sehen einen Schlüsselwechsel. Das Gespräch mit dem Einladenden gibt es danach.
         */
        fun ohneSicherungWeiter(
            ablage: Ablage,
            name: String,
            client: OkHttpClient? = null,
            uhr: () -> Long = System::currentTimeMillis,
            anhaenge: Anhangsablage = SpeicherAnhangsablage(),
        ): Brieftraeger {
            require(name.trim().encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
            val o = offen(ablage)
            val geraet = Geraet.einrichten(
                ablage,
                o.adresse,
                mapOf(NAME to Schreiber().text(name.trim()).fertig(), PROFIL_EIGEN to Profilschluessel.neu(), OFFEN to null),
                vorhanden = setOf(SERVER, ZUGANG, OFFEN),
            )
            val b = Brieftraeger(ablage, Postamt(o.server, Anmeldung(geraet.adresse, o.zugang), client), uhr, anhaenge)
            if (o.einladender.isNotEmpty()) {
                b.vorgang { v ->
                    Verlauf(v).gespraechAnlegen(o.einladender, o.name)
                    // Seit dem Paket „Schlüssel prüfen“ gilt der Schlüssel aus dem QR-Code als geprüft, der Beleg in der
                    // Vorstellung belegt dem Einladenden den neuen Schlüssel dieses Handys.
                    if (o.identitaet.isNotEmpty()) {
                        Schluesselspeicher(v).let { if (o.gescannt) it.festlegen(o.einladender, o.identitaet) else it.vorgeben(o.einladender, o.identitaet) }
                    }
                    // Neuer Schlüssel, neuer Profilschlüssel: Der Einladende stellt sich zurück vor (seit M8a).
                    val beleg = o.beleg.takeIf { it.size == Einladungscode.BELEG }
                    b.auftrag(v, o.einladender, Inhalt.Vorstellung(Nachrichtenkennung.neu(), uhr(), b.eigenerNameIn(v), beleg, b.eigenesProfil(v)), kopie = false)
                }
            }
            leise { b.prekeysHochladen() }
            b.anstossen()
            return b
        }

        private fun anlegen(
            ablage: Ablage,
            ohneAnmeldung: Postamt,
            einladung: ByteArray?,
            code: String?,
            name: String,
            uhr: () -> Long,
            anhaenge: Anhangsablage,
        ): Brieftraeger? {
            require(name.trim().encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
            require(ablage.schluessel("").isEmpty()) { "Ablage ist nicht leer" }
            val zugang = ByteArray(Anmeldung.ZUGANG).also { zufall.nextBytes(it) }
            val konto = ohneAnmeldung.kontoAnlegen(einladung, code, zugang)
            if (konto.ersetzt && einladung == null) {
                // Ersatzcode (seit M7d): Das Konto gibt es schon, seine Identität kommt aus der Sicherung. Ein neuer
                // Schlüssel hier hieße für alle Kontakte einen Schlüsselwechsel, deshalb erst nach dem Notfallcode.
                offenMerken(ablage, ohneAnmeldung, zugang, konto, "", "", ByteArray(0), ByteArray(0))
                return null
            }
            val adresse = Geraeteadresse(konto.konto, konto.geraet)
            val server = ohneAnmeldung.basis.toString().removeSuffix("/")
            Geraet.einrichten(
                ablage,
                adresse,
                mapOf(
                    SERVER to server.encodeToByteArray(),
                    ZUGANG to zugang,
                    NAME to Schreiber().text(name.trim()).fertig(),
                    PROFIL_EIGEN to Profilschluessel.neu(),
                ),
            )
            val b = Brieftraeger(ablage, ohneAnmeldung.als(Anmeldung(adresse, zugang)), uhr, anhaenge)
            // Bis die Prekeys beim Server sind, sieht niemand das Gerät. Scheitert das, holt [anstossen] es nach.
            leise { b.prekeysHochladen() }
            return b
        }
    }
}

/**
 * Pause vor dem nächsten Verbindungsversuch: verdoppelt sich von [min] bis [max]. Zurück auf [min] geht sie erst, wenn
 * die Verbindung vorher mindestens [stabil] Millisekunden stand. Schließt der Server sofort nach dem Öffnen wieder,
 * wächst die Pause also weiter, statt im Sekundentakt neu zu verbinden.
 */
internal class Wiederholung(private val min: Int, private val max: Int, private val stabil: Long, private val uhr: () -> Long) {
    private var pause = min
    private var offenSeit: Long? = null

    fun geoeffnet() {
        offenSeit = uhr()
    }

    /** Die Verbindung ist weg: Pause für den nächsten Versuch. */
    fun naechste(): Int {
        val seit = offenSeit
        offenSeit = null
        if (seit != null && uhr() - seit >= stabil) pause = min
        val jetzt = pause
        pause = minOf(pause * 2, max)
        return jetzt
    }
}
