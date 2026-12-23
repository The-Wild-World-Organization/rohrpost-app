package de.m3n5ch.rohrpost.desktop.sprachmodell

/**
 * Eine Datei, die der PC auf Wunsch herunterlädt (Paket „Sprachmodell“): fester Ort, feste Größe, feste SHA-256.
 * Passt eins davon nicht, wird die Datei verworfen (AGENTS.md, Regel 1 und 6).
 */
internal class Lieferung(val name: String, val url: String, val groesse: Long, val sha256: String) {
    init {
        require(url.startsWith("https://")) { "nur https" }
        require(groesse > 0) { "Größe fehlt" }
        require(Regex("[0-9a-f]{64}").matches(sha256)) { "SHA-256 fehlt" }
    }

    override fun toString(): String = "Lieferung($name)"

    companion object {
        /**
         * Das Standardmodell: turbo-german (primeline, Apache-2.0) als q5_0-GGML, Community-Kopie von cstr, auf einen
         * Stand (Commit) festgelegt. Wahl des Eigentümers vom 19.12.2026, Freigabe des Downloads vom 22.12.2026.
         * Summe und Größe stimmen mit der eigenen Messung und dem LFS-Eintrag auf huggingface.co überein.
         */
        val MODELL = Lieferung(
            name = "ggml-turbo-german-q5_0.bin",
            url = "https://huggingface.co/cstr/whisper-large-v3-turbo-german-ggml/resolve/d9431a78952938533dc46e75395a9b0b7237fa69/ggml-model-q5_0.bin",
            groesse = 574_041_195L,
            sha256 = "15e92e3db0993c52fffa781513eec9253475331c1be808f8fb409285c9d9d030",
        )

        /** Hosts, von denen heruntergeladen werden darf (auch nach Weiterleitungen, etwa zum CDN). */
        val ERLAUBTE_HOSTS = listOf("huggingface.co", "hf.co")
    }
}
