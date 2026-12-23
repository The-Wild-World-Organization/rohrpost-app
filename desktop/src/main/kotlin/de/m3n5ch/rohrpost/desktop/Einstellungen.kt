package de.m3n5ch.rohrpost.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.m3n5ch.rohrpost.kern.Ablage
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Größe von Schrift, Knöpfen und Abständen, dieselben vier Stufen wie am Handy. [MITTEL] ist die PC-Größe des Regelwerks. */
internal enum class Groesse(val faktor: Float, val bezeichnung: String) {
    KLEIN(0.9f, "Klein"),
    MITTEL(1f, "Mittel"),
    GROSS(1.12f, "Groß"),
    SEHR_GROSS(1.28f, "Sehr groß"),
    ;

    companion object {
        /** Unbekanntes oder Fehlendes gilt als [MITTEL]. */
        fun aus(wert: ByteArray?): Groesse = wert?.decodeToString().let { w -> entries.firstOrNull { it.name == w } } ?: MITTEL
    }
}

/**
 * Was der Mensch auf diesem PC eingestellt hat. Es gilt nur hier, liegt in der verschlüsselten Ablage und geht nie ins
 * Netz. Die Oberfläche sieht jede Änderung sofort, geschrieben wird im Hintergrund. Klappt das nicht, zeigen die
 * Schalter wieder, was wirklich abgelegt ist, und [nichtGespeichert] sagt es.
 */
internal class Einstellungen(
    private val ablage: Ablage,
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val faden: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "Einstellungen").apply { isDaemon = true } },
) {
    var groesse by mutableStateOf(groesseLesen())
        private set

    /** Voreingestellt an (Freigabe 22.12.2026): Dieser PC holt Titel und Bild für Links in eigenen Nachrichten. */
    var linkvorschau by mutableStateOf(linkvorschauLesen())
        private set

    /** Ab Werk aus: Fotos und Videos liegen dann unverschlüsselt auf der Platte. */
    var galerie by mutableStateOf(galerieLesen())
        private set

    /** Ab Werk aus wie am Handy, dann fragt Rohrpost den Server nie danach. */
    var neuigkeiten by mutableStateOf(neuigkeitenLesen())
        private set

    /** Projekte, die nicht in den Neuigkeiten stehen sollen. */
    var ausgeblendet by mutableStateOf(ausgeblendetLesen())
        private set

    var nichtGespeichert by mutableStateOf(false)
        private set

    // Nur unter der Sperre: noch nicht geschriebene Änderungen, und ob seit dem letzten Abgleich eine gescheitert ist.
    private var unterwegs = 0
    private var gescheitert = false

    private fun groesseLesen() = Groesse.aus(ablage.lesen(GROESSE))
    private fun linkvorschauLesen() = ablage.lesen(LINKVORSCHAU_AUS) == null
    private fun galerieLesen() = ablage.lesen(GALERIE_AN) != null
    private fun neuigkeitenLesen() = ablage.lesen(NEUIGKEITEN_AN) != null
    private fun ausgeblendetLesen() = ablage.lesen(NEUIGKEITEN_AUS)?.decodeToString()?.lines()?.filter { it.isNotBlank() }?.toSet() ?: emptySet()

    fun groesseSetzen(neu: Groesse) = speichern("GROESSE", mapOf(GROESSE to neu.name.encodeToByteArray())) { groesse = neu }

    fun linkvorschauSetzen(an: Boolean) =
        speichern(if (an) "LINKVORSCHAU_AN" else "LINKVORSCHAU_AUS", mapOf(LINKVORSCHAU_AUS to if (an) null else JA)) { linkvorschau = an }

    fun galerieSetzen(an: Boolean) =
        speichern(if (an) "GALERIE_AN" else "GALERIE_AUS", mapOf(GALERIE_AN to if (an) JA else null)) { galerie = an }

    fun neuigkeitenSetzen(an: Boolean) {
        // Beim nächsten Einschalten ist wieder nichts neu, wie am Handy.
        val werte = if (an) mapOf(NEUIGKEITEN_AN to JA) else mapOf(NEUIGKEITEN_AN to null, NEUIGKEITEN_GELESEN to null)
        speichern(if (an) "NEUIGKEITEN_AN" else "NEUIGKEITEN_AUS", werte) { neuigkeiten = an }
    }

    fun projektZeigen(projekt: String, zeigen: Boolean) {
        val neu = if (zeigen) ausgeblendet - projekt else ausgeblendet + projekt
        speichern("NEUIGKEITEN_PROJEKTE", mapOf(NEUIGKEITEN_AUS to neu.sorted().joinToString("\n").encodeToByteArray())) { ausgeblendet = neu }
    }

    private fun speichern(ereignis: String, werte: Map<String, ByteArray?>, zeigen: () -> Unit) {
        synchronized(this) {
            zeigen()
            unterwegs++
        }
        faden.execute {
            val geklappt = try {
                ablage.uebernehmen(werte)
                log(ereignis, null)
                true
            } catch (fehler: Exception) {
                log("EINSTELLUNG_FEHLER", fehler.javaClass.simpleName)
                false
            }
            geschrieben(geklappt)
        }
    }

    /**
     * Erst nach der letzten offenen Änderung abgleichen, sonst überschriebe der Fehler einer früheren einen neueren
     * Klick. Es gilt, was abgelegt ist, nicht der Wert von vorher: Der war vielleicht selbst nie gespeichert.
     */
    @Synchronized private fun geschrieben(geklappt: Boolean) {
        if (!geklappt) gescheitert = true
        if (--unterwegs > 0) return
        nichtGespeichert = gescheitert
        if (!gescheitert) return
        gescheitert = false
        groesse = groesseLesen()
        linkvorschau = linkvorschauLesen()
        galerie = galerieLesen()
        neuigkeiten = neuigkeitenLesen()
        ausgeblendet = ausgeblendetLesen()
    }

    override fun toString(): String = "Einstellungen"

    companion object {
        private val JA = byteArrayOf(1)
        const val GROESSE = "desktop/groesse"

        /** Schon seit dem Paket „PC-Chatwerkzeuge“ so abgelegt (Eintrag da = aus). */
        const val LINKVORSCHAU_AUS = "desktop/linkvorschau-aus"
        const val GALERIE_AN = "desktop/galerie-an"
        const val NEUIGKEITEN_AN = "desktop/neuigkeiten-an"
        const val NEUIGKEITEN_AUS = "desktop/neuigkeiten-aus"
        const val NEUIGKEITEN_GELESEN = "desktop/neuigkeiten-gelesen"
    }
}
