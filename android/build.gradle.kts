import com.android.build.api.artifact.SingleArtifact
import groovy.json.JsonSlurper
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Android-App von Rohrpost (seit M5b): Einrichten per QR-Code, Chat, Ablage verschlüsselt mit dem Android-Keystore.
// Kein Backup, Screenshots erlaubt (außer Notfallcode und Einladungen), Netz nur zum eigenen Server (AGENTS.md).
plugins {
    // Das Android-Plugin bringt Kotlin ab Version 9 selbst mit.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Google-Push (seit M5c): Die Werte aus google-services.json liegen nur beim Eigentümer, nie im Repo (AGENTS.md,
// Regel 3). Statt des Plugins google-services (das Analytics und weitere Dienste mitzieht) liest der Bau nur die
// vier Werte, die Firebase Messaging braucht, und legt sie als Ressourcen ab. Gesucht wird in dieser Reihenfolge:
// Eigenschaft `rohrpost.googleServices` (local.properties oder ~/.gradle/gradle.properties) oder Umgebung
// `ROHRPOST_GOOGLE_SERVICES` mit dem Pfad, dann android/google-services.json, dann google-services.json im
// Wurzelordner. Ohne Datei (etwa in der CI) baut die App ohne Push, sie holt dann nur ab, solange sie offen ist.
val lokaleEigenschaften = Properties().apply {
    val datei = rootProject.layout.projectDirectory.file("local.properties").asFile
    if (datei.isFile) datei.inputStream().use { load(it) }
}
val googleServicesDatei: File? = listOfNotNull(
    lokaleEigenschaften.getProperty("rohrpost.googleServices"),
    providers.gradleProperty("rohrpost.googleServices").orNull,
    providers.environmentVariable("ROHRPOST_GOOGLE_SERVICES").orNull,
).map(::File).plus(listOf(file("google-services.json"), rootProject.file("google-services.json")))
    .firstOrNull { it.isFile }

/** Die Werte für Firebase Messaging, geprüft. Kein Wert erscheint in einer Meldung. */
@Suppress("UNCHECKED_CAST")
val firebaseWerte: Map<String, String>? = googleServicesDatei?.let { datei ->
    val wurzel = JsonSlurper().parse(datei) as Map<String, Any?>
    val projekt = wurzel["project_info"] as? Map<String, Any?> ?: error("google-services.json: project_info fehlt")
    val kunden = wurzel["client"] as? List<Map<String, Any?>> ?: error("google-services.json: client fehlt")
    val kunde = kunden.firstOrNull { k ->
        ((k["client_info"] as? Map<*, *>)?.get("android_client_info") as? Map<*, *>)?.get("package_name") == "de.m3n5ch.rohrpost"
    } ?: error("google-services.json: keine App de.m3n5ch.rohrpost")
    val werte = mapOf(
        "google_app_id" to (kunde["client_info"] as Map<*, *>)["mobilesdk_app_id"],
        "google_api_key" to ((kunde["api_key"] as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("current_key"),
        "gcm_defaultSenderId" to projekt["project_number"],
        "project_id" to projekt["project_id"],
    ).mapValues { (name, wert) ->
        (wert as? String)?.takeIf { Regex("[A-Za-z0-9:_.-]{1,200}").matches(it) } ?: error("google-services.json: $name fehlt oder ist ungültig")
    }
    werte
}

android {
    namespace = "de.m3n5ch.rohrpost"
    compileSdk {
        version = release(libs.versions.androidCompileSdk.get().toInt()) {
            minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
        }
    }
    // Fest, weil das SDK auf dem Rechner der CI nur lesbar ist und nichts nachgeladen werden kann.
    buildToolsVersion = libs.versions.androidBuildTools.get()
    // libsignal-android liefert seine Bibliotheken mit Debug-Symbolen (über 100 MB je Gerätetyp). Das NDK
    // entfernt sie beim Packen. Fehlt es, packt das Android-Plugin sie ungekürzt und warnt nur.
    ndkVersion = libs.versions.androidNdk.get()

    defaultConfig {
        applicationId = "de.m3n5ch.rohrpost"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = (rootProject.extra["rohrpostCommits"] as Int).coerceAtLeast(1)
        versionName = rootProject.extra["rohrpostVersion"] as String
        // Nur Handys mit 64-Bit-ARM (jedes Android-Handy der letzten Jahre). Jeder weitere Gerätetyp brächte
        // libsignal ein weiteres Mal mit.
        ndk { abiFilters += "arm64-v8a" }
        // Siehe oben: ohne google-services.json keine Werte, Firebase startet dann nicht, die App läuft ohne Push.
        firebaseWerte?.forEach { (name, wert) -> resValue("string", name, wert) }
        // Seit dem Paket „Einladung als Link“: Links https://<rechner>/einladung#… und /kontakt#… öffnet Android
        // direkt in Rohrpost (App Link), wenn der Server dort /.well-known/assetlinks.json ausliefert. Der Rechner
        // steht in gradle.properties (Ausnahme von Regel 6, Entscheidung des Eigentümers vom 07.12.2026). Die App
        // spricht weiter nur mit der eingestellten Serveradresse, der Rechner sagt Android nur, welche Links
        // Rohrpost öffnen darf.
        val linkRechner = providers.gradleProperty("rohrpost.linkRechner").get()
        require(Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?([.][a-z0-9]([a-z0-9-]*[a-z0-9])?)+").matches(linkRechner)) {
            "rohrpost.linkRechner ist kein Rechnername"
        }
        manifestPlaceholders["linkRechner"] = linkRechner
        // Paket „Mitmachen“: „Ich möchte mitmachen“ fragt bei diesem Rechner an, bevor es eine Serveradresse gibt
        // (zweite Ausnahme von Regel 6, Entscheidung des Eigentümers vom 13.12.2026).
        resValue("string", "mitmach_rechner", linkRechner)
    }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.jvm.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.jvm.get())
        // libsignal-android verlangt es (AAR-Metadaten der Bibliothek).
        isCoreLibraryDesugaringEnabled = true
    }
    // Play-Testkanal (AGENTS.md, Verteilung): Nur der Release-Job setzt den Upload-Schlüssel als Pfade, dann
    // signiert `bundleRelease` damit. Sonst bleibt alles wie bisher. Google signiert danach selbst neu.
    val uploadSchluessel = providers.environmentVariable("ROHRPOST_UPLOAD_SCHLUESSEL").orNull
    if (uploadSchluessel != null) {
        check(!(rootProject.extra["rohrpostFlach"] as Boolean)) { "Flacher Klon: Der versionCode wäre falsch (fetch-depth: 0 nötig)." }
        // Eine App ohne Push käme sonst still auf Mias Handy.
        checkNotNull(firebaseWerte) { "google-services.json fehlt: Rohrpost ginge ohne Push in den Play-Testkanal." }
        val kennwortDatei = providers.environmentVariable("ROHRPOST_UPLOAD_KENNWORT_DATEI").orNull
            ?: error("ROHRPOST_UPLOAD_KENNWORT_DATEI fehlt.")
        val kennwort = file(kennwortDatei).readText().trim()
        signingConfigs {
            create("upload") {
                storeFile = file(uploadSchluessel)
                storeType = "pkcs12"
                storePassword = kennwort
                keyAlias = "upload"
                keyPassword = kennwort
            }
        }
        buildTypes {
            getByName("release") { signingConfig = signingConfigs.getByName("upload") }
        }
    }
    buildFeatures {
        compose = true
        // Für die Werte aus google-services.json (seit M5c).
        resValues = true
    }
    lint {
        // Rohrpost ist nur für Handys mit 64-Bit-ARM gebaut (abiFilters oben), ChromeOS ist kein Ziel.
        disable += "ChromeOsAbiSupport"
    }
    packaging {
        // libsignal-client bringt die nativen Bibliotheken für Linux, macOS und Windows als Ressourcen mit.
        // Auf dem Handy würde libsignal sie zuerst versuchen (Native.kt lädt Ressourcen vor System.loadLibrary),
        // dabei sind die richtigen in libsignal-android. Deshalb kommen sie nicht in die APK, `ApkRegelnTest` prüft das.
        resources.excludes += listOf("libsignal_jni*", "signal_jni*")
        // Die Testfassung von libsignal (mehr Funktionen, nur für Tests von Signal) gehört nicht aufs Handy.
        // Native.kt würde sie sonst zuerst laden.
        jniLibs.excludes += "**/libsignal_jni_testing.so"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvm.get()))
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":kern"))
    implementation(project(":gestaltung"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.zxing.core)
    implementation(libs.firebase.messaging)
    // Anmeldung für die Sicherung nach Google Drive (nur das Recht drive.file).
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.serialization.json)
    // Anrufe (seit M9b), siehe libs.versions.toml.
    implementation(libs.ringrtc.android)
    implementation(libs.mlkit.genai.speech)
    constraints {
        // Siehe libs.versions.toml (fragment): nur die Mindestfassung für das, was Firebase mitbringt.
        implementation(libs.androidx.fragment)
    }
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    testImplementation(libs.kotlin.test.junit)
}

// Die Unit-Tests prüfen das zusammengeführte Manifest und die fertige APK jeder Variante, also auch alles,
// was eine Bibliothek mitbringt (`ApkRegelnTest`). Das Android-Plugin nennt die Pfade, der Test bekommt sie.
androidComponents {
    onVariants { variante ->
        val manifest = variante.artifacts.get(SingleArtifact.MERGED_MANIFEST)
        val apk = variante.artifacts.get(SingleArtifact.APK)
        val testName = "test${variante.name.replaceFirstChar { it.uppercase() }}UnitTest"
        tasks.matching { it.name == testName }.configureEach {
            val test = this as Test
            test.inputs.file(manifest).withPropertyName("zusammengefuehrtesManifest")
            test.inputs.dir(apk).withPropertyName("apk")
            test.jvmArgumentProviders.add(CommandLineArgumentProvider {
                listOf(
                    "-Drohrpost.manifest=${manifest.get().asFile.absolutePath}",
                    "-Drohrpost.apk=${apk.get().asFile.absolutePath}",
                )
            })
        }
    }
}

// Prüfsummen (gradle/verification-metadata.xml): Das Android-Plugin lädt aapt2 je System, gebaut wird auf
// Linux (CI) und Windows (PC). Diese Aufgabe löst beide auf, egal wo sie läuft, damit
// `--write-verification-metadata` die Prüfsummen für beide Systeme schreibt.
val aapt2Nummer: String = run {
    val eigenschaften = Properties()
    val quelle = com.android.build.api.dsl.ApplicationExtension::class.java.getClassLoader()
        .getResourceAsStream("com/android/build/gradle/internal/res/aapt2_version.properties")
        ?: error("aapt2_version.properties fehlt im Android-Plugin")
    quelle.use { eigenschaften.load(it) }
    eigenschaften.getProperty("aapt2Version") ?: error("aapt2Version fehlt im Android-Plugin")
}
val alleSysteme: Configuration = configurations.create("alleSysteme") {
    isCanBeConsumed = false
    isCanBeResolved = true
}
dependencies {
    for (system in listOf("linux", "windows")) {
        alleSysteme("com.android.tools.build:aapt2:${libs.versions.agp.get()}-$aapt2Nummer:$system")
    }
}
tasks.register("alleSystemeAufloesen") {
    description = "Löst aapt2 für Linux und Windows auf (für gradle/verification-metadata.xml)."
    val dateien: FileCollection = alleSysteme
    inputs.files(dateien)
    doLast { check(!dateien.isEmpty) }
}
