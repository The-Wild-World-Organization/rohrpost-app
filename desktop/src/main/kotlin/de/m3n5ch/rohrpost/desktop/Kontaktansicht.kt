package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Weblink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Der eigene Kontaktcode, wie das Fenster ihn zeigt: [text] im QR-Code, [link] zum Verschicken. */
internal class EigenerCode(val name: String, val text: String, val link: String) {
    override fun toString(): String = "EigenerCode"
}

/** Wie lange das Fenster wartet, bis es wieder nach dem Namen vom Handy sieht. */
private const val NACHSEHEN_MS = 2_000L

/**
 * „Neuer Kontakt“ (Paket „Personen am PC“): oben der eigene Code als QR und Link, unten der Code des anderen. Wie am
 * Handy reicht einer von beiden. [hinzugefuegt] bekommt das Konto.
 */
@Composable
internal fun Kontaktfenster(b: Briefdienst, zu: () -> Unit, hinzugefuegt: (String) -> Unit) {
    val bereich = rememberCoroutineScope()
    var eigener by remember(b) { mutableStateOf<EigenerCode?>(null) }
    var kopiert by remember { mutableStateOf(false) }
    var eingabe by remember { mutableStateOf("") }
    var laeuft by remember { mutableStateOf(false) }
    var gescheitert by remember { mutableStateOf(false) }
    // Ein frisch gekoppelter PC wartet auf den Namen vom Handy. Er kommt von selbst, dann erscheint der Code.
    LaunchedEffect(b) {
        while (eigener == null) {
            eigener = withContext(Dispatchers.IO) {
                try {
                    if (b.kontaktcodeBereit()) b.kontaktcode().let { EigenerCode(it.name, it.zuText(), Weblink.kontakt(it)) } else null
                } catch (fehler: Exception) {
                    logbuch.fehler("KONTAKTCODE_FEHLER", fehler)
                    null
                }
            }
            if (eigener == null) delay(NACHSEHEN_MS)
        }
    }
    val code = remember(eingabe) { kontaktFinden(eingabe) }
    val fehler = when {
        eingabe.isBlank() -> null
        code == null -> Kontaktfehler.KEINER
        else -> kontaktPruefen(code, b.adresse.konto, b.server)
    }
    KontaktDialog(
        eigener, kopiert, eingabe, name = code?.name?.takeIf { fehler == null },
        fehler = if (gescheitert) "Das hat gerade nicht geklappt. Bitte noch einmal versuchen." else fehler?.satz.orEmpty(),
        // Ohne den Namen vom Handy ginge der Rechnername hinaus, der Kern lehnt dann ab.
        bereit = code != null && fehler == null && !laeuft && eigener != null,
        aendern = { eingabe = it; gescheitert = false },
        kopieren = { eigener?.let { kopiert = inZwischenablage("So findest du mich in Rohrpost. Tipp auf diesen Link:\n${it.link}") } },
        hinzufuegen = {
            if (code != null && !laeuft && eigener != null) {
                laeuft = true
                bereich.launch {
                    val konto = withContext(Dispatchers.IO) {
                        try {
                            b.kontaktHinzufuegen(code).also { logbuch.schreiben("KONTAKT_HINZUGEFUEGT") }
                        } catch (e: Exception) {
                            logbuch.fehler("KONTAKT_GESCHEITERT", e)
                            null
                        }
                    }
                    laeuft = false
                    if (konto == null) gescheitert = true else hinzugefuegt(konto)
                }
            }
        },
        zu = zu,
    )
}

/** Das Fenster selbst, ohne Briefträger (`VorschauTest`). [name] ist der Mensch aus dem eingefügten Code. */
@Composable
internal fun KontaktDialog(
    eigener: EigenerCode?, kopiert: Boolean, eingabe: String, name: String?, fehler: String, bereit: Boolean,
    aendern: (String) -> Unit, kopieren: () -> Unit, hinzufuegen: () -> Unit, zu: () -> Unit,
) {
    val f = LocalFarben.current
    AlertDialog(
        onDismissRequest = zu,
        title = { Text("Neuer Kontakt") },
        text = {
            Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Dein Code", style = MaterialTheme.typography.titleMedium)
                if (eigener == null) {
                    Hinweis("Der Code erscheint gleich, dann kannst du auch jemanden hinzufügen. Dafür braucht dein Handy die neueste App und Internet.")
                } else {
                    Text("Das andere Handy liest ihn unter „Kontakt hinzufügen“ ein. Dort heißt du dann „${eigener.name}“.", style = MaterialTheme.typography.bodyMedium)
                    // Der Code braucht hellen Grund, auch im dunklen Modus.
                    Box(Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(Rundung.mittel)).background(Festfarben.weiss)) { QrBild(eigener.text, Modifier.width(260.dp)) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Nebenknopf(if (kopiert) "Link kopiert" else "Meinen Link kopieren", if (kopiert) Symbolform.HAKEN else Symbolform.KOPIEREN, kopieren)
                        Text("Schick ihn nur an Menschen, die du kennst.", style = MaterialTheme.typography.bodySmall, color = f.leise, modifier = Modifier.weight(1f))
                    }
                }
                Trenner()
                Text("Oder den Code des anderen", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(eingabe, aendern, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(Rundung.mittel), label = { Text("Link oder Code einfügen") })
                if (fehler.isNotEmpty()) Hinweis(fehler, warnung = true)
                else if (name != null) Text("Danach könnt ihr euch schreiben, du und ${name.ifBlank { "diese Person" }}.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = hinzufuegen, enabled = bereit) { Text("Hinzufügen") } },
        dismissButton = { TextButton(onClick = zu) { Text("Schließen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}

/** „Kontakt teilen“ im Chat mit [partner]: Ein Klick fragt den Menschen, im Chat steht dann die Karte „wurde gefragt“. */
@Composable
internal fun KontaktTeilenDialog(partner: String, menschen: List<Person>, fragen: (Person) -> Unit, abbrechen: () -> Unit) {
    val f = LocalFarben.current
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text("Wen willst du $partner geben?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (menschen.isEmpty()) "Du hast noch niemanden, den du weitergeben kannst." else "Wer ausgewählt ist, wird vorher gefragt.",
                    style = MaterialTheme.typography.bodyMedium, color = f.leise,
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(menschen, key = { it.konto }) { g ->
                        Karte(Modifier.fillMaxWidth(), aktion = { fragen(g) }) {
                            Bildchen(g.name.ifBlank { "?" })
                            Text(gespraechsname(g.konto, g.name, false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = abbrechen) { Text("Abbrechen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}

/** Was eine Frage oder Karte im Chat auslösen kann. */
internal class Kontakttaten(val antworten: (Boolean) -> Unit = {}, val hinzufuegen: () -> Unit = {}, val schreiben: () -> Unit = {})

/**
 * Kontaktfrage oder Kontaktkarte in der Blase, Sätze wie am Handy. [partner] ist der andere in diesem Chat, [name] bei
 * einer Frage der, der einen bekäme, bei einer Karte der weitergegebene Mensch.
 */
@Composable
internal fun Kontaktinhalt(frage: Boolean, name: String, partner: String, lage: Kontaktlage, farbe: Color, taten: Kontakttaten) {
    val wer = name.ifBlank { if (frage) "jemanden" else "Ohne Namen" }
    Column(Modifier.widthIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (frage) {
            Text("Darf $partner dich an $wer weitergeben?", style = MaterialTheme.typography.titleMedium, color = farbe)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Bildchen(wer, groesse = 38.dp)
                Text(wer, style = MaterialTheme.typography.titleMedium, color = farbe, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(kontaktsatz(lage, name, partner), style = MaterialTheme.typography.bodyMedium, color = farbe)
        when (lage) {
            Kontaktlage.FRAGE_OFFEN -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Nebenknopf("Nein") { taten.antworten(false) }
                Hauptknopf("Ja") { taten.antworten(true) }
            }
            Kontaktlage.HINZUFUEGEN -> Hauptknopf("Hinzufügen", Symbolform.KONTAKT_NEU, taten.hinzufuegen)
            Kontaktlage.SCHON_DA -> Nebenknopf("Schreiben", Symbolform.CHATS, taten.schreiben)
            else -> Unit
        }
    }
}

/** Der Satz zur [lage], wie am Handy. */
internal fun kontaktsatz(lage: Kontaktlage, name: String, partner: String): String {
    val wer = name.ifBlank { "Ohne Namen" }
    return when (lage) {
        Kontaktlage.FRAGE_OFFEN -> "Dann kann ${name.ifBlank { "diese Person" }} dir schreiben."
        Kontaktlage.FRAGE_JA -> "Du hast Ja gesagt."
        Kontaktlage.FRAGE_NEIN -> "Du hast Nein gesagt."
        Kontaktlage.FRAGE_VORBEI -> "Die Frage ist abgelaufen."
        Kontaktlage.GEFRAGT -> "$wer wurde gefragt …"
        Kontaktlage.GETEILT -> "$wer ist einverstanden. Die Karte ist unterwegs."
        Kontaktlage.ABGELEHNT -> "$wer möchte lieber nicht weitergegeben werden."
        Kontaktlage.KEINE_ANTWORT -> "$wer hat nicht geantwortet. Vielleicht ist Rohrpost dort noch nicht aktuell."
        Kontaktlage.NICHT_GEFRAGT -> "Die Frage an $wer ging nicht hinaus. Teile den Kontakt bitte noch einmal."
        Kontaktlage.HINZUFUEGEN -> "Von $partner geteilt, $wer ist einverstanden."
        Kontaktlage.SCHON_DA -> "Ist schon in deiner Liste."
        Kontaktlage.NICHT_MOEGLICH -> "Lässt sich hier nicht hinzufügen."
    }
}
