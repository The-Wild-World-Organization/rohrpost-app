package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Beobachter
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Loeschauftrag
import de.m3n5ch.rohrpost.kern.Verbindung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Wartet, bis das Handy diesen PC abgemeldet und das Löschen angeordnet hat. Fragt nur, wenn der Server den PC nicht
 * mehr kennt, und kehrt nur bei [Loeschauftrag.JA] zurück. Ohne Auftrag bleibt alles liegen und der Hinweis in den Chats
 * stehen, nach dem nächsten Start fragt er wieder. [wecker] meldet Änderungen der Verbindung.
 */
internal suspend fun loeschauftragAbwarten(
    wecker: Channel<Unit>,
    verbindung: () -> Verbindung,
    fragen: suspend () -> Loeschauftrag,
    pauseMs: Long = 5_000,
    pauseMaxMs: Long = 300_000,
) {
    var pause = pauseMs
    var keiner = false
    for (weck in wecker) {
        while (!keiner && verbindung() == Verbindung.ABGEMELDET) {
            when (fragen()) {
                Loeschauftrag.JA -> return
                Loeschauftrag.NEIN -> keiner = true
                Loeschauftrag.SPAETER -> {
                    delay(pause)
                    pause = minOf(pause * 2, pauseMaxMs)
                }
            }
        }
    }
}

/** Wie [loeschauftragAbwarten], über dem echten Briefträger. Ein vor dem Löschen beendetes Rohrpost macht gleich weiter. */
internal suspend fun loeschauftragAbwarten(b: Brieftraeger) {
    if (withContext(Dispatchers.IO) { b.loeschauftragLiegtVor }) return
    val wecker = Channel<Unit>(Channel.CONFLATED)
    val beobachter = Beobachter { wecker.trySend(Unit) }
    b.beobachten(beobachter)
    try {
        wecker.trySend(Unit)
        loeschauftragAbwarten(wecker, { b.verbindung }, { withContext(Dispatchers.IO) { b.loeschauftragHolen() } })
    } finally {
        b.nichtMehrBeobachten(beobachter)
    }
}
