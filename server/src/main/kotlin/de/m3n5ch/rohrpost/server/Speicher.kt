package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.OeffentlicherPrekey
import de.m3n5ch.rohrpost.kern.Prekeypaket
import de.m3n5ch.rohrpost.kern.Schluesselbuendel
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.security.MessageDigest
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement
import java.sql.Types
import java.util.UUID

/** Ein angemeldetes Gerät. Kennungen gehören nie in Logs (AGENTS.md, Regel 4). */
data class Absender(val konto: String, val geraet: Int) {
    override fun toString(): String = "Absender"
}

/** Eine Nachricht im Postfach eines Geräts, nur Chiffretext und Kennungen. */
class Postfachnachricht(
    val kennung: Long,
    /** `null` bei versiegelten Nachrichten (Sealed Sender): Der Server kennt den Absender nicht. */
    val absender: String?,
    val absenderGeraet: Int?,
    val art: Int,
    val daten: ByteArray,
    val eingang: Long,
) {
    override fun toString(): String = "Postfachnachricht(${daten.size} Bytes)"
}

/** Ein Umschlag, wie er zum Server kommt: Zielgerät, Registrierung der Sitzung, Art und Chiffretext. */
class Eingangsumschlag(val geraet: Int, val registrierung: Int, val art: Int, val daten: ByteArray)

sealed interface Sendeergebnis {
    /** Angenommen: je Zielgerät die Kennung der Nachricht im Postfach. */
    data class Angenommen(val zugestellt: List<Pair<Int, Long>>) : Sendeergebnis
    data object KontoUnbekannt : Sendeergebnis

    /** Die Liste der Geräte passt nicht: Sitzungen für [fehlend] aufbauen, [ueberzaehlig] verwerfen. */
    data class Abweichung(val fehlend: List<Int>, val ueberzaehlig: List<Int>) : Sendeergebnis

    /** Diese Geräte wurden neu eingerichtet, ihre Sitzungen sind veraltet. */
    data class Veraltet(val geraete: List<Int>) : Sendeergebnis
}

enum class Hochladeergebnis {
    OK,

    /** Wie [OK], und es sind die ersten Schlüssel eines neuen Handys, das ein altes ablöst ([Speicher.wechsel]). */
    OK_NEUES_HANDY, UNGUELTIG, IDENTITAET_ANDERS, ZU_VIELE,
}

/** Eine offene Anfrage zum Mitmachen, wie das Handy des Eigentümers sie sieht: Nummer, Chiffretext, Eingang. */
class Anfrage(val nummer: Long, val daten: ByteArray, val angelegt: Long) {
    override fun toString(): String = "Anfrage"
}

/** Eine Anfrage, ein Konto zurückzuholen (Paket „Konto zurückholen per Link“): Nummer, Chiffretext, Eingang. */
class Rueckholanfrage(val nummer: Long, val daten: ByteArray, val eingang: Long) {
    override fun toString(): String = "Rueckholanfrage"
}

sealed interface Anfragestand {
    /** Unbekannt, abgelehnt oder abgelaufen. */
    data object Unbekannt : Anfragestand
    data object Offen : Anfragestand
    class Beantwortet(val antwort: ByteArray) : Anfragestand {
        override fun toString(): String = "Beantwortet"
    }
}

sealed interface Kopplungsstand {
    data object Unbekannt : Kopplungsstand
    data object Offen : Kopplungsstand
    class Beantwortet(val konto: String, val geraet: Int, val antwort: ByteArray) : Kopplungsstand {
        override fun toString(): String = "Beantwortet"
    }
}

/**
 * Alle Zugriffe auf die Datenbank. Geheim ist hier nur der Zugang eines Geräts, und der liegt nur als
 * SHA-256 vor (256 Zufallsbits, deshalb reicht ein schneller Hash). Prekeys und Nachrichten sind öffentlich
 * bzw. Chiffretext.
 */
class Speicher(private val db: Datenbank) {
    // --- Konten und Anmeldung -------------------------------------------------------------------------------

    /**
     * Erstes Konto mit dem Einrichtungscode: nur, solange es noch kein Konto gibt. Es darf einladen. [code] ist
     * SHA-256 des Codes, er gilt danach als benutzt (seit M7d).
     */
    fun erstkontoAnlegen(code: ByteArray, zugang: ByteArray, jetzt: Long): String? = db.transaktion { v ->
        val anzahl = v.abfrage("SELECT COUNT(*) FROM konten") { it.getInt(1) }.single()
        if (anzahl > 0) return@transaktion null
        if (!v.codeVerbrauchen(code, jetzt)) return@transaktion null
        val konto = UUID.randomUUID().toString()
        v.aendern("INSERT INTO konten (kennung, identitaet, einladen, angelegt) VALUES (?, NULL, TRUE, ?)", konto, jetzt)
        v.geraetAnlegen(konto, 1, zugang, jetzt)
        konto
    }

    /**
     * Richtet das Konto des Eigentümers (das einzige, das einladen darf) mit dem Ersatzcode auf einem neuen Handy
     * ein (seit M7d): wie eine Einladung mit `ersetzt`, alle Geräte samt Postfächern und die Identität fallen weg,
     * das neue Handy wird Gerät 1 und spielt danach die Sicherung ein. [code] ist SHA-256 des Codes, jeder geht
     * genau einmal. Liefert das Konto.
     */
    fun eigentuemerErsetzen(code: ByteArray, zugang: ByteArray, jetzt: Long): String? = db.transaktion { v ->
        val eigentuemer = v.abfrage("SELECT kennung FROM konten WHERE einladen = TRUE FOR UPDATE") { it.getString(1) }
        if (eigentuemer.size != 1) return@transaktion null
        if (!v.codeVerbrauchen(code, jetzt)) return@transaktion null
        v.kontoNeuEinrichten(eigentuemer.single(), zugang, jetzt)
        eigentuemer.single()
    }

    /** Merkt [code] als benutzt, `false`, wenn er es schon war. */
    private fun Connection.codeVerbrauchen(code: ByteArray, jetzt: Long): Boolean {
        if (abfrage("SELECT 1 FROM einrichtungscodes WHERE code = ? FOR UPDATE", code) { 1 }.isNotEmpty()) return false
        aendern("INSERT INTO einrichtungscodes (code, benutzt) VALUES (?, ?)", code, jetzt)
        return true
    }

    private fun Connection.kontoNeuEinrichten(konto: String, zugang: ByteArray, jetzt: Long) {
        aendern("DELETE FROM geraete WHERE konto = ?", konto)
        aendern("UPDATE konten SET identitaet = NULL, zugangsschluessel = NULL WHERE kennung = ?", konto)
        geraetAnlegen(konto, 1, zugang, jetzt)
    }

    fun einladungAnlegen(von: String, ersetzt: String?, code: ByteArray, gueltigBis: Long): Boolean = db.transaktion { v ->
        val darf = v.abfrage("SELECT einladen FROM konten WHERE kennung = ?", von) { it.getBoolean(1) }.singleOrNull() ?: false
        if (!darf) return@transaktion false
        if (ersetzt != null && ersetzt == von) return@transaktion false
        if (ersetzt != null && v.abfrage("SELECT 1 FROM konten WHERE kennung = ?", ersetzt) { 1 }.isEmpty()) {
            return@transaktion false
        }
        v.aendern("INSERT INTO einladungen (code, von, ersetzt, gueltig_bis) VALUES (?, ?, ?, ?)", sha256(code), von, ersetzt, gueltigBis)
        true
    }

    /**
     * Löst eine Einladung ein (genau einmal). Ohne [ersetzt] entsteht ein neues Konto. Mit [ersetzt] verliert
     * das Konto alle Geräte samt Postfächern und Identität und bekommt ein neues Gerät 1 (Neuinstallation ohne
     * Sicherung, die Kontakte sehen dann einen Schlüsselwechsel). Liefert Konto und einladendes Konto.
     *
     * Alle anderen Ersatzeinladungen des Kontos verfallen dabei: Sonst nähme ein früher freigegebenes Handy, das erst jetzt
     * wieder ins Netz kommt, das Konto gleich wieder weg. Kam die Einladung per Link ([rueckholungBeantworten]), darf
     * dasselbe Handy mit demselben [zugang] das Einlösen wiederholen, falls die Antwort des Servers verloren ging.
     */
    fun einladungEinloesen(code: ByteArray, zugang: ByteArray, jetzt: Long): Pair<String, String>? = db.transaktion { v ->
        val hash = sha256(code)
        // Zuerst die Rückholung, wie in rueckholungLoeschen: Einlösen und Zurücknehmen warten so aufeinander.
        v.abfrage("SELECT nummer FROM rueckholungen WHERE einladung = ? FOR UPDATE", hash) { 1 }
        val einladung = v.abfrage("SELECT von, ersetzt, gueltig_bis FROM einladungen WHERE code = ? FOR UPDATE", hash) {
            Triple(it.getString(1), it.getString(2), it.getLong(3))
        }.singleOrNull() ?: return@transaktion v.schonEingeloest(hash, zugang)
        v.aendern("DELETE FROM einladungen WHERE code = ?", hash)
        if (einladung.third < jetzt) return@transaktion null
        val konto = einladung.second
        if (konto == null) {
            val neu = UUID.randomUUID().toString()
            v.aendern("INSERT INTO konten (kennung, identitaet, einladen, angelegt) VALUES (?, NULL, FALSE, ?)", neu, jetzt)
            v.geraetAnlegen(neu, 1, zugang, jetzt)
            neu to einladung.first
        } else {
            if (v.abfrage("SELECT 1 FROM konten WHERE kennung = ? FOR UPDATE", konto) { 1 }.isEmpty()) return@transaktion null
            v.kontoNeuEinrichten(konto, zugang, jetzt)
            v.ersatzVerwerfen(konto)
            konto to einladung.first
        }
    }

    /** Das Handy mit [zugang] hat die Einladung [hash] aus einer Rückholung schon eingelöst: dieselbe Antwort noch einmal. */
    private fun Connection.schonEingeloest(hash: ByteArray, zugang: ByteArray): Pair<String, String>? = abfrage(
        "SELECT g.konto, k.kennung FROM rueckholungen r, geraete g, konten k " +
            "WHERE r.einladung = ? AND g.zugang = ? AND g.nummer = $HANDY AND k.einladen = TRUE",
        hash, sha256(zugang),
    ) { it.getString(1) to it.getString(2) }.singleOrNull()

    /** Alle offenen Ersatzeinladungen für [konto] verfallen, auch per Link freigegebene. */
    private fun Connection.ersatzVerwerfen(konto: String) {
        for (code in abfrage("SELECT code FROM einladungen WHERE ersetzt = ?", konto) { it.getBytes(1) }) {
            aendern("DELETE FROM rueckholungen WHERE einladung = ?", code)
            aendern("DELETE FROM einladungen WHERE code = ?", code)
        }
    }

    /** Was [kontoLoeschen] getan hat. */
    sealed class Loeschung {
        /** Gelöscht, mit den Nummern der Geräte, die es hatte (für die Zustellung). */
        class Geloescht(val geraete: List<Int>) : Loeschung()

        /** Das Konto, das einlädt, bleibt: Ohne es kämen keine neuen Konten mehr dazu. */
        object Eigentuemer : Loeschung()

        object Unbekannt : Loeschung()
    }

    /**
     * Löscht [konto] samt allem, was der Server dazu hält (Paket „Store-reif“, Pflicht bei Google Play): Geräte,
     * Prekeys, Postfächer, Push-Kennungen, Zugangsschlüssel, eigene Einladungen, Einladungen und Kopplungen, die
     * es nennen. Sicherungen löscht [Anhaenge.kontoLoeschen]. Verschickte Anhänge tragen kein Konto, sie laufen
     * wie immer nach 30 Tagen ab. Das Konto, das einladen darf, wird nicht gelöscht.
     */
    fun kontoLoeschen(konto: String): Loeschung = db.transaktion { v ->
        val einladen = v.abfrage("SELECT einladen FROM konten WHERE kennung = ? FOR UPDATE", konto) { it.getBoolean(1) }.singleOrNull()
            ?: return@transaktion Loeschung.Unbekannt
        if (einladen) return@transaktion Loeschung.Eigentuemer
        val geraete = v.abfrage("SELECT nummer FROM geraete WHERE konto = ? ORDER BY nummer", konto) { it.getInt(1) }
        v.ersatzVerwerfen(konto)
        v.aendern("DELETE FROM einladungen WHERE von = ?", konto)
        v.aendern("DELETE FROM kopplungen WHERE konto = ?", konto)
        v.aendern("DELETE FROM nachrichten WHERE konto = ?", konto)
        v.aendern("DELETE FROM prekeys WHERE konto = ?", konto)
        v.aendern("DELETE FROM abmeldungen WHERE konto = ?", konto)
        v.aendern("DELETE FROM geraete WHERE konto = ?", konto)
        v.aendern("DELETE FROM konten WHERE kennung = ?", konto)
        Loeschung.Geloescht(geraete)
    }

    /** Alle Konten für `server konten`: Kennung, angelegt (ms), Zahl der Geräte, darf einladen. Ohne Namen, die kennt der Server nicht. */
    fun konten(): List<Kontozeile> = db.transaktion { v ->
        v.abfrage(
            "SELECT k.kennung, k.angelegt, (SELECT COUNT(*) FROM geraete g WHERE g.konto = k.kennung), k.einladen FROM konten k ORDER BY k.angelegt",
        ) { Kontozeile(it.getString(1), it.getLong(2), it.getInt(3), it.getBoolean(4)) }
    }

    class Kontozeile(val kennung: String, val angelegt: Long, val geraete: Int, val einladen: Boolean)

    /** Prüft den Zugang eines Geräts in konstanter Zeit. */
    fun anmelden(konto: String, geraet: Int, zugang: ByteArray): Boolean {
        val gespeichert = db.transaktion { v ->
            v.abfrage("SELECT zugang FROM geraete WHERE konto = ? AND nummer = ?", konto, geraet) { it.getBytes(1) }.singleOrNull()
        }
        val gegeben = sha256(zugang)
        return MessageDigest.isEqual(gespeichert ?: ByteArray(32), gegeben) && gespeichert != null
    }

    /** Darf dieses Konto einladen? */
    fun darfEinladen(konto: String): Boolean = db.transaktion { v ->
        v.abfrage("SELECT einladen FROM konten WHERE kennung = ?", konto) { it.getBoolean(1) }.singleOrNull() ?: false
    }

    // --- Geräte --------------------------------------------------------------------------------------------

    /** Geräte eines Kontos, die Schlüssel hochgeladen haben: Nummer und Registrierung. */
    fun geraeteMitSchluesseln(konto: String): List<Pair<Int, Int>> = db.transaktion { v ->
        v.abfrage("SELECT nummer, registrierung FROM geraete WHERE konto = ? AND registrierung IS NOT NULL ORDER BY nummer", konto) {
            it.getInt(1) to it.getInt(2)
        }
    }

    fun kontoBekannt(konto: String): Boolean = db.transaktion { v ->
        v.abfrage("SELECT 1 FROM konten WHERE kennung = ?", konto) { 1 }.isNotEmpty()
    }

    /** Alle eigenen Geräte: Nummer und ob es schon Schlüssel hat. */
    internal fun eigeneGeraete(konto: String): List<Geraet> = db.transaktion { v ->
        v.abfrage("SELECT nummer, registrierung, angelegt FROM geraete WHERE konto = ? ORDER BY nummer", konto) {
            Geraet(it.getInt(1), bereit = it.getObject(2) != null, angelegt = it.getLong(3))
        }
    }

    fun geraetEntfernen(konto: String, nummer: Int): Boolean = db.transaktion { v ->
        v.aendern("DELETE FROM geraete WHERE konto = ? AND nummer = ?", konto, nummer) > 0
    }

    sealed interface Abmeldeergebnis {
        data object Abgemeldet : Abmeldeergebnis
        data object Unbekannt : Abmeldeergebnis

        /** Der Auftrag ist für eine andere Registrierung verschlüsselt, das Gerät könnte ihn nicht lesen. */
        data object Veraltet : Abmeldeergebnis
    }

    class Loeschauftrag(val art: Int, val daten: ByteArray)

    /**
     * Trägt ein Gerät aus und hebt seinen verschlüsselten Löschauftrag auf (Schema 9), beides oder nichts. Gefunden
     * wird er später nur mit dem Zugang des ausgetragenen Geräts ([loeschauftrag]). Je Konto bleiben die neuesten
     * [ABMELDUNGEN_MAX].
     */
    fun geraetAbmelden(konto: String, auftrag: Eingangsumschlag, jetzt: Long): Abmeldeergebnis = db.transaktion { v ->
        val (zugang, registrierung) = v.abfrage("SELECT zugang, registrierung FROM geraete WHERE konto = ? AND nummer = ? FOR UPDATE", konto, auftrag.geraet) {
            it.getBytes(1) to it.getInt(2).takeUnless { _ -> it.wasNull() }
        }.singleOrNull() ?: return@transaktion Abmeldeergebnis.Unbekannt
        if (registrierung != auftrag.registrierung) return@transaktion Abmeldeergebnis.Veraltet
        v.aendern("DELETE FROM abmeldungen WHERE zugang = ?", zugang)
        v.aendern(
            "INSERT INTO abmeldungen (zugang, konto, geraet, art, daten, angelegt) VALUES (?, ?, ?, ?, ?, ?)",
            zugang, konto, auftrag.geraet, auftrag.art, auftrag.daten, jetzt,
        )
        // Der eben eingefügte bleibt immer, auch wenn andere dieselbe Zeit tragen.
        v.abfrage("SELECT zugang FROM abmeldungen WHERE konto = ? AND zugang <> ? ORDER BY angelegt DESC", konto, zugang) { it.getBytes(1) }
            .drop(ABMELDUNGEN_MAX - 1).forEach { v.aendern("DELETE FROM abmeldungen WHERE zugang = ?", it) }
        v.aendern("DELETE FROM geraete WHERE konto = ? AND nummer = ?", konto, auftrag.geraet)
        Abmeldeergebnis.Abgemeldet
    }

    /** Der Löschauftrag für ein ausgetragenes Gerät, `null` ohne Auftrag oder mit falschem [zugang]. */
    fun loeschauftrag(konto: String, geraet: Int, zugang: ByteArray): Loeschauftrag? = db.transaktion { v ->
        v.abfrage("SELECT art, daten FROM abmeldungen WHERE zugang = ? AND konto = ? AND geraet = ?", sha256(zugang), konto, geraet) {
            Loeschauftrag(it.getInt(1), it.getBytes(2))
        }.singleOrNull()
    }

    fun loeschauftragErledigt(konto: String, geraet: Int, zugang: ByteArray): Boolean = db.transaktion { v ->
        v.aendern("DELETE FROM abmeldungen WHERE zugang = ? AND konto = ? AND geraet = ?", sha256(zugang), konto, geraet) > 0
    }

    fun pushSetzen(konto: String, geraet: Int, token: String?) = db.transaktion { v ->
        v.aendern("UPDATE geraete SET push = ? WHERE konto = ? AND nummer = ?", token, konto, geraet)
    }

    /** Entfernt das Token nur, wenn es noch dasselbe ist (FCM meldet es als ungültig). */
    fun pushVerwerfen(konto: String, geraet: Int, token: String) = db.transaktion { v ->
        v.aendern("UPDATE geraete SET push = NULL WHERE konto = ? AND nummer = ? AND push = ?", konto, geraet, token)
    }

    fun push(konto: String, geraet: Int): String? = db.transaktion { v ->
        v.abfrage("SELECT push FROM geraete WHERE konto = ? AND nummer = ?", konto, geraet) { it.getString(1) }.singleOrNull()
    }

    // --- Prekeys -------------------------------------------------------------------------------------------

    /**
     * Nimmt ein Prekey-Paket an. Die Signaturen prüft der Kern. Beim ersten Hochladen eines Geräts müssen
     * signierter Prekey und Kyber-Prekey für den letzten Ausweg dabei sein, dann gelten Registrierung und
     * Identität (alle Geräte eines Kontos teilen sie). Später müssen beide gleich bleiben.
     */
    fun prekeysHochladen(konto: String, geraet: Int, bytes: ByteArray): Hochladeergebnis {
        val paket = runCatching { Prekeypaket.lesen(bytes) }.getOrNull() ?: return Hochladeergebnis.UNGUELTIG
        if (!paket.signaturenStimmen()) return Hochladeergebnis.UNGUELTIG
        return db.transaktion { v ->
            val identitaet = v.abfrage("SELECT identitaet FROM konten WHERE kennung = ? FOR UPDATE", konto) {
                Optional(it.getBytes(1))
            }.singleOrNull() ?: return@transaktion Hochladeergebnis.UNGUELTIG
            var neuesHandy = false
            val registrierung = v.abfrage("SELECT registrierung FROM geraete WHERE konto = ? AND nummer = ? FOR UPDATE", konto, geraet) {
                Optional(it.getObject(1)?.let { _ -> it.getInt(1) })
            }.singleOrNull() ?: return@transaktion Hochladeergebnis.UNGUELTIG
            if (identitaet.wert != null && !identitaet.wert.contentEquals(paket.identitaet)) {
                return@transaktion Hochladeergebnis.IDENTITAET_ANDERS
            }
            if (registrierung.wert == null) {
                if (paket.signiert == null || paket.kyberLetzterAusweg == null) return@transaktion Hochladeergebnis.UNGUELTIG
                if (paket.registrierung !in 1..REGISTRIERUNG_MAX) return@transaktion Hochladeergebnis.UNGUELTIG
                if (identitaet.wert == null) {
                    v.aendern("UPDATE konten SET identitaet = ? WHERE kennung = ?", paket.identitaet, konto)
                }
                v.aendern("UPDATE geraete SET registrierung = ? WHERE konto = ? AND nummer = ?", paket.registrierung, konto, geraet)
                // Erst jetzt nimmt das neue Handy Nachrichten an, vorher ginge das Nachsenden ins Leere. Beim ersten Handy
                // eines Kontos sind beide Zeiten gleich.
                neuesHandy = geraet == HANDY && v.abfrage(
                    "SELECT 1 FROM konten k JOIN geraete g ON g.konto = k.kennung WHERE k.kennung = ? AND g.nummer = ? AND g.angelegt > k.angelegt", konto, geraet,
                ) { 1 }.isNotEmpty()
                if (neuesHandy) wechselSetzen(v)
            } else if (registrierung.wert != paket.registrierung) {
                return@transaktion Hochladeergebnis.IDENTITAET_ANDERS
            }
            val einmal = v.anzahl(konto, geraet, EINMAL) + paket.einmal.count { !v.vorhanden(konto, geraet, EINMAL, it.kennung) }
            val kyber = v.anzahl(konto, geraet, EINMAL_KYBER) + paket.einmalKyber.count { !v.vorhanden(konto, geraet, EINMAL_KYBER, it.kennung) }
            if (einmal > VORRAT_MAX || kyber > VORRAT_MAX) return@transaktion Hochladeergebnis.ZU_VIELE
            paket.signiert?.let {
                v.aendern("DELETE FROM prekeys WHERE konto = ? AND geraet = ? AND art = ?", konto, geraet, SIGNIERT)
                v.prekey(konto, geraet, SIGNIERT, it)
            }
            paket.kyberLetzterAusweg?.let {
                v.aendern("DELETE FROM prekeys WHERE konto = ? AND geraet = ? AND art = ?", konto, geraet, LETZTER_AUSWEG)
                v.prekey(konto, geraet, LETZTER_AUSWEG, it)
            }
            paket.einmal.forEach { v.prekey(konto, geraet, EINMAL, it) }
            paket.einmalKyber.forEach { v.prekey(konto, geraet, EINMAL_KYBER, it) }
            if (neuesHandy) Hochladeergebnis.OK_NEUES_HANDY else Hochladeergebnis.OK
        }
    }

    /** Identitätsschlüssel eines Kontos, sobald das erste Gerät Schlüssel hochgeladen hat. */
    fun identitaet(konto: String): ByteArray? = db.transaktion { v ->
        v.abfrage("SELECT identitaet FROM konten WHERE kennung = ?", konto) { it.getBytes(1) }.singleOrNull()
    }

    /**
     * Was ein versiegelter Umschlag an [konto] als Zustellausweis zeigen muss (seit M8a): der Zugangsschlüssel,
     * den das Konto selbst abgelegt hat, sonst wie seit M5d sein Identitätsschlüssel.
     */
    fun zustellausweis(konto: String): ByteArray? = db.transaktion { v ->
        v.abfrage("SELECT zugangsschluessel, identitaet FROM konten WHERE kennung = ?", konto) { it.getBytes(1) ?: it.getBytes(2) }.singleOrNull()
    }

    /** Legt den Zugangsschlüssel des eigenen Kontos ab (seit M8a), ein neuer ersetzt den alten. */
    fun zugangsschluesselSetzen(konto: String, schluessel: ByteArray) = db.transaktion { v ->
        v.aendern("UPDATE konten SET zugangsschluessel = ? WHERE kennung = ?", schluessel, konto)
    }

    /** Wie viele einmalige Prekeys (EC, Kyber) der Server für dieses Gerät noch hat. */
    fun vorrat(konto: String, geraet: Int): Pair<Int, Int> = db.transaktion { v ->
        v.anzahl(konto, geraet, EINMAL) to v.anzahl(konto, geraet, EINMAL_KYBER)
    }

    /**
     * Stellt ein Schlüsselbündel zusammen und verbraucht dabei je einen einmaligen EC- und Kyber-Prekey. Ohne
     * einmaligen Kyber-Prekey kommt der für den letzten Ausweg. `null`, wenn das Gerät keine Schlüssel hat.
     */
    fun buendel(konto: String, geraet: Int): Schluesselbuendel? = db.transaktion { v ->
        val kopf = v.abfrage(
            "SELECT k.identitaet, g.registrierung FROM geraete g JOIN konten k ON k.kennung = g.konto " +
                "WHERE g.konto = ? AND g.nummer = ? AND g.registrierung IS NOT NULL FOR UPDATE",
            konto, geraet,
        ) { it.getBytes(1) to it.getInt(2) }.singleOrNull() ?: return@transaktion null
        val identitaet = kopf.first ?: return@transaktion null
        val signiert = v.ersterPrekey(konto, geraet, SIGNIERT, verbrauchen = false) ?: return@transaktion null
        val kyber = v.ersterPrekey(konto, geraet, EINMAL_KYBER, verbrauchen = true)
            ?: v.ersterPrekey(konto, geraet, LETZTER_AUSWEG, verbrauchen = false)
            ?: return@transaktion null
        val einmal = v.ersterPrekey(konto, geraet, EINMAL, verbrauchen = true)
        Schluesselbuendel(kopf.second, geraet, identitaet, signiert, kyber, einmal)
    }

    // --- Nachrichten ---------------------------------------------------------------------------------------

    /**
     * Legt Umschläge in die Postfächer aller Geräte von [ziel] (beim eigenen Konto ohne das sendende Gerät).
     * Wie bei Signal nur ganz oder gar nicht: Die Geräteliste muss genau stimmen und jede Registrierung passen.
     * Ohne [absender] (versiegelt, Sealed Sender) geht es an alle Geräte und es wird kein Absender gespeichert.
     */
    fun senden(absender: Absender?, ziel: String, umschlaege: List<Eingangsumschlag>, jetzt: Long): Sendeergebnis = db.transaktion { v ->
        if (v.abfrage("SELECT 1 FROM konten WHERE kennung = ? FOR UPDATE", ziel) { 1 }.isEmpty()) {
            return@transaktion Sendeergebnis.KontoUnbekannt
        }
        val aktiv = v.abfrage("SELECT nummer, registrierung FROM geraete WHERE konto = ? AND registrierung IS NOT NULL", ziel) {
            it.getInt(1) to it.getInt(2)
        }.filterNot { absender != null && ziel == absender.konto && it.first == absender.geraet }.toMap()
        val genannt = umschlaege.map { it.geraet }
        val fehlend = (aktiv.keys - genannt.toSet()).sorted()
        val ueberzaehlig = (genannt.toSet() - aktiv.keys).sorted()
        if (fehlend.isNotEmpty() || ueberzaehlig.isNotEmpty() || genannt.size != genannt.toSet().size) {
            return@transaktion Sendeergebnis.Abweichung(fehlend, ueberzaehlig)
        }
        val veraltet = umschlaege.filter { aktiv[it.geraet] != it.registrierung }.map { it.geraet }.sorted()
        if (veraltet.isNotEmpty()) return@transaktion Sendeergebnis.Veraltet(veraltet)
        val zugestellt = umschlaege.map { u ->
            val kennung = v.einfuegen(
                "INSERT INTO nachrichten (konto, geraet, absender, absender_geraet, art, daten, eingang) VALUES (?, ?, ?, ?, ?, ?, ?)",
                ziel, u.geraet, absender?.konto, absender?.geraet, u.art, u.daten, jetzt,
            )
            u.geraet to kennung
        }
        Sendeergebnis.Angenommen(zugestellt)
    }

    /**
     * Hebt den Zähler der Kennungen auf mindestens die Uhrzeit mal [Datenbank.KENNUNG_JE_MS], vor den ersten Nachrichten nach
     * dem Start: Kam die Datenbank aus einer Sicherung zurück, wiederholten sich sonst Kennungen, und die Geräte verwürfen
     * neue Nachrichten als schon gesehen. `ALTER TABLE` darf der Dienst nicht. Eine Zeile mit fester Kennung hebt den Zähler
     * auch, und er bleibt oben, wenn sie im selben Vorgang wieder verschwindet. Ohne Geräte gibt es nichts zu wiederholen.
     */
    internal fun kennungenHeben(jetzt: Long): Unit = db.transaktion { v ->
        val mindestens = jetzt * Datenbank.KENNUNG_JE_MS
        val hoechste = v.abfrage("SELECT COALESCE(MAX(kennung), 0) FROM nachrichten") { it.getLong(1) }.single()
        val ziel = v.abfrage("SELECT konto, nummer FROM geraete LIMIT 1") { it.getString(1) to it.getInt(2) }.singleOrNull()
        if (hoechste >= mindestens || ziel == null) return@transaktion
        v.aendern(
            "INSERT INTO nachrichten (kennung, konto, geraet, art, daten, eingang) VALUES (?, ?, ?, ?, ?, ?)",
            mindestens, ziel.first, ziel.second, 0, ByteArray(0), jetzt,
        )
        v.aendern("DELETE FROM nachrichten WHERE kennung = ?", mindestens)
    }

    /** Nachrichten im Postfach nach der Kennung [nach], älteste zuerst. */
    fun abholen(konto: String, geraet: Int, nach: Long, hoechstens: Int): List<Postfachnachricht> = db.transaktion { v ->
        v.abfrage(
            "SELECT kennung, absender, absender_geraet, art, daten, eingang FROM nachrichten " +
                "WHERE konto = ? AND geraet = ? AND kennung > ? ORDER BY kennung LIMIT $hoechstens",
            konto, geraet, nach,
        ) {
            val geraet = it.getInt(3).takeUnless { _ -> it.wasNull() }
            Postfachnachricht(it.getLong(1), it.getString(2), geraet, it.getInt(4), it.getBytes(5), it.getLong(6))
        }
    }

    /** Quittung: Die Nachricht ist beim Gerät angekommen und wird gelöscht. */
    fun quittieren(konto: String, geraet: Int, kennung: Long): Boolean = db.transaktion { v ->
        v.aendern("DELETE FROM nachrichten WHERE kennung = ? AND konto = ? AND geraet = ?", kennung, konto, geraet) > 0
    }

    /** Liegt die Nachricht noch unquittiert im Postfach? */
    fun offen(konto: String, geraet: Int, kennung: Long): Boolean = db.transaktion { v ->
        v.abfrage("SELECT 1 FROM nachrichten WHERE kennung = ? AND konto = ? AND geraet = ?", kennung, konto, geraet) { 1 }.isNotEmpty()
    }

    fun warteschlange(): Int = db.transaktion { v -> v.abfrage("SELECT COUNT(*) FROM nachrichten") { it.getInt(1) }.single() }

    // --- Kopplung ------------------------------------------------------------------------------------------

    /** Neue Kopplung eines neuen Geräts. Höchstens [KOPPLUNGEN_MAX] offene zugleich, sonst `false`. */
    fun kopplungAnlegen(kennung: ByteArray, zugang: ByteArray, jetzt: Long, gueltigBis: Long): Boolean = db.transaktion { v ->
        val offen = v.abfrage("SELECT COUNT(*) FROM kopplungen WHERE gueltig_bis >= ?", jetzt) { it.getInt(1) }.single()
        if (offen >= KOPPLUNGEN_MAX) return@transaktion false
        v.aendern("INSERT INTO kopplungen (kennung, zugang, gueltig_bis) VALUES (?, ?, ?)", sha256(kennung), sha256(zugang), gueltigBis)
        true
    }

    /**
     * Ein vorhandenes Gerät beantwortet die Kopplung: Das Konto bekommt die kleinste freie Gerätenummer, das neue
     * Gerät meldet sich mit dem Zugang an, den es beim Anlegen genannt hat. Liefert die Nummer oder `null`.
     */
    fun kopplungBeantworten(kennung: ByteArray, konto: String, antwort: ByteArray, jetzt: Long): Int? = db.transaktion { v ->
        val hash = sha256(kennung)
        val zugang = v.abfrage("SELECT zugang FROM kopplungen WHERE kennung = ? AND konto IS NULL AND gueltig_bis >= ? FOR UPDATE", hash, jetzt) {
            it.getBytes(1)
        }.singleOrNull() ?: return@transaktion null
        if (v.abfrage("SELECT 1 FROM konten WHERE kennung = ? FOR UPDATE", konto) { 1 }.isEmpty()) return@transaktion null
        val belegt = v.abfrage("SELECT nummer FROM geraete WHERE konto = ?", konto) { it.getInt(1) }.toSet()
        if (belegt.size >= GERAETE_MAX) return@transaktion null
        // Gerät 1 ist immer das Handy ([HANDY]), auch wenn die Nummer je frei wäre.
        val nummer = (HANDY + 1..127).first { it !in belegt }
        v.aendern(
            "INSERT INTO geraete (konto, nummer, zugang, registrierung, push, angelegt) VALUES (?, ?, ?, NULL, NULL, ?)",
            konto, nummer, zugang, jetzt,
        )
        v.aendern("UPDATE kopplungen SET konto = ?, geraet = ?, antwort = ? WHERE kennung = ?", konto, nummer, antwort, hash)
        nummer
    }

    /** Das neue Gerät holt die Antwort genau einmal ab. */
    fun kopplungAbholen(kennung: ByteArray, jetzt: Long): Kopplungsstand = db.transaktion { v ->
        val hash = sha256(kennung)
        val zeile = v.abfrage("SELECT konto, geraet, antwort FROM kopplungen WHERE kennung = ? AND gueltig_bis >= ? FOR UPDATE", hash, jetzt) {
            Kopplungsstand.Beantwortet(it.getString(1) ?: "", it.getInt(2), it.getBytes(3) ?: ByteArray(0))
        }.singleOrNull() ?: return@transaktion Kopplungsstand.Unbekannt
        if (zeile.konto.isEmpty()) return@transaktion Kopplungsstand.Offen
        v.aendern("DELETE FROM kopplungen WHERE kennung = ?", hash)
        zeile
    }

    // --- Mitmachen (Anfrage aus der App, Freigabe auf dem Handy des Eigentümers) --------------------------------

    /** Legt den öffentlichen Schlüssel für Anfragen ab. Nur das Konto, das einladen darf, sonst `false`. */
    fun anfrageschluesselSetzen(konto: String, schluessel: ByteArray): Boolean = db.transaktion { v ->
        v.aendern("UPDATE konten SET anfrageschluessel = ? WHERE kennung = ? AND einladen = TRUE", schluessel, konto) == 1
    }

    /** Setzt den Prüfwert des Mitmach-Worts (`null` nimmt ihn weg). Nur das Konto, das einladen darf, sonst `false`. */
    fun mitmachwortSetzen(konto: String, pruefwert: ByteArray?): Boolean = db.transaktion { v ->
        v.aendern("UPDATE konten SET mitmachwort = ? WHERE kennung = ? AND einladen = TRUE", pruefwert, konto) == 1
    }

    /** Prüfwert des Mitmach-Worts, `null`, solange keins gesetzt ist (dann kommt jede Anfrage durch). */
    fun mitmachwort(): ByteArray? = db.transaktion { v ->
        v.abfrage("SELECT mitmachwort FROM konten WHERE einladen = TRUE AND mitmachwort IS NOT NULL") { it.getBytes(1) }.firstOrNull()
    }

    /** Konto des Eigentümers und sein Schlüssel für Anfragen, `null`, solange er keinen abgelegt hat. */
    fun anfrageziel(): Pair<String, ByteArray>? = db.transaktion { v ->
        v.abfrage("SELECT kennung, anfrageschluessel FROM konten WHERE einladen = TRUE AND anfrageschluessel IS NOT NULL") {
            it.getString(1) to it.getBytes(2)
        }.firstOrNull()
    }

    /**
     * Neue Anfrage. Höchstens [ANFRAGEN_MAX] offene zugleich und [ANFRAGEN_JE_STUNDE] neue je Stunde, sonst `false`
     * (offenes Formular, Spam bleibt klein). Die [kennung] kennt nur das anfragende Handy, gespeichert als SHA-256.
     */
    fun anfrageAnlegen(kennung: ByteArray, daten: ByteArray, jetzt: Long, gueltigBis: Long): Boolean = db.transaktion { v ->
        val offen = v.abfrage("SELECT COUNT(*) FROM anfragen WHERE gueltig_bis >= ?", jetzt) { it.getInt(1) }.single()
        val stunde = v.abfrage("SELECT COUNT(*) FROM anfragen WHERE angelegt > ?", jetzt - STUNDE_MS) { it.getInt(1) }.single()
        if (offen >= ANFRAGEN_MAX || stunde >= ANFRAGEN_JE_STUNDE) return@transaktion false
        v.aendern(
            "INSERT INTO anfragen (kennung, daten, angelegt, gueltig_bis) VALUES (?, ?, ?, ?)",
            sha256(kennung), daten, jetzt, gueltigBis,
        )
        true
    }

    /** Offene, noch nicht beantwortete Anfragen, älteste zuerst. */
    fun anfragen(jetzt: Long): List<Anfrage> = db.transaktion { v ->
        v.abfrage("SELECT nummer, daten, angelegt FROM anfragen WHERE antwort IS NULL AND gueltig_bis >= ? ORDER BY nummer", jetzt) {
            Anfrage(it.getLong(1), it.getBytes(2), it.getLong(3))
        }
    }

    /** Antwort des Eigentümers (verschlüsselte Einladung). `false`, wenn die Anfrage nicht mehr offen ist. */
    fun anfrageBeantworten(nummer: Long, antwort: ByteArray, jetzt: Long, gueltigBis: Long): Boolean = db.transaktion { v ->
        v.aendern(
            "UPDATE anfragen SET antwort = ?, gueltig_bis = ? WHERE nummer = ? AND antwort IS NULL AND gueltig_bis >= ?",
            antwort, gueltigBis, nummer, jetzt,
        ) == 1
    }

    /** Lehnt ab: Die Anfrage ist weg, das anfragende Handy bekommt danach „unbekannt“. */
    fun anfrageAblehnen(nummer: Long): Boolean = db.transaktion { v ->
        v.aendern("DELETE FROM anfragen WHERE nummer = ? AND antwort IS NULL", nummer) == 1
    }

    /**
     * Das anfragende Handy holt die Antwort ab. Sie bleibt bis zum Ablauf (48 Stunden nach der Freigabe), damit eine
     * unterwegs verlorene Antwort nicht als Ablehnung endet. Die Einladung darin gilt ohnehin nur einmal.
     */
    fun anfrageAbholen(kennung: ByteArray, jetzt: Long): Anfragestand = db.transaktion { v ->
        val zeile = v.abfrage("SELECT antwort FROM anfragen WHERE kennung = ? AND gueltig_bis >= ?", sha256(kennung), jetzt) {
            Optional(it.getBytes(1))
        }.singleOrNull() ?: return@transaktion Anfragestand.Unbekannt
        val antwort = zeile.wert ?: return@transaktion Anfragestand.Offen
        Anfragestand.Beantwortet(antwort)
    }

    /** Push-Kennungen aller Geräte des Eigentümers (für den Weckruf bei einer neuen Anfrage). */
    fun eigentuemerPush(): List<Pair<Absender, String>> = db.transaktion { v ->
        v.abfrage(
            "SELECT g.konto, g.nummer, g.push FROM geraete g JOIN konten k ON k.kennung = g.konto WHERE k.einladen = TRUE AND g.push IS NOT NULL",
        ) { Absender(it.getString(1), it.getInt(2)) to it.getString(3) }
    }

    // --- Konto zurückholen per Link (Freigabe auf dem Handy des Eigentümers) --------------------------------------

    /**
     * Merkt einen verschickten Link, von ihm nur SHA-256 des Prüfwerts [link]. Liefert seine Nummer, `null`, wenn schon
     * [RUECKHOLUNGEN_MAX] offen sind.
     */
    fun rueckholungAnlegen(link: ByteArray, jetzt: Long, gueltigBis: Long): Long? = db.transaktion { v ->
        val offen = v.abfrage("SELECT COUNT(*) FROM rueckholungen WHERE antwort IS NULL AND gueltig_bis >= ?", jetzt) { it.getInt(1) }.single()
        if (offen >= RUECKHOLUNGEN_MAX) return@transaktion null
        val hash = sha256(link)
        v.aendern("INSERT INTO rueckholungen (link, angelegt, gueltig_bis) VALUES (?, ?, ?)", hash, jetzt, gueltigBis)
        v.abfrage("SELECT nummer FROM rueckholungen WHERE link = ?", hash) { it.getLong(1) }.single()
    }

    /**
     * Das neue Handy löst den Link ein, genau einmal, seine Anfrage wartet dann bis [gueltigBis]. Dieselbe [kennung]
     * noch einmal gilt als dieselbe Anfrage (die Antwort des Servers ging unterwegs verloren). Liefert, bis wann sie
     * gilt und ob sie neu ist, `null` für einen unbekannten, abgelaufenen, zurückgezogenen oder benutzten Link.
     */
    fun rueckholungEinloesen(link: ByteArray, kennung: ByteArray, daten: ByteArray, jetzt: Long, gueltigBis: Long): Pair<Long, Boolean>? =
        db.transaktion { v ->
            val hash = sha256(link)
            val zeile = v.abfrage("SELECT kennung, gueltig_bis FROM rueckholungen WHERE link = ? AND gueltig_bis >= ? FOR UPDATE", hash, jetzt) {
                it.getBytes(1) to it.getLong(2)
            }.singleOrNull() ?: return@transaktion null
            val gemerkt = sha256(kennung)
            if (zeile.first != null) return@transaktion if (zeile.first.contentEquals(gemerkt)) zeile.second to false else null
            v.aendern("UPDATE rueckholungen SET kennung = ?, daten = ?, eingang = ?, gueltig_bis = ? WHERE link = ?", gemerkt, daten, jetzt, gueltigBis, hash)
            gueltigBis to true
        }

    /** Eingelöste Links, die auf den Eigentümer warten, älteste zuerst. */
    fun rueckholungen(jetzt: Long): List<Rueckholanfrage> = db.transaktion { v ->
        v.abfrage(
            "SELECT nummer, daten, eingang FROM rueckholungen WHERE daten IS NOT NULL AND antwort IS NULL AND gueltig_bis >= ? ORDER BY nummer",
            jetzt,
        ) { Rueckholanfrage(it.getLong(1), it.getBytes(2), it.getLong(3)) }
    }

    /** Was aus einer Freigabe oder ihrem Zurücknehmen wurde. */
    enum class Freigabe { OK, UNBEKANNT, ZU_SPAET }

    /**
     * Freigabe des Eigentümers [von]: [antwort] ist die verschlüsselte Ersatzeinladung, [einladung] ihr Code. Beides gilt gleich
     * lang. [Freigabe.UNBEKANNT], wenn die Anfrage nicht (mehr) wartet oder es die Einladung nicht gibt,
     * [Freigabe.ZU_SPAET], wenn sie schon freigegeben ist.
     */
    fun rueckholungBeantworten(nummer: Long, antwort: ByteArray, einladung: ByteArray, von: String, jetzt: Long): Freigabe = db.transaktion { v ->
        val offen = v.abfrage(
            "SELECT antwort FROM rueckholungen WHERE nummer = ? AND daten IS NOT NULL AND gueltig_bis >= ? FOR UPDATE", nummer, jetzt,
        ) { it.getBytes(1) == null }.singleOrNull() ?: return@transaktion Freigabe.UNBEKANNT
        if (!offen) return@transaktion Freigabe.ZU_SPAET
        val hash = sha256(einladung)
        val bis = v.abfrage(
            "SELECT gueltig_bis FROM einladungen WHERE code = ? AND von = ? AND ersetzt IS NOT NULL AND gueltig_bis >= ?", hash, von, jetzt,
        ) { it.getLong(1) }.singleOrNull() ?: return@transaktion Freigabe.UNBEKANNT
        v.aendern("UPDATE rueckholungen SET antwort = ?, einladung = ?, gueltig_bis = ? WHERE nummer = ?", antwort, hash, bis, nummer)
        Freigabe.OK
    }

    /**
     * Zieht den Link zurück, lehnt seine Anfrage ab oder nimmt eine Freigabe samt Einladung zurück, solange sie niemand
     * eingelöst hat. Danach [Freigabe.ZU_SPAET], das Konto ist dann schon auf dem neuen Handy.
     */
    fun rueckholungLoeschen(nummer: Long): Freigabe = db.transaktion { v ->
        val zeile = v.abfrage("SELECT einladung FROM rueckholungen WHERE nummer = ? FOR UPDATE", nummer) { Optional(it.getBytes(1)) }.singleOrNull()
            ?: return@transaktion Freigabe.UNBEKANNT
        val einladung = zeile.wert
        if (einladung != null && v.aendern("DELETE FROM einladungen WHERE code = ?", einladung) == 0) return@transaktion Freigabe.ZU_SPAET
        v.aendern("DELETE FROM rueckholungen WHERE nummer = ?", nummer)
        Freigabe.OK
    }

    /** Das neue Handy holt die Freigabe ab, wie [anfrageAbholen]. */
    fun rueckholungAbholen(kennung: ByteArray, jetzt: Long): Anfragestand = db.transaktion { v ->
        val zeile = v.abfrage("SELECT antwort FROM rueckholungen WHERE kennung = ? AND gueltig_bis >= ?", sha256(kennung), jetzt) {
            Optional(it.getBytes(1))
        }.singleOrNull() ?: return@transaktion Anfragestand.Unbekannt
        zeile.wert?.let { Anfragestand.Beantwortet(it) } ?: Anfragestand.Offen
    }

    // --- Anhänge und Aufräumen -----------------------------------------------------------------------------

    fun anhangAnlegen(kennung: String, groesse: Long, jetzt: Long) = db.transaktion { v ->
        v.aendern("INSERT INTO anhaenge (kennung, groesse, angelegt) VALUES (?, ?, ?)", kennung, groesse, jetzt)
    }

    fun anhangBekannt(kennung: String): Boolean = db.transaktion { v ->
        v.abfrage("SELECT 1 FROM anhaenge WHERE kennung = ?", kennung) { 1 }.isNotEmpty()
    }

    /**
     * Löscht Abgelaufenes: Einladungen, Kopplungen, Anfragen und Rückholungen, Nachrichten und Anhänge nach [AUFBEWAHREN_MS], Geräte, die
     * nach einem Tag noch keine Schlüssel haben, Löschaufträge nach [ABMELDUNG_MS]. Liefert die Kennungen der gelöschten Anhänge (für die Dateien).
     */
    fun aufraeumen(jetzt: Long): List<String> = db.transaktion { v ->
        v.aendern("DELETE FROM einladungen WHERE gueltig_bis < ?", jetzt)
        v.aendern("DELETE FROM kopplungen WHERE gueltig_bis < ?", jetzt)
        v.aendern("DELETE FROM anfragen WHERE gueltig_bis < ?", jetzt)
        v.aendern("DELETE FROM rueckholungen WHERE gueltig_bis < ?", jetzt)
        v.aendern("DELETE FROM nachrichten WHERE eingang < ?", jetzt - AUFBEWAHREN_MS)
        v.aendern("DELETE FROM geraete WHERE registrierung IS NULL AND angelegt < ?", jetzt - TAG_MS)
        v.aendern("DELETE FROM abmeldungen WHERE angelegt < ?", jetzt - ABMELDUNG_MS)
        val alt = v.abfrage("SELECT kennung FROM anhaenge WHERE angelegt < ?", jetzt - AUFBEWAHREN_MS) { it.getString(1) }
        v.aendern("DELETE FROM anhaenge WHERE angelegt < ?", jetzt - AUFBEWAHREN_MS)
        alt
    }

    // --- Nach dem Zurückspielen einer Sicherung (seit M7c) ---------------------------------------------------

    /** Stand des Servers, leer, solange er nie aus einer Sicherung zurückgespielt wurde. */
    fun stand(): String = db.transaktion { v ->
        v.abfrage("SELECT stand FROM serverstand WHERE nummer = 1") { it.getString(1) }.singleOrNull() ?: ""
    }

    /**
     * Ändert sich, wenn ein Postfach verloren ging, weil ein neues Handy ein altes abgelöst hat oder der Server aus einer
     * Sicherung zurückgespielt wurde ([Datenbank.neuerStand]). Wem die Nachrichten darin
     * gehörten, weiß der Server nicht (Sealed Sender). Deshalb sieht jedes Handy nur, dass etwas verloren ging, und schickt
     * noch einmal, was ihm niemand bestätigt hat. Leer, solange das nie vorkam.
     */
    fun wechsel(): String = db.transaktion { v ->
        v.abfrage("SELECT stand FROM serverstand WHERE nummer = $WECHSEL") { it.getString(1) }.singleOrNull() ?: ""
    }

    /** Geräte mit Push-Kennung, um alle zu wecken. */
    fun allePush(): List<Pair<Absender, String>> = db.transaktion { v ->
        v.abfrage("SELECT konto, nummer, push FROM geraete WHERE push IS NOT NULL") { Absender(it.getString(1), it.getInt(2)) to it.getString(3) }
    }

    private class Optional<T>(val wert: T?)

    // --- Patchnotes-Feed ---------------------------------------------------------------------------------------

    /**
     * Legt die Patchnotes an oder ersetzt die zur selben Fassung. Sind Titel und Punkte unverändert, bleibt die alte
     * Zeit, damit ein erneutes Senden die Notiz nicht wieder nach oben holt. Es bleiben die neuesten [Feed.BEHALTEN].
     */
    fun feedMelden(n: Neuigkeit): Unit = db.transaktion { v ->
        val liste = ListSerializer(String.serializer())
        // Ein Schritt statt UPDATE und INSERT: zwei gleichzeitige Meldungen derselben Fassung scheitern nicht am
        // eindeutigen Schlüssel, und es zählt nicht, ob MariaDB geänderte oder gefundene Zeilen meldet. Eine
        // ersetzte Fassung behält ihre Nummer. zeit steht in der Zuweisung vorn: MariaDB wertet von links nach
        // rechts aus, der Vergleich muss die alten Werte sehen.
        v.aendern(
            "INSERT INTO neuigkeiten (projekt, version, titel, zeit, neu, besser, behoben) VALUES (?, ?, ?, ?, ?, ?, ?) " +
                "ON DUPLICATE KEY UPDATE " +
                "zeit = CASE WHEN titel = VALUES(titel) AND neu = VALUES(neu) AND besser = VALUES(besser) AND behoben = VALUES(behoben) " +
                "THEN zeit ELSE VALUES(zeit) END, " +
                "titel = VALUES(titel), neu = VALUES(neu), besser = VALUES(besser), behoben = VALUES(behoben)",
            n.projekt, n.version, n.titel, n.zeit, json.encodeToString(liste, n.neu), json.encodeToString(liste, n.besser),
            json.encodeToString(liste, n.behoben),
        )
        // Behalten werden die neuesten nach Zeit (bei gleicher Zeit nach Nummer), auch wenn ein Projekt ältere
        // Fassungen nachträgt: Die ältesten fliegen, nicht die zuletzt eingegangenen.
        val grenze = v.abfrage("SELECT zeit, nummer FROM neuigkeiten ORDER BY zeit DESC, nummer DESC LIMIT 1 OFFSET ${Feed.BEHALTEN}") {
            it.getLong(1) to it.getLong(2)
        }.firstOrNull()
        if (grenze != null) v.aendern("DELETE FROM neuigkeiten WHERE zeit < ? OR (zeit = ? AND nummer <= ?)", grenze.first, grenze.first, grenze.second)
    }

    /**
     * Neueste zuerst nach Zeit der Patchnotes, bei gleicher Zeit nach Nummer. Ab dem Eintrag [vor] (ohne ihn)
     * abwärts, höchstens [limit]. Ist [vor] nicht mehr da (gekappt), zählt die Nummer allein.
     */
    fun feed(vor: Long?, limit: Int, projekte: Set<String>): List<Neuigkeit> = db.transaktion { v ->
        val liste = ListSerializer(String.serializer())
        val bedingungen = mutableListOf<String>()
        val werte = mutableListOf<Any?>()
        if (vor != null) {
            val zeit = v.abfrage("SELECT zeit FROM neuigkeiten WHERE nummer = ?", vor) { it.getLong(1) }.firstOrNull()
            if (zeit != null) { bedingungen += "(zeit < ? OR (zeit = ? AND nummer < ?))"; werte.addAll(listOf(zeit, zeit, vor)) }
            else { bedingungen += "nummer < ?"; werte.add(vor) }
        }
        if (projekte.isNotEmpty()) {
            bedingungen += projekte.joinToString(",", "projekt IN (", ")") { "?" }
            werte.addAll(projekte)
        }
        val wo = if (bedingungen.isEmpty()) "" else "WHERE " + bedingungen.joinToString(" AND ")
        v.abfrage(
            "SELECT nummer, projekt, version, titel, zeit, neu, besser, behoben FROM neuigkeiten $wo ORDER BY zeit DESC, nummer DESC LIMIT $limit",
            *werte.toTypedArray(),
        ) {
            Neuigkeit(
                it.getLong(1), it.getString(2), it.getString(3), it.getString(4), it.getLong(5),
                json.decodeFromString(liste, it.getString(6)), json.decodeFromString(liste, it.getString(7)),
                json.decodeFromString(liste, it.getString(8)),
            )
        }
    }

    fun feedProjekte(): List<String> = db.transaktion { v ->
        v.abfrage("SELECT DISTINCT projekt FROM neuigkeiten ORDER BY projekt") { it.getString(1) }
    }

    companion object {
        const val EINMAL = 1
        const val EINMAL_KYBER = 2
        const val SIGNIERT = 3
        const val LETZTER_AUSWEG = 4

        /** Mehr einmalige Prekeys je Art nimmt der Server nicht an (das Gerät hält 100 vor). */
        const val VORRAT_MAX = 200
        const val GERAETE_MAX = 6

        /** Die Nummer des Handys: Mit ihr entsteht jedes Konto, gekoppelte Geräte zählen ab 2. */
        const val HANDY = 1
        const val ABMELDUNGEN_MAX = 20

        /** Offene Kopplungen aller zusammen. Je Netzadresse begrenzt vorher die [Kopplungsbremse]. */
        const val KOPPLUNGEN_MAX = 200
        const val ANFRAGEN_MAX = 20
        const val ANFRAGEN_JE_STUNDE = 10

        /** Offene Links zum Zurückholen eines Kontos zugleich. */
        const val RUECKHOLUNGEN_MAX = 20
        const val STUNDE_MS = 60L * 60 * 1000
        const val REGISTRIERUNG_MAX = 16380
        const val TAG_MS = 24L * 60 * 60 * 1000
        const val AUFBEWAHREN_MS = 30 * TAG_MS

        /** So lange wartet der Löschauftrag für einen abgemeldeten PC, der nicht mehr online war. */
        const val ABMELDUNG_MS = 365 * TAG_MS

        fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

        private fun Connection.geraetAnlegen(konto: String, nummer: Int, zugang: ByteArray, jetzt: Long) {
            aendern(
                "INSERT INTO geraete (konto, nummer, zugang, registrierung, push, angelegt) VALUES (?, ?, ?, NULL, NULL, ?)",
                konto, nummer, sha256(zugang), jetzt,
            )
        }

        private fun Connection.anzahl(konto: String, geraet: Int, art: Int): Int =
            abfrage("SELECT COUNT(*) FROM prekeys WHERE konto = ? AND geraet = ? AND art = ?", konto, geraet, art) { it.getInt(1) }.single()

        private fun Connection.vorhanden(konto: String, geraet: Int, art: Int, kennung: Int): Boolean =
            abfrage("SELECT 1 FROM prekeys WHERE konto = ? AND geraet = ? AND art = ? AND kennung = ?", konto, geraet, art, kennung) { 1 }.isNotEmpty()

        /** Legt einen Prekey ab, ein gleicher von einem wiederholten Hochladen wird ersetzt. */
        private fun Connection.prekey(konto: String, geraet: Int, art: Int, p: OeffentlicherPrekey) {
            aendern("DELETE FROM prekeys WHERE konto = ? AND geraet = ? AND art = ? AND kennung = ?", konto, geraet, art, p.kennung)
            aendern(
                "INSERT INTO prekeys (konto, geraet, art, kennung, schluessel, signatur) VALUES (?, ?, ?, ?, ?, ?)",
                konto, geraet, art, p.kennung, p.schluessel, p.signatur,
            )
        }

        private fun Connection.ersterPrekey(konto: String, geraet: Int, art: Int, verbrauchen: Boolean): OeffentlicherPrekey? {
            val p = abfrage(
                "SELECT kennung, schluessel, signatur FROM prekeys WHERE konto = ? AND geraet = ? AND art = ? ORDER BY kennung LIMIT 1 FOR UPDATE",
                konto, geraet, art,
            ) { OeffentlicherPrekey(it.getInt(1), it.getBytes(2), it.getBytes(3)) }.singleOrNull() ?: return null
            if (verbrauchen) {
                aendern("DELETE FROM prekeys WHERE konto = ? AND geraet = ? AND art = ? AND kennung = ?", konto, geraet, art, p.kennung)
            }
            return p
        }

        private fun PreparedStatement.binden(werte: Array<out Any?>) {
            werte.forEachIndexed { i, wert ->
                when (wert) {
                    null -> setNull(i + 1, Types.NULL)
                    is String -> setString(i + 1, wert)
                    is Int -> setInt(i + 1, wert)
                    is Long -> setLong(i + 1, wert)
                    is Boolean -> setBoolean(i + 1, wert)
                    is ByteArray -> setBytes(i + 1, wert)
                    else -> error("Typ nicht vorgesehen")
                }
            }
        }

        internal fun <T> Connection.abfrage(sql: String, vararg werte: Any?, zeile: (ResultSet) -> T): List<T> =
            prepareStatement(sql).use { a ->
                a.binden(werte)
                a.executeQuery().use { r -> buildList { while (r.next()) add(zeile(r)) } }
            }

        internal fun Connection.aendern(sql: String, vararg werte: Any?): Int =
            prepareStatement(sql).use { a ->
                a.binden(werte)
                a.executeUpdate()
            }

        /** Neuer Wert für [wechsel], in der Tabelle `serverstand` eine eigene Zeile neben dem Stand. */
        internal fun wechselSetzen(v: Connection) {
            val neu = UUID.randomUUID().toString()
            if (v.aendern("UPDATE serverstand SET stand = ? WHERE nummer = $WECHSEL", neu) == 0) {
                v.aendern("INSERT INTO serverstand (nummer, stand, geaendert) VALUES ($WECHSEL, ?, 0)", neu)
            }
        }

        private const val WECHSEL = 2

        private fun Connection.einfuegen(sql: String, vararg werte: Any?): Long =
            prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).use { a ->
                a.binden(werte)
                a.executeUpdate()
                a.generatedKeys.use { if (it.next()) it.getLong(1) else error("Keine Kennung") }
            }
    }
}
