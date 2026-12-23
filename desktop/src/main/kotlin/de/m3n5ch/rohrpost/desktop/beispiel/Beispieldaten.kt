package de.m3n5ch.rohrpost.desktop.beispiel

import de.m3n5ch.rohrpost.desktop.sprache.Opus
import de.m3n5ch.rohrpost.gestaltung.Festwerte
import de.m3n5ch.rohrpost.gestaltung.Hausfarben
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Beispielpost
import de.m3n5ch.rohrpost.kern.Feedeintrag
import de.m3n5ch.rohrpost.kern.Neuigkeiten
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Die erfundenen Menschen, Chats und Neuigkeiten der Demoansicht. Foto und Sprachnachricht entstehen hier im
 * Arbeitsspeicher, es gibt keine Dateien und keine echten Bilder.
 */
internal object Beispieldaten {
    const val ICH = "00000000-0000-4000-8000-000000000001"
    const val MIA = "00000000-0000-4000-8000-000000000002"
    const val NOAH = "00000000-0000-4000-8000-000000000003"
    const val LENA = "00000000-0000-4000-8000-000000000004"
    const val EMIL = "00000000-0000-4000-8000-000000000005"
    const val AUSFLUG = "00000000-0000-4000-8000-000000000006"

    /** Alle Namen, die vorkommen (`BeispielTest`). */
    val NAMEN = listOf("Alex", "Mia", "Noah", "Lena", "Emil", "Ausflug an den See")

    private val ANTWORTEN = listOf(
        "Das ist eine Beispielantwort. Deine Nachricht ging an niemanden hinaus.",
        "Klingt gut! (Auch das ist nur ein Beispiel.)",
        "Alles klar, bis später!",
    )

    /** Baut die Post mit allen Chats auf, der neueste zuerst in der Liste. Dauert einen Moment (Foto und Ton). */
    fun post(jetzt: Long = System.currentTimeMillis(), pauseMs: Long = 1_200): Beispielpost {
        fun vor(minuten: Int) = jetzt - minuten * 60_000L
        val p = Beispielpost(ICH, "Alex", ANTWORTEN, pauseMs)
        p.mensch(LENA, "Lena")
        p.mensch(NOAH, "Noah")
        p.mensch(MIA, "Mia")
        p.gruppe(AUSFLUG, "Ausflug an den See", ICH, listOf(ICH, MIA, NOAH, LENA))

        p.ablegen(LENA, null, "Hast du das Rezept für den Apfelkuchen noch?", vor(3_020))
        p.ablegen(LENA, LENA, "Klar, ich suche es dir heute Abend raus.", vor(3_010))
        p.kontaktkarteAblegen(LENA, LENA, EMIL, "Emil", vor(3_000))
        p.ablegen(LENA, LENA, "Emil backt ihn noch besser als ich. Frag ihn gern selbst.", vor(2_999))

        p.ablegen(NOAH, NOAH, "Hier ein kurzer Gruß von der Probe.", vor(1_500))
        p.anhangAblegen(NOAH, NOAH, melodie(), Opus.ART, vor(1_499), dauerMs = MELODIE_MS)
        p.ablegen(NOAH, null, "Das klingt schon richtig gut!", vor(1_490))
        p.anrufAblegen(NOAH, eingehend = false, Anrufausgang.GESPROCHEN, 4 * 60_000L + 12_000, video = false, vor(1_440))

        p.ablegen(AUSFLUG, MIA, "Fahren wir am Wochenende an den See?", vor(190))
        p.abstimmungAblegen(AUSFLUG, null, "Wann passt es euch?", listOf("Samstag", "Sonntag"), mapOf(MIA to 0, NOAH to 0, LENA to 1), vor(180))
        p.ablegen(AUSFLUG, NOAH, "Ich bringe Kuchen mit.", vor(170))
        p.ablegen(AUSFLUG, LENA, "Und ich die Decken.", vor(95), neu = true)

        p.ablegen(MIA, MIA, "Hallo Alex! Schau mal, wo ich gerade bin.", vor(64))
        val foto = p.anhangAblegen(MIA, MIA, foto(), "image/png", vor(63))
        p.reaktionAblegen(MIA, foto, ICH, "❤️", vor(60))
        p.ablegen(MIA, null, "Wie schön! Ist das Wasser schon warm?", vor(59))
        p.ablegen(MIA, MIA, "Geht so. Bring lieber ein großes Handtuch mit.", vor(21))
        p.ablegen(MIA, MIA, "Kommst du später dazu?", vor(3), neu = true)
        return p
    }

    fun neuigkeiten(jetzt: Instant = Instant.now()): Neuigkeiten = Neuigkeiten(
        listOf(
            Feedeintrag(2, "Beispiel-App", "1.1", "Schneller zum Ziel", jetzt.minus(3, ChronoUnit.HOURS).toString(), listOf("Die Suche findet jetzt auch Bilder."), listOf("Größere Knöpfe."), listOf("Die Uhr geht wieder richtig.")),
            Feedeintrag(1, "Beispiel-App", "1.0", "Es geht los", jetzt.minus(5, ChronoUnit.DAYS).toString(), listOf("Die erste Fassung ist da."), emptyList(), emptyList()),
        ),
        listOf("Beispiel-App"),
    )

    /** Ein gemalter See mit Bergen und Abendsonne, als PNG. */
    fun foto(breite: Int = 960, hoehe: Int = 640): ByteArray {
        val b = breite.toFloat()
        val h = hoehe.toFloat()
        Surface.makeRasterN32Premul(breite, hoehe).use { flaeche ->
            val c = flaeche.canvas
            fun verlauf(oben: Long, unten: Long, von: Float, bis: Float) = Paint().apply {
                isAntiAlias = true
                shader = Shader.makeLinearGradient(0f, von, 0f, bis, Gradient(Gradient.Colors(arrayOf(Color4f(oben.toInt()), Color4f(unten.toInt())), tileMode = FilterTileMode.CLAMP), Gradient.Interpolation()))
            }
            fun voll(farbe: Long) = Paint().apply { isAntiAlias = true; color = farbe.toInt() }
            val hell = Hausfarben.hell
            c.drawRect(Rect.makeWH(b, h * 0.62f), verlauf(hell.verlaufBis, hell.bernsteinHell, 0f, h * 0.62f))
            c.drawCircle(b * 0.68f, h * 0.36f, h * 0.09f, voll(Festwerte.bernsteinVerlauf.first()))
            fun berg(farbe: Long, vararg punkte: Pair<Float, Float>) {
                val weg = PathBuilder().moveTo(0f, h * 0.62f)
                for ((x, y) in punkte) weg.lineTo(b * x, h * y)
                c.drawPath(weg.lineTo(b, h * 0.62f).closePath().detach(), voll(farbe))
            }
            berg(hell.blau, 0f to 0.44f, 0.18f to 0.26f, 0.36f to 0.46f, 0.52f to 0.32f, 0.78f to 0.52f, 1f to 0.38f)
            berg(Festwerte.SCHIEFER, 0f to 0.56f, 0.24f to 0.44f, 0.5f to 0.58f, 0.84f to 0.48f, 1f to 0.55f)
            c.drawRect(Rect.makeLTRB(0f, h * 0.62f, b, h), verlauf(hell.blau, Hausfarben.dunkel.blauHell, h * 0.62f, h))
            // Die Sonne spiegelt sich in Streifen, nach vorn breiter.
            for (i in 0 until 9) {
                val y = h * (0.65f + i * 0.035f)
                val halb = b * (0.03f + i * 0.007f)
                c.drawRect(Rect.makeLTRB(b * 0.68f - halb, y, b * 0.68f + halb, y + h * 0.008f), voll(Festwerte.bernsteinVerlauf.first()))
            }
            return checkNotNull(flaeche.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)) { "Bild ließ sich nicht erzeugen" }.bytes
        }
    }

    private val TOENE = listOf(392.0, 440.0, 494.0, 587.0, 494.0, 440.0, 392.0)
    private const val TON_MS = 450
    val MELODIE_MS = TOENE.size * TON_MS.toLong()

    /** Eine kurze Tonfolge als Sprachnachricht, wie sie das Mikrofon liefern würde (Ogg Opus). */
    fun melodie(): ByteArray {
        val rate = Opus.TAKT
        val jeTon = rate * TON_MS / 1000
        val s = Opus.Schreiber(rate)
        for (hertz in TOENE) {
            s.schreiben(ShortArray(jeTon) { i ->
                // Weich an und aus, sonst knackt es zwischen den Tönen.
                val huelle = min(1.0, min(i, jeTon - i) / (rate * 0.03))
                (sin(2 * PI * hertz * i / rate) * huelle * 9_000).toInt().toShort()
            })
        }
        return s.fertig()
    }
}
