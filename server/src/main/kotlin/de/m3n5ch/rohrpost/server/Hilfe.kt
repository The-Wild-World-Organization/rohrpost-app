package de.m3n5ch.rohrpost.server

/**
 * Die Anleitung `<server>/hilfe` in einfachen Worten, seit 0.25 mit Themenseiten (Variante A „Kacheln“, Wahl des
 * Eigentümers vom 12.12.2026): `/hilfe` zeigt jedes Thema als Kachel, `/hilfe/<thema>` eine Seite mit „Alle Themen“
 * oben und „Weiter“ unten. Die App öffnet `/hilfe` im Browser („Anleitung und Neuigkeiten“). Ohne Anmeldung, ohne
 * Skript, nichts von fremden Servern, nichts Persönliches.
 *
 * Alles liegt fest in `web/hilfe/`: `rahmen.html` (Kopf und Fuß), `start.html` (Startseite, `<!-- THEMEN -->` für die
 * Kacheln), `seiten.txt` (Reihenfolge, je Zeile der Name eines Themas) und je Thema `<name>.html`. Eine Themenseite
 * beginnt mit genau zwei Zeilen, `<!-- titel: … -->` und dem Symbol (`<svg class="zeichen" …>…</svg>` in einer Zeile),
 * danach kommt ihr Inhalt. Ein neues Thema ist also eine neue Datei und eine Zeile in `seiten.txt`.
 *
 * „Was ist neu“ kommt aus `CHANGELOG.md` im Wurzelordner, der einzigen Quelle für die Neuigkeiten (Gradle legt die
 * Datei nach `web/CHANGELOG.md`), und steht an `<!-- NEUIGKEITEN -->`, genau einmal in allen Themen. Gelesen wird
 * nur eine kleine, feste Form, alles andere hält den Server beim Start an (`weblinks` liest die Seiten gleich, der
 * Test die echten Dateien): `## <Major.Minor> · <Datum>` für eine Version, `### <Gruppe>`, Zeilen mit `- ` für
 * Punkte, eingerückte Zeilen setzen die vorige fort, sonst Absätze. Was über dem ersten `##` steht, ist für
 * Entwickler und bleibt weg. Jeder Text daraus wird für HTML maskiert, die Datei kann also kein Markup einschleusen.
 */
internal object Hilfe {
    private val VERSION = Regex("## ([0-9]+[.][0-9]+) · (.+)")
    private val NAME = Regex("[a-z][a-z0-9-]{1,30}")
    private val TITEL = Regex("<!-- titel: ([^<>&\"]{2,40}) -->")
    // Nur einfache Formen mit harmlosen Zeichen, kein Text, kein Ereignis, kein Verweis.
    private val ZEICHEN = Regex("<svg class=\"zeichen\" viewBox=\"0 0 24 24\" aria-hidden=\"true\" focusable=\"false\">(<(path|circle|rect|line|polyline) (d|cx|cy|r|x|y|x1|y1|x2|y2|width|height|rx|points)=\"[a-zA-Z0-9 .,-]*\"( (cx|cy|r|x|y|x1|y1|x2|y2|width|height|rx)=\"[0-9.]*\")*/>)+</svg>")
    private const val NEUIGKEITEN = "<!-- NEUIGKEITEN -->"
    private const val THEMEN = "<!-- THEMEN -->"
    private const val ZURUECK = "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\" focusable=\"false\"><path d=\"m12 19-7-7 7-7\"/><path d=\"M19 12H5\"/></svg>"

    /** Ein Abschnitt in „Was ist neu“. */
    internal data class Fassung(val version: String, val datum: String, val html: String)

    /** Ein Thema der Anleitung: [name] in der Adresse, [titel] und [zeichen] für Kachel und Überschrift. */
    internal data class Thema(val name: String, val titel: String, val zeichen: String, val inhalt: String)

    private fun datei(name: String): String =
        checkNotNull(Hilfe::class.java.getResourceAsStream("/web/$name")) { "Datei fehlt" }.use { String(it.readBytes(), Charsets.UTF_8) }

    /** Die Themen in der Reihenfolge aus `seiten.txt`. */
    internal val themen: List<Thema> by lazy {
        val namen = datei("hilfe/seiten.txt").lines().map { it.trim() }.filter { it.isNotEmpty() }
        require(namen.isNotEmpty() && namen.all(NAME::matches) && namen.toSet().size == namen.size) { "seiten.txt ungültig" }
        val neu = fassungen(datei("CHANGELOG.md")).joinToString("\n") { it.html }
        val themen = namen.map { thema(it, datei("hilfe/$it.html").replace("\r\n", "\n")) }
        require(themen.sumOf { it.inhalt.split(NEUIGKEITEN).size - 1 } == 1) { "Platzhalter fehlt" }
        themen.map { it.copy(inhalt = it.inhalt.replace(NEUIGKEITEN, neu)) }
    }

    /** Liest eine Themenseite: Titel, Symbol, dann der Inhalt. */
    internal fun thema(name: String, text: String): Thema {
        val zeilen = text.split("\n", limit = 3)
        require(zeilen.size == 3) { "Thema zu kurz" }
        val titel = requireNotNull(TITEL.matchEntire(zeilen[0])) { "Titel ungültig" }.groupValues[1]
        require(ZEICHEN.matches(zeilen[1])) { "Symbol ungültig" }
        require(zeilen[2].isNotBlank()) { "Thema leer" }
        return Thema(name, titel, zeilen[1], zeilen[2].trimEnd())
    }

    private fun rahmen(titel: String, art: String, inhalt: String): String {
        val vorlage = datei("hilfe/rahmen.html")
        check(listOf("<!-- TITEL -->", "<!-- ART -->", "<!-- INHALT -->").all { vorlage.split(it).size == 2 }) { "Platzhalter fehlt" }
        return vorlage.replace("<!-- TITEL -->", titel).replace("<!-- ART -->", art).replace("<!-- INHALT -->", inhalt)
    }

    /** Farbe eines Themas, reihum Koralle, Bernstein, Blau wie die Haltestellen der Leitung. */
    private fun farbe(index: Int) = "f${index % 3}"

    /** Die Startseite mit allen Themen als Kacheln. */
    internal val start: String by lazy {
        val vorlage = datei("hilfe/start.html")
        check(vorlage.split(THEMEN).size == 2) { "Platzhalter fehlt" }
        val kacheln = themen.withIndex().joinToString("\n", "<nav aria-label=\"Themen\">\n<ul class=\"kacheln\">\n", "\n</ul>\n</nav>") { (i, t) ->
            "<li><a class=\"kachel ${farbe(i)}\" href=\"/hilfe/${t.name}\">${t.zeichen}<span>${t.titel}</span></a></li>"
        }
        rahmen("Rohrpost: Anleitung", "start", vorlage.replace(THEMEN, kacheln))
    }

    /** Jede Themenseite nach ihrem Namen. */
    internal val seiten: Map<String, String> by lazy {
        themen.withIndex().associate { (i, t) ->
            val naechstes = themen.getOrNull(i + 1)
            val weiter = if (naechstes == null) {
                "<a class=\"knopf hell weiter\" href=\"/hilfe\">Zurück zu allen Themen</a>"
            } else {
                "<a class=\"knopf hell weiter\" href=\"/hilfe/${naechstes.name}\">Weiter: ${naechstes.titel}</a>"
            }
            t.name to rahmen(
                "Rohrpost: ${t.titel}",
                "thema",
                "<a class=\"zurueck\" href=\"/hilfe\">$ZURUECK Alle Themen</a>\n<div class=\"leitung\">\n<section class=\"halt ${farbe(i)}\">\n" +
                    "<div class=\"knoten\">${t.zeichen}</div>\n<h1>${t.titel}</h1>\n${t.inhalt}\n</section>\n</div>\n$weiter",
            )
        }
    }

    /** Liest die Neuigkeiten, neueste zuerst, jede Version genau einmal und absteigend. */
    internal fun fassungen(text: String): List<Fassung> {
        val zeilen = text.replace("\r\n", "\n").lines().dropWhile { !it.startsWith("## ") }
        require(zeilen.isNotEmpty()) { "Keine Version" }
        val fassungen = mutableListOf<Fassung>()
        var kopf: MatchResult? = null
        val inhalt = StringBuilder()
        val block = StringBuilder() // laufender Absatz oder Punkt
        var art = "" // "p", "li" oder ""
        var liste = false

        fun blockEnde() {
            if (art.isEmpty()) return
            inhalt.append("<$art>").append(maskiert(block.toString())).append("</$art>\n")
            block.clear()
            art = ""
        }
        fun listeEnde() {
            blockEnde()
            if (liste) inhalt.append("</ul>\n")
            liste = false
        }
        fun fassungEnde() {
            listeEnde()
            val k = kopf ?: return
            val (version, datum) = k.destructured
            val id = "v" + version.replace('.', '-')
            fassungen += Fassung(
                version,
                datum,
                "<section class=\"fassung\" id=\"$id\">\n<h2>Version ${maskiert(version)} <span class=\"leise\">· ${maskiert(datum)}</span></h2>\n$inhalt</section>",
            )
            inhalt.clear()
        }

        for (zeile in zeilen) {
            when {
                zeile.startsWith("## ") -> {
                    fassungEnde()
                    kopf = requireNotNull(VERSION.matchEntire(zeile.trimEnd())) { "Versionszeile ungültig" }
                }
                zeile.startsWith("### ") -> {
                    listeEnde()
                    inhalt.append("<h3>").append(maskiert(zeile.removePrefix("### ").trim())).append("</h3>\n")
                }
                zeile.startsWith("- ") -> {
                    blockEnde()
                    if (!liste) inhalt.append("<ul>\n")
                    liste = true
                    art = "li"
                    block.append(zeile.removePrefix("- ").trim())
                }
                zeile.isBlank() -> listeEnde()
                zeile.startsWith(" ") -> {
                    // Nur Fortsetzung des laufenden Punkts oder Absatzes, keine verschachtelten Listen.
                    require(art.isNotEmpty() && zeile.startsWith("  ") && !zeile.trimStart().startsWith("- ")) { "Einrückung ungültig" }
                    block.append(' ').append(zeile.trim())
                }
                zeile.startsWith("#") -> throw IllegalArgumentException("Überschrift ungültig")
                else -> {
                    if (art == "li") listeEnde()
                    if (art.isEmpty()) art = "p" else block.append(' ')
                    block.append(zeile.trim())
                }
            }
        }
        fassungEnde()
        val versionen = fassungen.map { f -> f.version.split('.').map { it.toInt() } }
        require(versionen.zipWithNext().all { (a, b) -> a[0] > b[0] || (a[0] == b[0] && a[1] > b[1]) }) { "Versionen nicht absteigend" }
        return fassungen
    }

    private fun maskiert(text: String): String = buildString {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }
}
