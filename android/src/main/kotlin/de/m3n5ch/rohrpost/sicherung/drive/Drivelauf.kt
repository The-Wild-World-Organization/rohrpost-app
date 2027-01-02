package de.m3n5ch.rohrpost.sicherung.drive

import de.m3n5ch.rohrpost.kern.DriveUpload
import de.m3n5ch.rohrpost.kern.Drivestand
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Woher die Sicherung kommt und wo ihr Stand liegt: im Betrieb der Kern. */
internal interface Drivequelle {
    /** Kennung des Rohrpost-Kontos, die an der Datei hängt. */
    val konto: String

    fun stand(): Drivestand
    fun aendern(aenderung: (Drivestand) -> Drivestand)

    /** Ungefähre Größe einer Datei ohne die Anhänge in [ohne]. */
    fun groesse(ohne: Set<String>): Long

    /** Schreibt die verschlüsselte Datei und liefert die Prüfsummen der Anhänge darin. [pruefen] wirft, wenn der Lauf enden soll. */
    fun bauen(ziel: File, ohne: Set<String>, pruefen: () -> Unit): Set<String>
}

enum class Laufergebnis {
    /** Google hat die Datei mit passender Größe und Prüfsumme bestätigt. */
    BESTAETIGT,

    /** Android hat den Lauf beendet, der nächste setzt fort. */
    UNTERBROCHEN,
    ZUGANG,
    VOLL,
    GESCHEITERT,
}

/**
 * Was „Aus Drive holen“ lädt: von jedem Handy, das für dieses Konto gesichert hat, die neueste und die neueste große
 * Datei, die neueste zuerst. Ein neues Handy, das schon selbst gesichert hat, verdeckt so nicht die Dateien des alten.
 */
internal fun zumHolen(alle: List<Drivedatei>, konto: String): List<Drivedatei> =
    alle.filter { it.konto == konto }
        .groupBy { it.geraet }
        .values
        .flatMap { einGeraet ->
            val neueste = einGeraet.sortedByDescending { it.erstellt }
            listOfNotNull(neueste.firstOrNull(), neueste.firstOrNull { it.gross }).distinct()
        }
        .sortedByDescending { it.erstellt }

/**
 * Ein Lauf der täglichen Sicherung: neue Datei bauen oder eine angefangene fortsetzen, hochladen, prüfen, ältere
 * löschen. Nie wird eine vorhandene Datei überschrieben, und gelöscht wird erst nach der Bestätigung.
 */
internal class Drivelauf(
    private val api: Driveapi,
    private val quelle: Drivequelle,
    /** Die fertige Datei, solange ihr Upload läuft. */
    private val datei: File,
    private val uhr: () -> Long = System::currentTimeMillis,
    private val abgebrochen: () -> Boolean = { false },
    private val fortschritt: (Long, Long) -> Unit = { _, _ -> },
    private val stueckgroesse: Int = STUECK,
    /** Ging nur der Rest einer älteren Datei hoch, kommt gleich noch eine neue dazu („Jetzt sichern“). */
    private val frisch: Boolean = false,
) {
    private class Abbruch : RuntimeException()

    fun laufen(): Laufergebnis = try {
        val ordner = api.ordner()
        val beginn = uhr()
        val ergebnis = einmal(ordner)
        if (frisch && ergebnis == Laufergebnis.BESTAETIGT && quelle.stand().bestaetigt < beginn) einmal(ordner) else ergebnis
    } catch (_: Abbruch) {
        Laufergebnis.UNTERBROCHEN
    } catch (e: Drivefehler) {
        when (e.problem) {
            Driveproblem.ZUGANG -> Laufergebnis.ZUGANG
            Driveproblem.VOLL -> Laufergebnis.VOLL
            Driveproblem.SONST -> Laufergebnis.GESCHEITERT
        }
    } catch (_: Exception) {
        // Bewusst ohne Einzelheiten (Regel 4): kein Netz, Speicher voll
        Laufergebnis.GESCHEITERT
    }

    /** Eine abgelaufene Sitzung beginnt einmal von vorn. */
    private fun einmal(ordner: String): Laufergebnis = hochladen(ordner) ?: hochladen(ordner) ?: Laufergebnis.GESCHEITERT

    private fun pruefen() {
        if (abgebrochen()) throw Abbruch()
    }

    /** `null`: Die Sitzung war weg, der Stand ist bereinigt. */
    private fun hochladen(ordner: String): Laufergebnis? {
        var upload = quelle.stand().offen?.takeIf {
            datei.isFile && datei.length() == it.laenge && uhr() - it.begonnen < SITZUNG_MS
        }
        var stand: Uploadstand
        if (upload != null) {
            stand = api.stand(upload.sitzung, upload.laenge)
        } else {
            upload = neu(ordner)
            stand = Uploadstand.Weiter(0)
        }
        RandomAccessFile(datei, "r").use { lesen ->
            val puffer = ByteArray(stueckgroesse)
            var zuletzt = -1L
            var ohneFortschritt = 0
            var nachgefragt = false
            while (true) {
                val jetzt = stand as? Uploadstand.Weiter ?: break
                if (abgebrochen()) return Laufergebnis.UNTERBROCHEN
                // Alles ist oben, aber Google schließt nicht ab: einmal nachfragen, dann von vorn.
                if (jetzt.ab >= upload.laenge) {
                    if (nachgefragt) break
                    nachgefragt = true
                    stand = api.stand(upload.sitzung, upload.laenge)
                    continue
                }
                // Nimmt Google wiederholt nichts an, hilft erst ein neuer Lauf.
                ohneFortschritt = if (jetzt.ab > zuletzt) 0 else ohneFortschritt + 1
                if (ohneFortschritt > 2) return Laufergebnis.GESCHEITERT
                zuletzt = jetzt.ab
                val anzahl = minOf(puffer.size.toLong(), upload.laenge - jetzt.ab).toInt()
                lesen.seek(jetzt.ab)
                lesen.readFully(puffer, 0, anzahl)
                stand = api.stueck(upload.sitzung, puffer, anzahl, jetzt.ab, upload.laenge)
                fortschritt(jetzt.ab + anzahl, upload.laenge)
            }
        }
        val fertig = stand as? Uploadstand.Fertig
        if (fertig == null) {
            verwerfen()
            return null
        }
        if (fertig.groesse != upload.laenge || !fertig.md5.equals(upload.md5, ignoreCase = true)) {
            verwerfen()
            if (fertig.id.isNotEmpty()) api.loeschen(fertig.id)
            return Laufergebnis.GESCHEITERT
        }
        bestaetigen(upload, fertig.id)
        datei.delete()
        // Die neue Datei ist sicher oben. Scheitert das Aufräumen, holt es der nächste Lauf nach.
        try {
            aufraeumen(ordner)
        } catch (_: Exception) {
            // Ohne Einzelheiten (Regel 4)
        }
        return Laufergebnis.BESTAETIGT
    }

    private fun neu(ordner: String): DriveUpload {
        verwerfen()
        val stand = quelle.stand()
        val jetzt = uhr()
        val geraet = stand.eingeschaltet.toString()
        val gross = stand.grossZeit == 0L || jetzt - stand.grossZeit >= GROSS_ALLE_MS ||
            quelle.groesse(stand.grossSummen) > KLEIN_HOECHSTENS ||
            // Fehlt genau die große Datei in Drive, auf der sie aufbauen, nützen die kleinen allein nichts.
            stand.grossId.isEmpty() || api.dateien().none { it.id == stand.grossId }
        datei.parentFile?.mkdirs()
        try {
            val summen = quelle.bauen(datei, if (gross) emptySet() else stand.grossSummen, ::pruefen)
            val md5 = md5(datei)
            val name = "Rohrpost-${if (gross) "gross" else "klein"}-${SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.ROOT).format(Date(jetzt))}.rohrpost"
            val sitzung = api.beginnen(ordner, name, datei.length(), gross, quelle.konto, geraet)
            val upload = DriveUpload(gross, name, sitzung, datei.length(), md5, jetzt, summen)
            quelle.aendern { it.copy(offen = upload) }
            return upload
        } catch (e: Exception) {
            // Ein Rest nähme dem nächsten Lauf den Platz zum Bauen.
            datei.delete()
            throw e
        }
    }

    private fun verwerfen() {
        quelle.aendern { it.copy(offen = null) }
        datei.delete()
    }

    private fun bestaetigen(upload: DriveUpload, id: String) = quelle.aendern {
        // Der Zeitpunkt des Baus zählt: Was danach kam, ist noch nicht gesichert.
        it.copy(
            offen = null,
            bestaetigt = upload.begonnen,
            zustimmungFehlt = false,
            grossZeit = if (upload.gross) upload.begonnen else it.grossZeit,
            grossSummen = if (upload.gross) upload.summen else it.grossSummen,
            grossId = if (upload.gross) id else it.grossId,
        )
    }

    /**
     * Behält von diesem Handy je Art die zwei neuesten Dateien. Dateien eines früheren Handys desselben Kontos gehen
     * erst, wenn dieses seit 14 Tagen sichert und selbst zwei große oben hat. Dateien eines neueren Handys löscht es nie,
     * etwa wenn es ersetzt wurde und weiterläuft. Fremde Konten im selben Google-Konto bleiben unberührt.
     */
    private fun aufraeumen(ordner: String) {
        val seit = quelle.stand().eingeschaltet
        val (eigene, andere) = api.dateien(ordner).filter { it.konto == quelle.konto }.partition { it.geraet == seit.toString() }
        val nachArt = eigene.groupBy { it.gross }.mapValues { (_, liste) -> liste.sortedByDescending { it.erstellt } }
        nachArt.values.forEach { liste -> liste.drop(BEHALTEN).forEach { api.loeschen(it.id) } }
        if (nachArt[true].orEmpty().size < BEHALTEN || uhr() - seit < FRUEHERE_BEHALTEN_MS) return
        andere.filter { d -> d.geraet.toLongOrNull()?.let { it < seit } == true }.forEach { api.loeschen(it.id) }
    }

    private fun md5(von: File): String {
        val summe = MessageDigest.getInstance("MD5")
        von.inputStream().use { ein ->
            val puffer = ByteArray(64 * 1024)
            while (true) {
                pruefen()
                val n = ein.read(puffer)
                if (n < 0) break
                summe.update(puffer, 0, n)
            }
        }
        return summe.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val STUECK = 8 * 1024 * 1024
        const val BEHALTEN = 2
        const val GROSS_ALLE_MS = 28L * 24 * 60 * 60 * 1000
        const val KLEIN_HOECHSTENS = 500_000_000L
        const val FRUEHERE_BEHALTEN_MS = 14L * 24 * 60 * 60 * 1000

        /** Google hält eine Upload-Sitzung eine Woche. */
        const val SITZUNG_MS = 6L * 24 * 60 * 60 * 1000
    }
}
