package de.m3n5ch.rohrpost.server

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * Was über das Netz geht (Version 1 unter `/v1`, beschrieben in `docs/SERVER.md`). JSON mit Bytes als
 * Base64 (Standardalphabet mit Auffüllung). Unbekannte Felder lehnt der Server ab, damit Tippfehler auffallen.
 * Keine dieser Klassen zeigt Bytes in `toString()`.
 */
internal val json = Json {
    ignoreUnknownKeys = false
    explicitNulls = false
    encodeDefaults = true
}

internal object Base64Serializer : KSerializer<ByteArray> {
    override val descriptor = PrimitiveSerialDescriptor("Base64", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: ByteArray) = encoder.encodeString(Base64.getEncoder().encodeToString(value))
    override fun deserialize(decoder: Decoder): ByteArray = Base64.getDecoder().decode(decoder.decodeString())
}

internal typealias Bytes = @Serializable(with = Base64Serializer::class) ByteArray

/** Neues Konto: entweder mit Einladung (aus dem QR-Code) oder, nur für das erste Konto, mit dem Einrichtungscode. */
@Serializable
internal class KontoAnlegen(val einladung: Bytes? = null, val einrichtungscode: String? = null, val zugang: Bytes) {
    override fun toString() = "KontoAnlegen"
}

@Serializable
internal class KontoAngelegt(
    val konto: String,
    val geraet: Int,
    val eingeladenVon: String? = null,
    /** Vorhandenes Konto neu eingerichtet (Ersatzcode, seit M7d): Das Handy spielt danach die Sicherung ein. */
    val ersetzt: Boolean = false,
)

/** Neue Einladung. Mit [ersetzt] richtet das eingeladene Handy dieses Konto neu ein (alle Geräte fallen weg). */
@Serializable
internal class EinladungAnlegen(val ersetzt: String? = null)

@Serializable
internal class Einladung(val einladung: Bytes, val gueltigBis: Long) {
    override fun toString() = "Einladung"
}

@Serializable
internal class Prekeys(val paket: Bytes) {
    override fun toString() = "Prekeys"
}

@Serializable
internal class Vorrat(val einmal: Int, val kyber: Int, val stand: String, val wechsel: String)

/** Gesicherte Anhänge des eigenen Kontos (seit M7c): Prüfsummen als Hex, belegte und erlaubte Bytes. */
@Serializable
internal class Sicherungsanhaenge(val anhaenge: List<String>, val belegt: Long, val erlaubt: Long)

@Serializable
internal class Buendel(val buendel: Bytes) {
    override fun toString() = "Buendel"
}

/** [angelegt] (Einrichten oder Koppeln, ms) steht nur in der Liste der eigenen Geräte, nie in der für andere Konten. */
@Serializable
internal class Geraet(val geraet: Int, val registrierung: Int? = null, val bereit: Boolean = true, val angelegt: Long? = null)

@Serializable
internal class Geraeteliste(val geraete: List<Geraet>)

@Serializable
internal class Umschlag(val geraet: Int, val registrierung: Int, val art: Int, val daten: Bytes) {
    override fun toString() = "Umschlag"
}

/** Der Löschauftrag für einen abgemeldeten PC, verschlüsselt vom Handy desselben Kontos. */
@Serializable
internal class Abmeldeauftrag(val art: Int, val daten: Bytes) {
    override fun toString() = "Abmeldeauftrag"
}

@Serializable
internal class Senden(val umschlaege: List<Umschlag>, val dringend: Boolean = true) {
    override fun toString() = "Senden(${umschlaege.size})"
}

/** Zugangsschlüssel des eigenen Kontos für Sealed Sender (`PUT /v1/zugangsschluessel`, seit M8a). */
@Serializable
internal class Zugangsschluessel(val schluessel: Bytes) {
    override fun toString() = "Zugangsschluessel"
}

/** Absenderzertifikat für Sealed Sender (`GET /v1/zertifikat`). */
@Serializable
internal class Zertifikat(val zertifikat: Bytes, val wurzel: Bytes, val gueltigBis: Long) {
    override fun toString() = "Zertifikat"
}

@Serializable
internal class Gesendet(val kennungen: List<Long>)

@Serializable
internal class Geraeteabweichung(val fehlend: List<Int>, val ueberzaehlig: List<Int>)

@Serializable
internal class Veraltet(val veraltet: List<Int>)

@Serializable
internal class Nachricht(
    val kennung: Long,
    /** Fehlt bei versiegelten Nachrichten (Sealed Sender). */
    val absender: String? = null,
    val absenderGeraet: Int? = null,
    val art: Int,
    val daten: Bytes,
    val eingang: Long,
) {
    override fun toString() = "Nachricht"

    companion object {
        fun von(n: Postfachnachricht) = Nachricht(n.kennung, n.absender, n.absenderGeraet, n.art, n.daten, n.eingang)
    }
}

@Serializable
internal class Postfach(val nachrichten: List<Nachricht>, val mehr: Boolean, val wechsel: String)

@Serializable
internal class PushToken(val token: String) {
    override fun toString() = "PushToken"
}

@Serializable
internal class KopplungAnlegen(val zugang: Bytes) {
    override fun toString() = "KopplungAnlegen"
}

@Serializable
internal class KopplungAngelegt(val kennung: Bytes, val gueltigBis: Long) {
    override fun toString() = "KopplungAngelegt"
}

@Serializable
internal class KopplungAntwort(val antwort: Bytes) {
    override fun toString() = "KopplungAntwort"
}

@Serializable
internal class KopplungBeantwortet(val geraet: Int)

@Serializable
internal class KopplungFertig(val konto: String, val geraet: Int, val antwort: Bytes) {
    override fun toString() = "KopplungFertig"
}

@Serializable
internal class Anfrageschluessel(val schluessel: Bytes) {
    override fun toString() = "Anfrageschluessel"
}

/** Prüfwert des Mitmach-Worts (`PUT /v1/anfragen/wort`, seit 0.47). */
@Serializable
internal class Mitmachwort(val pruefwert: Bytes) {
    override fun toString() = "Mitmachwort"
}

@Serializable
internal class AnfrageAnlegen(val kennung: Bytes, val anfrage: Bytes, val wort: Bytes? = null) {
    override fun toString() = "AnfrageAnlegen"
}

@Serializable
internal class AnfrageAngelegt(val gueltigBis: Long)

@Serializable
internal class AnfrageEintrag(val nummer: Long, val anfrage: Bytes, val angelegt: Long) {
    override fun toString() = "AnfrageEintrag"
}

@Serializable
internal class Anfrageliste(val anfragen: List<AnfrageEintrag>)

@Serializable
internal class AnfrageAntwort(val antwort: Bytes) {
    override fun toString() = "AnfrageAntwort"
}

/** Ein verschickter Link zum Zurückholen eines Kontos, [link] ist sein Prüfwert aus dem Kern (32 Bytes). */
@Serializable
internal class RueckholungAnlegen(val link: Bytes) {
    override fun toString() = "RueckholungAnlegen"
}

/** Freigabe: [antwort] versiegelt für das neue Handy, [einladung] die Ersatzeinladung darin, damit sie sich zurücknehmen lässt. */
@Serializable
internal class RueckholungAntwort(val antwort: Bytes, val einladung: Bytes) {
    override fun toString() = "RueckholungAntwort"
}

@Serializable
internal class RueckholungAngelegt(val nummer: Long, val gueltigBis: Long)

@Serializable
internal class RueckholungEinloesen(val link: Bytes, val kennung: Bytes, val anfrage: Bytes) {
    override fun toString() = "RueckholungEinloesen"
}

@Serializable
internal class AnhangAngelegt(val kennung: String)

@Serializable
internal class Fehler(val fehler: String)

/** Rahmen über den Websocket, in beide Richtungen mit `art` als Unterscheidung. */
@Serializable
internal sealed class Rahmen {
    /** Server an Gerät: eine Nachricht aus dem Postfach. */
    @Serializable
    @SerialName("nachricht")
    class Neu(val nachricht: Nachricht) : Rahmen()

    /** Server an Gerät: Das Postfach ist (vorerst) leer. */
    @Serializable
    @SerialName("leer")
    data object Leer : Rahmen()

    /** Gerät an Server: Nachricht angekommen, darf gelöscht werden. */
    @Serializable
    @SerialName("quittung")
    class Quittung(val kennung: Long) : Rahmen()
}

internal val rahmenJson = Json(json) { classDiscriminator = "art" }

/** Zugang zum Vermittlungsknoten für Anrufe (seit M9a, `GET /v1/turn`), [gueltigBis] in ms. */
@Serializable
class Turn(val server: List<Iceserver>, val gueltigBis: Long) {
    override fun toString() = "Turn"
}

@Serializable
class Iceserver(val urls: List<String>, val benutzer: String? = null, val kennwort: String? = null) {
    override fun toString() = "Iceserver"
}
