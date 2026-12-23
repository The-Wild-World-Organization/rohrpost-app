package de.m3n5ch.rohrpost.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import de.m3n5ch.rohrpost.RohrpostAnwendung

/**
 * Empfängt Google-Push (seit M5c). Ein Push ist eine reine Datennachricht des eigenen Servers: kurze Nachrichten
 * als Chiffretext samt Absenderkennung, sonst nur die Kennung (docs/SERVER.md). Entschlüsselt wird hier auf dem
 * Gerät, die Benachrichtigung zeigt danach der [Melder]. Android gibt dafür etwa 20 Sekunden.
 * Nicht für Direct Boot: Die Ablage liegt im verschlüsselten Speicher des Nutzers, Push kommt nach dem Entsperren.
 */
class PushDienst : FirebaseMessagingService() {
    private val zentrale get() = (application as RohrpostAnwendung).zentrale

    override fun onMessageReceived(nachricht: RemoteMessage) {
        zentrale.pushEmpfangen(nachricht.data, ereignis(nachricht.originalPriority, nachricht.priority))
    }

    /**
     * FCM stellt von Registrierungstokens auf die Firebase Installation ID (FID) um (firebase-messaging 26). Die
     * FID kommt hier bei jedem Abgleich beim Start und nach jeder Änderung und geht nur an den eigenen Server.
     */
    override fun onRegistered(installationId: String) {
        zentrale.vermerken(Zustellereignis.KENNUNG_ERHALTEN)
        zentrale.tokenMelden(installationId)
    }

    /**
     * Rückweg, falls firebase-messaging doch ein altes Registrierungstoken liefert (ohne FID-Modus im Manifest
     * passierte genau das, onRegistered kam nie). Der Server erkennt es am Doppelpunkt und schickt es als `token`.
     */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        zentrale.vermerken(Zustellereignis.KENNUNG_ERHALTEN)
        zentrale.tokenMelden(token)
    }

    /** Google hat Pushs verworfen (zu viele offen oder zu alt): einfach alles abholen. */
    override fun onDeletedMessages() {
        zentrale.pushsVerworfen()
    }

    companion object {
        /** Wie der Push ankam. Hoch geschickt und normal angekommen heißt: Android hat Rohrpost abgestuft. */
        internal fun ereignis(geschickt: Int, angekommen: Int): Zustellereignis = when {
            angekommen == RemoteMessage.PRIORITY_HIGH -> Zustellereignis.PUSH_HOCH
            geschickt == RemoteMessage.PRIORITY_HIGH -> Zustellereignis.PUSH_ABGESTUFT
            else -> Zustellereignis.PUSH_NORMAL
        }
    }
}
