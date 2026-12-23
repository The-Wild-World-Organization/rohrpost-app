package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.push.Zustelleintrag
import de.m3n5ch.rohrpost.push.Zustellereignis
import de.m3n5ch.rohrpost.push.Zustellprotokoll
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Seit dem Paket „Logs“: eigener Bereich unter „Über Rohrpost“ für das Zustellprotokoll. Nur lokal, nie Inhalte. */
@Composable
fun LogAnsicht(protokoll: List<Zustelleintrag>, teilen: () -> Unit, zurueck: () -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.logs_titel), zurueck = zurueck)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Seit dem Paket „Logging“: als Text teilen (etwa an den eigenen PC), damit sich Fehler nachlesen lassen.
            if (protokoll.isNotEmpty()) Nebenknopf(stringResource(R.string.logs_teilen), onClick = teilen)
            Zustellprotokollblock(protokoll)
        }
    }
}

/**
 * Was auf dem Weg der Nachrichten zu diesem Handy geschah (Push, Abholen, Benachrichtigung), neueste zuerst. Nur
 * Uhrzeiten und feste Sätze. Zeigt, ob eine Verspätung an Google-Push, am Server oder am Handy lag.
 */
@Composable
private fun Zustellprotokollblock(eintraege: List<Zustelleintrag>) {
    val f = LocalFarben.current
    var alle by remember { mutableStateOf(false) }
    Text(stringResource(R.string.protokoll_titel), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Text(stringResource(R.string.logs_hinweis, Zustellprotokoll.TAGE), style = MaterialTheme.typography.bodyMedium, color = f.leise)
    if (eintraege.isEmpty()) {
        Text(stringResource(R.string.protokoll_leer), style = MaterialTheme.typography.bodyLarge, color = f.leise)
        return
    }
    val uhr = remember { SimpleDateFormat("EE HH:mm:ss", Locale.GERMANY) }
    (if (alle) eintraege else eintraege.take(PROTOKOLL_ZEILEN)).forEach { e ->
        val warnung = e.ereignis in WARNUNGEN
        Text(
            "${uhr.format(Date(e.zeit))}  ·  ${stringResource(protokollText(e.ereignis))}" +
                (Zustellprotokoll.zahlText(e)?.let { ": $it" } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
            color = if (warnung) f.tinte else f.leise,
            fontWeight = if (warnung) FontWeight.SemiBold else null,
        )
    }
    if (!alle && eintraege.size > PROTOKOLL_ZEILEN) {
        Nebenknopf(stringResource(R.string.protokoll_alle, eintraege.size), onClick = { alle = true })
    }
}

private const val PROTOKOLL_ZEILEN = 100

/** Was auf ein Problem hinweist, steht fett. */
private val WARNUNGEN = setOf(
    Zustellereignis.PUSH_ABGESTUFT, Zustellereignis.PUSH_GESCHEITERT, Zustellereignis.PUSHS_VERWORFEN,
    Zustellereignis.NACHHOLEN_GESCHEITERT, Zustellereignis.KEIN_SERVER, Zustellereignis.KENNUNG_GESCHEITERT,
    Zustellereignis.OHNE_FIREBASE, Zustellereignis.NICHT_ERLAUBT, Zustellereignis.SENDEN_GESCHEITERT,
    Zustellereignis.ABSCHRIFT_GESCHEITERT, Zustellereignis.KOPPLUNG_GESCHEITERT, Zustellereignis.VERLAUF_OHNE_PC,
    Zustellereignis.VERLAUF_GESCHEITERT, Zustellereignis.UEBERGABE_ABGELEHNT, Zustellereignis.UEBERGABE_GESCHEITERT,
    Zustellereignis.UNLESBAR, Zustellereignis.HINTERGRUND_FEHLER, Zustellereignis.VERLAUF_AUFGEGEBEN,
    Zustellereignis.HOCHLADEN_ABGEBROCHEN,
)

internal fun protokollText(e: Zustellereignis): Int = when (e) {
    Zustellereignis.START -> R.string.protokoll_start
    Zustellereignis.PUSH_HOCH -> R.string.protokoll_push_hoch
    Zustellereignis.PUSH_NORMAL -> R.string.protokoll_push_normal
    Zustellereignis.PUSH_ABGESTUFT -> R.string.protokoll_push_abgestuft
    Zustellereignis.PUSH_VERARBEITET -> R.string.protokoll_push_verarbeitet
    Zustellereignis.PUSH_GESCHEITERT -> R.string.protokoll_push_gescheitert
    Zustellereignis.PUSHS_VERWORFEN -> R.string.protokoll_pushs_verworfen
    Zustellereignis.NACHGEHOLT -> R.string.protokoll_nachgeholt
    Zustellereignis.NACHHOLEN_GESCHEITERT -> R.string.protokoll_nachholen_gescheitert
    Zustellereignis.VERBUNDEN -> R.string.protokoll_verbunden
    Zustellereignis.GETRENNT -> R.string.protokoll_getrennt
    Zustellereignis.KEIN_SERVER -> R.string.protokoll_kein_server
    Zustellereignis.KENNUNG_GEMELDET -> R.string.protokoll_kennung_gemeldet
    Zustellereignis.KENNUNG_GESCHEITERT -> R.string.protokoll_kennung_gescheitert
    Zustellereignis.OHNE_FIREBASE -> R.string.protokoll_ohne_firebase
    Zustellereignis.BENACHRICHTIGT -> R.string.protokoll_benachrichtigt
    Zustellereignis.NICHT_ERLAUBT -> R.string.protokoll_nicht_erlaubt
    Zustellereignis.KENNUNG_ANGEFRAGT -> R.string.protokoll_kennung_angefragt
    Zustellereignis.KENNUNG_ERHALTEN -> R.string.protokoll_kennung_erhalten
    Zustellereignis.SENDEN_GESCHEITERT -> R.string.protokoll_senden_gescheitert
    Zustellereignis.ABSCHRIFT_FERTIG -> R.string.protokoll_abschrift_fertig
    Zustellereignis.ABSCHRIFT_GESCHEITERT -> R.string.protokoll_abschrift_gescheitert
    Zustellereignis.KOPPLUNG_BEANTWORTET -> R.string.protokoll_kopplung_beantwortet
    Zustellereignis.KOPPLUNG_GESCHEITERT -> R.string.protokoll_kopplung_gescheitert
    Zustellereignis.VERLAUF_NACHRICHTEN -> R.string.protokoll_verlauf_nachrichten
    Zustellereignis.VERLAUF_GESPRAECHE -> R.string.protokoll_verlauf_gespraeche
    Zustellereignis.VERLAUF_HOCHGELADEN -> R.string.protokoll_verlauf_hochgeladen
    Zustellereignis.VERLAUF_GESCHICKT -> R.string.protokoll_verlauf_geschickt
    Zustellereignis.VERLAUF_OHNE_PC -> R.string.protokoll_verlauf_ohne_pc
    Zustellereignis.VERLAUF_GESCHEITERT -> R.string.protokoll_verlauf_gescheitert
    Zustellereignis.UEBERGABE_ANGEKOMMEN -> R.string.protokoll_uebergabe_angekommen
    Zustellereignis.UEBERGABE_ABGELEHNT -> R.string.protokoll_uebergabe_abgelehnt
    Zustellereignis.UEBERGABE_GELADEN -> R.string.protokoll_uebergabe_geladen
    Zustellereignis.UEBERGABE_GESCHEITERT -> R.string.protokoll_uebergabe_gescheitert
    Zustellereignis.UEBERGABE_EINTRAEGE -> R.string.protokoll_uebergabe_eintraege
    Zustellereignis.UEBERNOMMEN_NACHRICHTEN -> R.string.protokoll_uebernommen_nachrichten
    Zustellereignis.UEBERNOMMEN_GESPRAECHE -> R.string.protokoll_uebernommen_gespraeche
    Zustellereignis.UEBERSPRUNGEN_SCHON_DA -> R.string.protokoll_uebersprungen_schon_da
    Zustellereignis.UEBERSPRUNGEN_WARTEND -> R.string.protokoll_uebersprungen_wartend
    Zustellereignis.UEBERSPRUNGEN_UNLESBAR -> R.string.protokoll_uebersprungen_unlesbar
    Zustellereignis.UNLESBAR -> R.string.protokoll_unlesbar
    Zustellereignis.HINTERGRUND_FEHLER -> R.string.protokoll_hintergrund_fehler
    Zustellereignis.VERLAUF_AUFGEGEBEN -> R.string.protokoll_verlauf_aufgegeben
    Zustellereignis.HOCHLADEN_BEGONNEN -> R.string.protokoll_hochladen_begonnen
    Zustellereignis.HOCHLADEN_FORTGESETZT -> R.string.protokoll_hochladen_fortgesetzt
    Zustellereignis.HOCHLADEN_ABGEBROCHEN -> R.string.protokoll_hochladen_abgebrochen
    Zustellereignis.HOCHLADEN_NEU_BEGONNEN -> R.string.protokoll_hochladen_neu_begonnen
    Zustellereignis.HOCHLADEN_FERTIG -> R.string.protokoll_hochladen_fertig
}

