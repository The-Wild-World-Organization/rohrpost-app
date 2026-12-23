package de.m3n5ch.rohrpost.desktop.anruf

import de.m3n5ch.rohrpost.kern.Ablage

/** Ein Mikrofon oder Lautsprecher. [kennung] ist die von Windows (WASAPI), [name] nur für die Auswahl, nie fürs Log. */
class Tongeraet(val kennung: String, val name: String) {
    override fun toString(): String = "Tongeraet"
}

/**
 * Tongeräte einer Art samt Windows-Standard: [kommunikation] ist das Gerät für Gespräche, [konsole] das allgemeine
 * (Kennungen, `null` wenn keins). Format aus `ringrtc-jvm` (`audioDevices`, docs/SCHNITTSTELLE.md dort).
 */
class Tonliste(val geraete: List<Tongeraet>, val kommunikation: String?, val konsole: String?) {
    override fun toString(): String = "Tonliste(${geraete.size})"

    companion object {
        val LEER = Tonliste(emptyList(), null, null)

        /** Erste Zeile `DEFAULT\tKommunikation\tKonsole`, dann je Gerät `Kennung\tName`. Kaputtes wird übergangen. */
        fun lesen(text: String?): Tonliste {
            if (text.isNullOrEmpty()) return LEER
            var komm: String? = null
            var konsole: String? = null
            val geraete = ArrayList<Tongeraet>()
            for (zeile in text.split('\n')) {
                val f = zeile.split('\t')
                if (f[0] == "DEFAULT") {
                    komm = f.getOrNull(1)?.ifEmpty { null }
                    konsole = f.getOrNull(2)?.ifEmpty { null }
                } else if (f.size >= 2 && f[0].isNotEmpty() && geraete.none { it.kennung == f[0] }) {
                    geraete += Tongeraet(f[0], f[1].ifBlank { "Gerät ${geraete.size + 1}" })
                }
            }
            return Tonliste(geraete, komm, konsole)
        }
    }
}

/** Eine Kamera am PC, [nummer] wie in `cameraList` von `ringrtc-jvm`. */
class Kamerainfo(val nummer: Int, val name: String) {
    override fun toString(): String = "Kamerainfo($nummer)"

    companion object {
        fun lesen(text: String?): List<Kamerainfo> = text.orEmpty().split('\n').mapNotNull { zeile ->
            val f = zeile.split('\t')
            val n = f[0].toIntOrNull() ?: return@mapNotNull null
            if (n < 0) null else Kamerainfo(n, f.getOrElse(1) { "" }.ifBlank { "Kamera ${n + 1}" })
        }
    }
}

/** Was die Oberfläche zur Auswahl zeigt: verfügbare Geräte, gewünschte (null = automatisch) und gerade benutzte. */
class Geraeteuebersicht(
    val mikrofone: List<Tongeraet> = emptyList(),
    val lautsprecher: List<Tongeraet> = emptyList(),
    val kameras: List<Kamerainfo> = emptyList(),
    val mikrofonWunsch: String? = null,
    val lautsprecherWunsch: String? = null,
    val kameraWunsch: String? = null,
    /** Kann die Bibliothek Geräte wählen? Ältere `ringrtc_jvm.dll` kann es nicht. */
    val tonWaehlbar: Boolean = false,
    val kameraWaehlbar: Boolean = false,
) {
    override fun toString(): String = "Geraeteuebersicht(${mikrofone.size}/${lautsprecher.size}/${kameras.size})"
}

enum class Geraeteart(internal val schluessel: String) { MIKROFON("mikrofon"), LAUTSPRECHER("lautsprecher"), KAMERA("kamera") }

/** Merkt sich die Wahl (Kennung bei Ton, Name bei der Kamera, `null` = automatisch). */
interface Geraetewahl {
    fun lesen(art: Geraeteart): String?
    fun setzen(art: Geraeteart, wert: String?)
}

/** Nur im Arbeitsspeicher (Tests, oder ohne Ablage). */
class SpeicherWahl : Geraetewahl {
    private val werte = java.util.concurrent.ConcurrentHashMap<Geraeteart, String>()
    override fun lesen(art: Geraeteart): String? = werte[art]
    override fun setzen(art: Geraeteart, wert: String?) {
        if (wert == null) werte.remove(art) else werte[art] = wert
    }
}

/** In der verschlüsselten Ablage des PCs (Regel 5), unter `desktop/geraet/<art>`. */
class AblageWahl(private val ablage: Ablage) : Geraetewahl {
    override fun lesen(art: Geraeteart): String? = try {
        ablage.lesen(PRAEFIX + art.schluessel)?.toString(Charsets.UTF_8)?.ifEmpty { null }
    } catch (_: Exception) {
        null
    }

    override fun setzen(art: Geraeteart, wert: String?) {
        try {
            ablage.uebernehmen(mapOf(PRAEFIX + art.schluessel to wert?.toByteArray(Charsets.UTF_8)))
        } catch (_: Exception) {
            // Die Wahl ist Bequemlichkeit: Scheitert das Merken, gilt sie bis zum Neustart.
        }
    }

    companion object {
        const val PRAEFIX = "desktop/geraet/"
    }
}

/** Woher ein gewähltes Tongerät kommt (nur fürs Log, nie der Name). */
enum class Tonquelle { WUNSCH, KOMMUNIKATION, STANDARD, ERSTES }

/**
 * Welches Tongerät gilt: der Wunsch, wenn er angesteckt ist, sonst das Windows-Gerät für Gespräche, sonst das allgemeine
 * Standardgerät, sonst das erste. Geräte in [gescheitert] (ließen sich zuletzt nicht starten) ruhen, bis sich die
 * Geräte ändern oder eins gewünscht wird; scheitern alle, bleibt es bei `null` (kein Kreisen). So fängt sich ein Anruf selbst, wenn ein Headset abgesteckt wird, und kehrt zurück, wenn es
 * wieder da ist. `null`, wenn es kein Gerät gibt.
 */
internal fun tonWaehlen(liste: Tonliste, wunsch: String?, gescheitert: Set<String> = emptySet()): Pair<String, Tonquelle>? {
    if (liste.geraete.isEmpty()) return null
    fun da(k: String?) = k != null && liste.geraete.any { it.kennung == k } && k !in gescheitert
    return when {
        da(wunsch) -> wunsch!! to Tonquelle.WUNSCH
        da(liste.kommunikation) -> liste.kommunikation!! to Tonquelle.KOMMUNIKATION
        da(liste.konsole) -> liste.konsole!! to Tonquelle.STANDARD
        else -> liste.geraete.firstOrNull { it.kennung !in gescheitert }?.let { it.kennung to Tonquelle.ERSTES }
    }
}

/** Nummer der Kamera: die gewünschte (nach Name), wenn sie da ist, sonst die erste. */
internal fun kameraWaehlen(kameras: List<Kamerainfo>, wunsch: String?): Int =
    kameras.firstOrNull { it.name == wunsch }?.nummer ?: kameras.firstOrNull()?.nummer ?: 0
