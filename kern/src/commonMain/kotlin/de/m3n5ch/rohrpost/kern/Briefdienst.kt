package de.m3n5ch.rohrpost.kern

import java.io.InputStream
import java.io.OutputStream

/**
 * Was die Oberfläche am PC für Chats, Personen und Gruppen vom Kern braucht. Im echten Betrieb ist das der
 * [Brieftraeger], dort steht auch, was jeder Aufruf tut. In der Demoansicht für die Store-Prüfung ist es die
 * [Beispielpost], die weder Server noch Schlüssel kennt. So zeigt die Demoansicht dieselbe Oberfläche.
 */
interface Briefdienst {
    val adresse: Geraeteadresse
    val verlauf: Verlauf
    val kontoname: String?
    val server: String
    val verbindung: Verbindung

    /** Demoansicht: Alles ist erfunden, und nichts darf ins Netz oder auf die Platte. */
    val beispiel: Boolean get() = false

    fun beobachten(b: Beobachter): Boolean
    fun nichtMehrBeobachten(b: Beobachter): Boolean
    fun sendefortschritt(konto: String, kennung: Nachrichtenkennung): Sendefortschritt?
    fun fortschrittBeobachten(b: Beobachter): Boolean
    fun fortschrittNichtMehrBeobachten(b: Beobachter): Boolean
    fun uebergabeOffen(): Boolean

    fun vertrauen(konto: String): Vertrauen?

    /** Kennzeichen des aktuellen Schlüssels von [konto]. „Verstanden“ und „Trotzdem weiterschreiben“ gelten nur für den gezeigten. */
    fun schluesselmarke(konto: String): String?
    fun aenderungAnnehmen(konto: String, marke: String)

    /** Siehe [Geraet.neueSchluessel]. */
    fun neueSchluessel(): Map<String, String>

    /** „Verstanden“ beim Hinweis auf einen neuen Schlüssel eines ungeprüften Kontakts. */
    fun neuenSchluesselGesehen(konto: String, marke: String)

    /** Seit dem Paket „Nicht angekommen“. */
    fun verfall(n: Nachricht): Verfall? = null
    fun erneutSenden(konto: String, kennung: Nachrichtenkennung): Boolean = false

    fun schreiben(konto: String, text: String, antwortAuf: Nachrichtenkennung? = null): Nachricht
    fun vorschauAnhaengen(konto: String, kennung: Nachrichtenkennung, vorschau: Linkvorschau): Boolean
    fun kannWeiterleiten(n: Nachricht): Boolean
    fun weiterleiten(von: String, kennung: Nachrichtenkennung, an: String): Nachricht
    fun kannAntworten(n: Nachricht): Boolean
    fun kannBearbeiten(n: Nachricht): Boolean
    fun bearbeiten(konto: String, kennung: Nachrichtenkennung, text: String): Nachricht
    fun kannLoeschen(n: Nachricht): Boolean
    fun kannFuerAlleLoeschen(n: Nachricht): Boolean
    fun loeschen(konto: String, kennung: Nachrichtenkennung, fuerAlle: Boolean): Nachricht
    fun kannReagieren(n: Nachricht): Boolean
    fun kannReagierenIn(gespraech: String): Boolean
    fun reagieren(konto: String, kennung: Nachrichtenkennung, emoji: String): Nachricht
    fun gelesen(konto: String)
    fun angehoert(konto: String, kennung: Nachrichtenkennung): Boolean

    fun anhangSenden(
        konto: String,
        eingabe: InputStream,
        groesse: Long,
        art: String,
        name: String? = null,
        dauerMs: Long = 0,
        text: String? = null,
        antwortAuf: Nachrichtenkennung? = null,
    ): Nachricht
    fun anhangLaden(konto: String, kennung: Nachrichtenkennung)
    fun anhangOeffnen(konto: String, kennung: Nachrichtenkennung, ausgabe: OutputStream)
    fun anhangBytes(konto: String, kennung: Nachrichtenkennung): ByteArray

    fun abstimmungSenden(konto: String, frage: String, antworten: List<String>, mehrere: Boolean): Nachricht
    fun kannAbstimmen(n: Nachricht): Boolean
    fun kannBeenden(n: Nachricht): Boolean
    fun kannAbstimmungBearbeiten(n: Nachricht): Boolean
    fun abstimmungBearbeiten(konto: String, kennung: Nachrichtenkennung, frage: String, antworten: List<String>, mehrere: Boolean): Nachricht
    fun antwortAntippen(konto: String, kennung: Nachrichtenkennung, nummer: Int): Nachricht
    fun abstimmungBeenden(konto: String, kennung: Nachrichtenkennung): Nachricht

    fun umbenennen(konto: String, name: String)
    fun teilbareKontakte(): List<String>
    fun kontaktTeilen(an: String, wen: String): Nachricht
    fun kannKontaktAntworten(n: Nachricht): Boolean
    fun kontaktAntworten(konto: String, kennung: Nachrichtenkennung, ja: Boolean): Nachricht
    fun kontaktkarteHinzufuegen(konto: String, kennung: Nachrichtenkennung): String
    fun kontaktcodeBereit(): Boolean
    fun kontaktcode(): Kontaktcode
    fun kontaktHinzufuegen(code: Kontaktcode, gescannt: Boolean = false): String

    fun gruppeAnlegen(name: String, mitglieder: List<String>): String
    fun gruppeAendern(gruppe: String, name: String? = null, mitglieder: List<String>? = null, verwalter: List<String>? = null)
    fun gruppeEinladen(gruppe: String, konto: String): Nachricht
    fun kannEinladungAntworten(n: Nachricht): Boolean
    fun einladungAntworten(konto: String, kennung: Nachrichtenkennung, ja: Boolean): Nachricht
    fun austreten(gruppe: String)
}
