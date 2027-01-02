package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Linkvorschau
import de.m3n5ch.rohrpost.kern.Verbindung
import de.m3n5ch.rohrpost.kern.Zitatart
import de.m3n5ch.rohrpost.kern.Verfall
import de.m3n5ch.rohrpost.kern.Zustand

/**
 * Was eine Blase zeigt. Fotos seit M6b, Sprachnachrichten seit M6c, Dateien ([ANHANG]) seit M6d, Anrufe seit M9b,
 * Abstimmungen seit dem Paket „Abstimmungen“, Videonotizen ([VIDEO]) seit dem Paket „Videonotizen“.
 */
enum class Blasenart { TEXT, FOTO, SPRACHE, ANHANG, UNLESBAR, ANRUF, ABSTIMMUNG, VIDEO, NEUER, KONTAKTFRAGE, KONTAKTKARTE, HINWEIS, EINLADUNG, GELOESCHT }

/** Eine Nachricht, so wie die Oberfläche sie braucht. `toString()` zeigt nie den Text (AGENTS.md, Regel 4). */
class Blase(
    val schluessel: String,
    val eigen: Boolean,
    val art: Blasenart,
    val text: String?,
    val zeit: Long,
    val zustand: Zustand,
    /** Seit dem Paket „Nicht angekommen“: seit 30 Tagen ohne „angekommen“, sonst `null`. */
    val verfall: Verfall? = null,
    /** Bei [Blasenart.FOTO], [Blasenart.SPRACHE] und [Blasenart.ANHANG]: ob er auf dem Handy liegt. [text] ist dann die Beschriftung. */
    val anhang: Anhangsstand? = null,
    /** Bei [Blasenart.SPRACHE], [Blasenart.VIDEO] und [Blasenart.ANRUF] (Gesprächsdauer): Länge in Millisekunden. */
    val dauerMs: Long = 0,
    /** Bei [Blasenart.ANHANG]: Dateiname laut Absender (seit M6d), zum Zeigen erst durch `Datei.name`. */
    val name: String? = null,
    /** Bei Anhängen: Größe in Bytes. */
    val groesse: Long = 0,
    /** Bei [Blasenart.ANHANG]: MIME-Typ laut Absender, zum Speichern erst durch `Datei.art`. */
    val mime: String? = null,
    /** In einer Gruppe (seit M8c): wer eine fremde Nachricht geschrieben hat. */
    val von: String? = null,
    /** In einer Gruppe (seit M8c), nur bei eigenen Nachrichten: wo sie bei jedem Mitglied steht. */
    val haken: List<Mitgliedshaken> = emptyList(),
    /** Bei [Blasenart.ANRUF] (seit M9b): wie der Anruf ausging. */
    val anruf: Anrufausgang? = null,
    /** Seit M9c: der Anruf war ein Videoanruf. */
    val anrufVideo: Boolean = false,
    /** Seit dem Paket „Nachrichten bearbeiten“: Der Text wurde nachträglich geändert. */
    val bearbeitet: Boolean = false,
    /** Seit dem Paket „Nachrichten bearbeiten“: bis zu dieser Zeit (ms) ändert langes Drücken den eigenen Text, sonst 0. */
    val bearbeitbarBis: Long = 0,
    /** Seit dem Paket „Reaktionen“: wer die Nachricht mit welchem Emoji markiert hat, älteste zuerst. */
    val reaktionen: List<Reaktionsanzeige> = emptyList(),
    /** Seit dem Paket „Reaktionen“: langes Drücken markiert sie mit einem Emoji. */
    val reagierbar: Boolean = false,
    /**
     * Seit dem Paket „Angehört“, nur bei eingehenden [Blasenart.SPRACHE]: noch von keinem eigenen Gerät abgespielt.
     * Was vor dem Paket ankam, zählt nicht (ob sie gehört wurde, weiß niemand mehr).
     */
    val ungehoert: Boolean = false,
    /** Seit dem Paket „Abstimmungen“, nur bei [Blasenart.ABSTIMMUNG]: Antworten, Stimmen und was man tun darf. [text] ist die Frage. */
    val abstimmung: Abstimmungsanzeige? = null,
    /** Seit dem Paket „Antworten“: worauf die Nachricht antwortet. */
    val zitat: Zitatanzeige? = null,
    /** Seit dem Paket „Link-Vorschau“: Titel und Bild der verlinkten Seite, vom Absender geholt (nur Text). */
    val linkvorschau: Linkvorschau? = null,
    /** Seit dem Paket „Antworten“: langes Drücken bietet „Antworten“ an. */
    val antwortbar: Boolean = false,
    /** Seit dem Paket „Weiterleiten“: langes Drücken bietet „Weiterleiten“ an (Text oder Anhang, der auf dem Handy liegt). */
    val weiterleitbar: Boolean = false,
    /** Seit dem Paket „Teilen“: ein Anhang, der auf dem Handy liegt und an eine andere App gehen kann. */
    val teilbar: Boolean = false,
    /** Seit dem Paket „Nachrichten löschen“: langes Drücken bietet „Löschen“ an (bei mir). */
    val loeschbar: Boolean = false,
    /** Seit dem Paket „Nachrichten löschen“: Die eigene Nachricht lässt sich auch für alle zurückziehen. */
    val fuerAlleLoeschbar: Boolean = false,
    /** Nur bei mir gelöscht: anderer Platzhaltertext, kein Haken. */
    val beiMirGeloescht: Boolean = false,
    /** Seit dem Paket „Kontakt teilen“, nur bei [Blasenart.KONTAKTFRAGE] und [Blasenart.KONTAKTKARTE]. [text] ist der Name. */
    val kontakt: Kontaktanzeige? = null,
    /** Paket „Pixel-Abschrift“, nur bei eingehenden [Blasenart.SPRACHE]: der auf dem Handy erkannte Text, sonst `null`. */
    val abschrift: String? = null,
    /** Paket „Abschrift nachträglich“, nur bei eingehenden [Blasenart.SPRACHE] ohne Text: „Abschreiben“ ist möglich (das Handy bietet es). */
    val abschreibbar: Boolean = false,
    /** Die Abschrift läuft gerade, vom Menschen angetippt. */
    val abschriftLaeuft: Boolean = false,
    /** Die Abschrift ist gescheitert. */
    val abschriftGescheitert: Boolean = false,
    /** In den Notizen (Chat mit sich selbst): Was angekommen ist, braucht keinen Haken. */
    val ohneStand: Boolean = false,
) {
    override fun toString(): String = "Blase($art, $zustand)"

    /** Eine eigene Karte, die noch auf ein Ja wartet (oder keins bekam): Sie ging nie hinaus, also ohne Haken. */
    val ohneHaken: Boolean get() = ohneStand || beiMirGeloescht || (art == Blasenart.KONTAKTKARTE && eigen && kontakt?.lage != Kontaktlage.GETEILT) || (art == Blasenart.EINLADUNG && eigen)

    /** Das Emoji, mit dem man selbst reagiert hat, sonst `null`. */
    val eigeneReaktion: String? get() = reaktionen.firstOrNull { it.eigen }?.emoji
}

/**
 * Eine Abstimmung in der Blase (seit dem Paket „Abstimmungen“): die Antworten mit ihren Stimmen, ob mehrere gewählt
 * werden dürfen, ob sie beendet ist, ob man (noch) abstimmen oder sie beenden darf und wie viele von wie vielen
 * abgestimmt haben.
 */
class Abstimmungsanzeige(
    val antworten: List<Antwortanzeige>,
    val mehrere: Boolean,
    val beendet: Boolean,
    val darfAbstimmen: Boolean,
    val darfBeenden: Boolean,
    val abgestimmt: Int,
    val teilnehmer: Int,
    /** Seit dem Paket „Abstimmung bearbeiten“: wann sie bearbeitet wurde (ms, laut dem, der sie stellte), sonst `null`. */
    val bearbeitetAm: Long? = null,
    /** Seit dem Paket „Abstimmung bearbeiten“: Wer sie gestellt hat, darf sie bearbeiten, solange sie offen ist. */
    val darfBearbeiten: Boolean = false,
) {
    /** Die Nummern der eigenen gewählten Antworten. */
    val eigene: List<Int> get() = antworten.indices.filter { antworten[it].gewaehlt }

    override fun toString(): String = "Abstimmungsanzeige(${antworten.size} Antworten)"
}

/** Eine Antwort mit denen, die sie gewählt haben (Name, leer für sich selbst ist [Waehler.eigen]). */
class Antwortanzeige(val text: String, val waehler: List<Waehler>) {
    val gewaehlt: Boolean get() = waehler.any { it.eigen }

    override fun toString(): String = "Antwortanzeige(${waehler.size})"
}

class Waehler(val name: String, val eigen: Boolean) {
    override fun toString(): String = "Waehler"
}

/**
 * Ein Zitat (Paket „Antworten“): in einer Blase, worauf sie antwortet, oder über dem Schreibfeld, worauf man gerade
 * antwortet. [ziel] ist der Schlüssel der Blase des Originals, [name] leer, wenn es von einem selbst ist ([eigen]).
 * [text] ist eine Zeile (Text, Beschriftung oder Dateiname). [da]: Das Original liegt auf diesem Handy, sonst steht
 * nur, was mit der Antwort kam. `toString()` zeigt nie den Text (Regel 4).
 */
class Zitatanzeige(
    val ziel: String,
    val name: String,
    val eigen: Boolean,
    val art: Zitatart,
    val text: String,
    val dauerMs: Long = 0,
    val da: Boolean = true,
) {
    override fun toString(): String = "Zitatanzeige($art)"
}

/** Eine Reaktion an einer Blase (seit dem Paket „Reaktionen“): Emoji, Name dessen, der reagiert hat, und ob man selbst. */
class Reaktionsanzeige(val emoji: String, val name: String, val eigen: Boolean) {
    override fun toString(): String = "Reaktionsanzeige"
}

/** Wo eine eigene Gruppennachricht bei einem Mitglied steht (seit M8c). */
class Mitgliedshaken(val name: String, val zustand: Zustand) {
    override fun toString(): String = "Mitgliedshaken($zustand)"
}

/** Die Haken je Mitglied, in Worte sortiert (seit M8c): wer gelesen hat, bei wem es ankam, zu wem es unterwegs ist. */
class Gruppenstatus(
    /** Seit dem Paket „Angehört“: wer eine Sprachnachricht abgespielt hat (zählt nicht noch einmal unter [gelesen]). */
    val angehoert: List<String>,
    val gelesen: List<String>,
    val angekommen: List<String>,
    val unterwegs: List<String>,
    val nichtGesendet: List<String>,
    /** Niemand hat es bisher, und es ging noch an keinen hinaus (dann zählt „Wartet auf Internet“). */
    val wartetNur: Boolean,
) {
    val alleAngehoert: Boolean get() = angehoert.isNotEmpty() && gelesen.isEmpty() && angekommen.isEmpty() && unterwegs.isEmpty() && nichtGesendet.isEmpty()
    val alleGelesen: Boolean get() = gelesen.isNotEmpty() && angehoert.isEmpty() && angekommen.isEmpty() && unterwegs.isEmpty() && nichtGesendet.isEmpty()
    val alleAngekommen: Boolean get() = angekommen.isNotEmpty() && angehoert.isEmpty() && gelesen.isEmpty() && unterwegs.isEmpty() && nichtGesendet.isEmpty()

    /** Alle Mitglieder, an die die Nachricht ging. */
    val gesamt: Int get() = angehoert.size + gelesen.size + angekommen.size + unterwegs.size + nichtGesendet.size

    /**
     * Das kurze Wort in der Zeitzeile der letzten eigenen Gruppennachricht (seit dem Paket „Gelesen ohne
     * Verschieben“): wie weit sie gekommen ist, die Namen zeigt ein Tipp darauf.
     */
    val kurz: Kurzstatus get() = when {
        alleAngehoert -> Kurzstatus.ALLE_ANGEHOERT
        angehoert.isNotEmpty() -> Kurzstatus.TEILS_ANGEHOERT
        alleGelesen -> Kurzstatus.ALLE_GELESEN
        gelesen.isNotEmpty() -> Kurzstatus.TEILS_GELESEN
        alleAngekommen -> Kurzstatus.ALLE_ANGEKOMMEN
        angekommen.isNotEmpty() -> Kurzstatus.TEILS_ANGEKOMMEN
        unterwegs.isNotEmpty() -> Kurzstatus.UNTERWEGS
        else -> Kurzstatus.NICHT_GESENDET
    }

    override fun toString(): String = "Gruppenstatus"

    companion object {
        fun aus(haken: List<Mitgliedshaken>): Gruppenstatus {
            fun namen(vararg z: Zustand) = haken.filter { it.zustand in z }.map { it.name.ifBlank { "?" } }
            return Gruppenstatus(
                angehoert = namen(Zustand.ANGEHOERT),
                gelesen = namen(Zustand.GELESEN),
                angekommen = namen(Zustand.ANGEKOMMEN),
                unterwegs = namen(Zustand.WARTET, Zustand.GESENDET, Zustand.NEU),
                nichtGesendet = namen(Zustand.NICHT_GESENDET),
                wartetNur = haken.isNotEmpty() && haken.all { it.zustand == Zustand.WARTET || it.zustand == Zustand.NICHT_GESENDET },
            )
        }
    }
}

/** Siehe [Gruppenstatus.kurz]. */
enum class Kurzstatus { ALLE_ANGEHOERT, TEILS_ANGEHOERT, ALLE_GELESEN, TEILS_GELESEN, ALLE_ANGEKOMMEN, TEILS_ANGEKOMMEN, UNTERWEGS, NICHT_GESENDET }

/** Ein Gespräch in der Liste. */
class Gespraechszeile(
    val konto: String,
    val name: String,
    val letzte: String?,
    val letzteEigen: Boolean,
    val letzteArt: Blasenart?,
    val letzteZeit: Long?,
    val ungelesen: Int,
    /** Seit M8c: eine Gruppe statt eines Menschen. */
    val gruppe: Boolean = false,
    /** Seit M8c: in einer Gruppe, wer die letzte fremde Nachricht schrieb. */
    val letzteVon: String? = null,
    /** Seit M8c: `false`, wenn dieses Handy aus der Gruppe ausgetreten oder entfernt ist. */
    val aktiv: Boolean = true,
    /** Seit M9b: Ist das Letzte ein Anruf, wie er ausging. */
    val letzterAnruf: Anrufausgang? = null,
    /** Seit dem Paket „Stummschalten“: stumm bis dahin ([Stummschaltung.IMMER] ohne Ende), `null` wenn nicht stumm. */
    val stummBis: Long? = null,
    /** Der Chat mit dem eigenen Konto („Notizen“), fest oben in der Liste. */
    val notizen: Boolean = false,
) {
    val stumm: Boolean get() = stummBis != null

    override fun toString(): String = "Gespraechszeile"
}

/** Ein Mitglied einer Gruppe, so wie die Oberfläche es zeigt (seit M8c). */
class Mitglied(val konto: String, val name: String, val ich: Boolean, val ersteller: Boolean, val verwalter: Boolean = false) {
    override fun toString(): String = "Mitglied"
}

/** Die offene Gruppe (seit M8c): Name, Mitglieder, ob dieses Handy sie ändern darf (Verwalter) und noch dazugehört. */
class Gruppenansicht(
    val kennung: String,
    val name: String,
    val mitglieder: List<Mitglied>,
    val darfAendern: Boolean,
    val aktiv: Boolean,
) {
    override fun toString(): String = "Gruppenansicht(${mitglieder.size})"
}

/**
 * Ein Mensch im offenen Chat, dessen geprüfter Schlüssel sich geändert hat (seit dem Paket „Schlüssel prüfen“).
 * An ihn geht nichts hinaus, bis jemand „Trotzdem weiterschreiben“ tippt. [marke] steht für den gezeigten Schlüssel.
 */
class Schluesselwechsel(val konto: String, val name: String, val marke: String) {
    override fun toString(): String = "Schluesselwechsel"
}

/**
 * Ob Nachrichten auch bei geschlossener App ankommen und sich melden (seit M5c). Seit dem Selbstcheck
 * „Zustellung prüfen“ mit Kanälen, Einschränkung, Hintergrunddaten und „Bitte nicht stören“ ([Selbstcheck]).
 */
data class Hintergrund(
    val benachrichtigungen: Boolean = true,
    val akku: Boolean = true,
    val vollbild: Boolean = true,
    val kanalNachrichten: Kanalstufe = Kanalstufe.LAUT,
    val kanalAnrufe: Kanalstufe = Kanalstufe.LAUT,
    val eingeschraenkt: Boolean = false,
    val hintergrunddaten: Boolean = true,
    val nichtStoeren: Boolean = false,
)

/** Alles, was die Oberfläche zeigt, auf einmal gelesen. */
class Stand(
    val gespraeche: List<Gespraechszeile> = emptyList(),
    /** Die Notizen, getrennt von [gespraeche]: Sie zählen weder als Kontakt noch beim Start. */
    val notizen: Gespraechszeile? = null,
    val blasen: List<Blase> = emptyList(),
    val offen: String? = null,
    val verbindung: Verbindung = Verbindung.AUS,
    /** Ob Android ein Netz mit Internet meldet (Übergabe Nr. 99), sonst heißt es „kein Internet“. */
    val handynetz: Boolean = true,
    val eigenerName: String = "",
    val server: String = "",
    val darfEinladen: Boolean = false,
    /** Seit M7b: Der Wiederherstellungscode ist im Passwortmanager. Sonst erinnert ein Streifen daran. */
    val codeNotiert: Boolean = true,
    /** Seit dem Paket „Fotos und Videos in der Galerie“: ob Fotos und Videos in die Galerie kommen (voreingestellt an). */
    val galerie: Boolean = true,
    /** Seit dem Paket „Link-Vorschau“: ob Rohrpost Titel und Bild verlinkter Seiten holt (voreingestellt an). */
    val linkvorschau: Boolean = true,
    val weicheUebergaenge: Boolean = true,
    /** Seit dem Paket „Lesebestätigung“: ob „gelesen“ und „angehört“ gemeldet und gezeigt werden (voreingestellt an). */
    val lesebestaetigung: Boolean = true,
    /** Seit dem Paket „Neuigkeiten“: ob der Reiter „Neuigkeiten“ an ist (voreingestellt aus), welche Projekte der Nutzer ausgeblendet hat und bis zu welcher Nummer er gelesen hat. */
    val neuigkeitenAn: Boolean = false,
    val neuigkeitenAus: Set<String> = emptySet(),
    val neuigkeitenGelesen: Long = 0,
    /** Seit M7b: Zeit der letzten gelungenen Sicherung beim Server. */
    val letzteSicherung: Long? = null,
    /** Seit M7c: Fotos, Sprachnachrichten und Dateien in der letzten Sicherung, und wie viele fehlen. */
    val anhaengeGesichert: Int = 0,
    val anhaengeFehlen: Int = 0,
    /** Seit M7c: die letzte Probe der Wiederherstellung. */
    val probe: Probestand? = null,
    /** Seit M8c: die Gruppe hinter dem offenen Gespräch, sonst `null`. */
    val gruppe: Gruppenansicht? = null,
    /** Seit dem Paket „Schlüssel prüfen“: Menschen im offenen Chat mit geändertem Schlüssel. */
    val schluesselwechsel: List<Schluesselwechsel> = emptyList(),
    /** Ungeprüfte Kontakte im offenen Chat mit neuem Schlüssel, nur als Hinweis. */
    val neueSchluessel: List<Schluesselwechsel> = emptyList(),
    /** Seit dem Paket „Trennlinien im Chat“: Schlüssel der ersten Blase, die beim Öffnen neu war, sonst `null`. */
    val neuAb: String? = null,
    /** Seit dem Paket „Antworten“: worauf man im offenen Chat gerade antwortet (Zeile über dem Schreibfeld). */
    val antwort: Zitatanzeige? = null,
    /** Seit dem Paket „Kontakt teilen“: Konten, die man weitergeben oder denen man jemanden geben kann. */
    val teilbar: Set<String> = emptySet(),
    /** Seit dem Paket „Kontaktübersicht“: alle Menschen, die dieses Handy kennt, nach dem ABC. */
    val personen: List<Personenzeile> = emptyList(),
) {
    override fun toString(): String = "Stand"
}

/** Wie die Probe der Wiederherstellung ausging (seit M7c). */
enum class Probeausgang { OK, KEINE_SICHERUNG, UNLESBAR, ANHANG_KAPUTT }

data class Probestand(val zeit: Long, val ausgang: Probeausgang, val anhaengeFehlen: Int)

/** Eine laufende Aufnahme (seit M6c): bisherige Länge und Lautstärke von 0 bis 1. */
class Aufnahmestand(val ms: Long = 0, val pegel: Float = 0f, /** Videonotiz statt Sprachnachricht. */ val video: Boolean = false) {
    override fun toString(): String = "Aufnahmestand"
}

/** Welche Sprachnachricht gerade spielt, lädt oder sich nicht abspielen ließ (seit M6c). */
data class Wiedergabestand(
    val schluessel: String? = null,
    val spielt: Boolean = false,
    val laedt: Boolean = false,
    val positionMs: Long = 0,
    /** Die Blase, deren Nachricht sich zuletzt nicht abspielen ließ. */
    val fehler: String? = null,
)

/** Ein kurzer Satz unter dem Schreibfeld rund ums Sprechen (seit M6c). */
enum class Sprechhinweis {
    HOCHZIEHEN, ZU_KURZ, JETZT_SPRECHEN, MIKROFON_FEHLT, AUFNAHME_FEHLER, NICHT_GESENDET,

    /** Seit dem Paket „Videonotizen“, wie die ohne `VIDEO`, nur für „Video“. */
    VIDEO_HOCHZIEHEN, VIDEO_ZU_KURZ, VIDEO_JETZT, KAMERA_FEHLT,
}

/**
 * Eine fertige Aufnahme, die noch nicht hinausging (seit dem Paket „Sprachnachrichten überarbeiten“): Sie steht
 * an Stelle des Schreibfelds, bis „Senden“ oder „Löschen“ getippt wird.
 */
data class Sprachvorschau(val dauerMs: Long, val sendet: Boolean = false, /** Videonotiz (Paket „Videonotizen“). */ val video: Boolean = false)

/** Ein kurzer Satz unter dem Schreibfeld rund um Dateien (seit M6d). */
enum class Dateihinweis { ZU_GROSS, NICHT_LESBAR, GESPEICHERT, NICHT_GESPEICHERT }

/** Was „Über Rohrpost“ zur Sicherung zeigt (seit M7b). */
data class Sicherungsstand(
    val zuletzt: Long?,
    val laeuft: Boolean = false,
    val gescheitert: Boolean = false,
    /** Seit M7c: Anhänge in der Sicherung und die letzte Probe. */
    val anhaengeGesichert: Int = 0,
    val anhaengeFehlen: Int = 0,
    val probe: Probestand? = null,
    /** Paket „Chats als Datei“: wann zuletzt gespeichert, ungefähre Größe und was gerade läuft. */
    val letzteDatei: Long? = null,
    val dateigroesse: Long? = null,
    val datei: Dateistand? = null,
    val prueft: Boolean = false,
    val pruefenGescheitert: Boolean = false,
)

/** Paket „Chats als Datei“: was mit der Sicherungsdatei geschieht. */
enum class Dateiarbeit { SPEICHERN, WEITERGEBEN, EINSPIELEN }

/** Wie es ausging. [UNGEPRUEFT]: gespeichert, aber am Ziel nicht nachzulesen. [CODE]: Der Notfallcode dieses Handys öffnet sie nicht. [CODE_FALSCH]: Der getippte auch nicht. */
enum class Dateiausgang { FERTIG, UNGEPRUEFT, ABGESCHNITTEN, KEIN_PLATZ, KEINE_DATEI, CODE, CODE_FALSCH, GESCHEITERT }

/** Stand der Arbeit an einer Sicherungsdatei, [ausgang] ist `null`, solange sie läuft. [weitergeben] öffnet die Auswahl der Apps. */
data class Dateistand(
    val arbeit: Dateiarbeit,
    val ausgang: Dateiausgang? = null,
    val prozent: Int? = null,
    val nachrichten: Int = 0,
    val fehlen: Int = 0,
    /** Beim Speichern: Fotos und Dateien, die nicht in der Datei sind, weil das Handy sie noch nicht geladen hat. */
    val nichtGeladen: Int = 0,
    val weitergeben: android.content.Intent? = null,
) {
    val laeuft: Boolean get() = ausgang == null
}

/**
 * Wie eine Frage oder Karte aus dem Paket „Kontakt teilen“ gerade steht. Frage (bei dem, der gefragt wird):
 * [FRAGE_OFFEN] mit Ja und Nein, [FRAGE_JA], [FRAGE_NEIN], [FRAGE_VORBEI] (nicht rechtzeitig beantwortet). Eigene
 * Karte (bei dem, der teilt): [GEFRAGT], [GETEILT], [ABGELEHNT], [KEINE_ANTWORT], [NICHT_GEFRAGT] (die Frage ging
 * nicht hinaus). Karte bei dem, der sie bekommt:
 * [HINZUFUEGEN], [SCHON_DA], [NICHT_MOEGLICH] (eigenes Konto oder anderer Server).
 */
enum class Kontaktlage {
    FRAGE_OFFEN, FRAGE_JA, FRAGE_NEIN, FRAGE_VORBEI,
    GEFRAGT, GETEILT, ABGELEHNT, KEINE_ANTWORT, NICHT_GEFRAGT,
    HINZUFUEGEN, SCHON_DA, NICHT_MOEGLICH,
}

/** Frage oder Karte in der Blase (Paket „Kontakt teilen“), bei [Kontaktlage.SCHON_DA] mit dem [konto] zum Schreiben. */
class Kontaktanzeige(val lage: Kontaktlage, val konto: String? = null) {
    override fun toString(): String = "Kontaktanzeige($lage)"
}
