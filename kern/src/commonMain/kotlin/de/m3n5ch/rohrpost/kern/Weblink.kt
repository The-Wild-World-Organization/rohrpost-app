package de.m3n5ch.rohrpost.kern

/**
 * Einladung und Kontaktcode als antippbarer Link (seit dem Paket „Einladung als Link“): Signal, WhatsApp und
 * E-Mail machen aus `rohrpost:…` keinen Link, aus `https://…` schon. Der Link zeigt auf den eigenen Server, der
 * ohnehin im Code steht, unter `/einladung` oder `/kontakt`, der Code selbst steht nur hinter `#`:
 * `<server>/einladung#<Base64url wie nach rohrpost:>`. Was hinter `#` steht, schickt kein Browser an einen Server,
 * Server und Cloudflare sehen den Code also nie, auch nicht in einem Protokoll.
 *
 * Mit installierter App öffnet Android den Link direkt in Rohrpost (App Link), sonst zeigt der Server eine kleine
 * Seite mit „In Rohrpost öffnen“ und dem Weg zu Play. Gelesen wird danach genau wie `rohrpost:…`, dazu muss der
 * Rechner des Links zum Server im Code passen. Keine Krypto, kein neues Format: nur eine zweite Schreibweise.
 * Eine Ersatzeinladung geht nie als Link (nur per QR-Code, von Angesicht zu Angesicht). Aus der Ferne geht dafür ein
 * [Rueckholcode] hinaus, der allein noch nichts öffnet: Der Eigentümer gibt erst nach einem Vergleich am Telefon frei.
 */
object Weblink {
    const val EINLADUNG = "/einladung"
    const val KONTAKT = "/kontakt"
    private const val PRAEFIX = "rohrpost:"

    /** Ein Link in einem Text, etwa „Hier ist deine Einladung … https://…/einladung#…“. */
    val MUSTER = Regex("https?://[A-Za-z0-9.-]{1,200}(?::[0-9]{1,5})?(?:$EINLADUNG|$KONTAKT)#[A-Za-z0-9_-]+")

    /** Der Link zu [code]. Wirft [IllegalArgumentException] für eine Ersatzeinladung. */
    fun einladung(code: Einladungscode): String {
        require(!code.ersatz) { "Ersatzeinladung nur per QR-Code" }
        return code.server + EINLADUNG + "#" + code.zuText().removePrefix(PRAEFIX)
    }

    /** Der Link zum Zurückholen eines Kontos, unter demselben Weg wie eine Einladung. */
    fun rueckholung(code: Rueckholcode): String = code.server + EINLADUNG + "#" + code.zuText().removePrefix(PRAEFIX)

    /** Der Link zu [code]. */
    fun kontakt(code: Kontaktcode): String = code.server + KONTAKT + "#" + code.zuText().removePrefix(PRAEFIX)

    /** Ist [text] ein Link in dieser Form (gültig oder nicht)? */
    fun istWeblink(text: String): Boolean = text.startsWith("https://") || text.startsWith("http://")

    /** Liest eine Einladung aus dem Link [link]. Alles, was nicht genau passt, wirft [Protokollfehler]. */
    fun einladungLesen(link: String): Einladungscode {
        val (server, rest) = zerlegen(link, EINLADUNG)
        val code = Einladungscode.lesen(PRAEFIX + rest)
        if (code.server != server || code.ersatz) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return code
    }

    /** Liest einen Code zum Zurückholen eines Kontos aus dem Link [link]. Alles, was nicht genau passt, wirft [Protokollfehler]. */
    fun rueckholungLesen(link: String): Rueckholcode {
        val (server, rest) = zerlegen(link, EINLADUNG)
        val code = Rueckholcode.lesen(PRAEFIX + rest)
        if (code.server != server) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return code
    }

    /** Liest einen Kontaktcode aus dem Link [link]. Alles, was nicht genau passt, wirft [Protokollfehler]. */
    fun kontaktLesen(link: String): Kontaktcode {
        val (server, rest) = zerlegen(link, KONTAKT)
        val code = Kontaktcode.lesen(PRAEFIX + rest)
        if (code.server != server) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return code
    }

    private fun zerlegen(link: String, weg: String): Pair<String, String> {
        if (!MUSTER.matches(link)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val raute = link.indexOf('#')
        val vorne = link.substring(0, raute)
        if (!vorne.endsWith(weg)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return vorne.removeSuffix(weg) to link.substring(raute + 1)
    }
}
