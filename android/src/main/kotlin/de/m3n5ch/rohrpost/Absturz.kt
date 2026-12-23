package de.m3n5ch.rohrpost

/**
 * Ein Absturzbericht ohne Inhalte (seit M10b, AGENTS.md Regel 4). Den Bericht eines Absturzes legt Android ab, und
 * Google Play sammelt ihn von Handys, die Diagnosedaten teilen. Meldungen fremder Bibliotheken können Eingaben
 * enthalten („For input string: …“). Deshalb geht an den Absturzhandler von Android nur der Aufbau: Klassen und
 * Stellen im Code, keine Meldungen. Das Systemprotokoll (logcat) schreibt Android vorher selbst, mit Meldung, das
 * lässt sich von einer App nicht abschalten. Lesen können es nur Android und wer das Handy per USB-Debugging
 * angeschlossen hat.
 */
class Absturz private constructor(klasse: String) : RuntimeException(klasse) {
    override fun toString(): String = message.orEmpty()

    companion object {
        private const val TIEFE = 8

        /** [fehler] ohne Meldungen, mit denselben Stellen im Code und den Ursachen (höchstens [TIEFE]). */
        fun ohneInhalt(fehler: Throwable, tiefe: Int = 0): Throwable {
            val a = Absturz(fehler.javaClass.name)
            a.stackTrace = fehler.stackTrace
            val ursache = fehler.cause
            if (ursache != null && ursache !== fehler && tiefe < TIEFE) a.initCause(ohneInhalt(ursache, tiefe + 1))
            return a
        }

        /** Legt sich vor den Absturzhandler von Android, der danach wie immer die App beendet. */
        fun einschalten() {
            val vorher = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { faden, fehler ->
                val sauber = try {
                    ohneInhalt(fehler)
                } catch (_: Throwable) {
                    Absturz("Absturz")
                }
                if (vorher != null) {
                    vorher.uncaughtException(faden, sauber)
                } else {
                    // Ohne Handler von Android trotzdem beenden, statt halb kaputt weiterzulaufen.
                    android.os.Process.killProcess(android.os.Process.myPid())
                    kotlin.system.exitProcess(10)
                }
            }
        }
    }
}
