import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Gemeinsames Regelwerk des Designs „Ruhig“ (docs/DESIGN.md): Farben, Rundungen, Abstände und Schriftstufen als
// reine Zahlen, ohne Compose und ohne Bibliothek. Android (`ui/Thema.kt`) und PC (`desktop/.../Thema.kt`) lesen
// nur von hier, damit eine Farbe an einer Stelle geändert wird und auf beiden Geräten gleich aussieht.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvm.get()))
        allWarningsAsErrors.set(true)
    }
}
