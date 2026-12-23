package de.m3n5ch.rohrpost.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R

/**
 * Wie groß Rohrpost alles zeichnet (Wunsch des Eigentümers vom 07.12.2026): Schrift, Abstände, Knöpfe und
 * Schreibfeld gemeinsam, damit nichts aus dem Verhältnis gerät. Die Schriftgröße von Android gilt zusätzlich.
 * Gemerkt wird nur die Zahl in der Ablage (`app/groesse`), je Handy, nicht in der Sicherung.
 */
enum class Groesse(val prozent: Int, @StringRes val bezeichnung: Int) {
    KLEIN(80, R.string.groesse_klein),
    MITTEL(90, R.string.groesse_mittel),
    GROSS(100, R.string.groesse_gross),
    SEHR_GROSS(115, R.string.groesse_sehr_gross),
    ;

    companion object {
        val STANDARD = MITTEL

        /** Unbekanntes oder Fehlendes gilt als [STANDARD]. */
        fun aus(wert: ByteArray?): Groesse =
            if (wert == null || wert.size != 1) STANDARD else entries.firstOrNull { it.prozent == wert[0].toInt() } ?: STANDARD
    }

    fun alsBytes(): ByteArray = byteArrayOf(prozent.toByte())
}

/**
 * Zeichnet [inhalt] in [groesse]: Die Dichte wächst mit dem Faktor, so wachsen dp und sp gleich. Aus sp wird dp
 * weiter über die Dichte von Android, damit ihre Schriftgröße (ab Android 14 nicht linear) gilt wie bisher.
 * Material-Knöpfe behalten ihre Mindestgröße zum Antippen (48 dp echt).
 */
@Composable
fun MitGroesse(groesse: Groesse, inhalt: @Composable () -> Unit) {
    val basis = LocalDensity.current
    val skaliert = remember(basis, groesse) { SkalierteDichte(basis, groesse.prozent / 100f) }
    CompositionLocalProvider(
        LocalDensity provides skaliert,
        LocalGroesse provides skaliert,
        LocalMinimumInteractiveComponentSize provides (MINDESTGROESSE / skaliert.faktor),
        content = inhalt,
    )
}

/**
 * Für Inhalte eines eigenen Fensters (etwa das Menü): Dort setzt Compose die Dichte von Android neu. Nur dann
 * skaliert es noch einmal, sonst stünde der Faktor doppelt darin.
 */
@Composable
fun ImFensterMitGroesse(inhalt: @Composable () -> Unit) {
    val s = LocalGroesse.current
    val d = LocalDensity.current
    if (s == null || d.density == s.density) {
        inhalt()
    } else {
        val skaliert = remember(d, s) { SkalierteDichte(d, s.faktor) }
        CompositionLocalProvider(
            LocalDensity provides skaliert,
            LocalMinimumInteractiveComponentSize provides (MINDESTGROESSE / skaliert.faktor),
            content = inhalt,
        )
    }
}

private val MINDESTGROESSE = 48.dp

private val LocalGroesse = staticCompositionLocalOf<SkalierteDichte?> { null }

/** Dichte mal [faktor], sp und dp rechnet [basis] um, damit der FontScaleConverter von Android bleibt. */
private class SkalierteDichte(private val basis: Density, val faktor: Float) : Density {
    override val density: Float = basis.density * faktor
    override val fontScale: Float get() = basis.fontScale
    override fun TextUnit.toDp(): Dp = with(basis) { this@toDp.toDp() }
    override fun Dp.toSp(): TextUnit = with(basis) { this@toSp.toSp() }
}

/** Seite „Schriftgröße“ aus dem Menü: oben ein kleiner Chat als Muster, darunter die vier Stufen. */
@Composable
fun GroesseAnsicht(groesse: Groesse, waehlen: (Groesse) -> Unit, zurueck: () -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.groesse_titel), zurueck = zurueck)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.gross)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Musterblase(stringResource(R.string.groesse_muster_fremd), eigen = false)
                Musterblase(stringResource(R.string.groesse_muster_eigen), eigen = true)
            }
            Text(stringResource(R.string.groesse_erklaerung), style = MaterialTheme.typography.bodyMedium, color = f.leise)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (g in Groesse.entries) {
                    val gewaehlt = g == groesse
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(Rundung.mittel))
                            .background(if (gewaehlt) f.bernsteinHell else f.karte)
                            .border(if (gewaehlt) 2.dp else 1.dp, if (gewaehlt) f.bernstein else f.linie, RoundedCornerShape(Rundung.mittel))
                            .selectable(selected = gewaehlt, role = Role.RadioButton) { waehlen(g) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            Modifier.size(24.dp).clip(CircleShape).border(2.dp, if (gewaehlt) f.bernstein else f.leise, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (gewaehlt) Box(Modifier.size(12.dp).clip(CircleShape).background(f.bernstein))
                        }
                        Text(
                            stringResource(g.bezeichnung),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (gewaehlt) f.aufBernsteinHell else f.tinte,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Musterblase(text: String, eigen: Boolean) {
    val f = LocalFarben.current
    val form = if (eigen) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
    Box(Modifier.fillMaxWidth(), contentAlignment = if (eigen) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (eigen) f.aufBernsteinHell else f.tinte,
            modifier = Modifier.fillMaxWidth(0.8f).clip(form)
                .background(if (eigen) f.bernsteinHell else f.grund)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}
