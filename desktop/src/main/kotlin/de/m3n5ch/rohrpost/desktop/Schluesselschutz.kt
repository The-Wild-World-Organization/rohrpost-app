package de.m3n5ch.rohrpost.desktop

import java.io.File
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Schützt den Hauptschlüssel der Ablage mit dem, was die Plattform bietet (AGENTS.md, Regel 5, keine eigene Krypto).
 * Auf Windows ist das DPAPI für den angemeldeten Benutzer: Der Schlüssel lässt sich nur unter diesem Konto auf diesem
 * PC wieder öffnen. Eine andere Plattform hat hier (noch) nichts, dann speichert `desktop` auch nichts.
 */
interface Schluesselschutz {
    fun schuetzen(klar: ByteArray): ByteArray

    fun oeffnen(geschuetzt: ByteArray): ByteArray

    companion object {
        /** Der Schutz dieses Rechners, oder `null`, wenn die Plattform keinen bietet. */
        fun dieserRechner(): Schluesselschutz? =
            if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) WindowsSchluesselschutz() else null
    }
}

/**
 * DPAPI (`ProtectedData`, Umfang `CurrentUser`) über das mitgelieferte Windows PowerShell. Die Bytes gehen als
 * Base64 über die Standardeingabe hinein und heraus, nie als Argument (die stünden in der Prozessliste). Nichts
 * davon kommt in Logs oder Fehlermeldungen.
 */
internal class WindowsSchluesselschutz : Schluesselschutz {
    override fun schuetzen(klar: ByteArray): ByteArray = aufrufen("Protect", klar)

    override fun oeffnen(geschuetzt: ByteArray): ByteArray = aufrufen("Unprotect", geschuetzt)

    private fun aufrufen(methode: String, eingabe: ByteArray): ByteArray {
        val skript = "Add-Type -AssemblyName System.Security; " +
            "\$i=[Convert]::FromBase64String([Console]::In.ReadToEnd().Trim()); " +
            "\$o=[System.Security.Cryptography.ProtectedData]::$methode(\$i,\$null," +
            "[System.Security.Cryptography.DataProtectionScope]::CurrentUser); " +
            "[Console]::Out.Write([Convert]::ToBase64String(\$o))"
        val prozess = ProcessBuilder(windowsPowershell(), "-NoProfile", "-NonInteractive", "-Command", skript)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        try {
            // Die Ausgabe wird in einem eigenen Thread gelesen, damit die Zeitgrenze auch greift, wenn PowerShell hängt.
            val ausgabe = CompletableFuture.supplyAsync { prozess.inputStream.readBytes() }
            prozess.outputStream.use { it.write(Base64.getEncoder().encode(eingabe)) }
            val bytes = try {
                ausgabe.get(30, TimeUnit.SECONDS)
            } catch (_: Exception) {
                throw IllegalStateException("DPAPI nicht erreichbar")
            }
            if (!prozess.waitFor(30, TimeUnit.SECONDS) || prozess.exitValue() != 0) throw IllegalStateException("DPAPI nicht erreichbar")
            return Base64.getDecoder().decode(bytes.decodeToString().trim())
        } finally {
            prozess.destroyForcibly()
        }
    }

    override fun toString(): String = "WindowsSchluesselschutz"
}

/** Mit dem Systemverzeichnis aus der Umgebung statt über den Suchpfad, damit niemand eine andere `powershell.exe` unterschiebt. */
internal fun windowsPowershell(): String {
    val system = System.getenv("SystemRoot") ?: "C:\\Windows"
    return File(system, "System32\\WindowsPowerShell\\v1.0\\powershell.exe").path
}
