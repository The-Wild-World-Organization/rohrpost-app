package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.Anfragezeile
import de.m3n5ch.rohrpost.Rueckholzeile
import de.m3n5ch.rohrpost.kern.Anfrageeintrag
import de.m3n5ch.rohrpost.kern.Anfragestand
import de.m3n5ch.rohrpost.kern.Feedeintrag
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.Kontoloeschung
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.Zentrale
import de.m3n5ch.rohrpost.Stummdauer
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.datei.Datei
import de.m3n5ch.rohrpost.Zustellzeiten
import de.m3n5ch.rohrpost.push.Zustelleintrag
import de.m3n5ch.rohrpost.push.Zustellereignis
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.remember
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.delay
import androidx.compose.runtime.saveable.rememberSaveable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import de.m3n5ch.rohrpost.kern.Verbindung

/**
 * Kurze Liste mit großen Bildchen (Klickentwurf „Später“). Mit nur einem Gespräch startet die App im Chat, dessen
 * Pfeil und die Zurück-Taste führen hierher. Seit M8c mit Gruppen (goldene Vierecke) und unten zwei großen Knöpfen:
 * Kontakt hinzufügen und Gruppe anlegen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListeAnsicht(
    gespraeche: List<Gespraechszeile>,
    verbindung: Verbindung,
    handynetz: Boolean = true,
    einstellungen: () -> Unit,
    /** Seit dem Paket „Stummschalten“: Lang drücken auf einen Chat, `null` hebt die Stummschaltung auf. */
    stummSchalten: ((konto: String, dauer: Stummdauer?) -> Unit)? = null,
    kontaktHinzufuegen: () -> Unit = {},
    gruppeAnlegen: (() -> Unit)? = null,
    /** Seit dem Paket „Untere Leiste“: „Jemanden einladen“ im Neu-Blatt, nur auf dem Handy, das einladen darf. */
    einladen: (() -> Unit)? = null,
    /** Seit dem Paket „Kontaktübersicht“: der Reiter „Personen“, sonst „Chats“. */
    personen: List<Personenzeile> = emptyList(),
    reiter: Reiterwahl = Reiterwahl.CHATS,
    reiterWaehlen: (Reiterwahl) -> Unit = {},
    personOeffnen: (String) -> Unit = {},
    /** Paket „Mitmachen“: offene Anfragen, nur auf dem Handy, das einladen darf. */
    anfragen: List<Anfragezeile> = emptyList(),
    freigeben: (Long) -> Unit = {},
    ablehnen: (Long) -> Unit = {},
    /** Neue Handys, die auf die Freigabe warten (Konto zurückholen per Link), und was „Zahl zeigen“ tut. */
    rueckholungen: List<Rueckholzeile> = emptyList(),
    rueckholungZeigen: (Long) -> Unit = {},
    /** Seit dem Paket „Anfragen-Übersicht“: dritter Reiter „Anfragen“, nur auf dem Handy, das einladen darf. */
    anfragenReiter: Boolean = false,
    anfrageverlauf: List<Anfrageeintrag> = emptyList(),
    /** Seit 0.47: Mitmach-Wort im Reiter „Anfragen“. */
    mitmachWort: String? = null,
    mitmachWortSetzen: (suspend (String) -> Boolean)? = null,
    /** Seit dem Paket „Neuigkeiten“: vierter Reiter, nur wenn der Nutzer ihn in „Über Rohrpost“ eingeschaltet hat. */
    neuigkeitenReiter: Boolean = false,
    neuigkeiten: List<Feedeintrag> = emptyList(),
    neuigkeitenProjekte: List<String> = emptyList(),
    neuigkeitenAus: Set<String> = emptySet(),
    neuigkeitenGelesen: Long = 0,
    neuigkeitenLaedt: Boolean = false,
    neuigkeitenFehler: Boolean = false,
    neuigkeitenNochmal: () -> Unit = {},
    neuigkeitenGesehen: () -> Unit = {},
    /** Seit dem Paket „Suche in Chats“: Treffer in allen Chats (ab zwei Zeichen), `null` ohne Suche. */
    suchen: (suspend (String) -> List<Suchtreffer>)? = null,
    /** Ein Tipp auf einen Treffer: Konto und Schlüssel der Nachricht. */
    trefferOeffnen: (String, String) -> Unit = { _, _ -> },
    oeffnen: (String) -> Unit,
) {
    val f = LocalFarben.current
    val gewaehlt = when {
        reiter == Reiterwahl.ANFRAGEN && !anfragenReiter -> Reiterwahl.CHATS
        reiter == Reiterwahl.NEUIGKEITEN && !neuigkeitenReiter -> Reiterwahl.CHATS
        else -> reiter
    }
    // Wer den Reiter offen hat, hat die Neuigkeiten gesehen, auch die, die gerade nachkommen.
    LaunchedEffect(gewaehlt, neuigkeiten.firstOrNull()?.nummer) {
        if (gewaehlt == Reiterwahl.NEUIGKEITEN && neuigkeiten.isNotEmpty()) neuigkeitenGesehen()
    }
    // Seit dem Paket „Suche in Chats“ (Variante A): die Lupe oben im Reiter „Chats“ macht die Kopfzeile zum Suchfeld.
    // Nur im Arbeitsspeicher, nicht im gespeicherten Zustand der Oberfläche (Eingaben bleiben draußen).
    var sucheAn by remember { mutableStateOf(false) }
    var sucheText by remember { mutableStateOf("") }
    LaunchedEffect(gewaehlt) { if (gewaehlt != Reiterwahl.CHATS) { sucheAn = false; sucheText = "" } }
    val sucht = sucheAn && gewaehlt == Reiterwahl.CHATS && suchen != null
    var treffer by remember { mutableStateOf<List<Suchtreffer>?>(null) }
    LaunchedEffect(sucht, sucheText) {
        if (!sucht) return@LaunchedEffect
        treffer = null
        if (Suche.gueltig(sucheText, Suche.MIN_ALLE)) {
            delay(300)
            treffer = suchen(sucheText)
        }
    }
    BackHandler(enabled = sucht) { sucheAn = false; sucheText = "" }
    Column(Modifier.fillMaxSize().background(f.grund)) {
        if (sucht) {
            Suchkopf(sucheText, { sucheText = it }) { sucheAn = false; sucheText = "" }
        } else Kopfzeile(
            stringResource(
                when (gewaehlt) {
                    Reiterwahl.CHATS -> R.string.reiter_chats
                    Reiterwahl.PERSONEN, Reiterwahl.ANFRAGEN -> R.string.reiter_personen
                    Reiterwahl.NEUIGKEITEN -> R.string.reiter_neuigkeiten
                },
            ),
            aktion = if (gewaehlt == Reiterwahl.CHATS && suchen != null) ({ LupeKnopf { sucheAn = true } }) else null,
            einstellungen = einstellungen,
        )
        Streifen(verbindung, handynetz)
        rueckholungen.forEach { a -> Rueckholkarte(a) { rueckholungZeigen(a.nummer) } }
        // Im Reiter „Anfragen“ stehen die offenen schon in der Liste.
        if (gewaehlt != Reiterwahl.ANFRAGEN) anfragen.forEach { Anfragekarte(it, freigeben, ablehnen) }
        val offen = (anfragen.map { it.nummer } + anfrageverlauf.filter { it.stand == Anfragestand.OFFEN }.map { it.nummer }).toSet().size
        val ungelesen = neuigkeiten.count { it.nummer > neuigkeitenGelesen && it.projekt !in neuigkeitenAus }
        if (anfragenReiter && (gewaehlt == Reiterwahl.PERSONEN || gewaehlt == Reiterwahl.ANFRAGEN)) {
            Umschalter(gewaehlt, reiterWaehlen, offen)
        }
        // Das Neu-Blatt liegt als Fenster über der Liste, der runde Knopf unten rechts öffnet es.
        var neuOffen by rememberSaveable { mutableStateOf(false) }
        var stummZeile by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(gewaehlt) { neuOffen = false }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize()) {
            if (sucht) {
                SuchTreffer(sucheText, treffer, trefferOeffnen, Modifier.weight(1f).fillMaxWidth())
            } else if (gewaehlt == Reiterwahl.NEUIGKEITEN) {
                NeuigkeitenListe(
                    neuigkeiten, neuigkeitenProjekte, neuigkeitenAus, neuigkeitenLaedt, neuigkeitenFehler, neuigkeitenNochmal,
                    Modifier.weight(1f).fillMaxWidth(),
                )
            } else if (gewaehlt == Reiterwahl.ANFRAGEN) {
                AnfragenListe(anfragen, anfrageverlauf, freigeben, ablehnen, Modifier.weight(1f).fillMaxWidth(), mitmachWort, mitmachWortSetzen)
            } else if (gewaehlt == Reiterwahl.PERSONEN) {
                PersonenListe(personen, personOeffnen, Modifier.weight(1f).fillMaxWidth(), unten = NEU_KNOPF_PLATZ)
            } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(top = 4.dp, bottom = NEU_KNOPF_PLATZ)) {
                items(gespraeche.size, key = { gespraeche[it].konto }) { i ->
                    val g = gespraeche[i]
                    val name = g.name.ifBlank { stringResource(R.string.ohne_namen) }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp).clip(RoundedCornerShape(Rundung.gross)).background(f.karte)
                            .combinedClickable(
                                role = Role.Button,
                                onLongClickLabel = if (stummSchalten != null) stringResource(R.string.stumm_liste_lang) else null,
                                onLongClick = if (stummSchalten != null) ({ stummZeile = g.konto }) else null,
                                onClick = { oeffnen(g.konto) },
                            ).padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Bildchen(name, groesse = 64.dp, gruppe = g.gruppe)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge, fontSize = 22.sp, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (g.stumm) Zeichen(Symbolform.GLOCKE_AUS, f.leise, 18.dp)
                            }
                            val vorschau = when (g.letzteArt) {
                                Blasenart.TEXT -> g.letzte.orEmpty()
                                Blasenart.FOTO -> stringResource(R.string.foto)
                                Blasenart.SPRACHE -> stringResource(R.string.sprachnachricht)
                                Blasenart.VIDEO -> stringResource(R.string.videonotiz)
                                Blasenart.ANHANG -> Datei.name(g.letzte)?.let { stringResource(R.string.datei_mit_name, it) } ?: stringResource(R.string.anhang_kurz)
                                Blasenart.UNLESBAR -> stringResource(R.string.unlesbar)
                                Blasenart.GELOESCHT -> stringResource(R.string.nachricht_geloescht)
                                Blasenart.NEUER -> stringResource(R.string.neuere_fassung_kurz)
                                Blasenart.ABSTIMMUNG -> stringResource(R.string.abstimmung_mit_frage, g.letzte.orEmpty())
                                Blasenart.KONTAKTFRAGE -> stringResource(R.string.kontaktfrage_kurz, g.letzte.orEmpty().ifBlank { stringResource(R.string.kontakt_jemand) })
                                Blasenart.KONTAKTKARTE -> stringResource(R.string.kontaktkarte_kurz, g.letzte.orEmpty().ifBlank { stringResource(R.string.ohne_namen) })
                                Blasenart.HINWEIS -> g.letzte.orEmpty()
                                Blasenart.EINLADUNG -> stringResource(R.string.einladung_kurz, g.letzte.orEmpty().ifBlank { stringResource(R.string.ohne_namen) })
                                Blasenart.ANRUF -> stringResource(if (g.letzterAnruf == Anrufausgang.VERPASST) R.string.anruf_verpasst else R.string.anruf)
                                null -> stringResource(if (g.gruppe) R.string.gruppe_noch_still else R.string.noch_keine_nachricht)
                            }
                            val von = g.letzteVon
                            Text(
                                when {
                                    g.letzteArt == Blasenart.ANRUF -> vorschau
                                    g.letzteArt != null && g.letzteEigen -> stringResource(R.string.du, vorschau)
                                    g.letzteArt != null && von != null -> stringResource(R.string.von_jemandem, von.ifBlank { stringResource(R.string.ohne_namen) }, vorschau)
                                    else -> vorschau
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = f.leise,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (g.ungelesen > 0) {
                            Box(Modifier.clip(RoundedCornerShape(Rundung.mittel)).background(if (g.stumm) f.leise else f.blau).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                Text(stringResource(R.string.neu_zahl, g.ungelesen), color = f.aufBlau, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
            }
            if (!sucht && (gewaehlt == Reiterwahl.CHATS || gewaehlt == Reiterwahl.PERSONEN)) {
                NeuKnopf(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 16.dp)) { neuOffen = true }
            }
            val stummGespraech = gespraeche.firstOrNull { it.konto == stummZeile }
            if (stummGespraech != null && stummSchalten != null) {
                Stummblatt(stummGespraech.name, stummGespraech.stummBis, { stummZeile = null; stummSchalten(stummGespraech.konto, it) }, { stummZeile = null })
            }
            if (neuOffen) {
                Neublatt(
                    kontakt = { neuOffen = false; kontaktHinzufuegen() },
                    gruppe = gruppeAnlegen?.let { g -> { neuOffen = false; g() } },
                    einladen = einladen?.let { e -> { neuOffen = false; e() } },
                    schliessen = { neuOffen = false },
                )
            }
        }
        Leiste(gewaehlt, reiterWaehlen, if (anfragenReiter) offen else 0, if (neuigkeitenReiter) ungelesen else null)
    }
}

/** Paket „Mitmachen“: „Lisa möchte mitmachen“ mit „Freigeben“ und „Ablehnen“. */
@Composable
internal fun Anfragekarte(a: Anfragezeile, freigeben: (Long) -> Unit, ablehnen: (Long) -> Unit) {
    val f = LocalFarben.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(Rundung.mittel)).background(f.karte)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.anfrage_neu, a.name.ifBlank { stringResource(R.string.ohne_namen) }),
            style = MaterialTheme.typography.titleLarge,
            color = f.tinte,
        )
        val wann = if (a.eingang > 0) anfrageZeit(a.eingang) else ""
        val zeile = listOf(a.email, wann).filter { it.isNotBlank() }.joinToString(" · ")
        if (zeile.isNotBlank()) Text(zeile, style = MaterialTheme.typography.bodyMedium, color = f.leise)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Hauptknopf(stringResource(R.string.anfrage_freigeben), Modifier.weight(1f).fillMaxHeight()) { freigeben(a.nummer) }
            Nebenknopf(stringResource(R.string.anfrage_ablehnen), Modifier.weight(1f).fillMaxHeight()) { ablehnen(a.nummer) }
        }
    }
}

/** Welcher Reiter unter der Kopfzeile gewählt ist. */
enum class Reiterwahl { CHATS, PERSONEN, ANFRAGEN, NEUIGKEITEN }

/** Platz unter den Listen, damit der Neu-Knopf die letzte Zeile nicht verdeckt. */
internal val NEU_KNOPF_PLATZ = 92.dp

/**
 * Seit dem Paket „Untere Leiste“ (Stufe 1 der Oberfläche): Chats, Personen und, wenn eingeschaltet, Neuigkeiten unten
 * statt als Reiter oben. [offen] sind die offenen Mitmach-Anfragen (nur das Handy des Eigentümers), sie stehen als Zahl an „Personen“.
 */
@Composable
private fun Leiste(gewaehlt: Reiterwahl, waehlen: (Reiterwahl) -> Unit, offen: Int, ungelesen: Int?) {
    val f = LocalFarben.current
    val eintraege = buildList {
        add(Triple(Reiterwahl.CHATS, R.string.reiter_chats, Symbolform.CHATS))
        add(Triple(Reiterwahl.PERSONEN, R.string.reiter_personen, Symbolform.GRUPPE))
        if (ungelesen != null) add(Triple(Reiterwahl.NEUIGKEITEN, R.string.reiter_neuigkeiten, Symbolform.NEUIGKEITEN))
    }
    HorizontalDivider(color = f.linie)
    Row(Modifier.fillMaxWidth().background(f.karte).selectableGroup()) {
        for ((wahl, text, zeichen) in eintraege) {
            val an = wahl == gewaehlt || (wahl == Reiterwahl.PERSONEN && gewaehlt == Reiterwahl.ANFRAGEN)
            val zahl = when (wahl) {
                Reiterwahl.PERSONEN -> offen
                Reiterwahl.NEUIGKEITEN -> ungelesen ?: 0
                else -> 0
            }
            Column(
                Modifier.weight(1f).selectable(selected = an, role = Role.Tab) { if (!an) waehlen(wahl) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(Rundung.gross)).background(if (an) f.blauHell else f.karte)
                        .padding(horizontal = 22.dp, vertical = 4.dp),
                ) {
                    Zeichen(zeichen, if (an) f.blau else f.leise, 28.dp)
                    if (zahl > 0) {
                        Box(
                            Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(Rundung.klein)).background(f.koralle).padding(horizontal = 6.dp),
                        ) {
                            Text(zahl.toString(), color = f.aufBlau, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text(
                    stringResource(text),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (an) FontWeight.Bold else FontWeight.Medium,
                    color = if (an) f.blau else f.leise,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Auf dem Handy des Eigentümers in „Personen“: zwischen den Menschen und den Mitmach-Anfragen wechseln. */
@Composable
private fun Umschalter(gewaehlt: Reiterwahl, waehlen: (Reiterwahl) -> Unit, offen: Int) {
    val f = LocalFarben.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((wahl, text) in listOf(Reiterwahl.PERSONEN to R.string.reiter_personen, Reiterwahl.ANFRAGEN to R.string.reiter_anfragen)) {
            val an = wahl == gewaehlt
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(Rundung.klein)).background(if (an) f.blauHell else f.karte)
                    .selectable(selected = an, role = Role.Tab) { waehlen(wahl) }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(text), style = MaterialTheme.typography.labelLarge, fontWeight = if (an) FontWeight.Bold else FontWeight.Medium, color = if (an) f.blau else f.leise)
                if (wahl == Reiterwahl.ANFRAGEN && offen > 0) {
                    Box(Modifier.padding(start = 6.dp).clip(RoundedCornerShape(Rundung.klein)).background(f.koralle).padding(horizontal = 7.dp)) {
                        Text(offen.toString(), color = f.aufBlau, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/** Der runde „Neu“-Knopf unten rechts auf Chats und Personen. */
@Composable
private fun NeuKnopf(modifier: Modifier, onClick: () -> Unit) {
    val f = LocalFarben.current
    val text = stringResource(R.string.neu)
    Column(
        modifier.size(64.dp).clip(RoundedCornerShape(Rundung.gross)).background(verlauf()).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Zeichen(Symbolform.PLUS, f.aufBlau, 26.dp)
        Text(text, color = f.aufBlau, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

/** Das Blatt nach „Neu“: Kontakt, Gruppe, Einladen. Was es auf diesem Handy nicht gibt, fehlt. */
@Composable
private fun Neublatt(kontakt: () -> Unit, gruppe: (() -> Unit)?, einladen: (() -> Unit)?, schliessen: () -> Unit) = Blatt(schliessen) {
    Dateiknopf(stringResource(R.string.kontakt_kurz), Symbolform.KONTAKT_NEU, onClick = kontakt)
    if (gruppe != null) Dateiknopf(stringResource(R.string.gruppe_kurz), Symbolform.GRUPPE_NEU, onClick = gruppe)
    if (einladen != null) Dateiknopf(stringResource(R.string.einladen), Symbolform.QR_ZEIGEN, onClick = einladen)
}

/** Noch kein Gespräch: Das erste Handy lädt ein, alle anderen warten. */
@Composable
fun LeerAnsicht(
    darfEinladen: Boolean,
    verbindung: Verbindung,
    handynetz: Boolean = true,
    einstellungen: () -> Unit,
    einladen: () -> Unit,
    kontaktHinzufuegen: () -> Unit = {},
) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.app_name), einstellungen = einstellungen)
        Streifen(verbindung, handynetz)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Szene(R.drawable.bild_leere_liste)
            Text(stringResource(R.string.niemand_titel), style = MaterialTheme.typography.headlineMedium, color = f.tinte)
            Text(
                stringResource(if (darfEinladen) R.string.niemand_einladen else R.string.niemand_warten),
                style = MaterialTheme.typography.bodyLarge,
                color = f.leise,
            )
            if (darfEinladen) Hauptknopf(stringResource(R.string.einladen), zeichen = Symbolform.KONTAKT_NEU, onClick = einladen)
            // Seit M8c: Wer schon ein Konto hat, kommt auch über den Kontaktcode dazu.
            Nebenknopf(stringResource(R.string.kontakt_titel), zeichen = Symbolform.QR_ZEIGEN, onClick = kontaktHinzufuegen)
        }
    }
}

/** Eine Seite aus den Einstellungen: Info (Version, Name, Server, Hilfe, Prüfen, Logs) oder je eine für Nachrichten, Sicherung, Konto. */
@Composable
fun UeberAnsicht(
    eigenerName: String,
    server: String,
    version: String,
    verschluesselung: Boolean?,
    etwasFehlt: Boolean = false,
    pruefen: () -> Unit = {},
    hilfe: () -> Unit = {},
    zeiten: Zustellzeiten? = null,
    logs: () -> Unit = {},
    seite: Ueberseite = Ueberseite.INFO,
    sicherung: Sicherungsstand? = null,
    jetztSichern: () -> Unit = {},
    jetztPruefen: () -> Unit = {},
    codeZeigen: () -> Unit = {},
    dateiknoepfe: Dateiknoepfe = Dateiknoepfe(),
    /** Seit dem Paket „Abschrift nachträglich“: ob das Handy Sprachnachrichten abschreiben kann, `null` solange geprüft wird. */
    abschrift: Boolean? = null,
    abschriftGrund: String = "",
    abschriftLaedt: Boolean = false,
    abschriftEinrichten: () -> Unit = {},
    abschriftAbbrechen: () -> Unit = {},
    abschriftFortschritt: Pair<Long, Long>? = null,
    /** Versuch für den Eigentümer: Abschrift mit Android vergleichen, `null` blendet ihn aus. */
    probe: (() -> Unit)? = null,
    probeLaeuft: Boolean = false,
    proben: List<Zentrale.Probeabschrift> = emptyList(),
    galerie: Boolean = true,
    galerieSchalten: (Boolean) -> Unit = {},
    linkvorschau: Boolean = true,
    linkvorschauSchalten: (Boolean) -> Unit = {},
    /** Seit dem Paket „Neuigkeiten“: Schalter für den Reiter (voreingestellt aus) und die Projekte, die er zeigt. */
    neuigkeiten: Boolean = false,
    neuigkeitenSchalten: (Boolean) -> Unit = {},
    neuigkeitenProjekte: List<String> = emptyList(),
    neuigkeitenAus: Set<String> = emptySet(),
    neuigkeitenProjektSchalten: (String, Boolean) -> Unit = { _, _ -> },
    datenschutz: () -> Unit = {},
    konto: Kontostand = Kontostand(),
    kontoLoeschen: () -> Unit = {},
    zurueck: () -> Unit,
) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(seite.titel), zurueck = zurueck)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (seite) {
                Ueberseite.INFO -> {
                    if (etwasFehlt) Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.pruefen_streifen))
                    // Die Version steht oben, damit Mia sie vorlesen kann. Was neu ist, steht auf der Infoseite.
                    Text(version, style = MaterialTheme.typography.titleMedium, color = f.tinte)
                    Text(stringResource(R.string.ueber_name, eigenerName.ifBlank { stringResource(R.string.ohne_namen) }), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
                    Text(stringResource(R.string.ueber_server, server), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
                    val zeile = when (verschluesselung) {
                        null -> R.string.pruefe
                        true -> R.string.bereit
                        false -> R.string.kaputt
                    }
                    Text(stringResource(zeile), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
                    Szene(R.drawable.bild_hilfe, 72.dp)
                    Nebenknopf(stringResource(R.string.hilfe), zeichen = Symbolform.INFO, onClick = hilfe)
                    Nebenknopf(stringResource(R.string.pruefen_titel), zeichen = Symbolform.FERTIG, onClick = pruefen)
                    Nebenknopf(stringResource(R.string.logs_titel), zeichen = Symbolform.INFO, onClick = logs)
                    if (zeiten != null) Zustellzeitenblock(zeiten)
                }
                Ueberseite.NACHRICHTEN -> {
                    Abschriftblock(abschrift, abschriftGrund, abschriftLaedt, abschriftEinrichten, abschriftAbbrechen, abschriftFortschritt)
                    if (probe != null) Probeblock(probe, probeLaeuft, proben)
                    Galerieblock(galerie, galerieSchalten)
                    Linkvorschaublock(linkvorschau, linkvorschauSchalten)
                    Neuigkeitenblock(neuigkeiten, neuigkeitenSchalten, neuigkeitenProjekte, neuigkeitenAus, neuigkeitenProjektSchalten)
                }
                Ueberseite.SICHERUNG ->
                    if (sicherung != null) {
                        Sicherungsblock(sicherung, jetztSichern, jetztPruefen, codeZeigen)
                        Dateiblock(sicherung, dateiknoepfe)
                    }
                    else Text(stringResource(R.string.sicherung_stand_fehlt), style = MaterialTheme.typography.bodyLarge, color = f.leise)
                Ueberseite.KONTO -> Kontoblock(datenschutz, konto, kontoLoeschen)
            }
        }
    }
}

/** Stufe 1 (Teil 3): die Seiten, die früher die drei Reiter von „Über Rohrpost“ waren. Jede öffnet aus den Einstellungen. */
enum class Ueberseite(val titel: Int) {
    INFO(R.string.ueber), NACHRICHTEN(R.string.einstellungen_nachrichten), SICHERUNG(R.string.einstellungen_sicherung), KONTO(R.string.einstellungen_mein_konto)
}

/** Was „Über Rohrpost“ zum Konto löschen braucht (Paket „Store-reif“). */
data class Kontostand(
    val darfEinladen: Boolean = false,
    val loeschtGerade: Boolean = false,
    val fehler: Kontoloeschung? = null,
)

/**
 * Paket „Store-reif“: Datenschutzerklärung (im Browser, vom eigenen Server) und „Konto löschen“ mit Nachfrage. Das
 * Konto, das einlädt, lässt sich hier nicht löschen, ohne es käme niemand mehr dazu.
 */
@Composable
private fun Kontoblock(datenschutz: () -> Unit, konto: Kontostand, loeschen: () -> Unit) {
    val f = LocalFarben.current
    var fragen by remember { mutableStateOf(false) }
    Text(stringResource(R.string.konto_titel), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Nebenknopf(stringResource(R.string.datenschutz), zeichen = Symbolform.SCHLUESSEL, onClick = datenschutz)
    when {
        konto.darfEinladen -> Text(stringResource(R.string.konto_loeschen_eigentuemer), style = MaterialTheme.typography.bodyMedium, color = f.leise)
        konto.loeschtGerade -> Laeuft(stringResource(R.string.einen_moment))
        fragen -> {
            Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.konto_loeschen_frage))
            Hauptknopf(stringResource(R.string.konto_loeschen_ja)) { fragen = false; loeschen() }
            Nebenknopf(stringResource(R.string.doch_nicht)) { fragen = false }
        }
        else -> {
            when (konto.fehler) {
                Kontoloeschung.KEIN_NETZ -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.konto_loeschen_kein_netz))
                Kontoloeschung.EIGENTUEMER -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.konto_loeschen_eigentuemer))
                Kontoloeschung.FEHLER -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.konto_loeschen_fehler))
                Kontoloeschung.GELOESCHT, null -> Unit
            }
            Nebenknopf(stringResource(R.string.konto_loeschen), zeichen = Symbolform.VERWERFEN) { fragen = true }
        }
    }
}

/** Paket „Abschrift nachträglich“: nur eine Auskunft, ob das Handy abschreibt (Download nur auf Tipp auf „Abschrift einrichten“). */
@Composable
private fun Abschriftblock(stand: Boolean?, grund: String, laedt: Boolean, einrichten: () -> Unit, abbrechen: () -> Unit, fortschritt: Pair<Long, Long>?) {
    val f = LocalFarben.current
    Text(stringResource(R.string.abschrift_titel), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Text(
        stringResource(when (stand) { null -> R.string.abschrift_pruefe; true -> R.string.abschrift_ja; false -> R.string.abschrift_nein }),
        style = MaterialTheme.typography.bodyLarge, color = f.tinte,
    )
    if (stand != null) {
        Text(stringResource(if (stand) R.string.abschrift_ja_text else R.string.abschrift_nein_text), style = MaterialTheme.typography.bodyMedium, color = f.leise)
        if (!stand && grund.isNotEmpty()) {
            val text = when (grund) {
                "NICHT_GELADEN" -> stringResource(R.string.abschrift_grund_nicht_geladen)
                "LAEDT" -> stringResource(R.string.abschrift_grund_laedt)
                "NICHT_UNTERSTUETZT" -> stringResource(R.string.abschrift_grund_nicht_unterstuetzt)
                else -> stringResource(R.string.abschrift_grund_fehler, grund)
            }
            if (!laedt) Text(text, style = MaterialTheme.typography.bodyMedium, color = f.leise)
            if (laedt) {
                Text(stringResource(R.string.abschrift_einrichten_laeuft), style = MaterialTheme.typography.bodyMedium, color = f.tinte)
                if (fortschritt != null && fortschritt.second > 0) {
                    Text(
                        stringResource(R.string.abschrift_fortschritt, fortschritt.first / 1_000_000f, fortschritt.second / 1_000_000f),
                        style = MaterialTheme.typography.bodyMedium, color = f.tinte,
                    )
                } else {
                    Text(stringResource(R.string.abschrift_fortschritt_unbekannt), style = MaterialTheme.typography.bodyMedium, color = f.leise)
                }
                Nebenknopf(stringResource(R.string.abschrift_abbrechen), onClick = abbrechen)
            } else if (grund == "NICHT_GELADEN" || grund == "LAEDT" || grund.startsWith("FEHLER Download")) {
                Nebenknopf(stringResource(R.string.abschrift_einrichten), onClick = einrichten)
            }
        }
    }
}

/** Versuch „Abschrift erproben“: zeigt je Sprachnachricht den bisherigen Text und den von Android nebeneinander. */
@Composable
private fun Probeblock(probe: () -> Unit, laeuft: Boolean, proben: List<Zentrale.Probeabschrift>) {
    val f = LocalFarben.current
    Text(stringResource(R.string.probe_text), style = MaterialTheme.typography.bodyMedium, color = f.leise)
    if (laeuft) Text(stringResource(R.string.abschrift_laeuft), style = MaterialTheme.typography.bodyMedium, color = f.tinte)
    else Nebenknopf(stringResource(R.string.probe_knopf), onClick = probe)
    proben.forEach { p ->
        Text(stringResource(R.string.probe_nummer, p.nummer, p.tempo), style = MaterialTheme.typography.titleMedium, color = f.tinte)
        Text(stringResource(R.string.probe_bisher, p.bisher?.ifBlank { null } ?: "–"), style = MaterialTheme.typography.bodyMedium, color = f.leise)
        Text(stringResource(R.string.probe_android, p.fehler ?: p.neu?.ifBlank { null } ?: "–"), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
        p.befund?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = f.leise) }
    }
}

/**
 * Seit dem Paket „Fotos und Videos in der Galerie“: ein Schalter, ob Fotos und Videos aus Rohrpost auch in den
 * Ordnern „Rohrpost Bilder“ und „Rohrpost Videos“ liegen. Die ganze Zeile schaltet, nicht nur der kleine Schalter.
 */
@Composable
private fun Galerieblock(an: Boolean, schalten: (Boolean) -> Unit) {
    val f = LocalFarben.current
    Text(stringResource(R.string.galerie_titel), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Row(
        Modifier.fillMaxWidth().toggleable(value = an, role = Role.Switch, onValueChange = schalten),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.galerie_schalter), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
        Switch(checked = an, onCheckedChange = null)
    }
    Text(stringResource(if (an) R.string.galerie_an else R.string.galerie_aus), style = MaterialTheme.typography.bodyMedium, color = f.leise)
}

/**
 * Seit dem Paket „Link-Vorschau“: ein Schalter, ob Rohrpost beim Senden eines Links Titel und Bild der Seite holt. Die
 * ganze Zeile schaltet, nicht nur der kleine Schalter.
 */
@Composable
private fun Linkvorschaublock(an: Boolean, schalten: (Boolean) -> Unit) {
    val f = LocalFarben.current
    Text(stringResource(R.string.linkvorschau_titel), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Row(
        Modifier.fillMaxWidth().toggleable(value = an, role = Role.Switch, onValueChange = schalten),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.linkvorschau_schalter), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
        Switch(checked = an, onCheckedChange = null)
    }
    Text(stringResource(if (an) R.string.linkvorschau_an else R.string.linkvorschau_aus), style = MaterialTheme.typography.bodyMedium, color = f.leise)
}

/**
 * Paket „Neuigkeiten“: Schalter für den Reiter „Neuigkeiten“ (voreingestellt aus). Ist er an, darunter je Projekt ein
 * Häkchen, ob es im Reiter erscheint. Die Zeile schaltet ganz, nicht nur der kleine Schalter.
 */
@Composable
private fun Neuigkeitenblock(
    an: Boolean,
    schalten: (Boolean) -> Unit,
    projekte: List<String>,
    aus: Set<String>,
    projektSchalten: (String, Boolean) -> Unit,
) {
    val f = LocalFarben.current
    Text(stringResource(R.string.neuigkeiten_titel), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Row(
        Modifier.fillMaxWidth().toggleable(value = an, role = Role.Switch, onValueChange = schalten),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.neuigkeiten_schalter), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
        Switch(checked = an, onCheckedChange = null)
    }
    Text(stringResource(if (an) R.string.neuigkeiten_an else R.string.neuigkeiten_aus), style = MaterialTheme.typography.bodyMedium, color = f.leise)
    if (an && projekte.isNotEmpty()) {
        Text(stringResource(R.string.neuigkeiten_projekte), style = MaterialTheme.typography.bodyMedium, color = f.leise)
        for (p in projekte) {
            val sichtbar = p !in aus
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = sichtbar, role = Role.Checkbox, onValueChange = { projektSchalten(p, it) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(p, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
                androidx.compose.material3.Checkbox(checked = sichtbar, onCheckedChange = null)
            }
        }
    }
}

/**
 * Seit M7b: wann zuletzt gesichert wurde, „Jetzt sichern“ und der Notfallcode. Seit M7c dazu, ob Fotos und
 * Dateien mitgesichert sind, und die Probe der Wiederherstellung mit „Sicherung prüfen“.
 */
@Composable
private fun Sicherungsblock(s: Sicherungsstand, jetztSichern: () -> Unit, jetztPruefen: () -> Unit, codeZeigen: () -> Unit) {
    val f = LocalFarben.current
    Text(stringResource(R.string.sicherung_titel), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    val uhr = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY) }
    val zuletzt = s.zuletzt
    Text(
        if (zuletzt == null) stringResource(R.string.sicherung_noch_nie) else stringResource(R.string.sicherung_zuletzt, uhr.format(Date(zuletzt))),
        style = MaterialTheme.typography.bodyLarge,
        color = f.tinte,
    )
    if (zuletzt != null && s.anhaengeGesichert + s.anhaengeFehlen > 0) {
        Text(
            if (s.anhaengeFehlen == 0) {
                pluralStringResource(R.plurals.sicherung_anhaenge_alle, s.anhaengeGesichert, s.anhaengeGesichert)
            } else {
                pluralStringResource(R.plurals.sicherung_anhaenge_fehlen, s.anhaengeFehlen, s.anhaengeFehlen)
            },
            style = MaterialTheme.typography.bodyLarge,
            color = f.tinte,
        )
    }
    if (s.gescheitert) Hinweis(Hinweisart.FEHLER, stringResource(R.string.sicherung_klappte_nicht))
    if (s.laeuft) {
        Laeuft(stringResource(R.string.sicherung_laeuft))
    } else {
        Nebenknopf(stringResource(R.string.sicherung_jetzt), zeichen = Symbolform.SICHERUNG, onClick = jetztSichern)
    }
    val probe = s.probe
    if (probe != null) {
        val zeit = uhr.format(Date(probe.zeit))
        when (probe.ausgang) {
            Probeausgang.OK -> Text(stringResource(R.string.probe_ok, zeit), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
            Probeausgang.KEINE_SICHERUNG -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.probe_keine, zeit))
            Probeausgang.UNLESBAR -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.probe_unlesbar, zeit))
            Probeausgang.ANHANG_KAPUTT -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.probe_anhang, zeit))
        }
    }
    if (s.pruefenGescheitert) Hinweis(Hinweisart.FEHLER, stringResource(R.string.probe_klappte_nicht))
    if (s.prueft) {
        Laeuft(stringResource(R.string.probe_laeuft))
    } else if (zuletzt != null) {
        Nebenknopf(stringResource(R.string.probe_jetzt), zeichen = Symbolform.FERTIG, onClick = jetztPruefen)
    }
    Nebenknopf(stringResource(R.string.sicherung_code_zeigen), zeichen = Symbolform.SCHLUESSEL, onClick = codeZeigen)
}

/** Zustellzeiten der letzten Tage zum Vergleich mit Signal (M0), nur Zahlen und Uhrzeiten. */
@Composable
private fun Zustellzeitenblock(z: Zustellzeiten) {
    val f = LocalFarben.current
    Text(stringResource(R.string.zustellung_titel, Zustellzeiten.TAGE), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    if (z.anzahl == 0) {
        Text(stringResource(R.string.zustellung_leer), style = MaterialTheme.typography.bodyLarge, color = f.leise)
        return
    }
    Text(
        stringResource(
            R.string.zustellung_werte,
            z.anzahl,
            dauer(z.median ?: 0),
            dauer(z.p95 ?: 0),
            dauer(z.laengste ?: 0),
            z.ueberMinute,
        ),
        style = MaterialTheme.typography.bodyLarge,
        color = f.tinte,
    )
    val uhr = remember { SimpleDateFormat("EE HH:mm:ss", Locale.GERMANY) }
    z.letzte.forEach { a ->
        Text("${uhr.format(Date(a.eingang))}  ·  ${dauer(a.dauer)}", style = MaterialTheme.typography.bodyMedium, color = f.leise)
    }
}

/** Dauer in Worten, grob: unter 1 s, Sekunden, Minuten, Stunden. */
internal fun dauer(ms: Long): String = when {
    ms < 1_000 -> "< 1 s"
    ms < 60_000 -> "${ms / 1_000} s"
    ms < 3_600_000 -> "${ms / 60_000} min"
    else -> "${ms / 3_600_000} h"
}
