package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R

/**
 * Die Emoji-Auswahl am Schreibfeld (Paket „Emoji-Auswahl“): liegt an Stelle der Tastatur unter dem Schreibfeld, oben
 * eine Reihe Reiter (zuletzt benutzte, dann die Gruppen aus [Emojis], ganz rechts Löschen), darunter die Emojis der
 * gewählten Gruppe zum Antippen. Ein Tipp setzt das Emoji an der Schreibmarke ein, gesendet wird erst mit „Senden“.
 * [zuletzt] sind die zuletzt benutzten, die neuesten zuerst. Ohne sie beginnt die Auswahl bei den Gesichtern.
 */
@Composable
fun EmojiAuswahl(
    zuletzt: List<String>,
    waehlen: (String) -> Unit,
    loeschen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val f = LocalFarben.current
    // Reiter 0 sind die zuletzt benutzten, danach die Gruppen. Ohne zuletzt benutzte fehlt der Reiter nicht, er ist leer.
    var reiter by remember { mutableIntStateOf(if (zuletzt.isEmpty()) 1 else 0) }
    val emojis = if (reiter == 0) zuletzt else Emojis.GRUPPEN[reiter - 1].emojis
    val raster = rememberLazyGridState()
    LaunchedEffect(reiter) { raster.scrollToItem(0) }
    Column(modifier.fillMaxWidth().height(300.dp).background(f.karte)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val zuletztName = stringResource(R.string.emoji_zuletzt)
            Reiter(reiter == 0, zuletztName, Modifier.weight(1f), { reiter = 0 }) {
                Zeichen(Symbolform.UHR, if (reiter == 0) VERLAUF else f.leise, 22.dp)
            }
            Emojis.GRUPPEN.forEachIndexed { i, g ->
                Reiter(reiter == i + 1, g.name, Modifier.weight(1f), { reiter = i + 1 }) {
                    Text(g.emojis.first(), fontSize = 22.sp, textAlign = TextAlign.Center)
                }
            }
            val loeschenName = stringResource(R.string.emoji_loeschen)
            Reiter(null, loeschenName, Modifier.weight(1f), loeschen) {
                Zeichen(Symbolform.ZURUECK_LOESCHEN, f.tinte, 24.dp)
            }
        }
        HorizontalDivider(color = f.linie)
        if (emojis.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.emoji_zuletzt_leer),
                    color = f.leise,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(48.dp),
                state = raster,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(emojis, key = { it }) { e ->
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(Rundung.klein)).clickable(role = Role.Button) { waehlen(e) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(e, fontSize = 30.sp, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** Ein Reiter der Auswahl. [gewaehlt] `null` ist ein Knopf in derselben Reihe (Löschen), kein Reiter. */
@Composable
private fun Reiter(gewaehlt: Boolean?, name: String, modifier: Modifier, antippen: () -> Unit, inhalt: @Composable () -> Unit) {
    val f = LocalFarben.current
    Column(
        modifier
            .clip(RoundedCornerShape(Rundung.klein))
            .clickable(role = if (gewaehlt == null) Role.Button else Role.Tab, onClick = antippen)
            .semantics(mergeDescendants = true) {
                contentDescription = name
                if (gewaehlt != null) selected = gewaehlt
            }
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) { inhalt() }
        Box(
            Modifier.padding(top = 6.dp).fillMaxWidth(0.7f).height(3.dp).clip(RoundedCornerShape(2.dp))
                .background(if (gewaehlt == true) f.blau else androidx.compose.ui.graphics.Color.Transparent),
        )
    }
}
