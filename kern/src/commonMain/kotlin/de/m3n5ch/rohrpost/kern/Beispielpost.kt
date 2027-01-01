package de.m3n5ch.rohrpost.kern

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Der [Briefdienst] der Demoansicht (docs/MICROSOFT-STORE.md): Chats mit erfundenen Menschen zum Ausprobieren, ohne
 * Konto, Handy und Server. Es gibt hier kein [Postamt], kein [Geraet] und damit weder Netz noch Schlüssel, und alles
 * liegt nur im Arbeitsspeicher, bis die Ansicht zugeht. Wer schreibt, bekommt nach [pauseMs] eine der festen [antworten].
 *
 * Womit sie beginnt, legen [mensch], [gruppe], [ablegen] und [anhangAblegen] fest. Wo das Format einen Schlüssel
 * verlangt (Kontaktcode, Anhang), stehen Nullen, der [server] ist eine Adresse, die es nicht geben kann.
 */
class Beispielpost(
    konto: String,
    override val kontoname: String,
    private val antworten: List<String>,
    private val pauseMs: Long = 1_200,
) : Briefdienst, AutoCloseable {
    private val ablage = SpeicherAblage()
    private val anhaenge = SpeicherAnhangsablage()
    private val beobachter = CopyOnWriteArrayList<Beobachter>()
    private val sperre = Any()
    private val bote: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "Beispielpost").apply { isDaemon = true } }
    private var geantwortet = 0

    override val adresse = Geraeteadresse(konto, 2)
    override val verlauf: Verlauf = Verlauf(ablage)
    override val server: String get() = SERVER
    override val verbindung: Verbindung get() = Verbindung.VERBUNDEN
    override val beispiel: Boolean get() = true

    // --- Womit die Ansicht beginnt --------------------------------------------------------------------------

    fun mensch(konto: String, name: String) = aendern { it.gespraechAnlegen(konto, name) }

    /** Eine Gruppe von [ersteller], die Mitglieder samt dem eigenen Konto müssen schon da sein. */
    fun gruppe(kennung: String, name: String, ersteller: String, mitglieder: List<String>) =
        aendern { it.gruppeSetzen(Gruppe(kennung, name, ersteller, details(it, mitglieder), 1, aktiv = true)) }

    /** Ein Text von [von], `null` heißt vom eigenen Konto. Eingehende sind gelesen, außer mit [neu]. */
    fun ablegen(gespraech: String, von: String?, text: String, zeit: Long, neu: Boolean = false): Nachrichtenkennung =
        aendern { anlegen(it, gespraech, von, Nachrichtenart.TEXT, text, zeit, neu) }

    fun anhangAblegen(gespraech: String, von: String?, bytes: ByteArray, art: String, zeit: Long, dauerMs: Long = 0, text: String? = null, neu: Boolean = false): Nachrichtenkennung {
        val eintrag = einlagern(ByteArrayInputStream(bytes), bytes.size.toLong(), art, null, dauerMs)
        return aendern { v -> anlegen(v, gespraech, von, Nachrichtenart.ANHANG, text, zeit, neu).also { v.anhangSetzen(gespraech, it, eintrag) } }
    }

    /** Eine Abstimmung samt [stimmen] (Konto und gewählte Antwort). */
    fun abstimmungAblegen(gespraech: String, von: String?, frage: String, antworten: List<String>, stimmen: Map<String, Int>, zeit: Long): Nachrichtenkennung = aendern { v ->
        anlegen(v, gespraech, von, Nachrichtenart.ABSTIMMUNG, frage, zeit, false).also { k ->
            v.abstimmungSetzen(gespraech, k, antworten, false)
            for ((wer, nummer) in stimmen) v.abstimmen(gespraech, k, wer, listOf(nummer), zeit)
        }
    }

    /** [von] gibt den Menschen [wen] weiter, „Hinzufügen“ legt ihn dann an. */
    fun kontaktkarteAblegen(gespraech: String, von: String, wen: String, name: String, zeit: Long): Nachrichtenkennung = aendern { v ->
        anlegen(v, gespraech, von, Nachrichtenart.KONTAKTKARTE, name, zeit, false).also {
            v.kontaktSetzen(gespraech, it, Kontaktvermerk(Kontaktstufe.JA, zeit + Brieftraeger.KONTAKTFRAGE_MS, wen, code(wen, name)))
        }
    }

    fun reaktionAblegen(gespraech: String, kennung: Nachrichtenkennung, wer: String, emoji: String, zeit: Long) {
        aendern { it.reagieren(gespraech, kennung, wer, emoji, zeit) }
    }

    fun anrufAblegen(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long, video: Boolean, zeit: Long) {
        aendern {
            it.anlegen(
                konto, Nachrichtenkennung.neu(), if (eingehend) Richtung.EIN else Richtung.AUS, Nachrichtenart.ANRUF, null, zeit, zeit,
                if (eingehend) Zustand.GELESEN else Zustand.GESENDET, anruf = Anrufvermerk(ausgang, dauerMs, video),
            )
        }
    }

    private fun anlegen(v: Verlauf, gespraech: String, von: String?, art: Nachrichtenart, text: String?, zeit: Long, neu: Boolean): Nachrichtenkennung {
        val kennung = Nachrichtenkennung.neu()
        val zustand = if (von == null) Zustand.GELESEN else if (neu) Zustand.NEU else Zustand.GELESEN
        // Wer schrieb, steht wie im Betrieb nur bei Gruppen dabei.
        v.anlegen(gespraech, kennung, if (von == null) Richtung.AUS else Richtung.EIN, art, text, zeit, zeit, zustand, von = von?.takeIf { v.gruppe(gespraech) != null })
        // Eigenes in einer Gruppe haben alle gelesen, sonst fehlten bei „Wer hat es gelesen?“ die Namen.
        if (von == null) v.gruppe(gespraech)?.let { v.hakenAnlegen(gespraech, kennung, andere(it), Zustand.GELESEN) }
        return kennung
    }

    // --- Schreiben und Antworten ----------------------------------------------------------------------------

    override fun schreiben(konto: String, text: String, antwortAuf: Nachrichtenkennung?): Nachricht {
        require(text.isNotBlank()) { "Leerer Text" }
        return senden(konto, Nachrichtenart.TEXT, text, antwortAuf)
    }

    /** Legt Eigenes ab, zeigt nacheinander die Haken und lässt danach jemanden antworten. */
    private fun senden(konto: String, art: Nachrichtenart, text: String?, antwortAuf: Nachrichtenkennung? = null, dazu: (Verlauf, Nachrichtenkennung) -> Unit = { _, _ -> }): Nachricht {
        val kennung = Nachrichtenkennung.neu()
        val jetzt = System.currentTimeMillis()
        val n = aendern { v ->
            require(v.gibtEs(konto) && kannReagierenIn(konto)) { "Kein Gespräch" }
            val zitat = antwortAuf?.let { v.nachricht(konto, it) }?.takeIf(::kannAntworten)?.let { Zitat.aus(it, adresse.konto) }
            v.anlegen(konto, kennung, Richtung.AUS, art, text, jetzt, jetzt, Zustand.GESENDET, zitat = zitat)
            dazu(v, kennung)
            v.gruppe(konto)?.let { v.hakenAnlegen(konto, kennung, andere(it)) }
            v.nachricht(konto, kennung)!!
        }
        haken(konto, kennung, Zustand.ANGEKOMMEN, 1)
        haken(konto, kennung, Zustand.GELESEN, 2)
        spaeter(3) {
            aendern { v ->
                // Inzwischen verlassen: Dann kommt auch nichts mehr.
                if (!kannReagierenIn(konto)) return@aendern
                val wer = v.gruppe(konto)?.let { andere(it).first() } ?: konto
                anlegen(v, konto, wer, Nachrichtenart.TEXT, antworten[geantwortet++ % antworten.size], System.currentTimeMillis(), neu = true)
            }
        }
        return n
    }

    private fun haken(konto: String, kennung: Nachrichtenkennung, zustand: Zustand, pausen: Int) = spaeter(pausen) {
        aendern { v ->
            val g = v.gruppe(konto)
            if (g == null) v.zustandSetzen(konto, kennung, zustand) else for (m in andere(g)) v.hakenSetzen(konto, kennung, m, zustand)
        }
    }

    override fun kannAntworten(n: Nachricht): Boolean = n.geloescht == null && n.art in Brieftraeger.MARKIERBAR

    override fun kannBearbeiten(n: Nachricht): Boolean =
        n.geloescht == null && n.richtung == Richtung.AUS && n.art == Nachrichtenart.TEXT && kannReagierenIn(n.gespraech) &&
            System.currentTimeMillis() - n.zeit in 0..Brieftraeger.BEARBEITEN_MS

    override fun bearbeiten(konto: String, kennung: Nachrichtenkennung, text: String): Nachricht {
        require(text.isNotBlank()) { "Leerer Text" }
        return aendernAn(konto, kennung, ::kannBearbeiten) { v, alt -> v.bearbeiten(konto, kennung, text, zeitNach(alt.bearbeitet)) }
    }

    override fun kannWeiterleiten(n: Nachricht): Boolean = n.geloescht == null && when (n.art) {
        Nachrichtenart.TEXT -> !n.text.isNullOrBlank()
        Nachrichtenart.ANHANG -> n.anhang?.stand == Anhangsstand.DA
        else -> false
    }

    override fun weiterleiten(von: String, kennung: Nachrichtenkennung, an: String): Nachricht {
        val n = verlauf.nachricht(von, kennung)
        require(n != null && kannWeiterleiten(n)) { "Das lässt sich nicht weiterleiten" }
        val a = n.anhang ?: return schreiben(an, n.text!!)
        val bytes = anhangBytes(von, kennung)
        return anhangSenden(an, ByteArrayInputStream(bytes), bytes.size.toLong(), a.art, a.name, a.dauerMs, n.text)
    }

    override fun kannLoeschen(n: Nachricht): Boolean = n.geloescht == null && n.art in Brieftraeger.LOESCHBAR

    override fun kannFuerAlleLoeschen(n: Nachricht): Boolean =
        n.richtung == Richtung.AUS && kannReagieren(n)

    override fun loeschen(konto: String, kennung: Nachrichtenkennung, fuerAlle: Boolean): Nachricht =
        aendernAn(konto, kennung, if (fuerAlle) ::kannFuerAlleLoeschen else ::kannLoeschen) { v, _ ->
            v.anhang(konto, kennung)?.let { anhaenge.loeschen(it.lokal) }
            v.geloeschtSetzen(konto, kennung, if (fuerAlle) Loeschart.FUER_ALLE else Loeschart.BEI_MIR)
        }

    override fun kannReagieren(n: Nachricht): Boolean = kannAntworten(n) && kannReagierenIn(n.gespraech)

    override fun kannReagierenIn(gespraech: String): Boolean = verlauf.gruppe(gespraech)?.let { it.aktiv && andere(it).isNotEmpty() } ?: true

    override fun reagieren(konto: String, kennung: Nachrichtenkennung, emoji: String): Nachricht {
        require(Inhalt.emojiGueltig(emoji)) { "Emoji ungültig" }
        return aendernAn(konto, kennung, ::kannReagieren) { v, _ -> v.reagieren(konto, kennung, adresse.konto, emoji, zeitNach(v.reaktionszeit(konto, kennung, adresse.konto))) }
    }

    override fun gelesen(konto: String) = aendern { it.alleGelesen(konto) }

    override fun angehoert(konto: String, kennung: Nachrichtenkennung): Boolean = aendern { it.zustandSetzen(konto, kennung, Zustand.ANGEHOERT) }

    // --- Anhänge --------------------------------------------------------------------------------------------

    override fun anhangSenden(
        konto: String, eingabe: InputStream, groesse: Long, art: String, name: String?, dauerMs: Long, text: String?, antwortAuf: Nachrichtenkennung?,
    ): Nachricht {
        val eintrag = einlagern(eingabe, groesse, art, name, dauerMs)
        return senden(konto, Nachrichtenart.ANHANG, text?.takeIf { it.isNotBlank() }, antwortAuf) { v, kennung -> v.anhangSetzen(konto, kennung, eintrag) }
    }

    private fun einlagern(eingabe: InputStream, groesse: Long, art: String, name: String?, dauerMs: Long): Anhangseintrag {
        // Alles liegt im Arbeitsspeicher, dort passt nicht jedes Video hinein.
        require(groesse in 0..ANHANG_MAX) { "Anhang zu groß" }
        val lokal = Nachrichtenkennung.neu().toString()
        val eintrag = Anhangseintrag(lokal, null, ByteArray(Anhangsverschluesselung.SCHLUESSEL), ByteArray(32), groesse, art, name, dauerMs, Anhangsstand.DA)
        eintrag.oertlich()
        anhaenge.schreiben(lokal) { aus -> eingabe.copyTo(aus) }
        return eintrag
    }

    override fun anhangLaden(konto: String, kennung: Nachrichtenkennung) = Unit

    override fun anhangOeffnen(konto: String, kennung: Nachrichtenkennung, ausgabe: OutputStream) {
        val lokal = verlauf.anhang(konto, kennung)?.lokal ?: throw Protokollfehler(Fehlerart.NICHT_DA)
        (anhaenge.lesen(lokal) ?: throw Protokollfehler(Fehlerart.NICHT_DA)).use { it.copyTo(ausgabe) }
    }

    override fun anhangBytes(konto: String, kennung: Nachrichtenkennung): ByteArray =
        java.io.ByteArrayOutputStream().also { anhangOeffnen(konto, kennung, it) }.toByteArray()

    // --- Abstimmungen ---------------------------------------------------------------------------------------

    override fun abstimmungSenden(konto: String, frage: String, antworten: List<String>, mehrere: Boolean): Nachricht {
        val f = frage.trim()
        val a = antworten.map { it.trim() }.filter { it.isNotEmpty() }
        require(Inhalt.abstimmungGueltig(f, a)) { "Abstimmung ungültig" }
        return senden(konto, Nachrichtenart.ABSTIMMUNG, f) { v, kennung -> v.abstimmungSetzen(konto, kennung, a, mehrere) }
    }

    override fun kannAbstimmen(n: Nachricht): Boolean = n.art == Nachrichtenart.ABSTIMMUNG && n.abstimmung?.beendet == null && kannReagieren(n)

    override fun kannBeenden(n: Nachricht): Boolean = n.richtung == Richtung.AUS && kannAbstimmen(n)

    override fun kannAbstimmungBearbeiten(n: Nachricht): Boolean = kannBeenden(n)

    /** Wie im Betrieb kommt eine neue Abstimmung unten in den Chat, die alte verschwindet samt Stimmen. */
    override fun abstimmungBearbeiten(konto: String, kennung: Nachrichtenkennung, frage: String, antworten: List<String>, mehrere: Boolean): Nachricht {
        require(verlauf.nachricht(konto, kennung)?.let(::kannAbstimmungBearbeiten) == true) { "Lässt sich nicht bearbeiten" }
        val neu = abstimmungSenden(konto, frage, antworten, mehrere)
        // Wie beim Briefträger: Die alte verschwindet ganz, ohne Platzhalter.
        return aendern { v ->
            v.ersetzenMerken(konto, kennung, neu.kennung, Richtung.AUS, null, zeitNach(null))
            v.nachricht(konto, neu.kennung)!!
        }
    }

    override fun antwortAntippen(konto: String, kennung: Nachrichtenkennung, nummer: Int): Nachricht = aendernAn(konto, kennung, ::kannAbstimmen) { v, alt ->
        val stand = alt.abstimmung!!
        require(nummer in stand.antworten.indices) { "Antwort ungültig" }
        v.abstimmen(konto, kennung, adresse.konto, stand.nachTipp(adresse.konto, nummer), zeitNach(v.stimmzeit(konto, kennung, adresse.konto)))
    }

    override fun abstimmungBeenden(konto: String, kennung: Nachrichtenkennung): Nachricht =
        aendernAn(konto, kennung, ::kannBeenden) { v, _ -> v.abstimmungBeenden(konto, kennung, System.currentTimeMillis()) }

    // --- Menschen und Gruppen -------------------------------------------------------------------------------

    override fun umbenennen(konto: String, name: String) = aendern { it.spitznameSetzen(konto, name.trim()) }

    override fun teilbareKontakte(): List<String> = verlauf.gespraeche().filter { it.gruppe == null }.map { it.konto }

    /** [wen] sagt nach einer Pause von selbst Ja. */
    override fun kontaktTeilen(an: String, wen: String): Nachricht {
        val n = karte(an, Nachrichtenart.KONTAKTKARTE, verlauf.gespraech(wen).name, wen)
        spaeter(3) {
            aendern { it.kontaktSetzen(an, n.kennung, Kontaktvermerk(Kontaktstufe.JA, n.kontakt!!.bis, wen, code(wen, it.geteilterName(wen)))) }
        }
        return n
    }

    private fun karte(konto: String, art: Nachrichtenart, text: String, wen: String): Nachricht = aendern { v ->
        val kennung = Nachrichtenkennung.neu()
        val jetzt = System.currentTimeMillis()
        v.anlegen(konto, kennung, Richtung.AUS, art, text, jetzt, jetzt, Zustand.ANGEKOMMEN)
        v.kontaktSetzen(konto, kennung, Kontaktvermerk(Kontaktstufe.OFFEN, jetzt + Brieftraeger.KONTAKTFRAGE_MS, wen, null))
        v.nachricht(konto, kennung)!!
    }

    // Fragen und Einladungen von anderen kommen in der Demoansicht nicht vor.
    override fun kannKontaktAntworten(n: Nachricht): Boolean = false
    override fun kontaktAntworten(konto: String, kennung: Nachrichtenkennung, ja: Boolean): Nachricht = throw IllegalArgumentException("Lässt sich nicht beantworten")
    override fun kannEinladungAntworten(n: Nachricht): Boolean = false
    override fun einladungAntworten(konto: String, kennung: Nachrichtenkennung, ja: Boolean): Nachricht = throw IllegalArgumentException("Lässt sich nicht beantworten")

    override fun kontaktkarteHinzufuegen(konto: String, kennung: Nachrichtenkennung): String =
        kontaktHinzufuegen(requireNotNull(verlauf.nachricht(konto, kennung)?.kontakt?.code) { "Keine Karte" })

    override fun kontaktcodeBereit(): Boolean = true

    override fun kontaktcode(): Kontaktcode = code(adresse.konto, kontoname)

    private fun code(konto: String, name: String) = Kontaktcode(SERVER, konto, name, ByteArray(Inhalt.IDENTITAET), ByteArray(Inhalt.PROFIL))

    override fun kontaktHinzufuegen(code: Kontaktcode, gescannt: Boolean): String {
        require(code.server == SERVER && code.konto != adresse.konto) { "Kein Kontakt für das Beispiel" }
        aendern { if (!it.gibtEs(code.konto)) it.gespraechAnlegen(code.konto, code.name) }
        return code.konto
    }

    override fun gruppeAnlegen(name: String, mitglieder: List<String>): String {
        require(name.isNotBlank() && mitglieder.isNotEmpty()) { "Gruppe ungültig" }
        return UUID.randomUUID().toString().also { gruppe(it, name.trim(), adresse.konto, mitglieder + adresse.konto) }
    }

    override fun gruppeAendern(gruppe: String, name: String?, mitglieder: List<String>?, verwalter: List<String>?) = aendern { v ->
        val alt = requireNotNull(v.gruppe(gruppe)) { "Keine Gruppe" }
        require(alt.aktiv && adresse.konto in alt.verwalter) { "Nur Verwalter" }
        val konten = ((mitglieder ?: alt.mitglieder) + adresse.konto).distinct()
        val chefs = ((verwalter ?: alt.verwalter).filter { it in konten } + adresse.konto).distinct()
        v.gruppeSetzen(Gruppe(gruppe, name?.trim() ?: alt.name, alt.ersteller, details(v, konten), alt.fassung + 1, aktiv = true, verwalterLaut = chefs))
    }

    /** Der Eingeladene tritt nach einer Pause von selbst bei. */
    override fun gruppeEinladen(gruppe: String, konto: String): Nachricht {
        val g = requireNotNull(verlauf.gruppe(gruppe)) { "Keine Gruppe" }
        require(konto !in g.mitglieder) { "Schon dabei" }
        val n = karte(konto, Nachrichtenart.EINLADUNG, (listOf(g.name) + g.mitglieder.map { g.nameVon(it) ?: "Jemand" }).joinToString("\n"), gruppe)
        spaeter(3) {
            val jetzt = verlauf.gruppe(gruppe)?.takeIf { it.aktiv } ?: return@spaeter
            gruppeAendern(gruppe, null, jetzt.mitglieder + konto, null)
            aendern {
                it.kontaktSetzen(konto, n.kennung, Kontaktvermerk(Kontaktstufe.JA, n.kontakt!!.bis, gruppe, null))
                hinweis(it, gruppe, "${it.anzeigename(konto)} ist der Einladung gefolgt.")
            }
        }
        return n
    }

    override fun austreten(gruppe: String) = aendern { v ->
        val alt = requireNotNull(v.gruppe(gruppe)) { "Keine Gruppe" }
        hinweis(v, gruppe, "Du hast die Gruppe verlassen.")
        v.gruppeSetzen(alt.mit(aktiv = false))
    }

    private fun hinweis(v: Verlauf, gruppe: String, text: String) {
        val jetzt = System.currentTimeMillis()
        v.anlegen(gruppe, Nachrichtenkennung.neu(), Richtung.EIN, Nachrichtenart.HINWEIS, text, jetzt, jetzt, Zustand.GELESEN)
    }

    private fun details(v: Verlauf, konten: List<String>) =
        konten.distinct().map { Gruppenmitglied(it, if (it == adresse.konto) kontoname else v.geteilterName(it), null, null) }

    private fun andere(g: Gruppe) = g.mitglieder.filter { it != adresse.konto }

    // --- Was es ohne Server nicht gibt ----------------------------------------------------------------------

    override fun sendefortschritt(konto: String, kennung: Nachrichtenkennung): Sendefortschritt? = null
    override fun fortschrittBeobachten(b: Beobachter): Boolean = false
    override fun fortschrittNichtMehrBeobachten(b: Beobachter): Boolean = false
    override fun uebergabeOffen(): Boolean = false
    override fun vertrauen(konto: String): Vertrauen? = null
    override fun aenderungAnnehmen(konto: String, marke: String) = Unit
    override fun schluesselmarke(konto: String): String? = null
    override fun neueSchluessel(): Map<String, String> = emptyMap()
    override fun neuenSchluesselGesehen(konto: String, marke: String) = Unit
    override fun vorschauAnhaengen(konto: String, kennung: Nachrichtenkennung, vorschau: Linkvorschau): Boolean = false

    // --- Innen ----------------------------------------------------------------------------------------------

    override fun beobachten(b: Beobachter): Boolean = beobachter.add(b)
    override fun nichtMehrBeobachten(b: Beobachter): Boolean = beobachter.remove(b)

    private fun <T> aendern(arbeit: (Verlauf) -> T): T {
        val ergebnis = synchronized(sperre) {
            val v = Vorgang(ablage)
            arbeit(Verlauf(v)).also { v.fertig() }
        }
        beobachter.forEach { it.geaendert() }
        return ergebnis
    }

    private fun aendernAn(konto: String, kennung: Nachrichtenkennung, erlaubt: (Nachricht) -> Boolean, arbeit: (Verlauf, Nachricht) -> Unit): Nachricht = aendern { v ->
        val alt = v.nachricht(konto, kennung)
        require(alt != null && erlaubt(alt)) { "Geht bei dieser Nachricht nicht" }
        arbeit(v, alt)
        v.nachricht(konto, kennung)!!
    }

    /** Immer neuer als [vorher], sonst nähme der [Verlauf] die Änderung nicht an. */
    private fun zeitNach(vorher: Long?): Long = maxOf(System.currentTimeMillis(), (vorher ?: 0L) + 1)

    private fun spaeter(pausen: Int, arbeit: () -> Unit) {
        try {
            bote.schedule(arbeit, pausen * pauseMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            // Die Ansicht ist schon zu.
        }
    }

    /** Danach antwortet niemand mehr. Was erfunden war, verschwindet mit dem Objekt. */
    override fun close() {
        bote.shutdownNow()
        beobachter.clear()
    }

    override fun toString(): String = "Beispielpost"

    companion object {
        /** `.invalid` löst nie auf (RFC 2606), auch nicht, wenn jemand den Code aus der Demoansicht einliest. */
        const val SERVER = "https://beispiel.invalid"
        const val ANHANG_MAX = 50L * 1024 * 1024
    }
}
