package de.m3n5ch.rohrpost.datei

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import de.m3n5ch.rohrpost.RohrpostAnwendung
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Gibt einen Anhang an die App, die der Mensch unter „Teilen“ gewählt hat. Nicht exportiert: Lesen kann nur, wer
 * mit dem Intent die Erlaubnis für genau diese Adresse bekommen hat. Der Klartext geht durch eine Leitung, Rohrpost
 * legt ihn nirgends ab. Prüfsumme und MAC sind geprüft, bevor das erste Byte hinausgeht.
 */
class Teilanbieter : ContentProvider() {
    private val zentrale get() = (context!!.applicationContext as RohrpostAnwendung).zentrale

    private fun stueck(uri: Uri): Teilstueck? = zentrale.teilregister.holen(uri.pathSegments.firstOrNull())

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = stueck(uri)?.art

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val s = stueck(uri) ?: return null
        val spalten = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(spalten, 1).apply {
            addRow(
                spalten.map {
                    when (it) {
                        OpenableColumns.DISPLAY_NAME -> s.name
                        OpenableColumns.SIZE -> s.groesse
                        else -> null
                    }
                },
            )
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Nur lesen")
        val s = stueck(uri) ?: throw FileNotFoundException()
        val (lesen, schreiben) = ParcelFileDescriptor.createReliablePipe()
        thread(isDaemon = true, name = "Teilen") {
            try {
                zentrale.teilSchreiben(s, FileOutputStream(schreiben.fileDescriptor))
                schreiben.close()
            } catch (_: Exception) {
                // Auch wenn die andere App früher zumacht. Keine Meldung mit Inhalt.
                try {
                    schreiben.closeWithError("Nicht lesbar")
                } catch (_: IOException) {
                }
            }
        }
        return lesen
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        fun adresse(kontext: Context, marke: String, name: String): Uri =
            Uri.Builder().scheme("content").authority("${kontext.packageName}.teilen").appendPath(marke).appendPath(name).build()
    }
}
