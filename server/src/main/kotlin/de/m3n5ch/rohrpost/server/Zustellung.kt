package de.m3n5ch.rohrpost.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** Was in einem Push steht. Mit Inhalt samt Absenderkennung: Entscheidung des Eigentümers vom 06.12.2026 (AGENTS.md, Regel 6). */
enum class Pushinhalt {
    /** Kurze Nachrichten ganz im Push: Kennung, Absender (nicht bei versiegelten), Art, Chiffretext, Eingang. */
    MIT_INHALT,

    /** Nur die Kennung der Nachricht, die App holt sie selbst ab. */
    NUR_WECKRUF,
}

/**
 * Bringt neue Nachrichten zum Gerät, so schnell es geht: Ist das Gerät über den Websocket verbunden, bekommt es
 * die Nachricht dort sofort. Sonst weckt es ein Push über FCM (hohe Priorität, wenn der Absender es dringend nennt). Kommt über den Websocket nach
 * [QUITTUNG_MS] keine Quittung (etwa eine halb tote Mobilfunkverbindung), geht trotzdem ein Push hinaus. Die
 * App erkennt doppelte Nachrichten an der Kennung.
 */
class Zustellung(
    private val speicher: Speicher,
    private val pusher: Pusher,
    private val bereich: CoroutineScope,
    private val inhalt: Pushinhalt = Pushinhalt.MIT_INHALT,
    private val quittungMs: Long = QUITTUNG_MS,
    private val fehler: () -> Unit = {},
) {
    /** Eine offene Verbindung eines Geräts. [signal] weckt die Schleife, die das Postfach sendet. */
    class Verbindung(val signal: Channel<Unit> = Channel(Channel.CONFLATED), val schliessen: suspend () -> Unit)

    private val verbindungen = ConcurrentHashMap<Absender, Verbindung>()

    fun verbunden(geraet: Absender): Boolean = verbindungen.containsKey(geraet)

    /** Ein Gerät hat höchstens eine Verbindung, eine neue ersetzt die alte. */
    suspend fun anmelden(geraet: Absender, verbindung: Verbindung) {
        verbindungen.put(geraet, verbindung)?.schliessen?.invoke()
        verbindung.signal.trySend(Unit)
    }

    fun abmelden(geraet: Absender, verbindung: Verbindung) {
        verbindungen.remove(geraet, verbindung)
    }

    /** Das Gerät wurde entfernt: Verbindung schließen. */
    suspend fun entfernt(geraet: Absender) {
        verbindungen.remove(geraet)?.schliessen?.invoke()
    }

    /** Neue Nachricht im Postfach von [ziel]. [dringend] sagt der Absender (siehe [Fcm.nachricht]). */
    fun neu(ziel: Absender, nachricht: Postfachnachricht, dringend: Boolean = true) {
        val verbindung = verbindungen[ziel]
        if (verbindung != null) {
            verbindung.signal.trySend(Unit)
            bereich.launch {
                delay(quittungMs)
                val offen = withContext(Dispatchers.IO) { speicher.offen(ziel.konto, ziel.geraet, nachricht.kennung) }
                if (offen) {
                    Protokoll.info("Keine Quittung über den Websocket, Push")
                    push(ziel, nachricht, dringend)
                }
            }
        } else {
            bereich.launch { push(ziel, nachricht, dringend) }
        }
    }

    /**
     * Weckt alle Geräte des Eigentümers wegen einer neuen Anfrage zum Mitmachen (Paket „Mitmachen“). Der Push
     * trägt nur `m`, keinen Inhalt. Ältere Apps holen darauf nur ihr Postfach ab.
     */
    fun anfrageMelden() {
        bereich.launch { wecken(withContext(Dispatchers.IO) { speicher.eigentuemerPush() }, "m", dringend = true, "Push zur Anfrage nicht zugestellt") }
    }

    /**
     * Weckt alle Geräte, weil ein Postfach verloren ging ([Speicher.wechsel]). Der Push trägt nur `w`, ohne Kennung einer
     * Nachricht holt jede Fassung der App darauf ihr Postfach ab und sieht den neuen Wert.
     */
    fun alleWecken() {
        bereich.launch { wecken(withContext(Dispatchers.IO) { speicher.allePush() }, "w", dringend = false, "Push zum Nachsenden nicht zugestellt") }
    }

    private suspend fun wecken(ziele: List<Pair<Absender, String>>, marke: String, dringend: Boolean, gescheitert: String) {
        for ((ziel, token) in ziele) {
            when (withContext(Dispatchers.IO) { pusher.senden(token, mapOf(marke to "1"), dringend) }) {
                Pushergebnis.GESENDET -> Unit
                Pushergebnis.TOKEN_UNGUELTIG -> withContext(Dispatchers.IO) { speicher.pushVerwerfen(ziel.konto, ziel.geraet, token) }
                Pushergebnis.FEHLER -> if (pusher !== KeinPush) Protokoll.fehler(gescheitert)
            }
        }
    }

    private suspend fun push(ziel: Absender, nachricht: Postfachnachricht, dringend: Boolean) {
        val token = withContext(Dispatchers.IO) { speicher.push(ziel.konto, ziel.geraet) } ?: run {
            // Ohne Push-Kennung wartet die Nachricht, bis das Gerät abholt (App offen oder Websocket).
            if (pusher !== KeinPush) Protokoll.info("Kein Push: Gerät hat keine Push-Kennung")
            return
        }
        val ergebnis = withContext(Dispatchers.IO) { pusher.senden(token, pushdaten(nachricht, inhalt), dringend) }
        when (ergebnis) {
            Pushergebnis.GESENDET -> Unit
            Pushergebnis.TOKEN_UNGUELTIG -> {
                withContext(Dispatchers.IO) { speicher.pushVerwerfen(ziel.konto, ziel.geraet, token) }
                Protokoll.fehler("Push-Kennung von FCM abgelehnt und vergessen, Gerät meldet sie beim nächsten Start neu")
            }
            Pushergebnis.FEHLER -> if (pusher !== KeinPush) {
                fehler()
                Protokoll.fehler("Push nicht zugestellt")
            }
        }
    }

    companion object {
        const val QUITTUNG_MS = 10_000L

        /** FCM nimmt höchstens 4096 Bytes Daten an. Größere Nachrichten kommen nur als Weckruf. */
        const val PUSH_HOECHSTENS = 3000

        internal fun pushdaten(n: Postfachnachricht, inhalt: Pushinhalt): Map<String, String> {
            val daten = Base64.getEncoder().encodeToString(n.daten)
            if (inhalt == Pushinhalt.NUR_WECKRUF || daten.length > PUSH_HOECHSTENS) return mapOf("k" to n.kennung.toString())
            // Versiegelte Nachrichten (Sealed Sender) tragen keinen Absender, der Server kennt ihn nicht.
            return buildMap {
                put("k", n.kennung.toString())
                if (n.absender != null && n.absenderGeraet != null) {
                    put("a", n.absender)
                    put("g", n.absenderGeraet.toString())
                }
                put("t", n.art.toString())
                put("d", daten)
                put("z", n.eingang.toString())
            }
        }
    }
}
