package de.m3n5ch.rohrpost.sicherung.drive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.RohrpostActivity
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Drivestand
import de.m3n5ch.rohrpost.sicherung.Dateisicherung
import de.m3n5ch.rohrpost.ui.Driveholen
import de.m3n5ch.rohrpost.ui.Drivezustand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Die tägliche Sicherung nach Google Drive, je Nutzer mit dem eigenen Google-Konto und voreingestellt aus. Hochgeladen
 * wird dieselbe verschlüsselte Datei wie bei „Chats als Datei“, Google sieht nur Konto, Größe und Zeit. Das Recht
 * `drive.file` gilt nur für Dateien, die Rohrpost selbst angelegt hat. Ein Zugang wird nicht gespeichert, Google Play
 * gibt ihn bei jedem Lauf neu.
 */
class Drivesicherung(
    private val kontext: Context,
    private val app: Set<String>,
    private val dateisicherung: Dateisicherung,
    private val brieftraeger: () -> Brieftraeger?,
) {
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Was die Seite „Sicherung“ zeigt. */
    var zustand by mutableStateOf(Drivezustand())
        private set

    /** Ändert [zustand] in einem Zug: Nachtlauf, Holen und die Seite schreiben gleichzeitig. */
    @Synchronized
    private fun zeigen(aenderung: (Drivezustand) -> Drivezustand) {
        zustand = aenderung(zustand)
    }

    private fun prozent(bisher: Long, gesamt: Long) {
        val neu = (bisher * 100 / gesamt.coerceAtLeast(1)).toInt().coerceIn(0, 100)
        if (zustand.prozent != neu) zeigen { it.copy(prozent = neu) }
    }

    /** Zählt mit, wie oft der Schalter bewegt wurde: Ein laufender Upload hört dann auf. */
    private val schaltungen = AtomicInteger()
    private val sperre = Any()
    private val netz: Drivenetz = Googleleitung()

    /** Liest den Stand neu, etwa beim Öffnen der Seite. */
    fun auffrischen() {
        val b = brieftraeger() ?: return
        zeigen {
            val stand = b.driveStand()
            it.copy(an = stand.an, bestaetigt = stand.bestaetigt.takeIf { zeit -> zeit > 0 }, zustimmungFehlt = stand.zustimmungFehlt)
        }
    }

    fun eingeschaltet(): Boolean = brieftraeger()?.driveStand()?.an == true

    /** Beim Start der App: aufräumen, planen und melden, falls lange nichts angekommen ist. */
    fun starten() {
        File(kontext.cacheDir, HOLEN).listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > TAG_MS }?.forEach { it.delete() }
        val b = brieftraeger() ?: return
        val stand = b.driveStand()
        if (stand.an) DriveDienst.planen(kontext) else DriveDienst.absagen(kontext)
        meldenWennNoetig(b)
        auffrischen()
    }

    /**
     * Fragt Google nach dem Zugang. Liefert das Fenster, das der Mensch dafür sehen muss, oder `null`, wenn der Zugang
     * da ist. Wirft, wenn Google Play nicht antwortet. Solange die Sicherung aus ist, lässt es das Google-Konto jedes Mal
     * auswählen, sonst käme man von einem falschen nicht mehr weg. Den Zugang widerruft Rohrpost dafür nicht: Google gäbe
     * der App danach womöglich die schon gesicherten Dateien nicht mehr zurück.
     */
    suspend fun fragen(): PendingIntent? = withContext(Dispatchers.IO) {
        val ergebnis = anfrage(kontoWaehlen = !eingeschaltet())
        if (ergebnis.hasResolution()) ergebnis.pendingIntent else null
    }

    /** Das Ergebnis des Fensters: Hat der Mensch zugestimmt? */
    fun zugestimmt(antwort: Intent?): Boolean = try {
        Identity.getAuthorizationClient(kontext).getAuthorizationResultFromIntent(antwort).accessToken != null
    } catch (_: Exception) {
        false
    }

    /** Schaltet ein und sichert gleich einmal, sobald WLAN da ist. */
    suspend fun einschalten() = withContext(Dispatchers.IO) {
        val b = brieftraeger() ?: return@withContext
        schaltungen.incrementAndGet()
        b.driveStandAendern {
            if (it.an) {
                it.copy(zustimmungFehlt = false)
            } else {
                Drivestand(an = true, eingeschaltet = System.currentTimeMillis(), bestaetigt = it.bestaetigt)
            }
        }
        DriveDienst.planen(kontext)
        DriveDienst.gleich(kontext)
        auffrischen()
    }

    suspend fun ausschalten() = withContext(Dispatchers.IO) {
        brieftraeger()?.driveStandAendern { it.copy(an = false, offen = null, zustimmungFehlt = false) }
        schaltungen.incrementAndGet()
        DriveDienst.absagen(kontext)
        uploaddatei().delete()
        auffrischen()
    }

    /** Das Google-Fenster ging nicht auf oder wurde abgebrochen. */
    fun anmeldungGescheitert() {
        zeigen { it.copy(holen = Driveholen.ANMELDUNG) }
    }

    /** Ein Lauf, blockiert. `true`, wenn nichts weiter zu tun ist. */
    internal fun sichern(frisch: Boolean = false, abgebrochen: () -> Boolean = { false }): Boolean = synchronized(sperre) {
        val b = brieftraeger() ?: return true
        val schaltung = schaltungen.get()
        if (!b.driveStand().an) return true
        wach(30) {
            // Ein ersetztes Handy sichert nicht mehr: Seine Chats sind alt, und seine Dateien drängten die neuen weg.
            if (!b.nochAngemeldet()) return true
            zeigen { it.copy(laeuft = true, prozent = null, gescheitert = null) }
            val ergebnis = try {
                hochladen(b, frisch) { abgebrochen() || schaltungen.get() != schaltung }
            } catch (_: Exception) {
                // Google Play nicht erreichbar, ohne Einzelheiten (Regel 4)
                Laufergebnis.GESCHEITERT
            }
            zeigen { z ->
                z.copy(laeuft = false, gescheitert = ergebnis.takeIf { it != Laufergebnis.BESTAETIGT && it != Laufergebnis.UNTERBROCHEN })
            }
            meldenWennNoetig(b)
            auffrischen()
            ergebnis == Laufergebnis.BESTAETIGT
        }
    }

    private fun hochladen(b: Brieftraeger, frisch: Boolean, abgebrochen: () -> Boolean): Laufergebnis {
        val token = anfrage().accessToken
        val ergebnis = if (token == null) {
            Laufergebnis.ZUGANG
        } else {
            Drivelauf(Driveapi(netz, token, ::erneuern), Kernquelle(b), uploaddatei(), abgebrochen = abgebrochen, fortschritt = ::prozent, frisch = frisch).laufen()
        }
        if (ergebnis != Laufergebnis.ZUGANG) return ergebnis
        // Nur wenn Google wirklich fragen will, hilft ein Tipp auf „Google erlauben“. Sonst später noch einmal.
        if (!anfrage().hasResolution()) return Laufergebnis.GESCHEITERT
        b.driveStandAendern { it.copy(zustimmungFehlt = it.an) }
        return ergebnis
    }

    /** Für den Knopf „Jetzt nach Drive sichern“, auch ohne WLAN und Ladekabel. */
    suspend fun jetzt() = withContext(Dispatchers.IO) { sichern(frisch = true) }

    @Synchronized
    private fun holenAnfangen(): Boolean {
        if (zustand.holen == Driveholen.LAEDT) return false
        zeigen { it.copy(holen = Driveholen.LAEDT, prozent = null) }
        return true
    }

    /**
     * Holt die Dateien dieses Kontos aus Drive ([zumHolen]) und spielt sie ein, die neueste zuerst. Läuft weiter, wenn
     * die Seite zugeht.
     */
    fun holen() {
        val b = brieftraeger() ?: return
        if (!holenAnfangen()) return
        bereich.launch {
            // Was gerade eingespielt wird, kann noch von hier sein und darf nicht weg.
            while (dateisicherung.stand?.laeuft == true) delay(WARTEN_MS)
            val ergebnis = try {
                val dateien = wach(120) { herunterladen(b) }
                if (dateien.isEmpty()) {
                    Driveholen.NICHTS
                } else {
                    while (!dateisicherung.einspielen(dateien.map(Uri::fromFile)) { uri -> uri.path?.let { File(it).delete() } }) delay(WARTEN_MS)
                    null
                }
            } catch (_: KeinPlatz) {
                Driveholen.KEIN_PLATZ
            } catch (_: Exception) {
                // Ohne Einzelheiten (Regel 4)
                Driveholen.GESCHEITERT
            }
            zeigen { it.copy(holen = ergebnis) }
        }
    }

    private class KeinPlatz : IOException()

    private fun herunterladen(b: Brieftraeger): List<File> {
        val token = anfrage().accessToken ?: throw Drivefehler(Driveproblem.ZUGANG)
        val api = Driveapi(netz, token, ::erneuern)
        val gewaehlt = zumHolen(api.dateien(), Kernquelle(b).konto)
        val ordner = File(kontext.cacheDir, HOLEN)
        ordner.listFiles()?.forEach { it.delete() }
        ordner.mkdirs()
        val gesamt = gewaehlt.sumOf { it.groesse }
        // Zweimal: Beim Einspielen liegen die Anhänge in der Datei und schon in Rohrpost.
        if (gewaehlt.isNotEmpty() && ordner.usableSpace < 2 * gesamt + LUFT) throw KeinPlatz()
        var vorher = 0L
        try {
            return gewaehlt.mapIndexed { i, d ->
                val ziel = File(ordner, "$i.rohrpost")
                ziel.outputStream().use { aus -> api.laden(d.id, aus) { gelesen -> prozent(vorher + gelesen, gesamt) } }
                if (ziel.length() != d.groesse) throw Drivefehler(Driveproblem.SONST)
                vorher += d.groesse
                ziel
            }
        } catch (e: Exception) {
            ordner.listFiles()?.forEach { it.delete() }
            throw e
        }
    }

    /** Hält die CPU wach, höchstens [minuten], dann entscheidet Android. */
    private inline fun <T> wach(minuten: Long, arbeit: () -> T): T {
        val sperre = (kontext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rohrpost:drive")
        sperre?.acquire(minuten * 60_000L)
        try {
            return arbeit()
        } finally {
            if (sperre?.isHeld == true) sperre.release()
        }
    }

    private fun anfrage(kontoWaehlen: Boolean = false): AuthorizationResult {
        val anfrage = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(RECHT)))
        if (kontoWaehlen) anfrage.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
        return Tasks.await(Identity.getAuthorizationClient(kontext).authorize(anfrage.build()), 60, TimeUnit.SECONDS)
    }

    /** Ein neuer Zugang für einen abgelaufenen. Ohne das Vergessen gäbe Google Play denselben noch einmal. */
    private fun erneuern(alt: String): String? {
        Tasks.await(
            Identity.getAuthorizationClient(kontext).clearToken(ClearTokenRequest.builder().setToken(alt).build()), 60, TimeUnit.SECONDS,
        )
        return anfrage().accessToken
    }

    private fun uploaddatei() = File(File(kontext.noBackupFilesDir, "drive"), "upload.rohrpost")

    private fun meldenWennNoetig(b: Brieftraeger) {
        val stand = b.driveStand()
        val jetzt = System.currentTimeMillis()
        // Ein ersetztes Handy sichert nicht mehr und mahnt auch nicht.
        if (!Drivezeiten.melden(stand, jetzt) || !b.nochAngemeldet()) return
        val verwaltung = kontext.getSystemService(NotificationManager::class.java) ?: return
        verwaltung.createNotificationChannel(
            NotificationChannel(KANAL, kontext.getString(R.string.drive_kanal), NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (!verwaltung.areNotificationsEnabled()) return
        val text = kontext.getString(if (stand.zustimmungFehlt) R.string.drive_meldung_zustimmung else R.string.drive_meldung_alt)
        val oeffnen = PendingIntent.getActivity(
            kontext, 0, Intent(kontext, RohrpostActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        verwaltung.notify(
            KANAL, 1,
            Notification.Builder(kontext, KANAL)
                .setSmallIcon(R.drawable.ic_benachrichtigung)
                .setContentTitle(kontext.getString(R.string.drive_meldung_titel))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(oeffnen)
                .setAutoCancel(true)
                .build(),
        )
        b.driveStandAendern { it.copy(gemeldet = jetzt) }
    }

    private inner class Kernquelle(private val b: Brieftraeger) : Drivequelle {
        /** Gekürzte Prüfsumme statt der Kontokennung: Google braucht nur „dasselbe Konto oder nicht“. */
        override val konto: String = MessageDigest.getInstance("SHA-256").digest("drive/${b.adresse.konto}".encodeToByteArray())
            .take(16).joinToString("") { "%02x".format(it) }

        override fun stand() = b.driveStand()
        override fun aendern(aenderung: (Drivestand) -> Drivestand) {
            b.driveStandAendern(aenderung)
        }

        override fun groesse(ohne: Set<String>) = b.dateigroesse(ohne)

        override fun bauen(ziel: File, ohne: Set<String>, pruefen: () -> Unit): Set<String> {
            if (ziel.parentFile!!.usableSpace < b.dateigroesse(ohne) + LUFT) throw IOException()
            return ziel.outputStream().buffered().use { b.inDateiSichern(it, app, ohne) { _, _ -> pruefen() }.summen }
        }
    }

    private companion object {
        const val RECHT = "https://www.googleapis.com/auth/drive.file"
        const val KANAL = "drivesicherung"
        const val HOLEN = "drive"
        const val LUFT = 200L * 1024 * 1024
        const val WARTEN_MS = 1_000L
        const val TAG_MS = 24L * 60 * 60 * 1000
    }
}
