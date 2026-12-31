package de.m3n5ch.rohrpost.server

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/**
 * Ablage für verschlüsselte Anhänge (Format im Kern, `Anhang.kt`): eine Datei je Anhang, benannt nach einer
 * zufälligen UUID. Der Server sieht nur Chiffretext, Schlüssel und Prüfsumme reisen in der Nachricht. Wer die
 * Kennung kennt und angemeldet ist, kann laden. Nach 30 Tagen räumt [Speicher.aufraeumen] auf.
 *
 * Seit M7 liegen im Unterordner `sicherungen` die verschlüsselten Sicherungen der Konten (Format im Kern,
 * `Sicherung.kt`), eine Datei je Konto, benannt nach dem Konto. Eine neue ersetzt die alte erst, wenn sie ganz
 * angekommen ist. Sie bleiben, bis das Konto eine neue schickt, und kommen mit dem Ordner in die Sicherung
 * des Servers.
 *
 * Seit M7c liegen daneben die gesicherten Anhänge eines Kontos (`sicherungen/<konto>.anhaenge/<sha256>`), genau
 * in der verschlüsselten Form, in der sie über den Server gingen, benannt nach ihrer Prüfsumme (SHA-256 über den
 * ganzen verschlüsselten Anhang, wie in der Nachricht). Der Server prüft beim Ablegen, dass Name und Inhalt
 * zusammenpassen. Den Schlüssel kennt nur die Sicherung selbst.
 */
class Anhaenge(private val ordner: Path) {
    private val sicherungen = ordner.resolve("sicherungen")
    private val teile = ordner.resolve("teile")

    /** Für den [Rueckspielwaechter]: Liegt hier, weil dieser Ordner bis auf `sicherungen` nicht mitgesichert wird. */
    internal val zaehlerstand: Path = ordner.resolve(ZAEHLERSTAND)

    init {
        Files.createDirectories(ordner)
        Files.createDirectories(sicherungen)
        Files.createDirectories(teile)
    }

    // --- Anhänge in Teilen (seit „Große Videos“) -----------------------------------------------------------

    /**
     * Belegter Platz der Anhänge (fertige und angefangene in Teilen, ohne die Sicherungen, die haben eigene Grenzen).
     * Die Anhänge kommen höchstens in die Hunderte, ein Durchlauf ist billig.
     */
    fun belegt(): Long {
        fun summe(ordner: Path): Long = Files.list(ordner).use { liste ->
            // Der Zählerstand wird laufend ersetzt, seine Datei kann schon wieder weg sein.
            liste.filter { !it.fileName.toString().startsWith(ZAEHLERSTAND) }.toList()
                .sumOf { if (Files.isDirectory(it)) (if (it == sicherungen) 0L else summe(it)) else Files.size(it) }
        }
        return summe(ordner)
    }

    /**
     * Legt ein Hochladen in Teilen für [konto] an (für Anhänge über der Grenze von Cloudflare je Anfrage) und liefert die
     * künftige Kennung. Je Konto höchstens [offenMax] angefangene, sonst `null`.
     */
    fun teileAnlegen(konto: String, offenMax: Int): String? {
        require(Zugang.istKonto(konto)) { "Konto ist keine UUID" }
        val offen = Files.list(teile).use { liste -> liste.filter { Files.isDirectory(it) }.toList() }
            .count { runCatching { Files.readString(it.resolve(BESITZER)) }.getOrNull() == konto }
        if (offen >= offenMax) return null
        val kennung = UUID.randomUUID().toString()
        val ordner = teile.resolve(kennung)
        Files.createDirectories(ordner)
        Files.writeString(ordner.resolve(BESITZER), konto)
        return kennung
    }

    /** Ob [kennung] ein angefangenes Hochladen in Teilen ist. */
    fun teileOffen(kennung: String): Boolean {
        require(Zugang.istKonto(kennung)) { "Kennung ist keine UUID" }
        return Files.isDirectory(teile.resolve(kennung))
    }

    /** Schreibt Teil [nummer] (höchstens [hoechstens] Bytes), ein erneutes Senden ersetzt ihn. Liefert die Größe oder `null`. */
    suspend fun teilSpeichern(kennung: String, nummer: Int, kanal: ByteReadChannel, hoechstens: Long, gesamtMax: Long): Long? {
        require(Zugang.istKonto(kennung)) { "Kennung ist keine UUID" }
        val ordner = teile.resolve(kennung)
        val groesse = schreiben(kanal, hoechstens, ordner.resolve(".$nummer.${UUID.randomUUID()}.teil"), ordner.resolve(nummer.toString()))
            ?: return null
        // Alle Teile zusammen dürfen nicht mehr sein als der größte Anhang, sonst fiele es erst bei „fertig“ auf.
        val summe = Files.list(ordner).use { liste -> liste.filter { it.fileName.toString() != BESITZER }.toList().sumOf { Files.size(it) } }
        if (summe > gesamtMax) {
            Files.deleteIfExists(ordner.resolve(nummer.toString()))
            return null
        }
        return groesse
    }

    /**
     * Fügt die Teile 0 bis [anzahl] − 1 zu einem Anhang zusammen (höchstens [hoechstens] Bytes) und räumt auf. Liefert die
     * Größe, oder `null`, wenn ein Teil fehlt oder es zu viel ist (dann bleiben die Teile, damit nachgeschickt werden kann).
     * Die Teile bleiben auch danach liegen, bis der Aufrufer den Anhang eingetragen und [teileLoeschen] gerufen hat, so
     * lässt sich ein gescheitertes „fertig“ wiederholen. Jeder Aufruf schreibt in eine eigene Datei, gleichzeitige stören sich nicht.
     */
    fun teileZusammenfuegen(kennung: String, anzahl: Int, hoechstens: Long): Long? {
        require(Zugang.istKonto(kennung)) { "Kennung ist keine UUID" }
        val quelle = teile.resolve(kennung)
        val stuecke = (0 until anzahl).map { quelle.resolve(it.toString()) }
        if (stuecke.any { !Files.isRegularFile(it) }) return null
        val summe = stuecke.sumOf { Files.size(it) }
        if (summe == 0L || summe > hoechstens) return null
        val teil = ordner.resolve(".$kennung.${UUID.randomUUID()}.teil")
        try {
            Files.newOutputStream(teil).use { aus -> stuecke.forEach { Files.copy(it, aus) } }
            Files.move(teil, datei(kennung), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(teil)
        }
        return summe
    }

    /** Räumt angefangenes Hochladen in Teilen weg, das seit [vorMs] (Millisekunden Alter) nicht mehr angefasst wurde. */
    fun teileAufraeumen(jetzt: Long, vorMs: Long) {
        val alt = Files.list(teile).use { liste ->
            liste.filter { Zugang.istKonto(it.fileName.toString()) && Files.getLastModifiedTime(it).toMillis() < jetzt - vorMs }
                .map { it.fileName.toString() }.toList()
        }
        alt.forEach { teileLoeschen(it) }
    }

    fun teileLoeschen(kennung: String) {
        require(Zugang.istKonto(kennung)) { "Kennung ist keine UUID" }
        val ordner = teile.resolve(kennung)
        if (!Files.isDirectory(ordner)) return
        Files.list(ordner).use { liste -> liste.toList() }.forEach { Files.deleteIfExists(it) }
        Files.deleteIfExists(ordner)
    }

    /** Schreibt höchstens [hoechstens] Bytes. Liefert Kennung und Größe oder `null`, wenn es zu viel war. */
    suspend fun speichern(kanal: ByteReadChannel, hoechstens: Long): Pair<String, Long>? {
        val kennung = UUID.randomUUID().toString()
        val groesse = schreiben(kanal, hoechstens, ordner.resolve(".$kennung.teil"), datei(kennung)) ?: return null
        return kennung to groesse
    }

    /** Legt die Sicherung von [konto] ab (höchstens [hoechstens] Bytes) und ersetzt die vorige. Liefert die Größe oder `null`. */
    suspend fun sicherungSpeichern(konto: String, kanal: ByteReadChannel, hoechstens: Long): Long? {
        require(Zugang.istKonto(konto)) { "Konto ist keine UUID" }
        val teil = sicherungen.resolve(".$konto.${UUID.randomUUID()}.teil")
        return schreiben(kanal, hoechstens, teil, sicherungen.resolve(konto))
    }

    /** Die Sicherung von [konto], oder `null`, wenn es keine gibt. */
    fun sicherung(konto: String): Path? {
        require(Zugang.istKonto(konto)) { "Konto ist keine UUID" }
        return sicherungen.resolve(konto).takeIf { Files.isRegularFile(it) }
    }

    private fun anhangOrdner(konto: String): Path {
        require(Zugang.istKonto(konto)) { "Konto ist keine UUID" }
        return sicherungen.resolve("$konto.anhaenge")
    }

    private fun anhangPfad(konto: String, pruefsumme: String): Path {
        require(istPruefsumme(pruefsumme)) { "Keine Prüfsumme" }
        return anhangOrdner(konto).resolve(pruefsumme)
    }

    /** Prüfsummen und Gesamtgröße der gesicherten Anhänge von [konto]. */
    fun sicherungsanhaenge(konto: String): Pair<List<String>, Long> {
        val ordner = anhangOrdner(konto)
        if (!Files.isDirectory(ordner)) return emptyList<String>() to 0L
        var belegt = 0L
        val namen = Files.list(ordner).use { liste ->
            liste.filter { Files.isRegularFile(it) && istPruefsumme(it.fileName.toString()) }
                .map { belegt += Files.size(it); it.fileName.toString() }
                .sorted()
                .toList()
        }
        return namen to belegt
    }

    /** Der gesicherte Anhang [pruefsumme] von [konto], oder `null`. */
    fun sicherungsanhang(konto: String, pruefsumme: String): Path? =
        anhangPfad(konto, pruefsumme).takeIf { Files.isRegularFile(it) }

    /**
     * Legt einen gesicherten Anhang von [konto] ab, höchstens [hoechstens] Bytes. Passt der Inhalt nicht zu
     * [pruefsumme], bleibt nichts liegen.
     */
    suspend fun sicherungsanhangSpeichern(konto: String, pruefsumme: String, kanal: ByteReadChannel, hoechstens: Long): Anhangsablage {
        val ziel = anhangPfad(konto, pruefsumme)
        Files.createDirectories(ziel.parent)
        val teil = ziel.parent.resolve(".${UUID.randomUUID()}.teil")
        val sha = MessageDigest.getInstance("SHA-256")
        try {
            var groesse = 0L
            Files.newOutputStream(teil).use { aus ->
                val puffer = ByteArray(64 * 1024)
                while (true) {
                    val n = kanal.readAvailable(puffer)
                    if (n < 0) break
                    groesse += n
                    if (groesse > hoechstens) return Anhangsablage.ZU_GROSS
                    sha.update(puffer, 0, n)
                    aus.write(puffer, 0, n)
                }
            }
            val hex = sha.digest().joinToString("") { "%02x".format(it) }
            if (groesse == 0L || hex != pruefsumme) return Anhangsablage.FALSCH
            Files.move(teil, ziel, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return Anhangsablage.ABGELEGT
        } finally {
            Files.deleteIfExists(teil)
        }
    }

    /** Löscht Sicherung und gesicherte Anhänge von [konto] (Konto löschen, Paket „Store-reif“). */
    fun kontoLoeschen(konto: String) {
        require(Zugang.istKonto(konto)) { "Konto ist keine UUID" }
        Files.deleteIfExists(sicherungen.resolve(konto))
        val ordner = anhangOrdner(konto)
        if (Files.isDirectory(ordner)) {
            Files.list(ordner).use { liste -> liste.toList() }.forEach { Files.deleteIfExists(it) }
            Files.deleteIfExists(ordner)
        }
    }

    /**
     * Löscht Sicherungen und gesicherte Anhänge von Konten, die es nicht mehr gibt ([bekannt] sagt nein): falls beim
     * Löschen eines Kontos eine Datei scheiterte oder ein Hochladen, das vorher begann, sie danach noch schrieb.
     * Läuft mit dem stündlichen Aufräumen. Halbe Dateien (`.…teil`) bleiben, sie gehören zu laufendem Hochladen.
     */
    fun verwaiste(bekannt: (String) -> Boolean) {
        val konten = Files.list(sicherungen).use { liste ->
            liste.map { it.fileName.toString().removeSuffix(".anhaenge") }.filter { Zugang.istKonto(it) }.toList()
        }.toSet()
        for (konto in konten) {
            if (!bekannt(konto)) kontoLoeschen(konto)
        }
    }

    fun sicherungsanhangLoeschen(konto: String, pruefsumme: String) {
        Files.deleteIfExists(anhangPfad(konto, pruefsumme))
    }

    private suspend fun schreiben(kanal: ByteReadChannel, hoechstens: Long, teil: Path, ziel: Path): Long? {
        var groesse = 0L
        try {
            Files.newOutputStream(teil).use { aus ->
                val puffer = ByteArray(64 * 1024)
                while (true) {
                    val n = kanal.readAvailable(puffer)
                    if (n < 0) break
                    groesse += n
                    if (groesse > hoechstens) return null
                    aus.write(puffer, 0, n)
                }
            }
            if (groesse == 0L) return null
            Files.move(teil, ziel, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return groesse
        } finally {
            Files.deleteIfExists(teil)
        }
    }

    fun datei(kennung: String): Path {
        require(Zugang.istKonto(kennung)) { "Kennung ist keine UUID" }
        return ordner.resolve(kennung)
    }

    fun loeschen(kennungen: List<String>) = kennungen.forEach { Files.deleteIfExists(datei(it)) }

    enum class Anhangsablage { ABGELEGT, ZU_GROSS, FALSCH }

    companion object {
        private val PRUEFSUMME = Regex("[0-9a-f]{64}")
        private const val BESITZER = "konto"
        private const val ZAEHLERSTAND = "zaehlerstand"

        fun istPruefsumme(text: String): Boolean = PRUEFSUMME.matches(text)
    }
}
