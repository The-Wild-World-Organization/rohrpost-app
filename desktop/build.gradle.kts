import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Rohrpost für den PC (Windows zuerst): ein gekoppeltes weiteres Gerät desselben Kontos. Alles Protokoll bleibt
// in `kern`, hier liegt nur die Oberfläche (Compose Multiplatform, Desktop-JVM). Siehe docs/DESKTOP.md.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvm.get()))
        allWarningsAsErrors.set(true)
    }
}

val bytedecoSystem: String = if (System.getProperty("os.name").lowercase().startsWith("windows")) "windows-x86_64" else "linux-x86_64"

dependencies {
    implementation(project(":kern"))
    implementation(project(":gestaltung"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // QR-Code zeigen, reines Java wie in der Android-App.
    implementation(libs.zxing.core)
    // Zeilen zwischen Electron-Oberfläche und Kern-Hilfsprozess (helfer/Kernprotokoll.kt), wie im Kern.
    implementation(libs.kotlinx.serialization.json)
    // Videos im Chat abspielen (Wahl des Eigentümers 19.12.2026): FFmpeg über JavaCV, aus dem Arbeitsspeicher. Von
    // JavaCV nur das Gerüst (FFmpegFrameGrabber), ohne OpenCV, Tesseract und Kameratreiber, die es sonst mitzieht.
    implementation(libs.javacv) { isTransitive = false }
    implementation(libs.javacpp)
    implementation(libs.ffmpeg)
    // Die nativen Teile nur für das System, auf dem gebaut wird (Windows beim Paket, Linux in der CI).
    runtimeOnly(variantOf(libs.javacpp) { classifier(bytedecoSystem) })
    runtimeOnly(variantOf(libs.ffmpeg) { classifier(bytedecoSystem) })
    // Sprachnachrichten: AAC vom Handy abspielen (JAAD), Opus aufnehmen und abspielen (Concentus). Beide reines Java.
    implementation(libs.jaad)
    implementation(libs.concentus)
    testImplementation(libs.kotlin.test.junit)
}

// Die Serveradresse steht nicht im Code, sondern kommt wie in der Android-App aus `rohrpost.linkRechner`
// (gradle.properties) in eine erzeugte Ressource.
val serverAdresse = layout.buildDirectory.dir("erzeugt/server")
val serverAdresseSchreiben = tasks.register("serverAdresseSchreiben") {
    val rechner = providers.gradleProperty("rohrpost.linkRechner")
    val ziel = serverAdresse
    inputs.property("rechner", rechner)
    outputs.dir(ziel)
    doLast {
        require(Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?([.][a-z0-9]([a-z0-9-]*[a-z0-9])?)+").matches(rechner.get())) {
            "rohrpost.linkRechner ist kein Rechnername"
        }
        ziel.get().file("serveradresse.txt").asFile.apply { parentFile.mkdirs() }.writeText("https://" + rechner.get())
    }
}
sourceSets.main { resources.srcDir(serverAdresseSchreiben.map { serverAdresse }) }

// Schrift und Lizenzhinweise (Nunito, Lucide) liegen einmal in der Android-App und kommen von dort in das
// PC-Programm, damit es keine zweite Kopie im Repo gibt (Design „Ruhig“, docs/DESIGN.md).
val gestaltung = layout.buildDirectory.dir("erzeugt/gestaltung")
val gestaltungKopieren = tasks.register<Sync>("gestaltungKopieren") {
    from(rootProject.file("android/src/main/res/font/nunito.ttf")) { into("schrift") }
    from(rootProject.file("android/src/main/assets/acknowledgments")) {
        include("nunito.md", "lucide.md")
        into("acknowledgments")
    }
    into(gestaltung)
}
sourceSets.main { resources.srcDir(gestaltungKopieren.map { gestaltung }) }

// Alles, was der Kern-Hilfsprozess der Electron-Oberfläche zum Laufen braucht (tools/pc-electron.ps1).
tasks.register<Sync>("helferOrdner") {
    from(tasks.named("jar"))
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("helfer/lib"))
    // Two libraries can ship a jar of the same name (androidx and JetBrains "runtime-desktop", only one with classes).
    // The source folder, a checksum in the Gradle cache, keeps both.
    eachFile { name = "${file.parentFile.name.take(8)}-$name" }
}

// The tests (check.sh and CI) also build the helper folder, so a break there does not first show up on the PC.
tasks.named("test") { dependsOn("helferOrdner") }

compose.desktop {
    application {
        mainClass = "de.m3n5ch.rohrpost.desktop.MainKt"
        nativeDistributions {
            // Der Installer entsteht am Windows-PC mit `tools/paket.ps1` (Paket D6).
            targetFormats(TargetFormat.Msi)
            packageName = "Rohrpost"
            // MSI verlangt MAJOR.MINOR.BUILD mit MAJOR ab 1: aus VERSION „0.102“ wird „1.102.0“ (steigt mit jeder Fassung).
            packageVersion = rootProject.layout.projectDirectory.file("VERSION").asFile.readText().trim().split(".").let { "1.${it[1]}.0" }
            // Was die mitgelieferte Java-Laufzeit über den Standard hinaus braucht (`:desktop:suggestRuntimeModules`). Ohne
            // java.net.http lädt das Sprachmodell im installierten Programm nicht, aus dem Quelltext fiele es nie auf.
            modules("java.instrument", "java.management", "java.net.http", "jdk.unsupported")
            windows {
                menuGroup = "Rohrpost"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "bdeda4f2-c477-4b00-b82f-aef6520620da"
                iconFile.set(layout.projectDirectory.file("msix/rohrpost.ico"))
            }
            // whisper.cpp für die Abschrift liegt dem Paket bei (paket-ressourcen/windows-x64/whisper, Binärdateien nicht im Repo).
            appResourcesRootDir.set(layout.projectDirectory.dir("paket-ressourcen"))
        }
    }
}

// Paketbau (D6): Vor dem Installer muss alles Beizulegende stimmen. whisper.cpp gegen SHA256SUMS, dazu VC++-Laufzeit,
// Lizenz und RingRTC (DLL und Klassen). Fehlt etwas, bricht der Bau ab, statt ein Paket ohne Anrufe oder Abschrift zu liefern.
val paketRessourcen = layout.projectDirectory.dir("paket-ressourcen/windows-x64")
val paketPruefen = tasks.register("paketPruefen") {
    description = "Prüft, dass whisper.cpp (Summen), VC++-Laufzeit, Lizenz und RingRTC für den Installer bereitliegen."
    val ordner = paketRessourcen
    inputs.dir(ordner)
    doLast {
        val whisper = ordner.dir("whisper").asFile
        val summen = whisper.resolve("SHA256SUMS").readLines().filter { it.isNotBlank() }.map { it.trim().split(Regex("\\s+"), 2) }
        check(summen.size == 13) { "SHA256SUMS: 13 Dateien erwartet" }
        val fehler = mutableListOf<String>()
        for ((summe, name) in summen) {
            val datei = whisper.resolve(name)
            if (!datei.isFile) { fehler += "fehlt: whisper/$name"; continue }
            val ist = MessageDigest.getInstance("SHA-256").digest(datei.readBytes()).joinToString("") { "%02x".format(it) }
            if (ist != summe) fehler += "falsche Summe: whisper/$name"
        }
        for (name in listOf("msvcp140.dll", "vcruntime140.dll", "vcruntime140_1.dll", "vcomp140.dll", "LICENSE")) {
            if (!whisper.resolve(name).isFile) fehler += "fehlt: whisper/$name"
        }
        for (name in listOf("ringrtc_jvm.dll", "ringrtc-jvm.jar", "LICENSE", "lizenzen/rust.md", "lizenzen/webrtc.md")) {
            if (!ordner.dir("ringrtc").asFile.resolve(name).isFile) fehler += "fehlt: ringrtc/$name"
        }
        check(fehler.isEmpty()) { "Paket unvollständig (tools\\paket.ps1 legt alles ab):\n" + fehler.joinToString("\n") }
    }
}
// Jede Bibliothek im Programm braucht einen Lizenzhinweis im Paket (paket-ressourcen/common/lizenzen/LIESMICH.md).
val lizenzenPruefen = tasks.register("lizenzenPruefen") {
    description = "Prüft, dass jede Maven-Gruppe der PC-App in der Lizenzübersicht des Pakets steht."
    val uebersicht = layout.projectDirectory.file("paket-ressourcen/common/lizenzen/LIESMICH.md").asFile
    val gruppen = configurations.named("runtimeClasspath").flatMap { k ->
        k.incoming.artifacts.resolvedArtifacts.map { l ->
            l.mapNotNull { (it.id.componentIdentifier as? ModuleComponentIdentifier)?.group }.toSortedSet().toList()
        }
    }
    inputs.file(uebersicht)
    inputs.property("gruppen", gruppen)
    doLast {
        val genannt = Regex("^\\| `([^`]+)`", RegexOption.MULTILINE).findAll(uebersicht.readText()).map { it.groupValues[1] }.toSet()
        fun passt(gruppe: String) = genannt.any { if (it.endsWith(".*")) gruppe.startsWith(it.removeSuffix("*")) else gruppe == it }
        val fehlt = gruppen.get().filterNot(::passt)
        check(fehlt.isEmpty()) { "Ohne Lizenzhinweis in LIESMICH.md: $fehlt" }
        val ordner = uebersicht.parentFile
        val texte = Regex("`([A-Za-z0-9.-]+[.](?:md|txt))`").findAll(uebersicht.readText()).map { it.groupValues[1] }.toSet()
        val leer = texte.filterNot { ordner.resolve(it).isFile }
        check(leer.isEmpty()) { "In LIESMICH.md genannt, aber nicht da: $leer" }
    }
}
tasks.named<Test>("test") {
    dependsOn(lizenzenPruefen)
    // Ein eigener Datenordner statt des echten (`datenordner()`): Sonst schreiben gleichzeitige Läufe auf demselben Rechner
    // in dieselbe Logdatei, und am PC des Entwicklers landete sie im Protokoll der echten App.
    environment("APPDATA", temporaryDir.resolve("appdata").path)
    // Volle Stapelspur im Log: Die Kurzform nennt nur die Zeile im Test, damit lässt sich ein Wackler auf dem Rechner
    // der CI nicht aufklären.
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
paketPruefen.configure { dependsOn(lizenzenPruefen) }

tasks.matching { it.name == "packageMsi" || it.name == "createDistributable" || it.name == "packageDistributionForCurrentOS" }
    .configureEach { dependsOn(paketPruefen) }

// Store-Paket (MSIX, docs/MICROSOFT-STORE.md): legt den Paketinhalt nach build/msix/inhalt, `tools/paket.ps1 -Store`
// packt ihn. Die Identität aus dem Partner Center steht in desktop/msix/identitaet.properties (nicht im Repo), ohne sie
// entsteht ein Testpaket. Das Programm selbst ist dasselbe wie im MSI.
val msixOrdner = tasks.register<Sync>("msixOrdner") {
    description = "Legt den Inhalt des Store-Pakets (MSIX) nach build/msix/inhalt."
    dependsOn("createDistributable")
    val fassung = rootProject.layout.projectDirectory.file("VERSION").asFile.readText().trim().split(".")
    val identitaet = layout.projectDirectory.file("msix/identitaet.properties").asFile
    val vorlage = layout.projectDirectory.file("msix/AppxManifest.xml").asFile
    val windows = System.getProperty("os.name").lowercase().startsWith("windows")
    inputs.files(identitaet, vorlage)
    inputs.property("fassung", fassung)
    from(layout.buildDirectory.dir("compose/binaries/main/app/Rohrpost"))
    from(layout.projectDirectory.dir("msix/bilder")) { into("Bilder") }
    into(layout.buildDirectory.dir("msix/inhalt"))
    doLast {
        val angaben = Properties()
        if (identitaet.isFile) identitaet.reader().use { angaben.load(it) } else logger.lifecycle("Ohne msix/identitaet.properties: Testpaket, nicht für den Store.")
        fun angabe(name: String, test: String): String =
            if (identitaet.isFile) checkNotNull(angaben.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }) { "$name fehlt in identitaet.properties" } else test
        val name = angabe("name", "Rohrpost.Test")
        val herausgeber = angabe("herausgeber", "CN=Rohrpost-Test")
        // Die Store-Fassung braucht vier Teile, der letzte gehört dem Store und bleibt 0.
        val werte = mapOf(
            "name" to name, "herausgeber" to herausgeber, "herausgeberName" to angabe("herausgeberName", "Rohrpost-Test"),
            "titel" to angabe("titel", "Rohrpost Test"), "version" to "1.${fassung[1]}.0.0",
        )
        val manifest = werte.entries.fold(vorlage.readText()) { text, (k, v) ->
            text.replace("{{$k}}", v.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;"))
        }
        check("{{" !in manifest.replace("{{…}}", "")) { "AppxManifest.xml: Platzhalter ohne Wert" }
        val ziel = destinationDir
        ziel.resolve("AppxManifest.xml").writeText(manifest)

        // Paketfamilie = Name + Kürzel des Herausgebers: die ersten 64 Bit von SHA-256 (UTF-16LE), in Crockfords Base32.
        val bits = MessageDigest.getInstance("SHA-256").digest(herausgeber.toByteArray(Charsets.UTF_16LE)).take(8)
            .joinToString("") { (it.toInt() and 0xff).toString(2).padStart(8, '0') } + "0"
        val familie = name + "_" + bits.chunked(5).joinToString("") { "0123456789abcdefghjkmnpqrstvwxyz"[it.toInt(2)].toString() }

        // Zweite Startdatei wie von `jpackage --add-launcher`: dasselbe Programm, Einstellungen aus der gleichnamigen .cfg.
        // So startet Windows Rohrpost beim Anmelden mit `--hintergrund`, der Autostart im Manifest kennt keine Parameter.
        val exe = ziel.resolve(if (windows) "Rohrpost.exe" else "bin/Rohrpost")
        val cfg = ziel.resolve(if (windows) "app/Rohrpost.cfg" else "lib/app/Rohrpost.cfg")
        val zeilen = cfg.readLines()
        check("[JavaOptions]" in zeilen && "[ArgOptions]" !in zeilen) { "Rohrpost.cfg hat eine unerwartete Form" }
        val mitFamilie = zeilen.flatMap { if (it == "[JavaOptions]") listOf(it, "java-options=-Drohrpost.paketfamilie=$familie") else listOf(it) }
        cfg.setWritable(true)
        cfg.writeText(mitFamilie.joinToString("\n", postfix = "\n"))
        cfg.resolveSibling("RohrpostHintergrund.cfg").writeText((mitFamilie + listOf("", "[ArgOptions]", "arguments=--hintergrund")).joinToString("\n", postfix = "\n"))
        exe.copyTo(exe.resolveSibling("RohrpostHintergrund." + exe.extension).let { if (windows) it else it.resolveSibling("RohrpostHintergrund") }, overwrite = true).setExecutable(true)
        logger.lifecycle("Paketfamilie: $familie")
    }
}

// Die nativen Teile der Oberfläche (Skia) gibt es je Betriebssystem. Für gradle/verification-metadata.xml
// müssen Linux (CI) und Windows (der PC des Eigentümers) aufgelöst sein, nicht nur der Rechner, auf dem gebaut wird.
val alleSysteme: Configuration = configurations.detachedConfiguration(
    dependencies.create("org.jetbrains.compose.desktop:desktop-jvm-linux-x64:${libs.versions.composeMultiplatform.get()}"),
    dependencies.create("org.jetbrains.compose.desktop:desktop-jvm-windows-x64:${libs.versions.composeMultiplatform.get()}"),
    dependencies.create("org.jetbrains.skiko:skiko-awt-runtime-linux-x64:${libs.versions.skiko.get()}"),
    dependencies.create("org.jetbrains.skiko:skiko-awt-runtime-windows-x64:${libs.versions.skiko.get()}"),
    dependencies.create("org.bytedeco:javacpp:${libs.versions.javacv.get()}:linux-x86_64"),
    dependencies.create("org.bytedeco:javacpp:${libs.versions.javacv.get()}:windows-x86_64"),
    dependencies.create("org.bytedeco:ffmpeg:${libs.versions.ffmpeg.get()}:linux-x86_64"),
    dependencies.create("org.bytedeco:ffmpeg:${libs.versions.ffmpeg.get()}:windows-x86_64"),
)
tasks.register("alleSystemeAufloesen") {
    description = "Löst die Skia-Bibliotheken für Linux und Windows auf (für gradle/verification-metadata.xml)."
    val dateien: FileCollection = alleSysteme
    inputs.files(dateien)
    doLast {
        val namen = dateien.files.map { it.name }
        for (system in listOf("linux-x64", "windows-x64")) {
            check(namen.any { "skiko-awt-runtime-$system" in it }) { "Skia für $system nicht aufgelöst" }
        }
        for (system in listOf("linux-x86_64", "windows-x86_64")) {
            check(namen.any { it.startsWith("ffmpeg-") && system in it }) { "FFmpeg für $system nicht aufgelöst" }
        }
    }
}
