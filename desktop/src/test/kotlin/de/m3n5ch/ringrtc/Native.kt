package de.m3n5ch.ringrtc

/**
 * Ersatz für `de.m3n5ch.ringrtc.Native` aus `ringrtc-jvm` (dort Java mit nativen Aufrufen): gleiche Namen und
 * Parameter, nur zum Prüfen der Reflexions-Anbindung in `ReflektierterKernTest`. Zeichnet die Aufrufe auf.
 */
@Suppress("UNUSED_PARAMETER", "unused")
object Native {
    @JvmField val aufrufe = ArrayList<String>()
    @JvmField val zeilen = ArrayDeque<String>()

    @JvmStatic fun load(pfad: String) { aufrufe += "load" }
    @JvmStatic fun create(): Long { aufrufe += "create"; return 42L }
    @JvmStatic fun destroy(h: Long) { aufrufe += "destroy $h" }
    @JvmStatic fun pollEvent(h: Long): String? = zeilen.removeFirstOrNull()
    @JvmStatic fun createOutgoingCall(h: Long, peer: String, video: Boolean, localDevice: Int): Long { aufrufe += "createOutgoingCall $peer $video $localDevice"; return 7L }
    @JvmStatic fun proceed(h: Long, callId: Long, hideIp: Boolean, servers: Array<String>, dataMode: Int) { aufrufe += "proceed $callId $hideIp ${servers.size} $dataMode" }
    @JvmStatic fun accept(h: Long, callId: Long) { aufrufe += "accept $callId" }
    @JvmStatic fun ignore(h: Long, callId: Long) { aufrufe += "ignore $callId" }
    @JvmStatic fun hangup(h: Long) { aufrufe += "hangup" }
    @JvmStatic fun messageSent(h: Long, callId: Long) { aufrufe += "messageSent $callId" }
    @JvmStatic fun messageSendFailed(h: Long, callId: Long) { aufrufe += "messageSendFailed $callId" }
    @JvmStatic fun receivedOffer(h: Long, peer: String, senderDevice: Int, receiverDevice: Int, ageSec: Long, callId: Long, offerType: Int, opaque: ByteArray, senderKey: ByteArray, receiverKey: ByteArray) {
        aufrufe += "receivedOffer $peer $senderDevice $receiverDevice $ageSec $callId $offerType ${opaque.size}"
    }
    @JvmStatic fun receivedAnswer(h: Long, peer: String, senderDevice: Int, callId: Long, opaque: ByteArray, senderKey: ByteArray, receiverKey: ByteArray) { aufrufe += "receivedAnswer $callId" }
    @JvmStatic fun receivedIce(h: Long, peer: String, senderDevice: Int, callId: Long, candidates: Array<ByteArray>) { aufrufe += "receivedIce ${candidates.size}" }
    @JvmStatic fun receivedHangup(h: Long, peer: String, senderDevice: Int, callId: Long, hangupType: Int, hangupDevice: Int) { aufrufe += "receivedHangup $hangupType $hangupDevice" }
    @JvmStatic fun receivedBusy(h: Long, peer: String, senderDevice: Int, callId: Long) { aufrufe += "receivedBusy" }
    @JvmStatic fun setOutgoingAudioEnabled(h: Long, on: Boolean) { aufrufe += "audio $on" }
    @JvmStatic fun setOutgoingVideoEnabled(h: Long, on: Boolean) { aufrufe += "video $on" }
    @JvmField var bild: IntArray? = null
    @JvmStatic fun sendVideoFrame(h: Long, width: Int, height: Int, format: Int, data: ByteArray) { aufrufe += "sendVideoFrame $width $height $format ${data.size}" }
    @JvmStatic fun receiveVideoFrame(h: Long, out: ByteArray, maxWidth: Int, maxHeight: Int): IntArray? { aufrufe += "receiveVideoFrame ${out.size} $maxWidth $maxHeight"; return bild.also { bild = null } }
    @JvmStatic fun startCamera(h: Long, width: Int, height: Int, fps: Int) { aufrufe += "startCamera" }
    @JvmStatic fun startCameraAt(h: Long, index: Int, width: Int, height: Int, fps: Int) { aufrufe += "startCameraAt $index $width $height $fps" }
    @JvmStatic fun stopCamera(h: Long) { aufrufe += "stopCamera" }
    @JvmStatic fun ownVideoFrame(h: Long, out: ByteArray, maxWidth: Int, maxHeight: Int): IntArray? = null
    @JvmStatic fun cameraList(): String = "0\tA\n1\tB"
    @JvmStatic fun audioDevices(h: Long, input: Boolean): String = if (input) "DEFAULT\tm1\t\nm1\tMik" else "DEFAULT\t\t\nl1\tLaut"
    @JvmStatic fun setAudioDevice(h: Long, input: Boolean, id: String, requestId: Int) { aufrufe += "setAudioDevice $input $id $requestId" }
}
