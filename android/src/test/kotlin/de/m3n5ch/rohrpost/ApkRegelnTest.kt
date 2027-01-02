package de.m3n5ch.rohrpost

import de.m3n5ch.rohrpost.kern.Selbsttest
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.w3c.dom.Element

// Regeln aus AGENTS.md, geprüft an dem, was wirklich ins Handy kommt: zusammengeführtes Manifest und APK.
class ApkRegelnTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun manifest(): Element {
        val pfad = System.getProperty("rohrpost.manifest") ?: error("rohrpost.manifest fehlt")
        val fabrik = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return fabrik.newDocumentBuilder().parse(File(pfad)).documentElement
    }

    private fun apks(): List<File> {
        val ordner = File(System.getProperty("rohrpost.apk") ?: error("rohrpost.apk fehlt"))
        return ordner.listFiles { f -> f.name.endsWith(".apk") }.orEmpty().toList().also {
            assertTrue(it.isNotEmpty(), "keine APK in $ordner")
        }
    }

    @Test
    fun libsignalLaeuftAufDemHost() {
        assertTrue(Selbsttest.laeuft())
    }

    @Test
    fun nurDieErlaubtenBerechtigungen() {
        val berechtigungen = manifest().getElementsByTagName("uses-permission")
        val namen = (0 until berechtigungen.length).map { (berechtigungen.item(it) as Element).getAttributeNS(android, "name") }
        // Seit M5a INTERNET (eigener Server, AGENTS.md Regel 6), seit M5b dazu ACCESS_NETWORK_STATE (sofort neu
        // verbinden, wenn das Internet wieder da ist) und CAMERA (QR-Code beim Einrichten). Bibliotheken von AndroidX
        // tragen eine eigene, nicht exportierte Berechtigung ein, sonst nichts. Vor allem keine für Speicher,
        // Kontakte oder Standort. Seit M5c: POST_NOTIFICATIONS (Benachrichtigung), die Bitte um Ausnahme vom
        // Akkusparen und, von Firebase Messaging, WAKE_LOCK und c2dm.RECEIVE (Google-Push). Seit M6c RECORD_AUDIO,
        // nur für Sprachnachrichten, solange eine Aufnahme läuft. Seit M9b für Anrufe: Dienst im Vordergrund
        // (phoneCall, das MANAGE_OWN_CALLS verlangt, und microphone), Vollbild auf dem Sperrbildschirm und das
        // Umschalten des Tons. Nichts für Telefonbuch, Anruflisten oder Telefonnummern.
        val erlaubt = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            "android.permission.WAKE_LOCK",
            "com.google.android.c2dm.permission.RECEIVE",
            "de.m3n5ch.rohrpost.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_PHONE_CALL",
            "android.permission.FOREGROUND_SERVICE_MICROPHONE",
            "android.permission.MANAGE_OWN_CALLS",
            "android.permission.USE_FULL_SCREEN_INTENT",
            "android.permission.MODIFY_AUDIO_SETTINGS",
        )
        assertTrue(namen.all { it in erlaubt }, namen.toString())
        assertTrue("android.permission.INTERNET" in namen)
    }

    @Test
    fun keinBackupUndKeinKlartextVerkehr() {
        val anwendung = manifest().getElementsByTagName("application").item(0) as Element
        assertEquals("false", anwendung.getAttributeNS(android, "allowBackup"))
        assertEquals("false", anwendung.getAttributeNS(android, "usesCleartextTraffic"))
        assertTrue(anwendung.getAttributeNS(android, "dataExtractionRules").isNotEmpty())
    }

    @Test
    fun nurDasStartfensterIstExportiert() {
        val exportiert = listOf("activity", "activity-alias", "service", "receiver", "provider").flatMap { art ->
            val knoten = manifest().getElementsByTagName(art)
            (0 until knoten.length).map { knoten.item(it) as Element }
                .filter { it.getAttributeNS(android, "exported") == "true" }
        }
        // Profileinstaller aus AndroidX nimmt nur Befehle mit der Berechtigung DUMP an, die nur die Shell hat. Den
        // Empfänger von Firebase (seit M5c) erreicht nur, wer c2dm.SEND hat, also nur die Google-Play-Dienste.
        val geschuetzt = mapOf(
            "androidx.profileinstaller.ProfileInstallReceiver" to "android.permission.DUMP",
            "com.google.firebase.iid.FirebaseInstanceIdReceiver" to "com.google.android.c2dm.permission.SEND",
        )
        for (e in exportiert) {
            val name = e.getAttributeNS(android, "name")
            geschuetzt[name]?.let { assertEquals(it, e.getAttributeNS(android, "permission"), name) }
        }
        assertEquals(
            listOf("de.m3n5ch.rohrpost.RohrpostActivity"),
            exportiert.map { it.getAttributeNS(android, "name") }.filterNot { it in geschuetzt },
        )
    }

    @Test
    fun derTeilanbieterIstNichtExportiertUndGibtNurEinzelnFrei() {
        val anbieter = manifest().getElementsByTagName("provider").let { k -> (0 until k.length).map { k.item(it) as Element } }
            .single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.datei.Teilanbieter" }
        assertEquals("false", anbieter.getAttributeNS(android, "exported"))
        assertEquals("true", anbieter.getAttributeNS(android, "grantUriPermissions"))
        assertEquals("de.m3n5ch.rohrpost.teilen", anbieter.getAttributeNS(android, "authorities"))
    }

    @Test
    fun gespraecheOeffnenNurDieEigenenBenachrichtigungen() {
        // Seit M10b: Der zweite Name des Startfensters für Benachrichtigungen ist nicht exportiert und hat keinen Filter.
        val namen = manifest().getElementsByTagName("activity-alias")
        val alias = (0 until namen.length).map { namen.item(it) as Element }.single { it.getAttributeNS(android, "name") == RohrpostActivity.GESPRAECH }
        assertEquals("false", alias.getAttributeNS(android, "exported"))
        assertEquals("de.m3n5ch.rohrpost.RohrpostActivity", alias.getAttributeNS(android, "targetActivity"))
        assertEquals(0, alias.getElementsByTagName("intent-filter").length)
    }

    @Test
    fun startfensterNimmtNurStartTeilenUndKontaktlinkAn() {
        // Seit M6d nimmt das Startfenster „Teilen“ an (SEND, SEND_MULTIPLE), seit M8c Kontaktlinks `rohrpost:`
        // (VIEW), seit dem Paket „Einladung als Link“ dazu https://<rechner>/einladung und /kontakt als App Link,
        // sonst nichts von außen: keine anderen Webadressen, keine Dateien zum Öffnen, keine Links ins Gespräch.
        val fenster = manifest().getElementsByTagName("activity").let { k ->
            (0 until k.length).map { k.item(it) as Element }.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.RohrpostActivity" }
        }
        val filter = fenster.getElementsByTagName("intent-filter").let { k -> (0 until k.length).map { k.item(it) as Element } }
        val aktionen = filter.map { f ->
            f.getElementsByTagName("action").let { a -> (0 until a.length).map { (a.item(it) as Element).getAttributeNS(android, "name") } }.toSet()
        }
        assertEquals(
            listOf(
                setOf("android.intent.action.MAIN"),
                setOf("android.intent.action.SEND"),
                setOf("android.intent.action.SEND_MULTIPLE"),
                setOf("android.intent.action.VIEW"),
                setOf("android.intent.action.VIEW"),
            ),
            aktionen,
        )
        // Schemata nur bei den Links: `rohrpost` ohne Rechner und Pfad, `https` nur mit einem festen Rechner und
        // genau zwei Pfaden. Teilen bringt Adressen nur als Extra, und gelesen wird nur content:// fremder Apps.
        val ansichten = mutableListOf<List<Element>>()
        for ((f, a) in filter.zip(aktionen)) {
            val daten = f.getElementsByTagName("data").let { d -> (0 until d.length).map { d.item(it) as Element } }
            if ("android.intent.action.VIEW" in a) {
                ansichten += daten
                for (d in daten) assertEquals("", d.getAttributeNS(android, "mimeType"))
            } else {
                for (d in daten) assertEquals("", d.getAttributeNS(android, "scheme"))
            }
        }
        val (eigen, web) = ansichten
        assertEquals(listOf("rohrpost"), eigen.map { it.getAttributeNS(android, "scheme") })
        for (d in eigen) assertEquals("", d.getAttributeNS(android, "host"))
        assertEquals(listOf("https"), web.map { it.getAttributeNS(android, "scheme") }.filter { it.isNotEmpty() })
        val rechner = web.map { it.getAttributeNS(android, "host") }.filter { it.isNotEmpty() }
        assertEquals(1, rechner.size)
        assertTrue(Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?([.][a-z0-9]([a-z0-9-]*[a-z0-9])?)+").matches(rechner.single()), "kein Platzhalter, kein Stern")
        assertEquals(listOf("/einladung", "/kontakt"), web.map { it.getAttributeNS(android, "path") }.filter { it.isNotEmpty() })
        for (d in web) {
            assertEquals("", d.getAttributeNS(android, "pathPrefix"))
            assertEquals("", d.getAttributeNS(android, "pathPattern"))
        }
        assertEquals("true", filter[4].getAttributeNS(android, "autoVerify"))
    }

    @Test
    fun firebaseNurMessagingOhneAnalyse() {
        // Seit M5c: Google-Push ja, Analyse, Absturzberichte und Zustellstatistik nein (AGENTS.md, Regel 6).
        val werte = manifest().getElementsByTagName("meta-data").let { k ->
            (0 until k.length).map { k.item(it) as Element }.associate { it.getAttributeNS(android, "name") to it.getAttributeNS(android, "value") }
        }
        assertEquals("false", werte["firebase_messaging_auto_init_enabled"], "Firebase erst nach dem Einrichten")
        assertEquals("true", werte["firebase_messaging_installation_id_enabled"], "FCM mit FID, sonst kein onRegistered")
        assertEquals("true", werte["firebase_analytics_collection_deactivated"])
        assertEquals("false", werte["delivery_metrics_exported_to_big_query_enabled"])
        for (apk in apks()) {
            ZipFile(apk).use { zip ->
                val dex = zip.entries().asSequence().filter { Regex("classes[0-9]*[.]dex").matches(it.name) }
                    .map { String(zip.getInputStream(it).readBytes(), Charsets.ISO_8859_1) }.toList()
                assertTrue(dex.isNotEmpty())
                // Firebase Messaging bringt nur die Schnittstelle analytics/connector mit, ohne Umsetzung. Die steckte in
                // FirebaseAnalytics und gms/measurement, beides darf nicht hinein.
                for (verboten in listOf("Lcom/google/firebase/analytics/FirebaseAnalytics", "Lcom/google/firebase/crashlytics/", "Lcom/google/android/gms/measurement/", "Lcom/google/android/gms/ads/")) {
                    assertTrue(dex.none { verboten in it }, "$verboten in der APK")
                }
                assertTrue(dex.any { "Lcom/google/firebase/messaging/FirebaseMessagingService;" in it }, "Firebase Messaging fehlt")
            }
        }
    }

    @Test
    fun pushDiensteSindNichtExportiert() {
        val dienste = manifest().getElementsByTagName("service").let { k -> (0 until k.length).map { k.item(it) as Element } }
        val push = dienste.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.push.PushDienst" }
        assertEquals("false", push.getAttributeNS(android, "exported"))
        assertTrue(push.getAttributeNS(android, "directBootAware") != "true", "Ablage erst nach dem Entsperren lesbar")
        val nachholen = dienste.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.push.NachholDienst" }
        assertEquals("android.permission.BIND_JOB_SERVICE", nachholen.getAttributeNS(android, "permission"))
        // Seit M7b: die Sicherung von selbst, ebenso nur für den JobScheduler
        val sichern = dienste.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.sicherung.SicherungsDienst" }
        assertEquals("false", sichern.getAttributeNS(android, "exported"))
        assertEquals("android.permission.BIND_JOB_SERVICE", sichern.getAttributeNS(android, "permission"))
        // Die tägliche Sicherung nach Google Drive, auch nur für den JobScheduler
        val drive = dienste.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.sicherung.drive.DriveDienst" }
        assertEquals("false", drive.getAttributeNS(android, "exported"))
        assertEquals("android.permission.BIND_JOB_SERVICE", drive.getAttributeNS(android, "permission"))
    }

    @Test
    fun androidAutoNurUeberBenachrichtigungen() {
        // Paket „Android Auto“: nur Benachrichtigungen (keine Ansicht im Auto, keine SMS), Antworten über einen nicht
        // exportierten Empfänger ohne Filter, gefragt wird nur der Anbieter von Android Auto.
        val werte = manifest().getElementsByTagName("meta-data").let { k ->
            (0 until k.length).map { k.item(it) as Element }.associate { it.getAttributeNS(android, "name") to it.getAttributeNS(android, "resource") }
        }
        assertEquals("@xml/automotive_app_desc", werte["com.google.android.gms.car.application"], "Android Auto fehlt")
        val empfaenger = manifest().getElementsByTagName("receiver").let { k -> (0 until k.length).map { k.item(it) as Element } }
            .single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.push.Antwortempfaenger" }
        assertEquals("false", empfaenger.getAttributeNS(android, "exported"))
        assertEquals(0, empfaenger.getElementsByTagName("intent-filter").length)
        val anbieter = manifest().getElementsByTagName("queries").let { q -> (0 until q.length).map { q.item(it) as Element } }
            .flatMap { q -> q.getElementsByTagName("provider").let { p -> (0 until p.length).map { (p.item(it) as Element).getAttributeNS(android, "authorities") } } }
        assertTrue("androidx.car.app.connection" in anbieter)
    }

    @Test
    fun diktierenSiehtDieErkennungDesHandys() {
        // Paket „Diktieren“: Ohne diese Angabe findet isOnDeviceRecognitionAvailable ab Android 11 nichts (0.29 ohne Knopf).
        val aktionen = manifest().getElementsByTagName("queries").let { q -> (0 until q.length).map { q.item(it) as Element } }
            .flatMap { q -> q.getElementsByTagName("action").let { a -> (0 until a.length).map { (a.item(it) as Element).getAttributeNS(android, "name") } } }
        assertTrue("android.speech.RecognitionService" in aktionen)
    }

    @Test
    fun anrufeNurAusDerAppSelbst() {
        // Seit M9b: Anrufbildschirm und Anrufdienst sind nicht exportiert, nur der Bildschirm darf über die Sperre.
        val fenster = manifest().getElementsByTagName("activity").let { k -> (0 until k.length).map { k.item(it) as Element } }
        val anruf = fenster.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.anruf.AnrufActivity" }
        assertEquals("false", anruf.getAttributeNS(android, "exported"))
        assertEquals(0, anruf.getElementsByTagName("intent-filter").length)
        assertEquals("true", anruf.getAttributeNS(android, "showWhenLocked"))
        val start = fenster.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.RohrpostActivity" }
        assertTrue(start.getAttributeNS(android, "showWhenLocked") != "true", "Die Chats nie über dem Sperrbildschirm")
        val dienste = manifest().getElementsByTagName("service").let { k -> (0 until k.length).map { k.item(it) as Element } }
        val dienst = dienste.single { it.getAttributeNS(android, "name") == "de.m3n5ch.rohrpost.anruf.AnrufDienst" }
        assertEquals("false", dienst.getAttributeNS(android, "exported"))
        assertEquals("phoneCall|microphone", dienst.getAttributeNS(android, "foregroundServiceType"))
        assertEquals(0, dienst.getElementsByTagName("intent-filter").length)
    }

    @Test
    fun apkHatRingRtcNurFuerArm64() {
        // Seit M9b: RingRTC (samt WebRTC) nur für arm64-v8a, die Hinweise der Lizenz bleiben in der APK.
        for (apk in apks()) {
            ZipFile(apk).use { zip ->
                val namen = zip.entries().asSequence().map { it.name }.toList()
                assertTrue("lib/arm64-v8a/libringrtc.so" in namen, "RingRTC fehlt für arm64")
                assertTrue(namen.any { it.endsWith("acknowledgments/ringrtc.md") }, "Lizenzhinweise von RingRTC fehlen")
            }
        }
    }

    @Test
    fun apkHatHinweiseFuerSymboleUndSchrift() {
        // Seit 07.12.2026: Symbole nach Lucide (ISC) und die Schrift Nunito (SIL OFL 1.1) bringen ihre Lizenz mit.
        for (apk in apks()) {
            ZipFile(apk).use { zip ->
                val namen = zip.entries().asSequence().map { it.name }.toList()
                assertTrue("assets/acknowledgments/lucide.md" in namen, "Lizenzhinweise von Lucide fehlen")
                assertTrue("assets/acknowledgments/nunito.md" in namen, "Lizenz von Nunito fehlt")
                assertTrue(namen.any { it.startsWith("res/") && it.contains("nunito") }, "Schrift Nunito fehlt")
            }
        }
    }

    @Test
    fun apkHatLibsignalFuerAndroidAberNichtFuerDenPc() {
        for (apk in apks()) {
            ZipFile(apk).use { zip ->
                val namen = zip.entries().asSequence().map { it.name }.toList()
                assertTrue(namen.any { Regex("lib/arm64-v8a/libsignal_jni[.]so").matches(it) }, "libsignal fehlt für arm64")
                val fremd = namen.filter { Regex("[^/]*signal_jni[^/]*[.](so|dylib|dll)").matches(it) }
                assertTrue(fremd.isEmpty(), "Bibliotheken für den PC in der APK: $fremd")
                val test = namen.filter { it.contains("signal_jni_testing") }
                assertTrue(test.isEmpty(), "Testfassung von libsignal in der APK: $test")
                val andere = namen.filter { it.startsWith("lib/") && !it.startsWith("lib/arm64-v8a/") }
                assertTrue(andere.isEmpty(), "Bibliotheken für andere Gerätetypen: $andere")
            }
        }
    }
}
