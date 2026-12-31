package de.m3n5ch.rohrpost.kern

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.util.Base64

// Was zwischen App und Server über das Netz geht (docs/SERVER.md, Version 1). Gegenstück zu `Formate.kt` im
// Server, die Ende-zu-Ende-Tests des Servers prüfen, dass beide zusammenpassen. Keine Klasse zeigt Bytes in
// `toString()` (AGENTS.md, Regel 4).

internal val netzJson = Json {
    // Der Server darf später Felder ergänzen, ohne dass ältere Apps ausfallen.
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

internal object Base64Format : KSerializer<ByteArray> {
    override val descriptor = PrimitiveSerialDescriptor("Base64", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: ByteArray) = encoder.encodeString(Base64.getEncoder().encodeToString(value))
    override fun deserialize(decoder: Decoder): ByteArray = try {
        Base64.getDecoder().decode(decoder.decodeString())
    } catch (_: IllegalArgumentException) {
        throw Netzfehler(Netzfehlerart.SERVER)
    }
}

internal typealias NetzBytes = @Serializable(with = Base64Format::class) ByteArray

@Serializable
internal class NetzKontoAnlegen(val einladung: NetzBytes? = null, val einrichtungscode: String? = null, val zugang: NetzBytes) {
    override fun toString() = "NetzKontoAnlegen"
}

@Serializable
internal class NetzKontoAngelegt(
    val konto: String,
    val geraet: Int,
    val eingeladenVon: String? = null,
    /** Mit dem Ersatzcode das vorhandene Konto des Eigentümers neu eingerichtet (seit M7d). */
    val ersetzt: Boolean = false,
)

@Serializable
internal class NetzEinladungAnlegen(val ersetzt: String? = null)

@Serializable
internal class NetzEinladung(val einladung: NetzBytes, val gueltigBis: Long) {
    override fun toString() = "NetzEinladung"
}

@Serializable
internal class NetzAnfrageschluessel(val schluessel: NetzBytes) {
    override fun toString() = "NetzAnfrageschluessel"
}

@Serializable
internal class NetzAnfrageAnlegen(val kennung: NetzBytes, val anfrage: NetzBytes, val wort: NetzBytes? = null) {
    override fun toString() = "NetzAnfrageAnlegen"
}

@Serializable
internal class NetzMitmachwort(val pruefwert: NetzBytes) {
    override fun toString() = "NetzMitmachwort"
}

@Serializable
internal class NetzAnfrageAngelegt(val gueltigBis: Long)

@Serializable
internal class NetzAnfrageEintrag(val nummer: Long, val anfrage: NetzBytes, val angelegt: Long) {
    override fun toString() = "NetzAnfrageEintrag"
}

/** Ein Eintrag des Patchnotes-Feeds (Paket „Neuigkeiten“), öffentlicher Text der Projekte, nie Nachrichteninhalt. */
@Serializable
internal class NetzFeedEintrag(
    val nummer: Long,
    val projekt: String,
    val version: String,
    val titel: String = "",
    val zeit: String,
    val neu: List<String> = emptyList(),
    val besser: List<String> = emptyList(),
    val behoben: List<String> = emptyList(),
)

@Serializable
internal class NetzFeed(val eintraege: List<NetzFeedEintrag> = emptyList(), val projekte: List<String> = emptyList())

@Serializable
internal class NetzAnfrageliste(val anfragen: List<NetzAnfrageEintrag>)

@Serializable
internal class NetzAnfrageAntwort(val antwort: NetzBytes) {
    override fun toString() = "NetzAnfrageAntwort"
}

@Serializable
internal class NetzRueckholungAnlegen(val link: NetzBytes) {
    override fun toString() = "NetzRueckholungAnlegen"
}

@Serializable
internal class NetzRueckholungAntwort(val antwort: NetzBytes, val einladung: NetzBytes) {
    override fun toString() = "NetzRueckholungAntwort"
}

@Serializable
internal class NetzRueckholungAngelegt(val nummer: Long, val gueltigBis: Long)

@Serializable
internal class NetzRueckholungEinloesen(val link: NetzBytes, val kennung: NetzBytes, val anfrage: NetzBytes) {
    override fun toString() = "NetzRueckholungEinloesen"
}

@Serializable
internal class NetzPrekeys(val paket: NetzBytes) {
    override fun toString() = "NetzPrekeys"
}

@Serializable
internal class NetzVorrat(val einmal: Int, val kyber: Int, val stand: String = "", val wechsel: String? = null)

/** Gesicherte Anhänge des eigenen Kontos (seit M7c). */
@Serializable
internal class NetzSicherungsanhaenge(val anhaenge: List<String>, val belegt: Long, val erlaubt: Long)

@Serializable
internal class NetzBuendel(val buendel: NetzBytes) {
    override fun toString() = "NetzBuendel"
}

@Serializable
internal class NetzGeraet(val geraet: Int, val registrierung: Int? = null, val bereit: Boolean = true, val angelegt: Long? = null)

@Serializable
internal class NetzGeraeteliste(val geraete: List<NetzGeraet>)

@Serializable
internal class NetzUmschlag(val geraet: Int, val registrierung: Int, val art: Int, val daten: NetzBytes) {
    override fun toString() = "NetzUmschlag"
}

/** Der Löschauftrag, den ein abgemeldeter PC beim Server findet (`GET /v1/abmeldung`). */
@Serializable
internal class NetzAbmeldeauftrag(val art: Int, val daten: NetzBytes) {
    override fun toString() = "NetzAbmeldeauftrag"
}

@Serializable
internal class NetzSenden(val umschlaege: List<NetzUmschlag>, val dringend: Boolean) {
    override fun toString() = "NetzSenden(${umschlaege.size})"
}

@Serializable
internal class NetzGesendet(val kennungen: List<Long>)

@Serializable
internal class NetzAbweichung(val fehlend: List<Int> = emptyList(), val ueberzaehlig: List<Int> = emptyList())

@Serializable
internal class NetzVeraltet(val veraltet: List<Int>)

@Serializable
internal class NetzNachricht(
    val kennung: Long,
    /** Fehlt bei versiegelten Nachrichten (Sealed Sender): Der Server kennt den Absender nicht. */
    val absender: String? = null,
    val absenderGeraet: Int? = null,
    val art: Int,
    val daten: NetzBytes,
    val eingang: Long,
) {
    override fun toString() = "NetzNachricht($kennung)"
}

@Serializable
internal class NetzZugangsschluessel(val schluessel: NetzBytes) {
    override fun toString() = "NetzZugangsschluessel"
}

@Serializable
internal class NetzZertifikat(val zertifikat: NetzBytes, val wurzel: NetzBytes, val gueltigBis: Long) {
    override fun toString() = "NetzZertifikat"
}

/** Zugang zum Vermittlungsknoten für Anrufe (seit M9a, `GET /v1/turn`). */
@Serializable
internal class NetzTurn(val server: List<NetzIceserver>, val gueltigBis: Long) {
    override fun toString() = "NetzTurn"
}

@Serializable
internal class NetzIceserver(val urls: List<String>, val benutzer: String? = null, val kennwort: String? = null) {
    override fun toString() = "NetzIceserver"
}

@Serializable
internal class NetzAnhangAngelegt(val kennung: String)

@Serializable
internal class NetzPostfach(val nachrichten: List<NetzNachricht>, val mehr: Boolean, val wechsel: String? = null)

@Serializable
internal class NetzPushToken(val token: String) {
    override fun toString() = "NetzPushToken"
}

@Serializable
internal class NetzFehlerAntwort(val fehler: String)

/** Rahmen über den Websocket, `art` unterscheidet sie. */
@Serializable
internal sealed class NetzRahmen {
    @Serializable
    @SerialName("nachricht")
    class Neu(val nachricht: NetzNachricht) : NetzRahmen()

    @Serializable
    @SerialName("leer")
    data object Leer : NetzRahmen()

    @Serializable
    @SerialName("quittung")
    class Quittung(val kennung: Long) : NetzRahmen()
}

internal val rahmenFormat = Json(netzJson) { classDiscriminator = "art" }

// --- Geräte koppeln (docs/SERVER.md, „Geräte koppeln“) ---------------------------------------------------------

@Serializable
internal class NetzKopplungAnlegen(val zugang: NetzBytes) {
    override fun toString() = "NetzKopplungAnlegen"
}

@Serializable
internal class NetzKopplungAngelegt(val kennung: NetzBytes, val gueltigBis: Long) {
    override fun toString() = "NetzKopplungAngelegt"
}

@Serializable
internal class NetzKopplungAntwort(val antwort: NetzBytes) {
    override fun toString() = "NetzKopplungAntwort"
}

@Serializable
internal class NetzKopplungBeantwortet(val geraet: Int)

@Serializable
internal class NetzKopplungFertig(val konto: String, val geraet: Int, val antwort: NetzBytes) {
    override fun toString() = "NetzKopplungFertig"
}
