package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.kern.GekoppelterPc
import de.m3n5ch.rohrpost.kern.PcAbmeldung
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val koppeldatum = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN)

/** Der Tag des Koppelns, etwa „18. Dezember 2026“. */
internal fun koppeltag(ms: Long, zone: ZoneId): String = koppeldatum.format(Instant.ofEpochMilli(ms).atZone(zone))

/**
 * „Meine PCs“ (Variante A): alle gekoppelten PCs mit „Abmelden“ samt Nachfrage, darunter „PC koppeln“. Die Liste kommt
 * bei jedem Öffnen frisch vom Server ([laden], `null` ohne Verbindung), so steht hier auch ein PC, den man nicht kennt.
 */
@Composable
fun PcAnsicht(laden: suspend () -> List<GekoppelterPc>?, abmelden: suspend (Int) -> PcAbmeldung?, koppeln: () -> Unit, zurueck: () -> Unit) {
    val f = LocalFarben.current
    val bereich = rememberCoroutineScope()
    var versuch by remember { mutableIntStateOf(0) }
    var laedt by remember { mutableStateOf(true) }
    var pcs by remember { mutableStateOf<List<GekoppelterPc>?>(null) }
    // Übersteht das Drehen: nur die Nummern, die Liste kommt danach frisch.
    var fragen by rememberSaveable { mutableStateOf<Int?>(null) }
    var offen by rememberSaveable { mutableStateOf<Int?>(null) }
    var chatsBleiben by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(versuch) {
        laedt = true
        pcs = laden()
        laedt = false
    }
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.pcs_titel), zurueck = zurueck)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val liste = pcs
            val frage = liste?.firstOrNull { it.nummer == fragen }
            when {
                laedt -> Laeuft(stringResource(R.string.einen_moment))
                frage != null -> {
                    Hinweis(Hinweisart.ACHTUNG, stringResource(if (frage.fertig) R.string.pcs_abmelden_frage else R.string.pcs_abmelden_frage_unfertig, pcName(frage)))
                    Hauptknopf(stringResource(R.string.pcs_abmelden_ja)) {
                        fragen = null
                        laedt = true
                        bereich.launch {
                            offen = frage.nummer
                            chatsBleiben = abmelden(frage.nummer) == PcAbmeldung.CHATS_BLEIBEN
                            versuch++
                        }
                    }
                    Nebenknopf(stringResource(R.string.doch_nicht)) { fragen = null }
                }
                else -> {
                    if (gescheitert(offen, liste)) Hinweis(Hinweisart.FEHLER, stringResource(R.string.pcs_abmelden_fehler))
                    if (chatsBleiben) Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.pcs_chats_bleiben))
                    when {
                        liste == null -> {
                            Hinweis(Hinweisart.FEHLER, stringResource(R.string.pcs_fehler))
                            Nebenknopf(stringResource(R.string.pruefen_erneut)) { versuch++ }
                        }
                        liste.isEmpty() -> Absatz(stringResource(R.string.pcs_keine))
                        else -> Pcliste(liste) { offen = null; chatsBleiben = false; fragen = it.nummer }
                    }
                    Hauptknopf(stringResource(R.string.pc_koppeln), onClick = koppeln)
                }
            }
        }
    }
}

/**
 * Ob das Abmelden des PCs [nummer] gescheitert ist: nur, wenn er noch in der frischen [liste] steht. Ging bloß die
 * Antwort des Servers verloren, ist er weg und alles gut.
 */
internal fun gescheitert(nummer: Int?, liste: List<GekoppelterPc>?): Boolean = nummer != null && liste.orEmpty().any { it.nummer == nummer }

/** Wie ein PC in Liste und Nachfrage heißt. Ohne Datum (älterer Server) unterscheidet ihn die Nummer. */
@Composable
private fun pcName(pc: GekoppelterPc): String = pc.gekoppeltAm?.let { stringResource(R.string.pcs_vom, koppeltag(it, ZoneId.systemDefault())) }
    ?: stringResource(R.string.pcs_nummer, pc.nummer)

@Composable
private fun Pcliste(liste: List<GekoppelterPc>, abmelden: (GekoppelterPc) -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.karte)) {
        for ((i, pc) in liste.withIndex()) {
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = f.linie)
            val name = pcName(pc)
            val beschreibung = stringResource(R.string.pcs_abmelden_beschreibung, name)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, color = f.tinte)
                    if (!pc.fertig) Text(stringResource(R.string.pcs_unfertig), style = MaterialTheme.typography.bodyMedium, color = f.leise)
                }
                Box(
                    Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Rundung.gross)).clickable(role = Role.Button) { abmelden(pc) }
                        .semantics { contentDescription = beschreibung }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.pcs_abmelden), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = f.koralle)
                }
            }
        }
    }
}
