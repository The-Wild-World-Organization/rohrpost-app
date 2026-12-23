import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Kern von Rohrpost: Protokoll über libsignal, später Datenmodell und Netz. Läuft auf der JVM (Tests,
// später der Server) und auf Android. libsignal bleibt hinter einer schmalen eigenen Schicht (AGENTS.md).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

// Version und Commit für die Anzeige (`Rohrpost.VERSION`, `Rohrpost.COMMIT`), aus dem Wurzelprojekt.
val baustandErzeugen = tasks.register("baustandErzeugen") {
    val version = rootProject.extra["rohrpostVersion"] as String
    val commit = rootProject.extra["rohrpostCommit"] as String
    val ziel = layout.buildDirectory.dir("generated/baustand/kotlin")
    inputs.property("version", version)
    inputs.property("commit", commit)
    outputs.dir(ziel)
    doLast {
        val datei = ziel.get().file("de/m3n5ch/rohrpost/kern/Baustand.kt").asFile
        datei.parentFile.mkdirs()
        datei.writeText(
            """
            |package de.m3n5ch.rohrpost.kern
            |
            |// Erzeugt von kern/build.gradle.kts, nicht von Hand ändern.
            |internal object Baustand {
            |    const val VERSION = "$version"
            |    const val COMMIT = "$commit"
            |}
            |""".trimMargin(),
        )
    }
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvm.get())) }
    }
    android {
        namespace = "de.m3n5ch.rohrpost.kern"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        // Fest, weil das SDK auf dem Rechner der CI nur lesbar ist und nichts nachgeladen werden kann.
        buildToolsVersion = libs.versions.androidBuildTools.get()
        minSdk = libs.versions.androidMinSdk.get().toInt()
        withHostTest {}
        compilerOptions { jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvm.get())) }
    }
    compilerOptions { allWarningsAsErrors.set(true) }

    sourceSets {
        commonMain {
            kotlin.srcDir(baustandErzeugen)
            dependencies {
                // Die Klassen von libsignal kommen auf beiden Zielen aus libsignal-client.
                implementation(libs.libsignal.client)
                // Seit M5: Zustellung über die Schnittstelle des Servers (docs/SERVER.md).
                // `api`, weil die App den OkHttpClient vorgeben kann (Brieftraeger).
                api(libs.okhttp)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        androidMain.dependencies {
            // Bringt die nativen Bibliotheken für Android-Geräte mit.
            implementation(libs.libsignal.android)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test.junit)
        }
    }
}
