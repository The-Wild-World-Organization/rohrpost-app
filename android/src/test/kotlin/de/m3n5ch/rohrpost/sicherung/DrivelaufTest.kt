package de.m3n5ch.rohrpost.sicherung

import de.m3n5ch.rohrpost.kern.Drivestand
import de.m3n5ch.rohrpost.sicherung.drive.Antwort
import de.m3n5ch.rohrpost.sicherung.drive.Driveapi
import de.m3n5ch.rohrpost.sicherung.drive.Drivedatei
import de.m3n5ch.rohrpost.sicherung.drive.Drivelauf
import de.m3n5ch.rohrpost.sicherung.drive.Drivenetz
import de.m3n5ch.rohrpost.sicherung.drive.Drivequelle
import de.m3n5ch.rohrpost.sicherung.drive.Drivezeiten
import de.m3n5ch.rohrpost.sicherung.drive.Laufergebnis
import de.m3n5ch.rohrpost.sicherung.drive.zumHolen
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URLDecoder
import java.nio.file.Files
import java.security.MessageDigest
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ein Lauf der Sicherung nach Drive gegen ein nachgestelltes Drive. Alles synthetisch. */
class DrivelaufTest {
    /** So viel von Drive v3, wie [Driveapi] braucht. */
    private class Drive : Drivenetz {
        class Datei(val id: String, val name: String, val merkmale: JsonObject, val erstellt: String, var inhalt: ByteArray, val ordner: String)
        private class Sitzung(val angaben: JsonObject, val laenge: Long) {
            val daten = ByteArrayOutputStream()
        }

        val dateien = mutableListOf<Datei>()
        private val sitzungen = mutableMapOf<String, Sitzung>()
        private var zaehler = 0
        var ordner: String? = null

        /** Nach so vielen Stücken reißt die Leitung. */
        var stueckeBisAbriss = Int.MAX_VALUE
        var verfaelschen = false
        var voll = false
        var begonnen = 0

        /** Antwort auf das nächste Stück, danach geht es normal weiter. */
        var naechstesStueck: Antwort? = null

        /** So viele Uploads nimmt Google ganz an, schließt sie aber nie ab. */
        var haengend = 0
        var token = "geheim"

        fun sitzungenVergessen() = sitzungen.clear()

        override fun anfrage(methode: String, adresse: String, kopf: Map<String, String>, koerper: ByteArray?, laenge: Int): Antwort {
            assertTrue(adresse.startsWith("https://www.googleapis.com/"))
            if (kopf["Authorization"] != "Bearer $token") return Antwort(401)
            return when {
                methode == "POST" && "/upload/" in adresse -> {
                    if (voll) return Antwort(403, text = """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
                    val s = "https://www.googleapis.com/upload/sitzung/${++zaehler}"
                    sitzungen[s] = Sitzung(json(koerper!!), kopf.getValue("X-Upload-Content-Length").toLong())
                    begonnen++
                    Antwort(200, mapOf("location" to s))
                }
                methode == "PUT" -> stueck(adresse, kopf.getValue("Content-Range"), koerper!!, laenge)
                methode == "POST" -> {
                    ordner = "ordner${++zaehler}"
                    Antwort(200, text = """{"id":"$ordner"}""")
                }
                methode == "DELETE" -> {
                    dateien.removeAll { it.id == adresse.substringAfterLast('/') }
                    Antwort(204)
                }
                "mimeType" in URLDecoder.decode(adresse, "UTF-8") ->
                    Antwort(200, text = if (ordner == null) """{"files":[]}""" else """{"files":[{"id":"$ordner"}]}""")
                else -> Antwort(
                    200,
                    text = dateien.filter { "in parents" !in URLDecoder.decode(adresse, "UTF-8") || it.ordner == ordner }.joinToString(",", """{"files":[""", "]}") {
                        """{"id":"${it.id}","size":"${it.inhalt.size}","md5Checksum":"${md5(it.inhalt)}",""" +
                            """"createdTime":"${it.erstellt}","appProperties":${it.merkmale}}"""
                    },
                )
            }
        }

        private fun stueck(adresse: String, bereich: String, koerper: ByteArray, laenge: Int): Antwort {
            val s = sitzungen[adresse] ?: return Antwort(404)
            if (!bereich.startsWith("bytes */")) {
                if (stueckeBisAbriss-- <= 0) throw IOException("Leitung weg")
                naechstesStueck?.let { return it.also { naechstesStueck = null } }
                assertEquals("bytes ${s.daten.size()}-${s.daten.size() + laenge - 1}/${s.laenge}", bereich)
                s.daten.write(koerper, 0, laenge)
            }
            val haengt = s.daten.size() >= s.laenge && haengend > 0
            if (s.daten.size() < s.laenge || haengt) {
                return Antwort(308, if (s.daten.size() == 0) emptyMap() else mapOf("range" to "bytes=0-${s.daten.size() - 1}"))
            }
            val inhalt = s.daten.toByteArray()
            if (verfaelschen) inhalt[0] = (inhalt[0] + 1).toByte()
            val name = s.angaben.getValue("name").jsonPrimitive.content
            val merkmale = s.angaben.getValue("appProperties").jsonObject
            val eltern = (s.angaben["parents"] as JsonArray).jsonArray.single().jsonPrimitive.content
            assertEquals(ordner, eltern)
            val d = Datei("d${++zaehler}", name, merkmale, "2027-%06d".format(zaehler), inhalt, eltern)
            dateien += d
            sitzungen.remove(adresse)
            return Antwort(200, text = """{"id":"${d.id}","size":"${inhalt.size}","md5Checksum":"${md5(inhalt)}"}""")
        }

        override fun laden(adresse: String, kopf: Map<String, String>, ziel: OutputStream, gelesen: (Long) -> Unit): Int {
            if (kopf["Authorization"] != "Bearer $token") return 401
            val d = dateien.find { it.id == adresse.substringAfterLast('/').substringBefore('?') } ?: return 404
            ziel.write(d.inhalt)
            return 200
        }

        private fun json(b: ByteArray) = Json.parseToJsonElement(b.decodeToString()).jsonObject

        private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }
    }

    private class Quelle(override var konto: String = "konto") : Drivequelle {
        var jetzt = Drivestand(an = true, eingeschaltet = 1_000)
        var gross = 10_000L
        var klein = 1_000L
        var gebaut = mutableListOf<Set<String>>()
        var bauenScheitert = false

        override fun stand() = jetzt
        override fun aendern(aenderung: (Drivestand) -> Drivestand) {
            jetzt = aenderung(jetzt)
        }

        override fun groesse(ohne: Set<String>) = klein
        override fun bauen(ziel: File, ohne: Set<String>, pruefen: () -> Unit): Set<String> {
            if (bauenScheitert) {
                ziel.writeBytes(ByteArray(500))
                throw IOException("Speicher voll")
            }
            pruefen()
            gebaut += ohne
            ziel.writeBytes(ByteArray((if (ohne.isEmpty()) gross else klein).toInt()) { (it + gebaut.size).toByte() })
            return setOf("summe${gebaut.size}")
        }
    }

    private val drive = Drive()
    private val quelle = Quelle()
    private val ordner = Files.createTempDirectory("drive").toFile()
    private val datei = File(ordner, "upload.rohrpost")
    private var uhr = 1_000_000_000L
    private var abbrechenNach = Int.MAX_VALUE

    @AfterTest
    fun aufraeumen() {
        ordner.deleteRecursively()
    }

    private fun lauf(q: Quelle = quelle, frisch: Boolean = false, nach: Long = TAG): Laufergebnis {
        uhr += nach
        var gefragt = 0
        return Drivelauf(
            Driveapi(drive, "geheim"), q, datei, { uhr }, { gefragt++ >= abbrechenNach }, stueckgroesse = 1_024,
            frisch = frisch,
        ).laufen()
    }

    @Test
    fun erstGrossDannKleinDannNachVierWochenWiederGross() {
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
        assertEquals(uhr, quelle.jetzt.bestaetigt)
        assertEquals(uhr, quelle.jetzt.grossZeit)
        assertEquals(setOf("summe1"), quelle.jetzt.grossSummen)
        assertFalse(datei.exists())
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
        assertEquals(listOf(emptySet(), setOf("summe1")), quelle.gebaut.toList())
        assertEquals(setOf("summe1"), quelle.jetzt.grossSummen)
        uhr += 28 * TAG
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
        assertEquals(emptySet(), quelle.gebaut.last())
        assertEquals(listOf("gross", "klein", "gross"), drive.dateien.map { it.name.split('-')[1] })
    }

    @Test
    fun jeArtBleibenZweiUndNichtsWirdUeberschrieben() {
        repeat(5) { lauf() }
        assertEquals(listOf("gross", "klein", "klein"), drive.dateien.map { it.name.split('-')[1] })
        assertEquals(3, drive.dateien.map { it.id }.distinct().size)
    }

    @Test
    fun zuVielFuerKleinOderGrosseWegHeisstGross() {
        lauf()
        quelle.klein = 600_000_000L
        // Nur die Auskunft ist groß, gebaut wird wenig.
        quelle.gross = 10_000
        lauf()
        assertEquals(emptySet(), quelle.gebaut.last())
        quelle.klein = 1_000
        drive.dateien.clear()
        lauf()
        assertEquals(emptySet(), quelle.gebaut.last())
    }

    @Test
    fun abbruchDurchAndroidGehtBeimNaechstenLaufWeiter() {
        abbrechenNach = 3
        assertEquals(Laufergebnis.UNTERBROCHEN, lauf())
        assertNotNull(quelle.jetzt.offen)
        assertEquals(0, quelle.jetzt.bestaetigt)
        val begonnen = uhr
        abbrechenNach = Int.MAX_VALUE
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
        assertEquals(1, drive.begonnen)
        assertEquals(1, quelle.gebaut.size)
        // Bestätigt ist der Stand vom Bau, nicht vom Ende des Uploads.
        assertEquals(begonnen, quelle.jetzt.bestaetigt)
        assertEquals(10_000, drive.dateien.single().inhalt.size)
    }

    @Test
    fun netzWegBehaeltDieSitzungAbgelaufeneBeginntNeu() {
        drive.stueckeBisAbriss = 2
        assertEquals(Laufergebnis.GESCHEITERT, lauf())
        assertNotNull(quelle.jetzt.offen)
        drive.stueckeBisAbriss = Int.MAX_VALUE
        drive.sitzungenVergessen()
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
        assertEquals(2, drive.begonnen)
        assertNull(quelle.jetzt.offen)
    }

    @Test
    fun falschePruefsummeGiltNichtUndNimmtNichtsWeg() {
        lauf()
        val gut = drive.dateien.single()
        val stand = quelle.jetzt.bestaetigt
        drive.verfaelschen = true
        assertEquals(Laufergebnis.GESCHEITERT, lauf())
        assertEquals(stand, quelle.jetzt.bestaetigt)
        assertContentEquals(gut.inhalt, drive.dateien.single().inhalt)
    }

    @Test
    fun vollerSpeicherWirdGenannt() {
        drive.voll = true
        assertEquals(Laufergebnis.VOLL, lauf())
    }

    @Test
    fun dateienFremderKontenBleibenDieDesAltenHandysGehenSpaet() {
        val andere = Quelle("anderes")
        lauf(andere)
        lauf()
        // Neues Handy desselben Kontos.
        val neu = Quelle().apply { jetzt = Drivestand(an = true, eingeschaltet = 2_000) }
        lauf(neu)
        assertEquals(3, drive.dateien.size)
        uhr += 28 * TAG
        lauf(neu)
        assertEquals(3, drive.dateien.size)
        assertEquals(listOf("anderes", "konto", "konto"), drive.dateien.map { it.merkmale.getValue("konto").jsonPrimitive.content })
        assertTrue(drive.dateien.drop(1).all { it.merkmale.getValue("geraet").jsonPrimitive.content == "2000" })
    }

    private fun vonGeraet(nummer: Long) = drive.dateien.filter { it.merkmale.getValue("geraet").jsonPrimitive.content == "$nummer" }

    @Test
    fun altesHandyLoeschtNieDieDateienDesNeuen() {
        val neu = Quelle().apply { jetzt = Drivestand(an = true, eingeschaltet = 2_000) }
        lauf()
        lauf(neu)
        val vomNeuen = vonGeraet(2_000).single().id
        uhr += 28 * TAG
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
        assertEquals(2, vonGeraet(1_000).size)
        assertEquals(vomNeuen, vonGeraet(2_000).single().id)
    }

    @Test
    fun dateienDesAltenHandysBleibenVierzehnTage() {
        lauf()
        val seit = uhr
        // Viel Neues: Das neue Handy lädt jede Nacht eine große Datei hoch.
        val neu = Quelle().apply { jetzt = Drivestand(an = true, eingeschaltet = seit); klein = 600_000_000L }
        repeat(13) { lauf(neu) }
        assertEquals(1, vonGeraet(1_000).size)
        lauf(neu)
        assertEquals(0, vonGeraet(1_000).size)
        assertEquals(2, vonGeraet(seit).size)
    }

    @Test
    fun fehltGenauDieGrosseDateiDerKleinenWirdEsWiederGross() {
        lauf()
        uhr += 28 * TAG
        lauf()
        assertEquals(drive.dateien.last().id, quelle.jetzt.grossId)
        drive.dateien.removeAt(1)
        lauf()
        assertEquals(emptySet(), quelle.gebaut.last())
    }

    @Test
    fun gescheiterterBauOderBeginnLaesstKeineDateiLiegen() {
        quelle.bauenScheitert = true
        assertEquals(Laufergebnis.GESCHEITERT, lauf())
        assertFalse(datei.exists())
        quelle.bauenScheitert = false
        drive.voll = true
        assertEquals(Laufergebnis.VOLL, lauf())
        assertFalse(datei.exists())
    }

    @Test
    fun abgelehnteSitzungBeginntNeuZuVieleAnfragenNicht() {
        drive.naechstesStueck = Antwort(429)
        assertEquals(Laufergebnis.GESCHEITERT, lauf())
        drive.naechstesStueck = Antwort(403, text = """{"error":{"errors":[{"reason":"userRateLimitExceeded"}]}}""")
        assertEquals(Laufergebnis.GESCHEITERT, lauf())
        assertEquals(1, drive.begonnen)
        drive.naechstesStueck = Antwort(400)
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
        assertEquals(2, drive.begonnen)
    }

    @Test
    fun sitzungDieNieFertigWirdBeginntNeu() {
        drive.haengend = 1
        assertEquals(Laufergebnis.GESCHEITERT, lauf())
        assertNull(quelle.jetzt.offen)
        assertFalse(datei.exists())
        drive.haengend = 0
        assertEquals(Laufergebnis.BESTAETIGT, lauf())
    }

    @Test
    fun abgelaufenerZugangWirdEinmalErneuert() {
        drive.token = "neu"
        val erneuert = mutableListOf<String>()
        val api = Driveapi(drive, "geheim") { erneuert += it; "neu" }
        assertEquals(Laufergebnis.BESTAETIGT, Drivelauf(api, quelle, datei, { uhr }, stueckgroesse = 1_024).laufen())
        assertEquals(listOf("geheim"), erneuert)
        val geholt = ByteArrayOutputStream()
        drive.token = "nochmal"
        Driveapi(drive, "neu") { "nochmal" }.laden(drive.dateien.single().id, geholt) {}
        assertContentEquals(drive.dateien.single().inhalt, geholt.toByteArray())
        val ohne = Driveapi(drive, "geheim") { null }
        assertEquals(Laufergebnis.ZUGANG, Drivelauf(ohne, quelle, datei, { uhr }).laufen())
    }

    @Test
    fun jetztSichertNachDemRestAuchDasNeueste() {
        abbrechenNach = 6
        assertEquals(Laufergebnis.UNTERBROCHEN, lauf())
        assertNotNull(quelle.jetzt.offen)
        abbrechenNach = Int.MAX_VALUE
        assertEquals(Laufergebnis.BESTAETIGT, lauf(frisch = true))
        assertEquals(uhr, quelle.jetzt.bestaetigt)
        assertEquals(listOf("gross", "klein"), drive.dateien.map { it.name.split('-')[1] })
        // Ohne Rest bleibt es bei einer Datei.
        assertEquals(Laufergebnis.BESTAETIGT, lauf(frisch = true))
        assertEquals(3, quelle.gebaut.size)
    }

    @Test
    fun abbruchSchonBeimBauenLaesstNichtsLiegen() {
        abbrechenNach = 0
        assertEquals(Laufergebnis.UNTERBROCHEN, lauf())
        assertEquals(0, drive.begonnen)
        assertFalse(datei.exists())
    }

    @Test
    fun umbenannterOrdnerVerdecktNichts() {
        lauf()
        drive.ordner = null
        assertEquals(1, Driveapi(drive, "geheim").dateien().size)
        lauf()
        assertEquals(setOf("summe1"), quelle.gebaut.last())
    }

    @Test
    fun holenNimmtJeHandyDieNeuesteUndDieNeuesteGrosse() {
        fun datei(id: String, erstellt: String, gross: Boolean, geraet: String, konto: String = "konto") =
            Drivedatei(id, 1, "", erstellt, gross, konto, geraet)
        val alle = listOf(
            datei("alt-gross", "2027-01-01T01:00:00Z", true, "1"),
            datei("alt-klein-1", "2027-01-02T01:00:00Z", false, "1"),
            datei("alt-klein-2", "2027-01-03T01:00:00Z", false, "1"),
            datei("neu-gross", "2027-01-04T01:00:00Z", true, "2"),
            datei("fremd", "2027-01-05T01:00:00Z", true, "3", konto = "anderes"),
        )
        assertEquals(listOf("neu-gross", "alt-klein-2", "alt-gross"), zumHolen(alle, "konto").map { it.id })
    }

    @Test
    fun meldungNachDreiTagenUndBeiFehlenderZustimmung() {
        val an = Drivestand(an = true, eingeschaltet = 10 * TAG)
        assertFalse(Drivezeiten.melden(Drivestand(), 100 * TAG))
        assertFalse(Drivezeiten.melden(an, 12 * TAG))
        assertTrue(Drivezeiten.melden(an, 13 * TAG))
        assertFalse(Drivezeiten.melden(an.copy(bestaetigt = 12 * TAG), 13 * TAG))
        assertFalse(Drivezeiten.melden(an.copy(gemeldet = 12 * TAG), 13 * TAG))
        assertTrue(Drivezeiten.melden(an.copy(bestaetigt = 12 * TAG, zustimmungFehlt = true), 13 * TAG))
    }

    @Test
    fun nachtsAbEinsUhr() {
        val berlin = TimeZone.getTimeZone("Europe/Berlin")
        // 02.01.2027 00:30 MEZ und 01:30 MEZ
        val halbEins = 1_798_846_200_000L
        assertEquals(30 * 60_000L, Drivezeiten.bisNachts(halbEins, berlin))
        assertEquals(TAG - 30 * 60_000L, Drivezeiten.bisNachts(halbEins + 60 * 60_000L, berlin))
    }

    private companion object {
        const val TAG = 24L * 60 * 60 * 1000
    }
}
