package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.desktop.sprache.Ton
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** WAV (16 Bit, mono) im Arbeitsspeicher, so liest whisper es. Nie auf die Platte (Klartext). */
internal object Wav {
    fun aus(ton: Ton): ByteArray {
        val t = if (ton.rate == Ton.ABSCHRIFT_RATE) ton else ton.inRate(Ton.ABSCHRIFT_RATE)
        val n = t.proben.size * 2
        val b = ByteBuffer.allocate(44 + n).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(Ton.ABSCHRIFT_RATE).putInt(Ton.ABSCHRIFT_RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(n)
        t.proben.forEach { b.putShort(it) }
        return b.array()
    }

    /** Multipart-Körper für `POST /inference` (Datei `file`, Antwort als JSON). */
    fun formular(wav: ByteArray, grenze: String, sprache: String): ByteArray {
        val o = ByteArrayOutputStream()
        fun feld(name: String, wert: String) =
            o.write("--$grenze\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$wert\r\n".toByteArray())
        feld("response_format", "json")
        feld("language", sprache)
        feld("temperature", "0.0")
        o.write("--$grenze\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.wav\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray())
        o.write(wav)
        o.write("\r\n--$grenze--\r\n".toByteArray())
        return o.toByteArray()
    }

    /** Holt `text` aus `{"text":"…"}`, mit allen JSON-Maskierungen. Null, wenn keins da ist. */
    fun textAusJson(json: String): String? {
        val m = Regex("\"text\"\\s*:\\s*\"").find(json) ?: return null
        val s = StringBuilder()
        var i = m.range.last + 1
        while (i < json.length) {
            val c = json[i]
            when {
                c == '"' -> return s.toString()
                c == '\\' && i + 1 < json.length -> {
                    when (val e = json[i + 1]) {
                        'n' -> s.append('\n')
                        't' -> s.append('\t')
                        'r' -> s.append('\r')
                        'b' -> s.append('\b')
                        'f' -> s.append('\u000c')
                        'u' -> {
                            if (i + 5 >= json.length) return null
                            s.append(json.substring(i + 2, i + 6).toIntOrNull(16)?.toChar() ?: return null)
                            i += 4
                        }
                        else -> s.append(e)
                    }
                    i++
                }
                else -> s.append(c)
            }
            i++
        }
        return null
    }
}
