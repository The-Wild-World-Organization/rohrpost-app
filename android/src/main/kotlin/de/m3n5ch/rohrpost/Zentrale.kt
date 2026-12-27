package de.m3n5ch.rohrpost

import de.m3n5ch.rohrpost.datei.Teilstueck
import de.m3n5ch.rohrpost.datei.Teilregister
import de.m3n5ch.rohrpost.datei.Teilanbieter
import java.io.OutputStream
import android.webkit.MimeTypeMap
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.graphics.Bitmap
import android.util.LruCache
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import android.os.Build
import de.m3n5ch.rohrpost.ablage.AblageFehler
import android.app.ActivityManager
import android.os.PowerManager
import android.os.Process
import de.m3n5ch.rohrpost.ablage.DateiAblage
import de.m3n5ch.rohrpost.ablage.KeystoreHuelle
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Anfrageeintrag
import de.m3n5ch.rohrpost.kern.Beobachter
import de.m3n5ch.rohrpost.kern.GekoppelterPc
import de.m3n5ch.rohrpost.kern.Sendefortschritt
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Neuigkeiten
import de.m3n5ch.rohrpost.kern.Gruppe
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Kontaktcode
import de.m3n5ch.rohrpost.kern.Kontaktstufe
import de.m3n5ch.rohrpost.kern.Kontaktvermerk
import de.m3n5ch.rohrpost.datei.Datei
import de.m3n5ch.rohrpost.datei.Dateien
import de.m3n5ch.rohrpost.datei.Geteiltes
import de.m3n5ch.rohrpost.datei.Stueck
import de.m3n5ch.rohrpost.foto.Foto
import de.m3n5ch.rohrpost.galerie.Galerie
import de.m3n5ch.rohrpost.link.Linkholer
import de.m3n5ch.rohrpost.ui.Textlinks
import de.m3n5ch.rohrpost.galerie.Galerieziel
import de.m3n5ch.rohrpost.sprache.Androidabschrift
import de.m3n5ch.rohrpost.sprache.Pixelabschrift
import de.m3n5ch.rohrpost.sprache.Sprache
import de.m3n5ch.rohrpost.sprache.leise
import de.m3n5ch.rohrpost.video.Video
import de.m3n5ch.rohrpost.video.Videobild
import de.m3n5ch.rohrpost.sprache.Sprechstelle
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.PcAbmeldung
import de.m3n5ch.rohrpost.kern.Mitmachanfrage
import de.m3n5ch.rohrpost.kern.Mitmachstand
import de.m3n5ch.rohrpost.kern.OrdnerAnhangsablage
import de.m3n5ch.rohrpost.kern.Probeart
import de.m3n5ch.rohrpost.kern.Protokollfehler
import de.m3n5ch.rohrpost.kern.Richtung
import de.m3n5ch.rohrpost.kern.Fehlerart
import de.m3n5ch.rohrpost.kern.Sicherungscode
import de.m3n5ch.rohrpost.sicherung.Dateisicherung
import de.m3n5ch.rohrpost.sicherung.SicherungsDienst
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import kotlinx.coroutines.delay
import de.m3n5ch.rohrpost.anruf.AnrufActivity
import de.m3n5ch.rohrpost.anruf.Leitung
import de.m3n5ch.rohrpost.anruf.Telefon
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufempfang
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Iceserver
import de.m3n5ch.rohrpost.kern.Verbindung
import de.m3n5ch.rohrpost.kern.Vertrauen
import de.m3n5ch.rohrpost.kern.Rueckholanfrage
import de.m3n5ch.rohrpost.kern.Rueckholcode
import de.m3n5ch.rohrpost.kern.Rueckholstand
import de.m3n5ch.rohrpost.kern.RueckholungWartet
import de.m3n5ch.rohrpost.kern.Weblink
import de.m3n5ch.rohrpost.kern.Zitat
import de.m3n5ch.rohrpost.kern.Zitatart
import de.m3n5ch.rohrpost.kern.Zustand
import de.m3n5ch.rohrpost.push.Melder
import de.m3n5ch.rohrpost.push.Meldung
import de.m3n5ch.rohrpost.push.NachholDienst
import de.m3n5ch.rohrpost.push.Zustelleintrag
import de.m3n5ch.rohrpost.push.Zustellereignis
import de.m3n5ch.rohrpost.push.Zustellprotokoll
import de.m3n5ch.rohrpost.kern.Protokollant
import de.m3n5ch.rohrpost.ui.Abstimmungsanzeige
import de.m3n5ch.rohrpost.ui.Antwortanzeige
import de.m3n5ch.rohrpost.ui.Blase
import de.m3n5ch.rohrpost.ui.Kontaktanzeige
import de.m3n5ch.rohrpost.ui.Kontaktlage
import de.m3n5ch.rohrpost.ui.Waehler
import de.m3n5ch.rohrpost.ui.Blasenart
import de.m3n5ch.rohrpost.ui.Dateihinweis
import de.m3n5ch.rohrpost.ui.Emojis
import de.m3n5ch.rohrpost.ui.Groesse
import de.m3n5ch.rohrpost.ui.Probeausgang
import de.m3n5ch.rohrpost.ui.Probestand
import de.m3n5ch.rohrpost.ui.Gespraechszeile
import de.m3n5ch.rohrpost.ui.Gruppenansicht
import de.m3n5ch.rohrpost.ui.Gruppenmitglieder
import de.m3n5ch.rohrpost.ui.Mitglied
import de.m3n5ch.rohrpost.ui.Mitgliedshaken
import de.m3n5ch.rohrpost.ui.personenliste
import de.m3n5ch.rohrpost.ui.Reaktionsanzeige
import de.m3n5ch.rohrpost.ui.Schluesselwechsel
import de.m3n5ch.rohrpost.ui.Suche
import de.m3n5ch.rohrpost.ui.Suchtreffer
import de.m3n5ch.rohrpost.ui.Pushstand
import de.m3n5ch.rohrpost.ui.Stand
import de.m3n5ch.rohrpost.ui.Zitatanzeige
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Was die App gerade kann. */
sealed interface Lage {
    data object Laedt : Lage

    /** Die Ablage ließ sich nicht öffnen. Kein Inhalt, nur die Art (AGENTS.md, Regel 4). */
    data class Kaputt(val art: AblageFehler.Art?) : Lage

    data object Neu : Lage

    data object Bereit : Lage

    /**
     * Ein neues Handy hat die Ersatzeinladung eingelöst, aber die Chats noch nicht zurück (seit M7b): falscher
     * Code, keine Sicherung beim Server oder kein Netz. [von] hat den Code, [fehler] sagt, was zuletzt schiefging.
     * Seit M7d auch das eigene neue Handy des Eigentümers nach dem Ersatzcode ([eigentuemer], [von] dann leer).
     */
    data class Wiederherstellen(val von: String, val fehler: Einrichtfehler? = null, val eigentuemer: Boolean = false) : Lage

    /** Paket „Mitmachen“: Die Anfrage ist beim Eigentümer, das Handy wartet auf die Freigabe (auch nach einem Neustart). */
    data class Mitmachen(val name: String) : Lage

    /** Das neue Handy holt per Link ein Konto zurück und wartet auf die Freigabe von [von]. [zahl] fehlt, bis der Server den Link annimmt. */
    data class Rueckholen(val von: String, val zahl: String? = null) : Lage {
        override fun toString(): String = "Rueckholen"
    }
}

/** Ein neues Handy, das ein Konto zurückholen will, auf dem Handy des Eigentümers. */
data class Rueckholzeile(val nummer: Long, val konto: String, val name: String, val zahl: String) {
    override fun toString(): String = "Rueckholzeile"
}

/** Was aus „Freigeben“ oder „Ablehnen“ wurde. [ZU_SPAET]: Das neue Handy hat das Konto schon übernommen. */
enum class Rueckholausgang { GEKLAPPT, ZU_SPAET, FEHLER }

/** Ein verschickter Link zum Zurückholen eines Kontos, den noch niemand geöffnet hat. */
class Rueckholstandzeile(val nummer: Long, val link: String, val gueltigBis: Long) {
    override fun toString(): String = "Rueckholstandzeile"
}

/** Eine Anfrage zum Mitmachen in der Liste auf dem Handy des Eigentümers (Paket „Mitmachen“). */
data class Anfragezeile(val nummer: Long, val name: String, val email: String, val eingang: Long = 0) {
    override fun toString(): String = "Anfragezeile"
}

/**
 * Ein Kontaktlink in einem Text (seit M8c), gelesen wird er danach streng im Kern. Seit dem Paket „Einladung als
 * Link“ auch in der antippbaren Form `https://…/einladung#…` oder `https://…/kontakt#…` ([Weblink]).
 */
private val LINK = Regex("rohrpost:[A-Za-z0-9_-]+|" + Weblink.MUSTER.pattern)

/** Länger ist kein Text, in dem ein Kontaktlink gesucht wird. */
private const val LINK_MAX = 4096

/**
 * Der erste Link `rohrpost:…` oder `https://…/kontakt#…` bzw. `/einladung#…` in [text], etwa aus „So findest du
 * mich …“. Kontakt oder Einladung, das entscheidet erst das strenge Lesen im Kern.
 */
internal fun kontaktlinkFinden(text: String): String? = linksFinden(text).firstOrNull()

/** Alle Links `rohrpost:…` in [text] (seit M10c), etwa ein Kontaktlink vor einer Einladung. */
internal fun linksFinden(text: String): Sequence<String> = LINK.findAll(text.take(LINK_MAX)).map { it.value }

/** Ausgang von „Konto löschen“ (Paket „Store-reif“). */
enum class Kontoloeschung { GELOESCHT, KEIN_NETZ, EIGENTUEMER, FEHLER }

/** Warum sich ein Kontakt nicht hinzufügen lässt (seit M8c), als feste Wörter für die Oberfläche. */
enum class Kontaktfehler { EIGENES, ANDERER_SERVER, KEIN_NETZ, ANDERS }

/** Fehler beim Einrichten oder Einladen, als feste Wörter für die Oberfläche. */
enum class Einrichtfehler {
    KEIN_NETZ, ABGELEHNT, ADRESSE, CODE, ANDERS,

    /** Seit M7b: Der Wiederherstellungscode passt nicht zur Sicherung. */
    SICHERUNGSCODE,

    /** Seit M7b: Beim Server liegt keine Sicherung dieses Kontos. */
    KEINE_SICHERUNG,

    /** Paket „Chats als Datei“: Die ausgesuchte Datei ist keine Sicherungsdatei oder nicht zu lesen. */
    DATEI,

    /** Paket „Chats als Datei“: Der Notfallcode öffnet die Datei nicht, oder sie gehört zu einem anderen Konto. */
    DATEI_CODE,

    /** Paket „Chats als Datei“: Der Notfallcode passt zur Datei, beim Server liegt aber eine Sicherung mit einem anderen. */
    ANDERE_SICHERUNG,

    /** Paket „Mitmachen“: Das Handy des Eigentümers nimmt gerade keine Anfragen an (noch kein Schlüssel beim Server). */
    MITMACHEN_AUS,

    /** Paket „Mitmachen“: zu viele Anfragen gerade, später noch einmal. */
    MITMACHEN_SPAETER,

    /** Seit 0.47: Das Mitmach-Wort stimmt nicht. */
    MITMACHEN_WORT,
}

/**
 * Hält die Ablage und den [Brieftraeger] für die ganze App und bereitet auf, was die Oberfläche zeigt ([stand]).
 * Alles, was die Ablage oder das Netz anfasst, läuft auf einem eigenen Faden, nie auf dem der Oberfläche.
 * Seit M5c auch für Push: Token beim Server anmelden, Pushs verarbeiten, Benachrichtigungen ([Melder]).
 */
class Zentrale(private val kontext: Context) {
    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "Zentrale").apply { isDaemon = true } }
        .asCoroutineDispatcher()
    private val bereich = CoroutineScope(SupervisorJob() + faden)
    private var ablage: Ablage? = null
    @Volatile private var brieftraeger: Brieftraeger? = null

    /** Chats als Datei speichern, weitergeben und einspielen. */
    val dateisicherung = Dateisicherung(kontext, APP) { brieftraeger }

    /** Neues Handy: die dafür ausgesuchte Sicherungsdatei. */
    var ersatzdatei: Stueck? by mutableStateOf(null)

    /** Neues Handy: der zuletzt getippte Notfallcode, solange das Zurückholen nicht geklappt hat. Nur im Speicher. */
    var ersatzcode: String = ""
        private set

    /** Was gerade an andere Apps geteilt wird. */
    val teilregister = Teilregister()
    private var sichtbar = false
    private val bereit = CompletableDeferred<Unit>()
    private val melder = Melder(kontext) { vermerken(it) }
    private var tokenGemeldet = false

    /** Zustellprotokoll (siehe [Zustellprotokoll]), nur auf dem eigenen Faden geändert. */
    private var protokoll: List<Zustelleintrag> = emptyList()
    private var letzteVerbindung: Verbindung? = null
    private var ohneFirebaseVermerkt = false
    private var protokollGeladen = false
    private var protokollOffen = false
    private var protokollGeplant = false

    /** Das Zustellprotokoll für „Über Rohrpost“, neueste zuerst. */
    var zustellprotokoll: List<Zustelleintrag> by mutableStateOf(emptyList())
        private set

    /**
     * Aufnehmen und Abspielen von Sprachnachrichten (seit M6c). Lebt so lange wie die App, auf dem Faden der
     * Oberfläche, damit Aufnahme und Vorschau eine neue Oberfläche (Drehen, Notfallblatt) überstehen.
     */
    val sprechstelle: Sprechstelle by lazy {
        Sprechstelle(kontext, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), ::anhangBytes, ::spracheSenden, ::angehoert)
    }

    /** Zuletzt von Firebase genannte Push-Kennung, für „Erneut versuchen“. Nur im Arbeitsspeicher. */
    @Volatile private var letzteKennung: String? = null

    /** Seit M9b: Anrufe zu zweit über RingRTC. Erst da, wenn das Handy eingerichtet ist. */
    var telefon: Telefon? = null
        private set

    /** Während eines Anrufs bleibt der Websocket offen, auch wenn kein Fenster zu sehen ist. */
    @Volatile private var imAnruf = false

    /**
     * Ob Android ein geprüftes Netz mit Internet meldet (Übergabe Nr. 99). Erreicht der Briefträger den Server nicht,
     * obwohl das stimmt, liegt es am Server, und der Streifen sagt das statt „kein Internet“.
     */
    @Volatile private var handynetz = true

    /** Gemeldeter Server-Ausfall, für den Android das Netz schon einmal neu prüfen sollte (nur auf dem Faden). */
    private var netzGemeldet = false

    /** Gespräch, das eine Benachrichtigung öffnen will. Die Oberfläche öffnet es und meldet [zielErledigt]. */
    var ziel: String? by mutableStateOf(null)
        private set

    var lage: Lage by mutableStateOf(Lage.Laedt)
        private set

    /** Wie groß die App alles zeichnet (seit 07.12.2026), aus der Ablage, bis dahin die Voreinstellung. */
    var groesse: Groesse by mutableStateOf(Groesse.STANDARD)
        private set

    /** Zuletzt benutzte Emojis der Auswahl am Schreibfeld (Paket „Emoji-Auswahl“), die neuesten zuerst. */
    var emojisZuletzt: List<String> by mutableStateOf(emptyList())
        private set

    var stand: Stand by mutableStateOf(Stand())
        private set

    /**
     * Was eine andere App über „Teilen“ geschickt hat (seit M6d), bis der Mensch es schickt oder verwirft. Nur im
     * Arbeitsspeicher: Die Leseerlaubnis von Android gilt ohnehin nur, solange das Fenster lebt.
     */
    var geteilt: Geteiltes? by mutableStateOf(null)
        private set

    /**
     * Ein Kontaktcode, der über einen Link oder „Teilen“ kam (seit M8c), bis der Mensch ihn hinzufügt oder
     * verwirft. Hinzugefügt wird nie von selbst, erst nach „Hinzufügen“.
     */
    var kontaktAngebot: Kontaktcode? by mutableStateOf(null)
        private set

    /**
     * Eine Einladung, die über einen angetippten Link kam (seit dem Paket „Einladung als Link“). Nur ein Handy
     * ohne Konto nimmt sie an, und erst nach „Weiter“ mit dem Namen.
     */
    var einladungAngebot: Einladungscode? by mutableStateOf(null)
        private set

    /** Ein angetippter Link zum Zurückholen eines Kontos. Nur ein Handy ohne Konto nimmt ihn an, und erst nach „Weiter“. */
    var rueckholAngebot: Rueckholcode? by mutableStateOf(null)
        private set

    /** Ob die Push-Kennung beim eigenen Server angemeldet ist, für den Selbstcheck „Zustellung prüfen“. */
    var pushStand: Pushstand by mutableStateOf(Pushstand.WARTET)
        private set

    /** Das Gespräch, das gerade offen ist. Nur dessen Nachrichten werden gelesen. */
    private var offen: String? = null
    private var vorn = false

    /** Seit dem Paket „Trennlinien im Chat“: wo im offenen Gespräch „Neue Nachrichten“ steht. */
    private val neueLinie = NeueLinie()

    private val beobachter = Beobachter { auffrischen() }

    /**
     * Seit dem Paket „Sende-Fortschritt“: wie weit die Anhänge im offenen Gespräch beim Hochladen sind, nach dem
     * Schlüssel ihrer Blase. Eigener Beobachter, damit der Balken läuft, ohne dass der Verlauf neu gelesen wird.
     */
    var sendefortschritte: Map<String, Sendefortschritt> by mutableStateOf(emptyMap())
        private set
    // Meldet vom Faden des Briefträgers: gelesen und gesetzt wird wie bei [auffrischen] auf dem Faden der Zentrale.
    private val fortschrittBeobachter = Beobachter { bereich.launch { fortschrittLesen() } }

    private fun fortschrittLesen() {
        val b = brieftraeger
        val konto = offen
        val neu = if (b == null || konto == null) emptyMap() else b.sendefortschritte(konto)
        if (neu != sendefortschritte) sendefortschritte = neu
    }

    /** Anhänge liegen verschlüsselt wie auf dem Server, Schlüssel nur in der Ablage (AGENTS.md, Regel 5, seit M6). */
    private val anhaenge by lazy { OrdnerAnhangsablage(File(kontext.noBackupFilesDir, "anhaenge")) }

    /** Welche Nachricht hinter dem Schlüssel einer Blase steht (nur auf dem eigenen Faden, seit M6b). */
    private val kennungen = HashMap<String, Pair<String, Nachrichtenkennung>>()

    /** Verkleinerte Fotos für die Blasen, nur im Arbeitsspeicher (AGENTS.md, Regel 5). Nie auf der Platte. */
    private val vorschauen = object : LruCache<String, Bitmap>(VORSCHAUEN_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun starten() {
        bereich.launch {
            try {
                val a = try {
                    DateiAblage.oeffnen(File(kontext.noBackupFilesDir, "ablage"), KeystoreHuelle())
                } catch (e: AblageFehler) {
                    lage = Lage.Kaputt(e.art)
                    return@launch
                } catch (_: Exception) {
                    lage = Lage.Kaputt(null)
                    return@launch
                }
                ablage = a
                groesse = Groesse.aus(a.lesen(GROESSE))
                emojisZuletzt = Emojis.lesen(a.lesen(EMOJIS))
                val b = Brieftraeger.oeffnen(a, anhaenge = anhaenge)
                if (b == null && Brieftraeger.wiederherstellungOffen(a)) {
                    lage = wiederherstellenLage(a)
                } else if (b == null && Brieftraeger.rueckholenOffen(a)) {
                    lage = Lage.Rueckholen(Brieftraeger.rueckholenVon(a).orEmpty())
                    rueckholenWarten()
                } else if (b == null && Brieftraeger.mitmachenOffen(a)) {
                    lage = Lage.Mitmachen(Brieftraeger.mitmachenName(a).orEmpty())
                    mitmachenWarten()
                } else if (b == null) {
                    lage = Lage.Neu
                } else {
                    annehmen(b)
                }
            } finally {
                bereit.complete(Unit)
            }
        }
        netzBeobachten()
    }

    private fun annehmen(b: Brieftraeger) {
        brieftraeger = b
        if (!protokollGeladen) ablage?.let { protokollLaden(it) }
        // Seit dem Paket „Logging“: Koppeln und Übergabe des Verlaufs an den PC landen im Zustellprotokoll.
        b.protokollant = Protokollant { e, zahl -> vermerken(Zustellereignis.von(e), zahl, sofort = false) }
        telefonAnschliessen(b)
        b.beobachten(beobachter)
        b.fortschrittBeobachten(fortschrittBeobachter)
        b.anstossen()
        if (sichtbar) b.verbinden()
        lesen()
        galerieAnstossen(alle = true)
        abschriftReste()
        abschriftAnstossen()
        lage = Lage.Bereit
        pushStand = when {
            FirebaseApp.getApps(kontext).isEmpty() -> Pushstand.OHNE_FIREBASE
            ablage?.lesen(PUSH_TOKEN) != null -> Pushstand.ANGEMELDET
            else -> Pushstand.MELDET
        }
        pushEinschalten()
        SicherungsDienst.planen(kontext)
        dateisicherung.aufraeumen()
        anfragenVorbereiten(b)
        // Paket „Neuigkeiten“: beim Start einmal, nur wenn der Nutzer den Reiter eingeschaltet hat.
        if (neuigkeitenAn()) neuigkeitenLaden()
    }

    // --- Mitmachen (Paket „Mitmachen“) -------------------------------------------------------------------------

    /** Offene Anfragen zum Mitmachen, nur auf dem Handy, das einladen darf. */
    var anfragen: List<Anfragezeile> by mutableStateOf(emptyList())
        private set

    /** Seit dem Paket „Anfragen-Übersicht“: alle Anfragen, die dieses Handy gesehen hat, für den Reiter „Anfragen“. */
    var anfrageverlauf: List<Anfrageeintrag> by mutableStateOf(emptyList())
        private set

    /**
     * Seit dem Paket „Suche in Chats“: Nachrichten mit [suche] in allen Gesprächen, neueste zuerst, höchstens
     * [Suche.MAX_TREFFER]. Liest nur, was auf diesem Handy liegt (je Gespräch die letzten 500), nichts wird gemerkt.
     */
    suspend fun suchen(suche: String): List<Suchtreffer> = withContext(Dispatchers.Default) {
        val b = brieftraeger ?: return@withContext emptyList()
        if (!Suche.gueltig(suche, Suche.MIN_ALLE)) return@withContext emptyList()
        val aus = ArrayList<Suchtreffer>()
        val mitText = setOf(Blasenart.TEXT, Blasenart.FOTO, Blasenart.SPRACHE, Blasenart.VIDEO, Blasenart.ABSTIMMUNG, Blasenart.ANHANG)
        try {
            for (g in b.verlauf.gespraeche()) {
                ensureActive()
                val name = g.gruppe?.name ?: g.name
                for (n in b.verlauf.nachrichten(g.konto)) {
                    ensureActive()
                    val art = blasenart(n)
                    val text = listOfNotNull(
                        n.text.takeIf { art in mitText },
                        n.anhang?.name.takeIf { art == Blasenart.ANHANG },
                    ).firstOrNull { Suche.passt(it, suche) } ?: continue
                    aus += Suchtreffer(g.konto, name, g.gruppe != null, n.kennung.toString(), text, n.eingang, n.richtung == Richtung.AUS)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // bewusst still: dann zeigt die Liste, was sie bis dahin hat, keine Inhalte in Logs (Regel 4)
        }
        aus.sortedByDescending { it.zeit }.take(Suche.MAX_TREFFER)
    }

    /** Seit 0.47: das Mitmach-Wort, nur auf dem Handy, das einladen darf, `null` ohne Wort. */
    var mitmachWort: String? by mutableStateOf(null)
        private set

    /** Setzt das Mitmach-Wort (leer nimmt es weg). `false` ohne Netz, dann bleibt das alte. */
    suspend fun mitmachWortSetzen(wort: String): Boolean = withContext(Dispatchers.IO) {
        val b = brieftraeger ?: return@withContext false
        val geklappt = runCatching { b.mitmachWortSetzen(wort) }.isSuccess
        mitmachWort = runCatching { b.mitmachWort() }.getOrNull()
        geklappt
    }

    /** Hinweis auf der Startseite, etwa wenn der Eigentümer eine Anfrage abgelehnt hat. */
    var mitmachHinweis: Int? by mutableStateOf(null)
        private set

    private var mitmachanfragen: List<Mitmachanfrage> = emptyList()
    private val gemeldet = HashSet<Long>()

    /** Anfragen, bei denen „Freigeben“ oder „Ablehnen“ gerade läuft: Ihre Karte ist weg, ein zweiter Tipp geht nicht. */
    private val inArbeit = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    private var wartenAuftrag: Job? = null

    /** Server für „Ich möchte mitmachen“: der Rechner der App Links (Entscheidung des Eigentümers vom 13.12.2026). */
    private val mitmachServer: String get() = "https://" + kontext.getString(R.string.mitmach_rechner)

    /** Im Testlabor von Google (Vorab-Berichte der Play Console) gibt es kein „Ich möchte mitmachen“, siehe [Testlabor]. */
    val testlabor: Boolean by lazy { Testlabor.laeuft(kontext) }

    private fun darfEinladen(): Boolean = ablage?.lesen(DARF_EINLADEN) != null

    private fun anfragenVorbereiten(b: Brieftraeger) {
        if (!darfEinladen()) return
        bereich.launch {
            // Ohne Netz beim nächsten Start noch einmal, still (Regel 4).
            withContext(Dispatchers.IO) {
                try {
                    b.anfrageschluesselAblegen()
                } catch (_: Exception) {
                    // Ohne Netz beim nächsten Start noch einmal.
                }
                anfragenLadenJetzt(melden = false)
            }
        }
    }

    /** Lädt die offenen Anfragen, etwa beim Öffnen der Liste. */
    fun anfragenLaden() {
        bereich.launch { withContext(Dispatchers.IO) { anfragenLadenJetzt(melden = false) } }
    }

    /** Holt die Anfragen und meldet neue mit einer Benachrichtigung ([melden], nach einem Push). */
    private fun anfragenLadenJetzt(melden: Boolean): Boolean {
        val b = brieftraeger ?: return true
        if (!darfEinladen()) return true
        val liste = try {
            b.anfragen()
        } catch (_: Exception) {
            // Ohne Netz zeigt der Reiter „Anfragen“ wenigstens, was das Handy schon weiß.
            verlaufLesen(b)
            return false
        }
        verlaufLesen(b)
        val rueckholungenGeladen = rueckholungenLadenJetzt(b, melden)
        // Gemeldet wird getrennt vom Laden gemerkt: Lädt der Start die Liste vor dem Push, meldet der Push trotzdem.
        val (neu, weg) = synchronized(this) {
            mitmachanfragen = liste
            val nummern = liste.map { it.nummer }.toSet()
            val weg = gemeldet.filter { it !in nummern }
            gemeldet.removeAll(weg.toSet())
            val neu = if (melden) liste.filter { it.nummer !in gemeldet }.also { n -> gemeldet.addAll(n.map { it.nummer }) } else emptyList()
            neu to weg
        }
        anfragen = liste.filter { it.nummer !in inArbeit }.map { Anfragezeile(it.nummer, it.name, it.email, it.eingang) }
        weg.forEach { melder.anfrageErledigt(it) }
        neu.forEach { melder.anfrage(it.nummer) }
        return rueckholungenGeladen
    }

    // --- Konto zurückholen per Link ----------------------------------------------------------------------------

    /** Neue Handys, die auf die Freigabe warten, nur auf dem Handy, das einladen darf. */
    var rueckholungen: List<Rueckholzeile> by mutableStateOf(emptyList())
        private set

    private var rueckholanfragen: List<Rueckholanfrage> = emptyList()
    private val rueckholungGemeldet = HashSet<Long>()

    /** Schon freigegeben oder abgelehnt: Weder Karte noch Fenster fragen noch einmal, auch nach dem Drehen oder ohne Netz. */
    private val rueckholungEntschieden = HashSet<Long>()

    private fun rueckholungenLadenJetzt(b: Brieftraeger, melden: Boolean): Boolean {
        val liste = try {
            b.rueckholanfragen()
        } catch (_: Exception) {
            return false
        }
        val (neu, weg) = synchronized(this) {
            rueckholanfragen = liste
            val nummern = liste.map { it.nummer }.toSet()
            val weg = rueckholungGemeldet.filter { it !in nummern }
            rueckholungGemeldet.removeAll(weg.toSet())
            val neu = if (melden) nummern.filter { rueckholungGemeldet.add(it) } else emptyList()
            neu to weg
        }
        val zeilen = liste.map { Rueckholzeile(it.nummer, it.konto, runCatching { b.verlauf.gespraech(it.konto).name }.getOrDefault(""), it.zahl) }
        synchronized(this) { rueckholungen = zeilen.filter { it.nummer !in rueckholungEntschieden } }
        weg.forEach { melder.rueckholungErledigt(it) }
        neu.forEach { melder.rueckholung(it) }
        return true
    }

    /**
     * Der Eigentümer hat die Zahl verglichen und gibt frei. Danach ist die Zeile aus [rueckholungen] weg, das Fenster zeigt das
     * Ergebnis noch aus dem, was es sich gemerkt hat.
     */
    suspend fun rueckholungFreigeben(nummer: Long): Rueckholausgang = rueckholungEntscheiden(nummer) { b, a -> b.rueckholungFreigeben(a) }

    /** Nimmt auch eine Freigabe zurück, deren Bestätigung verloren ging, solange das neue Handy sie noch nicht eingelöst hat. */
    suspend fun rueckholungAblehnen(nummer: Long): Rueckholausgang = rueckholungEntscheiden(nummer) { b, a -> b.rueckholungAblehnen(a.nummer) }

    private suspend fun rueckholungEntscheiden(nummer: Long, tun: (Brieftraeger, Rueckholanfrage) -> Unit): Rueckholausgang = withContext(Dispatchers.IO) {
        val b = brieftraeger ?: return@withContext Rueckholausgang.FEHLER
        val anfrage = synchronized(this@Zentrale) { rueckholanfragen.firstOrNull { it.nummer == nummer } } ?: return@withContext Rueckholausgang.FEHLER
        val ausgang = try {
            tun(b, anfrage)
            Rueckholausgang.GEKLAPPT
        } catch (e: Exception) {
            if (e is Netzfehler && e.art == Netzfehlerart.ZU_SPAET) Rueckholausgang.ZU_SPAET else Rueckholausgang.FEHLER
        }
        if (ausgang != Rueckholausgang.FEHLER) {
            synchronized(this@Zentrale) {
                rueckholungEntschieden += nummer
                rueckholungen = rueckholungen.filter { it.nummer != nummer }
            }
            melder.rueckholungErledigt(nummer)
        }
        ausgang
    }

    /**
     * Neuer Link für ein neues Handy von [konto]. Ein früherer gilt danach nicht mehr. Wartet schon ein neues Handy,
     * scheitert es mit [RueckholungWartet], und [rueckholungen] zeigt es.
     */
    suspend fun rueckhollinkAnlegen(konto: String): Result<Rueckholstandzeile> = withContext(Dispatchers.IO) {
        val b = brieftraeger ?: return@withContext Result.failure(IllegalStateException())
        versuchen { b.rueckhollinkAnlegen(konto).let { Rueckholstandzeile(it.nummer, Weblink.rueckholung(it.code), it.gueltigBis) } }
            .onFailure { if (it is RueckholungWartet) rueckholungenLadenJetzt(b, melden = false) }
    }

    /** Der offene Link für [konto], den noch niemand geöffnet hat. */
    suspend fun rueckhollink(konto: String): Rueckholstandzeile? = withContext(Dispatchers.IO) {
        runCatching { brieftraeger?.rueckhollink(konto) }.getOrNull()?.let { Rueckholstandzeile(it.nummer, Weblink.rueckholung(it.code), it.gueltigBis) }
    }

    /** Zieht einen verschickten Link zurück. `false` ohne Netz, dann gilt er noch. */
    suspend fun rueckhollinkZurueckziehen(nummer: Long): Boolean = withContext(Dispatchers.IO) {
        val b = brieftraeger ?: return@withContext false
        runCatching { b.rueckholungAblehnen(nummer) }.isSuccess
    }

    /** Neues Handy: Der Mensch hat den Link geöffnet und „Weiter“ getippt. */
    suspend fun rueckholen(code: Rueckholcode): Boolean = withContext(faden) {
        val a = ablage ?: return@withContext false
        if (brieftraeger != null) return@withContext false
        mitmachHinweis = null
        val geklappt = runCatching { Brieftraeger.rueckholen(a, code) }.isSuccess
        if (geklappt) {
            lage = Lage.Rueckholen(code.name)
            rueckholenWarten()
        }
        geklappt
    }

    /** Meldet das neue Handy beim Server und fragt immer wieder nach der Freigabe, wie [mitmachenWarten]. */
    private fun rueckholenWarten() {
        if (wartenAuftrag?.isActive == true) return
        wartenAuftrag = bereich.launch {
            val a = ablage ?: return@launch
            while (lage is Lage.Rueckholen && isActive) {
                val stand = try {
                    withContext(Dispatchers.IO) { Brieftraeger.rueckholenAbholen(a, warten = (lage as? Lage.Rueckholen)?.zahl != null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Kein Netz oder Server weg: später noch einmal, alles bleibt gemerkt.
                    delay(MITMACHEN_PAUSE_MS)
                    continue
                }
                when (stand) {
                    is Rueckholstand.Wartet -> (lage as? Lage.Rueckholen)?.let { lage = it.copy(zahl = stand.zahl) }
                    Rueckholstand.LinkUngueltig -> {
                        mitmachHinweis = R.string.rueckholen_link_ungueltig
                        lage = Lage.Neu
                    }
                    Rueckholstand.Abgelehnt -> {
                        mitmachHinweis = R.string.rueckholen_abgelehnt
                        lage = Lage.Neu
                    }
                    Rueckholstand.Freigegeben -> lage = wiederherstellenLage(a)
                }
            }
        }
    }

    /**
     * Das neue Handy will doch nicht. Kam gerade die Freigabe, geht es damit weiter (wie [mitmachenAbbrechen]), auch wenn beim
     * Einlösen das Netz abriss: Das alte Handy ist dann vielleicht schon abgemeldet.
     */
    fun rueckholenAbbrechen() {
        val auftrag = wartenAuftrag
        lage = Lage.Laedt
        bereich.launch {
            auftrag?.cancel()
            withContext(Dispatchers.IO) { auftrag?.join() }
            val a = ablage ?: return@launch
            if (Brieftraeger.wiederherstellungOffen(a)) {
                lage = wiederherstellenLage(a)
            } else if (Brieftraeger.rueckholenAbbrechen(a)) {
                lage = Lage.Neu
            } else {
                lage = Lage.Rueckholen(Brieftraeger.rueckholenVon(a).orEmpty())
                rueckholenWarten()
            }
        }
    }

    private fun verlaufLesen(b: Brieftraeger) {
        mitmachWort = runCatching { b.mitmachWort() }.getOrDefault(mitmachWort)
        anfrageverlauf = runCatching { b.anfrageverlauf() }.getOrDefault(anfrageverlauf)
    }

    /** Der Eigentümer gibt frei: Die Person bekommt die Einladung und richtet sich von selbst ein. `false`, wenn es nicht ging. */
    suspend fun freigeben(nummer: Long): Boolean = withContext(Dispatchers.IO) {
        val b = brieftraeger ?: return@withContext false
        val anfrage = synchronized(this@Zentrale) { mitmachanfragen.firstOrNull { it.nummer == nummer } } ?: return@withContext false
        if (!inArbeit.add(nummer)) return@withContext false
        anfragen = anfragen.filter { it.nummer != nummer }
        val geklappt = try {
            runCatching { b.freigeben(anfrage) }.isSuccess
        } finally {
            inArbeit.remove(nummer)
        }
        // Ging es nicht (kein Netz), steht die Karte nach dem Laden wieder da.
        if (geklappt) melder.anfrageErledigt(nummer)
        anfragenLadenJetzt(melden = false)
        geklappt
    }

    suspend fun ablehnen(nummer: Long): Boolean = withContext(Dispatchers.IO) {
        val b = brieftraeger ?: return@withContext false
        val anfrage = synchronized(this@Zentrale) { mitmachanfragen.firstOrNull { it.nummer == nummer } } ?: return@withContext false
        if (!inArbeit.add(nummer)) return@withContext false
        anfragen = anfragen.filter { it.nummer != nummer }
        val geklappt = try {
            runCatching { b.ablehnen(anfrage) }.isSuccess
        } finally {
            inArbeit.remove(nummer)
        }
        // Ging es nicht (kein Netz), steht die Karte nach dem Laden wieder da.
        if (geklappt) melder.anfrageErledigt(nummer)
        anfragenLadenJetzt(melden = false)
        geklappt
    }

    /** Neues Handy bittet um Aufnahme. `null` heißt: Die Anfrage ist beim Eigentümer, die App wartet ([Lage.Mitmachen]). */
    suspend fun mitmachen(name: String, email: String, wort: String): Einrichtfehler? = withContext(faden) {
        val a = ablage ?: return@withContext Einrichtfehler.ANDERS
        if (brieftraeger != null) return@withContext null
        // Der Prüfroboter erreicht das Handy des Eigentümers nie, auch wenn er den Knopf doch findet.
        if (testlabor) return@withContext Einrichtfehler.MITMACHEN_AUS
        mitmachHinweis = null
        val ergebnis = withContext(Dispatchers.IO) { versuchen { Brieftraeger.mitmachen(a, mitmachServer, name, email, wort) } }
        if (ergebnis.isSuccess) {
            lage = Lage.Mitmachen(name.trim())
            mitmachenWarten()
        }
        ergebnis.exceptionOrNull()?.let { e ->
            when ((e as? Netzfehler)?.art) {
                Netzfehlerart.UNBEKANNT -> Einrichtfehler.MITMACHEN_AUS
                Netzfehlerart.SPAETER -> Einrichtfehler.MITMACHEN_SPAETER
                Netzfehlerart.WORT -> Einrichtfehler.MITMACHEN_WORT
                else -> fehler(e)
            }
        }
    }

    /** Zieht die eigene Anfrage zurück, zurück zur Startseite. */
    fun mitmachenAbbrechen() {
        val auftrag = wartenAuftrag
        lage = Lage.Laedt
        bereich.launch {
            // Eine laufende Nachfrage lässt sich nicht unterbrechen: abwarten (höchstens 25 Sekunden). Kam gerade die
            // Freigabe und das Konto ist schon angelegt, geht es damit weiter statt mit einem halben Konto.
            auftrag?.cancel()
            withContext(Dispatchers.IO) { auftrag?.join() }
            val a = ablage ?: return@launch
            val b = Brieftraeger.oeffnen(a, anhaenge = anhaenge)
            if (b != null) {
                annehmen(b)
            } else {
                Brieftraeger.mitmachenAbbrechen(a)
                lage = Lage.Neu
            }
        }
    }

    /** Fragt immer wieder nach der Freigabe (je bis 25 Sekunden beim Server), solange die Anfrage offen ist. */
    private fun mitmachenWarten() {
        if (wartenAuftrag?.isActive == true) return
        wartenAuftrag = bereich.launch {
            val a = ablage ?: return@launch
            while (lage is Lage.Mitmachen && isActive) {
                val stand = try {
                    withContext(Dispatchers.IO) { Brieftraeger.mitmachenAbholen(a, warten = true, anhaenge = anhaenge) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Kein Netz oder Server weg: später noch einmal, die Anfrage bleibt gemerkt.
                    delay(MITMACHEN_PAUSE_MS)
                    continue
                }
                when (stand) {
                    Mitmachstand.Wartet -> Unit
                    Mitmachstand.Abgelehnt -> {
                        mitmachHinweis = R.string.mitmachen_abgelehnt
                        lage = Lage.Neu
                    }
                    is Mitmachstand.Fertig -> {
                        val b = stand.brieftraeger
                        b.verlauf.gespraeche().firstOrNull()?.let { offen = it.konto }
                        neueLinie.gespraechGewechselt()
                        annehmen(b)
                        SicherungsDienst.bald(kontext)
                    }
                }
            }
        }
    }

    /** Die App ist zu sehen (Websocket an) oder nicht mehr (Websocket aus, ab M5c kommt dann Push). */
    fun sichtbar(ja: Boolean) {
        sichtbar = ja
        bereich.launch {
            // Nur echtes Weggehen (onStop), nicht jede Pause durch Erlaubnisfrage, Bildauswahl oder Teilen.
            if (!ja) neueLinie.appWarWeg()
            val b = brieftraeger ?: return@launch
            if (ja) {
                b.verbinden()
                b.anstossen()
                if (!tokenGemeldet) pushEinschalten()
                anfragenLaden()
            } else if (!imAnruf) {
                b.trennen()
            }
        }
    }

    // --- Anrufe (seit M9b) -----------------------------------------------------------------------------------

    private fun telefonAnschliessen(b: Brieftraeger) {
        val t = Telefon(kontext, object : Leitung {
            override val eigenesGeraet: Int get() = b.adresse.geraet
            override val eigeneIdentitaet: ByteArray get() = b.eigeneIdentitaet
            override fun identitaet(konto: String) = b.identitaet(konto)
            override fun name(konto: String): String = runCatching { b.verlauf.gespraech(konto).name }.getOrDefault("")
            override fun istKontakt(konto: String): Boolean = b.verlauf.gibtEs(konto) && b.verlauf.gruppe(konto) == null
            override fun senden(konto: String, signal: Anrufsignal, fertig: (Boolean) -> Unit) {
                try {
                    b.anrufSignal(konto, signal, fertig)
                } catch (_: IllegalArgumentException) {
                    fertig(false)
                }
            }
            override fun turn(): List<Iceserver> = try {
                b.turn()?.server.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            override fun vermerken(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long, video: Boolean, zeit: Long) {
                bereich.launch {
                    try {
                        b.anrufVermerken(konto, eingehend, ausgang, dauerMs, video = video, zeit = zeit)
                    } catch (_: Exception) {
                        // bewusst still: etwa der Kontakt ist inzwischen weg, keine Inhalte in Logs (Regel 4)
                    }
                }
            }
            override fun imAnruf(ja: Boolean) {
                imAnruf = ja
                bereich.launch {
                    if (ja) b.verbinden() else if (!sichtbar) b.trennen()
                }
            }
        })
        telefon = t
        b.anrufempfang = Anrufempfang { von, signal, alterMs, identitaet -> t.signal(von, signal, alterMs, identitaet) }
    }

    /**
     * Ruft einen Kontakt an und zeigt den Anrufbildschirm. Das Mikrofon (beim Videoanruf auch die Kamera) hat die
     * Oberfläche schon erlaubt.
     */
    fun anrufen(konto: String, video: Boolean = false) {
        val t = telefon ?: return
        t.anrufen(konto, video)
        AnrufActivity.oeffnen(kontext)
    }

    /** Das Gespräch [konto] ist offen und im Vordergrund: Neues gilt dann als gelesen. */
    fun offen(konto: String?, imVordergrund: Boolean) {
        bereich.launch {
            if (konto != offen) {
                neueLinie.gespraechGewechselt()
                // Wer den Chat verlässt, ohne zu senden, antwortet nicht mehr: sonst käme etwa ein später geteiltes
                // Foto als Antwort an, ohne dass man die Leiste gesehen hat.
                antworten.keys.removeIf { it != konto }
            }
            offen = konto
            vorn = imVordergrund
            lesen()
        }
    }

    /**
     * Gibt dem Menschen hinter [konto] einen eigenen Namen, nur auf diesem Handy (Paket „Personen umbenennen“). Der
     * andere erfährt davon nichts, der Name geht mit in die Sicherung und gilt auch in Gruppen und Benachrichtigungen.
     */
    fun umbenennen(konto: String, name: String) {
        val rein = name.trim()
        if (rein.isEmpty()) return
        bereich.launch {
            try {
                brieftraeger?.umbenennen(konto, rein)
            } catch (_: IllegalArgumentException) {
                // zu lang: bewusst still, das Feld lässt längere Namen ohnehin nicht zu
            }
            lesen()
        }
    }

    /**
     * Ändert den Text der eigenen Nachricht hinter der Blase [schluessel] (Paket „Nachrichten bearbeiten“). Ist sie
     * inzwischen zu alt oder die Gruppe verlassen, bleibt sie, wie sie ist.
     */
    fun bearbeiten(konto: String, schluessel: String, text: String) {
        val rein = text.trim()
        if (rein.isEmpty() || schluessel.length != 32) return
        val kennung = runCatching { Nachrichtenkennung(ByteArray(16) { schluessel.substring(it * 2, it * 2 + 2).toInt(16).toByte() }) }.getOrNull() ?: return
        bereich.launch {
            try {
                brieftraeger?.bearbeiten(konto, kennung, rein)
            } catch (_: IllegalArgumentException) {
                // zu alt, Gruppe verlassen oder zu lang: bewusst still, die Blase zeigt den alten Text
            }
            lesen()
        }
    }

    /**
     * Markiert die Nachricht hinter der Blase [schluessel] mit [emoji] (Paket „Reaktionen“), leer nimmt die eigene
     * Reaktion weg. Ist die Gruppe inzwischen verlassen, bleibt alles, wie es ist.
     */
    fun reagieren(konto: String, schluessel: String, emoji: String) {
        if (schluessel.length != 32 || !Inhalt.emojiGueltig(emoji)) return
        val kennung = runCatching { Nachrichtenkennung(ByteArray(16) { schluessel.substring(it * 2, it * 2 + 2).toInt(16).toByte() }) }.getOrNull() ?: return
        bereich.launch {
            try {
                brieftraeger?.reagieren(konto, kennung, emoji)
            } catch (_: IllegalArgumentException) {
                // Gruppe verlassen, Nachricht nicht mehr da oder zu viele Reaktionen: bewusst still, die Blase zeigt den Stand
            } catch (_: Protokollfehler) {
                // Gemerkte Reaktionen nicht lesbar: still, die Blase zeigt den Stand
            }
            lesen()
        }
    }

    /** Stellt eine Frage zur Abstimmung (Paket „Abstimmungen“), leere Antworten fallen weg. */
    fun abstimmungSenden(konto: String, frage: String, antworten: List<String>, mehrere: Boolean) {
        val rein = antworten.map { it.trim() }.filter { it.isNotEmpty() }
        if (!Inhalt.abstimmungGueltig(frage.trim(), rein)) return
        bereich.launch {
            try {
                brieftraeger?.abstimmungSenden(konto, frage, rein, mehrere)
            } catch (_: IllegalArgumentException) {
                // Gruppe verlassen oder zu lang: bewusst still, die Oberfläche lässt das gar nicht erst zu
            }
            lesen()
        }
    }

    /**
     * Ein Tipp auf Antwort [nummer] der Abstimmung hinter der Blase [schluessel] (Paket „Abstimmungen“). Die neue
     * Auswahl entsteht im Kern aus der gemerkten Stimme, nicht aus dem Bild, so zählen auch schnelle Tipps nacheinander.
     */
    fun abstimmen(schluessel: String, nummer: Int) {
        val (konto, kennung) = kennungen[schluessel] ?: return
        bereich.launch {
            try {
                brieftraeger?.antwortAntippen(konto, kennung, nummer)
            } catch (_: IllegalArgumentException) {
                // inzwischen beendet oder Gruppe verlassen: bewusst still, die Blase zeigt den Stand
            } catch (_: Protokollfehler) {
                // Gemerkte Stimmen nicht lesbar: still, die Blase zeigt den Stand
            }
            lesen()
        }
    }

    /**
     * Bearbeitet die eigene Abstimmung hinter der Blase [schluessel] (Paket „Abstimmung bearbeiten“): Sie kommt unten
     * neu, die alte verschwindet, alle stimmen neu ab.
     */
    fun abstimmungBearbeiten(schluessel: String, frage: String, antworten: List<String>, mehrere: Boolean) {
        val (konto, kennung) = kennungen[schluessel] ?: return
        bereich.launch {
            try {
                brieftraeger?.abstimmungBearbeiten(konto, kennung, frage, antworten, mehrere)
            } catch (_: IllegalArgumentException) {
                // inzwischen beendet oder Gruppe verlassen: bewusst still, die Blase zeigt den Stand
            } catch (_: Protokollfehler) {
                // Gemerkte Abstimmung nicht lesbar: still, die Blase zeigt den Stand
            }
            lesen()
        }
    }

    /** Beendet die eigene Abstimmung hinter der Blase [schluessel] (Paket „Abstimmungen“). */
    fun abstimmungBeenden(schluessel: String) {
        val (konto, kennung) = kennungen[schluessel] ?: return
        bereich.launch {
            try {
                brieftraeger?.abstimmungBeenden(konto, kennung)
            } catch (_: IllegalArgumentException) {
                // schon beendet oder Gruppe verlassen: bewusst still
            } catch (_: Protokollfehler) {
                // Gemerkte Abstimmung nicht lesbar: still, die Blase zeigt den Stand
            }
            lesen()
        }
    }

    /**
     * Seit dem Paket „Kontakt teilen“ (Variante A vom 13.12.2026): fragt [wen], ob man ihn an [konto] weitergeben darf.
     * Im Chat mit [konto] steht sofort die eigene Karte „wurde gefragt“, bei Ja geht sie von selbst hinaus.
     */
    fun kontaktTeilen(konto: String, wen: String) {
        bereich.launch {
            try {
                brieftraeger?.kontaktTeilen(konto, wen)
            } catch (_: IllegalArgumentException) {
                // Gruppe, unbekannt oder Schlüssel geändert: bewusst still, die Auswahl bietet nur teilbare Kontakte an
            } catch (_: Protokollfehler) {
                // Gemerkte Karte nicht lesbar: still, der Chat zeigt den Stand
            }
            lesen()
        }
    }

    /**
     * Seit dem Paket „Nachrichten löschen“ (Variante A vom 18.12.2026): löscht die Nachricht hinter [schluessel], mit
     * [fuerAlle] zieht sie die eigene bei allen zurück (Platzhalter), sonst verschwindet sie nur auf diesem Handy.
     */
    fun loeschen(schluessel: String, fuerAlle: Boolean) {
        val (konto, kennung) = kennungen[schluessel] ?: return
        bereich.launch {
            withContext(faden) {
                try {
                    brieftraeger?.loeschen(konto, kennung, fuerAlle)
                } catch (_: IllegalArgumentException) {
                } catch (_: Protokollfehler) {
                } catch (_: java.io.IOException) {
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                }
            }
            lesen()
        }
    }

    /**
     * Seit dem Paket „Weiterleiten“ (Variante A vom 17.12.2026): schickt die Nachricht hinter [schluessel] als neue
     * Nachricht an [an]. [fertig] bekommt `true`, wenn sie im Ausgang liegt, sonst `false` (zu groß, nicht mehr da,
     * Schlüssel geändert).
     */
    fun weiterleiten(schluessel: String, an: String, fertig: (Boolean) -> Unit) {
        val (konto, kennung) = kennungen[schluessel] ?: return fertig(false)
        bereich.launch {
            val ok = withContext(faden) {
                try {
                    brieftraeger?.weiterleiten(konto, kennung, an) != null
                } catch (_: IllegalArgumentException) {
                    false
                } catch (_: Protokollfehler) {
                    false
                } catch (_: java.io.IOException) {
                    false
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    false
                }
            }
            lesen()
            withContext(Dispatchers.Main) { fertig(ok) }
        }
    }

    /** Ja oder Nein auf die Gruppeneinladung hinter der Blase [schluessel] (Paket „Gruppeneinladung“). */
    fun einladungAntworten(schluessel: String, ja: Boolean) {
        val (konto, kennung) = kennungen[schluessel] ?: return
        bereich.launch {
            try {
                brieftraeger?.einladungAntworten(konto, kennung, ja)
            } catch (_: IllegalArgumentException) {
                // schon beantwortet oder abgelaufen: bewusst still, die Blase zeigt den Stand
            } catch (_: Protokollfehler) {
                // Gemerkte Einladung nicht lesbar: still, die Blase zeigt den Stand
            }
            lesen()
        }
    }

    /** Ja oder Nein auf die Frage hinter der Blase [schluessel] (Paket „Kontakt teilen“). */
    fun kontaktAntworten(schluessel: String, ja: Boolean) {
        val (konto, kennung) = kennungen[schluessel] ?: return
        bereich.launch {
            try {
                brieftraeger?.kontaktAntworten(konto, kennung, ja)
            } catch (_: IllegalArgumentException) {
                // schon beantwortet oder abgelaufen: bewusst still, die Blase zeigt den Stand
            } catch (_: Protokollfehler) {
                // Gemerkte Frage nicht lesbar: still, die Blase zeigt den Stand
            }
            lesen()
        }
    }

    /**
     * Fügt den Menschen von der Karte hinter der Blase [schluessel] hinzu (Paket „Kontakt teilen“), wie über einen
     * Link. Liefert sein Konto, `null`, wenn es nicht ging.
     */
    suspend fun kontaktkarteHinzufuegen(schluessel: String): String? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        val (konto, kennung) = kennungen[schluessel] ?: return@withContext null
        val code = runCatching { b.verlauf.nachricht(konto, kennung)?.kontakt?.code }.getOrNull() ?: return@withContext null
        if (kontaktPruefen(code) != null) return@withContext null
        val ergebnis = runCatching { b.kontaktkarteHinzufuegen(konto, kennung) }.getOrNull()
        lesen()
        ergebnis
    }

    /**
     * Seit dem Paket „Antworten“: worauf man je Gespräch gerade antwortet (Schlüssel der Blase), nur im Arbeitsspeicher.
     * Die nächste Nachricht in dieses Gespräch, ob Text, Foto, Sprachnachricht oder Datei, antwortet darauf.
     */
    private val antworten = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Antworten auf die Nachricht hinter der Blase [schluessel] in [konto], `null` bricht ab. */
    fun antworten(konto: String, schluessel: String?) {
        if (schluessel == null) antworten.remove(konto) else antworten[konto] = schluessel
        bereich.launch { lesen() }
    }

    /**
     * Sendet mit der Antwort für [konto], wenn es das Original noch gibt und sich darauf antworten lässt. Die Antwort
     * wird vorher in einem Schritt herausgenommen, so trägt sie nur eine Nachricht, auch wenn gleichzeitig etwas
     * anderes gesendet wird. Scheitert [senden], kommt sie zurück, außer man hat inzwischen eine neue gewählt.
     */
    private inline fun <T> mitAntwort(b: Brieftraeger, konto: String, senden: (Nachrichtenkennung?) -> T): T {
        val schluessel = antworten.remove(konto)
        val kennung = schluessel?.let(::kennungAus)?.takeIf { k -> b.verlauf.nachricht(konto, k)?.let(b::kannAntworten) == true }
        try {
            return senden(kennung)
        } catch (e: Exception) {
            if (kennung != null) antworten.putIfAbsent(konto, schluessel)
            throw e
        }
    }

    private fun kennungAus(schluessel: String): Nachrichtenkennung? = if (schluessel.length != 32) {
        null
    } else {
        runCatching { Nachrichtenkennung(ByteArray(16) { schluessel.substring(it * 2, it * 2 + 2).toInt(16).toByte() }) }.getOrNull()
    }

    fun schreiben(konto: String, text: String) {
        val rein = text.trim()
        if (rein.isEmpty()) return
        bereich.launch {
            try {
                brieftraeger?.let { b ->
                    val n = mitAntwort(b, konto) { b.schreiben(konto, rein, it) }
                    vorschauHolen(b, konto, n.kennung, rein)
                }
            } catch (_: IllegalArgumentException) {
                // etwa zu lang (über 64 KB), die Oberfläche lässt das gar nicht erst zu
            }
            lesen()
        }
    }

    /**
     * Antwort aus einer Benachrichtigung (Paket „Android Auto“: gesprochen im Auto oder getippt in der Leiste). Geht
     * wie geschrieben in den Ausgang, ein Auftrag mit Netz ([NachholDienst]) sorgt dafür, dass sie auch hinausgeht,
     * wenn Android den Prozess gleich danach einfriert. Danach gilt das Gespräch als gelesen, wie bei Signal, aber nur,
     * wenn seit der gezeigten Nachricht [bis] nichts Neues kam. Der Prozess kann gerade erst gestartet sein, deshalb
     * wird auf die Ablage gewartet. Ging nichts hinaus, zeigt der Melder die Benachrichtigung neu, sonst dreht die
     * Leiste weiter. [fertig] kommt immer.
     */
    fun antworten(konto: String, bis: String, text: String, fertig: () -> Unit) {
        val rein = text.trim()
        bereich.launch {
            var erledigt = false
            try {
                val b = bereitesGespraech(konto) ?: return@launch
                if (rein.isEmpty()) return@launch
                b.schreiben(konto, rein)
                // Ab hier liegt die Antwort im Ausgang: Scheitert nur noch „gelesen“, darf die Benachrichtigung
                // nicht neu erscheinen, sonst wird die Antwort womöglich noch einmal gesprochen.
                erledigt = true
                NachholDienst.planen(kontext)
                bisGelesen(b, konto, bis)
                lesen()
            } catch (_: Exception) {
                // bewusst still: etwa Gruppe verlassen oder zu lang, keine Inhalte in Logs (Regel 4)
            } finally {
                if (!erledigt) melder.erneuern(konto)
                fertig()
            }
        }
    }

    /** „Gelesen“ an einer Benachrichtigung (Android Auto), nur bis zur gezeigten Nachricht [bis]. [fertig] kommt immer. */
    fun gelesenMelden(konto: String, bis: String, fertig: () -> Unit) {
        bereich.launch {
            var erledigt = false
            try {
                val b = bereitesGespraech(konto) ?: return@launch
                bisGelesen(b, konto, bis)
                erledigt = true
                lesen()
            } catch (_: Exception) {
                // bewusst still: beim nächsten Öffnen wieder versucht, keine Inhalte in Logs (Regel 4)
            } finally {
                // Seit „Gelesen“ im Auto ein Knopf ist: Ging es nicht, die Benachrichtigung still neu zeigen, sonst
                // sieht der Knopf aus, als tue er nichts.
                if (!erledigt) melder.erneuern(konto)
                fertig()
            }
        }
    }

    /**
     * Meldet „gelesen“ nur, wenn die neueste ungelesene Nachricht die ist, die in der Benachrichtigung stand. Kam
     * inzwischen eine neue, bleibt alles ungelesen, und die neue Benachrichtigung liest das Auto noch vor.
     */
    private fun bisGelesen(b: Brieftraeger, konto: String, bis: String) {
        val neueste = b.verlauf.nachrichten(konto).lastOrNull { it.richtung == Richtung.EIN && it.zustand == Zustand.NEU } ?: return
        if (neueste.kennung.toString() == bis) b.gelesen(konto)
    }

    private suspend fun bereitesGespraech(konto: String): Brieftraeger? {
        if (withTimeoutOrNull(WARTEN_MS) { bereit.await() } == null) return null
        return brieftraeger?.takeIf { it.verlauf.gibtEs(konto) }
    }

    /**
     * Schickt ein Foto, das schon verkleinert und ohne Metadaten ist ([Foto.ausAuswahl], [Foto.ausKamera]).
     * Wie Text geht es ohne Internet in den Ausgang und später von selbst hinaus.
     */
    fun fotoSenden(konto: String, jpeg: ByteArray) = fotosSenden(konto, listOf(jpeg))

    /**
     * Schickt mehrere Fotos auf einmal (Paket „Mehrere Fotos“), genau in dieser Reihenfolge: jedes ist ein eigener
     * Anhang, wie bei Signal, so bleibt das Format unverändert und ältere Fassungen zeigen sie auch.
     * [text] ist die Bildunterschrift, sie steht unter dem letzten Foto. Geht gerade dieses nicht hinaus, folgt der Text
     * als eigene Nachricht, damit er nicht verloren geht.
     */
    fun fotosSenden(konto: String, jpegs: List<ByteArray>, text: String = "") {
        if (jpegs.isEmpty()) return
        bereich.launch {
            // Antwortet man gerade, antwortet nur das erste Foto, das wirklich hinausgeht, die anderen folgen ihm.
            var beantwortet = false
            var beschriftet = false
            for ((nummer, jpeg) in jpegs.withIndex()) {
                val beschriftung = text.trim().takeIf { nummer == jpegs.lastIndex && it.isNotEmpty() }
                try {
                    val b = brieftraeger ?: continue
                    val senden: (Nachrichtenkennung?) -> Unit = { antwort ->
                        b.anhangSenden(konto, ByteArrayInputStream(jpeg), jpeg.size.toLong(), Foto.ART, text = beschriftung, antwortAuf = antwort)
                    }
                    if (beantwortet) senden(null) else mitAntwort(b, konto, senden)
                    beantwortet = true
                    if (beschriftung != null) beschriftet = true
                } catch (_: Exception) {
                    // bewusst still: etwa Speicher voll, keine Inhalte in Logs (Regel 4)
                }
            }
            if (!beschriftet) schreiben(konto, text)
            lesen()
        }
    }

    /**
     * Das Foto hinter der Blase [schluessel], längste Kante höchstens [kante]. Geprüft entschlüsselt (Prüfsumme und
     * MAC im Kern), gelesen auf einem Faden für Bilder. Kleine Fassungen für die Blasen bleiben im Arbeitsspeicher.
     * `null`, wenn es (noch) nicht da ist oder sich nicht lesen lässt.
     */
    suspend fun foto(schluessel: String, kante: Int): Bitmap? {
        val merken = kante <= VORSCHAU_KANTE
        if (merken) vorschauen.get("$schluessel/$kante")?.let { return it }
        val bytes = anhangBytes(schluessel) ?: return null
        val bild = withContext(Dispatchers.Default) {
            try {
                Foto.zeigen(bytes, kante)
            } catch (_: Exception) {
                null
            } finally {
                bytes.fill(0)
            }
        } ?: return null
        if (merken) vorschauen.put("$schluessel/$kante", bild)
        return bild
    }

    /** Wie [foto], aber nur, was schon im Arbeitsspeicher liegt, ohne zu warten (geht von jedem Faden). */
    fun fotoSofort(schluessel: String, kante: Int): Bitmap? = vorschauen.get("$schluessel/$kante")

    /**
     * Das erste Bild der Videonotiz hinter [schluessel] (Paket „Videonotizen“), geprüft entschlüsselt, nur im
     * Arbeitsspeicher und dort gemerkt wie die Vorschauen der Fotos.
     */
    suspend fun videobild(schluessel: String): Bitmap? {
        val merken = "$schluessel/video"
        vorschauen.get(merken)?.let { return it }
        val bytes = anhangBytes(schluessel) ?: return null
        val bild = withContext(Dispatchers.Default) {
            try {
                Videobild.erstes(bytes, VIDEOBILD_KANTE)
            } finally {
                bytes.fill(0)
            }
        } ?: return null
        vorschauen.put(merken, bild)
        return bild
    }

    /** Wie [videobild], aber nur aus dem Arbeitsspeicher, ohne zu warten. */
    fun videobildSofort(schluessel: String): Bitmap? = vorschauen.get("$schluessel/video")

    /**
     * Schickt eine Sprachnachricht ([Sprache.ART], seit M6c), aufgenommen von der
     * [de.m3n5ch.rohrpost.sprache.Sprechstelle]. Überschreibt [aac] danach, wie Text geht sie ohne Internet in
     * den Ausgang. `true` heißt im Ausgang, `false` heißt nicht angenommen (etwa Speicher voll), dann behält die
     * Oberfläche die Vorschau und sagt es, statt die Aufnahme still zu verlieren.
     */
    suspend fun spracheSenden(konto: String, aac: ByteArray, dauerMs: Long, video: Boolean = false): Boolean = withContext(faden) {
        val b = brieftraeger
        val geklappt = if (b == null) {
            false
        } else {
            try {
                // Die Antwort geht erst verloren, wenn die Sprach- oder Videonotiz wirklich im Ausgang ist. Seit dem Paket
                // „Videonotizen“ ebenso eine Videonotiz (MP4 ohne Dateinamen).
                mitAntwort(b, konto) { b.anhangSenden(konto, ByteArrayInputStream(aac), aac.size.toLong(), if (video) Video.ART else Sprache.ART, dauerMs = dauerMs, antwortAuf = it) }
                true
            } catch (_: Exception) {
                // ohne Einzelheiten, keine Inhalte in Logs (Regel 4)
                vermerken(Zustellereignis.SENDEN_GESCHEITERT)
                false
            }
        }
        aac.fill(0)
        // Ist sie im Ausgang, darf nichts danach sie als „nicht gesendet“ melden, sonst ginge sie zweimal hinaus.
        if (geklappt) {
            try {
                lesen()
            } catch (_: Exception) {
                // bewusst still, das nächste Lesen holt es nach (Regel 4)
            }
        }
        geklappt
    }

    /**
     * Schickt eine Datei (seit M6d) aus dem Dateidialog oder aus „Teilen“, unverändert und mit ihrem Namen. Sie
     * wird beim Lesen gleich verschlüsselt in die Ablage geschrieben, Klartext liegt nie auf der Platte. Wie Text
     * geht sie ohne Internet in den Ausgang. Gelesen wird auf dem Faden der Zentrale, damit nichts dazwischenkommt.
     * `null` heißt geklappt, sonst was der Mensch erfahren soll.
     */
    suspend fun dateiSenden(konto: String, stueck: Stueck): Dateihinweis? = withContext(faden) {
        val b = brieftraeger ?: return@withContext Dateihinweis.NICHT_LESBAR
        val aufloeser = kontext.contentResolver
        val groesse = Dateien.zaehlen(aufloeser, stueck, Brieftraeger.SENDEN_MAX) ?: return@withContext Dateihinweis.NICHT_LESBAR
        if (groesse > Brieftraeger.SENDEN_MAX) return@withContext Dateihinweis.ZU_GROSS
        val ergebnis = try {
            val ein = aufloeser.openInputStream(stueck.uri) ?: return@withContext Dateihinweis.NICHT_LESBAR
            ein.use { e -> mitAntwort(b, konto) { b.anhangSenden(konto, e, groesse, stueck.art, stueck.name, antwortAuf = it) } }
            null
        } catch (_: Exception) {
            // bewusst ohne Einzelheiten: Datei verschwunden, Größe falsch gemeldet, Speicher voll (Regel 4)
            vermerken(Zustellereignis.SENDEN_GESCHEITERT)
            Dateihinweis.NICHT_LESBAR
        }
        lesen()
        ergebnis
    }

    /**
     * Ein geteiltes Bild als Foto (verkleinert, ohne Metadaten wie Ort und Kamera, seit M6d). Lässt es sich nicht
     * als Bild lesen, geht es als Datei.
     */
    suspend fun geteiltesFotoSenden(konto: String, stueck: Stueck): Dateihinweis? {
        val jpeg = withContext(Dispatchers.Default) {
            try {
                Foto.ausAuswahl(kontext, stueck.uri)
            } catch (_: Exception) {
                null
            }
        } ?: return dateiSenden(konto, stueck)
        fotoSenden(konto, jpeg)
        return null
    }

    /**
     * Legt die Datei hinter der Blase [schluessel] dort ab, wo der Mensch sie im Dateidialog hinlegen wollte
     * ([ziel]). Geprüft entschlüsselt (Prüfsumme und MAC im Kern), gestreamt, nie ganz im Arbeitsspeicher.
     * Scheitert das, löscht Rohrpost die angefangene Datei wieder. `true` heißt gespeichert.
     */
    suspend fun dateiSpeichern(schluessel: String, ziel: Uri): Boolean = withContext(faden) {
        val b = brieftraeger ?: return@withContext false
        val (konto, kennung) = kennungen[schluessel] ?: return@withContext false
        val aufloeser = kontext.contentResolver
        try {
            val aus = aufloeser.openOutputStream(ziel, "wt") ?: throw IllegalStateException()
            aus.use { b.anhangOeffnen(konto, kennung, it) }
            true
        } catch (_: Exception) {
            try {
                DocumentsContract.deleteDocument(aufloeser, ziel)
            } catch (_: Exception) {
                // Manche Orte lassen nicht löschen, dann bleibt eine unvollständige Datei (ohne Inhalt in Logs)
            }
            false
        }
    }

    /**
     * Nimmt an, was über „Teilen“ kam ([Intent.ACTION_SEND], [Intent.ACTION_SEND_MULTIPLE]). Nur Adressen, die
     * Rohrpost lesen darf ([de.m3n5ch.rohrpost.datei.Datei.erlaubt]), Name und Größe fragt es Android, den Inhalt
     * liest es erst beim Senden.
     */
    fun teilen(intent: Intent) {
        val (adressen, text) = Dateien.geteilt(intent) ?: return
        // Seit M8c: Ein geteilter Kontaktlink ist keine Nachricht, sondern ein Angebot zum Hinzufügen.
        if (adressen.isEmpty() && text != null) {
            // Seit dem Paket „Einladung als Link“ auch eine Einladung, wie beim Antippen nur ein Angebot.
            rueckholungFinden(text)?.let { rueckholAngebot = it; return }
            einladungFinden(text)?.let { einladungAngebot = it; return }
            kontaktLesen(text)?.let { kontaktAngebot = it; return }
        }
        bereich.launch(Dispatchers.IO) {
            val alle = adressen.mapNotNull { uri: Uri -> Dateien.lesen(kontext, uri) }
            // Schon bei der Annahme abweisen, was Android als zu groß meldet (Fotos werden ohnehin verkleinert).
            val (zuGross, dateien) = alle.partition { !it.alsFoto && (it.groesse ?: 0) > Brieftraeger.SENDEN_MAX }
            val g = Geteiltes(dateien, text, zuGross.size)
            geteilt = if (g.leer) null else g
        }
    }

    /** Das Geteilte ist geschickt oder verworfen. */
    fun geteiltErledigt() {
        geteilt = null
    }

    /**
     * Die Auswahl von Android für den Anhang hinter der Blase [schluessel], oder `null`, wenn er nicht auf dem Handy
     * liegt. Rohrpost selbst steht nicht zur Wahl, dafür gibt es „Weiterleiten“.
     */
    suspend fun teilen(schluessel: String): Intent? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        val (konto, kennung) = kennungen[schluessel] ?: return@withContext null
        val n = b.verlauf.nachricht(konto, kennung) ?: return@withContext null
        val anhang = n.anhang?.takeIf { it.stand == Anhangsstand.DA } ?: return@withContext null
        val art = Datei.art(anhang.art)
        val name = Datei.name(anhang.name)
            ?: Galerie.dateiname(n.eingang, schluessel.filter(Char::isLetterOrDigit).takeLast(8), MimeTypeMap.getSingleton().getExtensionFromMimeType(art) ?: "bin")
        val marke = teilregister.eintragen(Teilstueck(konto, kennung, name, art, anhang.groesse))
        val uri = Teilanbieter.adresse(kontext, marke, name)
        val senden = Intent(Intent.ACTION_SEND).setType(art)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        senden.clipData = ClipData.newRawUri(name, uri)
        Intent.createChooser(senden, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(kontext, RohrpostActivity::class.java)))
    }

    /** Schreibt den Klartext für [Teilanbieter]. Läuft auf dessen Faden, damit die Zustellung nicht wartet. */
    fun teilSchreiben(stueck: Teilstueck, ausgabe: OutputStream) {
        val b = brieftraeger ?: throw IllegalStateException()
        // Eine inzwischen gelöschte Nachricht gibt nichts mehr her, auch wenn ihre Datei noch auf das Senden wartet.
        b.verlauf.nachricht(stueck.konto, stueck.kennung)?.anhang ?: throw IllegalStateException()
        b.anhangOeffnen(stueck.konto, stueck.kennung, ausgabe)
    }

    /**
     * Der Anhang hinter der Blase [schluessel], geprüft entschlüsselt (Prüfsumme und MAC im Kern). Nur im
     * Arbeitsspeicher, wer ihn bekommt, überschreibt ihn nach Gebrauch. `null`, wenn er (noch) nicht da ist.
     */
    suspend fun anhangBytes(schluessel: String): ByteArray? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        val (konto, kennung) = kennungen[schluessel] ?: return@withContext null
        try {
            b.anhangBytes(konto, kennung)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Seit dem Paket „Angehört“: Die eingehende Sprachnachricht hinter [schluessel] spielt. Der Kern merkt sie als
     * angehört und sagt es dem Absender (nur einmal, eigene Sprachnachrichten lässt er aus), der Beobachter liest neu.
     */
    fun angehoert(schluessel: String) {
        bereich.launch {
            val (konto, kennung) = kennungen[schluessel] ?: return@launch
            try {
                brieftraeger?.angehoert(konto, kennung)
            } catch (_: Exception) {
                // bewusst still: keine Inhalte in Logs (Regel 4), beim nächsten Abspielen wieder versucht
            }
        }
    }

    /** Ein großer Anhang, der nicht von selbst kam, oder einer, dessen Laden scheiterte, jetzt laden. */
    fun anhangLaden(schluessel: String) {
        bereich.launch {
            val (konto, kennung) = kennungen[schluessel] ?: return@launch
            try {
                brieftraeger?.anhangLaden(konto, kennung)
            } catch (_: Exception) {
                // bewusst still (Regel 4), der Briefträger versucht es selbst wieder
            }
        }
    }

    // --- Pixel-Abschrift (Paket „Pixel-Abschrift“, Wunsch des Eigentümers vom 16.12.2026) ------------------------

    /** Eine eingehende Sprachnachricht, die noch abgeschrieben werden soll. */
    private class Abschriftposten(val schluessel: String, val konto: String, val kennung: Nachrichtenkennung)

    private val pixel = Pixelabschrift()

    /** Ob das Handy die eingebaute Abschrift bietet, `null` solange nicht geprüft. Ohne sie bleibt alles beim Alten. */
    @Volatile private var pixelBereit: Boolean? = null
        set(wert) {
            field = wert
            pixelStand = wert
        }

    /** Für die Einstellungen („Abschrift: verfügbar / nicht verfügbar“): wie [pixelBereit], aber beobachtbar. `null` heißt „wird geprüft“. */
    var pixelStand: Boolean? by mutableStateOf(null)
        private set

    /** Warum die Abschrift fehlt (siehe [Pixelabschrift.grund]), leer wenn sie da ist. Nur für die Auskunft in den Einstellungen. */
    var pixelGrund: String by mutableStateOf("")
        private set

    /** Ob gerade das Sprachmodell eingerichtet (von Google geladen) wird, für die Einstellungen. */
    var pixelLaedt: Boolean by mutableStateOf(false)
        private set

    /**
     * Knopf „Abschrift einrichten“: stößt Googles Download des Sprachmodells an (nur auf Tipp, nie von selbst) und
     * schreibt danach wartende Sprachnachrichten ab.
     */
    fun pixelEinrichten() {
        if (pixelLaedt) return
        pixelLaedt = true
        pixelFortschritt = null
        pixelDownload = bereich.launch {
            try {
                val bereit = pixel.einrichten { geladen, gesamt -> pixelFortschritt = geladen to gesamt }
                pixelGrund = pixel.grund
                pixelBereit = bereit
                if (bereit) {
                    lesen()
                    abschriftAnstossen()
                }
            } finally {
                pixelLaedt = false
                pixelFortschritt = null
            }
        }
    }

    /** Knopf „Abbrechen“ beim Laden: bricht das Warten ab, der Knopf „Abschrift einrichten“ ist gleich wieder da. */
    fun pixelEinrichtenAbbrechen() {
        pixelDownload?.cancel()
        pixelDownload = null
        pixelLaedt = false
        pixelFortschritt = null
        if (pixelBereit != true) pixelGrund = "NICHT_GELADEN"
    }

    /** Wie viele Bytes Google schon geladen hat und wie viele es insgesamt sind, `null` solange unbekannt. */
    var pixelFortschritt: Pair<Long, Long>? by mutableStateOf(null)
        private set

    private var pixelDownload: Job? = null

    /** Sprachnachrichten, die der Mensch per „Abschreiben“ angetippt hat (auch ältere als [ABSCHRIFT_ALTER_MS]), bis fertig oder gescheitert. */
    private val abschriftWunsch = LinkedHashSet<String>()

    /** Ein „nein“ gilt nur bis hierher (die Erkennung kann gerade erst eingerichtet werden), ein „ja“ bleibt. */
    private var pixelNeuPruefenAb = 0L

    /** Die Einstellungen wollen es sicher wissen: der nächste Durchgang fragt das Handy, auch nach einem „ja“. */
    private var pixelErzwingen = false

    /** Abgeschriebenes aus der Ablage (`app/pixelabschrift/…`), leer heißt „nichts zu verstehen“. Nur auf dem Faden der Zentrale. */
    private var abschriften: HashMap<String, String>? = null

    /** In diesem Prozess gescheitert, damit nicht jede Änderung es wieder versucht (und keine Meldung wartet). */
    private val abschriftGescheitert = HashSet<String>()
    private var abschriftLaeuft = false
    private var abschriftNochmal = false
    private var abschriftFrist: Job? = null
    private var abschriftFristBis = 0L

    private fun abschriften(a: Ablage): HashMap<String, String> = abschriften ?: HashMap<String, String>().also { m ->
        for (k in a.schluessel(ABSCHRIFT)) a.lesen(k)?.let { m[k] = String(it, Charsets.UTF_8) }
        abschriften = m
    }

    private fun abschriftSchluessel(konto: String, n: Nachricht) = "$ABSCHRIFT$konto/${n.kennung}"

    /** Eine eingehende Sprachnachricht, jung genug, dass sich das Abschreiben lohnt (ältere bleiben ohne Text). */
    private fun abschreibbar(n: Nachricht, jetzt: Long): Boolean = eingehendeSprache(n) && jetzt - n.eingang <= ABSCHRIFT_ALTER_MS

    private fun eingehendeSprache(n: Nachricht): Boolean {
        val anhang = n.anhang ?: return false
        return n.richtung == Richtung.EIN && n.art == Nachrichtenart.ANHANG && Sprache.istSprache(anhang.art, anhang.name)
    }

    // --- Versuch „Abschrift erproben“ (Android statt ML Kit, nur für den Eigentümer) -----------------------

    /** Ein Vergleich: [bisher] ist der gespeicherte Text von ML Kit, [neu] der von Android. Nur im Arbeitsspeicher. */
    class Probeabschrift(val nummer: Int, val tempo: Int, val bisher: String?, val neu: String?, val fehler: String?, val befund: String? = null)

    var probeabschriften: List<Probeabschrift> by mutableStateOf(emptyList())
        private set
    var probeabschriftLaeuft: Boolean by mutableStateOf(false)
        private set

    private var probeabschriftJob: Job? = null

    /** Schreibt die drei neuesten eingehenden Sprachnachrichten mit Android ab. Speichert und sendet nichts. */
    fun abschriftErproben() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || probeabschriftLaeuft) return
        probeabschriftLaeuft = true
        probeabschriften = emptyList()
        probeabschriftJob = bereich.launch {
            try {
                val b = brieftraeger ?: return@launch
                val a = ablage ?: return@launch
                val android = Androidabschrift(kontext)
                if (!android.verfuegbar()) {
                    probeabschriften = listOf(Probeabschrift(1, 1, null, null, "keine Erkennung auf diesem Handy"))
                    return@launch
                }
                val neueste = b.verlauf.gespraeche()
                    .flatMap { g -> b.verlauf.nachrichten(g.konto, ZULETZT).map { g.konto to it } }
                    .filter { (_, n) -> eingehendeSprache(n) && n.anhang?.stand == Anhangsstand.DA }
                    .sortedByDescending { (_, n) -> n.eingang }
                    .take(3)
                for ((i, posten) in neueste.withIndex()) {
                    val (konto, n) = posten
                    val bisher = abschriften(a)[abschriftSchluessel(konto, n)]
                    // Sprechtempo ist bekannt vollständig, geprüft wird, ob es auch schneller geht.
                    for (tempo in listOf(2, 3)) {
                        probeabschriften = probeabschriften + try {
                            val bytes = checkNotNull(b.anhangBytes(konto, n.kennung))
                            try {
                                val anfang = System.currentTimeMillis()
                                val e = wach { android.abschreiben(bytes, tempo) }
                                val dauer = (System.currentTimeMillis() - anfang) / 1000
                                val ende = e.abbruch?.let { "Abbruch mit Fehler $it" } ?: "zu Ende"
                                val befund = "${e.sekunden} s Ton in $dauer s, ${woerter(e.text)} Wörter (bisher ${woerter(bisher)}), $ende"
                                Probeabschrift(i + 1, tempo, bisher, e.text, null, befund)
                            } finally {
                                bytes.fill(0)
                            }
                        } catch (e: Androidabschrift.Fehler) {
                            Probeabschrift(i + 1, tempo, bisher, null, "Fehler " + e.code)
                        } catch (_: TimeoutCancellationException) {
                            Probeabschrift(i + 1, tempo, bisher, null, "keine Antwort")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Probeabschrift(i + 1, tempo, bisher, null, e.javaClass.simpleName)
                        }
                    }
                }
                if (neueste.isEmpty()) probeabschriften = listOf(Probeabschrift(1, 1, null, null, "keine Sprachnachricht da"))
            } finally {
                probeabschriftLaeuft = false
            }
        }
    }

    private fun woerter(text: String?): Int = text?.split(Regex("\\s+"))?.count { w -> w.any(Char::isLetterOrDigit) } ?: 0

    /** Beim Verlassen der Seite: die Texte fallen aus dem Arbeitsspeicher. */
    fun probeabschriftenVergessen() {
        // Ein laufender Vergleich endet mit, sonst kämen danach wieder Texte in den Arbeitsspeicher.
        probeabschriftJob?.cancel()
        probeabschriften = emptyList()
    }

    /**
     * „Abschreiben“ unter einer Sprachnachricht ohne Text (auch eine alte): Merkt sie vor und stößt die Abschrift an.
     * Tut nichts, wenn das Handy die Abschrift nicht bietet. Nur auf dem Faden der Zentrale.
     */
    fun abschreiben(konto: String, kennung: String) {
        bereich.launch {
            if (pixelBereit != true) return@launch
            val k = kennungAus(kennung) ?: return@launch
            val n = brieftraeger?.verlauf?.nachricht(konto, k) ?: return@launch
            if (!eingehendeSprache(n)) return@launch
            val schluessel = abschriftSchluessel(konto, n)
            abschriftGescheitert.remove(schluessel)
            abschriftWunsch.add(schluessel)
            ablage?.let { a ->
                if (abschriften(a).remove(schluessel) != null) a.uebernehmen(mapOf(schluessel to null))
            }
            lesen()
            abschriftAnstossen()
        }
    }

    /** Die Einstellungen fragen nach: prüft das Handy jetzt (ein früheres „nein“ gilt nicht mehr). Lädt nie ein Modell. */
    fun abschriftPruefen() {
        pixelErzwingen = true
        abschriftAnstossen()
    }

    /**
     * Ob die Benachrichtigung zu dieser Sprachnachricht noch auf ihren Text wartet: höchstens [ABSCHRIFT_WARTEN_MS]
     * nach dem Eingang, damit Android Auto gleich den Text vorliest. Danach (oder wenn es scheitert) kommt sie ohne Text.
     */
    private fun abschriftWartet(konto: String, n: Nachricht, jetzt: Long): Boolean {
        if (pixelBereit != true || n.zustand != Zustand.NEU || !abschreibbar(n, jetzt) || jetzt - n.eingang > ABSCHRIFT_WARTEN_MS) return false
        val stand = n.anhang?.stand
        if (stand != Anhangsstand.DA && stand != Anhangsstand.WARTET) return false
        val a = ablage ?: return false
        val schluessel = abschriftSchluessel(konto, n)
        return schluessel !in abschriften(a) && schluessel !in abschriftGescheitert
    }

    /** Nach Ablauf der Wartezeit noch einmal lesen, damit die Benachrichtigung sicher kommt. */
    private fun abschriftFristSetzen(bis: Long) {
        if (abschriftFrist?.isActive == true && bis >= abschriftFristBis) return
        abschriftFrist?.cancel()
        abschriftFristBis = bis
        val warten = (bis - System.currentTimeMillis()).coerceIn(0, ABSCHRIFT_WARTEN_MS) + 200
        // Ohne Wecksperre schliefe das Handy in der Tasche ein, bevor die Frist abläuft, und die Benachrichtigung käme nie.
        val sperre = (kontext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rohrpost:abschrift-frist")
        abschriftFrist = bereich.launch {
            try {
                sperre?.acquire(warten + 5_000)
                delay(warten)
                // Vor dem Lesen austragen: Wartet dabei eine weitere Sprachnachricht, setzt `meldungen` ihre eigene Frist.
                abschriftFrist = null
                lesen()
            } finally {
                if (sperre?.isHeld == true) sperre.release()
            }
        }
    }

    /**
     * Sucht eingehende Sprachnachrichten der letzten [ABSCHRIFT_ALTER_MS] ohne Text und schreibt sie eine nach der
     * anderen ab, ungelesene zuerst. Den Text merkt die verschlüsselte Ablage (`app/pixelabschrift/<gespräch>/<kennung>`),
     * Benachrichtigung und Chat zeigen ihn. Nicht in der Sicherung, nie im Protokoll. Nur auf dem Faden der Zentrale.
     * Ohne eingebaute Abschrift ([Pixelabschrift.bereit]) geschieht nichts.
     */
    private fun abschriftAnstossen() {
        if (abschriftLaeuft) {
            abschriftNochmal = true
            return
        }
        abschriftLaeuft = true
        bereich.launch {
            try {
                if (pixelErzwingen || (pixelBereit != true && System.currentTimeMillis() >= pixelNeuPruefenAb)) {
                    pixelErzwingen = false
                    pixelBereit = pixel.bereit()
                    pixelGrund = pixel.grund
                    pixelNeuPruefenAb = System.currentTimeMillis() + PIXEL_NEU_PRUEFEN_MS
                    // Jetzt wissen es die Benachrichtigungen: neue Sprachnachrichten warten auf ihren Text.
                    if (pixelBereit == true) lesen()
                }
                if (pixelBereit == true) {
                    val offen = try {
                        abschriftSuchen()
                    } catch (_: Exception) {
                        // bewusst still (Regel 4), die nächste Änderung versucht es wieder
                        abschriftGescheitert.addAll(abschriftWunsch)
                        ArrayDeque()
                    }
                    for (p in offen) abschriftEine(p)
                }
            } finally {
                leise { pixel.freigeben() }
                // Was angetippt, aber nicht abgearbeitet wurde (weg, schon da, Handy kann es nicht mehr), wartet nicht ewig.
                if (!abschriftNochmal) abschriftWunsch.clear()
                abschriftLaeuft = false
                if (abschriftNochmal) {
                    abschriftNochmal = false
                    abschriftAnstossen()
                }
            }
        }
    }

    private fun abschriftSuchen(): ArrayDeque<Abschriftposten> {
        val offen = ArrayDeque<Abschriftposten>()
        val b = brieftraeger ?: return offen
        val a = ablage ?: return offen
        val m = abschriften(a)
        val jetzt = System.currentTimeMillis()
        // Texte zu Nachrichten, die es nicht mehr gibt (gelöscht, abgelaufen, Gespräch weg), fallen weg.
        val verwaist = m.keys.filter { k ->
            val rest = k.removePrefix(ABSCHRIFT)
            val i = rest.lastIndexOf('/')
            val kennung = if (i > 0) kennungAus(rest.substring(i + 1)) else null
            kennung == null || b.verlauf.nachricht(rest.substring(0, i), kennung) == null
        }
        if (verwaist.isNotEmpty()) {
            a.uebernehmen(verwaist.associateWith { null })
            verwaist.forEach { m.remove(it) }
        }
        for (g in b.verlauf.gespraeche()) {
            for (n in b.verlauf.nachrichten(g.konto, ZULETZT)) {
                val schluessel = abschriftSchluessel(g.konto, n)
                if (!abschreibbar(n, jetzt) && !(schluessel in abschriftWunsch && eingehendeSprache(n))) continue
                if (schluessel in m || schluessel in abschriftGescheitert || n.anhang?.stand != Anhangsstand.DA) continue
                // Ungelesene zuerst, auf die wartet vielleicht gerade das Auto.
                if (n.zustand == Zustand.NEU || schluessel in abschriftWunsch) offen.addFirst(Abschriftposten(schluessel, g.konto, n.kennung))
                else offen.addLast(Abschriftposten(schluessel, g.konto, n.kennung))
            }
        }
        return offen
    }

    private suspend fun abschriftEine(p: Abschriftposten) {
        try {
            abschriftEineLos(p)
        } finally {
            abschriftWunsch.remove(p.schluessel)
        }
        try {
            lesen()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // bewusst still, das Abschreiben geht trotzdem weiter
        }
    }

    private suspend fun abschriftEineLos(p: Abschriftposten) {
        try {
            val b = brieftraeger
            val a = ablage
            val bytes = try {
                b?.anhangBytes(p.konto, p.kennung)
            } catch (_: Exception) {
                null
            }
            if (b == null || a == null || bytes == null) {
                abschriftGescheitert.add(p.schluessel)
                vermerken(Zustellereignis.ABSCHRIFT_GESCHEITERT)
            } else {
                val text = try {
                    withContext(Dispatchers.Default) { wach { pixel.abschreiben(bytes) } }
                } finally {
                    bytes.fill(0)
                }
                a.schreiben(p.schluessel, text.orEmpty().toByteArray(Charsets.UTF_8))
                abschriften(a)[p.schluessel] = text.orEmpty()
                // Kein Text heißt: nichts erkannt oder Modell fehlt, das ist kein Erfolg
                vermerken(if (text.isNullOrEmpty()) Zustellereignis.ABSCHRIFT_GESCHEITERT else Zustellereignis.ABSCHRIFT_FERTIG)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // bewusst still (Regel 4): ohne Text bleibt es bei „Sprachnachricht, 12 Sekunden“
            abschriftGescheitert.add(p.schluessel)
            vermerken(Zustellereignis.ABSCHRIFT_GESCHEITERT)
        } catch (_: LinkageError) {
            abschriftGescheitert.add(p.schluessel)
            vermerken(Zustellereignis.ABSCHRIFT_GESCHEITERT)
        }
    }

    /** Hält die CPU wach, solange abgeschrieben wird (auch bei gesperrtem Handy im Auto), höchstens fünf Minuten. */
    private suspend fun <T> wach(arbeit: suspend () -> T): T {
        val sperre = (kontext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rohrpost:abschrift")
        sperre?.acquire(5 * 60_000L)
        try {
            return arbeit()
        } finally {
            if (sperre?.isHeld == true) sperre.release()
        }
    }

    /**
     * Räumt auf, was die frühere Abschrift mit whisper.cpp (bis 0.57) in der Ablage ließ: Modellmarken, Schalter und
     * deren schlechte Texte. Einmalig, die Marke [PIXEL_MARKE] merkt es. Die neuen Texte stehen im selben Ordner.
     */
    private fun abschriftReste() {
        bereich.launch(Dispatchers.IO) {
            val a = ablage ?: return@launch
            try {
                if (a.lesen(PIXEL_MARKE) != null) return@launch
                val weg = a.schluessel("app/abschrift")
                if (weg.isNotEmpty()) a.uebernehmen(weg.associateWith { null })
                a.schreiben(PIXEL_MARKE, ByteArray(0))
            } catch (_: Exception) {
                // bewusst still (Regel 4): der nächste Start versucht es noch einmal
            }
        }
    }

    private fun auffrischen() {
        bereich.launch {
            lesen()
            // Seit dem Paket „Anfragen-Übersicht“: Eine Vorstellung kann eine Anfrage auf „dabei“ setzen.
            if (darfEinladen()) brieftraeger?.let { b -> withContext(Dispatchers.IO) { verlaufLesen(b) } }
            galerieAnstossen()
            abschriftAnstossen()
        }
    }

    // --- Neuigkeiten (Paket „Neuigkeiten“) ------------------------------------------------------------------

    /** Die zuletzt geholten Patchnotes, `null` solange keine geholt sind oder der Reiter aus ist. */
    var neuigkeiten: Neuigkeiten? by mutableStateOf(null)
        private set
    var neuigkeitenLaedt: Boolean by mutableStateOf(false)
        private set
    var neuigkeitenFehler: Boolean by mutableStateOf(false)
        private set

    private val neuigkeitenLaufen = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun neuigkeitenAn(): Boolean = ablage?.lesen(NEUIGKEITEN_AN) != null

    private fun neuigkeitenAusgeblendet(): Set<String> =
        ablage?.lesen(NEUIGKEITEN_AUS)?.decodeToString()?.lines()?.filter { it.isNotBlank() }?.toSet() ?: emptySet()

    /** Schaltet den Reiter „Neuigkeiten“ an oder aus. Aus ist voreingestellt, dann fragt die App den Feed nie ab. */
    fun neuigkeitenSchalten(an: Boolean) {
        bereich.launch {
            val a = ablage ?: return@launch
            if (an) {
                a.schreiben(NEUIGKEITEN_AN, byteArrayOf(1))
            } else {
                a.uebernehmen(mapOf(NEUIGKEITEN_AN to null, NEUIGKEITEN_GELESEN to null))
                neuigkeiten = null
                neuigkeitenFehler = false
            }
            lesen()
            if (an) withContext(Dispatchers.IO) { neuigkeitenLadenJetzt() }
        }
    }

    /** Blendet ein Projekt in „Neuigkeiten“ ein oder aus. Die Wahl bleibt auf dem Handy. */
    fun neuigkeitenProjekt(projekt: String, einblenden: Boolean) {
        bereich.launch {
            val a = ablage ?: return@launch
            val aus = neuigkeitenAusgeblendet().toMutableSet()
            if (einblenden) aus.remove(projekt) else aus.add(projekt)
            a.schreiben(NEUIGKEITEN_AUS, aus.sorted().joinToString("\n").encodeToByteArray())
            lesen()
        }
    }

    fun neuigkeitenLaden() {
        bereich.launch { withContext(Dispatchers.IO) { neuigkeitenLadenJetzt() } }
    }

    private fun neuigkeitenLadenJetzt() {
        val b = brieftraeger ?: return
        val a = ablage ?: return
        if (!neuigkeitenAn()) return
        // Nur ein Abruf zugleich, sonst löscht der erste fertige das Laden-Zeichen des zweiten.
        if (!neuigkeitenLaufen.compareAndSet(false, true)) return
        neuigkeitenLaedt = true
        try {
            val n = b.neuigkeiten()
            // Wurde der Reiter inzwischen ausgeschaltet, bleibt nichts zurück.
            if (!neuigkeitenAn()) return
            neuigkeiten = n
            neuigkeitenFehler = false
            // Beim ersten Mal ist nichts „neu“, sonst stünde dort die ganze Geschichte der Projekte als ungelesen.
            if (a.lesen(NEUIGKEITEN_GELESEN) == null) neuigkeitenGelesenBis(n.eintraege.maxOfOrNull { it.nummer } ?: 0L)
        } catch (_: Exception) {
            neuigkeitenFehler = true
        } finally {
            neuigkeitenLaedt = false
            neuigkeitenLaufen.set(false)
        }
    }

    /** Merkt, dass alles bis zur neuesten geholten Nummer gesehen ist (Reiter „Neuigkeiten“ war offen). */
    fun neuigkeitenGelesen() {
        val n = neuigkeiten ?: return
        val neueste = n.eintraege.maxOfOrNull { it.nummer } ?: return
        if (neueste > (stand.neuigkeitenGelesen)) bereich.launch { neuigkeitenGelesenBis(neueste) }
    }

    private fun neuigkeitenGelesenBis(nummer: Long) {
        ablage?.schreiben(NEUIGKEITEN_GELESEN, nummer.toString().encodeToByteArray())
        lesen()
    }

    // --- Galerie (seit dem Paket „Fotos und Videos in der Galerie“) ------------------------------------------

    /** Ein Foto oder Video, das noch in die Galerie soll. */
    private class Galerieposten(val schluessel: String, val konto: String, val kennung: Nachrichtenkennung, val zeit: Long, val ziel: Galerieziel)

    /** Nachrichten, deren Foto oder Video schon in der Galerie liegt (Ablage `app/galerie/…`, nur auf dem Faden). */
    private var inGalerie: HashSet<String>? = null

    /** In diesem Prozess gescheitert (etwa Speicher voll), damit nicht jede Änderung es wieder versucht. */
    private val galerieGescheitert = HashSet<String>()
    private var galerieLaeuft = false
    private var galerieNochmal = false
    private var galerieAlle = false

    private fun stumme(): Stummschaltung = Stummschaltung.lesen(ablage?.lesen(STUMM))

    private var stummFrist: Job? = null
    private var stummFristBis = 0L

    /**
     * Läuft eine Stummschaltung ab, noch einmal lesen, damit das Ungelesene sich meldet und die Glocke wieder normal
     * zeigt. Nur im Prozess: Ist er weg, liest ihn der nächste Push oder Start ohnehin neu.
     */
    private fun stummFristSetzen(bis: Long?) {
        if (bis == null || bis == Stummschaltung.IMMER) {
            stummFrist?.cancel()
            stummFrist = null
            stummFristBis = 0L
            return
        }
        if (stummFrist?.isActive == true && stummFristBis == bis) return
        stummFrist?.cancel()
        stummFristBis = bis
        stummFrist = bereich.launch {
            delay((bis - System.currentTimeMillis()).coerceAtLeast(0) + 500)
            stummFrist = null
            lesen()
        }
    }

    /**
     * Paket „Stummschalten“: Chat oder Gruppe [konto] auf diesem Handy stumm ([dauer]) oder wieder laut (`null`). Nur
     * lokal. Nachrichten kommen an, nur die Benachrichtigung entfällt.
     */
    fun stummSchalten(konto: String, dauer: Stummdauer?) {
        bereich.launch {
            val a = ablage ?: return@launch
            val jetzt = System.currentTimeMillis()
            try {
                val neu = (if (dauer == null) stumme().aufheben(konto) else stumme().setzen(konto, dauer, jetzt)).bereinigt(jetzt)
                if (neu.leer()) a.loeschen(STUMM) else a.schreiben(STUMM, neu.speichern())
            } catch (_: Exception) {
                // bewusst still (Regel 4): gleich neu lesen, die Anzeige zeigt dann, was wirklich gespeichert ist
            }
            lesen()
        }
    }

    /** Ob Fotos und Videos in die Galerie kommen. Voreingestellt an, auch bei Mia (Entscheidung vom 08.12.2026). */
    fun galerieSchalten(an: Boolean) {
        bereich.launch {
            val a = ablage ?: return@launch
            if (an) a.loeschen(GALERIE_AUS) else a.schreiben(GALERIE_AUS, byteArrayOf(1))
            lesen()
            if (an) {
                galerieGescheitert.clear()
                galerieAnstossen(alle = true)
            }
        }
    }

    /** Ob die Link-Vorschau an ist (voreingestellt an, je Handy). Aus: Rohrpost ruft nie eine verlinkte Seite ab. */
    fun linkvorschauSchalten(an: Boolean) {
        bereich.launch {
            val a = ablage ?: return@launch
            if (an) a.loeschen(LINKVORSCHAU_AUS) else a.schreiben(LINKVORSCHAU_AUS, byteArrayOf(1))
            lesen()
        }
    }

    /** Lesebestätigung an/aus (Paket „Lesebestätigung“): Der Briefträger liest denselben Schlüssel bei jedem Senden und Annehmen. */
    fun lesebestaetigungUmschalten() {
        bereich.launch {
            val a = ablage ?: return@launch
            if (a.lesen(Brieftraeger.LESEBESTAETIGUNG_AUS) != null) a.loeschen(Brieftraeger.LESEBESTAETIGUNG_AUS) else a.schreiben(Brieftraeger.LESEBESTAETIGUNG_AUS, byteArrayOf(1))
            lesen()
        }
    }

    /**
     * Seit dem Paket „Link-Vorschau“: Die Nachricht ist längst unterwegs. Steht ein https-Link darin, holt dieses Handy
     * Titel und Bild der Seite und schickt sie als Zusatz hinterher. Gibt es nichts, bleibt es beim Text.
     */
    private suspend fun vorschauHolen(b: Brieftraeger, konto: String, kennung: Nachrichtenkennung, text: String) {
        if (ablage?.lesen(LINKVORSCHAU_AUS) != null) return
        val ziel = Textlinks.finden(text).map { it.adresse }.firstOrNull { it.startsWith("https://", ignoreCase = true) }
            ?.let { "https://" + it.substring(8) } ?: return
        val vorschau = withContext(Dispatchers.IO) { Linkholer.holen(ziel) } ?: return
        b.vorschauAnhaengen(konto, kennung, vorschau)
    }

    /** Stufe 1 (Teil 3): weiche Übergänge zwischen den Seiten, voreingestellt an. */
    fun uebergaengeUmschalten() {
        bereich.launch {
            val a = ablage ?: return@launch
            // Erst hier gelesen, damit zwei schnelle Tipps wirklich zweimal umschalten.
            if (a.lesen(UEBERGAENGE_AUS) != null) a.loeschen(UEBERGAENGE_AUS) else a.schreiben(UEBERGAENGE_AUS, byteArrayOf(1))
            lesen()
        }
    }

    /**
     * Sucht Fotos und Videos, die auf dem Handy liegen und noch nicht in der Galerie sind, gesendete wie
     * empfangene, und legt sie eins nach dem anderen ab. Mit [alle] (Start, Einschalten) durch den ganzen Verlauf,
     * sonst nach jeder Änderung nur durch die letzten [ZULETZT] Nachrichten je Gespräch. Entschlüsselt und
     * geschrieben wird auf einem Faden für Ein- und Ausgabe, damit ein großes Video Senden und Lesen nicht aufhält,
     * immer nur eins zugleich. Nur auf dem Faden der Zentrale.
     */
    private fun galerieAnstossen(alle: Boolean = false) {
        if (galerieLaeuft) {
            galerieNochmal = true
            galerieAlle = galerieAlle || alle
            return
        }
        val offen = try {
            galerieSuchen(alle)
        } catch (_: Exception) {
            // bewusst still (Regel 4), die nächste Änderung versucht es wieder
            return
        }
        if (offen.isEmpty()) return
        galerieLaeuft = true
        bereich.launch { galerieWeiter(offen) }
    }

    private fun galerieSuchen(alle: Boolean): ArrayDeque<Galerieposten> {
        val offen = ArrayDeque<Galerieposten>()
        val b = brieftraeger ?: return offen
        val a = ablage ?: return offen
        if (a.lesen(GALERIE_AUS) != null) return offen
        val erledigt = inGalerie ?: a.schluessel(GALERIE).toHashSet().also { inGalerie = it }
        for (g in b.verlauf.gespraeche()) {
            for (n in b.verlauf.nachrichten(g.konto, if (alle) Int.MAX_VALUE else ZULETZT)) {
                val anhang = n.anhang ?: continue
                if (n.art != Nachrichtenart.ANHANG || anhang.stand != Anhangsstand.DA) continue
                val ziel = Galerie.ziel(anhang.art, anhang.name) ?: continue
                val schluessel = "$GALERIE${g.konto}/${n.kennung}"
                if (schluessel in erledigt || schluessel in galerieGescheitert) continue
                offen.addLast(Galerieposten(schluessel, g.konto, n.kennung, n.eingang, ziel))
            }
        }
        return offen
    }

    private suspend fun galerieWeiter(offen: ArrayDeque<Galerieposten>) {
        var weiter = false
        try {
            val p = offen.removeFirstOrNull()
            val b = brieftraeger
            val a = ablage
            if (p == null || b == null || a == null || a.lesen(GALERIE_AUS) != null) return
            val geklappt = withContext(Dispatchers.IO) {
                Galerie.ablegen(
                    kontext, p.ziel, p.zeit, p.kennung.toString(),
                    schreiben = { aus -> b.anhangOeffnen(p.konto, p.kennung, aus) },
                    fertig = { a.schreiben(p.schluessel, byteArrayOf(1)) },
                )
            }
            if (geklappt) inGalerie?.add(p.schluessel) else galerieGescheitert.add(p.schluessel)
            weiter = true
        } catch (_: Exception) {
            // bewusst still (Regel 4), die nächste Änderung versucht es wieder
        } finally {
            if (weiter) {
                bereich.launch { galerieWeiter(offen) }
            } else {
                galerieLaeuft = false
                if (galerieNochmal) {
                    val alle = galerieAlle
                    galerieNochmal = false
                    galerieAlle = false
                    galerieAnstossen(alle)
                }
            }
        }
    }

    /**
     * Seit dem Paket „Angehört“: ab wann dieses Handy weiß, welche Sprachnachrichten abgespielt wurden (beim ersten
     * Lesen gemerkt, je Handy, nicht in der Sicherung). Ältere bekommen keinen Punkt.
     */
    private fun hoerenAb(): Long {
        val a = ablage ?: return Long.MAX_VALUE
        a.lesen(HOEREN_AB)?.takeIf { it.size == 8 }?.let { return java.nio.ByteBuffer.wrap(it).long }
        val jetzt = System.currentTimeMillis()
        return try {
            a.schreiben(HOEREN_AB, java.nio.ByteBuffer.allocate(8).putLong(jetzt).array())
            jetzt
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }

    private fun lesen() {
        val b = brieftraeger ?: return
        fortschrittLesen()
        verbindungVermerken(b.verbindung)
        netzNachpruefen(b.verbindung)
        val konto = offen
        if (konto != null && vorn && b.verlauf.gibtEs(konto)) neueLinie.lesen { ersteNeue(b, konto) }
        if (konto != null && vorn && b.verlauf.gibtEs(konto) && b.verlauf.gespraech(konto).ungelesen > 0) {
            // Meldet über den Beobachter, danach wird ohnehin neu gelesen.
            try {
                b.gelesen(konto)
            } catch (_: Exception) {
                // bewusst still: beim nächsten Lesen wieder versucht, keine Inhalte in Logs (Regel 4)
            }
        }
        val namen = Namen(b)
        val stummJetzt = System.currentTimeMillis()
        val stumm = stumme()
        stummFristSetzen(b.verlauf.gespraeche().mapNotNull { stumm.bis(it.konto, stummJetzt) }.minOrNull())
        val gespraeche = b.verlauf.gespraeche().map { g ->
            val gruppe = g.gruppe
            Gespraechszeile(
                konto = g.konto,
                stummBis = stumm.bis(g.konto, stummJetzt),
                name = gruppe?.name ?: g.name,
                letzte = g.letzte?.let { n ->
                    when (n.art) {
                        Nachrichtenart.TEXT, Nachrichtenart.ABSTIMMUNG, Nachrichtenart.KONTAKTFRAGE, Nachrichtenart.KONTAKTKARTE, Nachrichtenart.HINWEIS -> n.text
                        // Einladung: erste Zeile ist der Gruppenname, die weiteren die Mitglieder.
                        Nachrichtenart.EINLADUNG -> n.text?.lineSequence()?.firstOrNull()
                        else -> n.anhang?.name
                    }
                },
                letzteEigen = g.letzte?.richtung == Richtung.AUS,
                letzteArt = g.letzte?.let(::blasenart),
                letzteZeit = g.letzte?.eingang,
                ungelesen = g.ungelesen,
                gruppe = gruppe != null,
                letzteVon = if (gruppe != null && g.letzte?.richtung == Richtung.EIN) g.letzte?.von?.let { namen.von(it, gruppe) } else null,
                aktiv = gruppe?.aktiv ?: true,
                letzterAnruf = g.letzte?.anruf?.ausgang,
            )
        }.sortedByDescending { it.letzteZeit ?: 0L }
        val offeneGruppe = konto?.let { b.verlauf.gruppe(it) }
        val hoerenAb = hoerenAb()
        val texte = ablage?.let { abschriften(it) }.orEmpty()
        val blasen = if (konto != null && b.verlauf.gibtEs(konto)) {
            val nachrichten = b.verlauf.nachrichten(konto)
            // Haken je Mitglied nur für die letzte eigene Nachricht, nur dort zeigt die Oberfläche sie.
            // Seit dem Paket „Reaktionen“: Gruppe und Vertrauen einmal je Gespräch, nicht je Nachricht.
            val reagierbarHier = b.kannReagierenIn(konto)
            val letzteEigene = if (offeneGruppe != null) nachrichten.lastOrNull { it.richtung == Richtung.AUS && it.art != Nachrichtenart.ANRUF }?.kennung else null
            // Seit dem Paket „Antworten“: Liegt das Original im Chat, zeigt das Zitat es selbst (auch bearbeitet), sonst
            // die Zeile, die mit der Antwort kam.
            val nachKennung = nachrichten.associateBy { it.kennung }
            nachrichten.map { n ->
                val schluessel = n.kennung.toString()
                val art = blasenart(n)
                val mitAnhang = art == Blasenart.FOTO || art == Blasenart.SPRACHE || art == Blasenart.ANHANG || art == Blasenart.VIDEO
                if (mitAnhang || art == Blasenart.ABSTIMMUNG || n.kontakt != null) kennungen[schluessel] = konto to n.kennung
                Blase(
                    schluessel = schluessel,
                    eigen = n.richtung == Richtung.AUS,
                    art = art,
                    text = n.text,
                    zeit = n.eingang,
                    zustand = n.zustand,
                    anhang = if (mitAnhang) n.anhang?.stand else null,
                    dauerMs = n.anruf?.dauerMs ?: n.anhang?.dauerMs ?: 0,
                    name = if (art == Blasenart.ANHANG) n.anhang?.name else null,
                    groesse = n.anhang?.groesse ?: 0,
                    mime = if (art == Blasenart.ANHANG) n.anhang?.art else null,
                    von = if (offeneGruppe != null && n.richtung == Richtung.EIN) n.von?.let { namen.von(it, offeneGruppe) } else null,
                    haken = if (n.kennung == letzteEigene) {
                        b.verlauf.haken(konto, n.kennung).map { (k, z) -> Mitgliedshaken(namen.von(k, offeneGruppe), z) }.sortedBy { it.name }
                    } else {
                        emptyList()
                    },
                    anruf = n.anruf?.ausgang,
                    anrufVideo = n.anruf?.video == true,
                    // Eine bearbeitete Abstimmung sagt es in der Blase selbst, mit Datum (Paket „Abstimmung bearbeiten“).
                    bearbeitet = n.bearbeitet != null && n.art != Nachrichtenart.ABSTIMMUNG,
                    bearbeitbarBis = if (b.kannBearbeiten(n)) n.zeit + Brieftraeger.BEARBEITEN_MS else 0,
                    reaktionen = n.reaktionen.map { r ->
                        val eigen = r.von == b.adresse.konto
                        Reaktionsanzeige(r.emoji, if (eigen) "" else namen.von(r.von, offeneGruppe), eigen)
                    },
                    reagierbar = reagierbarHier && b.reaktionsfaehig(n),
                    abschrift = if (art == Blasenart.SPRACHE && n.richtung == Richtung.EIN) texte[abschriftSchluessel(konto, n)]?.takeIf { it.isNotEmpty() } else null,
                    abschreibbar = pixelBereit == true && art == Blasenart.SPRACHE && eingehendeSprache(n) &&
                        n.anhang?.stand == Anhangsstand.DA && texte[abschriftSchluessel(konto, n)].isNullOrEmpty() &&
                        abschriftSchluessel(konto, n) !in abschriftWunsch,
                    abschriftLaeuft = abschriftSchluessel(konto, n) in abschriftWunsch,
                    abschriftGescheitert = abschriftSchluessel(konto, n) in abschriftGescheitert,
                    ungehoert = art == Blasenart.SPRACHE && n.richtung == Richtung.EIN && n.zustand != Zustand.ANGEHOERT && n.eingang >= hoerenAb,
                    abstimmung = n.abstimmung?.let { a ->
                        Abstimmungsanzeige(
                            antworten = a.antworten.mapIndexed { i, text ->
                                Antwortanzeige(text, a.waehler(i).map { k -> Waehler(if (k == b.adresse.konto) "" else namen.von(k, offeneGruppe), k == b.adresse.konto) })
                            },
                            mehrere = a.mehrere,
                            beendet = a.beendet != null,
                            darfAbstimmen = reagierbarHier && b.kannAbstimmen(n),
                            darfBeenden = reagierbarHier && b.kannBeenden(n),
                            abgestimmt = a.stimmen.size,
                            // Zu zweit beide, in einer Gruppe alle, die gerade dabei sind (samt einem selbst).
                            teilnehmer = maxOf(offeneGruppe?.mitglieder?.size ?: 2, a.stimmen.size),
                            bearbeitetAm = n.bearbeitet,
                            darfBearbeiten = reagierbarHier && b.kannAbstimmungBearbeiten(n),
                        )
                    },
                    linkvorschau = n.linkvorschau,
                    zitat = n.zitat?.let { z -> nachKennung[z.ziel]?.let { zitatAus(it, b, namen, offeneGruppe) } ?: zitatAus(z, b, namen, offeneGruppe) },
                    antwortbar = reagierbarHier && b.kannAntworten(n),
                    weiterleitbar = b.kannWeiterleiten(n),
                    teilbar = n.anhang != null && b.kannWeiterleiten(n),
                    loeschbar = b.kannLoeschen(n),
                    fuerAlleLoeschbar = b.kannFuerAlleLoeschen(n),
                    kontakt = n.kontakt?.let { kontaktanzeige(b, n, it) },
                )
            }
        } else {
            emptyList()
        }
        // Seit dem Paket „Schlüssel prüfen“: Wessen geprüfter Schlüssel sich geändert hat, bekommt nichts mehr, bis
        // jemand „Trotzdem weiterschreiben“ tippt. Der Chat zeigt dafür einen Hinweis.
        val wechsel = when {
            konto == null || !b.verlauf.gibtEs(konto) -> emptyList()
            offeneGruppe != null -> if (offeneGruppe.aktiv) offeneGruppe.mitglieder.filter { it != b.adresse.konto } else emptyList()
            else -> listOf(konto)
        }.filter { b.vertrauen(it) == Vertrauen.GEAENDERT }.map { Schluesselwechsel(it, namen.von(it, offeneGruppe)) }
        // Seit dem Paket „Antworten“: Ist das Original weg (oder lässt sich nicht mehr darauf antworten), fällt die Antwort weg.
        val antwort = konto?.let { k ->
            val s = antworten[k] ?: return@let null
            val n = kennungAus(s)?.let { b.verlauf.nachricht(k, it) }?.takeIf { b.kannAntworten(it) && b.kannReagierenIn(k) }
            if (n == null) antworten.remove(k)
            n?.let { zitatAus(it, b, namen, offeneGruppe) }
        }
        melder.abgleichen(meldungen(b, stumm), sichtbar)
        stand = Stand(
            teilbar = runCatching { b.teilbareKontakte().toSet() }.getOrDefault(emptySet()),
            gespraeche = gespraeche,
            blasen = blasen,
            offen = konto,
            verbindung = b.verbindung,
            handynetz = handynetz,
            eigenerName = b.eigenerName,
            server = b.server,
            darfEinladen = ablage?.lesen(DARF_EINLADEN) != null,
            codeNotiert = ablage?.lesen(CODE_NOTIERT) != null,
            galerie = ablage?.lesen(GALERIE_AUS) == null,
            linkvorschau = ablage?.lesen(LINKVORSCHAU_AUS) == null,
            weicheUebergaenge = ablage?.lesen(UEBERGAENGE_AUS) == null,
            lesebestaetigung = ablage?.lesen(Brieftraeger.LESEBESTAETIGUNG_AUS) == null,
            neuigkeitenAn = neuigkeitenAn(),
            neuigkeitenAus = neuigkeitenAusgeblendet(),
            neuigkeitenGelesen = ablage?.lesen(NEUIGKEITEN_GELESEN)?.decodeToString()?.toLongOrNull() ?: 0L,
            letzteSicherung = b.letzteSicherung,
            anhaengeGesichert = b.sicherungsstand?.anhaengeGesichert ?: 0,
            anhaengeFehlen = b.sicherungsstand?.anhaengeFehlen ?: 0,
            probe = b.letzteProbe?.let { Probestand(it.zeit, probeausgang(it.art), it.anhaengeFehlen) },
            gruppe = offeneGruppe?.let { gruppenansicht(b, it, namen) },
            schluesselwechsel = wechsel,
            neuAb = if (konto != null) neueLinie.ab else null,
            antwort = antwort,
            personen = personenliste(
                gespraeche.filter { !it.gruppe }.map { it.konto to it.name },
                b.verlauf.gruppen().filter { it.aktiv }.map { Gruppenmitglieder(it.kennung, it.name, it.mitglieder.toSet()) },
                b.adresse.konto,
            ) { b.vertrauen(it) == Vertrauen.GEAENDERT },
        )
    }

    /**
     * Die älteste der ungelesenen Nachrichten am Ende des Gesprächs, wie [Gespraech.ungelesen] sie zählt (eingehende,
     * die noch [Zustand.NEU] sind, eigene dazwischen zählen nicht), sonst `null`.
     */
    private fun ersteNeue(b: Brieftraeger, konto: String): String? =
        b.verlauf.nachrichten(konto).asReversed().asSequence()
            .filter { it.richtung == Richtung.EIN && it.art != Nachrichtenart.HINWEIS }
            .takeWhile { it.zustand == Zustand.NEU }
            .lastOrNull()?.kennung?.toString()

    /**
     * „Trotzdem weiterschreiben“ (seit dem Paket „Schlüssel prüfen“): nimmt die neuen Schlüssel an. Was deshalb
     * nicht hinausging, schickt der Briefträger noch einmal.
     */
    suspend fun aenderungAnnehmen(konten: List<String>) = withContext(faden) {
        val b = brieftraeger ?: return@withContext
        for (k in konten) {
            try {
                b.aenderungAnnehmen(k)
            } catch (_: Exception) {
                // bewusst still: der Hinweis bleibt dann stehen, keine Inhalte in Logs (Regel 4)
            }
        }
        lesen()
    }

    /** Namen der Konten, wie dieses Handy sie nennt, sonst wie der Ersteller der Gruppe (seit M8c). */
    private class Namen(private val b: Brieftraeger) {
        private val bekannt = HashMap<String, String>()

        fun von(konto: String, gruppe: Gruppe?): String {
            val eigen = bekannt.getOrPut(konto) { if (b.verlauf.gibtEs(konto)) b.verlauf.gespraech(konto).name else "" }
            return eigen.ifBlank { gruppe?.nameVon(konto).orEmpty() }
        }
    }

    /** Seit dem Paket „Antworten“: das Original [n] als Zitat, so wie es auf diesem Handy liegt. */
    private fun zitatAus(n: Nachricht, b: Brieftraeger, namen: Namen, gruppe: Gruppe?): Zitatanzeige {
        val eigen = n.richtung == Richtung.AUS
        val art = when (blasenart(n)) {
            Blasenart.FOTO -> Zitatart.FOTO
            Blasenart.SPRACHE -> Zitatart.SPRACHE
            Blasenart.VIDEO -> Zitatart.VIDEO
            Blasenart.ANHANG -> Zitatart.DATEI
            else -> Zitatart.TEXT
        }
        val text = if (art == Zitatart.DATEI) Datei.name(n.anhang?.name) ?: n.text else n.text
        val name = if (eigen) "" else namen.von(n.von ?: n.gespraech, gruppe)
        return Zitatanzeige(n.kennung.toString(), name, eigen, art, Zitat.vorschau(text), if (art == Zitatart.SPRACHE || art == Zitatart.VIDEO) n.anhang?.dauerMs ?: 0 else 0)
    }

    /** Seit dem Paket „Antworten“: ein Zitat, dessen Original hier fehlt, mit der Zeile, die mit der Antwort kam. */
    private fun zitatAus(z: Zitat, b: Brieftraeger, namen: Namen, gruppe: Gruppe?): Zitatanzeige {
        val eigen = z.von == b.adresse.konto
        val text = if (z.art == Zitatart.DATEI) Datei.name(z.vorschau).orEmpty() else z.vorschau
        return Zitatanzeige(z.ziel.toString(), if (eigen) "" else namen.von(z.von, gruppe), eigen, z.art, text, da = false)
    }

    private fun gruppenansicht(b: Brieftraeger, g: Gruppe, namen: Namen): Gruppenansicht {
        val ich = b.adresse.konto
        val verwalter = g.verwalter
        val mitglieder = g.mitglieder.map { k -> Mitglied(k, if (k == ich) b.eigenerName else namen.von(k, g), k == ich, k == g.ersteller, k in verwalter) }
            .sortedWith(compareBy({ !it.ich }, { it.name.lowercase() }))
        return Gruppenansicht(g.kennung, g.name, mitglieder, darfAendern = ich in verwalter && g.aktiv, aktiv = g.aktiv)
    }

    /** Ungelesenes je Gespräch für die Benachrichtigungen, nur die neuesten [Melder.ZEILEN] Nachrichten. */
    private fun meldungen(b: Brieftraeger, stumm: Stummschaltung): List<Meldung> {
        val texte = ablage?.let { abschriften(it) }.orEmpty()
        val namen = Namen(b)
        val jetzt = System.currentTimeMillis()
        return b.verlauf.gespraeche().filter { it.ungelesen > 0 && !stumm.stumm(it.konto, jetzt) }.mapNotNull { g ->
            val alle = b.verlauf.nachrichten(g.konto)
                .filter { it.richtung == Richtung.EIN && it.zustand == Zustand.NEU }
            // Neue Sprachnachrichten am Ende warten kurz auf ihren Text, die Benachrichtigung zeigt bis dahin, was vorher da war.
            val wartend = alle.takeLastWhile { abschriftWartet(g.konto, it, jetzt) }
            wartend.minOfOrNull { it.eingang }?.let { abschriftFristSetzen(it + ABSCHRIFT_WARTEN_MS) }
            val neu = alle.dropLast(wartend.size).takeLast(Melder.ZEILEN)
            if (neu.isEmpty()) return@mapNotNull null
            val gruppe = g.gruppe
            Meldung(
                g.konto,
                gruppe?.name ?: g.name,
                neu.map { n ->
                    val von = if (gruppe != null) n.von?.let { namen.von(it, gruppe) } else null
                    Meldung.Zeile(n.kennung.toString(), blasenart(n), n.text, n.eingang, n.anhang?.dauerMs ?: 0, n.anhang?.name, von, n.von, texte[abschriftSchluessel(g.konto, n)]?.takeIf { it.isNotEmpty() })
                },
                gruppe = gruppe != null,
                antwortbar = if (gruppe != null) gruppe.aktiv else b.vertrauen(g.konto) != Vertrauen.GEAENDERT,
            )
        }
    }

    /** Zustellzeiten der letzten Tage, zum Vergleich mit Signal (Über Rohrpost). */
    suspend fun zustellzeiten(): Zustellzeiten? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        val paare = b.verlauf.gespraeche().flatMap { g ->
            b.verlauf.nachrichten(g.konto)
                .filter { it.richtung == Richtung.EIN && it.art != Nachrichtenart.UNLESBAR && it.art != Nachrichtenart.ANRUF && it.art != Nachrichtenart.NEUER && it.art != Nachrichtenart.HINWEIS }
                .map { it.zeit to it.eingang }
        }
        Zustellzeiten.auswerten(paare, System.currentTimeMillis())
    }

    private fun blasenart(n: Nachricht) = if (n.geloescht != null) Blasenart.GELOESCHT else when (n.art) {
        Nachrichtenart.TEXT -> Blasenart.TEXT
        Nachrichtenart.ANHANG -> {
            val a = n.anhang
            when {
                a != null && Foto.istFoto(a.art, a.name) -> Blasenart.FOTO
                a != null && Sprache.istSprache(a.art, a.name) -> Blasenart.SPRACHE
                a != null && Video.istVideonotiz(a.art, a.name) -> Blasenart.VIDEO
                else -> Blasenart.ANHANG
            }
        }
        Nachrichtenart.UNLESBAR -> Blasenart.UNLESBAR
        Nachrichtenart.ANRUF -> Blasenart.ANRUF
        Nachrichtenart.ABSTIMMUNG -> Blasenart.ABSTIMMUNG
        Nachrichtenart.NEUER -> Blasenart.NEUER
        Nachrichtenart.KONTAKTFRAGE -> Blasenart.KONTAKTFRAGE
        Nachrichtenart.KONTAKTKARTE -> Blasenart.KONTAKTKARTE
        Nachrichtenart.HINWEIS -> Blasenart.HINWEIS
        Nachrichtenart.EINLADUNG -> Blasenart.EINLADUNG
    }

    /** Wie Frage oder Karte [n] gerade steht (Paket „Kontakt teilen“). */
    private fun kontaktanzeige(b: Brieftraeger, n: Nachricht, k: Kontaktvermerk): Kontaktanzeige {
        val jetzt = System.currentTimeMillis()
        val code = k.code
        val lage = when {
            n.art == Nachrichtenart.EINLADUNG && n.richtung == Richtung.EIN -> when (k.stufe) {
                Kontaktstufe.JA -> Kontaktlage.FRAGE_JA
                Kontaktstufe.NEIN -> Kontaktlage.FRAGE_NEIN
                Kontaktstufe.OFFEN -> if (b.kannEinladungAntworten(n)) Kontaktlage.FRAGE_OFFEN else Kontaktlage.FRAGE_VORBEI
            }
            n.art == Nachrichtenart.KONTAKTFRAGE -> when (k.stufe) {
                Kontaktstufe.JA -> Kontaktlage.FRAGE_JA
                Kontaktstufe.NEIN -> Kontaktlage.FRAGE_NEIN
                Kontaktstufe.OFFEN -> if (b.kannKontaktAntworten(n)) Kontaktlage.FRAGE_OFFEN else Kontaktlage.FRAGE_VORBEI
            }
            n.richtung == Richtung.AUS -> when (k.stufe) {
                Kontaktstufe.JA -> Kontaktlage.GETEILT
                Kontaktstufe.NEIN -> Kontaktlage.ABGELEHNT
                Kontaktstufe.OFFEN -> when {
                    n.zustand == Zustand.NICHT_GESENDET -> Kontaktlage.NICHT_GEFRAGT
                    k.abgelaufen(jetzt) -> Kontaktlage.KEINE_ANTWORT
                    else -> Kontaktlage.GEFRAGT
                }
            }
            code == null || kontaktPruefen(code) != null -> Kontaktlage.NICHT_MOEGLICH
            b.verlauf.gibtEs(code.konto) -> return Kontaktanzeige(Kontaktlage.SCHON_DA, code.konto)
            else -> Kontaktlage.HINZUFUEGEN
        }
        return Kontaktanzeige(lage)
    }

    // --- Einrichten -----------------------------------------------------------------------------------------

    private fun wiederherstellenLage(a: Ablage, f: Einrichtfehler? = null) = Lage.Wiederherstellen(
        Brieftraeger.wiederherstellungVon(a).orEmpty(), f, Brieftraeger.wiederherstellungEigentuemer(a),
    )

    /**
     * Erstes Konto (das Handy des Eigentümers). `null` heißt geklappt. Seit M7d nimmt derselbe Weg den Ersatzcode für das
     * neue Handy des Eigentümers: Dann ist das Konto beim Server neu eingerichtet und die App fragt nach dem Notfallcode
     * ([Lage.Wiederherstellen]), das ist auch `null`.
     */
    suspend fun einrichten(server: String, code: String, name: String): Einrichtfehler? = withContext(faden) {
        val a = ablage ?: return@withContext Einrichtfehler.ANDERS
        if (brieftraeger != null) return@withContext null
        val ergebnis = versuchen {
            Brieftraeger.einrichten(a, server.trim(), code.trim(), name, anhaenge = anhaenge)
        }
        if (ergebnis.isSuccess) {
            val b = ergebnis.getOrNull()
            if (b == null) {
                lage = wiederherstellenLage(a)
            } else {
                a.schreiben(DARF_EINLADEN, byteArrayOf(1))
                annehmen(b)
                SicherungsDienst.bald(kontext)
            }
        }
        ergebnis.exceptionOrNull()?.let(::fehler)
    }

    /** Liest den Text eines QR-Codes oder einen Link. `null`, wenn es kein Rohrpost-Code ist. */
    fun codeLesen(text: String): Einladungscode? = runCatching {
        if (Weblink.istWeblink(text)) Weblink.einladungLesen(text) else Einladungscode.lesen(text)
    }.getOrNull()

    /** Liest einen Link zum Zurückholen eines Kontos aus einem Text, `null`, wenn keiner darin steht. */
    fun rueckholungFinden(text: String): Rueckholcode? = linksFinden(text).firstNotNullOfOrNull { t ->
        runCatching { if (Weblink.istWeblink(t)) Weblink.rueckholungLesen(t) else Rueckholcode.lesen(t) }.getOrNull()
    }

    /**
     * Liest eine Einladung aus einem eingefügten Text (seit M10c), etwa „Hier ist deine Einladung … rohrpost:…“.
     * `null`, wenn keine darin steht.
     */
    fun einladungFinden(text: String): Einladungscode? = linksFinden(text).firstNotNullOfOrNull(::codeLesen)

    /**
     * Neues Handy mit Einladung. `null` heißt geklappt. [gescannt] ist `false`, wenn die Einladung als Link kam
     * (seit M10c), dann gilt der Schlüssel des Einladenden nur ungeprüft.
     */
    suspend fun annehmen(code: Einladungscode, name: String, gescannt: Boolean = true): Einrichtfehler? = withContext(faden) {
        val a = ablage ?: return@withContext Einrichtfehler.ANDERS
        if (brieftraeger != null) return@withContext null
        val ergebnis = versuchen { Brieftraeger.annehmen(a, code, name, gescannt, anhaenge = anhaenge) }
        ergebnis.getOrNull()?.let { b ->
            offen = code.konto
            neueLinie.gespraechGewechselt()
            annehmen(b)
            SicherungsDienst.bald(kontext)
        }
        ergebnis.exceptionOrNull()?.let(::fehler)
    }

    /**
     * Der antippbare Link zur Einladung [text] (`https://<server>/einladung#…`, [Weblink]). `null` für eine
     * Ersatzeinladung, die nur per QR-Code geht.
     */
    fun einladungslink(text: String): String? = codeLesen(text)?.let { runCatching { Weblink.einladung(it) }.getOrNull() }

    /** Neue Einladung, Ergebnis ist der Text für den QR-Code. */
    suspend fun einladen(name: String): Result<String> = withContext(faden) {
        val b = brieftraeger ?: return@withContext Result.failure(IllegalStateException())
        versuchen { b.einladen(name.trim()).zuText() }
    }

    /**
     * Die Einladung [text] geht als Link hinaus statt als QR-Code (seit M10c). `false`, wenn das nicht ging, dann
     * wird sie nicht verschickt.
     */
    suspend fun einladungAlsLink(text: String): Boolean = withContext(faden) {
        val b = brieftraeger ?: return@withContext false
        val code = codeLesen(text) ?: return@withContext false
        runCatching { b.einladungAlsLink(code) }.isSuccess
    }

    /** Ist [text] der QR-Code eines PCs, der sich koppeln will? */
    fun istPcCode(text: String): Boolean = Brieftraeger.istPcKopplung(text)

    /** Koppelt den PC hinter dem gescannten [text] mit diesem Konto (Paket „PC“). `false`, wenn es nicht klappt. */
    suspend fun pcKoppeln(text: String): Boolean = withContext(faden) {
        val b = brieftraeger ?: return@withContext false
        try {
            b.geraetKoppeln(text)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Die gekoppelten PCs, der neueste zuerst. `null`, wenn der Server gerade nicht antwortet. */
    suspend fun pcs(): List<GekoppelterPc>? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        try {
            b.gekoppeltePcs()
        } catch (fehler: CancellationException) {
            throw fehler
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Meldet den PC mit dieser [nummer] ab. `null`, wenn keine Antwort kam: Ob er noch gekoppelt ist, sagt dann nur [pcs].
     * Einmal bestätigt, läuft es zu Ende, auch wenn die Seite inzwischen zu ist.
     */
    suspend fun pcAbmelden(nummer: Int): PcAbmeldung? = withContext(faden + NonCancellable) {
        val b = brieftraeger ?: return@withContext null
        try {
            b.pcAbmelden(nummer)
        } catch (fehler: CancellationException) {
            throw fehler
        } catch (_: Exception) {
            null
        }
    }

    // --- Kontakte und Gruppen (seit M8c) ----------------------------------------------------------------------

    /** Der eigene Kontaktcode als Text für QR-Code und Link. `null`, wenn er sich nicht bilden lässt. */
    suspend fun kontaktcode(): String? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        runCatching { b.kontaktcode().zuText() }.getOrNull()
    }

    /** Der antippbare Link zum eigenen Kontaktcode [text] (`https://<server>/kontakt#…`, [Weblink]). */
    fun kontaktlink(text: String): String? = kontaktLesen(text)?.let(Weblink::kontakt)

    /** Liest einen Kontaktcode aus QR-Code, Link oder Zwischenablage. `null`, wenn es keiner ist. */
    fun kontaktLesen(text: String): Kontaktcode? {
        // Ein geschickter Link steht oft in einem Satz („So findest du mich …“), gelesen wird nur der Code darin.
        return linksFinden(text).firstNotNullOfOrNull { rein ->
            runCatching {
                when {
                    Weblink.istWeblink(rein) -> Weblink.kontaktLesen(rein)
                    Kontaktcode.istKontaktcode(rein) -> Kontaktcode.lesen(rein)
                    else -> null
                }
            }.getOrNull()
        }
    }

    /**
     * Ein Link `rohrpost:…` wurde angetippt (seit M8c), seit dem Paket „Einladung als Link“ auch
     * `https://…/kontakt#…` oder `https://…/einladung#…`. Er wird nur angeboten, nie von selbst hinzugefügt: Ein
     * Kontakt erst nach „Hinzufügen“, eine Einladung nur auf einem Handy ohne Konto und erst nach „Weiter“ mit
     * dem Namen. Wer den Link angetippt hat, hat ihn nicht gescannt, der Schlüssel gilt dann nur ungeprüft.
     */
    fun link(text: String?) {
        text ?: return
        rueckholungFinden(text)?.let { rueckholAngebot = it; return }
        einladungFinden(text)?.let { einladungAngebot = it; return }
        kontaktAngebot = kontaktLesen(text) ?: return
    }

    fun kontaktAngebotErledigt() {
        kontaktAngebot = null
    }

    fun rueckholAngebotErledigt() {
        rueckholAngebot = null
    }

    fun einladungAngebotErledigt() {
        einladungAngebot = null
    }

    /** Ob sich [code] hinzufügen lässt, bevor der Mensch es bestätigt. `null` heißt ja. */
    fun kontaktPruefen(code: Kontaktcode): Kontaktfehler? {
        val b = brieftraeger ?: return Kontaktfehler.ANDERS
        return when {
            code.konto == b.adresse.konto -> Kontaktfehler.EIGENES
            code.server != b.server -> Kontaktfehler.ANDERER_SERVER
            else -> null
        }
    }

    /**
     * Fügt den Menschen aus [code] hinzu: Das Gespräch steht sofort in der Liste, das andere Handy legt seins an,
     * sobald die Vorstellung ankommt (auch später, ohne Internet geht sie von selbst hinaus). Liefert das Konto.
     * Seit dem Paket „Schlüssel prüfen“ gilt der Schlüssel als geprüft, wenn der Code vom anderen Handy
     * [gescannt] wurde, nicht bei einem Link.
     */
    suspend fun kontaktHinzufuegen(code: Kontaktcode, gescannt: Boolean = false): Result<String> = withContext(faden) {
        val b = brieftraeger ?: return@withContext Result.failure(IllegalStateException())
        kontaktPruefen(code)?.let { return@withContext Result.failure(IllegalArgumentException(it.name)) }
        val ergebnis = versuchen { b.kontaktHinzufuegen(code, gescannt) }
        lesen()
        ergebnis
    }

    /** Legt eine Gruppe an (jeder darf das). Liefert ihre Kennung, unter der auch ihr Chat steht. */
    suspend fun gruppeAnlegen(name: String, mitglieder: List<String>): String? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        val kennung = runCatching { b.gruppeAnlegen(name.trim(), mitglieder) }.getOrNull()
        lesen()
        kennung
    }

    /**
     * Ändert Namen, Mitglieder und (seit dem Paket „Gruppen verwalten“) Verwalter, nur als Verwalter. [verwalter]
     * nennt die anderen Mitglieder, die verwalten sollen, dieses Handy bleibt Verwalter. `true` heißt geklappt.
     * Seit dem Paket „Gruppeneinladung“ (Wahl vom 17.12.2026, Variante B) kommen neu Gewählte nicht mehr sofort hinein:
     * Sie bekommen eine Einladung im Chat und treten mit Ja bei. Wer schon dabei ist, bleibt oder wird entfernt wie bisher.
     */
    suspend fun gruppeAendern(gruppe: String, name: String, mitglieder: List<String>, verwalter: List<String>): Boolean = withContext(faden) {
        val b = brieftraeger ?: return@withContext false
        val alt = b.verlauf.gruppe(gruppe) ?: return@withContext false
        val ich = b.adresse.konto
        val neuerName = name.trim().takeIf { it != alt.name }
        val alteMitglieder = alt.mitglieder.filter { it != ich }.toSet()
        val eingeladen = mitglieder.filter { it !in alteMitglieder }
        val behalten = mitglieder.filter { it in alteMitglieder }
        val neueMitglieder = behalten.takeIf { it.toSet() != alteMitglieder }
        // Reihenfolge wie bisher, neue hinten: Wer zuerst steht, übernimmt nach einem Austritt.
        val gewollt = (alt.verwalter + verwalter + ich).distinct().filter { it == ich || it in verwalter && it in behalten }
        val neueVerwalter = gewollt.takeIf { it.toSet() != alt.verwalter.toSet() }
        val ok = neuerName == null && neueMitglieder == null && neueVerwalter == null ||
            runCatching { b.gruppeAendern(gruppe, neuerName, neueMitglieder, neueVerwalter) }.isSuccess
        // Jede Einladung für sich: Scheitert eine (kein geprüfter Kontakt), gehen die anderen trotzdem hinaus.
        val eingeladenOk = eingeladen.map { konto -> runCatching { b.gruppeEinladen(gruppe, konto) }.isSuccess }.all { it }
        lesen()
        ok && eingeladenOk
    }

    /** Verlässt die Gruppe, der Verlauf bleibt. `true` heißt geklappt. */
    suspend fun austreten(gruppe: String): Boolean = withContext(faden) {
        val b = brieftraeger ?: return@withContext false
        val ok = runCatching { b.austreten(gruppe) }.isSuccess
        lesen()
        ok
    }

    // --- Sicherung (seit M7b) --------------------------------------------------------------------------------

    /**
     * Sichert jetzt (Faden des [SicherungsDienst] oder des Knopfs, blockiert). Läuft nicht auf dem Faden der
     * Zentrale, damit Hochladen nichts aufhält. `false` heißt: später noch einmal.
     */
    fun sichern(): Boolean {
        if (!warten()) return false
        val b = brieftraeger ?: return true
        return try {
            b.sichern(APP)
            // Seit M7c: einmal in der Woche gleich danach die Probe der Wiederherstellung.
            val probe = b.letzteProbe
            if (probe == null || System.currentTimeMillis() - probe.zeit > PROBE_MS) {
                try {
                    b.probe(APP)
                } catch (_: Exception) {
                    // Die Sicherung selbst hat geklappt, die Probe kommt beim nächsten Mal.
                }
            }
            true
        } catch (_: Exception) {
            // bewusst ohne Einzelheiten (Regel 4): kein Netz, Server ohne Sicherung, Speicher voll
            false
        }
    }

    /** Zeit der letzten gespeicherten Sicherungsdatei und ungefähre Größe einer neuen, für die Seite „Sicherung“. */
    suspend fun dateiInfo(): Pair<Long?, Long>? = withContext(Dispatchers.IO) {
        val b = brieftraeger ?: return@withContext null
        runCatching { b.letzteDatei to b.dateigroesse() }.getOrNull()
    }

    /** Für den Knopf „Jetzt sichern“. */
    suspend fun jetztSichern(): Boolean = withContext(Dispatchers.IO) { sichern() }

    /**
     * Konto löschen (Paket „Store-reif“, Pflicht bei Google Play): erst beim Server, dann alles auf diesem Handy.
     * Klappt es beim Server, löscht Android alle Daten der App samt Schlüssel im Keystore und beendet sie, beim
     * nächsten Öffnen fängt Rohrpost von vorn an. Fotos und Videos in der Galerie bleiben. Scheitert es beim
     * Server, bleibt alles, wie es war.
     */
    suspend fun kontoLoeschen(): Kontoloeschung = withContext(faden) {
        val b = brieftraeger ?: return@withContext Kontoloeschung.FEHLER
        try {
            b.kontoLoeschen()
        } catch (e: Netzfehler) {
            when (e.art) {
                // Kennt der Server das Gerät nicht mehr, ist das Konto schon weg (die Antwort auf einen früheren
                // Versuch ging verloren, oder der Betreiber hat es gelöscht): dann nur noch hier aufräumen.
                Netzfehlerart.ANMELDEN -> b.beenden()
                Netzfehlerart.KEIN_NETZ, Netzfehlerart.SPAETER -> return@withContext Kontoloeschung.KEIN_NETZ
                Netzfehlerart.ABGELEHNT -> return@withContext Kontoloeschung.EIGENTUEMER
                else -> return@withContext Kontoloeschung.FEHLER
            }
        } catch (_: Exception) {
            return@withContext Kontoloeschung.FEHLER
        }
        brieftraeger = null
        telefon = null
        val am = kontext.getSystemService(ActivityManager::class.java)
        if (am?.clearApplicationUserData() != true) {
            // Sollte Android das ablehnen: selbst leeren und beenden. Ohne Ablage beginnt die App neu.
            listOf(kontext.noBackupFilesDir, kontext.filesDir, kontext.cacheDir).forEach { ordner ->
                ordner.listFiles()?.forEach { it.deleteRecursively() }
            }
            Process.killProcess(Process.myPid())
        }
        Kontoloeschung.GELOESCHT
    }

    /** Für den Knopf „Sicherung prüfen“ (seit M7c). `false` heißt: kein Netz, später noch einmal. */
    suspend fun jetztPruefen(): Boolean = withContext(Dispatchers.IO) {
        if (!warten()) return@withContext false
        val b = brieftraeger ?: return@withContext false
        runCatching { b.probe(APP) }.isSuccess
    }

    private fun probeausgang(art: Probeart) = when (art) {
        Probeart.OK -> Probeausgang.OK
        Probeart.KEINE_SICHERUNG -> Probeausgang.KEINE_SICHERUNG
        Probeart.UNLESBAR -> Probeausgang.UNLESBAR
        Probeart.ANHANG_KAPUTT -> Probeausgang.ANHANG_KAPUTT
    }

    /**
     * Der Wiederherstellungscode dieses Handys zum Zeigen, in Gruppen zu je vier Zeichen. Er entsteht beim ersten
     * Mal und bleibt. Nur für das Notfallblatt, nie in den gespeicherten Zustand der Oberfläche.
     */
    suspend fun sicherungscode(): String? = withContext(faden) {
        val b = brieftraeger ?: return@withContext null
        try {
            b.sicherungscode().anzeige
        } catch (_: Exception) {
            null
        }
    }

    /** Neue Größe gilt sofort, gemerkt wird sie auf dem eigenen Faden. */
    fun groesseWaehlen(g: Groesse) {
        groesse = g
        bereich.launch {
            try {
                ablage?.schreiben(GROESSE, g.alsBytes())
            } catch (_: Exception) {
                // Bleibt für diesen Prozess gewählt, beim nächsten Start gilt die alte.
            }
        }
    }

    private var emojisSchreiben: Job? = null

    /**
     * Ein Emoji aus der Auswahl wurde eingesetzt: gilt sofort, gemerkt wird es auf dem eigenen Faden, aber erst nach
     * einer kurzen Pause und nur der letzte Stand, damit schnelles Tippen keine Schreibvorgänge vor Push und Senden stellt.
     */
    fun emojiBenutzt(emoji: String) {
        val neu = Emojis.benutzt(emojisZuletzt, emoji)
        if (neu == emojisZuletzt) return
        emojisZuletzt = neu
        emojisSchreiben?.cancel()
        emojisSchreiben = bereich.launch {
            delay(EMOJIS_PAUSE_MS)
            try {
                ablage?.schreiben(EMOJIS, Emojis.kodieren(neu))
            } catch (_: Exception) {
                // Bleibt für diesen Prozess, beim nächsten Start gilt der alte Stand.
            }
        }
    }

    /** Der Mensch hat den Code im Passwortmanager gespeichert. Danach sichert die App gleich einmal. */
    fun codeNotiert() {
        bereich.launch {
            ablage?.schreiben(CODE_NOTIERT, byteArrayOf(1))
            lesen()
            SicherungsDienst.bald(kontext)
        }
    }

    /**
     * Legt den Code vertraulich in die Zwischenablage (Android zeigt ihn dann nicht in der Vorschau, Tastaturen
     * merken ihn sich nicht) und leert sie nach einer Minute wieder, solange die App läuft.
     */
    fun codeKopieren(code: String) {
        val ablageDienst = kontext.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("Rohrpost", code)
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        ablageDienst.setPrimaryClip(clip)
        bereich.launch {
            delay(ABLAGE_LEEREN_MS)
            try {
                ablageDienst.clearPrimaryClip()
            } catch (_: Exception) {
                // Android lässt im Hintergrund nicht immer, dann bleibt er bis zum nächsten Kopieren
            }
        }
    }

    /**
     * Einladung für ein neues Handy eines Menschen, der schon da ist (nur das Handy des Eigentümers). Ergebnis ist der Text
     * für den QR-Code. Erst wenn das neue Handy ihn einlöst, hört das alte auf.
     */
    suspend fun ersatzEinladen(konto: String): Result<String> = withContext(faden) {
        val b = brieftraeger ?: return@withContext Result.failure(IllegalStateException())
        versuchen { b.ersatzEinladen(konto).zuText() }
    }

    /** Ob ein getippter Wiederherstellungscode die richtige Form hat (64 Zeichen, die libsignal annimmt). */
    fun codePasst(eingabe: String): Boolean = runCatching { Sicherungscode.lesen(eingabe) != null }.getOrDefault(false)

    /**
     * Neues Handy mit Ersatzeinladung und Wiederherstellungscode: löst die Einladung ein und holt die Chats. Scheitert
     * schon das Einlösen, bleibt alles wie vorher (Fehler zurück). Scheitert danach das Zurückholen, ist das Handy
     * angemeldet und zeigt [Lage.Wiederherstellen]. `null` heißt geklappt. Mit [datei] kommen die Chats auch aus einer
     * Sicherungsdatei (Paket „Chats als Datei“).
     */
    suspend fun wiederherstellen(code: Einladungscode, eingabe: String, datei: Uri? = null): Einrichtfehler? = withContext(faden) {
        val a = ablage ?: return@withContext Einrichtfehler.ANDERS
        if (brieftraeger != null) return@withContext null
        val sicherungscode = runCatching { Sicherungscode.lesen(eingabe) }.getOrNull() ?: return@withContext Einrichtfehler.SICHERUNGSCODE
        // Erst die Datei ansehen: Ein Fehlgriff soll die Einladung nicht verbrauchen.
        if (datei != null && !dateisicherung.passt(datei)) return@withContext Einrichtfehler.DATEI
        if (!Brieftraeger.wiederherstellungOffen(a)) {
            versuchen { Brieftraeger.ersatzAnnehmen(a, code) }.exceptionOrNull()?.let { return@withContext fehler(it) }
        }
        ersatzcode = eingabe
        fortsetzenMit(a, sicherungscode, datei, nurDatei = false)
    }

    /** Nach [Lage.Wiederherstellen]: noch einmal mit diesem Code. `null` heißt geklappt. [nurDatei] wie in [Brieftraeger.fortsetzen]. */
    suspend fun fortsetzen(eingabe: String, datei: Uri? = null, nurDatei: Boolean = false): Einrichtfehler? = withContext(faden) {
        val a = ablage ?: return@withContext Einrichtfehler.ANDERS
        if (brieftraeger != null) return@withContext null
        val sicherungscode = runCatching { Sicherungscode.lesen(eingabe) }.getOrNull() ?: return@withContext Einrichtfehler.SICHERUNGSCODE
        if (datei != null && !dateisicherung.passt(datei)) return@withContext Einrichtfehler.DATEI
        ersatzcode = eingabe
        fortsetzenMit(a, sicherungscode, datei, nurDatei)
    }

    private fun fortsetzenMit(a: Ablage, code: Sicherungscode, datei: Uri?, nurDatei: Boolean): Einrichtfehler? {
        val eigentuemer = Brieftraeger.wiederherstellungEigentuemer(a)
        val ergebnis = versuchen { Brieftraeger.fortsetzen(a, code, APP, anhaenge = anhaenge, datei = datei?.let { uri -> { dateisicherung.oeffnen(uri) } }, nurDatei = nurDatei) }
        ergebnis.getOrNull()?.let { b ->
            // Wer den Code eben getippt hat, hat ihn auch gespeichert.
            a.schreiben(CODE_NOTIERT, byteArrayOf(1))
            // Das Konto des Eigentümers lädt ein, auch wenn die Sicherung älter ist als dieser Schlüssel (seit M7d).
            if (eigentuemer) a.schreiben(DARF_EINLADEN, byteArrayOf(1))
            annehmen(b)
            SicherungsDienst.bald(kontext)
            // Was die Datei darüber hinaus hat, kommt nach und nach dazu, vor allem Fotos und Dateien.
            if (datei != null) dateisicherung.einspielen(datei)
            ersatzVergessen()
            return null
        }
        val f = when (val e = ergebnis.exceptionOrNull()) {
            is Protokollfehler -> when {
                e.art == Fehlerart.ANDERE_SICHERUNG -> Einrichtfehler.ANDERE_SICHERUNG
                e.art != Fehlerart.UNGUELTIG -> Einrichtfehler.ANDERS
                datei != null -> Einrichtfehler.DATEI_CODE
                else -> Einrichtfehler.SICHERUNGSCODE
            }
            is Netzfehler -> if (e.art == Netzfehlerart.UNBEKANNT) Einrichtfehler.KEINE_SICHERUNG else fehler(e)
            null -> Einrichtfehler.ANDERS
            else -> fehler(e)
        }
        lage = wiederherstellenLage(a, f)
        return f
    }

    /**
     * Ohne alte Chats weiter (niemand hat den Code oder es gibt keine Sicherung): neuer Schlüssel, die Kontakte
     * sehen einen Schlüsselwechsel. Mit [code] wird die Ersatzeinladung erst eingelöst. `null` heißt geklappt.
     */
    suspend fun ohneSicherungWeiter(code: Einladungscode?, name: String): Einrichtfehler? = withContext(faden) {
        val a = ablage ?: return@withContext Einrichtfehler.ANDERS
        if (brieftraeger != null) return@withContext null
        if (!Brieftraeger.wiederherstellungOffen(a)) {
            if (code == null) return@withContext Einrichtfehler.ANDERS
            versuchen { Brieftraeger.ersatzAnnehmen(a, code) }.exceptionOrNull()?.let { return@withContext fehler(it) }
        }
        val eigentuemer = Brieftraeger.wiederherstellungEigentuemer(a)
        val ergebnis = versuchen { Brieftraeger.ohneSicherungWeiter(a, name, anhaenge = anhaenge) }
        ergebnis.getOrNull()?.let { b ->
            // Ohne Sicherung fehlt auch das Merkmal, dass das Handy des Eigentümers einladen darf (seit M7d).
            if (eigentuemer) a.schreiben(DARF_EINLADEN, byteArrayOf(1))
            annehmen(b)
            SicherungsDienst.bald(kontext)
            ersatzVergessen()
        }
        ergebnis.exceptionOrNull()?.let(::fehler)
    }

    private fun ersatzVergessen() {
        ersatzdatei = null
        ersatzcode = ""
    }

    private inline fun <T> versuchen(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun fehler(e: Throwable): Einrichtfehler = when (e) {
        is Netzfehler -> when (e.art) {
            Netzfehlerart.KEIN_NETZ -> Einrichtfehler.KEIN_NETZ
            Netzfehlerart.ABGELEHNT, Netzfehlerart.ANMELDEN, Netzfehlerart.UNBEKANNT -> Einrichtfehler.ABGELEHNT
            else -> Einrichtfehler.ANDERS
        }
        is IllegalArgumentException -> if (e.message == "Serveradresse ungültig") Einrichtfehler.ADRESSE else Einrichtfehler.CODE
        is Protokollfehler -> Einrichtfehler.ANDERS
        else -> Einrichtfehler.ANDERS
    }

    // --- Push (seit M5c) -------------------------------------------------------------------------------------

    /**
     * Schaltet Firebase Messaging ein (erst wenn das Handy eingerichtet ist, vorher spricht die App nicht mit
     * Google) und meldet das Token beim eigenen Server an. Ohne google-services.json im Bau gibt es kein Firebase,
     * die App holt dann nur ab, solange sie offen ist.
     */
    private fun pushEinschalten() {
        if (FirebaseApp.getApps(kontext).isEmpty()) {
            if (!ohneFirebaseVermerkt) vermerken(Zustellereignis.OHNE_FIREBASE)
            ohneFirebaseVermerkt = true
            return
        }
        // Kommt die Kennung nicht binnen einer Minute beim Server an, zeigt der Selbstcheck Rot.
        if (pushStand == Pushstand.MELDET) {
            bereich.launch {
                delay(PUSH_WARTEN_MS)
                if (pushStand == Pushstand.MELDET) pushStand = Pushstand.WARTET
            }
        }
        val messaging = FirebaseMessaging.getInstance()
        messaging.isAutoInitEnabled = true
        // Die Kennung (FID) kommt im PushDienst an (onRegistered) und dann über tokenMelden zum Server.
        messaging.register()
        vermerken(Zustellereignis.KENNUNG_ANGEFRAGT)
    }

    /**
     * Neue oder bekannte Push-Kennung (seit firebase-messaging 26 die Firebase Installation ID, der Server nennt
     * sie weiter Token): einmal je Prozess und nach jeder Änderung beim Server anmelden.
     */
    fun tokenMelden(token: String) {
        bereich.launch {
            val b = brieftraeger ?: return@launch
            val a = ablage ?: return@launch
            val bytes = token.toByteArray()
            letzteKennung = token
            // Die FID (ohne Doppelpunkt) hat Vorrang: Ein altes Registrierungstoken ersetzt keine gemeldete FID.
            val gemeldet = a.lesen(PUSH_TOKEN)?.let { String(it) }
            if (':' in token && gemeldet != null && ':' !in gemeldet) return@launch
            if (tokenGemeldet && a.lesen(PUSH_TOKEN)?.contentEquals(bytes) == true) return@launch
            try {
                b.pushToken(token)
                a.schreiben(PUSH_TOKEN, bytes)
                tokenGemeldet = true
                pushStand = Pushstand.ANGEMELDET
                vermerken(Zustellereignis.KENNUNG_GEMELDET)
            } catch (_: Exception) {
                vermerken(Zustellereignis.KENNUNG_GESCHEITERT)
                // bewusst still: beim nächsten Öffnen oder wenn das Internet wieder da ist, erneut (Regel 4).
                // Der Selbstcheck zeigt es rot, auch wenn eine ältere Kennung schon einmal angemeldet war.
                pushStand = Pushstand.WARTET
            }
        }
    }

    /**
     * „Erneut versuchen“ im Selbstcheck: Eine schon bekannte Kennung gleich noch einmal beim Server anmelden
     * (Firebase meldet eine unveränderte nicht unbedingt neu), sonst Firebase noch einmal fragen.
     */
    fun pushErneut() {
        bereich.launch {
            if (brieftraeger == null || pushStand == Pushstand.OHNE_FIREBASE) return@launch
            pushStand = Pushstand.MELDET
            tokenGemeldet = false
            val kennung = letzteKennung
            if (kennung != null) tokenMelden(kennung) else pushEinschalten()
        }
    }

    /**
     * Ein Push ist da (Faden des Dienstes, blockiert). Wartet, bis die Ablage offen ist, und gibt die Daten dem
     * Briefträger. Klappt die Quittung oder das Abholen nicht, holt der [NachholDienst] nach, sobald es Netz gibt.
     */
    fun pushEmpfangen(daten: Map<String, String>, ereignis: Zustellereignis) {
        vermerken(ereignis)
        if (!warten()) {
            NachholDienst.planen(kontext)
            // Die Zeit von Android ist hier fast verbraucht: nicht noch auf das Protokoll warten.
            vermerken(Zustellereignis.PUSH_GESCHEITERT)
            return
        }
        // Paket „Mitmachen“: Jemand bittet um Aufnahme. Der Push trägt nur `m`, die Anfrage holt das Handy selbst.
        if (daten.containsKey("m")) {
            if (!anfragenLadenJetzt(melden = true)) {
                // Ohne Netz oder Server: später noch einmal, sonst läge die Anfrage bis zum nächsten App-Start.
                ablage?.schreiben(ANFRAGE_NACHHOLEN, byteArrayOf(1))
                NachholDienst.planen(kontext)
            }
            return
        }
        val b = brieftraeger ?: return
        try {
            b.push(daten)
            vermerkenUndWarten(Zustellereignis.PUSH_VERARBEITET)
        } catch (_: Exception) {
            NachholDienst.planen(kontext)
            vermerkenUndWarten(Zustellereignis.PUSH_GESCHEITERT)
        }
    }

    /** Google hat Pushs verworfen: alles abholen (siehe [NachholDienst]). */
    fun pushsVerworfen() {
        NachholDienst.planen(kontext)
        vermerkenUndWarten(Zustellereignis.PUSHS_VERWORFEN)
    }

    /**
     * Hält [ereignis] im Zustellprotokoll fest (nur Uhrzeit und Ereignis, AGENTS.md Regel 4). Von jedem Faden aus,
     * geschrieben wird auf dem eigenen. In die Ablage erst, wenn das Handy eingerichtet ist, vorher nur im Speicher.
     */
    fun vermerken(ereignis: Zustellereignis): Job = vermerken(ereignis, sofort = false)

    /**
     * Gespeichert wird gesammelt ([PROTOKOLL_SAMMELN_MS] nach dem ersten offenen Eintrag), damit nicht jeder
     * Eintrag das ganze Protokoll in die Ablage schreibt. [sofort] schreibt gleich alles Offene.
     */
    private fun vermerken(ereignis: Zustellereignis, sofort: Boolean): Job = vermerken(ereignis, 0, sofort)

    private fun vermerken(ereignis: Zustellereignis, zahl: Long, sofort: Boolean): Job {
        val zeit = System.currentTimeMillis()
        return bereich.launch {
            protokoll = Zustellprotokoll.anhaengen(protokoll, Zustelleintrag(zeit, ereignis, zahl), System.currentTimeMillis())
            zustellprotokoll = protokoll.asReversed().toList()
            protokollOffen = true
            if (sofort) {
                protokollSchreiben()
            } else if (!protokollGeplant) {
                protokollGeplant = true
                bereich.launch {
                    delay(PROTOKOLL_SAMMELN_MS)
                    protokollGeplant = false
                    protokollSchreiben()
                }
            }
        }
    }

    /** Schreibt das Protokoll in die Ablage, wenn etwas offen ist und das Handy eingerichtet ist (eigener Faden). */
    private fun protokollSchreiben() {
        val a = ablage ?: return
        if (!protokollOffen || brieftraeger == null) return
        try {
            a.schreiben(PROTOKOLL, Zustellprotokoll.kodieren(protokoll))
            protokollOffen = false
        } catch (_: Exception) {
            // bewusst still: nur ein Protokoll, der nächste Eintrag schreibt alles neu (Regel 4)
        }
    }

    /** Wie [vermerken], schreibt aber sofort und wartet kurz, falls Android den Prozess gleich beendet. */
    private fun vermerkenUndWarten(ereignis: Zustellereignis) {
        val auftrag = vermerken(ereignis, sofort = true)
        runBlocking { withTimeoutOrNull(PROTOKOLL_WARTEN_MS) { auftrag.join() } }
    }

    /** Gespeichertes Protokoll vor das legen, was dieser Prozess schon im Speicher gesammelt hat (eigener Faden). */
    private fun protokollLaden(a: Ablage) {
        val gespeichert = try {
            Zustellprotokoll.lesen(a.lesen(PROTOKOLL))
        } catch (_: Exception) {
            emptyList() // nur ein Protokoll, ein Lesefehler darf den Start nicht aufhalten
        }
        val jetzt = System.currentTimeMillis()
        protokoll = (gespeichert + protokoll).fold(emptyList()) { alt, e -> Zustellprotokoll.anhaengen(alt, e, jetzt) }
        zustellprotokoll = protokoll.asReversed().toList()
        protokollGeladen = true
    }

    private fun verbindungVermerken(v: Verbindung) {
        if (v == letzteVerbindung || v == Verbindung.VERBINDET) return
        val vorher = letzteVerbindung
        letzteVerbindung = v
        when (v) {
            Verbindung.VERBUNDEN -> vermerken(Zustellereignis.VERBUNDEN)
            Verbindung.KEIN_NETZ -> vermerken(Zustellereignis.KEIN_SERVER)
            Verbindung.AUS -> if (vorher != null) vermerken(Zustellereignis.GETRENNT)
            else -> Unit
        }
    }

    /** Holt das Postfach ab (für den [NachholDienst]). `false` heißt: später noch einmal. */
    fun nachholen(): Boolean {
        if (!warten()) return false
        val b = brieftraeger ?: return true
        // Der Merker liegt in der Ablage, weil der Auftrag auch in einem neuen Prozess laufen kann.
        val anfrageOffen = ablage?.lesen(ANFRAGE_NACHHOLEN) != null
        val anfrageFertig = !anfrageOffen || (anfragenLadenJetzt(melden = true) && run { ablage?.loeschen(ANFRAGE_NACHHOLEN); true })
        val geklappt = try {
            b.abholen()
            // Seit dem Paket „Android Auto“ auch den Ausgang, etwa eine Antwort aus der Benachrichtigung.
            b.zustellen()
        } catch (e: Netzfehler) {
            // Abgemeldet oder abgelehnt hilft kein neuer Versuch.
            e.art == Netzfehlerart.ANMELDEN || e.art == Netzfehlerart.ABGELEHNT
        } catch (_: Exception) {
            false
        }
        vermerkenUndWarten(if (geklappt && anfrageFertig) Zustellereignis.NACHGEHOLT else Zustellereignis.NACHHOLEN_GESCHEITERT)
        return geklappt && anfrageFertig
    }

    private fun warten(): Boolean = runBlocking { withTimeoutOrNull(WARTEN_MS) { bereit.await() } } != null

    /** Eine Benachrichtigung will das Gespräch [konto] öffnen. Nur bekannte Gespräche zählen. */
    fun zeigen(konto: String?) {
        // Die Oberfläche öffnet es nur, wenn es das Gespräch gibt. Hier nur die Form einer Kontokennung.
        if (konto != null && konto.length == 36 && runCatching { UUID.fromString(konto) }.isSuccess) ziel = konto
    }

    fun zielErledigt() {
        ziel = null
    }

    /** Ob die App schon einmal nach der Ausnahme vom Akkusparen gefragt hat (nur einmal von selbst). */
    suspend fun akkuGefragt(): Boolean = withContext(faden) {
        val a = ablage ?: return@withContext true
        if (a.lesen(AKKU_GEFRAGT) != null) return@withContext true
        a.schreiben(AKKU_GEFRAGT, byteArrayOf(1))
        false
    }

    // --- Netz -----------------------------------------------------------------------------------------------

    /** Kommt das Internet wieder, wird sofort neu verbunden statt bis zu einer Minute zu warten. */
    private fun netzBeobachten() {
        val verwaltung = kontext.getSystemService(ConnectivityManager::class.java) ?: return
        handynetz = netzJetzt(verwaltung)
        auffrischen()
        verwaltung.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, faehigkeiten: NetworkCapabilities) {
                netzMelden(mitInternet(faehigkeiten))
            }

            override fun onLost(network: Network) {
                // Kann für das vorige Netz nach dem neuen kommen (Wechsel WLAN zu Mobilfunk): neu fragen statt `false`.
                netzMelden(netzJetzt(verwaltung))
            }

            override fun onAvailable(network: Network) {
                bereich.launch {
                    val b = brieftraeger ?: return@launch
                    if ((sichtbar || imAnruf) && b.verbindung != Verbindung.VERBUNDEN) b.verbinden()
                    b.anstossen()
                    if (!tokenGemeldet) pushEinschalten()
                }
            }
        })
    }

    private fun mitInternet(f: NetworkCapabilities?): Boolean =
        f != null && f.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            f.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private fun netzJetzt(verwaltung: ConnectivityManager): Boolean =
        mitInternet(verwaltung.activeNetwork?.let { verwaltung.getNetworkCapabilities(it) })

    /**
     * Reißt die Verbindung ab, fragt die Zentrale Android sofort selbst, statt auf `onLost` zu warten (der Websocket
     * merkt es oft zuerst). Meldet Android dann noch Internet, bittet sie es einmal je Ausfall, das Netz neu zu prüfen
     * (`reportNetworkConnectivity`): Ist nur das WLAN zu Hause ohne Internet, fällt „geprüft“ dann weg, und der Streifen
     * sagt „kein Internet“ statt „Server nicht erreichbar“.
     */
    private fun netzNachpruefen(v: Verbindung) {
        if (v != Verbindung.KEIN_NETZ) {
            netzGemeldet = false
            return
        }
        val verwaltung = kontext.getSystemService(ConnectivityManager::class.java) ?: return
        handynetz = netzJetzt(verwaltung)
        if (handynetz && !netzGemeldet) {
            netzGemeldet = true
            verwaltung.activeNetwork?.let { verwaltung.reportNetworkConnectivity(it, false) }
        }
    }

    private fun netzMelden(da: Boolean) {
        if (handynetz == da) return
        handynetz = da
        auffrischen()
    }

    private companion object {
        /** Merkt sich, dass dieses Handy das erste Konto hat und einladen darf. Kein Teil des Kerns. */
        const val DARF_EINLADEN = "app/darf-einladen"

        /** Paket „Mitmachen“: Pause nach einem Netzfehler, bevor das Handy wieder nach der Freigabe fragt. */
        private const val MITMACHEN_PAUSE_MS = 15_000L

        /** Zuletzt beim Server angemeldetes FCM-Token (seit M5c). */
        const val PUSH_TOKEN = "app/push-token"

        /** Zustellprotokoll, nur auf diesem Handy, nicht in der Sicherung (siehe [APP]). */
        const val PROTOKOLL = "app/zustellprotokoll"

        /** So lange sammelt das Zustellprotokoll Einträge, bevor es sie speichert. */
        private const val PROTOKOLL_SAMMELN_MS = 2_000L

        /** So lange wartet ein Push höchstens, bis sein Eintrag im Zustellprotokoll gespeichert ist. */
        private const val PROTOKOLL_WARTEN_MS = 2_000L

        /** So lange darf das Anmelden der Push-Kennung dauern, bevor der Selbstcheck Rot zeigt. */
        const val PUSH_WARTEN_MS = 60_000L

        /** Einmal von selbst nach der Ausnahme vom Akkusparen gefragt (seit M5c). */
        const val AKKU_GEFRAGT = "app/akku-gefragt"

        /** Ein Mitmachen-Push kam, die Anfrage ließ sich nicht laden: der [NachholDienst] holt sie nach (nur dieses Handy). */
        const val ANFRAGE_NACHHOLEN = "app/anfrage-nachholen"

        /** Der Mensch hat den Wiederherstellungscode im Passwortmanager gespeichert (seit M7b). */
        const val CODE_NOTIERT = "app/code-notiert"

        /** Nach einer Änderung sucht die Galerie nur in so vielen der letzten Nachrichten je Gespräch. */
        const val ZULETZT = 50

        /**
         * Paket „Pixel-Abschrift“: der Text je eingehender Sprachnachricht, `app/pixelabschrift/<gespräch>/<kennung>`,
         * UTF-8, leer heißt „nichts zu verstehen“. Nur auf diesem Handy, nicht in der Sicherung.
         */
        const val ABSCHRIFT = "app/pixelabschrift/"

        /** Da (leer), sobald die Reste der Abschrift mit whisper.cpp weggeräumt sind ([abschriftReste]). */
        private const val PIXEL_MARKE = "app/abschrift-bereinigt"

        /** Nach einem „nein“ der Erkennung früher nicht noch einmal fragen. */
        private const val PIXEL_NEU_PRUEFEN_MS = 10 * 60_000L

        /** So lange wartet die Benachrichtigung einer neuen Sprachnachricht höchstens auf ihren Text. */
        const val ABSCHRIFT_WARTEN_MS = 20_000L

        /** Ältere Sprachnachrichten schreibt Rohrpost nicht mehr ab (etwa nach langer Zeit ohne Netz). */
        const val ABSCHRIFT_ALTER_MS = 24 * 60 * 60_000L

        /** Fotos und Videos kommen nicht in die Galerie (ausgeschaltet unter „Über Rohrpost“, sonst an, je Handy). */
        const val GALERIE_AUS = "app/galerie-aus"
        /** Link-Vorschau aus: Rohrpost ruft keine verlinkten Seiten ab (Datei da = aus, sonst an). */
        const val LINKVORSCHAU_AUS = "app/linkvorschau-aus"

        /** Paket „Stummschalten“: Konto und Ende je Zeile, nur auf diesem Handy ([Stummschaltung]). */
        const val STUMM = "app/stumm"
        /** Stufe 1 (Teil 3): Datei da = weiche Übergänge aus. */
        const val UEBERGAENGE_AUS = "app/uebergaenge-aus"

        const val NEUIGKEITEN_AN = "app/neuigkeiten-an"
        const val NEUIGKEITEN_AUS = "app/neuigkeiten-aus"
        const val NEUIGKEITEN_GELESEN = "app/neuigkeiten-gelesen"

        /** Seit dem Paket „Angehört“: ab wann der Punkt an ungehörten Sprachnachrichten gilt (8 Bytes, ms). */
        const val HOEREN_AB = "app/hoeren-ab"

        /**
         * Je Nachricht, deren Foto oder Video schon in der Galerie liegt: `app/galerie/<gespräch>/<kennung>`. Nicht
         * in der Sicherung, ein neues Handy legt sie selbst wieder ab, sobald die Anhänge geladen sind.
         */
        const val GALERIE = "app/galerie/"

        /** Gewählte [Groesse] in Prozent, ein Byte (seit 07.12.2026). Nur für dieses Handy, nicht in der Sicherung. */
        const val GROESSE = "app/groesse"

        /**
         * Zuletzt benutzte Emojis der Auswahl (Paket „Emoji-Auswahl“), eine Zeile je Emoji, höchstens
         * [Emojis.ZULETZT_MAX]. Nur in der verschlüsselten Ablage dieses Handys, nicht in der Sicherung.
         */
        const val EMOJIS = "app/emojis"

        /** So lange wartet das Merken der zuletzt benutzten Emojis auf weitere. */
        private const val EMOJIS_PAUSE_MS = 2_000L

        /**
         * Schlüssel der App, die mit in die Sicherung gehen (seit M7b): ob das Handy einladen darf und ob der Code
         * gespeichert ist. Push-Kennung, Akku-Frage und Galerie nicht, die gelten nur für ein Handy (und ältere
         * Fassungen lehnen unbekannte Schlüssel in der Sicherung ab).
         */
        val APP = setOf(DARF_EINLADEN, CODE_NOTIERT)

        /** So oft prüft die App die Sicherung von selbst (seit M7c). */
        private const val PROBE_MS = 7L * 24 * 60 * 60 * 1000

        /** So lange bleibt ein kopierter Code in der Zwischenablage. */
        const val ABLAGE_LEEREN_MS = 60_000L

        /** So lange wartet ein Push höchstens auf die Ablage (Android gibt etwa 20 Sekunden). */
        const val WARTEN_MS = 10_000L

        /** Fotos bis zu dieser Kante (Blasen) bleiben im Arbeitsspeicher, größere (Vollbild) nicht. */
        const val VORSCHAU_KANTE = 720

        /** Höchstens so viele Bytes an Vorschauen im Arbeitsspeicher (etwa 20 Fotos). */
        const val VORSCHAUEN_BYTES = 24 * 1024 * 1024

        /** Breite des ersten Bilds einer Videonotiz in der Blase (Paket „Videonotizen“). */
        const val VIDEOBILD_KANTE = 440
    }
}
