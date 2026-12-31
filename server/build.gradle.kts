import java.util.zip.ZipFile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Server von Rohrpost (Kotlin mit Ktor und MariaDB, Ausnahme von der Technik-Richtlinie, siehe AGENTS.md).
// Er sieht nur Chiffretext und Kennungen, nie Klartext. Prekey-Pakete prüft er mit dem Kern.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvm.get()))
        allWarningsAsErrors.set(true)
    }
}

application {
    mainClass.set("de.m3n5ch.rohrpost.server.MainKt")
}

// Version und Commit für /health, aus dem Wurzelprojekt.
val baustandErzeugen = tasks.register("baustandErzeugen") {
    val version = rootProject.extra["rohrpostVersion"] as String
    val commit = rootProject.extra["rohrpostCommit"] as String
    val ziel = layout.buildDirectory.dir("generated/baustand/kotlin")
    inputs.property("version", version)
    inputs.property("commit", commit)
    outputs.dir(ziel)
    doLast {
        val datei = ziel.get().file("de/m3n5ch/rohrpost/server/Baustand.kt").asFile
        datei.parentFile.mkdirs()
        datei.writeText(
            """
            |package de.m3n5ch.rohrpost.server
            |
            |// Erzeugt von server/build.gradle.kts, nicht von Hand ändern.
            |internal object Baustand {
            |    const val VERSION = "$version"
            |    const val COMMIT = "$commit"
            |}
            |""".trimMargin(),
        )
    }
}
sourceSets.main { kotlin.srcDir(baustandErzeugen) }

// Die Neuigkeiten für /hilfe/neu kommen aus CHANGELOG.md im Wurzelordner, der einzigen Quelle (Hilfe.kt).
tasks.processResources {
    from(rootProject.layout.projectDirectory.file("CHANGELOG.md")) { into("web") }
    // Nunito für die Infoseite (hilfe.css), dieselbe Datei wie in der App, damit es nur eine Fassung gibt.
    from(rootProject.layout.projectDirectory.file("android/src/main/res/font/nunito.ttf")) { into("web") }
}

// Werkzeuge für den Play-Testkanal (PlayHochladen.java, PlayEintrag.java, PlayFingerabdruck.java), nicht Teil des
// Servers und nicht im Serverpaket, mit Tests in `test`. Nur für den Release-Runner (AGENTS.md, Verteilung):
// `./gradlew :server:playHochladen -PplayBundle=<.aab>`, der JSON-Schlüssel des Dienstkontos kommt als Pfad in
// PLAY_DIENSTKONTO und wird nur von diesen Werkzeugen gelesen.
val play: SourceSet by sourceSets.creating
dependencies {
    testImplementation(play.output)
}
tasks.register<JavaExec>("playHochladen") {
    description = "Lädt das App Bundle von Rohrpost in den internen Test der Play Console."
    classpath(play.runtimeClasspath)
    mainClass.set("de.m3n5ch.rohrpost.play.PlayHochladen")
    val bundle = providers.gradleProperty("playBundle").orElse("")
    val status = providers.gradleProperty("playStatus").orElse("completed")
    argumentProviders.add(CommandLineArgumentProvider { listOf("de.m3n5ch.rohrpost", bundle.get(), "internal", status.get()) })
}

// Store-Eintrag (Texte und Bilder aus play/rohrpost/, PlayEintrag.java) und Fingerabdruck der App-Signatur für
// assetlinks.json (PlayFingerabdruck.java). Wie playHochladen nur mit PLAY_DIENSTKONTO, gestartet von Hand
// (Knopf-Workflow). `-PplayVersion=<versionCode>` wählt ein Bundle, sonst nimmt es das höchste.
tasks.register<JavaExec>("playEintrag") {
    description = "Legt Texte und Bilder aus play/rohrpost/ als Store-Eintrag in die Play Console."
    classpath(play.runtimeClasspath)
    mainClass.set("de.m3n5ch.rohrpost.play.PlayEintrag")
    val ordner = rootProject.layout.projectDirectory.dir("play/rohrpost").asFile.path
    argumentProviders.add(CommandLineArgumentProvider { listOf("de.m3n5ch.rohrpost", ordner) })
}
tasks.register<JavaExec>("playFingerabdruck") {
    description = "Gibt den SHA-256-Fingerabdruck der App-Signatur von Play aus."
    classpath(play.runtimeClasspath)
    mainClass.set("de.m3n5ch.rohrpost.play.PlayFingerabdruck")
    val version = providers.gradleProperty("playVersion").orElse("")
    argumentProviders.add(CommandLineArgumentProvider { listOf("de.m3n5ch.rohrpost", version.get()) })
}

// Serverpaket (`:server:installDist`, in der CI als Artefakt `serverpaket`): bin/server, lib/ und die Datei
// BAUSTAND, aus der der Deploy Version und Commit liest, ohne das Programm zu starten.
val baustandDatei = tasks.register("baustandDatei") {
    val version = rootProject.extra["rohrpostVersion"] as String
    val commit = rootProject.extra["rohrpostCommit"] as String
    val ziel = layout.buildDirectory.file("generated/baustand/BAUSTAND")
    inputs.property("version", version)
    inputs.property("commit", commit)
    outputs.file(ziel)
    doLast { ziel.get().asFile.writeText("version=$version\ncommit=$commit\n") }
}

// libsignal im Serverpaket: Liegt die native Bibliothek im Jar, kopiert libsignal sie bei jedem
// Start nach java.io.tmpdir und lädt sie dort, und zwar zuerst die Testfassung `libsignal_jni_testing_amd64.so`
// (255 MiB, `Native.kt` in libsignal). Unter systemd ist das PrivateTmp, auf unserem Server ein tmpfs, also Arbeitsspeicher.
// Deshalb kommt libsignal-client ohne jede eingebettete Bibliothek ins Paket, und die Fassung für Linux x86_64
// liegt als `lib/native/libsignal_jni.so` daneben. libsignal findet dann im Jar nichts, die Testfassung auch
// nicht auf der Platte, und lädt `signal_jni` über `java.library.path` (setzt das Startskript) direkt von dort.
// Die Tests und `:server:run` nehmen weiter das unveränderte Jar. Das Paket läuft damit nur noch unter Linux x86_64,
// wie auf unserem Server (`server.bat` und macOS fänden libsignal nicht mehr).
val libsignalJar = configurations.runtimeClasspath.get().filter { it.name.startsWith("libsignal-client-") }
val libsignalOhneNative = tasks.register<Zip>("libsignalOhneNative") {
    from(provider { libsignalJar.map { zipTree(it) } })
    exclude("**/*.so", "**/*.dylib", "**/*.dll")
    archiveFileName.set("libsignal-ohne-native-${libs.versions.libsignal.get()}.jar")
    destinationDirectory.set(layout.buildDirectory.dir("libsignal"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
val libsignalNative = tasks.register<Sync>("libsignalNative") {
    from(provider { libsignalJar.map { zipTree(it) } }) {
        include("libsignal_jni_amd64.so")
        rename { "libsignal_jni.so" }
    }
    into(layout.buildDirectory.dir("libsignal/native"))
    doLast {
        check(destinationDir.resolve("libsignal_jni.so").isFile) { "libsignal_jni_amd64.so fehlt im Jar von libsignal" }
    }
}
distributions.main {
    contents {
        from(baustandDatei)
        exclude("**/libsignal-client-*.jar")
        into("lib") { from(libsignalOhneNative) }
        into("lib/native") { from(libsignalNative) }
    }
}
tasks.startScripts {
    classpath = classpath!!.filter { !it.name.startsWith("libsignal-client-") } + files(libsignalOhneNative)
    // Nur im Startskript, nicht über `application`, sonst bekäme auch `:server:run` den Platzhalter.
    defaultJvmOpts = listOf("-Djava.library.path=APP_HOME_PLATZHALTER/lib/native")
    // Gradle sieht genau dafür das Nachbearbeiten vor (Kommentar über DEFAULT_JVM_OPTS im Startskript).
    doLast {
        val unix = unixScript
        unix.writeText(unix.readText().replace("APP_HOME_PLATZHALTER", "'\"\$APP_HOME\"'"))
        val windows = windowsScript
        windows.writeText(windows.readText().replace("APP_HOME_PLATZHALTER", "%APP_HOME%"))
    }
}
// Rauchtest des fertigen Pakets, läuft mit `:server:test`, also in jeder CI (installDist selbst baut die CI nur auf
// main): `bin/server zertifikat` erzeugt Schlüssel mit libsignal, ohne Datenbank. Die Schlüssel sind Wegwerfschlüssel
// im Build-Ordner und werden gleich gelöscht. `java.io.tmpdir` zeigt dabei auf eine Datei statt auf einen Ordner:
// Will libsignal dort etwas ablegen, scheitert der Start (Löschen beim Beenden würde es sonst verbergen). Nur unter
// Linux, das Startskript ist ein Shellskript.
val serverpaketPruefen = tasks.register<Exec>("serverpaketPruefen") {
    description = "Startet das Serverpaket einmal und prüft, dass libsignal von der Platte lädt."
    dependsOn(tasks.installDist)
    onlyIf { org.gradle.internal.os.OperatingSystem.current().isLinux }
    val paket = layout.buildDirectory.dir("install/server").get().asFile
    val probe = layout.buildDirectory.dir("serverpaket-probe").get().asFile
    val temp = probe.resolve("kein-ordner")
    val zertifikat = probe.resolve("zertifikat")
    executable = paket.resolve("bin/server").path
    args("zertifikat", zertifikat.path)
    environment("JAVA_OPTS", "-Djava.io.tmpdir=${temp.path}")
    doFirst {
        probe.deleteRecursively()
        probe.mkdirs()
        temp.writeText("")
    }
    doLast {
        check(zertifikat.isFile) { "bin/server zertifikat hat keine Datei angelegt" }
        probe.deleteRecursively()
    }
}
tasks.test { dependsOn(serverpaketPruefen) }

// Im fertigen Paket darf libsignal nichts mehr in ein Temp-Verzeichnis kopieren können.
tasks.installDist {
    doLast {
        val lib = destinationDir.resolve("lib")
        check(lib.resolve("native/libsignal_jni.so").isFile) { "lib/native/libsignal_jni.so fehlt" }
        lib.listFiles { f -> f.name.endsWith(".jar") }!!.forEach { jar ->
            ZipFile(jar).use { zip ->
                val nativ = zip.entries().asSequence().any { e -> listOf(".so", ".dylib", ".dll").any { e.name.endsWith(it) } }
                check(!nativ) { "${jar.name} enthält eine native Bibliothek" }
            }
        }
        check(destinationDir.resolve("bin/server").readText().contains("-Djava.library.path='\"\$APP_HOME\"'/lib/native")) {
            "bin/server setzt java.library.path nicht"
        }
    }
}

dependencies {
    implementation(project(":kern"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.mariadb.jdbc)
    implementation(libs.hikaricp)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.websockets)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.h2)
}

// Mit ROHRPOST_TEST_DB (JDBC-Adresse einer leeren Wegwerf-Datenbank) laufen die Tests gegen MariaDB,
// sonst gegen H2 im Modus MariaDB. Die Adresse ist eine Einstellung, keine Zugangsdaten im Repo.
tasks.test {
    // Der Test mit über 100 MB großem Anhang (in Teilen) braucht mehr Arbeitsspeicher als der Standard.
    maxHeapSize = "2g"
    System.getenv("ROHRPOST_TEST_DB")?.let { environment("ROHRPOST_TEST_DB", it) }
    inputs.property("testDb", System.getenv("ROHRPOST_TEST_DB") ?: "h2")
}
