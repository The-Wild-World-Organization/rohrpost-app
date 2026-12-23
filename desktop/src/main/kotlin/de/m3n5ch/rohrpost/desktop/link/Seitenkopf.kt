package de.m3n5ch.rohrpost.desktop.link

import de.m3n5ch.rohrpost.kern.Linkvorschau
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

// Seit dem Paket „Link-Vorschau“: reine Logik ohne Netz und ohne Android, damit sie sich testen lässt.

/** Was Rohrpost aus dem Kopf einer Webseite übernimmt. Das Bild ist noch eine Adresse, kein Bild. */
class Seitenkopf(val titel: String, val beschreibung: String, val bild: String?) {
    override fun toString() = "Seitenkopf"
}

object Seitenkopfleser {
    private val META = Regex("""<meta\s[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTRIBUT = Regex("""([a-zA-Z][\w:\-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val TITEL = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ZAHL = Regex("""&#(x[0-9a-fA-F]+|[0-9]+);""")

    /** Liest Titel, Beschreibung und Bildadresse aus [html]. Das Bild wird gegen [basis] aufgelöst und muss https sein. */
    fun lesen(html: String, basis: String): Seitenkopf {
        val meta = HashMap<String, String>()
        for (m in META.findAll(html)) {
            val a = HashMap<String, String>()
            for (x in ATTRIBUT.findAll(m.value)) a.putIfAbsent(x.groupValues[1].lowercase(), x.groupValues[2].ifEmpty { x.groupValues[3] })
            val name = (a["property"] ?: a["name"])?.lowercase() ?: continue
            val inhalt = a["content"] ?: continue
            meta.putIfAbsent(name, inhalt)
        }
        val titel = (meta["og:title"] ?: meta["twitter:title"] ?: TITEL.find(html)?.groupValues?.get(1)).orEmpty()
        val beschreibung = (meta["og:description"] ?: meta["twitter:description"] ?: meta["description"]).orEmpty()
        val bild = (meta["og:image"] ?: meta["og:image:url"] ?: meta["twitter:image"])?.let { aufloesen(entschluesseln(it).trim(), basis) }
        return Seitenkopf(
            Linkvorschau.zeile(entschluesseln(titel), Linkvorschau.MAX_TITEL),
            Linkvorschau.zeile(entschluesseln(beschreibung), Linkvorschau.MAX_BESCHREIBUNG),
            bild,
        )
    }

    private fun aufloesen(adresse: String, basis: String): String? = runCatching {
        if (adresse.isEmpty() || adresse.length > Linkvorschau.MAX_URL) return null
        URI(basis).resolve(adresse).toString().takeIf { it.startsWith("https://", ignoreCase = true) }
    }.getOrNull()

    internal fun entschluesseln(text: String): String {
        val ersetzt = ZAHL.replace(text) { m ->
            val z = m.groupValues[1]
            val punkt = runCatching { if (z.startsWith("x")) z.drop(1).toInt(16) else z.toInt() }.getOrNull()
            if (punkt != null && Character.isValidCodePoint(punkt)) String(Character.toChars(punkt)) else " "
        }
        return ersetzt.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")
    }
}

/** Welche Ziele das Handy für eine Vorschau anrufen darf: nur öffentliche https-Seiten, nie das eigene Netz. */
object Linkziel {
    /** Adresse in Ordnung: https, Standardport, kein Name ohne Punkt, keine Zugangsdaten in der Adresse. */
    fun adresseErlaubt(adresse: String): Boolean {
        val uri = runCatching { URI(adresse) }.getOrNull() ?: return false
        val rechner = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
            rechner.contains('.') && !rechner.startsWith("[") && !rechner.all { it.isDigit() || it == '.' } && !rechner.endsWith(".local") && !rechner.endsWith(".localhost") && !rechner.endsWith(".internal") &&
            rechner != "localhost"
    }

    /** Ob [a] im öffentlichen Netz liegt (nicht lokal, privat, Link-Local, geteilt, Multicast, unspezifiziert). */
    fun oeffentlich(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
        val b = a.address
        return when (a) {
            is Inet4Address -> {
                val x = b[0].toInt() and 0xFF
                val y = b[1].toInt() and 0xFF
                // 0.0.0.0/8, 100.64.0.0/10 (geteilt), 192.0.0.0/24, 198.18.0.0/15, ab 240 (reserviert)
                !(x == 0 || (x == 100 && y in 64..127) || (x == 192 && y == 0 && (b[2].toInt() and 0xFF) == 0) || (x == 198 && y in 18..19) || x >= 240)
            }
            is Inet6Address -> (b[0].toInt() and 0xFE) != 0xFC
            else -> false
        }
    }
}
