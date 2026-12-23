package de.m3n5ch.rohrpost.ui

/**
 * Die Emojis der Auswahl am Schreibfeld (Paket „Emoji-Auswahl“, Wunsch des Eigentümers vom 08.12.2026), fest und
 * nach Gruppen, dieselbe Liste wie in der Tastatur Wabe. Gezeichnet werden sie mit der Emoji-Schrift von Android,
 * Rohrpost bringt keine eigene mit und lädt nichts nach (Regel 6).
 */
object Emojis {
    /** Eine Gruppe mit ihrem Namen für TalkBack. Das erste Emoji steht auf ihrem Reiter. */
    class Gruppe(val name: String, val emojis: List<String>)

    val GRUPPEN: List<Gruppe> = listOf(
        "Gesichter" to "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 😉 😍 🥰 😘 😋 😜 🤪 😎 🤓 🥳 😏 😌 😴 🤔 🤗 " +
            "🤭 🤫 😐 😑 😶 🙄 😬 😮 😲 😳 🥺 😢 😭 😤 😡 🤯 😱 😨 😰 🤢 🤮 🤧 🥵 🥶 😷 🤒",
        "Hände" to "👍 👎 👌 ✌️ 🤞 🤙 👋 👏 🙌 🙏 💪 👊 ✊ 🤝 👆 👇 👈 👉 ☝️ ✋ 🤷 🤦 🙋 🙈 🙉 🙊",
        "Herzen und Feiern" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 💕 💖 💗 💘 💯 ✨ 🔥 ⭐ 🌟 💫 🎉 🎊 🎁 🎂 🍀 🌈",
        "Tiere und Natur" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🦆 🦉 🐝 🦋 🐌 🐞 🐢 🐟 " +
            "🐬 🐳 🦄 🐴 🐺 🐗 🦔 🐿️ 🦀 🐙 🌸 🌻 🌹 🌳 🍁 🌵 🌴 🍄 ☀️ 🌙 ⛅ 🌧️ ❄️ 🌊 ⚡ 🌍",
        "Essen und Trinken" to "🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥝 🍍 🥑 🍅 🥕 🌽 🥔 🥦 🧄 🧅 🥜 🥨 🥐 🍞 🧀 🥚 " +
            "🍳 🥓 🍗 🥩 🍔 🍟 🍕 🌭 🌮 🥗 🍝 🍜 🍣 🍦 🍰 🍩 🍫 🍪 🍿 ☕ 🍵 🍺 🍷 🥂 🍾 🥤",
        "Dinge und Freizeit" to "⚽ 🏀 🏈 🎾 🚴 🏃 🎮 🎸 🎵 🎶 🎨 🎬 📷 📱 💻 ⌚ 📞 🔋 💡 🔑 🔒 📚 📖 🖊️ ✏️ 📎 " +
            "📌 ✉️ 💼 🧳 💰 💶 🛒 🏠 🏰 ⛰️ 🏖️ 🚗 🚲 🚆 ✈️ 🚀 ⏰ 📅 🛠️ 💊 🩺 🧹 🎈 🧸 🎄 🎃",
        "Zeichen" to "✅ ❌ ❓ ❗ ⚠️ 🚫 ➡️ ⬅️ ⬆️ ⬇️ 🔄 ➕ ➖ ✔️ 🆗 🆕 🔴 🟢 🔵 🟡 ⚫ ⚪ 💤 💬 👀 🎯",
    ).map { (name, liste) -> Gruppe(name, liste.split(' ')) }

    val ALLE: List<String> = GRUPPEN.flatMap { it.emojis }

    private val BEKANNT: Set<String> = ALLE.toSet()

    /** So viele zuletzt benutzte merkt sich die App, die neuesten zuerst. */
    const val ZULETZT_MAX = 32

    /** Zuletzt benutzte nach [emoji]: vorn, ohne Doppelte, höchstens [ZULETZT_MAX]. Fremde bleiben draußen. */
    fun benutzt(zuletzt: List<String>, emoji: String): List<String> =
        if (emoji !in BEKANNT) zuletzt else (listOf(emoji) + zuletzt.filter { it != emoji }).take(ZULETZT_MAX)

    /** Für die Ablage: eine Zeile je Emoji, UTF-8. */
    fun kodieren(zuletzt: List<String>): ByteArray = zuletzt.joinToString("\n").toByteArray(Charsets.UTF_8)

    /** Aus der Ablage. Zählt nur, was in der Liste steht, ohne Doppelte und höchstens [ZULETZT_MAX]. */
    fun lesen(bytes: ByteArray?): List<String> {
        if (bytes == null || bytes.isEmpty()) return emptyList()
        return String(bytes, Charsets.UTF_8).split('\n').filter { it in BEKANNT }.distinct().take(ZULETZT_MAX)
    }
}

/**
 * Erkennt Nachrichten, die nur aus Emojis bestehen (Paket „Emoji-Auswahl“): Die zeigt der Chat groß, Emojis im Text
 * bleiben so groß wie der Text. Reines Kotlin ohne ICU, damit die Tests ohne Gerät laufen. Ein Emoji ist ein Zeichen
 * mit Emoji-Darstellung, samt Hautton, Variante, Tags und Verbindungen mit ZWJ, eine Flagge aus zwei Buchstaben oder
 * eine Tastenkappe. Zeichen, die ohne U+FE0F als Text erscheinen (etwa Pfeile, ©, Spielkarten), zählen nur mit FE0F,
 * hinter einem ZWJ auch ohne (♀ in 🏃‍♀ ohne FE0F, wie es manche Tastaturen schicken).
 */
object Emojitext {
    /** Bis zu so vielen Emojis zeigt der Chat sie groß, wie in gängigen Messengern. */
    const val GROSS_MAX = 3

    /** Wie viele Emojis [text] sind, wenn er außer Leerraum nur aus Emojis besteht, sonst 0. */
    fun anzahl(text: String): Int {
        val cp = text.codePoints().toArray()
        var i = 0
        var n = 0
        while (i < cp.size) {
            if (Character.isWhitespace(cp[i]) || Character.isSpaceChar(cp[i])) {
                i++
                continue
            }
            val ende = emojiEnde(cp, i)
            if (ende < 0) return 0
            n++
            i = ende
        }
        return n
    }

    /** Ende des Emojis ab [start] (exklusiv) oder -1, wenn dort keins beginnt. */
    private fun emojiEnde(cp: IntArray, start: Int): Int {
        val c = cp[start]
        // Flagge: genau zwei Regionalbuchstaben.
        if (regional(c)) return if (start + 1 < cp.size && regional(cp[start + 1])) start + 2 else -1
        // Tastenkappe: Ziffer, # oder *, wahlweise FE0F, dann U+20E3.
        if (c in '0'.code..'9'.code || c == '#'.code || c == '*'.code) {
            var j = start + 1
            if (j < cp.size && cp[j] == VS16) j++
            return if (j < cp.size && cp[j] == KAPPE) j + 1 else -1
        }
        var j = start
        var nachZwj = false
        while (true) {
            if (j >= cp.size || !basis(cp, j, nachZwj)) return -1
            nachZwj = true
            j++
            while (j < cp.size && zusatz(cp[j])) j++
            if (j + 1 < cp.size && cp[j] == ZWJ) j++ else return j
        }
    }

    private fun basis(cp: IntArray, i: Int, nachZwj: Boolean): Boolean {
        val c = cp[i]
        if (regional(c) || c in HAUTTON) return false
        if (c in EMOJI_DARSTELLUNG) return true
        // Sonst nur mit FE0F dahinter (ohne erscheinen sie als Text) oder als Teil einer ZWJ-Folge.
        val emojiZeichen = c in MIT_VS16 || c in 0x1F000..0x1FAFF
        return emojiZeichen && (nachZwj || (i + 1 < cp.size && cp[i + 1] == VS16))
    }

    private fun zusatz(c: Int) = c == VS16 || c in HAUTTON || c in 0xE0020..0xE007F || c == KAPPE

    private fun regional(c: Int) = c in 0x1F1E6..0x1F1FF

    private const val VS16 = 0xFE0F
    private const val ZWJ = 0x200D
    private const val KAPPE = 0x20E3
    private val HAUTTON = 0x1F3FB..0x1F3FF

    /**
     * Mit Emoji-Darstellung ohne FE0F (Emoji_Presentation in emoji-data.txt von Unicode). Die Blöcke ab U+1F90C und
     * ab U+1FA70 ganz, dort kommen mit jeder Fassung von Unicode neue Emojis dazu, und es gibt keine Textzeichen.
     */
    private val EMOJI_DARSTELLUNG: Set<Int> = buildSet {
        listOf(
            0x231A..0x231B, 0x23E9..0x23EC, 0x23F0..0x23F0, 0x23F3..0x23F3, 0x25FD..0x25FE, 0x2614..0x2615,
            0x2648..0x2653, 0x267F..0x267F, 0x2693..0x2693, 0x26A1..0x26A1, 0x26AA..0x26AB, 0x26BD..0x26BE,
            0x26C4..0x26C5, 0x26CE..0x26CE, 0x26D4..0x26D4, 0x26EA..0x26EA, 0x26F2..0x26F3, 0x26F5..0x26F5,
            0x26FA..0x26FA, 0x26FD..0x26FD, 0x2705..0x2705, 0x270A..0x270B, 0x2728..0x2728, 0x274C..0x274C,
            0x274E..0x274E, 0x2753..0x2755, 0x2757..0x2757, 0x2795..0x2797, 0x27B0..0x27B0, 0x27BF..0x27BF,
            0x2B1B..0x2B1C, 0x2B50..0x2B50, 0x2B55..0x2B55,
            0x1F004..0x1F004, 0x1F0CF..0x1F0CF, 0x1F18E..0x1F18E, 0x1F191..0x1F19A, 0x1F201..0x1F201,
            0x1F21A..0x1F21A, 0x1F22F..0x1F22F, 0x1F232..0x1F236, 0x1F238..0x1F23A, 0x1F250..0x1F251,
            0x1F300..0x1F320, 0x1F32D..0x1F335, 0x1F337..0x1F37C, 0x1F37E..0x1F393, 0x1F3A0..0x1F3CA,
            0x1F3CF..0x1F3D3, 0x1F3E0..0x1F3F0, 0x1F3F4..0x1F3F4, 0x1F3F8..0x1F43E, 0x1F440..0x1F440,
            0x1F442..0x1F4FC, 0x1F4FF..0x1F53D, 0x1F54B..0x1F54E, 0x1F550..0x1F567, 0x1F57A..0x1F57A,
            0x1F595..0x1F596, 0x1F5A4..0x1F5A4, 0x1F5FB..0x1F64F, 0x1F680..0x1F6C5, 0x1F6CC..0x1F6CC,
            0x1F6D0..0x1F6D2, 0x1F6D5..0x1F6D7, 0x1F6DC..0x1F6DF, 0x1F6EB..0x1F6EC, 0x1F6F4..0x1F6FC,
            0x1F7E0..0x1F7EB, 0x1F7F0..0x1F7F0, 0x1F90C..0x1F93A, 0x1F93C..0x1F945, 0x1F947..0x1F9FF,
            0x1FA70..0x1FAFF,
        ).forEach { addAll(it) }
    }

    /** Unter U+1F000, die mit FE0F als Emoji erscheinen (Bereiche der Emoji-Zeichen in emoji-data.txt). */
    private val MIT_VS16: Set<Int> = buildSet {
        listOf(
            0x00A9..0x00A9, 0x00AE..0x00AE, 0x203C..0x203C, 0x2049..0x2049, 0x2122..0x2122, 0x2139..0x2139,
            0x2194..0x21AA, 0x2300..0x23FF, 0x24C2..0x24C2, 0x25AA..0x25FE, 0x2600..0x27BF, 0x2934..0x2935,
            0x2B05..0x2B55, 0x3030..0x3030, 0x303D..0x303D, 0x3297..0x3297, 0x3299..0x3299,
        ).forEach { addAll(it) }
    }
}
