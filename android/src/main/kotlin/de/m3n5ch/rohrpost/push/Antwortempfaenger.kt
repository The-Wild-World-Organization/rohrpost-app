package de.m3n5ch.rohrpost.push

import androidx.core.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import de.m3n5ch.rohrpost.RohrpostAnwendung
import java.util.UUID

/**
 * „Antworten“ und „Gelesen“ an einer Benachrichtigung (Paket „Android Auto“): Android Auto liest vor, nimmt die
 * Antwort per Sprache auf und ruft dann diesen Empfänger, ebenso die Knöpfe in der Leiste des Handys. Nicht
 * exportiert, erreichbar nur über die PendingIntents des [Melder]. Gespräch und neueste gezeigte Nachricht stehen in
 * der Adresse des Intents, nicht in Extras: Wer die Antwort einträgt, darf nur die Extras ergänzen, nicht die Adresse.
 * Als gelesen gilt das Gespräch nur, wenn seitdem nichts Neues kam, was das Auto noch nicht vorgelesen hat.
 * Kein Fenster, kein Dienst im Vordergrund (Android Auto sperrt Apps, die dabei ein Fenster öffnen).
 */
class Antwortempfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val (konto, bis) = ziel(intent.data) ?: return
        val zentrale = (context.applicationContext as RohrpostAnwendung).zentrale
        val ende = goAsync()
        when (intent.action) {
            AKTION_ANTWORTEN -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(EINGABE)?.toString()
                zentrale.antworten(konto, bis, text.orEmpty()) { ende.finish() }
            }
            AKTION_GELESEN -> zentrale.gelesenMelden(konto, bis) { ende.finish() }
            else -> ende.finish()
        }
    }

    companion object {
        const val AKTION_ANTWORTEN = "de.m3n5ch.rohrpost.ANTWORTEN"
        const val AKTION_GELESEN = "de.m3n5ch.rohrpost.GELESEN"
        const val EINGABE = "antwort"
        private const val SCHEMA = "rohrpost-melder"

        fun adresse(konto: String, bis: String): Uri =
            Uri.Builder().scheme(SCHEMA).authority("gespraech").appendPath(konto).appendPath(bis).build()

        /** Gespräch und Schlüssel der neuesten gezeigten Nachricht. Nur die Form, ob es sie gibt, prüft die Zentrale. */
        fun ziel(adresse: Uri?): Pair<String, String>? {
            if (adresse?.scheme != SCHEMA || adresse.authority != "gespraech") return null
            val teile = adresse.pathSegments
            if (teile.size != 2) return null
            val (konto, bis) = teile
            if (konto.length != 36 || runCatching { UUID.fromString(konto) }.isFailure) return null
            return (konto to bis).takeIf { bis.length in 1..64 }
        }
    }
}
