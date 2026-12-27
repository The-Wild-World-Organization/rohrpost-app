package de.m3n5ch.rohrpost.push

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.datei.Datei
import de.m3n5ch.rohrpost.RohrpostActivity
import de.m3n5ch.rohrpost.sprache.Sprache
import de.m3n5ch.rohrpost.ui.Blasenart

/** Ungelesenes in einem Gespräch, so wie eine Benachrichtigung es zeigt. `toString()` zeigt keinen Text. */
class Meldung(
    val konto: String,
    val name: String,
    /** Die neuesten ungelesenen Nachrichten, älteste zuerst. */
    val zeilen: List<Zeile>,
    /** Seit M8c: ein Gruppenchat, dann steht an jeder Zeile, wer sie schrieb. */
    val gruppe: Boolean = false,
    /**
     * Paket „Android Auto“: Eine Antwort könnte hinausgehen (Gruppe nicht verlassen, Schlüssel nicht geändert).
     * Sonst gibt es kein „Antworten“, damit nichts still „nicht gesendet“ wird.
     */
    val antwortbar: Boolean = true,
) {
    /** [dauerMs] nur bei Sprachnachrichten (seit M6c). */
    class Zeile(
        val schluessel: String,
        val art: Blasenart,
        val text: String?,
        val eingang: Long,
        val dauerMs: Long = 0,
        /** Bei Dateien der Name laut Absender (seit M6d). */
        val name: String? = null,
        /** In einer Gruppe (seit M8c): Name und Konto des Absenders. */
        val von: String? = null,
        val vonKonto: String? = null,
        /** Paket „Sprachnachrichten abschreiben“: der Text einer Sprachnachricht, auf dem Handy erkannt, sonst `null`. */
        val abschrift: String? = null,
    ) {
        override fun toString(): String = "Zeile($art)"
    }

    val neueste: Zeile get() = zeilen.last()

    /** Paket „Sprachnachrichten abschreiben“: wie viele Zeilen schon ihren Text haben. */
    val abschriften: Int get() = zeilen.count { it.abschrift != null }

    override fun toString(): String = "Meldung(${zeilen.size})"
}

/**
 * Was mit den Benachrichtigungen geschieht: neu zeigen (mit Ton) und wegnehmen. [nachgereicht]: schon gezeigt, aber
 * inzwischen kam der Text einer Sprachnachricht dazu, still erneuern.
 */
class Entscheidung(
    val zeigen: List<Meldung>,
    val weg: List<String>,
    val stillGemerkt: List<Meldung>,
    val nachgereicht: List<Meldung> = emptyList(),
)

/**
 * Benachrichtigungen für neue Nachrichten, eine je Gespräch, mit Name und Text. Android entscheidet, was der
 * Sperrbildschirm davon zeigt: Die Benachrichtigung ist `VISIBILITY_PRIVATE` mit öffentlicher Fassung „Neue
 * Nachricht“, wer „Vertrauliche Inhalte ausblenden“ wählt, sieht gesperrt nur diese. Entscheidung des Eigentümers
 * vom 21.12.2026: Das eigene Verdecken (M10b) fiel weg, weil es nach dem Entsperren nur aufdeckte, solange der
 * Prozess lebte, und der Text sonst nie ankam. Ton nur für Neues, das seit dem Start des Prozesses ankam: Was
 * vorher schon ungelesen war, hat Android noch in der Leiste.
 *
 * Seit dem Paket „Android Auto“ (Entscheidung des Eigentümers vom 12.12.2026) tragen Benachrichtigungen
 * „Antworten“ und „Gelesen“ ([Antwortempfaenger]), so liest Android Auto sie vor und nimmt Antworten per Sprache
 * an. „Gelesen“ steht nur, solange das Handy mit Android Auto verbunden ist ([Autoverbindung]).
 */
class Melder(
    private val kontext: Context,
    private val start: Long = System.currentTimeMillis(),
    /** Für das [Zustellprotokoll]: gezeigt oder nicht erlaubt. */
    private val vermerken: (Zustellereignis) -> Unit = {},
) {
    private val verwaltung = kontext.getSystemService(NotificationManager::class.java)

    /** Gespräch → Schlüssel der neuesten gezeigten Nachricht. Nur im Arbeitsspeicher. */
    private val gezeigt = HashMap<String, String>()

    /** Gespräch → wie viele Zeilen der gezeigten Benachrichtigung ihren abgeschriebenen Text trugen. */
    private val gezeigtTexte = HashMap<String, Int>()

    /** Das Ungelesene je Gespräch beim letzten Abgleich, zum Neubauen. Nur im Arbeitsspeicher. */
    private var aktuell: Map<String, Meldung> = emptyMap()

    /** Stand von Android Auto, gefragt auf dem Faden der [Autoverbindung], nie auf dem Hauptfaden. */
    @Volatile private var imAuto = false

    init {
        val kanal = NotificationChannel(KANAL, kontext.getString(R.string.kanal_nachrichten), NotificationManager.IMPORTANCE_HIGH)
        kanal.description = kontext.getString(R.string.kanal_nachrichten_text)
        kanal.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        verwaltung?.createNotificationChannel(kanal)
        // Gleich beim Start einmal und nach jedem Wechsel: So passt der Knopf „Gelesen“ auch, wenn die Rundsendung
        // beim Verbinden oder Trennen keinen laufenden Prozess fand.
        Autoverbindung.beobachten(kontext, ::autoGemeldet)
    }

    @Synchronized
    private fun autoGemeldet(verbunden: Boolean) {
        imAuto = verbunden
        knoepfeNeu()
    }

    /**
     * Zeigt die Benachrichtigung von [konto] still noch einmal, etwa wenn eine Antwort nicht hinausging. Sonst dreht
     * Android an der Eingabe in der Leiste weiter, bis die Benachrichtigung sich ändert.
     */
    @Synchronized
    fun erneuern(konto: String) {
        if (!darf()) return
        val m = aktuell[konto] ?: return
        verwaltung?.notify(m.konto, ID, bauen(m, leise = true))
    }

    /**
     * Still neu bauen, was „Gelesen“ anders zeigt als es der Stand von Android Auto verlangt (Knopf nur im Auto).
     * Gefragt wird die Benachrichtigung selbst ([EXTRA_AUTOKNOPF]), so passt es auch nach einem Wechsel, den kein
     * Prozess mitbekam. Läuft beim Start und nach jedem Abgleich, denn vor dem ersten ist [aktuell] noch leer.
     */
    @Synchronized
    private fun knoepfeNeu(ausser: Set<String> = emptySet()) {
        if (!darf()) return
        for (n in aktiv()) {
            if (n.tag in ausser) continue
            val extras = n.notification.extras
            // Von einer früheren Fassung verdeckt gelassen (EXTRA_VERDECKT): jetzt mit Name und Text.
            if (!extras.getBoolean(EXTRA_VERDECKT) && extras.getBoolean(EXTRA_AUTOKNOPF) == imAuto) continue
            val m = aktuell[n.tag] ?: continue
            verwaltung?.notify(m.konto, ID, bauen(m, leise = true))
        }
    }

    private fun aktiv(): List<StatusBarNotification> = try {
        verwaltung?.activeNotifications.orEmpty().filter { it.id == ID && it.tag != null }
    } catch (_: RuntimeException) {
        emptyList()
    }

    /**
     * Gleicht die Leiste mit dem Ungelesenen ab. [sichtbar]: Die App ist zu sehen, dann gibt es keine neuen
     * Benachrichtigungen, nur gelesene verschwinden.
     */
    @Synchronized
    fun abgleichen(meldungen: List<Meldung>, sichtbar: Boolean) {
        aktuell = meldungen.filter { it.zeilen.isNotEmpty() }.associateBy { it.konto }
        val e = entscheiden(meldungen, gezeigt, start, sichtbar, gezeigtTexte)
        e.weg.forEach { konto ->
            gezeigt.remove(konto)
            gezeigtTexte.remove(konto)
            verwaltung?.cancel(konto, ID)
        }
        // Was ein früherer Prozess zeigte und inzwischen gelesen ist (etwa „Gelesen“ im Auto weckte einen neuen
        // Prozess), steht nicht in [gezeigt]: weg damit, sonst bliebe die Anzeige trotz Knopf stehen.
        val offen = meldungen.mapTo(HashSet()) { it.konto }
        aktiv().forEach { n -> if (n.tag !in offen) verwaltung?.cancel(n.tag, ID) }
        e.stillGemerkt.forEach { merken(it) }
        if (e.zeigen.isNotEmpty()) vermerken(if (sichtbarErlaubt()) Zustellereignis.BENACHRICHTIGT else Zustellereignis.NICHT_ERLAUBT)
        if (!darf()) {
            // Als gezeigt merken, sonst steht dieselbe Nachricht bei jedem Abgleich wieder im Zustellprotokoll.
            e.zeigen.forEach { merken(it) }
            e.nachgereicht.forEach { merken(it) }
            return
        }
        e.zeigen.forEach { m ->
            merken(m)
            verwaltung?.notify(m.konto, ID, bauen(m, leise = false))
        }
        // Text kam nach: still erneuern.
        e.nachgereicht.forEach { m ->
            merken(m)
            verwaltung?.notify(m.konto, ID, bauen(m, leise = true))
        }
        // Gerade Gebautes trägt schon den richtigen Stand, Android meldet es aber vielleicht noch mit dem alten.
        knoepfeNeu(ausser = (e.zeigen + e.nachgereicht).mapTo(HashSet()) { it.konto })
    }

    private fun merken(m: Meldung) {
        gezeigt[m.konto] = m.neueste.schluessel
        gezeigtTexte[m.konto] = m.abschriften
    }

    /** Android zeigt sie auch: Recht da, Benachrichtigungen für Rohrpost an und der Kanal nicht ausgeschaltet. */
    private fun sichtbarErlaubt(): Boolean =
        darf() && verwaltung?.areNotificationsEnabled() != false &&
            verwaltung?.getNotificationChannel(KANAL)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun darf(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            kontext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Ein Tipp öffnet das Gespräch, nur über den nicht exportierten Namen des Startfensters (seit M10b). */
    private fun oeffnen(konto: String): PendingIntent = PendingIntent.getActivity(
        kontext,
        konto.hashCode(),
        Intent().setClassName(kontext, RohrpostActivity.GESPRAECH)
            .setAction(RohrpostActivity.AKTION_GESPRAECH)
            .putExtra(RohrpostActivity.EXTRA_KONTO, konto)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * „Antworten“ für Android Auto und die Leiste: genau eine Eingabe, ohne Fenster, veränderlich, weil Android die
     * Antwort einträgt. Kennzahlen je Gespräch fest, die Adresse trennt die Gespräche ohnehin.
     */
    private fun antworten(konto: String, bis: String): NotificationCompat.Action {
        val absicht = Intent(Antwortempfaenger.AKTION_ANTWORTEN, Antwortempfaenger.adresse(konto, bis))
            .setClass(kontext, Antwortempfaenger::class.java)
        val ausloeser = PendingIntent.getBroadcast(kontext, konto.hashCode(), absicht, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val eingabe = RemoteInput.Builder(Antwortempfaenger.EINGABE).setLabel(kontext.getString(R.string.antworten)).build()
        return NotificationCompat.Action.Builder(R.drawable.ic_benachrichtigung, kontext.getString(R.string.antworten), ausloeser)
            .addRemoteInput(eingabe)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(false)
            .build()
    }

    /**
     * „Als gelesen markieren“: ohne Eingabe und ohne Fenster, unveränderlich. Seit 17.12.2026 (Wunsch des Eigentümers)
     * immer sichtbar in der Leiste des Handys, im Auto ([imAuto]) kurz als „Gelesen“ (Wunsch vom 13.12.2026).
     * Gelesenes verschwindet, so schließt der Knopf.
     */
    private fun gelesen(konto: String, bis: String): NotificationCompat.Action {
        val absicht = Intent(Antwortempfaenger.AKTION_GELESEN, Antwortempfaenger.adresse(konto, bis))
            .setClass(kontext, Antwortempfaenger::class.java)
        val ausloeser = PendingIntent.getBroadcast(kontext, konto.hashCode(), absicht, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val titel = kontext.getString(if (imAuto) R.string.gelesen_knopf else R.string.als_gelesen)
        return NotificationCompat.Action.Builder(R.drawable.ic_benachrichtigung, titel, ausloeser)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
    }

    /**
     * Paket „Mitmachen“: Jemand bittet um Aufnahme (nur auf dem Handy, das einladen darf). Ohne Namen, auch
     * entsperrt: Wer fragt, zeigt erst die Liste in der App. Ein Tipp öffnet die App.
     */
    fun anfrage(nummer: Long) = anfrageMelden(ANFRAGE + nummer, R.string.anfrage_verdeckt, R.string.anfrage_neu_text)

    fun anfrageErledigt(nummer: Long) {
        verwaltung?.cancel(ANFRAGE + nummer, ID_ANFRAGE)
    }

    /** Ein neues Handy will per Link ein Konto zurückholen und wartet auf die Freigabe, ebenfalls ohne Namen. */
    fun rueckholung(nummer: Long) = anfrageMelden(RUECKHOLUNG + nummer, R.string.rueckholung_verdeckt, R.string.rueckholung_neu_text)

    fun rueckholungErledigt(nummer: Long) {
        verwaltung?.cancel(RUECKHOLUNG + nummer, ID_ANFRAGE)
    }

    private fun anfrageMelden(marke: String, titel: Int, text: Int) {
        if (!darf()) return
        val start = kontext.packageManager.getLaunchIntentForPackage(kontext.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) ?: return
        val n = Notification.Builder(kontext, KANAL)
            .setSmallIcon(R.drawable.ic_benachrichtigung)
            .setColor(kontext.getColor(R.color.blau))
            .setContentTitle(kontext.getString(titel))
            .setContentText(kontext.getString(text))
            .setContentIntent(PendingIntent.getActivity(kontext, ID_ANFRAGE, start, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .build()
        verwaltung?.notify(marke, ID_ANFRAGE, n)
    }

    private fun oeffentlich(): Notification = Notification.Builder(kontext, KANAL)
        .setSmallIcon(R.drawable.ic_benachrichtigung)
        .setContentTitle(kontext.getString(R.string.app_name))
        .setContentText(kontext.getString(R.string.neue_nachricht))
        .build()

    /** Mit Name und Text, den Sperrbildschirm regelt Android. [leise]: ersetzt eine schon gezeigte Benachrichtigung ohne Ton. */
    private fun bauen(m: Meldung, leise: Boolean): Notification {
        // Seit dem Paket „Android Auto“ mit AndroidX gebaut wie in der Anleitung von Google: Android Auto liest Stil
        // und Aktionen über NotificationCompat, auch „ohne Fenster“, das Android selbst nicht kennt.
        val ich = Person.Builder().setName(kontext.getString(R.string.du_selbst)).build()
        val name = m.name.ifBlank { kontext.getString(R.string.ohne_namen) }
        val absender = Person.Builder().setName(name).setKey(m.konto).build()
        val stil = NotificationCompat.MessagingStyle(ich)
        if (m.gruppe) {
            // Seit M8c: Gruppenname oben, an jeder Zeile der Name dessen, der sie schrieb.
            stil.setConversationTitle(name)
            stil.setGroupConversation(true)
        }
        m.zeilen.forEach { z ->
            val wer = if (m.gruppe) {
                Person.Builder().setName(z.von?.ifBlank { null } ?: kontext.getString(R.string.ohne_namen)).setKey(z.vonKonto ?: m.konto).build()
            } else {
                absender
            }
            stil.addMessage(NotificationCompat.MessagingStyle.Message(zeile(z), z.eingang, wer))
        }
        return NotificationCompat.Builder(kontext, KANAL)
            .setSmallIcon(R.drawable.ic_benachrichtigung)
            .setColor(kontext.getColor(R.color.blau))
            .setStyle(stil)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(oeffentlich())
            .setContentIntent(oeffnen(m.konto))
            .apply { if (m.antwortbar) addAction(antworten(m.konto, m.neueste.schluessel)) }
            .apply { addAction(gelesen(m.konto, m.neueste.schluessel)) }
            .setAutoCancel(true)
            .setOnlyAlertOnce(leise)
            .setWhen(m.neueste.eingang)
            .setShowWhen(true)
            .addExtras(Bundle().apply { putBoolean(EXTRA_AUTOKNOPF, imAuto) })
            .build()
    }

    private fun zeile(z: Meldung.Zeile): CharSequence = when (z.art) {
        Blasenart.TEXT -> z.text.orEmpty()
        Blasenart.FOTO -> z.text?.takeIf { it.isNotBlank() }?.let { kontext.getString(R.string.foto_mit_text, it) } ?: kontext.getString(R.string.foto)
        // Gesprochen statt „0:12“: Android Auto liest die Zeile vor und machte aus „0:12“ eine Uhrzeit. Ohne Länge
        // (unter 1 s, etwa ein fehlendes Feld) nur „Sprachnachricht“, sonst hieße es „0 Sekunden“.
        Blasenart.SPRACHE -> {
            val art = mitDauer(R.string.sprachnachricht, R.string.sprachnachricht_vorlesen, z.dauerMs)
            z.abschrift?.let { kontext.getString(R.string.sprachnachricht_mit_text, art, it) } ?: art
        }
        Blasenart.VIDEO -> mitDauer(R.string.videonotiz, R.string.videonotiz_vorlesen, z.dauerMs)
        Blasenart.ANHANG -> Datei.name(z.name)?.let { kontext.getString(R.string.datei_mit_name, it) } ?: kontext.getString(R.string.anhang_kurz)
        Blasenart.UNLESBAR -> kontext.getString(R.string.unlesbar)
        Blasenart.GELOESCHT -> kontext.getString(R.string.nachricht_geloescht)
        Blasenart.NEUER -> kontext.getString(R.string.neuere_fassung_kurz)
        Blasenart.ABSTIMMUNG -> kontext.getString(R.string.abstimmung_mit_frage, z.text.orEmpty())
        Blasenart.KONTAKTFRAGE -> kontext.getString(R.string.kontaktfrage_kurz, z.text.orEmpty().ifBlank { kontext.getString(R.string.kontakt_jemand) })
        Blasenart.KONTAKTKARTE -> kontext.getString(R.string.kontaktkarte_kurz, z.text.orEmpty().ifBlank { kontext.getString(R.string.ohne_namen) })
        // Ungelesen sind nur verpasste Anrufe (seit M9b), alle anderen gelten sofort als gelesen.
        Blasenart.ANRUF -> kontext.getString(R.string.anruf_verpasst)
        Blasenart.HINWEIS -> z.text.orEmpty()
        Blasenart.EINLADUNG -> kontext.getString(R.string.einladung_kurz, z.text.orEmpty().lineSequence().first().ifBlank { kontext.getString(R.string.ohne_namen) })
    }

    private fun mitDauer(ohne: Int, mit: Int, dauerMs: Long): String =
        if (dauerMs < 1_000) kontext.getString(ohne) else kontext.getString(mit, Sprache.dauerGesprochen(dauerMs))

    companion object {
        const val KANAL = "nachrichten"
        private const val EXTRA_VERDECKT = "de.m3n5ch.rohrpost.verdeckt"
        private const val EXTRA_AUTOKNOPF = "de.m3n5ch.rohrpost.autoknopf"
        private const val ID = 1

        /** Eigene Nummer, damit [abgleichen] Anfragen nicht als gelesene Nachrichten wegräumt. */
        private const val ID_ANFRAGE = 2
        private const val ANFRAGE = "anfrage-"
        private const val RUECKHOLUNG = "rueckholung-"

        /** Höchstens so viele Nachrichten je Benachrichtigung. */
        const val ZEILEN = 6

        /** Reine Regel, ohne Android, damit sie sich testen lässt. */
        fun entscheiden(
            meldungen: List<Meldung>,
            gezeigt: Map<String, String>,
            start: Long,
            sichtbar: Boolean,
            texte: Map<String, Int> = emptyMap(),
        ): Entscheidung {
            val offen = meldungen.filter { it.zeilen.isNotEmpty() }
            val weg = gezeigt.keys.filter { konto -> offen.none { it.konto == konto } }
            val neu = offen.filter { gezeigt[it.konto] != it.neueste.schluessel }
            val (frisch, alt) = neu.partition { it.neueste.eingang >= start }
            val nachgereicht = offen.filter { gezeigt[it.konto] == it.neueste.schluessel && it.abschriften > (texte[it.konto] ?: 0) }
            return if (sichtbar) {
                // Die Oberfläche zeigt es gerade. Als gesehen merken, sonst klingelt es beim Verlassen der App.
                Entscheidung(emptyList(), weg, neu + nachgereicht)
            } else {
                Entscheidung(frisch, weg, alt, nachgereicht)
            }
        }
    }
}
