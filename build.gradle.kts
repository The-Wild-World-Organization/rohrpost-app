plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.jetbrains.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
}

// Version für alle Teile von Rohrpost: Major und Minor aus VERSION, die dritte Stelle ist die Zahl der
// Commits. Die stimmt auf jedem Rechner gleich und steigt mit jedem Commit, so ersetzt jede neue APK die
// alte. Dazu der kurze Hash des Commits für /health und die Anzeige in der App. Ohne Git 0 und „unbekannt“.
val basis: String = file("VERSION").readText().trim().also {
    require(Regex("[0-9]+[.][0-9]+").matches(it)) { "VERSION muss die Form Major.Minor haben" }
}
val commits: Int = runCatching {
    providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }.standardOutput.asText.get().trim().toInt()
}.getOrNull()?.takeIf { it in 1..2_000_000 } ?: 0
val commit: String = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short=7", "HEAD") }.standardOutput.asText.get().trim()
}.getOrNull()?.takeIf { Regex("[0-9a-f]{7,40}").matches(it) } ?: "unbekannt"
// Die Neuigkeiten (CHANGELOG.md, gezeigt unter <server>/hilfe/neu) beginnen immer mit der Version aus VERSION.
// So kommt keine neue Version ohne ein Wort für Mia hinaus. VERSION und CHANGELOG.md ändert nur der Workflow
// „Version“ nach dem Merge (tools/version.sh), PRs legen Schnipsel in changelog/ ab.
file("CHANGELOG.md").readLines().firstOrNull { it.startsWith("## ") }.let { erste ->
    require(erste != null && erste.startsWith("## $basis · ")) { "CHANGELOG.md muss mit „## $basis · <Datum>“ beginnen" }
}
extra["rohrpostCommits"] = commits
// Ein flacher Klon zählt nur einen Teil der Commits. Für den Play-Testkanal muss der versionCode aber stimmen und steigen.
extra["rohrpostFlach"] = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--is-shallow-repository") }.standardOutput.asText.get().trim() != "false"
}.getOrDefault(true)
extra["rohrpostVersion"] = "$basis.$commits"
extra["rohrpostCommit"] = commit
