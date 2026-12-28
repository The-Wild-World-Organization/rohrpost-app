// Woher Bibliotheken und Plugins kommen (Paket 7f): Android und AndroidX nur von Google,
// libsignal nur aus dem Maven-Repo von Signal, damit kein gleichnamiges Paket aus einer anderen Quelle
// sie ersetzen kann. Alles andere nur von Maven Central. Das Gradle Plugin Portal fehlt mit Absicht,
// denn dort darf jeder Plugins hochladen, und alle Plugins von Rohrpost liegen bei Google oder Maven Central.
//
// libsignal: Auf Maven Central liegt nur noch die alte Fassung 0.86.5 (Stand 06.12.2026), neuere gibt es nur
// unter build-artifacts.signal.org. Die alten Fassungen auf Maven Central sind damit ausgesperrt.
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("com[.]android.*")
                includeGroupByRegex("androidx.*")
            }
        }
        google {
            name = "GoogleWeitere"
            content { includeGroupByRegex("com[.]google.*") }
        }
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("com[.]android.*")
                includeGroupByRegex("androidx.*")
            }
        }
        exclusiveContent {
            forRepository {
                maven {
                    name = "Signal"
                    url = uri("https://build-artifacts.signal.org/libraries/maven/")
                }
            }
            filter { includeGroup("org.signal") }
        }
        google {
            name = "GoogleWeitere"
            content { includeGroupByRegex("com[.]google.*") }
        }
        mavenCentral()
    }
}

rootProject.name = "rohrpost"
include(":kern", ":gestaltung", ":server", ":android", ":desktop")

// Fehlt im öffentlichen Stand (tools/oeffentlich.py).
if (file("haertetest").isDirectory) include(":haertetest")
