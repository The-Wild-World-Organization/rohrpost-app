package de.m3n5ch.rohrpost.desktop.anruf

import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Iceserver
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val KONTO = "5c1d2e3f-0000-4000-8000-000000000001"

private class ErsatzKern : RingRtcKern {
    val zeilen = ConcurrentLinkedQueue<String>()
    val aufrufe = CopyOnWriteArrayList<String>()
    override fun naechstes(): String? = zeilen.poll()
    override fun neuerAnruf(peer: String, video: Boolean, eigenesGeraet: Int): Long { aufrufe += "neu $peer $video $eigenesGeraet"; return 77L }
    override fun weiter(anruf: Long, ipVerbergen: Boolean, server: List<String>, sparsam: Boolean) { aufrufe += "weiter $anruf $ipVerbergen ${server.joinToString("|")}" }
    override fun annehmen(anruf: Long) { aufrufe += "annehmen $anruf" }
    override fun uebergehen(anruf: Long) { aufrufe += "uebergehen $anruf" }
    override fun auflegen() { aufrufe += "auflegen" }
    override fun gesendet(anruf: Long) { aufrufe += "gesendet $anruf" }
    override fun sendenFehlgeschlagen(anruf: Long) { aufrufe += "fehlgeschlagen $anruf" }
    override fun angebotErhalten(peer: String, vonGeraet: Int, anGeraet: Int, alterSek: Long, anruf: Long, video: Boolean, daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray) {
        aufrufe += "angebot $peer $vonGeraet $anGeraet $alterSek $anruf $video ${daten.size} ${absenderSchluessel.size} ${empfaengerSchluessel.size}"
    }
    override fun antwortErhalten(peer: String, vonGeraet: Int, anruf: Long, daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray) { aufrufe += "antwort $anruf" }
    override fun iceErhalten(peer: String, vonGeraet: Int, anruf: Long, kandidaten: List<ByteArray>) { aufrufe += "ice $anruf ${kandidaten.size}" }
    override fun auflegenErhalten(peer: String, vonGeraet: Int, anruf: Long, art: Int, geraetDesAuflegens: Int) { aufrufe += "auflegenErhalten $art $geraetDesAuflegens" }
    override fun besetztErhalten(peer: String, vonGeraet: Int, anruf: Long) { aufrufe += "besetzt $anruf" }
    override fun tonSenden(an: Boolean) { aufrufe += "ton $an" }
    override fun bildSenden(an: Boolean) { aufrufe += "bild $an" }
    @Volatile var bild: IntArray? = null
    @Volatile var bildFehler = false
    override fun bildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? = bild.also {
        if (bildFehler) error("kaputt")
        if (it != null) { bild = null; puffer.fill(7, 0, it[0] * it[1] * 4) }
    }
    override fun close() { aufrufe += "close" }
    @Volatile var hatKamera = true
    override fun kameraStarten(breite: Int, hoehe: Int, bilderJeSekunde: Int, nummer: Int): Boolean {
        if (hatKamera) aufrufe += "kamera start $breite $hoehe $bilderJeSekunde" + if (nummer != 0) " nr $nummer" else ""
        return hatKamera
    }
    @Volatile var kameraliste: List<Kamerainfo>? = null
    override fun kameras(): List<Kamerainfo>? = kameraliste
    @Volatile var mikrofone: Tonliste? = null
    @Volatile var lautsprecher: Tonliste? = null
    override fun tongeraete(mikrofon: Boolean): Tonliste? = if (mikrofon) mikrofone else lautsprecher
    override fun tongeraetWaehlen(mikrofon: Boolean, kennung: String, anfrage: Int) {
        aufrufe += "tonwahl ${if (mikrofon) "mik" else "laut"} $kennung $anfrage"
    }
    override fun kameraAnhalten() { aufrufe += "kamera stop" }
    @Volatile var eigenesBild: IntArray? = null
    override fun eigenesBildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? = eigenesBild.also { eigenesBild = null }
}

private class ErsatzLeitung(var turn: List<Iceserver> = listOf(Iceserver(listOf("stun:x", "turn:t:3478"), "u", "k")), var klappt: Boolean = true) : Leitung {
    override val eigenesGeraet = 2
    override val eigeneIdentitaet = ByteArray(33) { if (it == 0) 5 else 1 }
    val gesendet = CopyOnWriteArrayList<Pair<String, Anrufsignal>>()
    override fun senden(konto: String, signal: Anrufsignal, fertig: (Boolean) -> Unit) { gesendet += konto to signal; fertig(klappt) }
    override fun turn(): List<Iceserver> = turn
    val vermerke = CopyOnWriteArrayList<String>()
    override fun vermerken(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long, video: Boolean, zeit: Long) {
        vermerke += "$konto ${if (eingehend) "ein" else "aus"} $ausgang ${if (dauerMs > 0) "dauer" else "0"} $video"
    }
}

class TelefonTest {
    private fun warten(bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 5_000
        while (!bedingung()) {
            check(System.currentTimeMillis() < ende) { "Zeit abgelaufen" }
            Thread.sleep(10)
        }
    }

    private val log = CopyOnWriteArrayList<String>()

    private fun mitTelefon(
        leitung: ErsatzLeitung = ErsatzLeitung(),
        kern: ErsatzKern = ErsatzKern(),
        wahl: Geraetewahl = SpeicherWahl(),
        waechterMs: Long = 3_000,
        pruefung: (Telefon, ErsatzKern, ErsatzLeitung) -> Unit,
    ) {
        Telefon(kern, leitung, nachwirkMs = 50, bericht = { n, w -> log += listOfNotNull(n, w).joinToString(" ") }, waechterMs = waechterMs, wahl = wahl)
            .use { pruefung(it, kern, leitung) }
    }

    @Test
    fun kameraAnUndAus_mitLogUndVorschau_ausNachDemAnruf() = mitTelefon { t, kern, _ ->
        val eigene = CopyOnWriteArrayList<Videobild>()
        t.beiEigenemBild = { eigene += it }
        t.anrufen(KONTO)
        warten { kern.aufrufe.any { it.startsWith("neu") } }
        t.kamera(true)
        warten { t.stand?.kameraAn == true }
        assertEquals(listOf("kamera start 1280 720 30", "bild true"), kern.aufrufe.filter { it.startsWith("kamera") || it.startsWith("bild") })
        kern.zeilen += "CAMERA	STARTED	1280	720	30	NV12"
        kern.eigenesBild = intArrayOf(4, 2)
        warten { eigene.isNotEmpty() && log.contains("KAMERA_STARTED 1280 720 30 NV12") }
        assertEquals(4, eigene.first().breite)
        assertTrue(log.contains("KAMERA_AN"))
        // Beim Verbinden meldet das Telefon die laufende Kamera noch einmal.
        kern.zeilen += "STATE\t$KONTO\t77\tconnected"
        warten { kern.aufrufe.count { it == "bild true" } == 2 }
        kern.zeilen += "SENDER_STATUS\tvideo\t1\tsent"
        warten { log.contains("ANRUF_EIGENES_BILD an gemeldet") }
        t.kamera(false)
        warten { t.stand?.kameraAn == false }
        assertTrue(kern.aufrufe.containsAll(listOf("bild false", "kamera stop")))
        // Wieder an, dann endet der Anruf: Die Kamera geht von selbst aus.
        t.kamera(true)
        warten { t.stand?.kameraAn == true }
        kern.zeilen += "STATE	$KONTO	77	ended	RemoteHangup"
        warten { kern.aufrufe.count { it == "kamera stop" } == 2 }
    }

    @Test
    fun zweimalSchliessenSchadetNichtUndEinAnrufIstErkennbar() = mitTelefon { t, kern, _ ->
        assertFalse(t.imAnruf)
        t.anrufen(KONTO)
        warten { t.imAnruf }
        // Eine Zeile zum Anruf zählt erst, wenn der Kern ihn angelegt hat.
        warten { kern.aufrufe.any { it.startsWith("neu") } }
        kern.zeilen += "STATE\t$KONTO\t77\tended\tRemoteHangup"
        warten { !t.imAnruf }
        t.close()
        t.close()
        assertEquals(1, kern.aufrufe.count { it == "close" })
    }

    @Test
    fun waechterMeldetBildImmerWieder_undStartetStehendeKameraNeu() {
        val kern = ErsatzKern()
        Telefon(kern, ErsatzLeitung(), nachwirkMs = 50, bericht = { n, w -> log += listOfNotNull(n, w).joinToString(" ") }, waechterMs = 100, stillstandMs = 400).use { t ->
            t.anrufen(KONTO)
            warten { kern.aufrufe.any { it.startsWith("neu") } }
            t.kamera(true) // vor dem Verbinden: noch keine Wiederholung
            warten { t.stand?.kameraAn == true }
            Thread.sleep(250)
            assertEquals(1, kern.aufrufe.count { it == "bild true" })
            kern.zeilen += "STATE\t$KONTO\t77\tconnected"
            kern.zeilen += "CAMERA\tFIRST_FRAME\t1280\t720"
            warten { kern.aufrufe.count { it == "bild true" } >= 4 }
            // Kommen keine neuen Bilder, startet der Wächter die Kamera neu.
            warten { log.any { it.startsWith("KAMERA_STEHT") } }
            // Der Wächter startet weiter neu, solange keine Bilder kommen, daher mindestens zweimal.
            warten { kern.aufrufe.count { it.startsWith("kamera start") } >= 2 }
            assertTrue(kern.aufrufe.contains("kamera stop"))
            assertEquals(true, t.stand?.kameraAn)
        }
    }

    @Test
    fun kameraOhneUnterstuetzungBleibtAus() = mitTelefon { t, kern, _ ->
        kern.hatKamera = false
        t.anrufen(KONTO)
        warten { kern.aufrufe.any { it.startsWith("neu") } }
        t.kamera(true)
        warten { log.contains("KAMERA_FEHLT_IM_KERN") }
        warten { kern.aufrufe.contains("bild false") }
        assertEquals(false, t.stand?.kameraAn)
        assertEquals(Anrufphase.WAEHLT, t.stand?.phase)
    }

    @Test
    fun kameraFehlerRaeumtAuf() = mitTelefon { t, kern, _ ->
        t.anrufen(KONTO)
        warten { kern.aufrufe.any { it.startsWith("neu") } }
        t.kamera(true)
        warten { t.stand?.kameraAn == true }
        kern.zeilen += "CAMERA	ERROR	open	OpenDevice"
        warten { t.stand?.kameraAn == false }
        assertTrue(log.contains("KAMERA_ERROR open OpenDevice"))
        assertTrue(kern.aufrufe.contains("kamera stop"))
    }

    @Test
    fun ausgehenderAnrufBisZumEnde() = mitTelefon { t, kern, leitung ->
        t.anrufen(KONTO)
        warten { kern.aufrufe.contains("neu $KONTO false 2") }
        assertEquals(Anrufphase.WAEHLT, t.stand?.phase)
        // Nur TURN, mit Zugang; der Server aus der Leitung hat auch eine stun:-Adresse, die bleibt draußen.
        kern.zeilen += "STATE\t$KONTO\t77\toutgoing"
        warten { kern.aufrufe.any { it.startsWith("weiter 77 true ") } }
        assertEquals("weiter 77 true u\u0001k\u0001\u0001turn:t:3478", kern.aufrufe.first { it.startsWith("weiter") })

        // Angebot an alle Geräte, danach Rückmeldung, dass es hinausging.
        kern.zeilen += "OFFER\t$KONTO\t-1\t77\t0\t0102"
        warten { kern.aufrufe.contains("gesendet 77") }
        val angebot = leitung.gesendet.single().second
        assertEquals(Anrufart.ANGEBOT, angebot.art)
        assertEquals(77L, angebot.anruf)
        assertNull(angebot.ziel)
        assertEquals(false, angebot.video)

        kern.zeilen += "STATE\t$KONTO\t77\tringing"
        warten { t.stand?.phase == Anrufphase.KLINGELT_DORT }
        kern.zeilen += "STATE\t$KONTO\t77\tconnected"
        warten { t.stand?.phase == Anrufphase.LAEUFT }
        Thread.sleep(20)
        kern.zeilen += "STATE\t$KONTO\t77\tended\tRemoteHangup"
        warten { t.stand?.phase == Anrufphase.VORBEI }
        assertEquals("Aufgelegt", t.stand?.grund)
        kern.zeilen += "STATE\t$KONTO\t77\tconcluded"
        warten { t.stand == null }
        // Im Verlauf genau ein Vermerk, wie am Handy.
        warten { leitung.vermerke.isNotEmpty() }
        Thread.sleep(50)
        assertEquals(listOf("$KONTO aus GESPROCHEN dauer false"), leitung.vermerke)
        assertTrue(log.contains("ANRUF_VERMERKT GESPROCHEN"))
    }

    @Test
    fun eingehendeAnrufeImVerlauf() = mitTelefon { t, kern, leitung ->
        // Aufgelegt, bevor hier jemand annahm: verpasst.
        kern.zeilen += "STATE\t$KONTO\t5\tincoming\t1"
        warten { t.stand?.phase == Anrufphase.KLINGELT_HIER }
        kern.zeilen += "STATE\t$KONTO\t5\tended\tRemoteHangup"
        kern.zeilen += "STATE\t$KONTO\t5\tconcluded"
        warten { leitung.vermerke.size == 1 }
        assertEquals("$KONTO ein VERPASST 0 true", leitung.vermerke[0])
        warten { t.stand == null }

        // Hier abgelehnt.
        kern.zeilen += "STATE\t$KONTO\t6\tincoming\t0"
        warten { t.stand?.phase == Anrufphase.KLINGELT_HIER }
        kern.zeilen += "STATE\t$KONTO\t6\tended\tLocalHangup"
        kern.zeilen += "STATE\t$KONTO\t6\tconcluded"
        warten { leitung.vermerke.size == 2 }
        assertEquals("$KONTO ein ABGELEHNT 0 false", leitung.vermerke[1])
        warten { t.stand == null }

        // Am Handy angenommen: hier kein Vermerk.
        kern.zeilen += "STATE\t$KONTO\t7\tincoming\t0"
        warten { t.stand?.phase == Anrufphase.KLINGELT_HIER }
        kern.zeilen += "STATE\t$KONTO\t7\tended\tRemoteHangupAccepted"
        kern.zeilen += "STATE\t$KONTO\t7\tconcluded"
        warten { t.stand == null }

        // Zu alt angekommen (PC war aus): kein Vermerk, meist hat das Handy längst angenommen.
        kern.zeilen += "STATE\t$KONTO\t8\trejected\tReceivedOfferExpired { age: 99s }"
        warten { log.contains("ANRUF_ZU_ALT") }

        // Abgewiesen, weil hier gerade etwas lief: verpasst, mit der Art aus dem Angebot.
        t.signal(Geraeteadresse(KONTO, 3), Anrufsignal(9, Anrufart.ANGEBOT, listOf(ByteArray(3)), video = true), 0, ByteArray(33))
        // Erst das Angebot verarbeiten lassen: Der Kern kann nur ablehnen, was er schon bekommen hat.
        warten { kern.aufrufe.any { it.startsWith("angebot ") } }
        kern.zeilen += "STATE\t$KONTO\t9\trejected\tReceivedOfferWhileActive"
        warten { leitung.vermerke.size == 3 }
        assertEquals("$KONTO ein VERPASST 0 true", leitung.vermerke[2])

        // Ein zweiter Anruf während eines laufenden wird übergangen und als verpasst vermerkt.
        kern.zeilen += "STATE\t$KONTO\t10\tincoming\t0"
        warten { t.stand?.phase == Anrufphase.KLINGELT_HIER }
        kern.zeilen += "STATE\t$KONTO\t11\tincoming\t1"
        warten { kern.aufrufe.contains("uebergehen 11") }
        warten { leitung.vermerke.size == 4 }
        assertEquals("$KONTO ein VERPASST 0 true", leitung.vermerke[3])
    }

    @Test
    fun schliessenImGespraechVermerktDenAnruf() {
        val leitung = ErsatzLeitung()
        val kern = ErsatzKern()
        val t = Telefon(kern, leitung, nachwirkMs = 50)
        t.anrufen(KONTO)
        warten { kern.aufrufe.contains("neu $KONTO false 2") }
        kern.zeilen += "STATE\t$KONTO\t77\tconnected"
        warten { t.stand?.phase == Anrufphase.LAEUFT }
        Thread.sleep(20)
        t.close()
        assertEquals(listOf("$KONTO aus GESPROCHEN dauer false"), leitung.vermerke)
        assertTrue(kern.aufrufe.contains("auflegen"))
    }

    @Test
    fun ausgaengeWieAmHandy() {
        assertEquals(Anrufausgang.GESPROCHEN, Telefon.ausgang(true, true, true, "RemoteHangup"))
        assertEquals(Anrufausgang.VERPASST, Telefon.ausgang(true, false, false, "Timeout"))
        assertEquals(Anrufausgang.GESCHEITERT, Telefon.ausgang(true, false, true, "ConnectionFailure"))
        assertEquals(Anrufausgang.ABGELEHNT, Telefon.ausgang(true, false, false, "RemoteHangupDeclined"))
        assertNull(Telefon.ausgang(true, false, false, "RemoteHangupAccepted"))
        assertEquals(Anrufausgang.BESETZT, Telefon.ausgang(false, false, false, "RemoteBusy"))
        assertEquals(Anrufausgang.NICHT_ANGENOMMEN, Telefon.ausgang(false, false, false, "Timeout"))
        assertEquals(Anrufausgang.NICHT_ANGENOMMEN, Telefon.ausgang(false, false, false, "LocalHangup"))
        assertEquals(Anrufausgang.GESCHEITERT, Telefon.ausgang(false, false, false, null))
        assertTrue(Telefon.hierVerpasst("ReceivedOfferWhileActive"))
        assertTrue(!Telefon.hierVerpasst("ReceivedOfferWithGlare"))
    }

    private fun liste(komm: String?, vararg kennungen: String) =
        Tonliste(kennungen.map { Tongeraet(it, "Name $it") }, komm, null)

    @Test
    fun tongeraeteWerdenGewaehlt_undFangenSichBeimAbstecken() {
        val kern = ErsatzKern().apply {
            mikrofone = liste("m-win", "m-win", "m-headset")
            lautsprecher = liste("l-win", "l-win", "l-headset")
        }
        val wahl = SpeicherWahl()
        mitTelefon(kern = kern, wahl = wahl, waechterMs = 30) { t, k, _ ->
            // Ohne Wunsch das Windows-Gerät für Gespräche, gleich beim Start (sonst bliebe der Anruf stumm).
            warten { k.aufrufe.any { it.startsWith("tonwahl mik m-win") } && k.aufrufe.any { it.startsWith("tonwahl laut l-win") } }
            assertTrue(log.contains("TON_GEWAEHLT mikrofon kommunikation"))

            t.waehlen(Geraeteart.MIKROFON, "m-headset")
            warten { k.aufrufe.any { it.startsWith("tonwahl mik m-headset") } }
            assertEquals("m-headset", wahl.lesen(Geraeteart.MIKROFON))
            // Die Übersicht folgt direkt nach der Wahl (gleicher Faden, kurz danach).
            warten { t.geraete.mikrofonWunsch == "m-headset" }
            assertEquals(2, t.geraete.mikrofone.size)

            // Headset abgesteckt: zurück auf Windows, ohne Zutun.
            val vorher = k.aufrufe.count { it.startsWith("tonwahl mik m-win") }
            k.mikrofone = liste("m-win", "m-win")
            k.zeilen += "AUDIO_DEVICES\tinput\t1"
            warten { k.aufrufe.count { it.startsWith("tonwahl mik m-win") } > vorher }
            // Wieder angesteckt: zurück zum Wunsch (der Wächter merkt es auch ohne Meldung).
            val headset = k.aufrufe.count { it.startsWith("tonwahl mik m-headset") }
            k.mikrofone = liste("m-win", "m-win", "m-headset")
            warten { k.aufrufe.count { it.startsWith("tonwahl mik m-headset") } > headset }
            // Gewählt wird nur bei einem Wechsel, nicht in jedem Takt.
            val zahl = k.aufrufe.count { it.startsWith("tonwahl") }
            Thread.sleep(150)
            assertEquals(zahl, k.aufrufe.count { it.startsWith("tonwahl") })
        }
    }

    @Test
    fun gescheitertesTongeraetWirdUmgangen() {
        val kern = ErsatzKern().apply { lautsprecher = liste("l-kaputt", "l-kaputt", "l-gut") }
        mitTelefon(kern = kern, waechterMs = 30) { _, k, _ ->
            warten { k.aufrufe.any { it.startsWith("tonwahl laut l-kaputt") } }
            val anfrage = k.aufrufe.first { it.startsWith("tonwahl laut l-kaputt") }.substringAfterLast(' ')
            k.zeilen += "AUDIO_SET\t$anfrage\t0"
            warten { k.aufrufe.any { it.startsWith("tonwahl laut l-gut") } }
            assertTrue(log.contains("TON_WAHL_GESCHEITERT lautsprecher"))
            // Startet auch das zweite nicht, ruht die Wahl: kein Kreisen alle 3 s.
            k.zeilen += "AUDIO_START\toutput\t0"
            warten { log.contains("TON_START_GESCHEITERT lautsprecher") }
            val zahl = k.aufrufe.count { it.startsWith("tonwahl laut") }
            Thread.sleep(200)
            assertEquals(zahl, k.aufrufe.count { it.startsWith("tonwahl laut") })
            // Ein neu angestecktes Gerät weckt die Wahl wieder.
            k.lautsprecher = liste("l-kaputt", "l-kaputt", "l-gut", "l-neu")
            warten { k.aufrufe.count { it.startsWith("tonwahl laut") } > zahl }
        }
    }

    @Test
    fun abgestecktUndWiederAngesteckt_wirdNeuGewaehlt() {
        val kern = ErsatzKern().apply { lautsprecher = liste(null, "l-usb") }
        mitTelefon(kern = kern, waechterMs = 30) { t, k, _ ->
            warten { k.aufrufe.count { it.startsWith("tonwahl laut l-usb") } == 1 && t.geraete.lautsprecher.isNotEmpty() }
            k.lautsprecher = Tonliste.LEER
            // Erst wenn das Telefon das Abstecken gesehen hat, wieder anstecken.
            warten { t.geraete.lautsprecher.isEmpty() }
            k.lautsprecher = liste(null, "l-usb")
            warten { k.aufrufe.count { it.startsWith("tonwahl laut l-usb") } == 2 }
        }
    }

    @Test
    fun alterFehlschlagTrifftNichtDieNeueWahl() {
        val kern = ErsatzKern().apply { mikrofone = liste("m-a", "m-a", "m-b") }
        mitTelefon(kern = kern) { t, k, _ ->
            warten { k.aufrufe.any { it.startsWith("tonwahl mik m-a") } }
            t.waehlen(Geraeteart.MIKROFON, "m-b")
            warten { k.aufrufe.any { it.startsWith("tonwahl mik m-b") } }
            // Start auf m-a scheitert, aber die Wahl von m-b ist noch offen: m-b bleibt.
            k.zeilen += "AUDIO_START\tinput\t0"
            warten { log.contains("TON_START_GESCHEITERT mikrofon") }
            t.waehlen(Geraeteart.MIKROFON, "m-b")
            Thread.sleep(100)
            assertEquals(1, k.aufrufe.count { it.startsWith("tonwahl mik m-b") })
        }
    }

    @Test
    fun kameraNachWunsch_fehltSieDieErste() {
        val kern = ErsatzKern().apply { kameraliste = listOf(Kamerainfo(0, "Eingebaut"), Kamerainfo(1, "Aufsteck")) }
        val wahl = SpeicherWahl().apply { setzen(Geraeteart.KAMERA, "Aufsteck") }
        mitTelefon(kern = kern, wahl = wahl) { t, k, _ ->
            t.anrufen(KONTO, video = true)
            warten { k.aufrufe.any { it.startsWith("kamera start") } }
            assertTrue(k.aufrufe.contains("kamera start 1280 720 30 nr 1"))
            // Mitten im Gespräch umgestellt: Kamera startet neu mit der neuen.
            t.waehlen(Geraeteart.KAMERA, "Eingebaut")
            warten { k.aufrufe.count { it.startsWith("kamera start") } == 2 }
            assertEquals("kamera start 1280 720 30", k.aufrufe.last { it.startsWith("kamera start") })
        }
        assertEquals(0, kameraWaehlen(listOf(Kamerainfo(0, "A")), "weg"))
        assertEquals(0, kameraWaehlen(emptyList(), "weg"))
    }

    @Test
    fun iceGehtInStuecken_auflegenMitGeraetUndZiel() = mitTelefon { t, kern, leitung ->
        t.anrufen(KONTO)
        warten { kern.aufrufe.any { it.startsWith("neu") } }
        val viele = (1..40).joinToString(",") { "%02x".format(it) }
        kern.zeilen += "ICE\t$KONTO\t3\t77\t$viele"
        kern.zeilen += "HANGUP\t$KONTO\t-1\t77\t1\t4"
        warten { kern.aufrufe.count { it == "gesendet 77" } == 2 } // je Ereignis genau eine Rückmeldung
        val signale = leitung.gesendet.map { it.second }
        assertEquals(listOf(Anrufart.ICE, Anrufart.ICE, Anrufart.AUFLEGEN), signale.map { it.art })
        assertEquals(32, signale[0].daten.size)
        assertEquals(8, signale[1].daten.size)
        assertEquals(3, signale[0].ziel)
        assertEquals(1, signale[2].auflegen)
        assertEquals(4, signale[2].geraet)
    }

    @Test
    fun gescheitertesSendenWirdGemeldet() = mitTelefon(ErsatzLeitung(klappt = false)) { t, kern, _ ->
        t.anrufen(KONTO)
        warten { kern.aufrufe.any { it.startsWith("neu") } }
        kern.zeilen += "BUSY\t$KONTO\t-1\t99"
        warten { kern.aufrufe.contains("fehlgeschlagen 99") }
    }

    @Test
    fun ohneVermittlungsknotenKeinAnruf() = mitTelefon(ErsatzLeitung(turn = listOf(Iceserver(listOf("stun:x"), null, null)))) { t, kern, leitung ->
        t.anrufen(KONTO)
        warten { t.stand?.phase == Anrufphase.VORBEI }
        assertTrue(kern.aufrufe.none { it.startsWith("neu") })
        warten { leitung.vermerke.isNotEmpty() }
        assertEquals("$KONTO aus GESCHEITERT 0 false", leitung.vermerke.single())
    }

    @Test
    fun eingehenderAnrufWirdAngenommen() = mitTelefon { t, kern, _ ->
        val von = Geraeteadresse(KONTO, 3)
        val daten = ByteArray(10) { 1 }
        t.signal(von, Anrufsignal(5, Anrufart.ANGEBOT, listOf(daten), video = true), 2500, ByteArray(33) { if (it == 0) 5 else 2 })
        // Typbyte 0x05 fällt weg (33 → 32 Bytes), wie am Handy.
        warten { kern.aufrufe.contains("angebot $KONTO 3 2 2 5 true 10 32 32") }
        kern.zeilen += "STATE\t$KONTO\t5\tincoming\t1"
        warten { t.stand?.phase == Anrufphase.KLINGELT_HIER }
        assertTrue(t.stand!!.eingehend && t.stand!!.video)
        warten { kern.aufrufe.any { it.startsWith("weiter 5 true") } }
        t.annehmen()
        warten { kern.aufrufe.contains("annehmen 5") }
        assertEquals(Anrufphase.VERBINDET, t.stand?.phase)

        // Weitere Signale gehen unverändert hinein.
        t.signal(von, Anrufsignal(5, Anrufart.ICE, listOf(ByteArray(1), ByteArray(2))), 0, ByteArray(33))
        t.signal(von, Anrufsignal(5, Anrufart.AUFLEGEN, auflegen = 2, geraet = 3), 0, ByteArray(33))
        warten { kern.aufrufe.contains("auflegenErhalten 2 3") }
        assertTrue(kern.aufrufe.contains("ice 5 2"))
    }

    @Test
    fun zweiterEingehenderAnrufWirdUebergangen_ablehnenLegtAuf() = mitTelefon { t, kern, _ ->
        kern.zeilen += "STATE\t$KONTO\t5\tincoming\t0"
        warten { t.stand?.phase == Anrufphase.KLINGELT_HIER }
        kern.zeilen += "STATE\t$KONTO\t6\tincoming\t0"
        warten { kern.aufrufe.contains("uebergehen 6") }
        t.auflegen()
        warten { kern.aufrufe.contains("auflegen") }
    }

    @Test
    fun mikrofonUndKamera() = mitTelefon { t, kern, _ ->
        t.anrufen(KONTO)
        warten { t.stand != null && kern.aufrufe.any { it.startsWith("neu") } }
        // Auf den Stand warten, nicht auf den Aufruf des Kerns: Den Stand setzt das Telefon erst danach.
        t.mikrofon(false)
        warten { t.stand?.mikrofonAn == false }
        assertTrue(kern.aufrufe.contains("ton false"))
        t.kamera(true)
        warten { t.stand?.kameraAn == true }
        assertTrue(kern.aufrufe.contains("bild true"))
    }

    @Test
    fun fehlerDesKernsBeendenDenAnrufOhneInhalt() {
        val kern = object : RingRtcKern by ErsatzKern() {
            override fun neuerAnruf(peer: String, video: Boolean, eigenesGeraet: Int): Long = throw IllegalStateException("RingRTC-Fehler (X)")
        }
        Telefon(kern, ErsatzLeitung()).use { t ->
            t.anrufen(KONTO)
            warten { t.stand?.phase == Anrufphase.VORBEI }
            assertNotNull(t.stand?.grund)
            assertEquals("Anrufstand(VORBEI)", t.stand.toString())
        }
    }

    @Test
    fun einAusreisserBeendetDasAbfragenNicht() {
        val ersatz = ErsatzKern()
        var geworfen = false
        val kern = object : RingRtcKern by ersatz {
            override fun naechstes(): String? {
                if (!geworfen) { geworfen = true; throw ClassCastException("x") }
                return ersatz.naechstes()
            }
        }
        Telefon(kern, ErsatzLeitung(), nachwirkMs = 50).use { t ->
            ersatz.zeilen += "STATE\t$KONTO\t5\tincoming\t0"
            warten { t.stand?.phase == Anrufphase.KLINGELT_HIER }
        }
    }

    @Test
    fun schliessenLegtAufUndGibtDenKernFrei() {
        val kern = ErsatzKern()
        val t = Telefon(kern, ErsatzLeitung())
        t.anrufen(KONTO)
        warten { kern.aufrufe.any { it.startsWith("neu") } }
        t.close()
        assertEquals(listOf("auflegen", "close"), kern.aufrufe.takeLast(2))
    }

    @Test
    fun grundtexte() {
        assertEquals("Abgelehnt", Telefon.grundText("Busy", abgelehnt = true))
        assertEquals("Besetzt", Telefon.grundText("Busy", false))
        assertEquals("Niemand hat abgenommen", Telefon.grundText("Timeout", false))
        assertEquals("Beendet", Telefon.grundText("Unbekanntes", false))
        assertEquals("Besetzt", Telefon.grundText("RemoteBusy", false))
        assertEquals("Abgelehnt", Telefon.grundText("RemoteHangupDeclined", false))
        assertEquals("Auf einem anderen Gerät beantwortet", Telefon.grundText("RemoteHangupAccepted", false))
    }

    @Test
    fun bilderDerGegenstelleKommenNurImGespraech() = mitTelefon { t, kern, _ ->
        val bilder = CopyOnWriteArrayList<Videobild>()
        t.beiBild = { bilder += it }
        t.anrufen(KONTO, video = true)
        warten { kern.aufrufe.contains("neu $KONTO true 2") }
        kern.bild = intArrayOf(2, 1)
        Thread.sleep(200)
        assertTrue(bilder.isEmpty(), "vor dem Gespräch kein Bild")
        kern.zeilen += "STATE\t$KONTO\t77\tconnected"
        warten { t.stand?.phase == Anrufphase.LAEUFT }
        warten { bilder.isNotEmpty() }
        assertEquals(2, bilder[0].breite)
        assertEquals(8, bilder[0].rgba.size)
        assertEquals("Videobild(2x1)", bilder[0].toString())
    }

    @Test
    fun kaputtesBildStoertDenAnrufNicht() = mitTelefon { t, kern, _ ->
        t.beiBild = { }
        kern.bildFehler = true
        t.anrufen(KONTO)
        warten { kern.aufrufe.contains("neu $KONTO false 2") }
        kern.zeilen += "STATE\t$KONTO\t77\tconnected"
        warten { t.stand?.phase == Anrufphase.LAEUFT }
        Thread.sleep(200)
        kern.zeilen += "STATE\t$KONTO\t77\tended\tRemoteHangup"
        warten { t.stand?.phase == Anrufphase.VORBEI || t.stand == null }
    }
}
