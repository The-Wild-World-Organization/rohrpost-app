package de.m3n5ch.rohrpost.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Emoji-Auswahl (Paket „Emoji-Auswahl“): Liste, zuletzt benutzte und große Emojis im Chat.
class EmojisTest {
    @Test
    fun jedesEmojiDerListeIstEinEmoji() {
        for (e in Emojis.ALLE) assertEquals(1, Emojitext.anzahl(e), e)
        assertEquals(Emojis.ALLE.size, Emojis.ALLE.toSet().size)
        assertTrue(Emojis.GRUPPEN.all { it.emojis.isNotEmpty() && it.name.isNotBlank() })
    }

    @Test
    fun nurEmojisWirdGezaehlt() {
        assertEquals(1, Emojitext.anzahl("😀"))
        assertEquals(3, Emojitext.anzahl("😀👍❤️"))
        assertEquals(2, Emojitext.anzahl("  😀 \n👍 "))
        // Hautton, ZWJ-Folge (Familie), Flagge, Tastenkappe, Flagge mit Tags (England).
        assertEquals(1, Emojitext.anzahl("👍🏽"))
        assertEquals(1, Emojitext.anzahl("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"))
        assertEquals(1, Emojitext.anzahl("🇩🇪"))
        assertEquals(1, Emojitext.anzahl("1\uFE0F\u20E3"))
        assertEquals(1, Emojitext.anzahl("\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"))
        assertEquals(1, Emojitext.anzahl("☕"))
        // ZWJ-Folge mit ♀ ohne FE0F, geschütztes Leerzeichen dazwischen, Textzeichen ab U+1F000 mit FE0F.
        assertEquals(1, Emojitext.anzahl("🏃\u200D♀"))
        assertEquals(2, Emojitext.anzahl("😀\u00A0👍"))
        assertEquals(1, Emojitext.anzahl("🌡️"))
    }

    @Test
    fun textZaehltNicht() {
        assertEquals(0, Emojitext.anzahl(""))
        assertEquals(0, Emojitext.anzahl("   "))
        assertEquals(0, Emojitext.anzahl("Hallo 😀"))
        assertEquals(0, Emojitext.anzahl("😀!"))
        assertEquals(0, Emojitext.anzahl("1"))
        assertEquals(0, Emojitext.anzahl("→"))
        assertEquals(0, Emojitext.anzahl("©"))
        assertEquals(0, Emojitext.anzahl("❤"))
        assertEquals(0, Emojitext.anzahl("🇩"))
        assertEquals(0, Emojitext.anzahl("\uD83D\uDE00\u200D"))
        assertEquals(0, Emojitext.anzahl("\uD83C\uDFFD"))
        // Spielkarte, umrahmter Buchstabe, Pfeil und Thermometer ohne FE0F erscheinen als Text.
        assertEquals(0, Emojitext.anzahl("\uD83C\uDCA1"))
        assertEquals(0, Emojitext.anzahl("\uD83C\uDD30"))
        assertEquals(0, Emojitext.anzahl("\uD83E\uDC00"))
        assertEquals(0, Emojitext.anzahl("\uD83C\uDF21"))
    }

    @Test
    fun zuletztBenutzte() {
        var z = emptyList<String>()
        z = Emojis.benutzt(z, "😀")
        z = Emojis.benutzt(z, "👍")
        z = Emojis.benutzt(z, "😀")
        assertEquals(listOf("😀", "👍"), z)
        assertEquals(z, Emojis.benutzt(z, "x"))
        for (e in Emojis.ALLE) z = Emojis.benutzt(z, e)
        assertEquals(Emojis.ZULETZT_MAX, z.size)
        assertEquals(Emojis.ALLE.last(), z.first())
        assertEquals(z, Emojis.lesen(Emojis.kodieren(z)))
    }

    @Test
    fun ablageNimmtNurBekannte() {
        assertEquals(emptyList(), Emojis.lesen(null))
        assertEquals(emptyList(), Emojis.lesen(byteArrayOf()))
        assertEquals(listOf("😀", "👍"), Emojis.lesen("😀\nHallo\n👍\n😀\n".toByteArray()))
    }
}
